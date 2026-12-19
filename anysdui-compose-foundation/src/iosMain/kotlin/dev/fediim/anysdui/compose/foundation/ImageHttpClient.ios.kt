package dev.fediim.anysdui.compose.foundation

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

// No resolution hook on this engine: the address of a host name is not checked here (see
// docs/guides/client/multiple-catalogs.md).
private val sharedImageHttpClient: HttpClient by lazy {
    HttpClient(Darwin) {
        imageClientDefaults()
        engine {
            configureSession {
                HTTPCookieStorage = null
                HTTPShouldSetCookies = false
                URLCredentialStorage = null
                URLCache = null
            }
        }
    }
}

internal actual fun imageHttpClient(): HttpClient = sharedImageHttpClient

// No resolution hook on this engine (see the comment above), so no any-https mode.
internal actual val publicHttpsImagesAvailable: Boolean = false
