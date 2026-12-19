package dev.fediim.anysdui.runtime.codefirst

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.catalog.isUax31Identifier
import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * A component of a [CodeFirstCatalog]: the schema its document entry carries and the code that
 * draws it, held together so they cannot drift.
 *
 * [Invariant] [name] is a UAX #31 identifier and [schema] is the `catalog.json` entry for it.
 */
public interface CatalogComponent {
    public val name: String
    public val schema: JsonObject

    /** As [CatalogRenderer.isReady], for this component only. */
    public fun isReady(node: ComponentNode, scope: RenderScope): Boolean

    /** As [CatalogRenderer.Render], for this component only. */
    @Composable public fun Render(node: ComponentNode, scope: RenderScope)
}

/**
 * A component declared in code: [properties] build [schema], [content] draws it from the same
 * [ComponentProperty] names (reversible · confirm at the tag gate).
 *
 * [Invariant] [schema] is the flat A2UI basic shape: `type`, `description`, `properties` (the
 * `component` constant first, then [properties] in order) and `required` (`component` first, then
 * the required properties in order), plus `metadata.extensions.anysdui_ontology` when [role] is
 * non-null and `allowedParents` / `allowedChildren` when provided. Derived traits (`has_children`,
 * `requires_parent`, `bounded_children`, `interactive`) are merged with [traits] and sorted. It
 * injects no `weight`; declare one with [ComponentProperty.custom] when the component sits in a
 * basic Row or Column.
 *
 * @param isReady asked before each [content] pass; false draws the surface's loading slot.
 * @throws IllegalArgumentException when [name] is not an identifier, two [properties] share a name,
 *   [traits] or [valueType] is given without a [role], [allowedParents]/[allowedChildren] is empty
 *   or contains a non-UAX-31 identifier, or [valueType] is not one of `string`, `boolean`,
 *   `number`, `stringList`.
 */
public class CodeFirstComponent(
    override val name: String,
    description: String,
    properties: List<ComponentProperty>,
    private val isReady: (ComponentNode, RenderScope) -> Boolean = { _, _ -> true },
    role: SduiSemanticRole? = null,
    traits: Set<String> = emptySet(),
    valueType: String? = null,
    allowedParents: List<String>? = null,
    allowedChildren: List<String>? = null,
    private val content: @Composable (node: ComponentNode, scope: RenderScope) -> Unit,
) : CatalogComponent {
    init {
        require(isUax31Identifier(name)) { "Invalid UAX #31 component identifier: '$name'" }
        val seen = HashSet<String>()
        for (property in properties) {
            require(seen.add(property.name)) {
                "Duplicate property name '${property.name}' in component '$name'"
            }
        }
        require(role != null || (traits.isEmpty() && valueType == null)) {
            "Component '$name' cannot declare traits or valueType without a role"
        }
        allowedParents?.let { parents ->
            require(
                parents.isNotEmpty() && parents.all { !it.startsWith("@") && isUax31Identifier(it) }
            ) {
                "Invalid allowedParents in component '$name': must be non-empty UAX #31 identifiers"
            }
        }
        allowedChildren?.let { children ->
            require(
                children.isNotEmpty() &&
                    children.all { !it.startsWith("@") && isUax31Identifier(it) }
            ) {
                "Invalid allowedChildren in component '$name': must be non-empty UAX #31 identifiers"
            }
        }
        if (valueType != null) {
            require(valueType in ALLOWED_VALUE_TYPES) {
                "Invalid valueType '$valueType' in component '$name'"
            }
        }
    }

    override val schema: JsonObject =
        buildCodeFirstSchema(
            name = name,
            description = description,
            properties = properties,
            role = role,
            traits = traits,
            valueType = valueType,
            allowedParents = allowedParents,
            allowedChildren = allowedChildren,
        )

    override fun isReady(node: ComponentNode, scope: RenderScope): Boolean =
        isReady.invoke(node, scope)

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope): Unit = content(node, scope)
}

/**
 * Each component of this loaded catalog as a [CatalogComponent] whose schema is the entry as loaded
 * and whose drawing and readiness are [renderer]'s, so a base catalog can be merged into a
 * [CodeFirstCatalog].
 *
 * [Invariant] Entries keep their order. The base catalog's theme and extension profile are not
 * carried. A `$ref` to one of its leaf `$defs` (such as the basic catalog's `#/$defs/Weight`) is
 * replaced by that definition, the referring object's own keys winning. A `$ref` to any other
 * `$def` (a non-leaf definition or `anyComponent`/`anyFunction`) is kept as written; the merged
 * document carries none of the base `$defs`, so that reference dangles, and a base catalog that
 * relies on such references is not supported.
 *
 * @throws IllegalArgumentException when [renderer] cannot render a listed component (the message
 *   names the first).
 */
public fun RcCatalog.componentsRenderedBy(renderer: CatalogRenderer): List<CatalogComponent> =
    components.map { (name, entry) ->
        require(renderer.canRender(name)) {
            "Renderer '${echoedId(renderer.catalogId)}' cannot render component " +
                "'${echoedId(name)}' of catalog '${echoedId(catalogId)}'"
        }
        object : CatalogComponent {
            override val name: String = name
            override val schema: JsonObject = inlineLeafDefinitions(entry, definitions)

            override fun isReady(node: ComponentNode, scope: RenderScope): Boolean =
                renderer.isReady(node, scope)

            @Composable
            override fun Render(node: ComponentNode, scope: RenderScope) =
                renderer.Render(node, scope)
        }
    }

