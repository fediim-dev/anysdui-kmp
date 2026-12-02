package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.serialization.json.JsonElement

/**
 * Writes [value] into the data model at [path] on behalf of the user-activated action that is
 * running this coroutine, resolving [path] as the action's scope resolves a bound path. A [value]
 * that is a member of an object argument the action wrote inline is evaluated inside the action's
 * run (a binding is read from the published model; a call, local or routed to the agent, is awaited
 * and counted in the run's step and function caps); any other value, such as a member of a bound
 * object or of a call's result, is data and is written unchanged.
 *
 * [Invariant] Returns false and writes nothing when the coroutine carries no [UserActivation], when
 * the activation's surface is not one of this host's, when the action has no render scope, or when
 * [value] evaluates to no value (a failed or stopped call). A relative path is under the action's
 * template row and an absolute path names the data model's root. The scope's write rules and the
 * data model's caps and `maxDataModelBytes` apply, so a refused write returns false. [Anti-Pattern]
 * Calling it from a coroutine a handler left running: the activation stays with the child.
 */
@AnysduiInternalApi
public suspend fun SurfaceHost.writeFromAction(path: String, value: JsonElement): Boolean {
    val activation = currentCoroutineContext()[UserActivation] ?: return false
    val scope = activation.scope ?: return false
    if (getSurface(activation.surface.surfaceId) !== activation.surface) return false
    val resolved = activation.evaluate(value) ?: return false
    return scope.writeScopedBounded(path, resolved)
}
