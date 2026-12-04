package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.format.InferenceFormatFactory
import dev.fediim.anysdui.agent.format.directjson.DirectJsonFormatFactory
import dev.fediim.anysdui.protocol.A2uiMessage

/**
 * What an agent registers once: its catalogs, examples, inference format and limits. For each
 * renderer it negotiates the active catalogs and hands back an [A2uiRequestProcessor] for that
 * session.
 *
 * [Invariant] Immutable and thread-safe; creating a processor changes nothing here. [Recipe]
 *
 * ```
 * val generator = A2uiGenerator(listOf(CatalogConfig(catalog)))
 * val processor = generator.createProcessor(A2uiRendererCapabilities.fromJson(capabilitiesText))
 * val system = "$instructions\n${processor.promptSnippet}"
 * val parts = processor.parseResponse(modelOutput)   // text and validated A2UI, in the model's order
 * ```
 *
 * @param acceptsInlineCatalogs see [resolveCatalogs]: true lets the renderer write into the system
 *   prompt.
 */
class A2uiGenerator(
    catalogs: List<CatalogConfig>,
    examples: List<List<A2uiMessage>> = emptyList(),
    private val inferenceFormatFactory: InferenceFormatFactory = DirectJsonFormatFactory(),
    private val acceptsInlineCatalogs: Boolean = false,
    private val limits: AgentLimits = AgentLimits(),
) {
    private val catalogs = catalogs.toList()
    private val examples = examples.map { it.toList() }

    /**
     * @param inferenceFormatFactory replaces this generator's format for the one processor.
     * @throws dev.fediim.anysdui.agent.catalog.A2uiCatalogException as [resolveCatalogs] does: no
     *   catalog in common with the renderer, or a catalog that cannot be used.
     * @throws dev.fediim.anysdui.agent.validation.A2uiValidationException when an example does not
     *   fit the negotiated catalogs.
     */
    fun createProcessor(
        rendererCapabilities: A2uiRendererCapabilities,
        inferenceFormatFactory: InferenceFormatFactory? = null,
    ): A2uiRequestProcessor =
        A2uiRequestProcessor(
            resolveCatalogs(catalogs, rendererCapabilities, acceptsInlineCatalogs, limits),
            examples,
            inferenceFormatFactory ?: this.inferenceFormatFactory,
            limits,
        )
}
