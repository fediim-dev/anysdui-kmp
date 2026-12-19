package dev.fediim.anysdui.agent.edge

import dev.fediim.anysdui.agent.schema.StrictSchemaBuilder
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Builds compact, grammar-friendly Draft 2020-12 JSON Schemas for constrained on-device decoding
 * (such as LiteRT-LM `ResponseFormat.json`) where `ChildList` properties accept only arrays of
 * string component IDs and `Child` properties accept only single string component IDs.
 *
 * [Invariant] Emits at most 4 `$defs`, zero recursive `$ref` cycles, and `additionalProperties:
 * false` on every envelope and component object so inline component nesting inside `children` or
 * `child` is prevented by the grammar itself.
 *
 * reversible · confirm at the tag gate
 */
object OnDeviceConstrainedSchema {

    /**
     * Builds a constrained flat-surface JSON Schema scoped to [shortlist] within [catalog].
     *
     * @throws IllegalArgumentException when [shortlist] contains no known components from
     *   [catalog].
     *
     * reversible · confirm at the tag gate
     */
    fun buildFlatSurfaceSchema(
        catalog: RcCatalog,
        shortlist: Collection<String>,
        includeRefusal: Boolean = false,
        includeMetadata: Boolean = false,
    ): JsonObject {
        val selected = shortlist.map { it.trim() }.distinct().filter { it in catalog.components }
        require(selected.isNotEmpty()) {
            "OnDeviceConstrainedSchema requires at least one known component from catalog '${catalog.catalogId}'."
        }

        val childListKeys = LinkedHashSet<String>()
        val singleChildKeys = LinkedHashSet<String>()
        val otherKeys = LinkedHashSet<String>()
        val catalogDefs = catalog.definitions

        for (name in selected) {
            val schema = catalog.components.getValue(name)
            val props = collectDeclaredProperties(schema, catalogDefs)
            for ((propName, propSchema) in props) {
                if (propName == "id" || propName == "component") continue
                when (classifyChildRef(propSchema)) {
                    ChildPropKind.CHILD_LIST -> childListKeys += propName
                    ChildPropKind.CHILD_SINGLE -> singleChildKeys += propName
                    ChildPropKind.OTHER -> otherKeys += propName
                }
            }
        }
        // If a property name is ever mixed across components, keep it strictly typed if unambiguous
        val mixed = childListKeys intersect singleChildKeys
        childListKeys.removeAll(mixed)
        singleChildKeys.removeAll(mixed)
        otherKeys.removeAll(childListKeys)
        otherKeys.removeAll(singleChildKeys)
        otherKeys.addAll(mixed)

        val defs = LinkedHashMap<String, JsonObject>()
        defs["ComponentId"] = buildJsonObject {
            put("type", "string")
            put("minLength", 1)
        }
        defs["DataModelEntry"] = buildDataModelEntryDef()
        defs["DynamicValue"] = buildDynamicValueDef()
        defs["FlatComponent"] =
            buildFlatComponentDef(
                selected = selected,
                childListKeys = childListKeys,
                singleChildKeys = singleChildKeys,
                otherKeys = otherKeys,
            )

        val rootProps = LinkedHashMap<String, JsonElement>()
        rootProps["surfaceId"] = strSchema()
        rootProps["catalogId"] = strSchema()
        rootProps["components"] = arrayOf(refObj("FlatComponent"))
        rootProps["dataModelEntries"] = arrayOf(refObj("DataModelEntry"))
        if (includeMetadata) {
            rootProps["requirements"] = arrayOf(strSchema())
            rootProps["explanation"] = strSchema()
        }
        if (includeRefusal) {
            rootProps["refusal"] = strSchema()
        }

        return buildJsonObject {
            put("\$schema", "https://json-schema.org/draft/2020-12/schema")
            put("type", "object")
            put("additionalProperties", false)
            put("properties", JsonObject(rootProps))
            put("required", strArray(listOf("components")))
            put(StrictSchemaBuilder.DEFS, JsonObject(defs))
        }
    }

    private enum class ChildPropKind {
        CHILD_LIST,
        CHILD_SINGLE,
        OTHER,
    }

