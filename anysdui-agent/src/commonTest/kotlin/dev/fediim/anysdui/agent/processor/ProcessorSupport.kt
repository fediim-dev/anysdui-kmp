package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.format.InferenceFormat
import dev.fediim.anysdui.agent.format.InferenceFormatFactory
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.parser.RawResponsePart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.agent.validation.card
import dev.fediim.anysdui.agent.validation.component
import dev.fediim.anysdui.agent.validation.create
import dev.fediim.anysdui.agent.validation.inCatalog
import dev.fediim.anysdui.agent.validation.text
import dev.fediim.anysdui.agent.validation.update
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.builtins.ListSerializer

/** [messages] as a model writes them: one Direct JSON block. */
internal fun block(vararg messages: A2uiMessage): String =
    "<a2ui-json>" +
        A2uiJson.encodeToString(ListSerializer(A2uiMessageSerializer), messages.toList()) +
        "</a2ui-json>"

/** Creates surface `s1`: a card around a text. */
internal val createS1: A2uiMessage = create("s1", card("root", "a"), text("a"))

/** Refused only by a validator that holds `s1`: it has a tree in which `missing` is not found. */
internal val probe: A2uiMessage = update("s1", card("root", "missing").inCatalog())

/** Refused by any validator: no catalog declares `Nope`. */
internal val invalid: A2uiMessage = update("s1", component("x", "Nope"))

internal fun part(vararg messages: A2uiMessage, isFinal: Boolean = true) =
    A2uiPart(messages.toList(), isFinal)

/** A list that hands out [first] and throws when read further, as a lazy parser result could. */
internal fun thenThrows(first: ResponsePart): List<ResponsePart> =
    object : AbstractList<ResponsePart>() {
        override val size: Int
            get() = 2

        override fun get(index: Int): ResponsePart =
            if (index == 0) first else throw IllegalStateException("the parser broke")
    }

/**
 * A format whose parsers do what the test scripts: every `parseResponse`, `parseChunk` and
 * `finishChunks` call takes the next of [script] in order, whichever parser instance receives it.
 */
internal class ScriptedFormat(
    private val streams: Boolean,
    vararg script: () -> List<ResponsePart>,
) : InferenceFormatFactory, InferenceFormat {
    private val script = ArrayDeque(script.toList())
    var formatsCreated = 0
        private set

    override fun createFormat(
        catalogs: List<RcCatalog>,
        examples: List<List<A2uiMessage>>,
        limits: AgentLimits,
    ): InferenceFormat {
        formatsCreated++
        return this
    }

    override val promptGenerator: PromptGenerator = PromptGenerator { "scripted" }

    override fun createParser(): Parser =
        object : Parser {
            override fun hasFormatContent(content: String, complete: Boolean): Boolean = false

            override fun wrap(blocks: List<RawResponsePart>): String = ""

            override fun unwrap(content: String): List<RawResponsePart> = emptyList()

            override fun compile(formatContent: String): List<A2uiMessage> = emptyList()

            override fun decompile(a2uiPayload: List<A2uiMessage>): String = ""

            override val supportsStreaming: Boolean
                get() = streams

            override fun parseResponse(content: String, wrapped: Boolean): List<ResponsePart> =
                script.removeFirst()()

            override fun parseChunk(chunk: String, wrapped: Boolean): List<ResponsePart> =
                script.removeFirst()()

            override fun finishChunks(): List<ResponsePart> = script.removeFirst()()
        }
}
