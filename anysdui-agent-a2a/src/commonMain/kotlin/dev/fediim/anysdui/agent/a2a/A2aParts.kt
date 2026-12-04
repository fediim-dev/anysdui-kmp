package dev.fediim.anysdui.agent.a2a

import dev.fediim.anysdui.a2a.model.PartV03
import dev.fediim.anysdui.a2a.model.PartV10
import dev.fediim.anysdui.a2a.model.a2uiPartV10
import dev.fediim.anysdui.a2a.model.a2uiPartsV03
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart

/**
 * The parts of an A2A 1.0 message for what `A2uiRequestProcessor.parseResponse` or one
 * `A2uiResponseStream` call returned, in order: text as a text part, each A2UI block as one data
 * part holding its messages.
 *
 * An A2UI part with no message (an empty block) is left out. Text is the model's, unescaped.
 * [Anti-Pattern] Pass parts from the processor or its stream only: a raw `Parser`'s parts are
 * unvalidated. For a stream, send what each `accept` call returned even when a later call throws,
 * or drop the processor: the surfaces of the parts already returned are remembered.
 *
 * @throws IllegalArgumentException for an A2UI part with `isFinal = false`, which only a raw
 *   `Parser` returns; nothing is converted then.
 */
fun List<ResponsePart>.toA2aPartsV10(): List<PartV10> =
    checked().mapNotNull { part ->
        when (part) {
            is TextPart -> PartV10(text = part.text)
            is A2uiPart -> part.a2ui.takeIf { it.isNotEmpty() }?.let(::a2uiPartV10)
        }
    }

/**
 * As [toA2aPartsV10] for A2A 0.3, where a data part holds one object: an A2UI block becomes one
 * data part per message. Text is the model's, unescaped; pass parts from the processor or its
 * stream only.
 *
 * @throws IllegalArgumentException for an A2UI part with `isFinal = false`; nothing is converted
 *   then.
 */
fun List<ResponsePart>.toA2aPartsV03(): List<PartV03> =
    checked().flatMap { part ->
        when (part) {
            is TextPart -> listOf(PartV03.Text(part.text))
            is A2uiPart -> a2uiPartsV03(part.a2ui)
        }
    }

private fun List<ResponsePart>.checked(): List<ResponsePart> {
    require(none { it is A2uiPart && !it.isFinal }) {
        "An unfinished A2UI part cannot be sent: it was not validated. Use A2uiRequestProcessor or its stream."
    }
    return this
}
