package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogResolution
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CatalogValidator.PropertyDefinition
import dev.fediim.anysdui.validation.FunctionScope
import dev.fediim.anysdui.validation.LenientRecovery
import dev.fediim.anysdui.validation.MAX_ECHOED_ID_LENGTH
import dev.fediim.anysdui.validation.MAX_ECHOED_LIST_ITEMS
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import dev.fediim.anysdui.validation.canonicalComponents
import dev.fediim.anysdui.validation.componentIdOf
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedList
import dev.fediim.anysdui.validation.echoedValue
import dev.fediim.anysdui.validation.isUsableWeight
import dev.fediim.anysdui.validation.isZeroWeight
import dev.fediim.anysdui.validation.judgedAt
import dev.fediim.anysdui.validation.resolveCatalog
import dev.fediim.anysdui.validation.toValidation
import kotlinx.serialization.json.*

// Package boundary: `runtime.validation` holds CatalogValidator's implementation only. Nothing
// here is public: the `…Impl` functions and `resolve*Tokens` are internal and reached only through
// the delegates in CatalogValidator.kt (validateComponentImpl, validateTreeImpl,
// childReferencesImpl, the eight token-reference `…Impl`s, validateThemeSpecImpl); file-local
// helpers and token/op sets are private. Nothing outside CatalogValidator.kt may call into it,
// except these callers:
// - CompositeCatalogValidator calls compositionErrors, whose edges cross catalogs, and uses
//   CappedErrors and MAX_TREE_ERRORS for the errors of a message; it and CatalogValidator.kt
//   create the LeafAllowance of a message (one per validateTree or lone validateComponent).
// - LenientRecovery reads UNKNOWN_PROPERTY_PREFIX and INVALID_WEIGHT_PREFIX to classify an error.
// - SduiValidator.kt's appendTreeErrors (for ModelSourceGuard) reads MAX_TREE_ERRORS and writes and
//   reads the message-overflow error through treeOverflowError and notListedBy.
//
// This file: per-component and whole-tree validation behind CatalogValidator.validateComponent
// and CatalogValidator.validateTree, the composition rules both validators enforce, and the
// declared child edges behind CatalogValidator.childReferences.

