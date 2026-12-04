package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.validation.SduiDiagnostics

/**
 * Host or component code that sees an event action before it is sent to the agent.
 *
 * Install one for a whole host with [SurfaceHost.actionInterceptors], or around a component's
 * children with [RenderScope.WithActionInterceptor].
 *
 * [Invariant] Runs synchronously on the thread that invoked the action lambda (the UI thread for a
 * click), for `event` actions only; a `functionCall` action passes no interceptor. [Anti-Pattern]
 * Blocking, or waiting for a user's answer: return `null` and send the action later through the
 * transport. An action sent that way passes no interceptor.
 */
public fun interface ActionInterceptor {
    /**
     * Returns the action to pass on, or `null` to consume it.
     *
     * [Invariant] The returned action goes to the next interceptor and then to the transport as it
     * is: nothing validates a changed one, so added `context` entries are sent. [Invariant] A
     * `null` result ends the chain: no later interceptor runs and nothing is sent. Throwing does
     * the same and reports one [SduiDiagnostics] message; a `CancellationException` is not reported
     * and is rethrown to the code that invoked the action.
     */
    public fun intercept(action: Action): Action?
}
