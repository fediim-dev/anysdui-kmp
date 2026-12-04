package dev.fediim.anysdui.runtime.codefirst

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.catalog.isUax31Identifier
import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A component catalog declared in code (C5's manual path; KSP is preferred): one value that is the
 * renderer and, through [document], the `catalog.json` the validator and an agent read.
 *
 * [Invariant] The same declarations give the same [document], byte for byte once printed; no
 * reflection. [Invariant] The document is the `catalog.json` shape only: no extension profile, no
 * theme. Unlike a KSP catalog it is not a `ResourceResolver`. [Invariant] A node whose component is
 * not declared draws as unknown and counts as ready. [Invariant] A non-empty [title] or
 * [description] is the document's top-level `title` or `description`; a null or empty one adds no
 * key and changes nothing else.
 *
 * @param functions function schemas carried into the document as given.
 * @throws IllegalArgumentException when two [components] share a name (the message names it), or
 *   when a component name or a key of its schema's `properties` is not a UAX #31 identifier, so a
 *   hand-written [CatalogComponent] meets the same identifier rule as [CodeFirstComponent].
 */
@Stable
public class CodeFirstCatalog(
    override val catalogId: String,
    components: List<CatalogComponent>,
    functions: Map<String, JsonObject> = emptyMap(),
    instructions: String? = null,
    title: String? = null,
    description: String? = null,
) : CatalogRenderer {
    private val byName: Map<String, CatalogComponent>

    init {
        val seen = LinkedHashMap<String, CatalogComponent>()
        for (component in components) {
            require(isUax31Identifier(component.name)) {
                "Invalid UAX #31 component identifier: '${echoedId(component.name)}'"
            }
            for (key in (component.schema["properties"] as? JsonObject)?.keys.orEmpty()) {
                require(isUax31Identifier(key)) {
                    "Invalid UAX #31 property identifier '${echoedId(key)}' in component " +
                        "'${component.name}'"
                }
            }
            require(seen.put(component.name, component) == null) {
                "Duplicate component name '${component.name}' in catalog '$catalogId'"
            }
        }
        byName = seen
    }

    override val supportedComponentNames: Set<String> = byName.keys

    /** The `catalog.json` document, with `protocolVersion` `"1.0"` and components by name. */
    public val document: JsonObject =
        RcCatalog(
                catalogId = catalogId,
                protocolVersion = "1.0",
                components =
                    byName.entries.sortedBy { it.key }.associate { it.key to it.value.schema },
                functions = functions,
                theme = JsonObject(emptyMap()),
                definitions = JsonObject(emptyMap()),
                instructions = instructions,
                declaredProtocolVersion = "1.0",
            )
            .toSchema()
            .let { schema ->
                val named = LinkedHashMap<String, JsonElement>()
                for ((key, value) in schema) {
                    named[key] = value
                    if (key == "catalogId") {
                        if (!title.isNullOrEmpty()) named["title"] = JsonPrimitive(title)
                        if (!description.isNullOrEmpty())
                            named["description"] = JsonPrimitive(description)
                    }
                }
                JsonObject(named)
            }

    /** This catalog with a STRICT-capable validator built from [document]. */
    public fun registration(): CatalogRegistration<CatalogRenderer> =
        CatalogRegistration(this, CatalogValidator.fromJsonObject(document))

    override fun isReady(node: ComponentNode, scope: RenderScope): Boolean =
        byName[node.component]?.isReady(node, scope) ?: true

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        val component = byName[node.component]
        if (component == null) scope.UnknownComponent(node) else component.Render(node, scope)
    }
}
