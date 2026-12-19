package dev.fediim.anysdui.compose.foundation

import io.ktor.client.HttpClient
import io.ktor.client.engine.js.Js
import io.ktor.client.fetchOptions
import io.ktor.client.plugins.api.createClientPlugin

// No resolution hook in a browser: the address of a host name is not checked here (see
// docs/guides/client/multiple-catalogs.md).
private val browserImageOptions =
    createClientPlugin("AnysduiImageFetchOptions") {
        onRequest { request, _ ->
            request.fetchOptions {
                credentials = "omit".toJsString()
                referrerPolicy = "no-referrer".toJsString()
            }
        }
    }

private val sharedImageHttpClient: HttpClient by lazy {
    HttpClient(Js) {
        imageClientDefaults()
        install(browserImageOptions)
    }
}

internal actual fun imageHttpClient(): HttpClient = sharedImageHttpClient

// No resolution hook in a browser (see the comment above), so no any-https mode.
internal actual val publicHttpsImagesAvailable: Boolean = false
