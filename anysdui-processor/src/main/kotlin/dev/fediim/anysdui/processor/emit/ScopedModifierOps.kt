package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Annotates scope-constrained ModifierOps branches with `x-requiresScope`.

private val MODIFIER_OP_REQUIRED_SCOPES: Map<String, List<String>> =
    mapOf(
        "weight" to listOf("ColumnScope", "RowScope"),
        "alignHorizontally" to listOf("ColumnScope"),
        "alignVertically" to listOf("RowScope"),
        "align" to listOf("BoxScope"),
    )

/** Evaluates [block] and rewrites any `"ModifierOps"` entry via [withScopedModifierOps]. */
internal fun JsonObjectBuilder.putScopedModifierOps(block: JsonObjectBuilder.() -> Unit) {
    buildJsonObject(block).forEach { (key, value) ->
        put(
            key,
            if (key == "ModifierOps" && value is JsonObject) withScopedModifierOps(value)
            else value,
        )
    }
}

/**
 * Returns [modifierOps] with `x-requiresScope` attached to `weight`, `alignHorizontally`,
 * `alignVertically`, and `align` operation branches.
 */
internal fun withScopedModifierOps(modifierOps: JsonObject): JsonObject {
    val items = modifierOps["items"]?.jsonObject ?: return modifierOps
    val anyOf = items["anyOf"]?.jsonArray ?: return modifierOps
    val updatedAnyOf =
        JsonArray(
            anyOf.map { branch ->
                val obj = branch as? JsonObject ?: return@map branch
                val opType =
                    obj["properties"]
                        ?.jsonObject
                        ?.get("type")
                        ?.jsonObject
                        ?.get("const")
                        ?.jsonPrimitive
                        ?.content
                val scopes = opType?.let(MODIFIER_OP_REQUIRED_SCOPES::get) ?: return@map obj
                JsonObject(
                    obj + ("x-requiresScope" to JsonArray(scopes.sorted().map(::JsonPrimitive)))
                )
            }
        )
    return JsonObject(modifierOps + ("items" to JsonObject(items + ("anyOf" to updatedAnyOf))))
}