internal fun CatalogValidator.validateComponentImpl(
    componentJson: JsonObject,
    surfaceId: String,
    componentIndex: Int?,
    scope: FunctionScope,
): List<A2uiError.Validation> {
    val basePath = if (componentIndex != null) "/components/$componentIndex" else ""
    val errors = CappedErrors(MAX_COMPONENT_ERRORS)

    // 1. Validate ID
    val idElem = componentJson["id"]
    if (componentIdOf(componentJson) == null) {
        errors.add(
            A2uiError.Validation(
                message = "Component is missing required string property 'id'",
                surfaceId = surfaceId,
                path = "$basePath/id",
                detailCode =
                    if (idElem == null) A2uiError.MISSING_FIELD else A2uiError.TYPE_MISMATCH,
            )
        )
    }

    // 2. Validate component name
    val compElem = componentJson["component"]
    val compName = (compElem as? JsonPrimitive)?.content
    if (compName == null) {
        errors.add(
            A2uiError.Validation(
                message = "Component is missing required string property 'component'",
                surfaceId = surfaceId,
                path = "$basePath/component",
                detailCode =
                    if (compElem == null) A2uiError.MISSING_FIELD else A2uiError.TYPE_MISMATCH,
            )
        )
        return errors
    }

    if (compName == CatalogValidator.SURFACE_COMPONENT) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Component type 'Surface' is reserved for the surface's implicit root container",
                surfaceId = surfaceId,
                path = "$basePath/component",
            )
        )
        return errors
    }

    // RFC-0004 A.4: the component's own catalogId, else the surface default; never a name-based
    // fallback.
    val componentId = componentIdOf(componentJson).orEmpty()
    val resolution =
        resolveCatalog(
            componentJson["@catalogId"],
            scope.surfaceDefault,
            scope.byId.keys,
            surfaceId,
            "Component '${echoedId(componentId)}'",
            scope.otherVersions,
            "@catalogId",
        )
    if (resolution is CatalogResolution.Unresolved) {
        errors.add(
            A2uiError.Validation(
                message = resolution.message,
                surfaceId = surfaceId,
                path = basePath + resolution.pathSuffix,
                detailCode = resolution.detailCode,
            )
        )
        return errors
    }

    val compDef = components[compName]
    if (compDef == null) {
        errors.add(
            A2uiError.Validation(
                message = "Unknown component: '${echoedId(compName)}'",
                surfaceId = surfaceId,
                path = "$basePath/component",
                detailCode = A2uiError.INVALID_VALUE,
            )
        )
        return errors
    }

    // 3. Validate required properties
    // [Decision #239] Retain name-skips for "id" and "component":
    // "id" is declared required by ComponentCommon, but Step 1 is the dedicated validator that
    // asserts
    // "id" is present and a string primitive. Skipping "id" here prevents emitting duplicate errors
    // ("Component is missing required string property 'id'" vs "Missing required property 'id'").
    // "component" is similarly validated in Step 2.
    for (reqProp in compDef.required) {
        if (reqProp == "id" || reqProp == "component") continue
        if (!componentJson.containsKey(reqProp)) {
            errors.addError {
                A2uiError.Validation(
                    message =
                        "Missing required property '${echoedId(reqProp)}' for component '${echoedId(compName)}'",
                    surfaceId = surfaceId,
                    path = childPath(basePath, reqProp),
                    detailCode = A2uiError.MISSING_FIELD,
                )
            }
        }
    }

    // 4. Validate provided properties against schema
    // [Decision #239] Retain name-skips for "id" and "component": "id" resolves into
    // compDef.properties from ComponentCommon, but the skip keeps a node's "id" to Step 1's rule
    // alone (the ComponentId shape rule, #1081, is for references to other components);
    // "component" is validated in Step 2 and may not be in every component schema.
    for ((propName, propValue) in componentJson) {
        if (propName == "id" || propName == "component" || propName == "@catalogId") continue
        // `@metadata` is always the envelope; a bare `metadata` is an ordinary property below.
        if (propName == "@metadata") {
            validateComponentMetadata(
                propValue,
                surfaceId,
                childPath(basePath, "@metadata"),
                errors,
            )
            continue
        }
        val propDef =
            compDef.properties[propName]
                // The spec applies ComponentCommon in the envelope, so `@accessibility` is valid on
                // a component whose own schema does not compose it (upstream's basic catalog).
                ?: when (propName) {
                    "@checks" ->
                        PropertyDefinition(
                            "@checks",
                            ref =
                                "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/Checkable",
                        )
                    "@accessibility" ->
                        PropertyDefinition(
                            "@accessibility",
                            ref =
                                "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/AccessibilityAttributes",
                        )
                    else -> null
                }
        if (propDef == null) {
            // The path keeps the agent's key whole (unbounded, raw) so LENIENT can decode the key
            // to drop from it; the message is bounded by echoedId.
            val unknownName = propName
            errors.addError {
                A2uiError.Validation(
                    message =
                        "$UNKNOWN_PROPERTY_PREFIX${echoedId(propName)}' for component '${echoedId(compName)}'",
                    surfaceId = surfaceId,
                    path = "$basePath/${pointerSegment(unknownName)}",
                )
            }
            continue
        }
        // A name the host's component definition declares (or checks or accessibility).
        val declaredName = propName
        val propPath = childPath(basePath, declaredName)

        // Check enum values
        val enumValues = propDef.enumValues
        val enumSet = propDef.enumSet
        if (enumValues != null && enumSet != null) {
            val strVal = (propValue as? JsonPrimitive)?.content
            if (strVal == null || strVal !in enumSet) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Invalid value for enum property '${echoedId(propName)}': expected one of [${echoedList(enumValues)}], got '${echoedValue(propValue)}'",
                        surfaceId = surfaceId,
                        path = propPath,
                        detailCode = A2uiError.INVALID_VALUE,
                    )
                )
            }
        }

        // Check ref schema shapes
        val twoWayStringType = twoWayStringType(propDef, propValue)
        if (twoWayStringType != null) {
            val shape = if (twoWayStringType == "DynamicBoolean") "boolean" else "number"
            errors.add(
                A2uiError.Validation(
                    message =
                        "Expected $twoWayStringType ($shape or path reference) for a two-way value, got a string",
                    surfaceId = surfaceId,
                    path = propPath,
                )
            )
        } else {
            val reportedBefore = errors.judgedAt(propPath)
            // A `$ref` the validator has a shape rule for is checked by it alone; a plain schema
            // and a `$ref` with no rule are walked, and a whole value that is a call is a
            // `DynamicValue` (D1, #743).
            val hasShapeRule =
                if (propDef.ref != null) {
                    validateRefShape(propDef.ref, propValue, surfaceId, propPath, errors, scope)
                        .also {
                            // A leaf `$def` ref has no shape rule but carries its type (#1567).
                            if (!it) {
                                validateInlineNumber(
                                    propName,
                                    propDef,
                                    propValue,
                                    surfaceId,
                                    propPath,
                                    errors,
                                )
                            }
                        }
                } else {
                    validateInlineNumber(propName, propDef, propValue, surfaceId, propPath, errors)
                    // A renderer resolves a property with a plain schema like any other, so a call
                    // object in it is a call.
                    rejectAgentOnlyCalls(propValue, surfaceId, propPath, errors, scope)
                    false
                }
            if (!hasShapeRule) {
                // A call nested where the schema types it, or in an item of an array it does not
                // describe, is validated like any other.
                validateCallsBySchema(propDef.schema, propValue, surfaceId, propPath, errors, scope)
                // The walk or the agentOnly rule may have reported the whole value already: one
                // call, one error.
                if (
                    propValue is JsonObject &&
                        (propValue["@call"] as? JsonPrimitive)?.isString == true &&
                        errors.count { it.path == propPath } == reportedBefore
                ) {
                    validateNestedCall(
                        "DynamicValue",
                        propValue,
                        surfaceId,
                        propPath,
                        errors,
                        scope,
                    )
                }
                // The leaf `$defs` the property reaches; the checks above report first.
                if (propDef.schema != null && errors.judgedAt(propPath) == reportedBefore)
                    leafDefinitionError(
                            propName,
                            propDef.schema,
                            propValue,
                            defs,
                            surfaceId,
                            propPath,
                            scope.leaf,
                        )
                        ?.let { errors.add(it) }
            }
        }
    }

    // A call reported by the agentOnly walk and again by the call validation is one error (#388).
    val listed = errors.distinct()
    if (errors.dropped == 0) return listed
    // Not a droppable error: LENIENT replaces a component whose errors were not all collected, it
    // never keeps it.
    return listed +
        A2uiError.Validation(
            message =
                "Component has more than $MAX_COMPONENT_ERRORS validation errors; ${errors.dropped} more are not listed",
            surfaceId = surfaceId,
            path = basePath,
        )
}

