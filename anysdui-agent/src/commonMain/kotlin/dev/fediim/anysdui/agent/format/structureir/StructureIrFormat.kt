package dev.fediim.anysdui.agent.format.structureir

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.format.InferenceFormat
import dev.fediim.anysdui.agent.format.InferenceFormatFactory
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * Builds the declarative Structure IR [InferenceFormat]: prompts teaching nested Structure IR with
 * `$bind`, `$event`, `$role`, and `$composite` directives, paired with an atomic parser backed by
 * [dev.fediim.anysdui.agent.compile.StructureCompiler].
 *
 * [Invariant] Opt-in format leaving `DirectJsonFormatFactory` as `A2uiGenerator`'s default.
 *
 * reversible · confirm at the tag gate
 */
class StructureIrFormatFactory(
    private val compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    private val preserveExplicitIds: Boolean = true,
    baseMessages: List<A2uiMessage> = emptyList(),
) : InferenceFormatFactory {
    internal val baseMessages: List<A2uiMessage> = baseMessages.toList()

    /**
     * Creates a [StructureIrFormat] bound to [catalogs], [examples], and [limits].
     *
     * @throws dev.fediim.anysdui.agent.catalog.A2uiCatalogException when [catalogs] is empty or
     *   invalid.
     */
    override fun createFormat(
        catalogs: List<RcCatalog>,
        examples: List<List<A2uiMessage>>,
        limits: AgentLimits,
    ): InferenceFormat =
        StructureIrFormat(
            catalogs = catalogs.toList(),
            examples = examples.map { it.toList() },
            compositeRegistry = compositeRegistry,
            preserveExplicitIds = preserveExplicitIds,
            baseMessages = baseMessages,
            limits = limits,
        )
}

/**
 * Structure IR [PromptGenerator] and streaming [Parser] for one set of catalogs.
 *
 * reversible · confirm at the tag gate
 */
class StructureIrFormat
internal constructor(
    private val catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>>,
    private val compositeRegistry: CompositeRegistry,
    private val preserveExplicitIds: Boolean,
    internal val baseMessages: List<A2uiMessage>,
    private val limits: AgentLimits,
) : InferenceFormat {
    override val promptGenerator: PromptGenerator =
        StructureIrPromptGenerator(catalogs, compositeRegistry, examples, limits)

    /** Returns a new [StructureIrParser] (`supportsStreaming = true`) for one model response. */
    override fun createParser(): Parser =
        StructureIrParser(
            catalogs = catalogs,
            compositeRegistry = compositeRegistry,
            preserveExplicitIds = preserveExplicitIds,
            baseMessages = baseMessages,
            limits = limits,
        )
}
