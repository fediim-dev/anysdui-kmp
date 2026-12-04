package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.ReservedKeyFault
import dev.fediim.anysdui.protocol.isUnknownReservedKey
import dev.fediim.anysdui.protocol.reservedKeyFault
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentIntegrity
import dev.fediim.anysdui.validation.FunctionScope
import dev.fediim.anysdui.validation.SafeRegex
import dev.fediim.anysdui.validation.catalog.isUax31Identifier
import dev.fediim.anysdui.validation.checkBoundOrNull
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedValue
import kotlinx.serialization.json.*

// Property-level checks for a single component: `\$ref` shape dispatch, accessibility
// attributes, checks and actions.
// A child reference (`ChildList`, `Child`, `ComponentId`) holds component id strings only; a value
// of another kind is
// named by its kind, never repeated (#1081).

/**
 * Validates [value] against the shape rule for the type [ref] names, appending failures to
 * [errors]. Returns whether the type has such a rule; a type with none is only checked for
 * `agentOnly` calls, and its caller decides what else to check.
 */
internal fun CatalogValidator.validateRefShape(
    ref: String,
    value: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
    callDepth: Int = 0,
): Boolean {
    val typeName = ref.substringAfterLast("/")
    if (typeName in SLOTS) rejectBadReservedKeys(value, surfaceId, path, errors)
    when (typeName) {
        "DynamicString" -> {
            when (value) {
                is JsonPrimitive -> {
                    // Only a JSON string is a literal DynamicString (#1574).
                    if (!value.isString) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "Property '${echoedId(path.substringAfterLast('/'))}' expects a string, got ${jsonKind(value)}",
                                surfaceId = surfaceId,
                                path = path,
                                detailCode = A2uiError.TYPE_MISMATCH,
                            )
                        )
                    }
                }
                is JsonObject -> {
                    val hasPath = value.containsKey("@path") && value["@path"] is JsonPrimitive
                    if (value["@call"] is JsonPrimitive) {
                        validateFunctionCallValue(
                            typeName,
                            value,
                            surfaceId,
                            path,
                            errors,
                            scope,
                            callDepth,
                        )
                    } else if (!hasPath) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "Expected DynamicString (string, path reference, or formatString), got: ${echoedValue(value)}",
                                surfaceId = surfaceId,
                                path = path,
                            )
                        )
                    }
                }
                else -> {
                    errors.add(
                        A2uiError.Validation(
                            message = "Expected DynamicString, got: ${echoedValue(value)}",
                            surfaceId = surfaceId,
                            path = path,
                        )
                    )
                }
            }
        }
        "DynamicNumber" -> {
            when (value) {
                is JsonPrimitive -> {
                    // Finite once read: `1e999` is written as a JSON number and is an infinity as a
                    // Double (#1083).
                    if (value.decimalOrNull()?.isFinite() != true) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "Expected DynamicNumber (number or path reference), got: ${echoedValue(value)}",
                                surfaceId = surfaceId,
                                path = path,
                            )
                        )
                    }
                }
                is JsonObject -> {
                    if (value["@call"] is JsonPrimitive) {
                        validateFunctionCallValue(
                            typeName,
                            value,
                            surfaceId,
                            path,
                            errors,
                            scope,
                            callDepth,
                        )
                    } else if (!value.containsKey("@path") || value["@path"] !is JsonPrimitive) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "Expected DynamicNumber with '@path' property, got: ${echoedValue(value)}",
                                surfaceId = surfaceId,
                                path = path,
                            )
                        )
                    }
                }
                else -> {
                    errors.add(
                        A2uiError.Validation(
                            message = "Expected DynamicNumber, got: ${echoedValue(value)}",
                            surfaceId = surfaceId,
                            path = path,
                        )
                    )
                }
            }
        }
        "DynamicBoolean" -> {
            when (value) {
                is JsonPrimitive -> {
                    if (value.booleanOrNull == null) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "Expected DynamicBoolean (boolean or path reference), got: ${echoedValue(value)}",
                                surfaceId = surfaceId,
                                path = path,
                            )
                        )
                    }
                }
                is JsonObject -> {
                    if (value["@call"] is JsonPrimitive) {
                        validateFunctionCallValue(
                            typeName,
                            value,
                            surfaceId,
                            path,
                            errors,
                            scope,
                            callDepth,
                        )
                    } else if (!value.containsKey("@path") || value["@path"] !is JsonPrimitive) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "Expected DynamicBoolean with '@path' property, got: ${echoedValue(value)}",
                                surfaceId = surfaceId,
                                path = path,
                            )
                        )
                    }
                }
                else -> {
                    errors.add(
                        A2uiError.Validation(
                            message = "Expected DynamicBoolean, got: ${echoedValue(value)}",
                            surfaceId = surfaceId,
                            path = path,
                        )
                    )
                }
            }
        }
        "DynamicValue" -> {
            if (value is JsonObject && value["@call"] is JsonPrimitive) {
                validateFunctionCallValue(
                    typeName,
                    value,
                    surfaceId,
                    path,
                    errors,
                    scope,
                    callDepth,
                )
            }
        }
        "ChildList" -> {
            // Ids, or exactly the string template `{componentId, path}` rendered once per item
            // (`additionalProperties: false`: a stray `@path` is refused).
            val isTemplate =
                value is JsonObject &&
                    value.keys == setOf("componentId", "path") &&
                    value.values.all { (it as? JsonPrimitive)?.isString == true }
            if (value is JsonArray) {
                // A renderer places only the string items, so any other item would be a child that
                // is never drawn (#1081).
                value.forEachIndexed { index, item ->
                    if ((item as? JsonPrimitive)?.isString != true) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "Expected a component id string in ChildList, got: ${jsonKind(item)}. $CHILD_BY_ID",
                                surfaceId = surfaceId,
                                path = "$path/$index",
                            )
                        )
                    }
                }
            } else if (!isTemplate) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Expected ChildList (array of component IDs or {componentId, path} template), got: ${jsonKind(value)}",
                        surfaceId = surfaceId,
                        path = path,
                    )
                )
            }
        }
        "Child",
        "ComponentId" -> {
            // A single child: one component id string.
            if ((value as? JsonPrimitive)?.isString != true) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Expected Child (a component id string), got: ${jsonKind(value)}. $CHILD_BY_ID",
                        surfaceId = surfaceId,
                        path = path,
                    )
                )
            }
        }
        "Action" -> {
            validateAction(value, surfaceId, path, errors, scope)
        }
        "ColorRef" -> {
            validateColorRef(value, surfaceId, path, errors)
        }
        "TypographyRef" -> {
            validateTypographyRef(value, surfaceId, path, errors)
        }
        "IconRef" -> {
            validateIconRef(value, surfaceId, path, errors)
        }
        "DimenRef" -> {
            validateDimenRef(value, surfaceId, path, errors)
        }
        "ElevationRef" -> {
            validateElevationRef(value, surfaceId, path, errors)
        }
        "ShapeRef" -> {
            validateShapeRef(value, surfaceId, path, errors)
        }
        "BrushRef" -> {
            validateBrushRef(value, surfaceId, path, errors)
        }
        "TextStyleOverride" -> {
            validateTextStyleOverride(value, surfaceId, path, errors)
        }
        "ModifierOps" -> {
            validateModifierOps(value, surfaceId, path, errors, scope)
        }
        "Checkable" -> {
            validateCheckable(value, surfaceId, path, errors, scope)
        }
        "CheckRule" -> {
            validateCheckRule(value, surfaceId, path, errors, scope)
        }
        "AccessibilityAttributes" -> {
            validateAccessibilityAttributes(value, surfaceId, path, errors, scope)
        }
        // A type with no shape rule here is resolved by a renderer like a plain value, so a call
        // object in it is a call.
        else -> {
            rejectAgentOnlyCalls(value, surfaceId, path, errors, scope)
            return false
        }
    }
    return true
}

