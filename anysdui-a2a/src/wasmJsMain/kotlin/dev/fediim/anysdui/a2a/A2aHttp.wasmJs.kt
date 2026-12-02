package dev.fediim.anysdui.a2a

import io.ktor.client.fetchOptions
import io.ktor.client.request.HttpRequestBuilder

internal actual fun HttpRequestBuilder.omitBrowserCredentials() {
    fetchOptions { credentials = "omit".toJsString() }
}
