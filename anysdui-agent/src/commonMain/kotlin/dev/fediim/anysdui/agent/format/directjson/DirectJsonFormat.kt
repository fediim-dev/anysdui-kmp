package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.format.InferenceFormat
import dev.fediim.anysdui.agent.format.InferenceFormatFactory
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonObject

/**
 * Builds the Direct JSON format: A2UI v1.0 messages as JSON between `<a2ui-json>` tags.
 *
 * @param allowedMessages the agent messages the prompt describes; null describes all four.
 * @param progressiveKeys string properties whose unfinished values a streaming parser may return
 *   early as non-final parts; empty turns that off. A processor never returns such parts, so leave
 *   it empty unless a `Parser` is read directly: a non-empty set makes a processor's stream decode
 *   unfinished blocks it then drops.
 * @param referencedDocuments documents a catalog's `$ref` may resolve in, by the exact text the
 *   reference writes before `#` (see [DirectJsonPromptGenerator]). Defaults to
 *   [protocolReferencedDocuments]; a map passed replaces it.
 */
class DirectJsonFormatFactory(
    allowedMessages: List<String>? = null,
    progressiveKeys: Set<String> = emptySet(),
    referencedDocuments: Map<String, JsonObject> = protocolReferencedDocuments,
) : InferenceFormatFactory {
    private val allowedMessages = allowedMessages?.toList()
    private val progressiveKeys = progressiveKeys.toSet()
    private val referencedDocuments = referencedDocuments.toMap()

    /** @throws IllegalArgumentException for an `allowedMessages` the prompt generator refuses. */
    override fun createFormat(
        catalogs: List<RcCatalog>,
        examples: List<List<A2uiMessage>>,
        limits: AgentLimits,
    ): InferenceFormat =
        DirectJsonFormat(
            catalogs.toList(),
            examples,
            allowedMessages,
            progressiveKeys,
            referencedDocuments,
            limits,
        )
}

/**
 * The Direct JSON prompt generator and parser for one set of catalogs; made by
 * [DirectJsonFormatFactory].
 */
class DirectJsonFormat
internal constructor(
    private val catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>>,
    allowedMessages: List<String>?,
    private val progressiveKeys: Set<String>,
    referencedDocuments: Map<String, JsonObject>,
    private val limits: AgentLimits,
) : InferenceFormat {
    override val promptGenerator: PromptGenerator =
        DirectJsonPromptGenerator(catalogs, examples, allowedMessages, referencedDocuments, limits)

    override fun createParser(): Parser = DirectJsonParser(catalogs, progressiveKeys, limits)
}