/** Errors collected for one component; one with more gets a last error that counts the rest. */
internal const val MAX_COMPONENT_ERRORS = 100

/**
 * Errors one `validateTree` result lists. One last error at `/components` counts the rest: the
 * errors listed for components past the 256th, a component's own count error being one of them.
 */
internal const val MAX_TREE_ERRORS = 256

/**
 * An error list that keeps its first [limit] entries and only counts the ones added after, so a
 * walk that reports an error per item cannot hold more than [limit] of them, whatever the message
 * it validates.
 *
 * [Invariant] [size] is the number kept, never more than [limit]; [dropped] counts the adds past
 * it.
 */
internal class CappedErrors(private val limit: Int) : AbstractMutableList<A2uiError.Validation>() {
    private val kept = ArrayList<A2uiError.Validation>()

    var dropped = 0
        private set

    override val size: Int
        get() = kept.size

    override fun get(index: Int): A2uiError.Validation = kept[index]

    /** Whether the next [add] would only count. */
    val isFull: Boolean
        get() = kept.size >= limit

    /** Counts one error that was not built, as [add] counts one past the limit. */
    fun skip() {
        dropped++
    }

    /** Errors added so far, kept or counted. */
    fun addedCount(): Int = kept.size + dropped

    override fun add(index: Int, element: A2uiError.Validation) {
        if (kept.size < limit) kept.add(index, withCutPath(element)) else dropped++
    }

