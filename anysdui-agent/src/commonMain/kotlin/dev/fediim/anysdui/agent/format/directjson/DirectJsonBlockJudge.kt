package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.protocol.A2uiMessage

/** What a [BlockJudge] is asked to judge. */
internal enum class JudgeKind {
    /**
     * The messages of a block still open that closed in one call, before the block's closing tag.
     */
    OPEN_GROUP,

    /**
     * The messages a block's closing tag returns; empty when every message was returned earlier,
     * which also tells the judge that the block has ended.
     */
    CLOSING_GROUP,

    /** The one `updateComponents` message of an open block, cut after its last closed component. */
    CLOSED_COMPONENTS,
}

/**
 * Judges messages before the streaming reader returns them, so that it can skip the rest of a block
 * that is refused while it is still open.
 */
internal fun interface BlockJudge {
    /**
     * The refusal of [messages], or null when they are accepted. [Invariant] Never throws for a
     * refused message.
     */
    fun judge(messages: List<A2uiMessage>, kind: JudgeKind): IllegalArgumentException?
}
