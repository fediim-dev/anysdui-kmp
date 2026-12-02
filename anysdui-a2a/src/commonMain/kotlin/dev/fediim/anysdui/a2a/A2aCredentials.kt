package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.AgentCardV03
import dev.fediim.anysdui.a2a.model.AgentCardV10
import dev.fediim.anysdui.a2a.model.SecuritySchemeV03
import dev.fediim.anysdui.a2a.model.SecuritySchemeV10
import dev.fediim.anysdui.a2a.model.echoed
import dev.fediim.anysdui.a2a.model.isUnsafeInLog
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

/**
 * The app's source of A2A credentials (RFC-0004 B.7). The SDK runs no OAuth flow: the app obtains,
 * refreshes and stores its secrets, and the SDK only places them in a request header.
 *
 * [Invariant] The SDK asks before every request to the selected interface and before the extended
 * card request, never for the public card fetch, and only after the origin and TLS checks. It never
 * stores, logs or `toString`s a value. Each call is bounded by the connection's read timeout per
 * call; a timeout or an exception ends that turn (or `connect`) with [A2aErrorKind.CREDENTIALS],
 * and the exception's message is never read. A value must be non-empty visible ASCII (0x21 to
 * 0x7E), otherwise the request fails with [A2aErrorKind.INVALID_HEADER]. The time limit holds only
 * for a provider that suspends: do blocking keystore or network work in
 * `withContext(Dispatchers.IO)`, never on the calling thread.
 *
 * [Anti-Pattern] One provider shared across agents that looks a secret up by [A2aAuthScheme.name]
 * alone: the name is the agent's choice, so a hostile agent can name another agent's key and
 * receive its token. Build one provider per connection and key the lookup by that connection's
 * origin as well.
 */
fun interface A2aCredentials {
    /** The secret for [scheme], or null when the app has none for it. */
    suspend fun secretFor(scheme: A2aAuthScheme): String?
}

/**
 * A way to authenticate that an agent card names and the SDK can send as a header.
 *
 * [Invariant] [name] is the agent's own, untrusted `securitySchemes` key: pick a secret by it only
 * together with the connection's origin, and never build a path, command or log line from it
 * without sanitising it.
 */
sealed interface A2aAuthScheme {
    val name: String

    /**
     * `Authorization: Bearer <secret>`: the card's http `bearer`, `oauth2` or `openIdConnect`
     * scheme, where the secret is the app's access token.
     */
    data class Bearer(override val name: String) : A2aAuthScheme

    /** An API key sent in the request header [headerName]. */
    data class ApiKey(override val name: String, val headerName: String) : A2aAuthScheme
}

/**
 * The headers of one request and the secrets in them, which [echoedRedacted] removes from
 * diagnostics. Not a data class, so `toString` shows no value.
 */
internal class AuthHeaders(val headers: Map<String, String>, val secrets: List<String>)

/**
 * Chooses and builds the auth headers of one connection from the card's requirements.
 *
 * [headers] takes the first usable requirement whose every scheme gets a non-null secret; an empty
 * requirement answers without asking. Holds no secret between calls.
 */
