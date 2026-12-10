package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.coroutines.cancel

/**
 * Renders the surface that the raw A2UI JSON [jsonMessages] build, for a Compose preview or a
 * screenshot test. Display-only: it has no transport and the surface cannot call an agent.
 *
 * The messages are applied in order to a [ValidationMode.STRICT] host, so each passes the same
 * ingress rules as [SurfaceHost.apply]; there is no mode parameter. [Invariant] A surface that is
 * not fully applied never renders: the first refusal is thrown, so no half-applied surface shows
 * silently.
 *
 * The host is rebuilt when [registrations] or [jsonMessages] change by equality, and its scope is
 * cancelled when they change or the composition is left. [Anti-Pattern] A new [registrations] list
 * on every recomposition rebuilds the host each time; hold it in a stable value.
 *
 * @throws IllegalArgumentException if a message does not decode (the text names its index), if none
 *   of the messages is a `createSurface` message, if [registrations] is empty, or if the STRICT
 *   host refuses a message (the text names the first error's code and message and the number of
 *   errors).
 */
@Composable
public fun SduiPreviewSurface(
    registrations: List<CatalogRegistration<CatalogRenderer>>,
    jsonMessages: List<String>,
) {
    val host =
        remember(registrations, jsonMessages) { previewSurfaceHost(registrations, jsonMessages) }
    DisposableEffect(host) { onDispose { host.coroutineScope.cancel() } }
    SduiSurface(host)
}

internal fun previewSurfaceHost(
    registrations: List<CatalogRegistration<CatalogRenderer>>,
    jsonMessages: List<String>,
): SurfaceHost {
    val messages: List<A2uiMessage> = jsonMessages.mapIndexed { index, text ->
        try {
            A2uiJson.decodeFromString(A2uiMessageSerializer, text)
        } catch (e: Exception) {
            throw IllegalArgumentException("Message $index does not decode: ${e.message}", e)
        }
    }
    require(messages.any { it is CreateSurface }) {
        "A createSurface message is required to preview a surface."
    }
    val host = SurfaceHost(registrations, validationMode = ValidationMode.STRICT)
    try {
        messages.forEach { host.apply(it) }
        val errors = host.emittedErrors
        require(errors.isEmpty()) {
            val first = errors.first()
            "STRICT host refused ${errors.size} message(s); first: ${first.code}: ${first.message}"
        }
    } catch (e: Throwable) {
        host.coroutineScope.cancel()
        throw e
    }
    return host
}
