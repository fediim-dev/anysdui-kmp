package dev.fediim.anysdui.agent.parser

import dev.fediim.anysdui.protocol.A2uiMessage

/**
 * One piece of a parsed model response, in the order the model wrote it: conversational text or
 * A2UI messages.
 */
sealed interface ResponsePart

/**
 * One piece of a tokenized, not yet compiled response: conversational text or the raw content of a
 * payload block.
 */
sealed interface RawPart

/** Conversational text meant for the user. */
data class TextPart(val text: String) : ResponsePart, RawPart

/** The content of one payload block exactly as the model wrote it, sentinel tags removed. */
data class RawA2uiPart(val a2uiRaw: String) : RawPart

/** @property isFinal False when the part was cut off by the end of a stream that is still open. */
data class RawResponsePart(val part: RawPart, val isFinal: Boolean = true)

/**
 * Messages compiled from one payload block.
 *
 * [Invariant] Unvalidated when it comes from a [Parser]; only the request processor returns
 * validated parts.
 *
 * A stream may return the messages of one block over several parts, each message in the call where
 * it closes.
 *
 * @property isFinal False when a streaming parser read the messages from a block that is not closed
 *   yet and healed it so that it decodes; such a part holds the messages not yet returned final,
 *   and may be re-emitted, longer, as the block grows. Not in the upstream blueprint.
 */
data class A2uiPart(val a2ui: List<A2uiMessage>, val isFinal: Boolean = true) : ResponsePart