/**
 * [element] with every `{"$ref": "#/$defs/<name>"}` whose [definitions] entry is a leaf (a JSON
 * object that is not `anyComponent`/`anyFunction` and has none of `$ref`, `properties`, `items`,
 * `allOf`, `oneOf`, `anyOf`) replaced by that entry merged under the referring object's other keys;
 * any other reference stays as written.
 */
private fun inlineLeafDefinitions(element: JsonObject, definitions: JsonObject): JsonObject =
    inlineLeafDefinitionsIn(element, definitions) as JsonObject

private fun inlineLeafDefinitionsIn(element: JsonElement, definitions: JsonObject): JsonElement =
    when (element) {
        is JsonObject -> {
            val ref = (element[REF] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val leaf = ref?.removePrefix(LOCAL_DEFS)?.takeIf { it != ref }
            val definition = leaf?.let { definitions[it] } as? JsonObject
            if (
                definition != null &&
                    leaf !in UNION_DEFS &&
                    NON_LEAF_KEYWORDS.none { it in definition }
            ) {
                JsonObject(definition + (element - REF))
            } else {
                JsonObject(element.mapValues { inlineLeafDefinitionsIn(it.value, definitions) })
            }
        }
        is JsonArray -> JsonArray(element.map { inlineLeafDefinitionsIn(it, definitions) })
        else -> element
    }

private const val REF = "\$ref"
private const val LOCAL_DEFS = "#/\$defs/"
private val UNION_DEFS = setOf("anyComponent", "anyFunction")
private val NON_LEAF_KEYWORDS = setOf(REF, "properties", "items", "allOf", "oneOf", "anyOf")
private val ALLOWED_VALUE_TYPES = setOf("string", "boolean", "number", "stringList")
private val CHILD_REFS =
    setOf("common_types.json#/\$defs/Child", "common_types.json#/\$defs/ChildList")
private val ACTION_REFS = setOf("common_types.json#/\$defs/Action")

private fun buildCodeFirstSchema(
    name: String,
    description: String,
    properties: List<ComponentProperty>,
    role: SduiSemanticRole?,
    traits: Set<String>,
    valueType: String?,
    allowedParents: List<String>?,
    allowedChildren: List<String>?,
): JsonObject {
    val entries = LinkedHashMap<String, JsonElement>()
    if (allowedChildren != null) {
        entries["allowedChildren"] = JsonArray(allowedChildren.distinct().map(::JsonPrimitive))
    }
    if (allowedParents != null) {
        entries["allowedParents"] = JsonArray(allowedParents.distinct().map(::JsonPrimitive))
    }
    entries["description"] = JsonPrimitive(description)
    if (role != null) {
        val hasChildren = properties.any { schemaReferencesRef(it.schema, CHILD_REFS) }
        val hasAction = properties.any { schemaReferencesRef(it.schema, ACTION_REFS) }
        val hasTwoWay =
            "two_way" in traits || properties.any { it.schema["x-twoWay"] == JsonPrimitive(true) }
        val derivedTraits = buildSet {
            if (hasChildren) add("has_children")
            if (!allowedParents.isNullOrEmpty()) add("requires_parent")
            if (!allowedChildren.isNullOrEmpty()) add("bounded_children")
            if (
                role == SduiSemanticRole.INPUT ||
                    role == SduiSemanticRole.ACTION ||
                    hasTwoWay ||
                    hasAction
            ) {
                add("interactive")
            }
            addAll(traits)
        }
            .sorted()
        entries["metadata"] = buildJsonObject {
            put(
                "extensions",
                buildJsonObject {
                    put(
                        "anysdui_ontology",
                        buildJsonObject {
                            put("role", JsonPrimitive(role.wireName))
                            put("traits", JsonArray(derivedTraits.map(::JsonPrimitive)))
                            if (valueType != null) {
                                put("valueType", JsonPrimitive(valueType))
                            }
                            val paramOrder = properties.map { it.name }.filter { it != "modifier" }
                            if (paramOrder.isNotEmpty()) {
                                put("paramOrder", JsonArray(paramOrder.map(::JsonPrimitive)))
                            }
                        },
                    )
                },
            )
        }
    }
    entries["properties"] =
        JsonObject(
            mapOf("component" to JsonObject(mapOf("const" to JsonPrimitive(name)))) +
                properties.associate { it.name to it.schema }
        )
    entries["required"] =
        JsonArray(
            (listOf("component") + properties.filter { it.required }.map { it.name }).map {
                JsonPrimitive(it)
            }
        )
    entries["type"] = JsonPrimitive("object")
    return JsonObject(entries)
}

private fun schemaReferencesRef(element: JsonElement, targets: Set<String>): Boolean =
    when (element) {
        is JsonObject -> {
            val ref = (element[REF] as? JsonPrimitive)?.takeIf { it.isString }?.content
            (ref != null && ref in targets) ||
                element.values.any { schemaReferencesRef(it, targets) }
        }
        is JsonArray -> element.any { schemaReferencesRef(it, targets) }
        else -> false
    }
