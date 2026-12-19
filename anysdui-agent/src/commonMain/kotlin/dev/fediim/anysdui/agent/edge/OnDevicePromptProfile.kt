package dev.fediim.anysdui.agent.edge

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.catalog.ComponentPruningTransformer
import dev.fediim.anysdui.agent.catalog.FunctionPruningTransformer
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxPromptGenerator
import dev.fediim.anysdui.agent.format.directjson.DirectJsonPromptGenerator
import dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments
import dev.fediim.anysdui.agent.format.express.ExpressPromptGenerator
import dev.fediim.anysdui.agent.format.semantic.SemanticSpecPromptGenerator
import dev.fediim.anysdui.agent.format.semantic.SemanticSpecSchema
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.search.LexicalComponentSearch
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonObject

/**
 * Authoring formats supported for compact on-device layout generation benchmarks.
 *
 * reversible · confirm at the tag gate
 */
enum class OnDeviceFormat(val wireId: String) {
    SEMANTIC("semantic"),
    CALL_SYNTAX("call_syntax"),
    EXPRESS("express"),
    DIRECT_JSON("direct_json");

    companion object {
        /** Resolves [wireId] case-insensitively, or returns `null` when unrecognized. */
        fun fromWireId(wireId: String): OnDeviceFormat? = entries.firstOrNull {
            it.wireId.equals(wireId.trim(), ignoreCase = true)
        }
    }
}

/**
 * Token- and schema-shaping controls for small-context on-device LLMs.
 *
 * [Invariant] Defaults target `< 3,500` estimated prompt tokens with constrained JSON decoding
 * enabled for JSON-based formats (`SEMANTIC`, `DIRECT_JSON`).
 *
 * reversible · confirm at the tag gate
 */
data class OnDevicePromptBudget(
    val maxShortlistSize: Int = 8,
    val includeFunctions: Boolean = false,
    val includeSharedTypes: Boolean = false,
    val includeRequirements: Boolean = false,
    val includeExplanation: Boolean = false,
    val includeRefusal: Boolean = true,
    val constrainedDecoding: Boolean = true,
) {
    init {
        require(maxShortlistSize >= 1) {
            "maxShortlistSize must be at least 1, got $maxShortlistSize"
        }
    }
}

/**
 * Self-contained prompt + optional constrained JSON Schema ready for one on-device inference turn.
 *
 * reversible · confirm at the tag gate
 */
data class OnDevicePromptBundle(
    val format: OnDeviceFormat,
    val systemPrompt: String,
    val responseJsonSchema: JsonObject?,
    val shortlistedComponents: List<String>,
    val estimatedTokens: Int,
)

/**
 * Builds deterministic, token-pruned system prompts and optional grammar-constrained JSON Schemas
 * for local on-device models (Gemma 4 E2B/E4B via LiteRT-LM) across all four AnySDUI formats.
 *
 * [Invariant] Pure KMP with zero Android, Compose, or LLM-runtime imports; uses
 * [LexicalComponentSearch] and [ComponentPruningTransformer] to keep prompts compact while always
 * retaining core layout primitives and any pinned edit-context components.
 *
 * reversible · confirm at the tag gate
 */
object OnDevicePromptBuilder {

    private val ESSENTIAL_BASELINE = listOf("Column", "Row", "Text", "Button", "Card")

    /**
     * Estimates token count using the `ceil(chars / 4)` heuristic calibrated against Pixel 11
     * on-device measurements (`docs/plans/spike-edge-ai.md`).
     *
     * reversible · confirm at the tag gate
     */
    fun estimateTokens(text: String): Int = (text.length + 3) / 4

    /**
     * Selects up to [maxComponents] component names from [catalog] for [query], prioritizing
     * [pinnedComponents], BM25 [LexicalComponentSearch] hits, and essential layout primitives.
     *
     * reversible · confirm at the tag gate
     */
    fun selectShortlist(
        catalog: RcCatalog,
        query: String,
        maxComponents: Int = 8,
        pinnedComponents: Collection<String> = emptyList(),
    ): List<String> {
        require(maxComponents >= 1) { "maxComponents must be at least 1, got $maxComponents" }
        val known = catalog.components.keys
        if (known.size <= maxComponents) return known.toList()

        val selected = LinkedHashSet<String>(maxComponents)
        for (pin in pinnedComponents) {
            if (pin in known && selected.size < maxComponents) selected += pin
        }

        val search = LexicalComponentSearch(listOf(catalog))
        val hits = search.search(query, catalog.catalogId, limit = maxComponents)
        // Reserve room for core containers/text if query hits fill everything
        val corePresent = ESSENTIAL_BASELINE.filter { it in known }
        val hitQuota = (maxComponents - minOf(corePresent.size, 3)).coerceAtLeast(1)
        for (hit in hits) {
            if (selected.size >= hitQuota && selected.size < maxComponents) break
            if (hit in known && selected.size < maxComponents) selected += hit
        }
        for (core in corePresent) {
            if (selected.size < maxComponents) selected += core
        }
        for (hit in hits) {
            if (selected.size < maxComponents) selected += hit
        }
        for (fallback in known) {
            if (selected.size < maxComponents) selected += fallback else break
        }
        return known.filter { it in selected }
    }

