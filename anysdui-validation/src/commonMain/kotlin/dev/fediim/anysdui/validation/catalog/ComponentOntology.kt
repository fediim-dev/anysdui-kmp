package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Semantic ontology, containment bounds, and parameter scope metadata parsed from a component's
 * schema.
 *
 * Immutable; read via [RcCatalog.ontologyOf] from the catalog's single construction-time parse.
 * Absent or non-ontology third-party metadata yields [EMPTY]. [Invariant] [traits],
 * [allowedParents], [allowedChildren], [propertyScopes], [propertyRequiredScopes], and [paramOrder]
 * reflect the catalog's declared `anysdui_ontology`, `allowedParents`, `allowedChildren`,
 * `x-scope`, and `x-requiresScope` entries.
 *
 * reversible · confirm at the tag gate
 */
data class ComponentOntology(
    val role: String? = null,
    val traits: Set<String> = emptySet(),
    val valueType: String? = null,
    val allowedParents: Set<String>? = null,
    val allowedChildren: Set<String>? = null,
    val propertyScopes: Map<String, String> = emptyMap(),
    val propertyRequiredScopes: Map<String, Set<String>> = emptyMap(),
    val paramOrder: List<String> = emptyList(),
) {
    companion object {
        /**
         * Empty [ComponentOntology] returned for unknown components or entries without ontology
         * metadata.
         *
         * reversible · confirm at the tag gate
         */
        val EMPTY: ComponentOntology = ComponentOntology()
    }
}

private val VALID_ROLES =
    setOf(
        "container",
        "display",
        "input",
        "action",
        "navigation",
        "overlay",
        "feedback",
        "embed",
    )

private val VALID_VALUE_TYPES = setOf("string", "boolean", "number", "stringList")

internal fun parseComponentOntologies(
    components: Map<String, JsonObject>,
    definitions: JsonObject,
): Map<String, ComponentOntology> = components.mapValues { (name, entry) ->
    parseComponentOntology(name, entry, definitions)
}

