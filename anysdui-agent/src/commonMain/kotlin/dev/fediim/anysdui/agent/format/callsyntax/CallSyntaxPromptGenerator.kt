package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.design.DesignGuides
import dev.fediim.anysdui.agent.design.section
import dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.prompt.PromptGenerator
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.agent.validation.STRUCTURAL_KEYS
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Generates deterministic KSP-driven Compose-style Call Syntax prompts (syntax rules, optional
 * [DesignGuides] section, prioritized `x-preferred`/shortlisted signatures, `$defs` modifier/token
 * docs, `$composite` definitions, and decompiled examples) within [AgentLimits.maxPromptChars].
 *
 * reversible · confirm at the tag gate
 */
class CallSyntaxPromptGenerator(
    catalogs: List<RcCatalog>,
    compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    private val shortlist: Collection<String>? = null,
    private val preferPreferred: Boolean = true,
    examples: List<List<A2uiMessage>> = emptyList(),
    private val limits: AgentLimits = AgentLimits(),
    ontologyOverlays: List<OntologyOverlay> = emptyList(),
    referencedDocuments: Map<String, JsonObject> = protocolReferencedDocuments,
    private val designGuides: DesignGuides? = null,
    private val platform: AnysduiPlatform? = null,
) : PromptGenerator {

    private val catalogList = catalogs.toList()
    private val exampleTurns = examples.map { it.toList() }
    private val schemaIndex: CallSyntaxSchemaIndex

    init {
        if (catalogList.isEmpty()) {
            throw A2uiCatalogException("A call syntax prompt needs at least one catalog.")
        }
        schemaIndex =
            CallSyntaxSchemaIndex(
                catalogs = catalogList,
                baseComposites = compositeRegistry,
                limits = limits,
                ontologyOverlays = ontologyOverlays,
                referencedDocuments = referencedDocuments,
            )
    }

    /** Generates the complete Call Syntax prompt for configured catalogs, guides, and examples. */
    override fun generate(): String {
        val sb = StringBuilder()
        appendBounded(sb, baseRules())
        val guideText = designGuides?.section(platform)?.trim().orEmpty()
        if (guideText.isNotEmpty()) {
            appendBounded(sb, "\n")
            appendBounded(sb, safePrompt(guideText, limits.maxPromptChars))
            appendBounded(sb, "\n")
        }
        for (catalog in catalogList) {
            appendBounded(sb, "\n")
            appendBounded(sb, catalogSection(catalog, shortlist))
        }
        appendCompositesSection(sb)
        appendExamplesSection(sb)
        return sb.toString().trimEnd()
    }

    /** Returns the invariant Compose-style Call Syntax rules block. */
    fun baseRules(): String = buildString {
        appendLine(
            "Write UI responses using concise Compose-style calls wrapped inside $CALL_SYNTAX_OPEN_TAG...$CALL_SYNTAX_CLOSE_TAG tags."
        )
        appendLine(
            "- Surface wrapper: `Surface(surfaceId = \"main\", catalogId = \"...\", dataModel = { ... }) { <Root> }` or emit `<Root>` directly when ids match the turn context."
        )
        appendLine(
            "- Arguments: pass leading parameters positionally in `paramOrder` or by `name = value`; put the primary child/children inside a trailing `{ ... }` block."
        )
        appendLine(
            "- Named slots: bind extra child slots explicitly (`trigger = { ... }`, `topBar = { ... }`) before the trailing `{ ... }` body."
        )
        appendLine(
            "- Bindings & actions: use `bind(\"/pointer\")` for dynamic state, `event(\"action\", { key = bind(\"/p\") })` for actions, `items(\"/list\") { <ItemTemplate> }` for `ChildList` data templates, and `role(\"<role>\")` for role placeholders."
        )
        appendLine(
            "- Styling & scope: chain modifiers with `Modifier.padding(16).fillMaxWidth()` (or pass as first arg); localize themes with `ThemeScope(mode = \"dark\", colors = { ... }) { ... }`."
        )
        appendLine(
            "- Static only: emit Kotlin-style function calls (`Column { Text(\"Hi\") }`), literals, and `listOf(...)`/`[...]` or `{ k = v }` maps — never `<Tag>` JSX/XML syntax, loops, `if`, lambdas with code, or imports."
        )
        appendLine(
            "- URLs: use real addresses given in the prompt or bind media URLs with `bind(\"/...\")`; avoid placeholder hosts (`example.com`, `example.org`, `placeholder.com`, `localhost`)."
        )
    }

    internal fun catalogIndexSection(catalog: RcCatalog): String = buildString {
        appendLine("### Catalog: ${safePrompt(catalog.catalogId, limits.maxPromptChars)}")
        catalog.instructions
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let {
                appendLine(safePrompt(it, limits.maxPromptChars)).appendLine()
            }
        val names = orderedComponentNames(catalog, namesFilter = null)
        appendLine("### Component Index")
        for (name in names) {
            val desc =
                firstSentence(stringOf(catalog.components[name]?.get("description")).orEmpty())
            val pref = if (schemaIndex.isPreferred(catalog.catalogId, name)) " [preferred]" else ""
            appendLine(
                "- ${safePrompt(name, limits.maxEchoedValueChars)}$pref: ${safePrompt(desc, 200)}"
            )
        }
    }

    internal fun catalogSection(
        catalog: RcCatalog,
        namesFilter: Collection<String>?,
    ): String = buildString {
        appendLine("### Catalog: ${safePrompt(catalog.catalogId, limits.maxPromptChars)}")
        catalog.instructions
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let {
                appendLine(safePrompt(it, limits.maxPromptChars)).appendLine()
            }
        val names = orderedComponentNames(catalog, namesFilter)
        if (!hasMultiChildContainer(catalog)) {
            val sample = catalog.components.keys.sorted().take(4).joinToString(", ") { "`$it`" }
            appendLine(
                "- Standalone root: this catalog has no multi-child layout containers — emit one of its declared components ($sample) directly as the root call instead of inventing `Column`, `Card`, `Box`, or `Text`."
            )
        }
        appendLine("### Components")
        for (name in names) {
            appendLine("- ${componentSignatureLine(catalog.catalogId, name)}")
        }
        appendTokensAndModifiers(this, catalog.catalogId, names)
    }

    private fun orderedComponentNames(
        catalog: RcCatalog,
        namesFilter: Collection<String>?,
    ): List<String> {
        val base =
            if (namesFilter != null) namesFilter.distinct().filter { it in catalog.components }
            else catalog.components.keys.toList()
        if (!preferPreferred) return base
        return base.sortedWith(
            compareByDescending<String> { schemaIndex.isPreferred(catalog.catalogId, it) }
        )
    }

    private fun componentSignatureLine(catalogId: String, name: String): String {
        val def =
            schemaIndex.definitionOf(catalogId, name)
                ?: return safePrompt(name, limits.maxEchoedValueChars)
        val ontology = schemaIndex.ontologyOf(catalogId, name)
        val ordered = schemaIndex.orderedParams(catalogId, name)
        val trailing = schemaIndex.trailingBodySlot(catalogId, name, emptySet())?.first
        val params =
            ordered
                .filter { it != trailing && it !in STRUCTURAL_KEYS }
                .take(8)
                .joinToString(", ") { prop ->
                    val req = if (prop in def.required) "" else "?"
                    val typeLabel = summarizePropType(catalogId, def.properties[prop])
                    val scopeTag = ontology.propertyScopes[prop]?.let { " [$it]" }.orEmpty()
                    "${safePrompt(prop, limits.maxEchoedValueChars)}$req: $typeLabel$scopeTag"
                }
        val blockSuffix =
            if (trailing != null) {
                val scopeTag = ontology.propertyScopes[trailing]?.let { " ($it)" }.orEmpty()
                " { $trailing$scopeTag }"
            } else ""
        val pref = if (schemaIndex.isPreferred(catalogId, name)) " ★" else ""
        val desc =
            schemaIndex.catalogsById[catalogId]
                ?.components
                ?.get(name)
                ?.get("description")
                ?.let { firstSentence(stringOf(it).orEmpty()) }
                .orEmpty()
        val head = "${safePrompt(name, limits.maxEchoedValueChars)}($params)$blockSuffix$pref"
        return if (desc.isNotEmpty()) "$head — ${safePrompt(desc, 200)}" else head
    }

    private fun summarizePropType(
        catalogId: String,
        propDef: dev.fediim.anysdui.validation.CatalogValidator.PropertyDefinition?,
    ): String {
        if (propDef == null) return "Any"
        val ref = propDef.ref
        if (ref != null) {
            val shortRef = ref.substringAfterLast('/')
            if (
                shortRef in
                    setOf(
                        "Child",
                        "ChildList",
                        "Action",
                        "DynamicString",
                        "DynamicNumber",
                        "DynamicBoolean",
                        "DynamicStringList",
                    )
            ) {
                return shortRef
            }
            val resolved = schemaIndex.unwrapPropertySchemaWithDoc(catalogId, propDef)
            val enums = extractEnums(catalogId, resolved?.first, resolved?.second)
            if (enums.isNotEmpty()) return "$shortRef(${enums.take(6).joinToString("|")})"
            return shortRef
        }
        val schema = propDef.schema ?: return "Any"
        val enums = extractEnums(catalogId, schema)
        if (enums.isNotEmpty()) return enums.take(6).joinToString("|")
        return stringOf(schema["type"]) ?: "Any"
    }

    private fun extractEnums(
        catalogId: String,
        schema: JsonObject?,
        ownerDoc: JsonObject? = null,
    ): List<String> {
        if (schema == null) return emptyList()
        return schemaIndex
            .collectBranchesWithDocs(catalogId, schema, ownerDoc)
            .flatMap { (branch, branchDoc) ->
                val direct = (branch["enum"] as? JsonArray).orEmpty().mapNotNull { stringOf(it) }
                val valProp = ((branch["properties"] as? JsonObject)?.get("value") as? JsonObject)
                val nested =
                    valProp
                        ?.let { vp ->
                            schemaIndex.collectBranches(catalogId, vp, branchDoc).flatMap { b ->
                                (b["enum"] as? JsonArray).orEmpty().mapNotNull { stringOf(it) }
                            }
                        }
                        .orEmpty()
                direct + nested
            }
            .distinct()
    }

    private fun appendTokensAndModifiers(
        sb: StringBuilder,
        catalogId: String,
        componentNames: List<String>,
    ) {
        val sampleWithMod =
            componentNames.firstOrNull {
                "modifier" in schemaIndex.definitionOf(catalogId, it)?.properties.orEmpty()
            } ?: return
        val ops = CallSyntaxModifierLowering.extractOpSpecs(schemaIndex, catalogId, sampleWithMod)
        if (ops.isEmpty()) return
        sb.appendLine().appendLine("### Modifiers (`Modifier.<op>(...)`)")
        for ((opName, specs) in ops) {
            for (spec in specs) {
                val args =
                    spec.paramOrder.joinToString(", ") { k ->
                        val req = if (k in spec.required) "" else "?"
                        val enums = extractEnums(catalogId, spec.properties[k], spec.ownerDoc)
                        val ty =
                            if (enums.isNotEmpty()) enums.joinToString("|")
                            else stringOf(spec.properties[k]?.get("type")) ?: "Any"
                        "$k$req: $ty"
                    }
                val scopeNote =
                    spec.requiredScopes?.let { " [requires: ${it.joinToString("/")}]" }.orEmpty()
                sb.appendLine("- Modifier.$opName($args)$scopeNote")
            }
        }
    }

    private fun appendCompositesSection(sb: StringBuilder) {
        val defs = schemaIndex.compositeRegistry.definitions
        if (defs.isEmpty()) return
        appendBounded(sb, "\n### Composites\n")
        for ((name, def) in defs) {
            val args =
                def.properties.values.joinToString(", ") {
                    "${safePrompt(it.name, limits.maxEchoedValueChars)}: ${it.type.name}"
                }
            val desc = def.description?.let { " — ${safePrompt(firstSentence(it), 200)}" }.orEmpty()
            appendBounded(sb, "- ${safePrompt(name, limits.maxEchoedValueChars)}($args)$desc\n")
        }
    }

    private fun appendExamplesSection(sb: StringBuilder) {
        if (exampleTurns.isEmpty()) return
        val decompiler = CallSyntaxDecompiler(schemaIndex, limits)
        var emitted = 0
        for (turn in exampleTurns) {
            val code = decompiler.decompile(turn).trim()
            if (code.isNotEmpty() && "/* unresolved" !in code) {
                if (emitted == 0) appendBounded(sb, "\n### Examples\n")
                appendBounded(
                    sb,
                    "Example ${emitted + 1}:\n$CALL_SYNTAX_OPEN_TAG\n${safePrompt(code, limits.maxPromptChars)}\n$CALL_SYNTAX_CLOSE_TAG\n",
                )
                emitted++
            }
        }
    }

    private fun safePrompt(text: String, maxChars: Int): String = sanitizeForPrompt(text, maxChars)

    private fun appendBounded(sb: StringBuilder, text: String) {
        if (sb.length + text.length > limits.maxPromptChars) {
            throw A2uiCatalogException(
                "Call syntax prompt exceeds maxPromptChars (${limits.maxPromptChars})."
            )
        }
        sb.append(text)
    }

    private fun firstSentence(text: String): String {
        val line = text.lineSequence().firstOrNull()?.trim().orEmpty()
        val dot = line.indexOf(". ")
        return if (dot > 0) line.substring(0, dot + 1) else line
    }

    private fun hasMultiChildContainer(catalog: RcCatalog): Boolean =
        catalog.components.values.any { comp ->
            val objs = buildList {
                add(comp)
                (comp["allOf"] as? JsonArray)?.filterIsInstance<JsonObject>()?.let(::addAll)
            }
            objs.any { o ->
                (o["properties"] as? JsonObject)?.values?.any(::propReferencesChildList) == true
            }
        }

    private fun propReferencesChildList(prop: JsonElement?): Boolean {
        val obj = prop as? JsonObject ?: return false
        val ref = stringOf(obj["\$ref"])
        if (ref != null && (ref.endsWith("/ChildList") || ref == "ChildList")) return true
        return listOf("oneOf", "anyOf", "allOf").any { k ->
            (obj[k] as? JsonArray)?.any(::propReferencesChildList) == true
        }
    }
}
