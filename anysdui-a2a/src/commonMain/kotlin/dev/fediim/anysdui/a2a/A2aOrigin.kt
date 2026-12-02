package dev.fediim.anysdui.a2a

import io.ktor.http.Url
import io.ktor.http.parseUrl

/**
 * Parses an agent or interface URL under RFC-0004 §8.1 and returns the [Url] that is then fetched,
 * so the check and the fetch use one parser.
 *
 * Rejects (`INVALID_ORIGIN`) userinfo, a trailing-dot, percent-encoded or non-ASCII host, a
 * non-dotted-quad IPv4 form (`2130706433`, `0x7f.1`), and control, whitespace or backslash
 * characters. `https` only; `http` only for a loopback host when [allowInsecureLoopback] is set
 * (`INSECURE_TRANSPORT` otherwise). [Invariant] Fails closed: a host this check cannot normalise
 * (IDNA, a non-canonical IPv6 literal) is refused, never passed through. Apps pass IDNA hosts as
 * punycode.
 */
internal fun parseAgentUrl(raw: String, allowInsecureLoopback: Boolean): Url {
    if (raw.any { it.code !in 0x21..0x7E || it == '\\' }) {
        throw A2aException(
            A2aErrorKind.INVALID_ORIGIN,
            "URL has non-ASCII, control, space or backslash characters",
        )
    }
    val authority =
        raw.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isEmpty() || '@' in authority || '%' in authority) {
        throw A2aException(
            A2aErrorKind.INVALID_ORIGIN,
            "URL has no host, or has userinfo or a percent-encoded host",
        )
    }
    val url = parseUrl(raw) ?: throw A2aException(A2aErrorKind.INVALID_ORIGIN, "not a URL")
    val host = url.host.lowercase()
    if (host.isEmpty() || host.endsWith('.') || !isAcceptedHostForm(host)) {
        throw A2aException(A2aErrorKind.INVALID_ORIGIN, "host is not a canonical name or address")
    }
    when (url.protocol.name.lowercase()) {
        "https" -> Unit
        "http" ->
            if (!allowInsecureLoopback || !isLoopbackHost(host)) {
                throw A2aException(
                    A2aErrorKind.INSECURE_TRANSPORT,
                    "http is allowed only to loopback with the development flag on",
                )
            }
        else -> throw A2aException(A2aErrorKind.INVALID_ORIGIN, "scheme must be https")
    }
    return url
}

/** Same scheme, lower-cased host and effective port (the default port made explicit). */
internal fun sameOrigin(a: Url, b: Url): Boolean =
    a.protocol.name.equals(b.protocol.name, ignoreCase = true) &&
        a.host.equals(b.host, ignoreCase = true) &&
        a.port == b.port

/** `localhost`, `127.0.0.0/8` or `::1` (§8.1); `*.localhost` and 10.0.2.2 are not loopback. */
internal fun isLoopbackHost(host: String): Boolean {
    val h = host.lowercase().removePrefix("[").removeSuffix("]")
    return h == "localhost" || h == "::1" || dottedQuad(h)?.first() == 127
}

private fun isAcceptedHostForm(host: String): Boolean {
    if (host.startsWith('[') || ':' in host)
        return true // IPv6 literal, compared as text (fails closed)
    val lastLabel = host.substringAfterLast('.')
    val looksNumeric =
        lastLabel.isNotEmpty() && (lastLabel.all { it.isDigit() } || lastLabel.startsWith("0x"))
    return !looksNumeric || dottedQuad(host) != null
}

/** The four octets of a canonical dotted-quad IPv4 address (no leading zeros), or null. */
private fun dottedQuad(host: String): List<Int>? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    return parts.map { part ->
        if (
            part.isEmpty() ||
                part.length > 3 ||
                !part.all { it.isDigit() } ||
                (part.length > 1 && part[0] == '0')
        ) {
            return null
        }
        part.toInt().takeIf { it <= 255 } ?: return null
    }
}
