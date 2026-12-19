package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Looks up one catalog's components in the text form [DirectJsonPromptGenerator] writes, for an
 * agent that puts only the components a turn needs into its prompt instead of the whole catalog.
 *
 * Immutable and thread-safe; nothing is cached. Construction copies the catalog's entries and
 * builds its schema once, linear in the catalog and not counted against `limits`. Each call costs
 * at most `limits.maxPromptChars` units of its own, counted as the generator counts them; one
 * component past the bound fails [componentIndex] for the whole catalog. References resolve as in
 * [DirectJsonPromptGenerator] given the same `referencedDocuments`; this class takes none by
 * default, so pass [protocolReferencedDocuments] to match the generator's text. [Anti-Pattern] The
 * text is catalog text: descriptions of a catalog the renderer sent inline are untrusted, and reach
 * the model as written except that index values and details cannot open or close an `a2ui` tag.
 * [Anti-Pattern] The keys of [componentIndex] and the names from [childSlotProperties] are lookup
 * keys as the catalog writes them, not prompt text: only a catalog loaded by `RcCatalog.fromJson`
 * at v1.0 or later has component and own-property names that are identifiers, and a property of an
 * included definition is unchecked. [Recipe] `CatalogLookup(catalog).componentDetail("Button")`
 *
 * @throws A2uiCatalogException from any call past `maxPromptChars`, for a value nested deeper than
 *   `maxJsonDepth`, and for a component that includes a chain of more than `maxJsonDepth`
 *   definitions.
 */
