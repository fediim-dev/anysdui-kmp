package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.compile.StructureCompileMode
import dev.fediim.anysdui.agent.compile.StructureCompileOptions
import dev.fediim.anysdui.agent.compile.StructureCompileResult
import dev.fediim.anysdui.agent.compile.StructureCompiler
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.ModelReadableError
import dev.fediim.anysdui.agent.validation.SurfaceNormalizer
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure-Kotlin, `< 2 ms`, deterministic static layout synthesizer lowering validated `ScreenSpec`
 * objects via [SemanticCatalogAdapter], [SurfaceNormalizer.normalizeIr], and [StructureCompiler]
 * into `STRICT`-valid A2UI v1.0 messages across all 8 vendored catalogs and arbitrary user
 * catalogs.
 */
internal class SemanticLayoutSynthesizer(
    catalogs: List<RcCatalog>,
    overlay: OntologyOverlay = OntologyOverlay.EMPTY,
    private val limits: AgentLimits = AgentLimits(),
) {
    private val catalogList: List<RcCatalog> = catalogs.toList()
    private val adapter: SemanticCatalogAdapter =
        SemanticCatalogAdapter(catalogList, overlay, limits)
    private val structureCompiler: StructureCompiler =
        StructureCompiler(
            catalogs = catalogList,
            compositeRegistry = CompositeRegistry.EMPTY,
            limits = limits,
            ontologyOverlay = overlay,
        )
    private val normalizer: SurfaceNormalizer = SurfaceNormalizer(catalogList, limits)

    fun synthesize(
        rawJson: JsonObject,
        options: SemanticSpecOptions = SemanticSpecOptions(),
    ): SynthesisResult {
        val spec = SemanticSpecDecoder.decode(rawJson, limits)
        spec.refusal?.let { reason ->
            return SynthesisResult(
                spec = spec,
                compileResult =
                    StructureCompileResult(emptyList(), JsonObject(emptyMap()), emptyMap()),
            )
        }
        val surfaceId = options.surfaceId ?: "main"
        val catalogId = options.catalogId ?: adapter.primaryCatalogId
        val ctx = SemanticSynthContext(adapter, spec.kind)

        val nodes = ArrayList<JsonObject>(spec.sections.size + 1)
        val hasTitleInFirstHeader =
            (spec.sections.firstOrNull() as? SemanticSection.Header)?.title?.isNotBlank() == true
        if (spec.title.isNotBlank() && !hasTitleInFirstHeader && spec.sections.isNotEmpty()) {
            adapter.buildTextNode(spec.title, variant = "h2", id = "screen_title")?.let {
                // Only prepend screen_title when a multi-child container exists (standalone Model3D
                // keeps alt)
                if (adapter.selectVerticalContainer(scrollable = false) != null) nodes.add(it)
            }
        }

        spec.sections.forEachIndexed { idx, sec ->
            val built =
                when (sec) {
                    is SemanticSection.Custom ->
                        SemanticOverlayLowering.lowerCustomSection(idx, sec, ctx)
                    is SemanticSection.Archetype ->
                        SemanticOverlayLowering.lowerArchetypeSection(idx, sec, ctx)
                    else -> SemanticSectionBuilders.buildCoreSection(idx, sec, ctx)
                }
            if (built != null) nodes.add(built)
        }

        val rootNode = buildRootNode(spec, nodes, ctx)
        val ir = LinkedHashMap<String, JsonElement>(4)
        ir["surfaceId"] = JsonPrimitive(surfaceId)
        ir["catalogId"] = JsonPrimitive(catalogId)
        if (ctx.dataModel.isNotEmpty()) ir["dataModel"] = JsonObject(ctx.dataModel)
        ir["root"] = rootNode

        val normalized = normalizer.normalizeIr(JsonObject(ir), catalogId)
        val compiled =
            structureCompiler.compileInternal(
                normalized,
                StructureCompileOptions(
                    mode = StructureCompileMode.CREATE,
                    surfaceId = surfaceId,
                    catalogId = catalogId,
                    preserveExplicitIds = true,
                ),
                skipBoundsCheck = false,
            )
        return SynthesisResult(spec = spec, compileResult = compiled)
    }

    private fun buildRootNode(
        spec: SemanticScreenSpec,
        nodes: List<JsonObject>,
        ctx: SemanticSynthContext,
    ): JsonObject {
        val scrollSel = adapter.selectVerticalContainer(scrollable = true)
        if (scrollSel != null && nodes.isNotEmpty()) {
            // Standalone XrOrbiter section can wrap inner children when container is available
            val singleXr = nodes.singleOrNull()?.let { isXrNode(it) } == true
            if (singleXr && spec.sections.singleOrNull() is SemanticSection.XrOrbiter) {
                return stampRootId(nodes[0])
            }
            return ctx.childWrapNode(scrollSel, "root", children = nodes) ?: stampRootId(nodes[0])
        }

        if (nodes.isEmpty()) {
            // Standalone empty-sections fallback using screen title if any
            adapter
                .buildTextNode(spec.title.ifBlank { "Screen" }, variant = "h2", id = "root")
                ?.let {
                    return it
                }
            throw StructureCompileException(
                listOf(
                    ModelReadableError(
                        path = "/sections",
                        kind = ModelErrorKind.MISSING_REQUIRED,
                        expected = "Semantic ScreenSpec produced no renderable components.",
                    )
                )
            )
        }

        // Standalone single-component catalogs (e.g., compose-3d Model3D with .alt fallback)
        if (nodes.size == 1) {
            return applyStandaloneAltFallback(spec, stampRootId(nodes[0]))
        }

        // Standalone Markdown-only multi-section collapse when no vertical container exists
        if (
            spec.sections.all {
                it is SemanticSection.Header ||
                    it is SemanticSection.Content ||
                    it is SemanticSection.Markdown
            }
        ) {
            val combinedMd =
                spec.sections
                    .mapNotNull {
                        when (it) {
                            is SemanticSection.Header -> "## ${it.title}"
                            is SemanticSection.Content -> it.body
                            is SemanticSection.Markdown -> it.text
                            else -> null
                        }
                    }
                    .joinToString("\n\n")
            if (combinedMd.isNotBlank()) {
                SemanticSectionBuilders.buildCoreSection(
                        0,
                        SemanticSection.Markdown(combinedMd),
                        ctx,
                    )
                    ?.let {
                        return stampRootId(it)
                    }
            }
        }

        // Standalone multi-slot container (e.g. scaffold topBar/content/bottomBar) without
        // ChildList
        adapter.selectMultiSlotContainer()?.let { (msSel, slots) ->
            val out = LinkedHashMap<String, JsonElement>(4 + slots.size)
            out["id"] = JsonPrimitive("root")
            out["component"] = JsonPrimitive(msSel.componentName)
            if (msSel.catalogId != adapter.primaryCatalogId) {
                out["@catalogId"] = JsonPrimitive(msSel.catalogId)
            }
            val limit = minOf(slots.size, nodes.size)
            for (i in 0 until limit) {
                out[slots[i]] = nodes[i]
            }
            adapter.fillMissingRequiredPrimitives(msSel.catalogId, msSel.componentName, out)
            return JsonObject(out)
        }

        // Fallback to first section (applying title into Model3D.alt if standalone 3D)
        val preferred = nodes.firstOrNull { isSpecializedNode(it) } ?: nodes.first()
        return applyStandaloneAltFallback(spec, stampRootId(preferred))
    }

    private fun applyStandaloneAltFallback(
        spec: SemanticScreenSpec,
        node: JsonObject,
    ): JsonObject {
        if ("src" !in node || "alt" in node) return node
        val headerTitle =
            spec.sections.filterIsInstance<SemanticSection.Header>().firstOrNull()?.title
                ?: spec.title.takeIf { it.isNotBlank() }
                ?: return node
        return JsonObject(node + ("alt" to JsonPrimitive(headerTitle)))
    }

    private fun isXrNode(node: JsonObject): Boolean {
        val name = (node["component"] as? JsonPrimitive)?.content ?: return false
        val cid = (node["@catalogId"] as? JsonPrimitive)?.content ?: adapter.primaryCatalogId
        return "xr_orbiter" in adapter.reasoner.ontologyOf(name, cid).traits
    }

    private fun isSpecializedNode(node: JsonObject): Boolean =
        "src" in node || "htmlContent" in node || "series" in node || "slices" in node

    private fun stampRootId(node: JsonObject): JsonObject =
        JsonObject(node + ("id" to JsonPrimitive("root")))

    data class SynthesisResult(
        val spec: SemanticScreenSpec,
        val compileResult: StructureCompileResult,
    )
}
