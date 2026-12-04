package smoke

import dev.fediim.anysdui.runtime.SduiTransport
import dev.fediim.anysdui.transport.ktor.WebSocketTransport

/**
 * Compiles only if `dev.fediim:anysdui-transport-ktor` brings `WebSocketTransport` and, through its
 * `api` dependencies, the runtime's `SduiTransport` and the Ktor client its constructor names
 * (#902).
 */
fun smokeTransport(): SduiTransport =
    WebSocketTransport(
        host = "localhost",
        port = 8080,
        supportedCatalogIds = listOf("urn:anysdui:publishing-smoke"),
    )
