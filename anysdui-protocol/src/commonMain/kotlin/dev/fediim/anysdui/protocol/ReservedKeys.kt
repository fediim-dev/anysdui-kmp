package dev.fediim.anysdui.protocol

import kotlinx.serialization.json.JsonObject

/**
 * True when [key] is a single-`@` key other than `@path` and `@call` (`^@([^@]|$)`: `@`, `@x`,
 * never `@@x`). A literal DynamicValue object must not carry one; `@@x` is the escape for a literal
 * `@x` key.
 */
fun isUnknownReservedKey(key: String): Boolean =
    key.startsWith("@") &&
        !key.startsWith("@@") &&
        key != A2uiMessageSerializer.KEY_BINDING_PATH &&
        key != A2uiMessageSerializer.KEY_CALL

/**
 * Unescapes one level of `@@` in the top-level keys of a literal DynamicValue object: `@@x` becomes
 * `@x`. Nested objects are untouched. Returns [value] itself when no key changes.
 */
fun unescapeReservedKeys(value: JsonObject): JsonObject {
    if (value.keys.none { it.startsWith("@@") }) return value
    return JsonObject(
        value.mapKeys { (key, _) -> if (key.startsWith("@@")) key.substring(1) else key }
    )
}

/** How a DynamicValue object breaks the reserved-key grammar; see [reservedKeyFault]. */
enum class ReservedKeyFault {
    BOTH_RESERVED_KEYS,
    UNKNOWN_KEY,
    PATH_WITH_OTHER_KEYS,
    CALL_WITH_OTHER_KEYS,
}

/**
 * The first rule [value] breaks, or null when it is a well-formed binding, call or literal. The
 * rules, in order: `@path` and `@call` together, an [isUnknownReservedKey] key, `@path` beside any
 * other key, `@call` beside a key other than `args` and `catalogId`. [Invariant] Ingress validation
 * rejects an object with a fault; evaluation reads it as a literal, never as a binding or a call.
 */
fun reservedKeyFault(value: JsonObject): ReservedKeyFault? {
    val bindingKey = A2uiMessageSerializer.KEY_BINDING_PATH
    val callKey = A2uiMessageSerializer.KEY_CALL
    return when {
        bindingKey in value && callKey in value -> ReservedKeyFault.BOTH_RESERVED_KEYS
        value.keys.any(::isUnknownReservedKey) -> ReservedKeyFault.UNKNOWN_KEY
        bindingKey in value && value.size > 1 -> ReservedKeyFault.PATH_WITH_OTHER_KEYS
        callKey in value &&
            !value.keys.all {
                it == callKey ||
                    it == A2uiMessageSerializer.KEY_ARGS ||
                    it == A2uiMessageSerializer.KEY_CATALOG_ID
            } -> ReservedKeyFault.CALL_WITH_OTHER_KEYS
        else -> null
    }
}
