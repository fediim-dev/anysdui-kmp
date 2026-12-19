package dev.fediim.anysdui.transport.ktor

import io.ktor.client.engine.HttpClientEngine

internal actual fun platformPinnedEngine(pin: ByteArray): HttpClientEngine {
    throw UnsupportedOperationException("a browser cannot pin a TLS key")
}