internal fun CatalogValidator.validateAccessibilityAttributes(
    value: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) {
    if (value !is JsonObject) {
        errors.add(
            A2uiError.Validation(
                message = "Expected AccessibilityAttributes object, got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return
    }

    val allowedKeys = setOf("label", "description", "live", "hidden")
    for (key in value.keys) {
        if (key !in allowedKeys) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Undeclared property '${echoedId(key)}' in AccessibilityAttributes (permitted: label, description, live, hidden)",
                    surfaceId = surfaceId,
                    path = "$path/${pointerSegment(echoedId(key)!!)}",
                )
            )
        }
    }

    val labelElem = value["label"]
    if (labelElem != null) {
        validateRefShape("DynamicString", labelElem, surfaceId, "$path/label", errors, scope)
    }

    val descElem = value["description"]
    if (descElem != null) {
        validateRefShape("DynamicString", descElem, surfaceId, "$path/description", errors, scope)
    }

    val liveElem = value["live"]
    if (
        liveElem != null &&
            ((liveElem as? JsonPrimitive)?.takeIf { it.isString }?.content !in
                setOf("off", "polite", "assertive"))
    ) {
        errors.add(
            A2uiError.Validation(
                message = "Expected 'live' to be one of off, polite, assertive",
                surfaceId = surfaceId,
                path = "$path/live",
                detailCode = A2uiError.INVALID_VALUE,
            )
        )
    }

    val hiddenElem = value["hidden"]
    if (hiddenElem != null) {
        validateRefShape("DynamicBoolean", hiddenElem, surfaceId, "$path/hidden", errors, scope)
    }
}

