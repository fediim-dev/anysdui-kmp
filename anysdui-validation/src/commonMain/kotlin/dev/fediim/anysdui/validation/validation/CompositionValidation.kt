package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.MAX_ECHOED_ID_LENGTH
import dev.fediim.anysdui.validation.MAX_ECHOED_LIST_ITEMS
import dev.fediim.anysdui.validation.componentIdOf
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedList
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Distinct composition errors reported per message; later failures share one overflow error. */
internal const val MAX_COMPOSITION_ERRORS = 100

/**
 * What [compositionErrors] found. [errors] holds each built error once and the shared overflow
 * error once, in the order found; [firstErrorByChild] holds, for the index of each offending child,
 * the first error that child got (the shared overflow error for a child found after the cap), so a
 * caller recovers a child once however many parents refuse it.
 */
internal class CompositionErrors(
    val errors: List<A2uiError.Validation>,
    val firstErrorByChild: Map<Int, A2uiError.Validation>,
)

/**
 * Checks the catalogs' `allowedParents`/`allowedChildren` over the edges inside one message, plus
 * the implicit `Surface` parent of the node with id `root`, and returns each failure as a
 * [CompositionErrors].
 *
 * [definitionOf] gives a node's definition in the catalog it resolves to, or null (then its rules
 * are unknown and not checked). [defsOf] supplies the catalog's `$defs` for walking nested and
 * `$defs`-backed child slots (such as `Tabs.tabs[].child`); defaults to empty for callers that only
 * check top-level slots. Edges come from `ChildList` (ids or a template `componentId`), `Child`,
 * and `ComponentId` schemas at any nesting depth; a child not in [components] is not checked.
 *
 * [Invariant] Output is bounded by the message, never by its references squared: each (parent,
 * child, rule) failure is reported once, echoed ids and type names are cut to
 * [MAX_ECHOED_ID_LENGTH], an error repeats at most [MAX_ECHOED_LIST_ITEMS] of a catalog's allowed
 * names, and after [MAX_COMPOSITION_ERRORS] distinct errors every further offending child gets the
 * one shared overflow error, listed once. [Anti-Pattern] Do not recover or list per pair: a child
 * refused by a thousand parents is recovered once, from [CompositionErrors.firstErrorByChild], and
 * [CompositionErrors.errors] needs no `distinct()`, so no error is hashed.
 */
internal fun compositionErrors(
    components: List<JsonObject>,
    surfaceId: String,
    definitionOf: (JsonObject) -> CatalogValidator.ComponentDefinition?,
): CompositionErrors =
    compositionErrors(components, surfaceId, definitionOf) { JsonObject(emptyMap()) }

internal fun compositionErrors(
    components: List<JsonObject>,
    surfaceId: String,
    definitionOf: (JsonObject) -> CatalogValidator.ComponentDefinition?,
    defsOf: (JsonObject) -> JsonObject,
): CompositionErrors {
    val indexById =
        components
            .withIndex()
            .mapNotNull { (index, node) -> componentIdOf(node)?.let { it to index } }
            .toMap()
    val errors = mutableListOf<A2uiError.Validation>()
    val firstErrorByChild = mutableMapOf<Int, A2uiError.Validation>()
    val reported = mutableSetOf<Triple<Int, Int, String>>()
    var distinctErrors = 0
    var overflowListed = false
    val overflow by lazy {
        A2uiError.Validation(
            message = "Further composition errors omitted after the first $MAX_COMPOSITION_ERRORS.",
            surfaceId = surfaceId,
            path = "/components",
        )
    }

    fun report(parentIndex: Int, childIndex: Int, code: String, build: () -> A2uiError.Validation) {
        if (!reported.add(Triple(parentIndex, childIndex, code))) return
        val error =
            if (distinctErrors < MAX_COMPOSITION_ERRORS) {
                distinctErrors++
                build().also { errors += it }
            } else {
                if (!overflowListed) errors += overflow
                overflowListed = true
                overflow
            }
        if (childIndex !in firstErrorByChild) firstErrorByChild[childIndex] = error
    }

    fun checkParent(
        parentIndex: Int,
        childIndex: Int,
        child: JsonObject,
        childDef: CatalogValidator.ComponentDefinition,
        parentLabel: String,
        parentType: String,
    ) {
        val allowed = childDef.allowedParents ?: return
        val allowedSet = childDef.allowedParentSet ?: return
        if (parentType in allowedSet) return
        report(parentIndex, childIndex, A2uiError.UNALLOWED_PARENT) {
            val childId = echoedId(componentIdOf(child))
            A2uiError.Validation(
                message =
                    "Component '$childId' (${echoedId(childDef.name)}) cannot be placed under parent $parentLabel (${echoedId(parentType)}). " +
                        "Allowed parents: [${echoedList(allowed, quoted = true)}].",
                surfaceId = surfaceId,
                path = "/components/$childIndex",
                code = A2uiError.UNALLOWED_PARENT,
                detailCode = A2uiError.UNALLOWED_PARENT,
            )
        }
    }

    val definitions = components.map(definitionOf)
    val anyAllowedParents = definitions.any { it?.allowedParents != null }
    for ((parentIndex, parent) in components.withIndex()) {
        val parentDef = definitions[parentIndex] ?: continue
        val parentId = componentIdOf(parent)
        if (parentId == "root") {
            checkParent(
                -1,
                parentIndex,
                parent,
                parentDef,
                "'Surface'",
                CatalogValidator.SURFACE_COMPONENT,
            )
        }
        if (parentDef.allowedChildren == null && !anyAllowedParents) continue
        val parentDefs = defsOf(parent)
        for ((childId, pointer) in nestedChildEdges(parent, parentDef, parentDefs, parentIndex)) {
            val childIndex = indexById[childId] ?: continue
            val child = components[childIndex]
            val childDef = definitions[childIndex] ?: continue
            val allowedChildren = parentDef.allowedChildren
            val allowedChildSet = parentDef.allowedChildSet
            if (
                allowedChildren != null &&
                    allowedChildSet != null &&
                    childDef.name !in allowedChildSet
            ) {
                report(parentIndex, childIndex, A2uiError.UNALLOWED_CHILD) {
                    A2uiError.Validation(
                        message =
                            "Container '${echoedId(parentId)}' ${echoedId(parentDef.name)} cannot contain child " +
                                "'${echoedId(childId)}' ${echoedId(childDef.name)}. Allowed children: ${echoedList(allowedChildren)}.",
                        surfaceId = surfaceId,
                        path = pointer,
                        code = A2uiError.UNALLOWED_CHILD,
                        detailCode = A2uiError.UNALLOWED_CHILD,
                    )
                }
            }
            checkParent(
                parentIndex,
                childIndex,
                child,
                childDef,
                "'${echoedId(parentId)}'",
                parentDef.name,
            )
        }
    }
    return CompositionErrors(errors, firstErrorByChild)
}

