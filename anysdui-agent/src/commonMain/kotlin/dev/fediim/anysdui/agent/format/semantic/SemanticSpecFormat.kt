package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.design.DesignGuides
import dev.fediim.anysdui.agent.format.InferenceFormat
import dev.fediim.anysdui.agent.format.InferenceFormatFactory
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.parser.Parser
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * Options controlling surface and catalog binding when compiling `ScreenSpec` payloads.
 *
 * reversible · confirm at the tag gate
 */
data class SemanticSpecOptions(
    val surfaceId: String? = null,
    val catalogId: String? = null,
)

/**
 * Opt-in [InferenceFormatFactory] producing [SemanticSpecFormat] instances backed by the
 * deterministic [OntologyReasoner]-driven static layout synthesizer (`D11`: leaves
 * `DirectJsonFormatFactory` as `A2uiGenerator`'s unchanged default).
 *
 * reversible · confirm at the tag gate
 */
class SemanticSpecFormatFactory(
    val ontologyOverlays: List<OntologyOverlay> = emptyList(),
    val designGuides: DesignGuides? = null,
    val platform: AnysduiPlatform? = null,
    val options: SemanticSpecOptions = SemanticSpecOptions(),
) : InferenceFormatFactory {

    override fun createFormat(
        catalogs: List<RcCatalog>,
        examples: List<List<A2uiMessage>>,
        limits: AgentLimits,
    ): InferenceFormat {
        var mergedOverlay = OntologyOverlay.EMPTY
        for (ov in ontologyOverlays) mergedOverlay = mergedOverlay.merge(ov, limits)
        return SemanticSpecFormat(
            catalogs = catalogs.toList(),
            overlay = mergedOverlay,
            designGuides = designGuides,
            platform = platform,
            options = options,
            limits = limits,
        )
    }
}

/**
 * Semantic Ontology [InferenceFormat] pairing [SemanticSpecPromptGenerator] with a
 * streaming-capable [SemanticSpecParser].
 *
 * reversible · confirm at the tag gate
 */
class SemanticSpecFormat
internal constructor(
    private val catalogs: List<RcCatalog>,
    private val overlay: OntologyOverlay,
    private val designGuides: DesignGuides?,
    private val platform: AnysduiPlatform?,
    private val options: SemanticSpecOptions,
    private val limits: AgentLimits,
) : InferenceFormat {

    override val promptGenerator: PromptGenerator =
        SemanticSpecPromptGenerator(
            catalogs = catalogs,
            overlay = overlay,
            designGuides = designGuides,
            platform = platform,
            limits = limits,
        )

    override fun createParser(): Parser =
        SemanticSpecParser(
            catalogs = catalogs,
            overlay = overlay,
            options = options,
            limits = limits,
        )
}