    override fun removeAt(index: Int): A2uiError.Validation = kept.removeAt(index)

    override fun set(index: Int, element: A2uiError.Validation): A2uiError.Validation =
        kept.set(index, withCutPath(element))

    // An unknown-property error keeps its whole path: LENIENT reads the key to drop from it.
    private fun withCutPath(error: A2uiError.Validation): A2uiError.Validation =
        if (
            error.path.length > MAX_ERROR_PATH_CHARS &&
                !error.message.startsWith(UNKNOWN_PROPERTY_PREFIX)
        )
            error.copy(path = cutPath(error.path))
        else error

    /**
     * The kept errors, then one error at `/components` counting the rest when any were dropped:
     * every error added past the limit, a component's own count error among them.
     */
    fun listedForTree(surfaceId: String): List<A2uiError.Validation> =
        if (dropped == 0) kept else kept + treeOverflowError(dropped, surfaceId)
}

/** [errors]'s number of adds, kept or counted: unlike `size`, it does not stop at the bound. */
internal fun MutableList<A2uiError.Validation>.addedCount(): Int =
    if (this is CappedErrors) addedCount() else size

/**
 * Adds the error [build] makes, or only counts it when this list is a full [CappedErrors], so an
 * error that would be dropped is never built.
 */
internal inline fun MutableList<A2uiError.Validation>.addError(build: () -> A2uiError.Validation) {
    if (this is CappedErrors && isFull) skip() else add(build())
}

private const val TREE_OVERFLOW_PREFIX =
    "Message has more than $MAX_TREE_ERRORS validation errors; "
private const val TREE_OVERFLOW_SUFFIX = " more are not listed"

/** The last error of a tree result that lists [MAX_TREE_ERRORS]: it counts [notListed] more. */
internal fun treeOverflowError(notListed: Int, surfaceId: String): A2uiError.Validation =
    A2uiError.Validation(
        message = "$TREE_OVERFLOW_PREFIX$notListed$TREE_OVERFLOW_SUFFIX",
        surfaceId = surfaceId,
        path = "/components",
    )

/** The count [treeOverflowError] wrote into [error], or null for any other error. */
internal fun notListedBy(error: A2uiError.Validation): Int? =
    if (
        error.path == "/components" &&
            error.message.startsWith(TREE_OVERFLOW_PREFIX) &&
            error.message.endsWith(TREE_OVERFLOW_SUFFIX)
    )
        error.message
            .removePrefix(TREE_OVERFLOW_PREFIX)
            .removeSuffix(TREE_OVERFLOW_SUFFIX)
            .toIntOrNull()
    else null

/**
 * The errors of every property of [comp] whose catalog definition refers to `ThemeSpec`: the value
 * is checked with [validateThemeSpec] at `/components/[index]/<property>`, and a value that is not
 * an object is one "Expected ThemeSpec object" error.
 *
 * [Invariant] Run by the tree loops under STRICT only, for a component [validateComponent]
 * accepted; never part of [validateComponent] or the shared ref-shape rules.
 */
internal fun CatalogValidator.themePropertyErrors(
    comp: JsonObject,
    surfaceId: String,
    index: Int,
): List<A2uiError.Validation> {
    val compName = (comp["component"] as? JsonPrimitive)?.content ?: return emptyList()
    val definition = components[compName] ?: return emptyList()
    val errors = mutableListOf<A2uiError.Validation>()
    for ((propName, propDef) in definition.properties) {
        if (propDef.ref?.substringAfterLast("/") != "ThemeSpec") continue
        val value = comp[propName] ?: continue
        val path = childPath("/components/$index", echoedId(propName)!!)
        if (value is JsonObject) {
            errors += dev.fediim.anysdui.validation.validateThemeSpec(value, surfaceId, path)
        } else {
            errors +=
                A2uiError.Validation(
                    message = "Expected ThemeSpec object, got: ${echoedValue(value)}",
                    surfaceId = surfaceId,
                    path = path,
                )
        }
    }
    return errors
}