    /**
     * Builds an [OnDevicePromptBundle] for [format] targeting `catalogs.first()` and [query].
     *
     * @throws A2uiCatalogException when [catalogs] is empty.
     *
     * reversible · confirm at the tag gate
     */
    fun build(
        catalogs: List<RcCatalog>,
        query: String,
        format: OnDeviceFormat,
        budget: OnDevicePromptBudget = OnDevicePromptBudget(),
        overlay: OntologyOverlay = OntologyOverlay.EMPTY,
        pinnedComponents: Collection<String> = emptyList(),
        limits: AgentLimits = AgentLimits(),
    ): OnDevicePromptBundle {
        if (catalogs.isEmpty()) {
            throw A2uiCatalogException("OnDevicePromptBuilder requires at least one catalog.")
        }
        val primary = catalogs.first()
        val shortlist =
            selectShortlist(
                catalog = primary,
                query = query,
                maxComponents = budget.maxShortlistSize,
                pinnedComponents = pinnedComponents,
            )
        val prunedPrimary = pruneCatalog(primary, shortlist, budget.includeFunctions)
        val prunedCatalogs =
            listOf(prunedPrimary) +
                catalogs.drop(1).map {
                    if (budget.includeFunctions) it
                    else FunctionPruningTransformer(emptyList()).transform(it)
                }

        val prompt: String
        val schema: JsonObject?

        when (format) {
            OnDeviceFormat.SEMANTIC -> {
                val base =
                    SemanticSpecPromptGenerator(
                            catalogs = catalogs,
                            overlay = overlay,
                            includeRefusal = budget.includeRefusal,
                            includeRequirements = budget.includeRequirements,
                            includeExplanation = budget.includeExplanation,
                            limits = limits,
                        )
                        .generate()
                prompt =
                    buildString {
                        append(base.trimEnd())
                        appendLine()
                        appendLine(
                            "- Emit MINIFIED single-line JSON (no extra whitespace or blank lines) and omit optional fields (`icon`, `imageUrl`, `caption`, `options`) when not explicitly requested."
                        )
                    }
                        .trimEnd()
                schema =
                    if (
                        budget.constrainedDecoding &&
                            SemanticSpecSchema.hasSynthesizableRoles(catalogs, overlay)
                    ) {
                        SemanticSpecSchema.build(
                            catalogs = catalogs,
                            overlay = overlay,
                            includeRequirements = budget.includeRequirements,
                            includeExplanation = budget.includeExplanation,
                            includeRefusal = budget.includeRefusal,
                            limits = limits,
                        )
                    } else {
                        null
                    }
            }
            OnDeviceFormat.CALL_SYNTAX -> {
                val base =
                    CallSyntaxPromptGenerator(
                            catalogs = prunedCatalogs,
                            shortlist = shortlist,
                            preferPreferred = true,
                            referencedDocuments =
                                if (budget.includeSharedTypes) protocolReferencedDocuments
                                else emptyMap(),
                            ontologyOverlays = listOf(overlay),
                            limits = limits,
                        )
                        .generate()
                prompt =
                    buildString {
                        append(base.trimEnd())
                        appendLine()
                        appendLine(
                            "- NEVER output literal `<Root>`, XML/HTML `<Tag>` syntax, or enum qualifiers like `Weight.Medium`."
                        )
                        appendLine("- Minimal example:")
                        appendLine("<a2ui-call>")
                        appendLine("Column {")
                        appendLine("  Text(\"Hello\")")
                        appendLine("  Button(action = event(\"go\")) { Text(\"Continue\") }")
                        appendLine("}")
                        appendLine("</a2ui-call>")
                        if (budget.includeRefusal) {
                            appendLine(
                                "- If the request is off-topic (not a UI layout request), reply with plain refusal text and NO <a2ui-call> block."
                            )
                        }
                    }
                        .trimEnd()
                schema = null
            }
            OnDeviceFormat.EXPRESS -> {
                val base =
                    ExpressPromptGenerator(catalogs = prunedCatalogs, limits = limits).generate()
                prompt =
                    buildString {
                        append(base.trimEnd())
                        appendLine()
                        appendLine(
                            "- NEVER use XML/HTML tags like `<Card>` or `<Column>`; every line MUST be `<id> = <Component>(key=value)`."
                        )
                        appendLine("- Minimal example:")
                        appendLine("<a2ui-express>")
                        appendLine("root = Column(children=[title, btn])")
                        appendLine("title = Text(text=\"Hello\")")
                        appendLine("btn = Button(child=btn_lbl, action=@event(go))")
                        appendLine("btn_lbl = Text(text=\"Continue\")")
                        appendLine("</a2ui-express>")
                        appendLine(
                            "- Media URLs: NEVER use placeholder hosts (example.com, example.org, placeholder.com, localhost)."
                        )
                        if (budget.includeRefusal) {
                            appendLine(
                                "- If the request is off-topic (not a UI layout request), reply with plain refusal text and NO <a2ui-express> block."
                            )
                        }
                    }
                        .trimEnd()
                schema = null
            }
            OnDeviceFormat.DIRECT_JSON -> {
                if (budget.constrainedDecoding) {
                    schema =
                        OnDeviceConstrainedSchema.buildFlatSurfaceSchema(
                            catalog = primary,
                            shortlist = shortlist,
                            includeRefusal = budget.includeRefusal,
                            includeMetadata =
                                budget.includeRequirements || budget.includeExplanation,
                        )
                    prompt = buildConstrainedFlatPrompt(prunedPrimary, budget.includeRefusal)
                } else {
                    schema = null
                    val base =
                        DirectJsonPromptGenerator(
                                catalogs = prunedCatalogs,
                                allowedMessages =
                                    listOf("createSurface", "updateComponents", "updateDataModel"),
                                referencedDocuments =
                                    if (budget.includeSharedTypes) protocolReferencedDocuments
                                    else emptyMap(),
                                limits = limits,
                            )
                            .generate()
                    prompt =
                        buildString {
                            append(base.trimEnd())
                            appendLine()
                            appendLine(
                                "- Every component MUST live flat in `components`; `children` MUST be an array of string IDs (never inline component objects)."
                            )
                            appendLine(
                                "- Media URLs: NEVER use placeholder hosts (example.com, example.org, placeholder.com, localhost)."
                            )
                            if (budget.includeRefusal) {
                                appendLine(
                                    "- If the request is off-topic (not a UI layout request), reply with plain refusal text and NO <a2ui-json> block or JSON."
                                )
                            }
                        }
                            .trimEnd()
                }
            }
        }

        return OnDevicePromptBundle(
            format = format,
            systemPrompt = prompt,
            responseJsonSchema = schema,
            shortlistedComponents = shortlist,
            estimatedTokens = estimateTokens(prompt),
        )
    }