internal fun CatalogValidator.validateCheckable(
    value: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) {
    if (value !is JsonArray) {
        errors.add(
            A2uiError.Validation(
                message = "Expected Checkable.checks array, got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return
    }

    value.forEachIndexed { index, item ->
        validateCheckRule(item, surfaceId, "$path/$index", errors, scope)
    }
}

internal fun CatalogValidator.validateCheckRule(
    value: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) {
    if (value !is JsonObject) {
        errors.add(
            A2uiError.Validation(
                message = "Expected CheckRule object, got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return
    }

    // Required: condition
    val conditionElem = value["condition"]
    if (conditionElem == null) {
        errors.add(
            A2uiError.Validation(
                message = "CheckRule is missing required property 'condition'",
                surfaceId = surfaceId,
                path = "$path/condition",
            )
        )
    } else {
        when (conditionElem) {
            is JsonPrimitive -> {
                // Text is no boolean, whatever it spells: evaluation passes a literal only as the
                // JSON `true` (#751).
                // Nor is a bare `TRUE`, which `booleanOrNull` would read as one: only the JSON
                // literals are.
                if (conditionElem.isString || conditionElem.content !in setOf("true", "false")) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Expected DynamicBoolean for 'condition', got primitive: ${echoedValue(conditionElem)}",
                            surfaceId = surfaceId,
                            path = "$path/condition",
                        )
                    )
                }
            }
            is JsonObject -> {
                // Ingress reads the binding and the call as evaluation does (ChecksEvaluator): only
                // a string `@path` or `@call` is present. "Both" is judged by key, as
                // reservedKeyFault does, so no refusal loosens.
                val pathText = (conditionElem["@path"] as? JsonPrimitive)?.takeIf { it.isString }
                val callText = (conditionElem["@call"] as? JsonPrimitive)?.takeIf { it.isString }
                val hasCall = callText != null
                if (pathText == null && callText == null) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Expected DynamicBoolean for 'condition' (path or function call), got: ${echoedValue(conditionElem)}",
                            surfaceId = surfaceId,
                            path = "$path/condition",
                        )
                    )
                }
                // Evaluation reads a string `@path` as the binding and never runs the call beside
                // it, so the shape is refused.
                if (conditionElem.containsKey("@path") && conditionElem.containsKey("@call")) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "A check condition is a path binding or a function call, not both",
                            surfaceId = surfaceId,
                            path = "$path/condition",
                        )
                    )
                }
                rejectAgentOnlyCalls(conditionElem, surfaceId, "$path/condition", errors, scope)
                // The name, and the return type, as for any call (D2, #743); the args are checked
                // as untyped below, since the evaluator fills `value` from the node.
                if (hasCall)
                    validateFunctionCallValue(
                        CHECK_CONDITION_SLOT,
                        conditionElem,
                        surfaceId,
                        "$path/condition",
                        errors,
                        scope,
                    )
                if (hasCall)
                    (conditionElem["args"] as? JsonObject)?.let {
                        validateCheckArgs(it, surfaceId, "$path/condition/args", errors, scope)
                    }
                // A literal bound of `length` or `numeric` that evaluation could not read as a
                // number is refused here (#751).
                val boundedCall = callText?.content?.takeIf { it == "length" || it == "numeric" }
                if (boundedCall != null) {
                    for (key in listOf("min", "max")) {
                        val bound = (conditionElem["args"] as? JsonObject)?.get(key) ?: continue
                        val unreadable =
                            when (bound) {
                                is JsonNull -> false // absent
                                // A binding or a call is resolved at evaluation.
                                is JsonObject ->
                                    !((bound["@path"] as? JsonPrimitive)?.isString == true ||
                                        (bound["@call"] as? JsonPrimitive)?.isString == true)
                                is JsonPrimitive ->
                                    checkBoundOrNull(bound, whole = boundedCall == "length") == null
                                else -> true
                            }
                        if (unreadable) {
                            errors.add(
                                A2uiError.Validation(
                                    message =
                                        "Expected a number for '${echoedId(key)}' of the check, got: ${echoedValue(bound)}",
                                    surfaceId = surfaceId,
                                    path = "$path/condition/args/$key",
                                )
                            )
                        }
                    }
                }
                // A literal regex pattern is analysed here and reported at the check's pointer.
                // Bound or computed patterns are analysed at evaluation time by ChecksEvaluator.
                if (callText?.content == "regex") {
                    val patternElem = (conditionElem["args"] as? JsonObject)?.get("pattern")
                    if (patternElem is JsonPrimitive && patternElem.isString) {
                        val verdict = SafeRegex.compile(patternElem.content)
                        if (verdict is SafeRegex.Verdict.Rejected) {
                            errors.add(
                                A2uiError.Validation(
                                    message =
                                        SafeRegex.UNSAFE_CHECK_MESSAGE_PREFIX +
                                            verdict.rejection.name,
                                    surfaceId = surfaceId,
                                    path = path,
                                )
                            )
                        }
                    }
                }
            }
            else -> {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Expected DynamicBoolean for 'condition', got: ${echoedValue(conditionElem)}",
                        surfaceId = surfaceId,
                        path = "$path/condition",
                    )
                )
            }
        }
    }

    // Optional: shown first for a `@call` condition; for a `@path` or `valid` result, the fallback
    // when the result carries no message.
    val messageElem = value["message"]
    if (messageElem != null && (messageElem !is JsonPrimitive || !messageElem.isString)) {
        errors.add(
            A2uiError.Validation(
                message = "Expected string for 'message', got: ${echoedValue(messageElem)}",
                surfaceId = surfaceId,
                path = "$path/message",
            )
        )
    }

    // Validate additionalProperties: false
    val allowedKeys = setOf("condition", "message")
    for (key in value.keys) {
        if (key !in allowedKeys) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Undeclared property '${echoedId(key)}' in CheckRule (permitted: condition, message)",
                    surfaceId = surfaceId,
                    path = "$path/${pointerSegment(echoedId(key)!!)}",
                )
            )
        }
    }
}

