package dev.fediim.anysdui.validation

private const val MAX_HOST_CHARS = 253
private const val MAX_URL_CHARS = 8192

/**
 * The lower-case `host` or `host:port` of a URL `openUrl` may hand off, or null for any other text.
 *
 * [Invariant] Accepts only an absolute `http://` or `https://` URL of at most 8 192 characters,
 * made of printable ASCII without backslashes, with no userinfo, a host of non-empty labels of
 * ASCII letters, digits and inner `-`, and a port absent or 1–65535 without a leading zero. The
 * result is therefore plain ASCII and safe to show. [Invariant] The shown host is the one a browser
 * opens: a host whose last label is a number (`2130706433`, `0x7f.1`, `1.1`) is refused unless it
 * is a dotted quad of four decimal numbers 0–255 without leading zeros, because browsers rewrite
 * the other forms to a different address. [Invariant] Stricter than RFC-0004 A.7.2 in two places: a
 * relative URL is refused on every target, the web included, and a non-ASCII host is refused rather
 * than shown in punycode. An `xn--` label is shown as written. Loopback and private addresses are
 * not refused.
 */
fun urlHandOffHost(url: String): String? {
    if (url.length > MAX_URL_CHARS || url.any { it <= ' ' || it >= '\u007f' || it == '\\' })
        return null
    val rest =
        when {
            url.startsWith("https://", ignoreCase = true) -> url.substring(8)
            url.startsWith("http://", ignoreCase = true) -> url.substring(7)
            else -> return null
        }
    val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
    if ('@' in authority) return null
    val host = authority.substringBefore(':')
    if (host.isEmpty() || host.length > MAX_HOST_CHARS) return null
    if (!host.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '-' })
        return null
    val labels = host.split('.')
    if (labels.any { it.isEmpty() || it.startsWith('-') || it.endsWith('-') }) return null
    val last = labels.last()
    if (last.all { it in '0'..'9' } || last.startsWith("0x", ignoreCase = true)) {
        val quad =
            labels.size == 4 &&
                labels.all { label ->
                    label.length <= 3 &&
                        label.all { it in '0'..'9' } &&
                        (label == "0" || !label.startsWith('0')) &&
                        label.toInt() <= 255
                }
        if (!quad) return null
    }
    if (':' !in authority) return host.lowercase()
    val port = authority.substringAfter(':')
    if (
        port.isEmpty() ||
            port.length > 5 ||
            port.startsWith('0') ||
            !port.all { it in '0'..'9' } ||
            port.toInt() > 65535
    )
        return null
    return "${host.lowercase()}:$port"
}