    private fun classifyChildRef(propSchema: JsonObject): ChildPropKind {
        val ref = (propSchema["\$ref"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (ref != null) {
            val tail = ref.substringAfterLast('/')
            if (tail == "ChildList") return ChildPropKind.CHILD_LIST
            if (tail == "Child" || tail == "ComponentId") return ChildPropKind.CHILD_SINGLE
        }
        return ChildPropKind.OTHER
    }

    private fun collectDeclaredProperties(
        schema: JsonObject,
        catalogDefs: JsonObject,
    ): Map<String, JsonObject> {
        val out = LinkedHashMap<String, JsonObject>()
        fun collectFrom(obj: JsonObject, depth: Int) {
            if (depth > 8) return
            val ref = (obj["\$ref"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (ref != null && ref.startsWith("#/\$defs/")) {
                val target = catalogDefs[ref.removePrefix("#/\$defs/")] as? JsonObject
                if (target != null) collectFrom(target, depth + 1)
            }
            (obj["properties"] as? JsonObject)?.forEach { (k, v) ->
                if (v is JsonObject) out[k] = v
            }
            (obj["allOf"] as? JsonArray)?.forEach { part ->
                if (part is JsonObject) collectFrom(part, depth + 1)
            }
        }
        collectFrom(schema, 0)
        return out
    }

    private fun buildFlatComponentDef(
        selected: List<String>,
        childListKeys: Set<String>,
        singleChildKeys: Set<String>,
        otherKeys: Set<String>,
    ): JsonObject {
        val props = LinkedHashMap<String, JsonElement>()
        props["id"] = refObj("ComponentId")
        props["component"] = buildJsonObject {
            put("type", "string")
            put("enum", strArray(selected))
        }
        for (key in childListKeys) {
            props[key] = arrayOf(refObj("ComponentId"))
        }
        for (key in singleChildKeys) {
            props[key] = refObj("ComponentId")
        }
        for (key in otherKeys) {
            props[key] = refObj("DynamicValue")
        }
        return buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            put("properties", JsonObject(props))
            put("required", strArray(listOf("id", "component")))
        }
    }

    private fun buildDynamicValueDef(): JsonObject = buildJsonObject {
        put(
            "anyOf",
            JsonArray(
                listOf(
                    buildJsonObject { put("type", "string") },
                    buildJsonObject { put("type", "number") },
                    buildJsonObject { put("type", "boolean") },
                    buildJsonObject {
                        put("type", "array")
                        put(
                            "items",
                            buildJsonObject {
                                put(
                                    "anyOf",
                                    JsonArray(
                                        listOf(
                                            buildJsonObject { put("type", "string") },
                                            buildJsonObject { put("type", "number") },
                                            buildJsonObject { put("type", "boolean") },
                                            buildJsonObject { put("type", "object") },
                                        )
                                    ),
                                )
                            },
                        )
                    },
                    buildJsonObject { put("type", "object") },
                )
            ),
        )
    }

    private fun buildDataModelEntryDef(): JsonObject = buildJsonObject {
        put("type", "object")
        put("additionalProperties", false)
        put(
            "properties",
            JsonObject(
                mapOf(
                    "path" to strSchema(),
                    "stringValue" to strSchema(),
                    "numberValue" to buildJsonObject { put("type", "number") },
                    "booleanValue" to buildJsonObject { put("type", "boolean") },
                    "stringListValue" to arrayOf(strSchema()),
                )
            ),
        )
        put("required", strArray(listOf("path")))
    }

    private fun strSchema(): JsonObject = buildJsonObject { put("type", "string") }

    private fun refObj(defName: String): JsonObject = buildJsonObject {
        put(StrictSchemaBuilder.REF, "#/${StrictSchemaBuilder.DEFS}/$defName")
    }

    private fun arrayOf(item: JsonObject): JsonObject = buildJsonObject {
        put("type", "array")
        put("items", item)
    }

    private fun strArray(items: List<String>): JsonArray = JsonArray(items.map(::JsonPrimitive))
}

/**
 * Converts a constrained flat-surface JSON payload (as specified by [OnDeviceConstrainedSchema])
 * into canonical A2UI v1.0 [A2uiMessage] envelopes.
 *
 * [Invariant] Pure KMP, non-throwing on missing optional fields; returns an empty list when
 * `components` is absent or empty (e.g., on an early streaming prefix or refusal payload).
 *
 * reversible · confirm at the tag gate
 */
object OnDeviceFlatPayloadAdapter {

    /**
     * Extracts the non-blank `refusal` string from [payload], or returns `null` when absent/blank.
     *
     * reversible · confirm at the tag gate
     */
    fun extractRefusal(payload: JsonObject): String? =
        (payload["refusal"] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    /**
     * Lowers a constrained flat-surface [payload] into A2UI v1.0 messages (`CreateSurface` for new
     * surfaces or `UpdateComponents` + `UpdateDataModel` when [isEdit] is `true`).
     *
     * reversible · confirm at the tag gate
     */
    fun toA2uiMessages(
        payload: JsonObject,
        defaultCatalogId: String,
        defaultSurfaceId: String = "main",
        isEdit: Boolean = false,
    ): List<A2uiMessage> {
        val rawComponents =
            (payload["components"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
        if (rawComponents.isEmpty()) return emptyList()

        val surfaceId =
            (payload["surfaceId"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.takeIf { it.isNotEmpty() } ?: defaultSurfaceId
        val catalogId =
            (payload["catalogId"] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.takeIf { it.isNotEmpty() } ?: defaultCatalogId

        val dataEntries = extractDataModelEntries(payload["dataModelEntries"] as? JsonArray)

        if (isEdit) {
            val out = ArrayList<A2uiMessage>(1 + dataEntries.size)
            out += UpdateComponents(surfaceId = surfaceId, components = rawComponents)
            for ((path, value) in dataEntries) {
                out += UpdateDataModel(surfaceId = surfaceId, path = path, value = value)
            }
            return out
        }

        val dataModel = buildNestedDataModel(dataEntries)
        return listOf(
            CreateSurface(
                surfaceId = surfaceId,
                catalogId = catalogId,
                components = rawComponents,
                dataModel = dataModel.takeIf { it.isNotEmpty() },
            )
        )
    }

    private fun extractDataModelEntries(array: JsonArray?): List<Pair<String, JsonElement>> {
        if (array == null) return emptyList()
        val out = ArrayList<Pair<String, JsonElement>>(array.size)
        for (elem in array) {
            val obj = elem as? JsonObject ?: continue
            val rawPath =
                (obj["path"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: continue
            if (rawPath.isEmpty()) continue
            val path = if (rawPath.startsWith("/")) rawPath else "/$rawPath"
            val value: JsonElement =
                obj["stringValue"]
                    ?: obj["numberValue"]
                    ?: obj["booleanValue"]
                    ?: obj["stringListValue"]
                    ?: continue
            out += path to value
        }
        return out
    }

    private fun buildNestedDataModel(entries: List<Pair<String, JsonElement>>): JsonObject {
        if (entries.isEmpty()) return JsonObject(emptyMap())
        val root = LinkedHashMap<String, Any>()
        for ((path, value) in entries) {
            val segments =
                path
                    .removePrefix("/")
                    .split('/')
                    .filter { it.isNotEmpty() }
                    .map {
                        it.replace("~1", "/").replace("~0", "~")
                    }
            if (segments.isEmpty()) continue
            var cursor: MutableMap<String, Any> = root
            for (i in 0 until segments.lastIndex) {
                val seg = segments[i]
                @Suppress("UNCHECKED_CAST")
                val next =
                    cursor.getOrPut(seg) { LinkedHashMap<String, Any>() }
                        as? MutableMap<String, Any>
                if (next == null) {
                    val fresh = LinkedHashMap<String, Any>()
                    cursor[seg] = fresh
                    cursor = fresh
                } else {
                    cursor = next
                }
            }
            cursor[segments.last()] = value
        }
        return toJsonObject(root)
    }

    @Suppress("UNCHECKED_CAST")
    private fun toJsonObject(map: Map<String, Any>): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(map.size)
        for ((k, v) in map) {
            out[k] =
                when (v) {
                    is JsonElement -> v
                    is Map<*, *> -> toJsonObject(v as Map<String, Any>)
                    else -> JsonPrimitive(v.toString())
                }
        }
        return JsonObject(out)
    }
}