    private fun pruneCatalog(
        catalog: RcCatalog,
        shortlist: List<String>,
        includeFunctions: Boolean,
    ): RcCatalog {
        val compPruned = ComponentPruningTransformer(shortlist).transform(catalog)
        return if (includeFunctions) compPruned
        else FunctionPruningTransformer(emptyList()).transform(compPruned)
    }

    private fun buildConstrainedFlatPrompt(catalog: RcCatalog, includeRefusal: Boolean): String =
        buildString {
            appendLine(
                "Emit a single JSON object describing an A2UI v1.0 flat surface for catalog `${catalog.catalogId}`."
            )
            appendLine(
                "- Always include `id: \"root\"` as the top-level component in `components`."
            )
            appendLine(
                "- List EVERY component flat in `components`; reference children ONLY by string IDs in `children` or `child` (NEVER nest component objects), and ALWAYS define an entry in `components` for every referenced child ID."
            )
            appendLine(
                "- Emit MINIFIED single-line JSON (no extra whitespace). Example: {\"components\":[{\"id\":\"root\",\"component\":\"Column\",\"children\":[\"t1\",\"b1\"]},{\"id\":\"t1\",\"component\":\"Text\",\"text\":\"Hi\"},{\"id\":\"b1\",\"component\":\"Button\",\"child\":\"bl1\",\"action\":{\"event\":{\"name\":\"go\"}}},{\"id\":\"bl1\",\"component\":\"Text\",\"text\":\"Go\"}]}"
            )
            appendLine(
                "- Bind interactive values with `{\"@path\": \"/field\"}` and set initial values in `dataModelEntries` (`{\"path\": \"/field\", \"stringValue\": \"...\"}`)."
            )
            appendLine(
                "- Media URLs: NEVER use placeholder hosts (`example.com`, `example.org`, `placeholder.com`, `localhost`); use realistic `https://` URLs."
            )
            if (includeRefusal) {
                appendLine(
                    "- If the request is off-topic (not a UI request), set `components: []` and a short `refusal` string."
                )
            }
            appendLine("\nAllowed components:")
            for ((name, schema) in catalog.components) {
                val desc =
                    (schema["description"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.takeIf { it.isString }
                        ?.content
                        ?.lineSequence()
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                val props =
                    (schema["properties"] as? JsonObject)
                        ?.keys
                        ?.filter { it != "id" && it != "component" }
                        ?.take(8)
                        ?.joinToString(", ")
                        .orEmpty()
                append("- $name($props)")
                if (desc.isNotEmpty()) append(" — ${desc.take(120)}")
                appendLine()
            }
        }
        .trimEnd()
}
