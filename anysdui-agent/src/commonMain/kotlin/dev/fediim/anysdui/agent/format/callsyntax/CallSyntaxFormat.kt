package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.design.DesignGuides
import dev.fediim.anysdui.agent.format.InferenceFormat
import dev.fediim.anysdui.agent.format.InferenceFormatFactory
import dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonObject

/**
 * Opt-in [InferenceFormatFactory] producing [CallSyntaxFormat] instances for KSP-driven
 * Compose-style call syntax wrapped in `<a2ui-call>...</a2ui-call>` blocks.
 *
 * [Invariant] `DirectJsonFormatFactory` remains `A2uiGenerator`'s unchanged default (`D11`).
 *
 * reversible · confirm at the tag gate
 */
class CallSyntaxFormatFactory(
    val compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    val ontologyOverlays: List<OntologyOverlay> = emptyList(),
    referencedDocuments: Map<String, JsonObject> = protocolReferencedDocuments,
    val preferPreferred: Boolean = true,
    val designGuides: DesignGuides? = null,
    val platform: AnysduiPlatform? = null,
    val options: CallSyntaxOptions = CallSyntaxOptions(),
) : InferenceFormatFactory {
    val referencedDocuments: Map<String, JsonObject> = referencedDocuments.toMap()

    /**
     * Creates a [CallSyntaxFormat] bound to [catalogs], [examples], and [limits].
     *
     * @throws dev.fediim.anysdui.agent.catalog.A2uiCatalogException when [catalogs] is empty or
     *   invalid.
     */
    override fun createFormat(
        catalogs: List<RcCatalog>,
        examples: List<List<A2uiMessage>>,
        limits: AgentLimits,
    ): InferenceFormat =
        CallSyntaxFormat(
            catalogs = catalogs.toList(),
            examples = examples.map { it.toList() },
            compositeRegistry = compositeRegistry,
            ontologyOverlays = ontologyOverlays,
            referencedDocuments = referencedDocuments,
            preferPreferred = preferPreferred,
            designGuides = designGuides,
            platform = platform,
            options = options,
            limits = limits,
        )
}

/**
 * KSP-driven Compose-style call syntax [InferenceFormat] pairing [CallSyntaxPromptGenerator] with a
 * streaming-capable [CallSyntaxParser].
 *
 * reversible · confirm at the tag gate
 */
class CallSyntaxFormat
internal constructor(
    private val catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>>,
    private val compositeRegistry: CompositeRegistry,
    private val ontologyOverlays: List<OntologyOverlay>,
    private val referencedDocuments: Map<String, JsonObject>,
    private val preferPreferred: Boolean,
    private val designGuides: DesignGuides?,
    private val platform: AnysduiPlatform?,
    private val options: CallSyntaxOptions,
    private val limits: AgentLimits,
) : InferenceFormat {

    override val promptGenerator: PromptGenerator =
        CallSyntaxPromptGenerator(
            catalogs = catalogs,
            compositeRegistry = compositeRegistry,
            shortlist = null,
            preferPreferred = preferPreferred,
            examples = examples,
            limits = limits,
            ontologyOverlays = ontologyOverlays,
            referencedDocuments = referencedDocuments,
            designGuides = designGuides,
            platform = platform,
        )

    /** Returns a new [CallSyntaxParser] configured with the same catalogs, overlays, and docs. */
    override fun createParser(): Parser =
        CallSyntaxParser(
            catalogs = catalogs,
            compositeRegistry = compositeRegistry,
            limits = limits,
            ontologyOverlays = ontologyOverlays,
            referencedDocuments = referencedDocuments,
            options = options,
        )
}
