package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.SPEC_CARD_V10
import dev.fediim.anysdui.contract.A2uiSchemas
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** SPIKE-00's recordings. */
val spikeDir = File(A2uiSchemas.fixturesDir, "a2a/adk-0.3-a2ui-1.0")

/**
 * The ADK path-S re-recording with a2ui-agent-sdk 0.10.0 and a2ui-adk 0.2.0, which binds with
 * `@path` and writes the bare `"1.0"` version.
 */
val adkSdk010Dir = File(A2uiSchemas.fixturesDir, "a2a/adk-0.3-a2ui-1.0-sdk010")

/** The SPIKE-00 0.3 card with its `url` pointed at [rpcUrl]. */
fun spikeCardV03(rpcUrl: String): String =
    File(spikeDir, "00-agent-card.json").readText().replace("http://localhost:10002/", rpcUrl)

/**
 * The A2A v1.0.1 §8.5 sample card, derived: interfaces reordered GRPC first, the JSONRPC entry
 * moved to [rpcUrl] with [tenant], the unused GRPC and HTTP+JSON entries left on the sample's host,
 * and the A2UI v1.0 extension added.
 */
fun specCardV10(rpcUrl: String, tenant: String? = "tenant-1", streaming: Boolean = true): String {
    val card = A2aJson.parseToJsonElement(SPEC_CARD_V10).jsonObject
    val interfaces = card.getValue("supportedInterfaces") as JsonArray
    val jsonRpc = buildJsonObject {
        put("url", rpcUrl)
        put("protocolBinding", "JSONRPC")
        put("protocolVersion", "1.0")
        tenant?.let { put("tenant", it) }
    }
    val capabilities =
        JsonObject(
            card.getValue("capabilities").jsonObject +
                mapOf(
                    "streaming" to JsonPrimitive(streaming),
                    "extensions" to
                        JsonArray(
                            listOf(
                                buildJsonObject {
                                    put("uri", "https://a2ui.org/a2a-extension/a2ui/v1.0")
                                }
                            )
                        ),
                )
        )
    return JsonObject(
            card +
                mapOf(
                    "supportedInterfaces" to
                        JsonArray(listOf(interfaces[1], jsonRpc, interfaces[2])),
                    "capabilities" to capabilities,
                )
        )
        .toString()
}

/**
 * The recorded SSE results of a file in [adkSdk010Dir] (the `_headers` record skipped), each
 * re-enveloped for [id].
 */
fun spikeEvents(file: String, id: JsonElement): List<String> =
    File(adkSdk010Dir, file)
        .readLines()
        .filter { it.isNotBlank() }
        .drop(1)
        .map { line ->
            JsonObject(A2aJson.parseToJsonElement(line).jsonObject + ("id" to id)).toString()
        }

/**
 * The `result` of the recorded SSE line at [index] of [file] in [adkSdk010Dir], the `_headers`
 * record skipped: for a test that needs a value of the recording, such as its task id, rather than
 * a copy of it.
 */
fun spikeResult(file: String, index: Int = 0): JsonObject =
    A2aJson.parseToJsonElement(
            File(adkSdk010Dir, file).readLines().filter { it.isNotBlank() }.drop(1)[index]
        )
        .jsonObject
        .getValue("result")
        .jsonObject

/**
 * The recorded anysdui-server 1.0 card (requirements `[{bearer}, {bearer, byok}]`) with its
 * interface at [rpcUrl] and [tenant]. [a2uiExtension] false drops the extension list;
 * [extendedAgentCard] sets the capability; [schemes] and [requirements], when set, replace
 * `securitySchemes` and `securityRequirements` (JSON text).
 */
fun bearerCardV10(
    rpcUrl: String,
    a2uiExtension: Boolean = true,
    extendedAgentCard: Boolean = false,
    tenant: String? = null,
    schemes: String? = null,
    requirements: String? = null,
): String {
    val card =
        A2aJson.parseToJsonElement(
                File(A2uiSchemas.fixturesDir, "a2a/anysdui-server-1.0/methods/00-agent-card.json")
                    .readText()
            )
            .jsonObject
    val jsonRpc = buildJsonObject {
        put("url", rpcUrl)
        put("protocolBinding", "JSONRPC")
        put("protocolVersion", "1.0")
        tenant?.let { put("tenant", it) }
    }
    val capabilities =
        JsonObject(
            card.getValue("capabilities").jsonObject +
                mapOf("extendedAgentCard" to JsonPrimitive(extendedAgentCard)) +
                (if (a2uiExtension) emptyMap() else mapOf("extensions" to JsonArray(emptyList())))
        )
    val security =
        listOfNotNull(
            schemes?.let { "securitySchemes" to A2aJson.parseToJsonElement(it) },
            requirements?.let { "securityRequirements" to A2aJson.parseToJsonElement(it) },
        )
    return JsonObject(
            card +
                mapOf(
                    "supportedInterfaces" to JsonArray(listOf(jsonRpc)),
                    "capabilities" to capabilities,
                ) +
                security
        )
        .toString()
}

/** The SPIKE-00 0.3 card with `url` at [rpcUrl] and [schemes] and [security] as JSON text. */
fun securedCardV03(
    rpcUrl: String,
    schemes: String,
    security: String,
    extendedCard: Boolean = false,
): String =
    JsonObject(
            A2aJson.parseToJsonElement(spikeCardV03(rpcUrl)).jsonObject +
                mapOf(
                    "securitySchemes" to A2aJson.parseToJsonElement(schemes),
                    "security" to A2aJson.parseToJsonElement(security),
                    "supportsAuthenticatedExtendedCard" to JsonPrimitive(extendedCard),
                )
        )
        .toString()

/** A card whose only requirement is an API key in header `X-Api-Key`. */
const val API_KEY_SCHEMES_V10 =
    """{"k":{"apiKeySecurityScheme":{"location":"header","name":"X-Api-Key"}}}"""
const val API_KEY_REQUIREMENTS_V10 = """[{"schemes":{"k":{}}}]"""
