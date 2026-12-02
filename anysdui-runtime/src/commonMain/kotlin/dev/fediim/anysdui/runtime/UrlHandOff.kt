package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Marks the coroutine the runtime starts for a local function called from a user-activated action,
 * and names the [surface] the action belongs to. [evaluate] evaluates a member of an object
 * argument the action wrote inline, inside the action's run (a binding read from the published
 * model, a call awaited and counted in the run's caps), null when the run fails or stops; any other
 * value is data and comes back unchanged.
 *
 * [Invariant] Created only by [runImperative] for an invocation compiled code declared a user
 * gesture; nothing in a message, component or data model can put it in a coroutine context.
 * [Anti-Pattern] Launching work from a handler and treating the child as user-activated later:
 * children inherit this element, so a handler that keeps a coroutine running keeps the activation
 * with it.
 */
internal class UserActivation(
    val surface: SurfaceState,
    val scope: RenderScope?,
    val evaluate: suspend (JsonElement) -> JsonElement?,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<UserActivation>
}

/**
 * A link waiting for the user's confirmation: the destination [host] to show, and [open], which
 * hands the URL to the platform.
 */
internal class UrlHandOff(val host: String, val open: () -> Unit) {
    /** The prompt's text; names [host] and nothing else from the URL. */
    val message: String
        get() = "Open a link to $host?"
}

/**
 * Makes [offer] the surface's pending hand-off; false, changing nothing, while another one is
 * pending.
 *
 * [Invariant] A pending hand-off is never replaced, so the host the user confirms is the one first
 * shown.
 */
internal fun SurfaceState.offerUrlHandOff(offer: UrlHandOff): Boolean {
    if (pendingUrlHandOff != null) return false
    pendingUrlHandOff = offer
    return true
}

/**
 * Ends [offer] if it is still the surface's pending hand-off: clears it and, when [confirmed],
 * opens it once. A stale offer (already settled, or its surface re-created or deleted) opens
 * nothing.
 */
internal fun SurfaceState.settleUrlHandOff(offer: UrlHandOff, confirmed: Boolean) {
    if (pendingUrlHandOff !== offer) return
    pendingUrlHandOff = null
    if (!confirmed) return
    runCatching { offer.open() }
        .onFailure {
            SduiDiagnostics.report("AnySDUI: the urlOpener failed; the link was not opened.")
        }
}

/**
 * Runs `openUrl` for the link [destination] drawn in [node] (the basic `Text` or the Markdown
 * component), as a user activation: the surface shows the destination host and the link opens only
 * when the user confirms (RFC-0004 A.7.2).
 *
 * [Invariant] Called only from a link's click listener, which the user's own input invokes.
 * [Invariant] Resolves `openUrl` in the catalog [node] names (its `catalogId`), else the surface's,
 * as an action written on that node would. A host that cannot run it shows and opens nothing and
 * reports one diagnostic.
 */
@AnysduiInternalApi
public fun RenderScope.openUrlFromLink(node: ComponentNode, destination: String) {
    val call = buildJsonObject {
        putJsonObject("functionCall") {
            put("@call", "openUrl")
            (node["@catalogId"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.let { put("catalogId", it.content) }
            putJsonObject("args") { put("url", destination) }
        }
    }
    action(node, "text", call, userActivated = true)()
}