/**
 * Every `(childId, jsonPointer)` edge declared by [parent] under [definition] and [defs], walking
 * top-level and nested child slots (`Tabs.tabs[].child`, `$defs`-backed slots) bounded by
 * [MAX_SCHEMA_WALK_DEPTH]. `ChildList` template objects keep the slot-level pointer.
 */
internal fun nestedChildEdges(
    parent: JsonObject,
    definition: CatalogValidator.ComponentDefinition,
    defs: JsonObject,
    parentIndex: Int,
): List<Pair<String, String>> {
    val edges = mutableListOf<Pair<String, String>>()
    val basePath = "/components/$parentIndex"
    for ((slot, property) in definition.properties) {
        if (slot == "id") continue
        val value = parent[slot] ?: continue
        val schema =
            property.ref?.let { JsonObject(mapOf("\$ref" to JsonPrimitive(it))) } ?: property.schema
        collectChildEdges(
            schema = schema,
            value = value,
            defs = defs,
            out = edges,
            applied = mutableSetOf(),
            at = SchemaPosition(null, slot),
            pointer = childPath(basePath, slot),
            depth = 0,
        )
    }
    return edges
}

private fun collectChildEdges(
    schema: JsonObject?,
    value: JsonElement,
    defs: JsonObject,
    out: MutableList<Pair<String, String>>,
    applied: MutableSet<Pair<String, SchemaPosition>>,
    at: SchemaPosition,
    pointer: String,
    depth: Int,
) {
    if (schema == null || depth > MAX_SCHEMA_WALK_DEPTH) return
    val ref = (schema["\$ref"] as? JsonPrimitive)?.content
    if (ref != null) {
        if (ref.substringAfterLast("/") in CHILD_REFERENCE_TYPES) {
            when (value) {
                is JsonArray ->
                    value.forEachIndexed { index, item ->
                        val id = (item as? JsonPrimitive)?.takeIf { it.isString }?.content
                        if (id != null) out += id to childPath(pointer, index.toString())
                    }
                is JsonObject -> {
                    val id =
                        (value["componentId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (id != null) out += id to pointer
                }
                is JsonPrimitive -> if (value.isString) out += value.content to pointer
            }
        } else if (ref.startsWith("#/\$defs/") && applied.add(ref to at)) {
            collectChildEdges(
                defs[ref.removePrefix("#/\$defs/")] as? JsonObject,
                value,
                defs,
                out,
                applied,
                at,
                pointer,
                depth + 1,
            )
        }
        return
    }
    for (key in listOf("allOf", "oneOf", "anyOf")) {
        (schema[key] as? JsonArray)?.forEach {
            collectChildEdges(
                it as? JsonObject,
                value,
                defs,
                out,
                applied,
                at,
                pointer,
                depth + 1,
            )
        }
    }
    val properties = schema["properties"] as? JsonObject
    if (value is JsonObject && properties != null) {
        for ((key, child) in value) {
            val propSchema = properties[key] as? JsonObject ?: continue
            collectChildEdges(
                propSchema,
                child,
                defs,
                out,
                applied,
                SchemaPosition(at, key),
                childPath(pointer, key),
                depth + 1,
            )
        }
    }
    val items = schema["items"] as? JsonObject
    if (value is JsonArray && items != null) {
        value.forEachIndexed { index, item ->
            collectChildEdges(
                items,
                item,
                defs,
                out,
                applied,
                SchemaPosition(at, index),
                childPath(pointer, index.toString()),
                depth + 1,
            )
        }
    }
}
