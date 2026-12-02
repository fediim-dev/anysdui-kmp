package dev.fediim.anysdui.agent.format

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * One way of asking a model for A2UI: the prompt generator that explains the notation and the
 * parser that reads it.
 */
interface InferenceFormat {
    val promptGenerator: PromptGenerator

    /** A new parser for one model turn; its parts are unvalidated (see [Parser]). */
    fun createParser(): Parser
}

/** Builds an [InferenceFormat] for the catalogs negotiated with one renderer. */
interface InferenceFormatFactory {
    /**
     * @param examples Few-shot example turns, each the messages of one turn, rendered in the order
     *   given.
     * @param limits Bounds for the format's parser and prompt generator. Not in the upstream
     *   blueprint.
     */
    fun createFormat(
        catalogs: List<RcCatalog>,
        examples: List<List<A2uiMessage>> = emptyList(),
        limits: AgentLimits = AgentLimits(),
    ): InferenceFormat
}
