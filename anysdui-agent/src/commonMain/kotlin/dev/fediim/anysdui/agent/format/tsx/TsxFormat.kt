package dev.fediim.anysdui.agent.format.tsx

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.format.InferenceFormat
import dev.fediim.anysdui.agent.format.InferenceFormatFactory
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * Builds the opt-in static TSX [InferenceFormat]: prompts teaching declarative TSX inside
 * `<a2ui-tsx>` blocks with `$bind`, `$event`, `$role`, `$composite`, and `data(...).map(...)`,
 * paired with a non-streaming atomic parser backed by
 * [dev.fediim.anysdui.agent.compile.TsxToIrCompiler].
 *
 * [Invariant] Opt-in format leaving `DirectJsonFormatFactory` as `A2uiGenerator`'s default.
 */
class TsxFormatFactory(
    private val compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    private val preserveExplicitIds: Boolean = true,
    baseMessages: List<A2uiMessage> = emptyList(),
) : InferenceFormatFactory {
    internal val baseMessages: List<A2uiMessage> = baseMessages.toList()

    /**
     * Creates a [TsxFormat] bound to [catalogs], [examples], and [limits].
     *
     * @throws dev.fediim.anysdui.agent.catalog.A2uiCatalogException when [catalogs] is empty or
     *   invalid.
     */
    override fun createFormat(
        catalogs: List<RcCatalog>,
        examples: List<List<A2uiMessage>>,
        limits: AgentLimits,
    ): InferenceFormat =
        TsxFormat(
            catalogs = catalogs.toList(),
            examples = examples.map { it.toList() },
            compositeRegistry = compositeRegistry,
            preserveExplicitIds = preserveExplicitIds,
            baseMessages = baseMessages,
            limits = limits,
        )
}

/** Static TSX [PromptGenerator] and non-streaming atomic [Parser] for one set of catalogs. */
class TsxFormat
internal constructor(
    private val catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>>,
    private val compositeRegistry: CompositeRegistry,
    private val preserveExplicitIds: Boolean,
    internal val baseMessages: List<A2uiMessage>,
    private val limits: AgentLimits,
) : InferenceFormat {
    override val promptGenerator: PromptGenerator =
        TsxPromptGenerator(catalogs, compositeRegistry, examples, limits)

    /** Returns a new non-streaming [TsxParser] for one model response. */
    override fun createParser(): Parser =
        TsxParser(
            catalogs = catalogs,
            compositeRegistry = compositeRegistry,
            preserveExplicitIds = preserveExplicitIds,
            baseMessages = baseMessages,
            limits = limits,
        )
}