internal class A2aAuth
private constructor(
    private val requirements: List<List<A2aAuthScheme>>,
    private val credentials: A2aCredentials,
    private val readTimeoutMs: Long,
) {
    suspend fun headers(): AuthHeaders {
        for (requirement in requirements) {
            if (requirement.isEmpty()) return AuthHeaders(emptyMap(), emptyList())
            val answers = mutableListOf<Pair<A2aAuthScheme, String>>()
            for (scheme in requirement) {
                val secret = ask(scheme) ?: break
                answers += scheme to checkedSecret(secret)
            }
            if (answers.size == requirement.size) {
                return AuthHeaders(
                    answers.associate { (scheme, secret) -> headerOf(scheme, secret) },
                    answers.map { it.second },
                )
            }
        }
        throw A2aException(
            A2aErrorKind.CREDENTIALS,
            "no credentials for any security requirement of the card",
        )
    }

    private suspend fun ask(scheme: A2aAuthScheme): String? =
        try {
            withTimeout(readTimeoutMs) { credentials.secretFor(scheme) }
        } catch (e: CancellationException) {
            // Only the caller's own cancellation goes on; the provider's own timeout or the bound
            // above ends this call, so the turn worker survives.
            currentCoroutineContext().ensureActive()
            throw credentialsFailure()
        } catch (_: Exception) {
            throw credentialsFailure()
        }

    private fun credentialsFailure() =
        A2aException(A2aErrorKind.CREDENTIALS, "the credentials provider failed or timed out")

    private fun checkedSecret(secret: String): String {
        if (secret.isEmpty() || !secret.all { it in '!'..'~' }) {
            throw A2aException(
                A2aErrorKind.INVALID_HEADER,
                "a credential is empty or not visible ASCII",
            )
        }
        return secret
    }

    private fun headerOf(scheme: A2aAuthScheme, secret: String): Pair<String, String> =
        when (scheme) {
            is A2aAuthScheme.Bearer -> HttpHeaders.Authorization to "Bearer $secret"
            is A2aAuthScheme.ApiKey -> scheme.headerName to secret
        }

    companion object {
        /**
         * The auth for a card, or null when [credentials] is null or the card states no
         * requirement. Throws `UNSUPPORTED_AGENT` when requirements are stated and none is usable.
         */
        fun of(
            requirements: List<List<A2aAuthScheme>?>,
            credentials: A2aCredentials?,
            limits: A2aLimits,
        ): A2aAuth? {
            if (credentials == null || requirements.isEmpty()) return null
            val usable = requirements.filterNotNull()
            if (usable.isEmpty()) {
                throw A2aException(
                    A2aErrorKind.UNSUPPORTED_AGENT,
                    "the card's security requirements need a scheme this SDK cannot send",
                )
            }
            return A2aAuth(usable, credentials, limits.readTimeoutMs)
        }
    }
}

/**
 * The card's security requirements in card order; null marks one the SDK cannot satisfy.
 *
 * [Invariant] A requirement is usable when every scheme name exists in `securitySchemes`, maps to
 * [A2aAuthScheme.Bearer] or [A2aAuthScheme.ApiKey] and no two schemes send the same header; `{}` is
 * usable with no scheme. Scopes are ignored.
 */
internal fun cardRequirements(card: AgentCardV10): List<List<A2aAuthScheme>?> =
    card.securityRequirements.orEmpty().map { requirement ->
        usableRequirement(requirement.schemes.keys) { name ->
            card.securitySchemes?.get(name)?.let { schemeOf(name, it) }
        }
    }

/** As above for an A2A 0.3 card. */
internal fun cardRequirements(card: AgentCardV03): List<List<A2aAuthScheme>?> =
    card.security.orEmpty().map { requirement ->
        usableRequirement(requirement.keys) { name ->
            card.securitySchemes?.get(name)?.let { schemeOf(name, it) }
        }
    }

private fun usableRequirement(
    names: Set<String>,
    schemeFor: (String) -> A2aAuthScheme?,
): List<A2aAuthScheme>? {
    val schemes = names.map { schemeFor(it) ?: return null }
    val headerNames = schemes.map { headerNameOf(it).lowercase() }
    return schemes.takeIf { headerNames.toSet().size == headerNames.size }
}

private fun headerNameOf(scheme: A2aAuthScheme): String =
    when (scheme) {
        is A2aAuthScheme.Bearer -> HttpHeaders.Authorization
        is A2aAuthScheme.ApiKey -> scheme.headerName
    }

private fun schemeOf(name: String, scheme: SecuritySchemeV10): A2aAuthScheme? {
    val members =
        listOfNotNull(
            scheme.apiKeySecurityScheme,
            scheme.httpAuthSecurityScheme,
            scheme.oauth2SecurityScheme,
            scheme.openIdConnectSecurityScheme,
            scheme.mtlsSecurityScheme,
        )
    if (members.size != 1) return null
    return when {
        scheme.apiKeySecurityScheme != null ->
            apiKeyOf(name, scheme.apiKeySecurityScheme.location, scheme.apiKeySecurityScheme.name)
        scheme.httpAuthSecurityScheme != null ->
            A2aAuthScheme.Bearer(name).takeIf {
                scheme.httpAuthSecurityScheme.scheme.equals("bearer", ignoreCase = true)
            }
        scheme.oauth2SecurityScheme != null || scheme.openIdConnectSecurityScheme != null ->
            A2aAuthScheme.Bearer(name)
        else -> null
    }
}

