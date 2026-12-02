package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonObject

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

    private fun snippet() =
        PromptSnippet(documents, limits).also { it.definitions(OWNER, definitions) }

    private companion object {
        const val DEFS = "\$defs"

        /**
         * The generator's owner of the first catalog, so that a detail equals that catalog's block.
         */
        const val OWNER = "0"
    }
}