/** July-draft `Action.event` keys v1.0 removed. */
private val REMOVED_EVENT_KEYS = listOf("wantResponse", "responsePath", "actionId")

internal fun CatalogValidator.validateAction(
    value: JsonElement?,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
    scope: FunctionScope,
) {
    if (value !is JsonObject) {
        errors.add(
            A2uiError.Validation(
                message = "Expected Action object, got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return
    }

    val hasEvent = value.containsKey("event")
    val hasFunctionCall = value.containsKey("functionCall")

    if (!hasEvent && !hasFunctionCall) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Action must specify either 'event' or 'functionCall', got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return
    }

    if (hasEvent) {
        val eventObj = value["event"] as? JsonObject
        val eventName = (eventObj?.get("name") as? JsonPrimitive)?.content
        if (eventObj == null || eventName.isNullOrEmpty()) {
            errors.add(
                A2uiError.Validation(
                    message = "Action.event requires a non-empty 'name' string property",
                    surfaceId = surfaceId,
                    path = "$path/event/name",
                )
            )
        }
        val ctx = eventObj?.get("context")
        if (ctx != null && ctx !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "Action.event.context must be a JSON object",
                    surfaceId = surfaceId,
                    path = "$path/event/context",
                )
            )
        }
        // The renderer resolves these at click time; an agentOnly function must not be bound in
        // them.
        rejectAgentOnlyCalls(ctx as? JsonObject, surfaceId, "$path/event/context", errors, scope)
        rejectAgentOnlyCalls(
            eventObj?.get("userMessage"),
            surfaceId,
            "$path/event/userMessage",
            errors,
            scope,
        )
        // Each is resolved by itself at click time, so a call there is validated like one in a
        // Dynamic* property.
        (ctx as? JsonObject)?.forEach { (key, item) ->
            validateNestedCall(
                "DynamicValue",
                item,
                surfaceId,
                "$path/event/context/${pointerSegment(echoedId(key)!!)}",
                errors,
                scope,
            )
        }
        validateNestedCall(
            "DynamicString",
            eventObj?.get("userMessage"),
            surfaceId,
            "$path/event/userMessage",
            errors,
            scope,
        )
        // Rejected, never dropped (RFC-0004 A.5): the v1.0 event is fire-and-forget.
        for (removedKey in REMOVED_EVENT_KEYS) {
            if (eventObj?.containsKey(removedKey) == true) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Action.event.$removedKey is not supported in protocol version 1.0: " +
                                "events are fire-and-forget, so the agent answers with ordinary messages",
                        surfaceId = surfaceId,
                        path = "$path/event/$removedKey",
                    )
                )
            }
        }
    }

    if (hasFunctionCall) {
        val fnObj = value["functionCall"] as? JsonObject
        val callName = (fnObj?.get("@call") as? JsonPrimitive)?.content
        if (fnObj == null || callName.isNullOrEmpty()) {
            errors.add(
                A2uiError.Validation(
                    message = "Action.functionCall requires a non-empty '@call' string property",
                    surfaceId = surfaceId,
                    path = "$path/functionCall/@call",
                )
            )
        }
        rejectAgentOnlyCalls(fnObj, surfaceId, "$path/functionCall", errors, scope)
        // The action runs the call as it runs any other: its function must be declared by the
        // catalog it resolves to, its keys are `@call`, `args` and `catalogId`, and each argument
        // is resolved by itself.
        if (fnObj != null) {
            validateNestedCall(
                FUNCTION_CALL_SLOT,
                fnObj,
                surfaceId,
                "$path/functionCall",
                errors,
                scope,
            )
        }
    }
}

