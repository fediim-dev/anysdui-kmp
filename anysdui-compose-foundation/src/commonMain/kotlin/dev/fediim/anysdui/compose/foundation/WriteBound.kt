package dev.fediim.anysdui.compose.foundation

import dev.fediim.anysdui.runtime.RenderScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Writes [value] at the data-model path [binding] names, as an input does for its `value` property
 * after a user edit; returns whether the value was stored.
 *
 * [Invariant] Only `{"@path": "<JSON string>"}` is a binding, as for a read: for a literal, for
 * null and for a `@path` that is a number or a boolean nothing is written. A string path goes
 * through [RenderScope.writeScoped], which refuses the paths a component must not store to.
 */
internal fun RenderScope.writeBound(binding: JsonElement?, value: JsonElement): Boolean {
    val path = boundPath(binding) ?: return false
    return writeScoped(path, value)
}

/** The string `@path` of `{"@path": "<JSON string>"}`; null for any other [binding]. */
internal fun boundPath(binding: JsonElement?): String? =
    ((binding as? JsonObject)?.get("@path") as? JsonPrimitive)?.takeIf { it.isString }?.content