internal fun parseComponentOntology(
    name: String,
    entry: JsonObject,
    definitions: JsonObject,
): ComponentOntology {
    val where = "component '${echoedId(name)}'"
    val allowedParents = parseNameSet(entry, "allowedParents", where)
    val allowedChildren = parseNameSet(entry, "allowedChildren", where)

    var role: String? = null
    var traits: Set<String> = emptySet()
    var valueType: String? = null
    var paramOrder: List<String> = emptyList()

    val extensions = (entry["metadata"] as? JsonObject)?.get("extensions") as? JsonObject
    if (extensions != null && "anysdui_ontology" in extensions) {
        val ontology =
            extensions["anysdui_ontology"] as? JsonObject
                ?: throw RcCatalogMetadataException(
                    "'metadata.extensions.anysdui_ontology' of $where must be an object"
                )
        val parsedRole = (ontology["role"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (parsedRole == null || parsedRole !in VALID_ROLES) {
            throw RcCatalogMetadataException(
                "Invalid 'role' in 'metadata.extensions.anysdui_ontology' of $where"
            )
        }
        role = parsedRole

        if ("traits" in ontology) {
            val rawTraits =
                ontology["traits"] as? JsonArray
                    ?: throw RcCatalogMetadataException(
                        "'traits' in 'metadata.extensions.anysdui_ontology' of $where must be an array of strings"
                    )
            val parsedTraits = LinkedHashSet<String>()
            for (item in rawTraits) {
                val trait =
                    (item as? JsonPrimitive)
                        ?.takeIf { it.isString && it.content.isNotEmpty() }
                        ?.content
                        ?: throw RcCatalogMetadataException(
                            "'traits' in 'metadata.extensions.anysdui_ontology' of $where must contain non-empty strings"
                        )
                parsedTraits.add(trait)
            }
            traits = parsedTraits
        }

        if ("valueType" in ontology) {
            val parsedValueType =
                (ontology["valueType"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (parsedValueType == null || parsedValueType !in VALID_VALUE_TYPES) {
                throw RcCatalogMetadataException(
                    "Invalid 'valueType' in 'metadata.extensions.anysdui_ontology' of $where"
                )
            }
            valueType = parsedValueType
        }

        if ("paramOrder" in ontology) {
            val rawOrder =
                ontology["paramOrder"] as? JsonArray
                    ?: throw RcCatalogMetadataException(
                        "'paramOrder' in 'metadata.extensions.anysdui_ontology' of $where must be an array of strings"
                    )
            val parsedOrder = ArrayList<String>(rawOrder.size)
            for (item in rawOrder) {
                val paramName =
                    (item as? JsonPrimitive)
                        ?.takeIf { it.isString && it.content.isNotEmpty() }
                        ?.content
                        ?: throw RcCatalogMetadataException(
                            "'paramOrder' in 'metadata.extensions.anysdui_ontology' of $where must contain non-empty strings"
                        )
                parsedOrder.add(paramName)
            }
            paramOrder = parsedOrder
        }
    }

    val propertyScopes = LinkedHashMap<String, String>()
    val propertyRequiredScopes = LinkedHashMap<String, Set<String>>()
    collectPropertyScopes(
        entry,
        definitions,
        mutableSetOf(),
        0,
        propertyScopes,
        propertyRequiredScopes,
        where,
    )

    if (
        role == null &&
            traits.isEmpty() &&
            valueType == null &&
            allowedParents == null &&
            allowedChildren == null &&
            propertyScopes.isEmpty() &&
            propertyRequiredScopes.isEmpty() &&
            paramOrder.isEmpty()
    ) {
        return ComponentOntology.EMPTY
    }

    return ComponentOntology(
        role = role,
        traits = traits,
        valueType = valueType,
        allowedParents = allowedParents,
        allowedChildren = allowedChildren,
        propertyScopes = propertyScopes,
        propertyRequiredScopes = propertyRequiredScopes,
        paramOrder = paramOrder,
    )
}

private fun parseNameSet(entry: JsonObject, key: String, where: String): Set<String>? {
    if (key !in entry) return null
    val array =
        entry[key] as? JsonArray
            ?: throw RcCatalogException("'$key' of $where must be an array of strings")
    val result = LinkedHashSet<String>()
    for (item in array) {
        val text =
            (item as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotEmpty() }?.content
                ?: throw RcCatalogException("'$key' of $where must contain non-empty strings")
        result.add(text)
    }
    return result
}

private fun collectPropertyScopes(
    schema: JsonObject,
    definitions: JsonObject,
    visitedDefs: MutableSet<String>,
    depth: Int,
    outScopes: MutableMap<String, String>,
    outRequiredScopes: MutableMap<String, Set<String>>,
    where: String,
) {
    if (depth > MAX_JSON_DEPTH) return
    val ref = (schema["\$ref"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (ref != null && ref.startsWith("#/\$defs/")) {
        val defKey = ref.removePrefix("#/\$defs/")
        if (visitedDefs.add(defKey)) {
            (definitions[defKey] as? JsonObject)?.let { defObj ->
                collectPropertyScopes(
                    defObj,
                    definitions,
                    visitedDefs,
                    depth + 1,
                    outScopes,
                    outRequiredScopes,
                    where,
                )
            }
            visitedDefs.remove(defKey)
        }
    }
    (schema["allOf"] as? JsonArray)?.forEach { item ->
        (item as? JsonObject)?.let { sub ->
            collectPropertyScopes(
                sub,
                definitions,
                visitedDefs,
                depth + 1,
                outScopes,
                outRequiredScopes,
                where,
            )
        }
    }
    (schema["properties"] as? JsonObject)?.forEach { (propName, propVal) ->
        val propObj = propVal as? JsonObject ?: return@forEach
        if ("x-scope" in propObj) {
            val scope =
                (propObj["x-scope"] as? JsonPrimitive)
                    ?.takeIf { it.isString && it.content.isNotEmpty() }
                    ?.content
                    ?: throw RcCatalogException(
                        "'x-scope' of property '${echoedId(propName)}' in $where must be a non-empty string"
                    )
            outScopes[propName] = scope
        }
        if ("x-requiresScope" in propObj) {
            val reqArr =
                propObj["x-requiresScope"] as? JsonArray
                    ?: throw RcCatalogException(
                        "'x-requiresScope' of property '${echoedId(propName)}' in $where must be an array of strings"
                    )
            val reqSet = LinkedHashSet<String>()
            for (item in reqArr) {
                val scope =
                    (item as? JsonPrimitive)
                        ?.takeIf { it.isString && it.content.isNotEmpty() }
                        ?.content
                        ?: throw RcCatalogException(
                            "'x-requiresScope' of property '${echoedId(propName)}' in $where must contain non-empty strings"
                        )
                reqSet.add(scope)
            }
            outRequiredScopes[propName] = reqSet
        }
    }
}

/**
 * Collects modifier-op name to required composition scope sets from `$defs`, external
 * [extensionTypes], and component `$defs` `ModifierOps` schemas.
 *
 * reversible · confirm at the tag gate
 */
fun collectModifierRequiredScopes(
    defs: JsonObject,
    extensionTypes: JsonObject? = null,
    components: Map<String, JsonObject> = emptyMap(),
): Map<String, Set<String>> {
    val result = LinkedHashMap<String, MutableSet<String>>()

    fun scanVariants(holder: JsonObject?) {
        if (holder == null) return
        for (combiner in listOf("anyOf", "oneOf")) {
            val variants = holder[combiner] as? JsonArray ?: continue
            for (variant in variants) {
                val obj = variant as? JsonObject ?: continue
                val props = obj["properties"] as? JsonObject ?: continue
                val typeConst =
                    ((props["type"] as? JsonObject)?.get("const") as? JsonPrimitive)
                        ?.takeIf { it.isString && it.content.isNotEmpty() }
                        ?.content ?: continue
                val reqArr = obj["x-requiresScope"] as? JsonArray ?: continue
                for (item in reqArr) {
                    val scope =
                        (item as? JsonPrimitive)
                            ?.takeIf { it.isString && it.content.isNotEmpty() }
                            ?.content ?: continue
                    result.getOrPut(typeConst) { LinkedHashSet() }.add(scope)
                }
            }
        }
    }

    fun scanModifierOps(modifierOps: JsonObject?) {
        if (modifierOps == null) return
        scanVariants(modifierOps["items"] as? JsonObject)
        scanVariants(modifierOps)
    }

    scanModifierOps(defs["ModifierOps"] as? JsonObject)
    val extDefs = extensionTypes?.get("\$defs") as? JsonObject
    scanModifierOps(extDefs?.get("ModifierOps") as? JsonObject)
    for (entry in components.values) {
        val entryDefs = entry["\$defs"] as? JsonObject ?: continue
        scanModifierOps(entryDefs["ModifierOps"] as? JsonObject)
    }
    return result
}