internal fun CatalogValidator.validateTreeImpl(
    sent: List<JsonObject>,
    surfaceId: String,
    mode: ValidationMode,
    defaultCatalogId: String?,
    leaf: LeafAllowance,
): ValidationResult {
    val validComponents = mutableListOf<JsonObject>()
    val allErrors = CappedErrors(MAX_TREE_ERRORS)

    val placeholderComponent = lenientPlaceholder

    val (components, faults) = canonicalComponents(sent, defaultCatalogId)
    for ((index, comp) in components.withIndex()) {
        var errors =
            faults[index]?.let { listOf(it.toValidation(surfaceId)) }
                ?: validateComponentScoped(
                    comp,
                    surfaceId,
                    index,
                    FunctionScope(defaultCatalogId, mapOf(catalogId to this), leaf = leaf),
                )
        if (errors.isEmpty() && mode == ValidationMode.STRICT) {
            errors = themePropertyErrors(comp, surfaceId, index)
        }
        if (errors.isEmpty()) {
            validComponents.add(comp)
        } else {
            allErrors.addAll(errors)
            if (mode == ValidationMode.LENIENT) {
                validComponents.add(
                    LenientRecovery.recover(
                        comp,
                        errors,
                        placeholderComponent,
                        "/components/$index",
                    )
                )
            }
        }
    }

    val composition =
        compositionErrors(components, surfaceId) { node ->
            val resolution =
                resolveCatalog(
                    node["@catalogId"],
                    defaultCatalogId,
                    listOf(catalogId),
                    surfaceId,
                    "",
                )
            val name = (node["component"] as? JsonPrimitive)?.content
            if (resolution is CatalogResolution.Resolved && name != null) this.components[name]
            else null
        }
    for ((childIndex, error) in composition.firstErrorByChild) {
        if (mode == ValidationMode.LENIENT) {
            validComponents[childIndex] =
                LenientRecovery.recover(
                    components[childIndex],
                    listOf(error),
                    placeholderComponent,
                    "/components/$childIndex",
                )
        }
    }
    allErrors.addAll(composition.errors)

    val isValid =
        if (mode == ValidationMode.STRICT) {
            allErrors.isEmpty()
        } else {
            validComponents.isNotEmpty()
        }

    val finalComponents =
        if (mode == ValidationMode.STRICT && allErrors.isNotEmpty()) {
            emptyList()
        } else {
            validComponents
        }

    return ValidationResult(
        isValid = isValid,
        validComponents = finalComponents,
        errors = allErrors.listedForTree(surfaceId),
    )
}

/** Property refs whose values name other components, i.e. the edges of the component tree. */
private val CHILD_REFERENCE_TYPES = setOf("ChildList", "Child", "ComponentId")

/**
 * The component ids [node] names in the top-level child slots [definition] declares, each with its
 * slot name: `ChildList` (ids or a template `componentId`), `Child` and `ComponentId` properties. A
 * slot nested inside another property, or declared without one of those refs, is not an edge here.
 */
internal fun declaredChildReferences(
    node: JsonObject,
    definition: CatalogValidator.ComponentDefinition,
): List<Pair<String, String>> =
    definition.properties.flatMap { (slot, property) ->
        if (slot == "id" || property.ref?.substringAfterLast("/") !in CHILD_REFERENCE_TYPES)
            return@flatMap emptyList()
        childIdsIn(node[slot]).map { slot to it }
    }

/** The ids a `ChildList`, `Child` or `ComponentId` [value] names. */
private fun childIdsIn(value: JsonElement?): List<String> =
    when (value) {
        is JsonArray ->
            value.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        is JsonObject ->
            listOfNotNull((value["componentId"] as? JsonPrimitive)?.takeIf { it.isString }?.content)
        is JsonPrimitive -> listOfNotNull(value.takeIf { it.isString }?.content)
        else -> emptyList()
    }