class CatalogLookup(
    catalog: RcCatalog,
    referencedDocuments: Map<String, JsonObject> = emptyMap(),
    private val limits: AgentLimits = AgentLimits(),
) {
    private val components: Map<String, JsonObject> = catalog.components.toMap()
    private val definitions = catalog.toSchema()[DEFS] as? JsonObject ?: JsonObject(emptyMap())
    private val documents = referencedDocuments.toMap()

    /**
     * Every component in catalog order, with the first sentence of the first line of its
     * description (empty without one), on one line.
     */
    fun componentIndex(): Map<String, String> {
        val snippet = snippet()
        val index = LinkedHashMap<String, String>()
        for ((name, schema) in components) {
            val from = snippet.length
            snippet.summary(schema, OWNER)
            index[name] = snippet.since(from)
        }
        return index
    }

    /**
     * The block the prompt generator writes for [name], without whitespace at its end: description,
     * included and required names, each property with type, default, description, slot and enum
     * values, and the example.
     *
     * Types are named, not printed. A type name is unique within one detail only: where the catalog
     * and a referenced document have keys that print alike, the one carrying a `#2` suffix can
     * differ from the whole prompt's.
     *
     * @throws IllegalArgumentException for a name the catalog does not have.
     */
    fun componentDetail(name: String): String {
        val schema =
            requireNotNull(components[name]) {
                "Unknown component: " + sanitizeEchoed(name, limits.maxEchoedValueChars)
            }
        val snippet = snippet()
        snippet.component(name, schema, OWNER)
        return snippet.toString().trimEnd()
    }

    /**
     * The properties of [name] that hold child component ids (a `$ref` ending `/ChildList`), those
     * of an included definition too; empty for a name the catalog does not have.
     */
    fun childSlotProperties(name: String): Set<String> {
        val schema = components[name] ?: return emptySet()
        return snippet().slotProperties(schema, OWNER)
    }

    /**
     * Compact one-line typed signatures (`Component(req:S, opt?:N, children?:#ids): First
     * sentence.`) for all catalog components in catalog order when [names] is null, or for the
     * distinct requested [names] in order.
     *
     * Omits structural keys and optional low-value style/scope-footgun properties (such as
     * `weight`, `modifier`, `colors`, `elevation`, `border`, `shape`, `typography`,
     * `contentPadding`, `interactionSource`, `testTag`) from the signature while `CatalogValidator`
     * still accepts them. Bounded by `limits.maxPromptChars` and `limits.maxJsonDepth`.
     *
     * @throws IllegalArgumentException when [names] contains a component name the catalog does not
     *   have.
     * @throws A2uiCatalogException when rendering exceeds `limits.maxPromptChars` or
     *   `limits.maxJsonDepth`.
     *
     * reversible · confirm at the tag gate
     */
    fun compactSignatures(names: Collection<String>? = null): Map<String, String> {
        val targetNames =
            if (names == null) {
                components.keys.toList()
            } else {
                names.distinct().also { list ->
                    for (name in list) {
                        require(name in components) {
                            "Unknown component: " + sanitizeEchoed(name, limits.maxEchoedValueChars)
                        }
                    }
                }
            }
        val snippet = snippet()
        val out = LinkedHashMap<String, String>(targetNames.size)
        for (name in targetNames) {
            val schema = components.getValue(name)
            val from = snippet.length
            val (props, required) = collectPropsAndRequired(schema)
            val orderedKeys =
                props.keys
                    .filter { key ->
                        key !in COMPACT_STRUCTURAL_KEYS &&
                            (key in required || key !in COMPACT_OMITTED_OPTIONAL_KEYS)
                    }
                    .sortedWith(compareByDescending<String> { it in required }.thenBy { it })
            snippet.fixed(sanitizeCompact(name))
            snippet.fixed("(")
            for ((idx, key) in orderedKeys.withIndex()) {
                if (idx > 0) snippet.fixed(", ")
                val typeCode = compactTypeOf(props.getValue(key))
                val optMark = if (key in required) "" else "?"
                snippet.fixed("${sanitizeCompact(key)}$optMark:$typeCode")
            }
            snippet.fixed(")")
            val summaryStart = snippet.length
            snippet.summary(schema, OWNER)
            val summary = snippet.since(summaryStart)
            val signature = snippet.since(from)
            out[name] =
                if (summary.isNotEmpty()) {
                    val head = signature.removeSuffix(summary)
                    snippet.fixed(": ")
                    "$head: $summary"
                } else {
                    signature
                }
        }
        return out
    }

    private fun collectPropsAndRequired(
        rootSchema: JsonObject
    ): Pair<Map<String, JsonObject>, Set<String>> {
        val props = LinkedHashMap<String, JsonObject>()
        val required = LinkedHashSet<String>()
        val stack = ArrayDeque<Pair<JsonObject, Int>>()
        val visitedDefs = HashSet<String>()
        stack.addLast(rootSchema to 0)
        while (stack.isNotEmpty()) {
            val (schema, depth) = stack.removeLast()
            if (depth > limits.maxJsonDepth) {
                throw A2uiCatalogException(
                    "Catalog schema exceeds maxJsonDepth (${limits.maxJsonDepth})."
                )
            }
            val ref = strOf(schema["\$ref"])
            if (ref != null && ref.startsWith("#/\$defs/")) {
                val defKey = ref.removePrefix("#/\$defs/")
                if (visitedDefs.add(defKey)) {
                    (definitions[defKey] as? JsonObject)?.let { stack.addLast(it to depth + 1) }
                }
            }
            (schema["allOf"] as? JsonArray)?.forEach { member ->
                if (member is JsonObject) stack.addLast(member to depth + 1)
            }
            (schema["properties"] as? JsonObject)?.forEach { (k, v) ->
                if (v is JsonObject && k !in props) props[k] = v
            }
            (schema["required"] as? JsonArray)?.forEach { item ->
                strOf(item)?.let { required.add(it) }
            }
        }
        return props to required
    }

    private fun compactTypeOf(propSchema: JsonObject): String {
        val ref = strOf(propSchema["\$ref"])
        val refType = ref?.substringAfterLast("/")
        val resolved =
            if (ref != null && ref.startsWith("#/\$defs/") && refType != null) {
                (definitions[refType] as? JsonObject) ?: propSchema
            } else {
                propSchema
            }
        val directEnum =
            (resolved["enum"] as? JsonArray)?.mapNotNull(::strOf)
                ?: (propSchema["enum"] as? JsonArray)?.mapNotNull(::strOf)
        if (!directEnum.isNullOrEmpty() && directEnum.size <= MAX_INLINE_ENUM) {
            return directEnum.joinToString("|", transform = ::sanitizeCompact)
        }
        return when (refType) {
            "Child",
            "ComponentId" -> "#id"
            "ChildList" -> "#ids"
            "DynamicString" -> "S"
            "DynamicNumber" -> "N"
            "DynamicBoolean" -> "B"
            "DynamicStringList" -> "S[]"
            "Action" -> "Act"
            null ->
                when (strOf(resolved["type"]) ?: strOf(propSchema["type"])) {
                    "string" -> "S"
                    "number",
                    "integer" -> "N"
                    "boolean" -> "B"
                    "array" -> "Arr"
                    "object" -> "Obj"
                    else -> "Any"
                }
            else -> sanitizeCompact(refType)
        }
    }

    private fun sanitizeCompact(raw: String): String =
        sanitizeForPrompt(raw, limits.maxEchoedValueChars)

    private fun strOf(el: JsonElement?): String? =
        (el as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun snippet() =
        PromptSnippet(documents, limits).also { it.definitions(OWNER, definitions) }

    private companion object {
        const val DEFS = "\$defs"
        const val MAX_INLINE_ENUM = 5

        val COMPACT_STRUCTURAL_KEYS =
            setOf(
                "id",
                "component",
                "catalogId",
                "@catalogId",
                "@accessibility",
                "@metadata",
                "@checks",
            )

        val COMPACT_OMITTED_OPTIONAL_KEYS =
            setOf(
                "weight",
                "modifier",
                "colors",
                "elevation",
                "border",
                "shape",
                "typography",
                "contentPadding",
                "interactionSource",
                "testTag",
            )

        /**
         * The generator's owner of the first catalog, so that a detail equals that catalog's block.
         */
        const val OWNER = "0"
    }
}