/**
 * Appends one error when [value] is an object that breaks the reserved-key grammar of a
 * DynamicValue: an unknown single-`@` key, `@path` beside any other key, `@call` beside a key other
 * than `args` and `catalogId`, or `@path` and `@call` together. A literal object with none of these
 * (`{"path": "/x"}`, `{"@@path": 1}`) is valid. Evaluation does not run this rule: it reads an
 * object that breaks one as a literal ([reservedKeyFault]). A `@path` string with a `~` other than
 * `~0` or `~1` is also one error, "Invalid path syntax".
 */
internal fun rejectBadReservedKeys(
    value: JsonElement?,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
) {
    if (value !is JsonObject) return
    val bindingKey = A2uiMessageSerializer.KEY_BINDING_PATH
    val callKey = A2uiMessageSerializer.KEY_CALL
    val bound = (value[bindingKey] as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (bound != null && !ComponentIntegrity.hasValidEscapes(bound)) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Invalid path syntax: '${echoedId(bound)}' uses '~' other than as '~0' or '~1'",
                surfaceId = surfaceId,
                path = childPath(path, bindingKey),
                detailCode = A2uiError.INVALID_VALUE,
            )
        )
    }
    val message =
        when (reservedKeyFault(value)) {
            ReservedKeyFault.BOTH_RESERVED_KEYS -> "A value cannot hold both '@path' and '@call'"
            ReservedKeyFault.UNKNOWN_KEY ->
                "Unknown reserved key '${echoedId(value.keys.first(::isUnknownReservedKey))}'; " +
                    "write a literal key that starts with '@' with a doubled '@@'"
            ReservedKeyFault.PATH_WITH_OTHER_KEYS -> "A '@path' binding takes no other key"
            ReservedKeyFault.CALL_WITH_OTHER_KEYS ->
                "A '@call' call takes only 'args' and 'catalogId'"
            null -> return
        }
    errors.add(A2uiError.Validation(message = message, surfaceId = surfaceId, path = path))
}

