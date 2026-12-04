package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2UI_VERSION
import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.A2uiAgentParams
import dev.fediim.anysdui.a2a.model.AgentCardV03
import dev.fediim.anysdui.a2a.model.AgentCardV10
import dev.fediim.anysdui.a2a.model.AgentExtension
import dev.fediim.anysdui.a2a.model.JsonRpcRequest
import dev.fediim.anysdui.a2a.model.a2uiAgentParams
import dev.fediim.anysdui.a2a.model.a2uiExtensionUri
import dev.fediim.anysdui.a2a.model.a2uiRendererCapabilities
import dev.fediim.anysdui.a2a.model.selectNewestA2uiExtension
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.runtime.detectedAnysduiPlatform
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.request.preparePost
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.encodedPath
import io.ktor.http.takeFrom
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Connects a renderer to the A2A agent at [agentOrigin] (`https://host[:port]`, no path).
 *
 * [connect] reads the origin's agent card, picks the first JSON-RPC interface at A2A 1.0 or 0.3
 * (RFC-0004 B.1) and returns an [A2aSession]; [engine] stays the caller's, to close after the
 * session. [Invariant] The SDK builds its own Ktor client over [engine] with redirects off, and
 * dereferences only the card and the selected interface URL, both on [agentOrigin] (RFC-0004 B.7,
 * B.8). `http` is refused except to a loopback host with [allowInsecureLoopback], a development
 * flag that defaults to off. [Anti-Pattern] Do not pass an engine that follows redirects, keeps
 * cookies or adds credentials (a `preconfigured` OkHttp client, a custom `NSURLSession`): those act
 * below the SDK's guarantees. An engine that logs headers (a logging interceptor) logs
 * [credentials] too, which is below the SDK's guarantee that it never logs a secret.
 *
 * [credentials] supplies the secrets for the card's bearer and API-key requirements (RFC-0004 B.7).
 * [Invariant] They go only to the origin the checks above accepted (TLS, or loopback with
 * [allowInsecureLoopback]), are asked per request and never kept; null sends no auth header. When
 * the card advertises an extended card and a request would carry a credential, `connect` fetches it
 * once and uses it in place of the public card.
 *
 * [inlineCatalogs] maps a catalog id, as advertised in [supportedCatalogIds], to that catalog's
 * definition (for example its bundle). [Invariant] `connect` reads it once. A catalog goes on every
 * message of the session only when the selected card's A2UI extension says `acceptsInlineCatalogs:
 * true`, and only for an advertised id the card does not list (RFC-0004 B.3). `connect` throws
 * [A2aErrorKind.OUTBOUND_TOO_LARGE] before any message is sent when more than 8 catalogs, or more
 * than 256 KiB in total (compact JSON, UTF-8), would be sent; each message stays bounded by
 * [A2aLimits.maxOutboundBytes].
 *
 * [platform] goes as the `anysduiPlatform` hint in every message's `metadata`, beside
 * `a2uiRendererCapabilities`, to every agent, third-party ones included; it defaults to
 * [detectedAnysduiPlatform], and null sends no hint.
 *
 * [Recipe] Connect and render
 *
 * ```kotlin
 * val engine = OkHttp.create() // the caller's: close it after session.close()
 * val session = A2aAgentConnection("https://agent.example.com", catalogIds, engine).connect()
 * lateinit var host: SurfaceHost
 * val transport = A2aTransport(session, dataModel = ::sendDataModelSurfaces, // surfaceId -> dataModel.root
 *     onTurnStart = { host.beginTurn() }, onTurnEnd = { host.endTurn() })
 * host = SurfaceHost(registrations, transport, validationMode = ValidationMode.STRICT, limits = SurfaceHostLimits.A2A) // one per session (B.4)
 * transport.incoming.collect { host.apply(it) }
 * ```
 *
 * [Recipe] Authenticate with the app's token
 *
 * ```kotlin
 * val credentials = A2aCredentials { scheme -> tokenStore.accessTokenFor(origin, scheme.name) } // null: none
 * val session = A2aAgentConnection(origin, catalogIds, engine, credentials = credentials).connect()
 * ```
 *
 * [Recipe] Send a catalog the agent lacks
 *
 * ```kotlin
 * val bundle = Json.parseToJsonElement(Res.readBytes("files/bundle-acme.json").decodeToString()).jsonObject
 * val session = A2aAgentConnection(origin, catalogIds, engine, inlineCatalogs = mapOf(acmeCatalogId to bundle)).connect()
 * ```
 */
class A2aAgentConnection(
    private val agentOrigin: String,
    private val supportedCatalogIds: List<String>,
    private val engine: HttpClientEngine,
    private val limits: A2aLimits = A2aLimits(),
    private val allowInsecureLoopback: Boolean = false,
    private val credentials: A2aCredentials? = null,
    private val inlineCatalogs: Map<String, JsonObject> = emptyMap(),
    private val platform: AnysduiPlatform? = detectedAnysduiPlatform(),
) {
    /** First retry delay; doubles per attempt. Tests shorten it. */
    internal var retryBaseDelayMs: Long = 1_000

    /**
     * Fetches the card and negotiates the version.
     *
     * @throws A2aException when the agent is unusable; [A2aError.kind] says why:
     *   [A2aErrorKind.INVALID_ORIGIN] / [A2aErrorKind.INSECURE_TRANSPORT] for the agent URL,
     *   [A2aErrorKind.REDIRECT], [A2aErrorKind.HTTP_STATUS], [A2aErrorKind.TOO_LARGE],
     *   [A2aErrorKind.TOO_DEEP] or [A2aErrorKind.MALFORMED] for a card response,
     *   [A2aErrorKind.UNREACHABLE] when the public card stays unreachable after retries or the
     *   extended card fails on I/O, [A2aErrorKind.TIMEOUT] or [A2aErrorKind.RPC_ERROR] for the
     *   extended card, [A2aErrorKind.UNSUPPORTED_AGENT] when no version, streaming mode or security
     *   requirement is usable, [A2aErrorKind.CREDENTIALS] / [A2aErrorKind.INVALID_HEADER] when the
     *   extended card needs a credential the provider cannot give, or
     *   [A2aErrorKind.OUTBOUND_TOO_LARGE] when the inline catalogs to send pass their caps.
     * @throws IllegalArgumentException when a configured limit is invalid.
     * @throws kotlinx.coroutines.CancellationException when the caller's coroutine is cancelled.
     */
    suspend fun connect(): A2aSession {
        val origin = parseAgentUrl(agentOrigin, allowInsecureLoopback)
        if (
            origin.encodedPath.trim('/').isNotEmpty() ||
                origin.encodedQuery.isNotEmpty() ||
                origin.fragment.isNotEmpty()
        ) {
            throw A2aException(
                A2aErrorKind.INVALID_ORIGIN,
                "the agent origin must have no path, query or fragment",
            )
        }
        val client = a2aHttpClient(engine, limits)
        try {
            var selected = select(fetchCard(client, origin), origin)
            var auth = A2aAuth.of(selected.requirements, credentials, limits)
            if (auth != null && selected.extendedCard) {
                val headers = auth.headers()
                if (headers.headers.isNotEmpty()) {
                    // The extended card replaces the public one, origin check included; it is
                    // fetched once and never re-entered.
                    selected = select(fetchExtendedCard(client, selected, headers), origin)
                    auth = A2aAuth.of(selected.requirements, credentials, limits)
                }
            }
            val inline = inlineCatalogsToSend(selected.agentParams)
            return A2aSession(
                client,
                selected.url,
                selected.wire,
                selected.extensionUri,
                selected.agentParams?.supportedCatalogIds.orEmpty(),
                a2uiRendererCapabilities(supportedCatalogIds, inline.ifEmpty { null }),
                platform,
                limits,
                retryBaseDelayMs,
                auth,
            )
        } catch (e: Throwable) {
            client.close()
            throw e
        }
    }

    private suspend fun fetchCard(client: HttpClient, origin: Url): JsonObject {
        val cardUrl =
            URLBuilder()
                .apply {
                    takeFrom(origin)
                    encodedPath = CARD_PATH
                }
                .build()
        var lastError = "no attempt"
        repeat(limits.maxResubscribeAttempts) { attempt ->
            if (attempt > 0) delay(retryBaseDelayMs shl (attempt - 1))
            try {
                val text =
                    withTimeout(limits.readTimeoutMs) {
                        client
                            .prepareGet(cardUrl) {
                                header(HttpHeaders.Accept, "application/json")
                                omitBrowserCredentials()
                            }
                            .execute { response ->
                                requireSuccess(response)
                                readBounded(response.bodyAsChannel(), limits.maxCardBytes)
                                    .decodeToString()
                            }
                    }
                if (jsonDepthExceeds(text, limits.maxJsonDepth)) {
                    throw A2aException(
                        A2aErrorKind.TOO_DEEP,
                        "agent card nested deeper than ${limits.maxJsonDepth}",
                    )
                }
                return A2aJson.parseToJsonElement(text) as? JsonObject
                    ?: throw A2aException(A2aErrorKind.MALFORMED, "agent card is not a JSON object")
            } catch (e: TimeoutCancellationException) {
                lastError = "timed out"
            } catch (e: CancellationException) {
                throw e
            } catch (e: A2aException) {
                throw e
            } catch (e: SerializationException) {
                throw A2aException(A2aErrorKind.MALFORMED, "agent card is not JSON")
            } catch (e: Exception) {
                lastError = e::class.simpleName ?: "I/O error"
            }
        }
        throw A2aException(
            A2aErrorKind.UNREACHABLE,
            "agent card unavailable after ${limits.maxResubscribeAttempts} attempts ($lastError)",
        )
    }

    /**
     * One attempt at the extended card: a POST of the version's method to the selected interface
     * with [headers], bounded by the read timeout and `maxCardBytes` (envelope included). Any
     * failure throws [A2aException].
     */
    @OptIn(ExperimentalUuidApi::class)
    private suspend fun fetchExtendedCard(
        client: HttpClient,
        selected: Selected,
        headers: AuthHeaders,
    ): JsonObject {
        val request =
            JsonRpcRequest(
                JsonPrimitive(Uuid.random().toString()),
                selected.wire.extendedCardMethod,
                selected.wire.extendedCardParams(),
            )
        val text =
            try {
                withTimeout(limits.readTimeoutMs) {
                    client
                        .preparePost(selected.url) {
                            a2aRequest(
                                request,
                                streaming = false,
                                selected.wire,
                                selected.extensionUri,
                                headers.headers,
                            )
                        }
                        .execute { response ->
                            requireSuccess(response)
                            readBounded(response.bodyAsChannel(), limits.maxCardBytes)
                                .decodeToString()
                        }
                }
            } catch (_: TimeoutCancellationException) {
                throw A2aException(
                    A2aErrorKind.TIMEOUT,
                    "no extended card within ${limits.readTimeoutMs} ms",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: A2aException) {
                throw e
            } catch (e: Exception) {
                throw A2aException(
                    A2aErrorKind.UNREACHABLE,
                    "extended card unavailable (${e::class.simpleName ?: "I/O error"})",
                )
            }
        return parseRpcResult(text, request.id, limits.maxJsonDepth, headers.secrets) as? JsonObject
            ?: throw A2aException(A2aErrorKind.MALFORMED, "extended card is not a JSON object")
    }

    /**
     * The catalogs to send on every message: the advertised ids that [inlineCatalogs] holds and the
     * card does not list, in advertised order, and none unless the card accepts them. Throws
     * `OUTBOUND_TOO_LARGE` over the caps; the text never carries catalog content.
     */
    private fun inlineCatalogsToSend(params: A2uiAgentParams?): List<JsonObject> {
        if (params?.acceptsInlineCatalogs != true) return emptyList()
        val listed = params.supportedCatalogIds.toSet()
        val inline =
            supportedCatalogIds
                .distinct()
                .filter { it !in listed }
                .mapNotNull { inlineCatalogs[it] }
        if (inline.size > MAX_INLINE_CATALOGS) {
            throw A2aException(
                A2aErrorKind.OUTBOUND_TOO_LARGE,
                "more than $MAX_INLINE_CATALOGS inline catalogs to send",
            )
        }
        if (JsonArray(inline).toString().encodeToByteArray().size > MAX_INLINE_CATALOG_BYTES) {
            throw A2aException(
                A2aErrorKind.OUTBOUND_TOO_LARGE,
                "inline catalogs over $MAX_INLINE_CATALOG_BYTES bytes",
            )
        }
        return inline
    }

    private fun select(card: JsonObject, origin: Url): Selected {
        val chosen: Triple<String, A2aWire, List<AgentExtension>?>
        val streaming: Boolean?
        val requirements: List<List<A2aAuthScheme>?>
        val extendedCard: Boolean
        try {
            if ("supportedInterfaces" in card) {
                val v10 = A2aJson.decodeFromJsonElement(AgentCardV10.serializer(), card)
                val entry =
                    v10.supportedInterfaces.firstOrNull {
                        it.protocolBinding.equals(JSONRPC, ignoreCase = true) &&
                            (it.protocolVersion.isVersion("1.0") ||
                                it.protocolVersion.isVersion("0.3"))
                    }
                        ?: throw A2aException(
                            A2aErrorKind.UNSUPPORTED_AGENT,
                            "the card offers no JSON-RPC interface at A2A 1.0 or 0.3",
                        )
                val wire =
                    if (entry.protocolVersion.isVersion("1.0")) {
                        A2aWireV10(limits.maxPartsPerMessage, entry.tenant)
                    } else {
                        A2aWireV03(limits.maxPartsPerMessage)
                    }
                chosen = Triple(entry.url, wire, v10.capabilities.extensions)
                streaming = v10.capabilities.streaming
                requirements = cardRequirements(v10)
                extendedCard = v10.capabilities.extendedAgentCard == true
            } else {
                val v03 = A2aJson.decodeFromJsonElement(AgentCardV03.serializer(), card)
                val url =
                    if ((v03.preferredTransport ?: JSONRPC).equals(JSONRPC, ignoreCase = true)) {
                        v03.url
                    } else {
                        v03.additionalInterfaces
                            .orEmpty()
                            .firstOrNull { it.transport.equals(JSONRPC, ignoreCase = true) }
                            ?.url
                            ?: throw A2aException(
                                A2aErrorKind.UNSUPPORTED_AGENT,
                                "the card offers no JSON-RPC interface",
                            )
                    }
                chosen =
                    Triple(url, A2aWireV03(limits.maxPartsPerMessage), v03.capabilities.extensions)
                streaming = v03.capabilities.streaming
                requirements = cardRequirements(v03)
                extendedCard = v03.supportsAuthenticatedExtendedCard == true
            }
        } catch (_: SerializationException) {
            throw A2aException(A2aErrorKind.MALFORMED, "agent card does not match the A2A schema")
        } catch (_: IllegalArgumentException) {
            throw A2aException(A2aErrorKind.MALFORMED, "agent card does not match the A2A schema")
        }
        if (streaming != true)
            throw A2aException(A2aErrorKind.UNSUPPORTED_AGENT, "the agent does not stream")
        val url = parseAgentUrl(chosen.first, allowInsecureLoopback)
        if (!sameOrigin(url, origin)) {
            throw A2aException(
                A2aErrorKind.INVALID_ORIGIN,
                "the selected interface is not on the agent origin",
            )
        }
        val extensionUri =
            selectNewestA2uiExtension(
                listOf(a2uiExtensionUri(A2UI_VERSION)),
                chosen.third.orEmpty().map { it.uri },
            )
        val agentParams =
            chosen.third.orEmpty().firstOrNull { it.uri == extensionUri }?.let(::a2uiAgentParams)
        return Selected(url, chosen.second, extensionUri, requirements, extendedCard, agentParams)
    }

    private class Selected(
        val url: Url,
        val wire: A2aWire,
        val extensionUri: String?,
        val requirements: List<List<A2aAuthScheme>?>,
        val extendedCard: Boolean,
        val agentParams: A2uiAgentParams?,
    )

    private companion object {
        const val CARD_PATH = "/.well-known/agent-card.json"
        const val JSONRPC = "JSONRPC"
        const val MAX_INLINE_CATALOGS = 8
        const val MAX_INLINE_CATALOG_BYTES = 256 * KIB
    }
}

/** `1.0` matches `1.0` and `1.0.x`, never `1.01`. */
private fun String.isVersion(majorMinor: String): Boolean =
    this == majorMinor || startsWith("$majorMinor.")