/** The position of each id [childIdsIn] returns for [value] at [at], in the same order. */
private fun childPositionsIn(value: JsonElement?, at: SchemaPosition): List<SchemaPosition> =
    when (value) {
        is JsonArray ->
            value.mapIndexedNotNull { index, item ->
                if ((item as? JsonPrimitive)?.isString == true) SchemaPosition(at, index) else null
            }
        is JsonObject ->
            if ((value["componentId"] as? JsonPrimitive)?.isString == true)
                listOf(SchemaPosition(at, "componentId"))
            else emptyList()
        is JsonPrimitive -> if (value.isString) listOf(at) else emptyList()
        else -> emptyList()
    }

/**
 * Every component id [node] names where [definition]'s schema types a value as a child reference,
 * at any depth below a property: the top-level slots [declaredChildReferences] finds, and a slot
 * inside an array item or an object property (`Tabs.tabs[].child`), through `properties`, `items`,
 * `allOf`, `oneOf`, `anyOf` and local `$defs` references of [defs].
 *
 * [Invariant] Driven by the value, so bounded by its depth and by [MAX_SCHEMA_WALK_DEPTH]; an id a
 * plain string property happens to hold is no edge. A definition is followed at most once for each
 * value position, so the steps are at most the value's positions times the catalog's definitions,
 * whatever branches lead to them.
 */
internal fun nestedChildReferences(
    node: JsonObject,
    definition: CatalogValidator.ComponentDefinition,
    defs: JsonObject,
): List<String> {
    val ids = mutableListOf<String>()
    for ((slot, property) in definition.properties) {
        if (slot == "id") continue
        val value = node[slot] ?: continue
        val schema =
            property.ref?.let { JsonObject(mapOf("\$ref" to JsonPrimitive(it))) } ?: property.schema
        collectChildIds(schema, value, defs, ids, mutableSetOf(), SchemaPosition(null, slot), 0)
    }
    return ids
}

/**
 * The field path of the first child slot of [node] that names [childId], walked as
 * [nestedChildReferences] walks; null when no slot does.
 */
internal fun fieldNamingChild(
    node: JsonObject,
    definition: CatalogValidator.ComponentDefinition,
    defs: JsonObject,
    childId: String,
): String? {
    for ((slot, property) in definition.properties) {
        if (slot == "id") continue
        val value = node[slot] ?: continue
        val schema =
            property.ref?.let { JsonObject(mapOf("\$ref" to JsonPrimitive(it))) } ?: property.schema
        val ids = mutableListOf<String>()
        val positions = mutableListOf<SchemaPosition>()
        collectChildIds(
            schema,
            value,
            defs,
            ids,
            mutableSetOf(),
            SchemaPosition(null, slot),
            0,
            positions,
        )
        val found = ids.indexOf(childId)
        if (found >= 0) return positions[found].fieldPath()
    }
    return null
}

private fun collectChildIds(
    schema: JsonObject?,
    value: JsonElement,
    defs: JsonObject,
    out: MutableList<String>,
    applied: MutableSet<Pair<String, SchemaPosition>>,
    at: SchemaPosition,
    depth: Int,
    positions: MutableList<SchemaPosition>? = null,
) {
    if (schema == null || depth > MAX_SCHEMA_WALK_DEPTH) return
    val ref = (schema["\$ref"] as? JsonPrimitive)?.content
    if (ref != null) {
        if (ref.substringAfterLast("/") in CHILD_REFERENCE_TYPES) {
            out += childIdsIn(value)
            positions?.let { it += childPositionsIn(value, at) }
        } else if (ref.startsWith("#/\$defs/") && applied.add(ref to at))
            collectChildIds(
                defs[ref.removePrefix("#/\$defs/")] as? JsonObject,
                value,
                defs,
                out,
                applied,
                at,
                depth + 1,
                positions,
            )
        return
    }
    for (key in listOf("allOf", "oneOf", "anyOf")) {
        (schema[key] as? JsonArray)?.forEach {
            collectChildIds(it as? JsonObject, value, defs, out, applied, at, depth + 1, positions)
        }
    }
    val properties = schema["properties"] as? JsonObject
    if (value is JsonObject && properties != null) {
        for ((key, child) in value) {
            collectChildIds(
                properties[key] as? JsonObject,
                child,
                defs,
                out,
                applied,
                SchemaPosition(at, key),
                depth + 1,
                positions,
            )
        }
    }
    val items = schema["items"] as? JsonObject
    if (value is JsonArray && items != null) {
        value.forEachIndexed { index, item ->
            collectChildIds(
                items,
                item,
                defs,
                out,
                applied,
                SchemaPosition(at, index),
                depth + 1,
                positions,
            )
        }
    }
}

