package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.CatalogResolution
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ChecksEvaluator
import dev.fediim.anysdui.validation.ComponentIntegrity
import dev.fediim.anysdui.validation.ExpressionEvaluator
import dev.fediim.anysdui.validation.ExpressionParseException
import dev.fediim.anysdui.validation.ExpressionPart
import dev.fediim.anysdui.validation.ExpressionTemplateParser
import dev.fediim.anysdui.validation.FunctionScope
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.resolveCatalog
import kotlinx.serialization.json.*

// Validation of `{@call, args}` values in Dynamic* slots: the function must be a built-in
// (`formatString`,
// `@index`) or declared in the catalog's `functions`, its returnType must suit the slot, and its
// args are
// checked for required and undeclared names and `$ref`/array-item shapes. Literal `formatString`
// templates
// are parsed at ingress, and calls inside them are validated as DynamicValue calls.

/**
 * A catalog `functions` entry: its declared [returnType], the JSON Schema of its `args`, and who
 * may call it.
 *
 * [Invariant] [allowedCallers] is the spec `allowedCallers` key; absent or unrecognised it is
 * [CallableFrom.RENDERER_ONLY], the schema default, so a catalog can only narrow what the agent may
 * call. [Invariant] [requiresUserActivation] is true only for a JSON `true` under that key.
 */
@AnysduiInternalApi
data class FunctionDefinition(
    val name: String,
    val returnType: String,
    val argsSchema: JsonObject,
    val allowedCallers: CallableFrom = CallableFrom.RENDERER_ONLY,
    val requiresUserActivation: Boolean = false,
)

/**
 * Parses a catalog's `functions` object into [FunctionDefinition]s; malformed entries are skipped.
 */
internal fun parseFunctionDefinitions(functions: JsonObject?): Map<String, FunctionDefinition> =
    functions
        .orEmpty()
        .mapNotNull { (name, element) ->
            val def = element as? JsonObject ?: return@mapNotNull null
            val returnType = (def["returnType"] as? JsonPrimitive)?.content ?: "any"
            val args =
                (def["properties"] as? JsonObject)?.get("args") as? JsonObject
                    ?: JsonObject(emptyMap())
            val allowedCallers =
                when ((def["allowedCallers"] as? JsonPrimitive)?.content) {
                    "agentOnly" -> CallableFrom.AGENT_ONLY
                    "rendererOrAgent" -> CallableFrom.RENDERER_OR_AGENT
                    else -> CallableFrom.RENDERER_ONLY
                }
            val requiresUserActivation =
                (def["requiresUserActivation"] as? JsonPrimitive)?.let {
                    !it.isString && it.content == "true"
                } == true
            name to
                FunctionDefinition(name, returnType, args, allowedCallers, requiresUserActivation)
        }
        .toMap()

private fun agentOnlyMessage(name: String) =
    "Function '${echoedId(name)}' is agentOnly and cannot be bound in a component"

/**
 * Appends an error for [value] if it is a `{@call}` naming a function its catalog declares
 * `agentOnly`, and for every such call object nested inside it; template strings are not parsed
 * (RFC-0004 A.5). For the positions that are not Dynamic* slots: action function calls, event
 * context values, `userMessage`, check conditions, and a component property whose schema is plain
 * or references a type with no shape rule.
 *
 * [Invariant] Adds no other rule: a call whose catalog does not resolve in [scope], or does not
 * declare the name, is passed over silently.
 */
