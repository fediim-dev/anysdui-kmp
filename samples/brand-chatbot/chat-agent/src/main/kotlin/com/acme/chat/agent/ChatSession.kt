package com.acme.chat.agent

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.processor.A2uiGenerator
import dev.fediim.anysdui.agent.processor.A2uiRendererCapabilities
import dev.fediim.anysdui.agent.processor.A2uiRequestProcessor
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.agent.validation.toPromptText
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.Action
import kotlinx.serialization.json.JsonObject

private const val BRAND_PREAMBLE =
    "You are the Acme shop assistant. Answer in one or two friendly sentences, then show the UI " +
        "with the components below. Each tapped button or product arrives as a user turn that " +
        "starts with: User tapped."

private const val MAX_USER_CHARS = 4_000
private const val MAX_HISTORY_TURNS = 20

private const val APOLOGY = "Sorry, I could not put that on screen. Could you ask in other words?"

/**
 * One conversation with one renderer: the renderer's capabilities fix the catalogs, the history
 * grows by one user turn and one assistant turn per answer.
 *
 * [Invariant] An answer holds only text and A2UI the SDK validated. A refused answer gets exactly
 * one repair call, with the refusal as a user turn; a second refusal or an unreadable answer gives
 * a single apology text instead. A model call that throws propagates, and the history stays as it
 * was. User text is cut at 4,000 characters, and only the newest 20 turns of history go to the
 * model. Not thread-safe.
 *
 * @throws dev.fediim.anysdui.agent.catalog.A2uiCatalogException from the constructor when
 *   [capabilitiesJson] cannot be read or names no catalog [generator] holds.
 */
class ChatSession(
    generator: A2uiGenerator,
    private val model: ChatModel,
    capabilitiesJson: String,
    private val limits: AgentLimits,
) {
    private val processor =
        generator.createProcessor(A2uiRendererCapabilities.fromJson(capabilitiesJson, limits))
    private val systemPrompt = BRAND_PREAMBLE + "\n\n" + processor.promptSnippet
    private val history = mutableListOf<ChatTurn>()

    suspend fun onUserText(text: String): List<ResponsePart> = answer(text)

    /**
     * Turns the tapped [action] (the A2UI `action` message as JSON) into the user turn `User tapped
     * "<name>" <context JSON>` and answers it.
     *
     * @throws IllegalArgumentException when [action] is not an A2UI action message.
     */
    suspend fun onAction(action: JsonObject): List<ResponsePart> {
        val tapped =
            A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, action) as? Action
                ?: throw IllegalArgumentException("The frame is not an A2UI action message")
        return answer("User tapped \"${tapped.name}\" ${tapped.context}")
    }

    /**
     * Reads a streamed model answer chunk by chunk through [A2uiRequestProcessor.createStream].
     *
     * [Invariant] Emits text parts as chunks arrive and each A2UI message once it has closed and
     * been validated, so a block's messages may come over several parts.
     */
    fun parseStreamedReply(chunks: Iterable<String>): List<ResponsePart> {
        val stream = processor.createStream()
        return buildList {
            for (chunk in chunks) addAll(stream.accept(chunk))
            addAll(stream.finish())
        }
    }

    private suspend fun answer(userText: String): List<ResponsePart> {
        // Bounded input: long user text is cut, and only the newest turns go to the model.
        val asked =
            history.takeLast(MAX_HISTORY_TURNS) + ChatTurn(Role.User, userText.take(MAX_USER_CHARS))
        var recorded = model(systemPrompt, asked)
        val firstReply = recorded
        fun apologise(): List<ResponsePart> {
            recorded = APOLOGY
            return listOf(TextPart(APOLOGY))
        }
        val parts =
            try {
                processor.parseResponse(firstReply)
            } catch (refused: A2uiValidationException) {
                val hint =
                    refused.readable.toPromptText(limits).ifBlank {
                        refused.errors.toPromptText(limits)
                    }
                val repair =
                    asked + ChatTurn(Role.Assistant, firstReply) + ChatTurn(Role.User, hint)
                recorded = model(systemPrompt, repair)
                try {
                    processor.parseResponse(recorded)
                } catch (_: A2uiValidationException) {
                    apologise()
                } catch (_: A2uiParseException) {
                    apologise()
                }
            } catch (_: A2uiParseException) {
                apologise()
            }
        history += asked.last()
        history += ChatTurn(Role.Assistant, recorded)
        return parts
    }
}