internal fun CatalogValidator.childReferencesImpl(
    componentJson: JsonObject,
    defaultCatalogId: String?,
): List<String>? {
    val resolution =
        resolveCatalog(componentJson["@catalogId"], defaultCatalogId, listOf(catalogId), "", "")
    val name = (componentJson["component"] as? JsonPrimitive)?.content
    val definition =
        if (resolution is CatalogResolution.Resolved && name != null) components[name] else null
    return definition?.let { nestedChildReferences(componentJson, it, defs) }
}

internal fun CatalogValidator.childReferenceFieldImpl(
    componentJson: JsonObject,
    childId: String,
    defaultCatalogId: String?,
): String? {
    val resolution =
        resolveCatalog(componentJson["@catalogId"], defaultCatalogId, listOf(catalogId), "", "")
    val name = (componentJson["component"] as? JsonPrimitive)?.content
    val definition =
        if (resolution is CatalogResolution.Resolved && name != null) components[name] else null
    return definition?.let { fieldNamingChild(componentJson, it, defs, childId) }
}

internal fun CatalogValidator.valuePropertiesImpl(
    componentJson: JsonObject,
    defaultCatalogId: String?,
): Set<String> {
    val resolution =
        resolveCatalog(componentJson["@catalogId"], defaultCatalogId, listOf(catalogId), "", "")
    val name = (componentJson["component"] as? JsonPrimitive)?.content
    val definition =
        if (resolution is CatalogResolution.Resolved && name != null) components[name] else null
    return definition
        ?.properties
        ?.filterValues { it.ref?.substringAfterLast("/") in SLOTS }
        ?.keys
        .orEmpty()
}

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
 * are unknown and not checked). Edges come from `ChildList` (ids or a template `componentId`),
 * `Child` and `ComponentId` properties; a child not in [components] is not checked. Messages follow
 * upstream's conformance regexes.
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
): CompositionErrors {
    val indexById =
        components
            .withIndex()
            .mapNotNull { (index, node) ->
                componentIdOf(node)?.let { it to index }
            }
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
        // getOrPut, not putIfAbsent: the latter is not in the common stdlib.
        firstErrorByChild.getOrPut(childIndex) { error }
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

    for ((parentIndex, parent) in components.withIndex()) {
        val parentDef = definitionOf(parent) ?: continue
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
        for ((slot, childId) in declaredChildReferences(parent, parentDef)) {
            val childIndex = indexById[childId] ?: continue
            val child = components[childIndex]
            val childDef = definitionOf(child) ?: continue
            val allowedChildren = parentDef.allowedChildren
            val allowedChildSet = parentDef.allowedChildSet
            if (
                allowedChildren != null &&
                    allowedChildSet != null &&
                    childDef.name !in allowedChildSet
            ) {
                report(parentIndex, childIndex, A2uiError.UNALLOWED_CHILD) {
                    // The path points at the offending child: its index in a list slot. Found
                    // here, inside the lazy builder, so no error past the cap pays for the scan.
                    val slotValue = parent[slot]
                    val index =
                        if (slotValue is JsonArray)
                            slotValue.indexOfFirst {
                                (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ==
                                    childId
                            }
                        else -1
                    val childPosition = if (index >= 0) "/$index" else ""
                    A2uiError.Validation(
                        message =
                            "Container '${echoedId(parentId)}' ${echoedId(parentDef.name)} cannot contain child " +
                                "'${echoedId(childId)}' ${echoedId(childDef.name)}. Allowed children: ${echoedList(allowedChildren)}.",
                        surfaceId = surfaceId,
                        path = "/components/$parentIndex/$slot$childPosition",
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
 * Starts the message of an undeclared-property error, which LENIENT recovers from by dropping the
 * property.
 */
internal const val UNKNOWN_PROPERTY_PREFIX = "Unknown property '"

/**
 * Starts the message of a `weight` property error, which LENIENT recovers from by dropping the
 * property.
 */
internal const val INVALID_WEIGHT_PREFIX = "Invalid weight for component property '"

/**
 * The finite number in [value], or null when it is not a JSON number: a string (so `"1"` and
 * `"NaN"`), a boolean, null, an object, an array, or an unquoted token that is not written as a
 * JSON number (`+8`, `010`, `8f`).
 */
internal fun jsonNumberOrNull(value: JsonElement?): Double? {
    val primitive = value as? JsonPrimitive ?: return null
    if (primitive.isString || primitive.booleanOrNull != null) return null
    return primitive.decimalOrNull()?.takeIf { it.isFinite() }
}

/**
 * Checks a property whose inline schema (no `$ref`) is `"type": "number"` or `"integer"`. It also
 * runs for a `$ref` to a leaf `$def` that has no shape rule, such as the basic catalog's
 * `#/$defs/Weight`, which carries its type (S13c).
 *
 * [Invariant] A `weight` must also satisfy [isUsableWeight] as a Float, because that is what the
 * renderer hands to Compose's `weight()`, or be zero by [isZeroWeight], which the renderer draws as
 * no weight. [Invariant] Other inline schemas (boolean, array, object, `oneOf`, `minimum`) are not
 * checked here; [leafDefinitionError] checks the leaf `$defs` a property reaches.
 */
private fun validateInlineNumber(
    propName: String,
    propDef: CatalogValidator.PropertyDefinition,
    propValue: JsonElement,
    surfaceId: String,
    propPath: String,
    errors: MutableList<A2uiError.Validation>,
) {
    val type = (propDef.schema?.get("type") as? JsonPrimitive)?.content
    if (type != "number" && type != "integer") return
    val isWeight = propName == "weight"
    val number = jsonNumberOrNull(propValue)
    val wrongType = number == null || (type == "integer" && number % 1.0 != 0.0)
    // Compared as the Float the renderer will use, so STRICT never accepts a weight that is then
    // skipped.
    val unusableWeight =
        isWeight &&
            !wrongType &&
            !isUsableWeight(number!!.toFloat()) &&
            !isZeroWeight(number.toFloat())
    if (!wrongType && !unusableWeight) return
    val message =
        if (isWeight)
            "$INVALID_WEIGHT_PREFIX$propName': expected zero or a number above zero, got: ${echoedValue(propValue)}"
        else
            "Invalid value for property '${echoedId(propName)}': expected $type, got: ${echoedValue(propValue)}"
    errors.add(
        A2uiError.Validation(
            message = message,
            surfaceId = surfaceId,
            path = propPath,
            detailCode = if (wrongType) A2uiError.TYPE_MISMATCH else A2uiError.INVALID_VALUE,
        )
    )
}

/**
 * The typed two-way type (`DynamicBoolean` or `DynamicNumber`) whose JSON string [value] is
 * refused, else null. Only a property marked `x-twoWay` is affected: upstream's common_types.json
 * forbids a string there, and any other boolean or number property keeps its verdict.
 */
private fun twoWayStringType(propDef: PropertyDefinition, value: JsonElement): String? {
    if ((propDef.schema?.get("x-twoWay") as? JsonPrimitive)?.booleanOrNull != true) return null
    if (value !is JsonPrimitive || !value.isString) return null
    return listOf("DynamicBoolean", "DynamicNumber").firstOrNull {
        propDef.ref?.endsWith(it) == true
    }
}
