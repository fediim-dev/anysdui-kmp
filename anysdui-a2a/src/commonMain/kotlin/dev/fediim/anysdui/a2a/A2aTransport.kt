package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.RendererFunctionResponse
import dev.fediim.anysdui.runtime.SduiTransport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transform
import kotlinx.serialization.json.JsonObject

/**
 * An [SduiTransport] over one [A2aSession], so a `SurfaceHost` renders an A2A agent. [dataModel]
 * maps each `sendDataModel` surface id to its data model; a local `A2uiError` goes to [onEvent],
 * never to the agent, as does every non-A2UI event. [Invariant] The `SurfaceHost` fed from
 * [incoming] must validate STRICT with the registered catalogs: this module cannot see them, and
 * A2A has no AnySDUI server validating in between (RFC-0004 B.3, C6). Such a host refuses an
 * `updateComponents` that carries a component its root does not reach, and one that leaves a
 * dangling child unless it is given a turn signal: wire [onTurnStart] to the host's `beginTurn()`
 * and [onTurnEnd] to its `endTurn()`. [onTurnStart] runs before the first A2UI message of each
 * event, so it must be idempotent; [onTurnEnd] runs on [A2aSessionEvent.TurnEnded] before the event
 * reaches [onEvent], and from [close]. A child may then arrive in a later message of the same turn
 * and is reported only if the turn ends without it. With neither, the host rejects a dangling child
 * at once. An app that only closes the session or stops collecting leaves the host's turn open.
 * Give it `SurfaceHostLimits.A2A` as well: the surface, component, data model and repaint bounds of
 * B.8 need the host's state. [Anti-Pattern] Do not collect [incoming] twice, or share the session
 * or its host with another agent (B.4).
 */
class A2aTransport(
    private val session: A2aSession,
    private val dataModel: () -> Map<String, JsonObject> = { emptyMap() },
    private val onEvent: (A2aSessionEvent) -> Unit = {},
    private val onTurnStart: () -> Unit = {},
    private val onTurnEnd: () -> Unit = {},
) : SduiTransport, AutoCloseable {

    override val incoming: Flow<A2uiMessage> =
        session.events.transform { event ->
            if (event is A2aSessionEvent.A2ui) {
                onTurnStart()
                event.messages.forEach { emit(it) }
            } else {
                if (event is A2aSessionEvent.TurnEnded) onTurnEnd()
                onEvent(event)
            }
        }

    override fun send(message: A2uiMessage) {
        when (message) {
            is Action,
            is CallAgentFunction,
            is RendererFunctionResponse -> session.sendA2ui(listOf(message), dataModel())
            is A2uiError -> onEvent(A2aSessionEvent.A2ui(listOf(message)))
            else -> Unit // Agent-to-renderer messages are never sent back.
        }
    }

    /** Queues the user's [text]; sends queued during a turn go out together as the next one. */
    fun sendText(text: String) = session.sendText(text, dataModel())

    /** Closes the session and the SDK's client, not the app's engine. */
    override fun close() {
        try {
            onTurnEnd()
        } finally {
            session.close()
        }
    }
}
