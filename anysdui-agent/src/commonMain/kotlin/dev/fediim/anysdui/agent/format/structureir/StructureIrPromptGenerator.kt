package dev.fediim.anysdui.agent.format.structureir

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
 * Generates deterministic prompts teaching Nested Structure IR (`<a2ui-ir>` blocks, `$bind`,
 * `$event`, `$role`, `$composite`, and catalog component/role signatures).
 *
 * [Invariant] Enforces [AgentLimits.maxPromptChars] across generated text and neutralizes `a2ui`
 * tags in untrusted catalog/composite descriptions.
 *
 * reversible · confirm at the tag gate
 */
class StructureIrPromptGenerator(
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
            throw A2uiCatalogException("A Structure IR prompt needs at least one catalog.")
        }
        catalogPrompt =
            DirectJsonPromptGenerator(
                catalogs = catalogList,
                examples = exampleTurns,
                referencedDocuments = protocolReferencedDocuments,
                limits = limits,
            )
    }

    /** Generates the complete Structure IR prompt snippet for active catalogs and composites. */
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
            "Write UI responses as Nested Structure IR JSON inside $IR_OPEN_TAG...$IR_CLOSE_TAG tags."
        )
        appendLine(
            "- CREATE mode: emit {\"surfaceId\": \"...\", \"catalogId\": \"...\", \"root\": {...}, \"dataModel\": {...}}."
        )
        appendLine(
            "- EDIT mode: emit {\"surfaceId\": \"...\", \"upsert\": [...], \"deleteIds\": [...], \"dataModel\": {...}} (never delete \"root\")."
        )
        appendLine(
            "- Inline child component objects directly in slots (`child`, `children`, `content`, `tabs[].child`, `Modal` `trigger`/`content`, or `ChildList` `{\"path\": \"...\", \"template\": {...}}`)."
        )
        appendLine("- Directives:")
        appendLine(
            "  - \"\$bind\": \"/json/pointer\" binds a component's primary value property to the data model."
        )
        appendLine(
            "  - \"\$event\": \"action_name\" or {\"name\": \"...\", \"context\": {...}} lowers to an action event; omitted context on form submit actions auto-wires enclosing bound inputs."
        )
        appendLine(
            "  - \"\$role\": \"<role>\" resolves a component from the catalog ontology (e.g. display, input, action, container)."
        )
        appendLine(
            "  - \"\$composite\": \"<Name>\" instantiates a composite with optional `props` and inline `slots`."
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
            appendWithinLimit(sb, "- \$role \"$role\": $safeNames\n")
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
            appendWithinLimit(sb, "- $safeName($propList)$desc\n")
        }
    }

    private fun appendWithinLimit(sb: StringBuilder, text: String) {
        if (sb.length + text.length > limits.maxPromptChars) {
            throw A2uiCatalogException(
                "Structure IR prompt exceeds maxPromptChars (${limits.maxPromptChars})"
            )
        }
        sb.append(text)
    }

    internal companion object {
        const val IR_OPEN_TAG = "<a2ui-ir>"
        const val IR_CLOSE_TAG = "</a2ui-ir>"
    }
}
