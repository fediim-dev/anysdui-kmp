package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.*
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.*

/**
 * Offline transport playing pre-loaded JSON fixture strings in sequence. Tracks the newest 256
 * outbound messages in [sentMessages] and responds dynamically to support offline interactive
 * demos: `increment` bumps `/counter/value`, and `submitForm` writes `"Submitted"` to
 * `/form/status`. Other actions get no reply.
 */
public class FixtureTransport(
    private val fixtures: List<String>,
    private val onMessageSent: ((A2uiMessage) -> Unit)? = null,
) : SduiTransport {

    private val _sentMessages = SentMessageLog()
    /**
     * A snapshot of the messages sent so far, oldest first; the log is capped, see
     * [SentMessageLog].
     */
    public val sentMessages: List<A2uiMessage>
        get() = _sentMessages.toList()

    private val dynamicIncoming = MutableSharedFlow<A2uiMessage>(extraBufferCapacity = 64)

    override val incoming: Flow<A2uiMessage> = flow {
        val json = A2uiJson
        fixtures.forEach { fixtureJson ->
            // Before the decoder, which recurses once per level (#387).
            if (exceedsJsonDepth(fixtureJson)) {
                SduiDiagnostics.report(
                    "AnySDUI: FixtureTransport skipped a fixture nested deeper than $MAX_JSON_DEPTH levels"
                )
                return@forEach
            }
            val messages: List<A2uiMessage> =
                try {
                    // A fixture could be a single message object, or a list of messages.
                    val element = json.parseToJsonElement(fixtureJson)
                    if (element is JsonArray) {
                        element.map { json.decodeFromJsonElement(A2uiMessageSerializer, it) }
                    } else {
                        listOf(json.decodeFromString(A2uiMessageSerializer, fixtureJson))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    SduiDiagnostics.report(
                        "AnySDUI: FixtureTransport failed to parse fixture JSON: ${e.message}"
                    )
                    return@forEach
                }
            messages.forEach {
                emit(it)
                delay(50)
            }
        }
        dynamicIncoming.collect { emit(it) }
    }

    /**
     * Records [message] and plays the scripted reply, if it has one.
     *
     * [Invariant] No outbound message is queued, a fixture has no peer; [sentMessages] keeps the
     * newest 256 (oldest first), and `onMessageSent` runs on the calling thread, which can be any
     * thread.
     */
    override fun send(message: A2uiMessage) {
        _sentMessages.add(message)
        onMessageSent?.invoke(message)

        // Scripted response for counter increment
        if (message is Action && message.name == "increment") {
            val currentVal = message.context["/counter/value"]?.jsonPrimitive?.intOrNull ?: 0
            val newVal = currentVal + 1
            val updateMsg =
                UpdateDataModel(
                    surfaceId = message.surfaceId,
                    path = "/counter/value",
                    value = JsonPrimitive(newVal),
                )
            dynamicIncoming.tryEmit(updateMsg)
        }

        // Scripted reply to a form submission: actions are fire-and-forget, so the agent answers
        // with a data write.
        if (message is Action && message.name == "submitForm") {
            dynamicIncoming.tryEmit(
                UpdateDataModel(
                    surfaceId = message.surfaceId,
                    path = "/form/status",
                    value = JsonPrimitive("Submitted"),
                )
            )
        }
    }
}
