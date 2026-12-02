package dev.fediim.anysdui.a2a

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.statement.HttpResponse
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable

/**
 * The SDK's own client over the app's [engine] (RFC-0004 B.7): redirects are never followed and
 * statuses are checked by the caller. No request timeout is set, because it would end a healthy
 * stream; the socket timeout is the SSE idle bound, which also replaces an engine's shorter default
 * (OkHttp's 10 s read timeout). Whole non-streaming calls are bounded by `withTimeout`. [Invariant]
 * Closing the returned client does not close [engine], which stays the app's.
 */
internal fun a2aHttpClient(engine: HttpClientEngine, limits: A2aLimits): HttpClient =
    HttpClient(engine) {
        followRedirects = false
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = limits.connectTimeoutMs
            socketTimeoutMillis = maxOf(limits.sseIdleTimeoutMs, limits.readTimeoutMs)
        }
    }

/**
 * Throws `INVALID_HEADER` unless [name] is an RFC 9110 token and neither part holds CR or LF; never
 * strips.
 */
internal fun requireValidHeader(name: String, value: String) {
    if (name.isEmpty() || !name.all(::isTokenChar) || '\r' in value || '\n' in value) {
        throw A2aException(
            A2aErrorKind.INVALID_HEADER,
            "header name is not a token, or a header has CR or LF",
        )
    }
}

/** Adds a header after [requireValidHeader]. */
internal fun HttpRequestBuilder.checkedHeader(name: String, value: String) {
    requireValidHeader(name, value)
    headers.append(name, value)
}

/**
 * Throws unless [response] is 2xx: a 3xx, or status 0 (a browser `opaqueredirect`), is `REDIRECT`;
 * anything else is `HTTP_STATUS` naming the code only, never the agent's body.
 */
internal fun requireSuccess(response: HttpResponse) {
    val code = response.status.value
    when {
        code == 0 || code in 300..399 ->
            throw A2aException(A2aErrorKind.REDIRECT, "agent answered with a redirect ($code)")
        code !in 200..299 ->
            throw A2aException(A2aErrorKind.HTTP_STATUS, "agent answered HTTP $code")
    }
}

/**
 * Reads [channel] to the end, throwing `TOO_LARGE` as soon as it passes [maxBytes]; never trusts
 * Content-Length.
 */
internal suspend fun readBounded(channel: ByteReadChannel, maxBytes: Int): ByteArray {
    val out = ArrayList<ByteArray>()
    var total = 0
    val buffer = ByteArray(8 * KIB)
    while (true) {
        val read = channel.readAvailable(buffer, 0, buffer.size)
        if (read < 0) break
        if (read == 0) continue
        total += read
        if (total > maxBytes)
            throw A2aException(A2aErrorKind.TOO_LARGE, "response body over $maxBytes bytes")
        out += buffer.copyOf(read)
    }
    val result = ByteArray(total)
    var offset = 0
    for (chunk in out) {
        chunk.copyInto(result, offset)
        offset += chunk.size
    }
    return result
}

/**
 * On JS and Wasm, sends the request with fetch `credentials: "omit"`, so the browser adds no
 * cookies or HTTP auth (RFC-0004 B.7); a no-op elsewhere.
 */
internal expect fun HttpRequestBuilder.omitBrowserCredentials()

internal fun isTokenChar(c: Char): Boolean =
    c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "!#$%&'*+-.^_`|~"