/** What a child slot holds, said to the model that put something else there. */
private const val CHILD_BY_ID =
    "Send the child as its own entry in 'components' and put its id here"

/** Names the kind of [value] for an error message without echoing its content. */
private fun jsonKind(value: JsonElement): String =
    when (value) {
        is JsonObject -> "an object"
        is JsonArray -> "an array"
        JsonNull -> "null"
        is JsonPrimitive ->
            if (value.isString) "a string"
            else if (value.booleanOrNull != null) "a boolean" else "a number"
    }

/**
 * Appends the errors of a component's `metadata` [value] found at [path]: an object whose only key
 * is `extensions`, an object whose keys are UAX #31 identifiers, none starting with `@`.
 *
 * [Invariant] Called by the catalog validator for a component that declares no `metadata` property
 * of its own, and by the host's component-metadata rule (`SurfaceHost.apply`) for every component.
 * Checks the shape and the keys only; the count and size bounds are the host's.
 */
@AnysduiInternalApi
fun validateComponentMetadata(
    value: JsonElement,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
) {
    fun fail(message: String, at: String) {
        errors.add(A2uiError.Validation(message = message, surfaceId = surfaceId, path = at))
    }
    if (value !is JsonObject) {
        return fail("Expected metadata object, got: ${jsonKind(value)}", path)
    }
    for (key in value.keys - "extensions") {
        fail("Unknown metadata property '${echoedId(key)}'", childPath(path, echoedId(key)!!))
    }
    val extensions = value["extensions"] ?: return
    val at = childPath(path, "extensions")
    if (extensions !is JsonObject) {
        return fail("Expected metadata extensions object, got: ${jsonKind(extensions)}", at)
    }
    validateMetadataExtensionKeys(extensions, surfaceId, at, errors)
}

/**
 * Appends one error per key of a `metadata.extensions` object [extensions], found at [path], that
 * is not a UAX #31 identifier or starts with `@`. The rule for a component's `metadata` and for a
 * `createSurface`'s.
 *
 * [Invariant] Appends at most [MAX_COMPONENT_ERRORS] key errors, then one error at [path] counting
 * the rest, so a message of many bad keys cannot amplify into as many errors.
 */
@AnysduiInternalApi
fun validateMetadataExtensionKeys(
    extensions: JsonObject,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
) {
    var invalid = 0
    for (key in extensions.keys) {
        if (!key.startsWith("@") && isUax31Identifier(key)) continue
        invalid++
        if (invalid > MAX_COMPONENT_ERRORS) continue
        errors.add(
            A2uiError.Validation(
                message = "Extension key '${echoedId(key)}' must be a UAX #31 identifier",
                surfaceId = surfaceId,
                path = childPath(path, echoedId(key)!!),
            )
        )
    }
    if (invalid > MAX_COMPONENT_ERRORS) {
        val notListed = invalid - MAX_COMPONENT_ERRORS
        errors.add(
            A2uiError.Validation(
                message =
                    "Extension keys have more than $MAX_COMPONENT_ERRORS errors; $notListed more are not listed",
                surfaceId = surfaceId,
                path = path,
            )
        )
    }
}