private fun schemeOf(name: String, scheme: SecuritySchemeV03): A2aAuthScheme? =
    when (scheme) {
        is SecuritySchemeV03.ApiKey -> apiKeyOf(name, scheme.location, scheme.name)
        is SecuritySchemeV03.Http ->
            A2aAuthScheme.Bearer(name).takeIf { scheme.scheme.equals("bearer", ignoreCase = true) }
        is SecuritySchemeV03.OAuth2,
        is SecuritySchemeV03.OpenIdConnect -> A2aAuthScheme.Bearer(name)
        is SecuritySchemeV03.MutualTls -> null
    }

private fun apiKeyOf(name: String, location: String, headerName: String): A2aAuthScheme? =
    A2aAuthScheme.ApiKey(name, headerName).takeIf {
        location.equals("header", ignoreCase = true) &&
            headerName.isNotEmpty() &&
            headerName.all(::isTokenChar) &&
            headerName.lowercase() !in RESERVED_HEADER_NAMES
    }

/**
 * Header names an API key may never use, lower-cased: the SDK's own, Ktor's unsafe headers, and the
 * proxy and connection headers an engine owns.
 */
private val RESERVED_HEADER_NAMES: Set<String> =
    (listOf(
            HttpHeaders.Authorization,
            HttpHeaders.Host,
            HttpHeaders.ContentType,
            HttpHeaders.ContentLength,
            HttpHeaders.Accept,
            HttpHeaders.Cookie,
            A2A_VERSION_HEADER,
            A2A_EXTENSIONS_HEADER,
            A2A_EXTENSIONS_HEADER_V03,
            HttpHeaders.ProxyAuthorization,
            HttpHeaders.Connection,
            // Hop-by-hop or browser-forbidden: an engine or browser may drop a secret sent in them.
            HttpHeaders.TE,
            "Keep-Alive",
            HttpHeaders.Trailer,
            HttpHeaders.Expect,
            "Proxy-Connection",
            HttpHeaders.Origin,
            HttpHeaders.Referrer,
        ) + HttpHeaders.UnsafeHeadersList)
        .map { it.lowercase() }
        .toSet()

/**
 * The agent's [value] as an error message may quote it, with every one of [secrets] replaced by
 * `[redacted]`.
 *
 * With no secrets it equals [echoed]. Otherwise every character [echoed] would replace (unsafe log
 * characters, tag-block pairs and lone surrogates) is removed first, so a secret split by one is
 * still found, and the result goes through [echoed] last. Exact matches only: a truncated or
 * re-encoded secret, or the tail of a shorter secret that partly overlaps a longer one in the echo,
 * stays visible (plan L7).
 */
internal fun echoedRedacted(value: String?, secrets: List<String>): String? {
    if (secrets.isEmpty() || value == null) return echoed(value)
    var text = withoutHiddenCharacters(value)
    for (secret in secrets.sortedByDescending { it.length }) {
        text = text.replace(secret, "[redacted]")
    }
    return echoed(text)
}

/** [value] without unsafe log characters, tag-block pairs (U+E0000..U+E007F) or lone surrogates. */
private fun withoutHiddenCharacters(value: String): String = buildString {
    var i = 0
    while (i < value.length) {
        val c = value[i]
        val next = value.getOrNull(i + 1)
        if (c.isHighSurrogate() && next != null && next.isLowSurrogate()) {
            val codePoint = (c.code - 0xD800) * 0x400 + (next.code - 0xDC00) + 0x10000
            if (codePoint !in 0xE0000..0xE007F) append(c).append(next)
            i += 2
        } else {
            if (!c.isSurrogate() && !c.isUnsafeInLog()) append(c)
            i++
        }
    }
}
