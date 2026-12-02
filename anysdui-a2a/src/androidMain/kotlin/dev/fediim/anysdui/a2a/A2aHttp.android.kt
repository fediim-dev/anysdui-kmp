package dev.fediim.anysdui.a2a

import io.ktor.client.request.HttpRequestBuilder

internal actual fun HttpRequestBuilder.omitBrowserCredentials() = Unit