internal fun rejectAgentOnlyCalls(
    value: JsonElement?,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) {
    // A work list, not recursion: the nesting depth of an action's JSON is not bounded at ingress.
    // A waiting child holds a link to its parent's step, not its path: the path text is built only
    // for an error,
    // so the list costs one small object per child whatever the length of the keys above it (#862).
    val pending = ArrayDeque<Pair<JsonElement, PathStep?>>()
    if (value != null) pending.addLast(value to null)
    while (pending.isNotEmpty()) {
        val (element, at) = pending.removeLast()
        when (element) {
            is JsonArray ->
                element.forEachIndexed { index, child ->
                    pending.addLast(child to PathStep(at, null, index))
                }
            is JsonObject -> {
                val name = (element["@call"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (name != null) {
                    // A catalogId that is not a string counts as absent, as it does when the call
                    // is evaluated.
                    val explicit = (element["catalogId"] as? JsonPrimitive)?.takeIf { it.isString }
                    val resolution =
                        resolveCatalog(
                            explicit,
                            scope.surfaceDefault,
                            scope.byId.keys,
                            surfaceId,
                            "Function call '${echoedId(name)}'",
                            scope.otherVersions,
                        )
                    val catalog =
                        (resolution as? CatalogResolution.Resolved)?.let {
                            scope.byId[it.catalogId]
                        }
                    if (
                        catalog?.functionDefinitions?.get(name)?.allowedCallers ==
                            CallableFrom.AGENT_ONLY
                    ) {
                        errors.addError {
                            A2uiError.Validation(
                                message = agentOnlyMessage(name),
                                surfaceId = surfaceId,
                                path = pathUnder(path, at),
                            )
                        }
                    }
                }
                for ((key, child) in element) pending.addLast(child to PathStep(at, key, 0))
            }
            else -> Unit
        }
    }
}

/**
 * One step of a path below a walk's start: an object [key], or an array [index] when [key] is null.
 */
private class PathStep(val parent: PathStep?, val key: String?, val index: Int)

/**
 * [base] followed by the steps that lead to [step], outermost first. Each object key is cut by
 * `echoedId`, so an agent's key never joins the path whole.
 */
private fun pathUnder(base: String, step: PathStep?): String {
    val steps = ArrayList<PathStep>()
    var current = step
    while (current != null) {
        steps.add(current)
        current = current.parent
    }
    var out = cutPath(base)
    for (i in steps.indices.reversed()) out =
        childPath(out, echoedId(steps[i].key) ?: steps[i].index.toString())
    return out
}

/** The one function no catalog declares: a template calls it on a surface with no catalog. */
private const val INDEX_FUNCTION = "@index"

private val SLOT_RETURN_TYPES =
    mapOf(
        "DynamicString" to setOf("string", "number", "boolean", "any"),
        "DynamicNumber" to setOf("number", "any"),
        "DynamicBoolean" to setOf("boolean", "validationResult", "any"),
    )

/** The slot of an action's `functionCall`: the function may return any type, `void` included. */
internal const val FUNCTION_CALL_SLOT = "FunctionCall"

/**
 * The slot of a check's `condition`: a function the catalog declares, or one of
 * [ChecksEvaluator.FUNCTION_NAMES] that the evaluator runs whatever the catalog; it may return any
 * type but `void`, and its args are left to the check's own args validation.
 */
internal const val CHECK_CONDITION_SLOT = "CheckCondition"

private fun Map<String, Set<String>>.accepts(slot: String, returnType: String): Boolean =
    when (slot) {
        FUNCTION_CALL_SLOT -> true
        "DynamicValue",
        CHECK_CONDITION_SLOT -> returnType != "void"
        else -> this[slot]?.contains(returnType) == true
    }

/**
 * Whether [call] and the calls nested in its `args` (a call as an argument, or as an item of an
 * array argument) need more than [levels] levels, [call] being the first. A chain longer than
 * [levels] stops the walk, so it recurses at most [levels] deep.
 */
private fun callsNestDeeperThan(call: JsonObject, levels: Int): Boolean {
    if (levels <= 0) return true
    val args = call["args"] as? JsonObject ?: return false
    fun JsonElement.isCall() = this is JsonObject && "@call" in this
    return args.values.any { arg ->
        when (arg) {
            is JsonObject -> arg.isCall() && callsNestDeeperThan(arg, levels - 1)
            is JsonArray ->
                arg.any { it is JsonObject && it.isCall() && callsNestDeeperThan(it, levels - 1) }
            else -> false
        }
    }
}

/**
 * Validates the function call [value] placed in a [slot] (`DynamicString`, `DynamicNumber`,
 * `DynamicBoolean`, `DynamicValue` or [FUNCTION_CALL_SLOT]), appending failures to [errors].
 *
 * [Invariant] `@index` is known without a catalog and needs none unless it names one. Every other
 * function, `formatString` too, must be declared by the catalog the call resolves to in [scope]
 * (its own `catalogId`, else the surface default; none of either is an error at
 * `<path>/catalogId`), except that a catalog declaring no functions at all keeps the built-in
 * `formatString`. In the [CHECK_CONDITION_SLOT] the five [ChecksEvaluator.FUNCTION_NAMES] are
 * accepted undeclared (named without a `catalogId` they are accepted before any catalog is
 * resolved, so on a surface with no default catalog too; with one, its catalog is resolved as for
 * any call), a function the catalog declares must not return `void`, and `validateArgs` is not run
 * (the evaluator fills `value` from the node). It accepts `value` or the legacy `format`/`template`
 * (ledger `fn01-compat-aliases`). A call must return a type the slot accepts (ledger
 * `fn01-returntype-compat`), have a UAX #31 identifier for its name, and pass the args check
 * (required and undeclared names, literal types, `$ref` and array-item shapes). An unheld
 * `catalogId` fails at `<path>/catalogId`.
 */
internal fun CatalogValidator.validateFunctionCallValue(
    slot: String,
    value: JsonObject,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
    callDepth: Int = 0,
) {
    fun fail(message: String, at: String = path, detailCode: String? = null) {
        errors.addError {
            A2uiError.Validation(
                message = message,
                surfaceId = surfaceId,
                path = at,
                detailCode = detailCode,
            )
        }
    }
    // The evaluator's bound (C6): a JSON chain meets the global depth first, template
    // calls (no JSON depth) meet this; past it, rejected unrecursed, even if unrecognized
    // (DEVIATIONS §17 L3). RECURSION_LIMIT: in-process recursion error, wire VALIDATION_FAILED.
    if (callsNestDeeperThan(value, ExpressionEvaluator.MAX_CALL_DEPTH - callDepth)) {
        return fail(
            "Global recursion limit exceeded: function calls nest deeper than ${ExpressionEvaluator.MAX_CALL_DEPTH}",
            detailCode = A2uiError.RECURSION_LIMIT,
        )
    }
    val next = callDepth + 1
    val name =
        (value["@call"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: return fail("Function call has no string '@call'")
    val args =
        when (val raw = value["args"]) {
            null -> JsonObject(emptyMap())
            is JsonObject -> raw
            // A check reads args that are not an object as absent, so a condition's are accepted.
            else ->
                if (slot == CHECK_CONDITION_SLOT) JsonObject(emptyMap())
                else
                    return fail(
                        "Function '${echoedId(name)}' args must be an object, got: ${jsonTypeName(raw)}",
                        childPath(path, "args"),
                    )
        }
    // A check function the evaluator runs whatever the catalog, named without a catalogId, is
    // accepted before any catalog is resolved: it runs on a surface with no default catalog too.
    if (
        slot == CHECK_CONDITION_SLOT &&
            name in ChecksEvaluator.FUNCTION_NAMES &&
            "catalogId" !in value
    )
        return
    // RFC-0004 A.4: the call's own catalogId, else the surface default; never the enclosing
    // component's
    // catalog. `@index` needs no catalog, so only an explicit catalogId on it is resolved.
    val callCatalog =
        if (name == INDEX_FUNCTION && "catalogId" !in value) {
            null
        } else {
            when (
                val resolution =
                    resolveCatalog(
                        value["catalogId"],
                        scope.surfaceDefault,
                        scope.byId.keys,
                        surfaceId,
                        "Function call '${echoedId(name)}'",
                        scope.otherVersions,
                    )
            ) {
                is CatalogResolution.Unresolved ->
                    return fail(
                        resolution.message,
                        path + resolution.pathSuffix,
                        resolution.detailCode,
                    )
                is CatalogResolution.Resolved -> scope.byId.getValue(resolution.catalogId)
            }
        }
    if (name != INDEX_FUNCTION && !ComponentIntegrity.isIdentifier(name)) {
        return fail("Function name '${echoedId(name)}' must be a valid UAX #31 identifier")
    }
    when (name) {
        "formatString" -> {
            // A catalog that declares functions must declare this one; one that declares none keeps
            // the built-in (a validator built without a catalog document).
            if (
                callCatalog != null &&
                    callCatalog.functionDefinitions.isNotEmpty() &&
                    "formatString" !in callCatalog.functionDefinitions
            )
                return fail("Unrecognized function 'formatString' in a $slot value")
            if (!SLOT_RETURN_TYPES.accepts(slot, "string"))
                return fail("Function 'formatString' returns string, which $slot does not accept")
            val templateKeys = setOf("value", "format", "template")
            for (key in args.keys - templateKeys) fail(
                "Undeclared argument '${echoedId(key)}' for function 'formatString'",
                childPath(childPath(path, "args"), echoedId(key)!!),
            )
            val templateKey =
                templateKeys.firstOrNull { it in args }
                    ?: return fail(
                        "Function 'formatString' requires the argument 'value'",
                        childPath(path, "args"),
                    )
            val template = args.getValue(templateKey)
            if (template is JsonPrimitive && template.isString) {
                validateTemplate(
                    template.content,
                    childPath(childPath(path, "args"), templateKey),
                    surfaceId,
                    errors,
                    scope,
                    next,
                    ::fail,
                )
            } else if (template is JsonPrimitive && callCatalog !== this) {
                // A literal in a call into another catalog is judged there, not here (#1574).
            } else {
                validateRefShape(
                    "DynamicString",
                    template,
                    surfaceId,
                    childPath(childPath(path, "args"), templateKey),
                    errors,
                    scope,
                    next,
                )
            }
        }
        "@index" -> {
            if (!SLOT_RETURN_TYPES.accepts(slot, "number"))
                return fail("Function '@index' returns number, which $slot does not accept")
            for ((key, arg) in args) {
                if (key == "offset")
                    validateRefShape(
                        "DynamicNumber",
                        arg,
                        surfaceId,
                        childPath(childPath(path, "args"), "offset"),
                        errors,
                        scope,
                        next,
                    )
                else
                    fail(
                        "Undeclared argument '${echoedId(key)}' for function '@index'",
                        childPath(childPath(path, "args"), echoedId(key)!!),
                    )
            }
        }
        else -> {
            val def = callCatalog?.functionDefinitions?.get(name)
            if (def == null) {
                // The explicit catalogId of a built-in check function that the catalog does not
                // declare.
                if (slot == CHECK_CONDITION_SLOT && name in ChecksEvaluator.FUNCTION_NAMES) return
                return fail("Unrecognized function '${echoedId(name)}' in a $slot value")
            }
            if (def.allowedCallers == CallableFrom.AGENT_ONLY) return fail(agentOnlyMessage(name))
            if (!SLOT_RETURN_TYPES.accepts(slot, def.returnType)) {
                return fail(
                    "Function '${echoedId(name)}' returns ${echoedId(def.returnType)}, which $slot does not accept"
                )
            }
            if (slot != CHECK_CONDITION_SLOT)
                validateArgs(def, args, surfaceId, childPath(path, "args"), errors, scope, next)
        }
    }
}

/**
 * Parses a literal `formatString` template at ingress and validates every function call inside it
 * as a `DynamicValue`, exactly as a call in a slot is validated (ledger
 * `fn01-template-calls-at-ingress`).
 */
private fun CatalogValidator.validateTemplate(
    template: String,
    at: String,
    surfaceId: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
    callDepth: Int,
    fail: (String, String) -> Unit,
) {
    if (template.length > ExpressionEvaluator.MAX_EXPRESSION_LENGTH) {
        return fail(
            "formatString template is ${template.length} characters; the limit is ${ExpressionEvaluator.MAX_EXPRESSION_LENGTH}",
            at,
        )
    }
    val parts =
        try {
            ExpressionTemplateParser.parse(template)
        } catch (e: ExpressionParseException) {
            return fail("Invalid formatString template: ${echoedId(e.message ?: "")}", at)
        }
    for (part in parts) {
        if (part is ExpressionPart.Call)
            validateFunctionCallValue(
                "DynamicValue",
                part.toJson() as JsonObject,
                surfaceId,
                at,
                errors,
                scope,
                callDepth,
            )
    }
}

/**
 * The JSON form of a parsed part, as it would appear in a payload: literal, `{@path}` or `{@call,
 * args}`.
 */
private fun ExpressionPart.toJson(): JsonElement =
    when (this) {
        is ExpressionPart.Literal -> value
        is ExpressionPart.Path -> buildJsonObject { put("@path", path) }
        is ExpressionPart.Call ->
            buildJsonObject {
                put("@call", name)
                put("args", JsonObject(args.mapValues { (_, arg) -> arg.toJson() }))
            }
    }

private fun CatalogValidator.validateArgs(
    def: FunctionDefinition,
    args: JsonObject,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
    callDepth: Int,
) {
    val properties = def.argsSchema["properties"] as? JsonObject ?: JsonObject(emptyMap())
    val required =
        (def.argsSchema["required"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            .orEmpty()
    for (requiredKey in required) {
        if (requiredKey !in args)
            errors.addError {
                A2uiError.Validation(
                    message =
                        "Function '${echoedId(def.name)}' requires the argument '${echoedId(requiredKey)}'",
                    surfaceId = surfaceId,
                    path = childPath(path, requiredKey),
                )
            }
    }
    for ((key, arg) in args) {
        val schema = properties[key] as? JsonObject
        if (schema == null) {
            errors.addError {
                A2uiError.Validation(
                    message =
                        "Undeclared argument '${echoedId(key)}' for function '${echoedId(def.name)}'",
                    surfaceId = surfaceId,
                    path = childPath(path, echoedId(key)!!),
                )
            }
            continue
        }
        // A name the host's args schema declares, so a path may hold it whole.
        val declaredKey = key
        val expected = literalTypeMismatch(schema, arg)
        if (expected != null) {
            errors.addError {
                A2uiError.Validation(
                    message =
                        "Invalid argument '${echoedId(key)}' for function '${echoedId(def.name)}': " +
                            "expected ${echoedId(expected)}, got: ${jsonTypeName(arg)}",
                    surfaceId = surfaceId,
                    path = childPath(path, declaredKey),
                    detailCode = A2uiError.TYPE_MISMATCH,
                )
            }
            continue
        }
        val argPath = childPath(path, declaredKey)
        val firstNew = errors.size
        validateArgValue(schema, arg, surfaceId, argPath, errors, scope, callDepth)
        // An "Expected ..." fault of the argument itself names the argument and the function.
        for (i in firstNew until errors.size) {
            val fault = errors[i]
            if (fault.path == argPath && fault.message.startsWith("Expected ")) {
                errors[i] =
                    fault.copy(
                        message =
                            "Argument '${echoedId(key)}' of function '${echoedId(def.name)}': " +
                                "expected " +
                                fault.message.removePrefix("Expected ")
                    )
            }
        }
    }
}

/**
 * The JSON Schema `type` (`string`, `number`, `integer` or `boolean`) that the literal [arg] fails
 * to fit in an argument [schema] with no `$ref`, or null when it fits or the schema says nothing
 * checkable here.
 *
 * [Invariant] A `{@path}` or `{@call}` object is left to the call checks, never refused as a
 * literal.
 */
private fun literalTypeMismatch(schema: JsonObject, arg: JsonElement): String? {
    if (schema["\$ref"] != null) return null
    val type = (schema["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    if (arg is JsonObject && (arg["@call"] is JsonPrimitive || arg["@path"] is JsonPrimitive))
        return null
    val fits =
        when (type) {
            "string" -> arg is JsonPrimitive && arg.isString
            "boolean" -> arg is JsonPrimitive && !arg.isString && arg.booleanOrNull != null
            "integer" -> jsonNumberOrNull(arg)?.let { it % 1.0 == 0.0 } == true
            "number" -> jsonNumberOrNull(arg) != null
            else -> return null
        }
    return if (fits) null else type
}

/**
 * Validates one argument against its declared [schema]. A `$ref` to a Dynamic* type is validated
 * like a slot; an array schema validates each item. Any `{@call}` the evaluator would run (the
 * argument itself, or an item of an array argument) is validated as a `DynamicValue` call whatever
 * the schema says, so no call reaches the evaluator unchecked.
 */
private fun CatalogValidator.validateArgValue(
    schema: JsonObject,
    arg: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
    callDepth: Int,
) {
    val ref = (schema["\$ref"] as? JsonPrimitive)?.content
    if (ref != null) {
        val slot = ref.substringAfterLast("/")
        if (
            slot == "DynamicValue" &&
                (arg is JsonArray || (arg is JsonObject && arg["@call"] is JsonPrimitive))
        ) {
            // The evaluator runs calls inside a DynamicValue argument, including array items.
            validateEmbeddedCalls(arg, surfaceId, path, errors, scope, callDepth)
        } else {
            validateRefShape(ref, arg, surfaceId, path, errors, scope, callDepth)
        }
        return
    }
    val items = schema["items"] as? JsonObject
    if ((schema["type"] as? JsonPrimitive)?.content == "array" && items != null) {
        if (arg !is JsonArray) {
            errors.add(
                A2uiError.Validation(
                    message = "Expected an array, got: ${jsonTypeName(arg)}",
                    surfaceId = surfaceId,
                    path = path,
                )
            )
            return
        }
        arg.forEachIndexed { i, item ->
            validateArgValue(
                items,
                item,
                surfaceId,
                childPath(path, i.toString()),
                errors,
                scope,
                callDepth,
            )
        }
        return
    }
    validateEmbeddedCalls(arg, surfaceId, path, errors, scope, callDepth)
}

/**
 * Validates the calls the evaluator would run inside a function argument that is untyped or a
 * `DynamicValue`: the argument itself, or each item of an array argument. Nested arrays are
 * rejected in function arguments.
 */
private fun CatalogValidator.validateEmbeddedCalls(
    arg: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
    callDepth: Int,
) {
    when {
        arg is JsonObject && arg["@call"] is JsonPrimitive ->
            validateFunctionCallValue(
                "DynamicValue",
                arg,
                surfaceId,
                path,
                errors,
                scope,
                callDepth,
            )
        arg is JsonArray ->
            arg.forEachIndexed { i, item ->
                if (item is JsonObject && item["@call"] is JsonPrimitive) {
                    validateFunctionCallValue(
                        "DynamicValue",
                        item,
                        surfaceId,
                        childPath(path, i.toString()),
                        errors,
                        scope,
                        callDepth,
                    )
                } else if (item is JsonArray) {
                    errors.add(
                        A2uiError.Validation(
                            message = "Nested arrays are not allowed in function arguments",
                            surfaceId = surfaceId,
                            path = childPath(path, i.toString()),
                        )
                    )
                }
            }
    }
}

/** The prefix of a `$ref` into the catalog's own `$defs`. */
private const val LOCAL_DEFS = "#/\$defs/"

/**
 * Local definitions [validateCallsBySchema] does not enter inside a `oneOf` or `anyOf` branch. The
 * value need not fit them there, and entering one would validate its `condition` in the
 * definition's own `Dynamic*` slot, where the check functions would need declaring and their args
 * would be checked: they are accepted undeclared and their args are checked as untyped.
 */
private val NOT_FOLLOWED = setOf("CheckRule", "Checkable")

/**
 * The most steps [validateCallsBySchema] takes from a property to a value in it: eight for each
 * level a JSON value may nest.
 */
internal const val MAX_SCHEMA_WALK_DEPTH = 8 * MAX_JSON_DEPTH

internal const val SCHEMA_WALK_TOO_DEEP =
    "The catalog's schema for this value takes more than $MAX_SCHEMA_WALK_DEPTH steps to reach it"

/** The types whose value names a component: [validateRefShape] has a shape rule for each. */
private val CHILD_REFERENCES = setOf("Child", "ChildList", "ComponentId")

/**
 * The types the walk hands to [validateRefShape] where the value must fit them: the names of
 * [CHILD_REFERENCES] and the check rules.
 */
private val SHAPE_REFERENCES = CHILD_REFERENCES + setOf("CheckRule", "Checkable")

/** The `Dynamic*` types a call can be placed in. */
internal val SLOTS = setOf("DynamicString", "DynamicNumber", "DynamicBoolean", "DynamicValue")

/**
 * Validates [value] as a call in a [slot] when it is what the renderer evaluates in a position it
 * resolves by itself: an object whose `@call` is a string. Any other value is left alone.
 *
 * An `agentOnly` call [rejectAgentOnlyCalls] also reports is in [errors] twice;
 * `validateComponentImpl` returns each error once.
 */
internal fun CatalogValidator.validateNestedCall(
    slot: String,
    value: JsonElement?,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) {
    rejectBadReservedKeys(value, surfaceId, path, errors)
    if (value !is JsonObject || (value["@call"] as? JsonPrimitive)?.isString != true) return
    validateFunctionCallValue(slot, value, surfaceId, path, errors, scope)
}

/**
 * Validates the arguments of a check condition as function arguments with no declared type are: the
 * argument itself, each call item of an array, and no nested arrays. A check routed to the agent
 * evaluates all of them, one call below the condition, so their depth starts at 1.
 */
internal fun CatalogValidator.validateCheckArgs(
    args: JsonObject,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) {
    for ((key, arg) in args) validateEmbeddedCalls(
        arg,
        surfaceId,
        childPath(path, echoedId(key)!!),
        errors,
        scope,
        1,
    )
}

/**
 * Validates the calls nested in the [value] of a property, walking the property's [schema] and the
 * value together through `properties`, `items` and the branches of `allOf`, `oneOf` and `anyOf`. A
 * property whose whole schema is one `$ref` is walked too, from that reference. A value the schema
 * types as a `Dynamic*` reference is validated in that slot ([validateNestedCall]). In an array the
 * schema gives no `items` for, each item and each direct value of an object item is validated as a
 * `DynamicValue`: what a renderer that resolves `item[key]` evaluates.
 *
 * A value the schema types as a child reference (`Child`, `ChildList` or `ComponentId`) or as a
 * check rule (`CheckRule` or `Checkable`), by the reference's last segment, so a catalog-local
 * definition of that name too, must have that shape ([validateRefShape]) where every step to it is
 * `properties`, `items`, `allOf` or a followed reference. Inside a `oneOf` or `anyOf` branch it is
 * not checked: another branch may accept the value, and the walk does not decide which branch a
 * value fits. There a catalog-local definition of a child reference is followed like any other, and
 * one of the names in [NOT_FOLLOWED] is not entered. Any other `#/$defs/<name>` is followed, and
 * the definition validates the same [value].
 *
 * [Invariant] A walk applies a definition to a value position at most twice (where the value must
 * fit it, and in a `oneOf` or `anyOf` branch) and a slot's call check once. [Invariant] Each call,
 * object key and array item costs a step of the message's `scope.leaf.walk`, which holds
 * [SCHEMA_WALK_BASE_STEPS] plus [SCHEMA_WALK_STEPS_PER_NODE] per walked node; when spent the walk
 * stops with one [SCHEMA_WALK_EXHAUSTED] error at [path], and past [MAX_SCHEMA_WALK_DEPTH] with
 * [SCHEMA_WALK_TOO_DEEP]. Neither leaves the value unchecked; a null [schema] checks nothing.
 */
internal fun CatalogValidator.validateCallsBySchema(
    schema: JsonObject?,
    value: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) =
    scope.leaf.walk.guarded(value, surfaceId, path, errors) {
        walkSchema(
            schema,
            value,
            surfaceId,
            path,
            errors,
            scope,
            mutableSetOf(),
            SchemaPosition(null, null),
            0,
            required = true,
        )
    }

/**
 * A position in the value [validateCallsBySchema] walks: the [step] (an object key or an array
 * index) under [parent]; the root has neither. Two positions are equal when their steps are, all
 * the way up; a key and an index are never equal, so no object key stands for another position.
 *
 * [Invariant] Holds its step (the key the value already holds, or an index), its parent and a hash:
 * constant size.
 */
internal class SchemaPosition(private val parent: SchemaPosition?, private val step: Any?) {
    // An index is its own hash code, so with a small multiplier ragged nested arrays share hashes
    // at will: [i][j] and [i+1][j-31].
    private val hash: Int = (parent?.hash ?: 0) * -0x61c88647 + step.hashCode()

    override fun hashCode(): Int = hash

    /** The path from the root to this position: keys joined with `.`, an index as `[i]`. */
    fun fieldPath(): String {
        val steps =
            generateSequence(this) { it.parent }.mapNotNull { it.step }.toList().asReversed()
        return buildString {
            for (step in steps) {
                if (step is Int) append('[').append(step).append(']')
                else {
                    if (isNotEmpty()) append('.')
                    append(step)
                }
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        var mine: SchemaPosition? = this
        var theirs: SchemaPosition? = other as? SchemaPosition ?: return false
        while (mine !== theirs) {
            if (
                mine == null ||
                    theirs == null ||
                    mine.hash != theirs.hash ||
                    mine.step != theirs.step
            )
                return false
            mine = mine.parent
            theirs = theirs.parent
        }
        return true
    }
}

/**
 * Whether the walk has not yet applied [ref] at [at] in this way, recording that it now has. A
 * required arrival and one inside a `oneOf` or `anyOf` branch are recorded apart (a local reference
 * starts with `#`, so `?` marks the second), because only the first checks a child reference's
 * shape; an arrival that is not required adds nothing after a required one and is skipped.
 */
private fun firstArrival(
    applied: MutableSet<Pair<String, SchemaPosition>>,
    ref: String,
    at: SchemaPosition,
    required: Boolean,
): Boolean =
    if (required) applied.add(ref to at) else (ref to at) !in applied && applied.add("?$ref" to at)

/**
 * One call of [validateCallsBySchema]'s walk. [applied] holds, for the whole walk, each reference
 * followed ([firstArrival]), slot call checked and undescribed item (`[]`) walked per position;
 * [at] is that position (the error [path] cannot tell key `a/b` from `b` in `a`); [depth] counts
 * the steps from the property's schema; [required] is false below a `oneOf`/`anyOf` branch.
 */
private fun CatalogValidator.walkSchema(
    schema: JsonObject?,
    value: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
    applied: MutableSet<Pair<String, SchemaPosition>>,
    at: SchemaPosition,
    depth: Int,
    required: Boolean,
) {
    scope.leaf.walk.charge()
    if (schema == null) return
    if (depth > MAX_SCHEMA_WALK_DEPTH) {
        errors.add(
            A2uiError.Validation(message = SCHEMA_WALK_TOO_DEEP, surfaceId = surfaceId, path = path)
        )
        return
    }
    val ref = (schema["\$ref"] as? JsonPrimitive)?.content
    if (ref != null) {
        val name = ref.substringAfterLast("/")
        if (name in SLOTS) {
            if (applied.add(name to at))
                validateNestedCall(name, value, surfaceId, path, errors, scope)
        } else if (required && name in SHAPE_REFERENCES) {
            // Once for each checked name (the rule reads only that) at each position, recorded
            // apart (`!`) so that a branch arrival there still follows a local definition of it.
            if (firstArrival(applied, "!$name", at, required = true)) {
                validateRefShape(ref, value, surfaceId, path, errors, scope)
            }
        } else if (
            ref.startsWith(LOCAL_DEFS) &&
                name !in NOT_FOLLOWED &&
                firstArrival(applied, ref, at, required)
        ) {
            walkSchema(
                defs[ref.removePrefix(LOCAL_DEFS)] as? JsonObject,
                value,
                surfaceId,
                path,
                errors,
                scope,
                applied,
                at,
                depth + 1,
                required,
            )
        }
        return
    }
    for (key in listOf("allOf", "oneOf", "anyOf")) {
        // A value has to fit every branch of `allOf` but only one of `oneOf` or `anyOf`, so a shape
        // is required of it in the first alone.
        (schema[key] as? JsonArray)?.forEach {
            walkSchema(
                it as? JsonObject,
                value,
                surfaceId,
                path,
                errors,
                scope,
                applied,
                at,
                depth + 1,
                required && key == "allOf",
            )
        }
    }
    val properties = schema["properties"] as? JsonObject
    if (value is JsonObject && properties != null) {
        for ((key, child) in value) {
            scope.leaf.walk.charge()
            val childSchema = properties[key] as? JsonObject ?: continue
            walkSchema(
                childSchema,
                child,
                surfaceId,
                childPath(path, key),
                errors,
                scope,
                applied,
                SchemaPosition(at, key),
                depth + 1,
                required,
            )
        }
    }
    if (value !is JsonArray) return
    val items = schema["items"] as? JsonObject
    value.forEachIndexed { index, item ->
        scope.leaf.walk.charge()
        when {
            items != null ->
                walkSchema(
                    items,
                    item,
                    surfaceId,
                    childPath(path, index.toString()),
                    errors,
                    scope,
                    applied,
                    SchemaPosition(at, index),
                    depth + 1,
                    required,
                )
            (schema["type"] as? JsonPrimitive)?.content != "array" ||
                !applied.add("[]" to SchemaPosition(at, index)) -> Unit
            else ->
                validateUndescribed(
                    item,
                    surfaceId,
                    childPath(path, index.toString()),
                    errors,
                    scope,
                    0,
                )
        }
    }
}

/**
 * Validates every call in [value] as a `DynamicValue`, walking objects and arrays the schema does
 * not describe: [value] itself, else each value of an object and each item of an array under it.
 * Past [MAX_JSON_DEPTH] levels it adds [SCHEMA_WALK_TOO_DEEP] instead of going on.
 */
private fun CatalogValidator.validateUndescribed(
    value: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
    depth: Int,
) {
    scope.leaf.walk.charge()
    if (depth > MAX_JSON_DEPTH) {
        errors.add(
            A2uiError.Validation(message = SCHEMA_WALK_TOO_DEEP, surfaceId = surfaceId, path = path)
        )
        return
    }
    validateNestedCall("DynamicValue", value, surfaceId, path, errors, scope)
    when {
        value is JsonObject && (value["@call"] as? JsonPrimitive)?.isString != true ->
            for ((key, child) in value) validateUndescribed(
                child,
                surfaceId,
                childPath(path, echoedId(key)!!),
                errors,
                scope,
                depth + 1,
            )
        value is JsonArray ->
            value.forEachIndexed { index, child ->
                validateUndescribed(
                    child,
                    surfaceId,
                    childPath(path, index.toString()),
                    errors,
                    scope,
                    depth + 1,
                )
            }
    }
}

/**
 * The JSON kind of [value], for error messages that must not echo (and recursively stringify) agent
 * JSON.
 */
internal fun jsonTypeName(value: JsonElement): String =
    when (value) {
        is JsonObject -> "object"
        is JsonArray -> "array"
        JsonNull -> "null"
        is JsonPrimitive -> if (value.isString) "string" else "number or boolean"
    }
