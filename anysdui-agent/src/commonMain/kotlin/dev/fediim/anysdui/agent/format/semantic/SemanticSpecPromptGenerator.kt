package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.design.DesignGuides
import dev.fediim.anysdui.agent.design.section
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * Generates deterministic, cache-aligned prompts teaching the compact `ScreenSpec` JSON ontology,
 * gated to active [catalogs] and [overlay], with [DesignGuides] and `<a2ui` tag neutralization
 * bounded by [AgentLimits.maxPromptChars].
 *
 * reversible · confirm at the tag gate
 */
class SemanticSpecPromptGenerator(
    catalogs: List<RcCatalog>,
    private val overlay: OntologyOverlay = OntologyOverlay.EMPTY,
    private val designGuides: DesignGuides? = null,
    private val platform: AnysduiPlatform? = null,
    private val includeRefusal: Boolean = false,
    private val includeRequirements: Boolean = true,
    private val includeExplanation: Boolean = true,
    private val limits: AgentLimits = AgentLimits(),
) : PromptGenerator {

    private val catalogList: List<RcCatalog> = catalogs.toList()
    private val adapter: SemanticCatalogAdapter

    init {
        if (catalogList.isEmpty()) {
            throw A2uiCatalogException("SemanticSpecPromptGenerator requires at least one catalog.")
        }
        adapter = SemanticCatalogAdapter(catalogList, overlay, limits)
    }

    /**
     * Returns the stable, catalog-independent prefix rules suitable for prompt caching.
     *
     * reversible · confirm at the tag gate
     */
    fun baseRules(): String = buildString {
        appendLine(
            "You design user interfaces by emitting a compact Semantic Screen Ontology (`ScreenSpec`) JSON object."
        )
        appendLine(
            "- Put visual keys FIRST (`title`, `kind`, `sections`) so streaming starts painting immediately."
        )
        appendLine(
            "- Core section types: `header`, `fields`, `metrics`, `list`, `content`, `actions`, `tabs`, `overlay`."
        )
        appendLine(
            "- Choose concise, semantic labels and `camelCase` field IDs; emit ONLY JSON adhering strictly to the schema (use `\"\"` or `[]` for unused required fields)."
        )
        appendLine(
            "- Fidelity cues: set `kind: \"detail\"` or `\"hero\"` for card-framed screens and featured media; mark mandatory inputs with `required: true`; set `disabled: true` and optional `icon` token on actions; provide `confirmLabel` on `overlay` dialogs; encode `custom`/`archetype` props as `{\"key\", \"kind\": \"string\"|\"number\"|\"boolean\"|\"bind\", \"value\"}`."
        )
        appendLine(
            "- URLs: use real URLs given by the user or leave optional URL fields empty (`\"\"`); avoid placeholder hosts (`example.com`, `example.org`, `placeholder.com`, `localhost`)."
        )
        appendLine(
            "- Example: `{\"title\":\"Profile\",\"kind\":\"detail\",\"sections\":[{\"type\":\"header\",\"title\":\"Ada\",\"subtitle\":\"Engineer\",\"icon\":\"\",\"avatarUrl\":\"\",\"badge\":\"Pro\"},{\"type\":\"actions\",\"items\":[{\"label\":\"Save\",\"emphasis\":\"primary\",\"submitsForm\":false,\"disabled\":false,\"icon\":\"check\"}]}]}`"
        )
    }

    override fun generate(): String {
        val sb = StringBuilder()
        appendBounded(sb, baseRules())

        val enabledSpecialized = buildList {
            if (adapter.hasModel3d) add("`model3d` (src, alt?)")
            if (adapter.hasCharts)
                add(
                    "`chart` (chartKind: ${adapter.supportedChartKinds.joinToString("|")}, title, series)"
                )
            if (adapter.hasMarkdown) add("`markdown` (text)")
            if (adapter.hasMcpApp) add("`mcpApp` (title, htmlContent)")
            if (adapter.hasXrOrbiter) add("`xrOrbiter` (childTitle, edge)")
        }
        if (enabledSpecialized.isNotEmpty()) {
            appendBounded(
                sb,
                "\nEnabled specialized sections: ${enabledSpecialized.joinToString(", ")}.\n",
            )
        }
        if (adapter.supportedInputKinds.isNotEmpty()) {
            appendBounded(
                sb,
                "Supported input kinds: ${adapter.supportedInputKinds.joinToString(", ")}.\n",
            )
        }

        val custom = adapter.uncoveredCustomComponents
        if (custom.isNotEmpty()) {
            appendBounded(
                sb,
                "\nCustom catalog components (emit via `type: \"custom\"`): ${sanitizeForPrompt(custom.joinToString(", "), limits.maxPromptChars)}.\n",
            )
        }
        val archetypes = overlay.archetypes.keys.sorted()
        if (archetypes.isNotEmpty()) {
            appendBounded(
                sb,
                "Overlay archetypes (emit via `type: \"archetype\"`): ${sanitizeForPrompt(archetypes.joinToString(", "), limits.maxPromptChars)}.\n",
            )
        }

        val guideText = designGuides?.section(platform)?.trim().orEmpty()
        if (guideText.isNotEmpty()) {
            appendBounded(sb, "\n${sanitizeForPrompt(guideText, limits.maxPromptChars)}\n")
        }
        for (cat in catalogList) {
            val instr = cat.instructions?.trim().orEmpty()
            if (instr.isNotEmpty()) {
                appendBounded(
                    sb,
                    "\n### Catalog ${sanitizeForPrompt(cat.catalogId, 160)}\n${sanitizeForPrompt(instr, limits.maxPromptChars)}\n",
                )
            }
        }
        if (includeRequirements || includeExplanation || includeRefusal) {
            appendBounded(sb, "\nMetadata:\n")
            if (includeRequirements)
                appendBounded(
                    sb,
                    "- Include `requirements` array summarizing 3-5 UI features after `sections`.\n",
                )
            if (includeExplanation)
                appendBounded(sb, "- Include `explanation` string after `requirements`.\n")
            if (includeRefusal)
                appendBounded(
                    sb,
                    "- Set non-empty `refusal` string ONLY if request is off-topic.\n",
                )
        }
        return sb.toString().trimEnd()
    }

    private fun appendBounded(sb: StringBuilder, text: String) {
        if (sb.length + text.length > limits.maxPromptChars) {
            throw A2uiCatalogException(
                "Semantic prompt exceeds maxPromptChars (${limits.maxPromptChars})."
            )
        }
        sb.append(text)
    }
}
