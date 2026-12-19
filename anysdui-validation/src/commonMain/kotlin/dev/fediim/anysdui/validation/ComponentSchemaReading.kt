package dev.fediim.anysdui.validation

import kotlinx.serialization.json.*

/**
 * The schema a property is checked against: its own object, plus the `type` and `x-twoWay` of the
 * root `$defs` leaf definition a local `#/$defs/<Name>` ref names (the basic catalog's `Weight`),
 * so a typed leaf keeps its weight check. Own keys win; any other ref keeps its own object.
 * [Invariant] At most [LEAF_KEYS_READ] keys are looked up and copied per property, and the leaf's
 * own key set is never walked, so a wide leaf an inline catalog sends multiplies neither load
 * memory nor load time.
 */
internal fun leafDefinitionSchema(
    propRef: String?,
    propObj: JsonObject,
    defs: JsonObject,
): JsonObject {
    val key = propRef?.takeIf { it.startsWith("#/\$defs/") }?.removePrefix("#/\$defs/")
    val leaf = key?.let { defs[it] } as? JsonObject
    if (leaf == null || key in NON_LEAF_DEFS || NON_LEAF_KEYWORDS.any { it in leaf }) {
        return propObj
    }
    return JsonObject(
        LEAF_KEYS_READ.mapNotNull { key -> leaf[key]?.let { key to it } }.toMap() + propObj
    )
}

/** The leaf keywords the tree validation reads from a property schema. */
private val LEAF_KEYS_READ = setOf("type", "x-twoWay")

private val NON_LEAF_DEFS = setOf("anyComponent", "anyFunction")
private val NON_LEAF_KEYWORDS = setOf("\$ref", "properties", "items", "allOf", "oneOf", "anyOf")

/** The bare envelope keys a component can declare as its own (the one fixed key set). */
private val OWN_ENVELOPE_KEYS = listOf("catalogId", "metadata", "accessibility", "checks")

/**
 * The bare envelope keys [obj] declares as properties of its own: in its `properties`, in each
 * `allOf` item, and in each `oneOf`/`anyOf` branch of those (A2UI v1.0 transition rules). A bare
 * `catalogId` or `metadata` beside an `id` in the same block with the standard shape (a string
 * `catalogId`; a `metadata` whose only property is `extensions`) is the ComponentCommon mixin, not
 * own. A key found only in a branch also joins [properties] as a definition.
 *
 * [Invariant] Only [OWN_ENVELOPE_KEYS] are looked up in each block; no block's key set is walked or
 * copied, so the work per block is constant whatever the block's width. The blocks read are the
 * structural ones (items, branches), bounded by [MAX_JSON_DEPTH].
 */
internal fun fillOwnEnvelopeKeys(
    obj: JsonObject,
    properties: MutableMap<String, CatalogValidator.PropertyDefinition>,
    defs: JsonObject,
): Set<String> {
    val own = mutableSetOf<String>()

    fun readBlock(block: JsonObject, fromBranch: Boolean) {
        val props = block["properties"] as? JsonObject ?: return
        for (key in OWN_ENVELOPE_KEYS) {
            val schema = props[key] as? JsonObject ?: continue
            val hasId = "id" in props
            val standard =
                hasId &&
                    when (key) {
                        "catalogId" -> (schema["type"] as? JsonPrimitive)?.contentOrNull == "string"
                        "metadata" -> {
                            val inner = schema["properties"] as? JsonObject
                            inner != null && inner.size == 1 && "extensions" in inner
                        }
                        else -> false
                    }
            if (standard) continue
            own.add(key)
            if (fromBranch && key !in properties) {
                val ref = (schema["\$ref"] as? JsonPrimitive)?.contentOrNull
                properties[key] =
                    CatalogValidator.PropertyDefinition(
                        key,
                        ref,
                        null,
                        leafDefinitionSchema(ref, schema, defs),
                    )
            }
        }
    }

    fun readCombiners(schema: JsonObject) {
        for (combiner in listOf("oneOf", "anyOf")) {
            for (branch in (schema[combiner] as? JsonArray).orEmpty()) {
                (branch as? JsonObject)?.let { readBlock(it, fromBranch = true) }
            }
        }
    }

    fun readSchema(schema: JsonObject, level: Int) {
        readBlock(schema, fromBranch = false)
        readCombiners(schema)
        if (level >= MAX_JSON_DEPTH) return
        for (item in (schema["allOf"] as? JsonArray).orEmpty()) {
            (item as? JsonObject)?.let { readSchema(it, level + 1) }
        }
    }

    readSchema(obj, 0)
    return own
}

/** The first primitive under a `$ref` key anywhere in [root] longer than [maxRefChars]. */
internal fun longRefIn(root: JsonElement, maxRefChars: Int): String? {
    val pending = ArrayDeque<JsonElement>()
    pending.addLast(root)
    while (pending.isNotEmpty()) {
        when (val node = pending.removeLast()) {
            is JsonObject ->
                for ((key, child) in node) {
                    if (key == "\$ref" && child is JsonPrimitive) {
                        if (child.content.length > maxRefChars) return child.content
                    } else pending.addLast(child)
                }
            is JsonArray -> node.forEach { pending.addLast(it) }
            else -> Unit
        }
    }
    return null
}

internal val COMPONENT_COMMON_SCHEMA: JsonObject by lazy {
    buildJsonObject {
        put("type", "object")
        put(
            "properties",
            buildJsonObject {
                put(
                    "id",
                    buildJsonObject {
                        put(
                            "\$ref",
                            "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/ComponentId",
                        )
                    },
                )
                put(
                    "@accessibility",
                    buildJsonObject {
                        put(
                            "\$ref",
                            "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/AccessibilityAttributes",
                        )
                    },
                )
            },
        )
        put("required", buildJsonArray { add("id") })
    }
}
