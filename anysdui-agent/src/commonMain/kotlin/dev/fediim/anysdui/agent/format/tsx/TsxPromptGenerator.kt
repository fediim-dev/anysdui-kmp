package dev.fediim.anysdui.agent.format.tsx

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.format.directjson.DirectJsonPromptGenerator
import dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * Generates deterministic prompts teaching static declarative TSX (`<a2ui-tsx>` blocks,
 * `<Surface>`, `<Edit>`, `$bind`, `$event`, `$role`, `$composite`, `data("/path").map(...)`, and
 * catalog signatures).
 *
 * [Invariant] Enforces [AgentLimits.maxPromptChars] and neutralizes `a2ui` tags in untrusted
 * catalog and composite descriptions.
 */
class TsxPromptGenerator(
    catalogs: List<RcCatalog>,
    private val compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    examples: List<List<A2uiMessage>> = emptyList(),
    private val limits: AgentLimits = AgentLimits(),
) : PromptGenerator {
    private val catalogList = catalogs.toList()
    private val exampleTurns = examples.map { it.toList() }
    private val catalogPrompt: DirectJsonPromptGenerator

    init {
        if (catalogList.isEmpty()) {
            throw A2uiCatalogException("A TSX prompt needs at least one catalog.")
        }
        catalogPrompt =
            DirectJsonPromptGenerator(
                catalogs = catalogList,
                examples = exampleTurns,
                referencedDocuments = protocolReferencedDocuments,
                limits = limits,
            )
    }

    /** Generates the complete TSX prompt snippet for active catalogs and composites. */
    override fun generate(): String {
        val sb = StringBuilder()
        appendWithinLimit(sb, baseRules())
        for (i in catalogList.indices) {
            appendWithinLimit(sb, "\n")
            appendWithinLimit(sb, catalogPrompt.catalogText(i))
            appendRolesSummary(sb, catalogList[i])
        }
        appendCompositesSection(sb)
        if (exampleTurns.isNotEmpty()) {
            appendWithinLimit(sb, "\n")
            appendWithinLimit(sb, catalogPrompt.examplesText(exampleTurns))
        }
        return sb.toString()
    }

    internal fun baseRules(): String = buildString {
        appendLine(
            "Write UI responses as static declarative TSX inside $TSX_OPEN_TAG...$TSX_CLOSE_TAG tags."
        )
        appendLine(
            "- CREATE mode: emit <Surface surfaceId=\"...\" catalogId=\"...\" dataModel={{...}}><Root ... /></Surface>."
        )
        appendLine(
            "- EDIT mode: emit <Edit surfaceId=\"...\" deleteIds={[...]} dataModel={{...}}><Upsert ... /></Edit> (never delete \"root\")."
        )
        appendLine(
            "- Nest child JSX elements directly inside parents (`children`, `content`, `child`) or use `data(\"/path\").map((item, idx) => <Item ... />)` for `ChildList` templates."
        )
        appendLine("- Directives:")
        appendLine(
            "  - `\$bind=\"/json/pointer\"` binds a component's primary value property to the data model."
        )
        appendLine(
            "  - `\$event=\"action_name\"` or `\$event={{ name: \"...\", context: {...} }}` lowers to an action event."
        )
        appendLine(
            "  - `<Role \$role=\"<role>\" ... />` resolves a component from the catalog ontology."
        )
        appendLine(
            "  - `<CompositeName ... />` (`\$composite`) instantiates a composite with static props and optional child slots."
        )
        appendLine(
            "- Static only: no JS calls (other than `data(\"/path\")` and `.map(...)`), no operators, no spreads, no `\${...}` templates, no `import`, no `<script>`."
        )
    }

    private fun appendRolesSummary(sb: StringBuilder, catalog: RcCatalog) {
        val byRole = LinkedHashMap<String, MutableList<String>>()
        for (name in catalog.components.keys) {
            val role = catalog.ontologyOf(name).role ?: continue
            byRole.getOrPut(role) { ArrayList() }.add(name)
        }
        if (byRole.isEmpty()) return
        appendWithinLimit(
            sb,
            "Roles in ${sanitizeForPrompt(catalog.catalogId, limits.maxEchoedValueChars)}:\n",
        )
        for ((role, names) in byRole) {
            val safeNames =
                names.joinToString(", ") { sanitizeForPrompt(it, limits.maxEchoedValueChars) }
            appendWithinLimit(sb, "- <Role \$role=\"$role\" />: $safeNames\n")
        }
    }

    private fun appendCompositesSection(sb: StringBuilder) {
        if (compositeRegistry.definitions.isEmpty()) return
        appendWithinLimit(sb, "\nComposites (\$composite):\n")
        for ((name, def) in compositeRegistry.definitions) {
            val safeName = sanitizeForPrompt(name, limits.maxEchoedValueChars)
            val propList =
                def.properties.values.joinToString(", ") { p ->
                    val safeProp = sanitizeForPrompt(p.name, limits.maxEchoedValueChars)
                    "$safeProp:${p.type.name}"
                }
            val desc =
                def.description
                    ?.takeIf { it.isNotBlank() }
                    ?.let { " - " + sanitizeForPrompt(it, 200) }
                    .orEmpty()
            appendWithinLimit(sb, "- <$safeName $propList />$desc\n")
        }
    }

    private fun appendWithinLimit(sb: StringBuilder, text: String) {
        if (sb.length + text.length > limits.maxPromptChars) {
            throw A2uiCatalogException(
                "TSX prompt exceeds maxPromptChars (${limits.maxPromptChars})"
            )
        }
        sb.append(text)
    }

    internal companion object {
        const val TSX_OPEN_TAG = "<a2ui-tsx>"
        const val TSX_CLOSE_TAG = "</a2ui-tsx>"
    }
}
