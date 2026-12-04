package dev.fediim.anysdui.transport.ktor

import dev.fediim.anysdui.runtime.diagnosticText

/** The shortest configured header value [connectFailureMessage] looks for in a failure text. */
internal const val MIN_GUARDED_HEADER_VALUE_CHARS: Int = 8

/** The text of [WebSocketConnectionState.Failed] replacing one that repeated a header value. */
internal const val HEADER_VALUE_IN_FAILURE: String =
    "The connection failed; the failure text repeated a configured header value and is not shown."

/** The handshake status as OkHttp ("but was '302 Found'") and Ktor ("but was 302") word it. */
private val HANDSHAKE_STATUS_302 = Regex("but was '?302(?!\\d)")

/**
 * The text of [WebSocketConnectionState.Failed] for a connection attempt that threw: [rawMessage]
 * is the exception's message and [exceptionName] its class name, used when the message is blank. A
 * message it passes on is cut after 512 characters and ends in `…` then, with control and format
 * characters replaced. A message that would be passed on and contains any of [headerValues] (as
 * sent: cleaned like the request's) of at least [MIN_GUARDED_HEADER_VALUE_CHARS] characters gives
 * [HEADER_VALUE_IN_FAILURE] instead; the whole raw text is searched, before the cut. Exact matches
 * only.
 *
 * [Invariant] The redirect diagnostic is given only for a message that holds `but was 302` or `but
 * was '302` with no digit after it, as the Ktor and OkHttp handshake errors do; a 302 elsewhere in
 * the message, such as in a port number, is not one.
 */
internal fun connectFailureMessage(
    rawMessage: String?,
    exceptionName: String?,
    host: String,
    port: Int,
    hasCloudflareClientId: Boolean,
    headerValues: Collection<String> = emptyList(),
): String {
    val rawMsg = rawMessage?.trim()
    return when {
        rawMsg != null && rawMsg.contains("Connection refused", ignoreCase = true) ->
            "Connection refused (server not reachable on $host:$port)"
        rawMsg != null && HANDSHAKE_STATUS_302.containsMatchIn(rawMsg) ->
            if (hasCloudflareClientId) {
                "HTTP 302 redirect: Cloudflare Access rejected credentials. Verify CF-Access-Client-Id and Client Secret."
            } else {
                "HTTP 302 redirect: Cloudflare Access or proxy intercepted the connection. Provide Service Token credentials or ensure /a2ui is bypassed."
            }
        !rawMsg.isNullOrBlank() ->
            if (repeatsHeaderValue(rawMsg, headerValues)) HEADER_VALUE_IN_FAILURE
            else diagnosticText(rawMsg)
        else -> exceptionName ?: "Connection failed"
    }
}

/**
 * The text of [WebSocketConnectionState.Failed] for a server `helloErr` whose message is
 * [serverMessage]: `Server refused the connection.` when it is blank; [HEADER_VALUE_IN_FAILURE]
 * when the raw text holds any of [headerValues] of at least [MIN_GUARDED_HEADER_VALUE_CHARS]
 * characters; else `Server refused the connection: ` and the trimmed text, cut as
 * [connectFailureMessage] cuts. [Invariant] Never rewritten into a network diagnostic.
 */
internal fun helloErrFailureMessage(
    serverMessage: String,
    headerValues: Collection<String> = emptyList(),
): String =
    when {
        serverMessage.isBlank() -> "Server refused the connection."
        repeatsHeaderValue(serverMessage, headerValues) -> HEADER_VALUE_IN_FAILURE
        else -> "Server refused the connection: " + diagnosticText(serverMessage.trim())
    }

private fun repeatsHeaderValue(text: String, values: Collection<String>): Boolean = values.any {
    it.length >= MIN_GUARDED_HEADER_VALUE_CHARS && text.contains(it)
}
