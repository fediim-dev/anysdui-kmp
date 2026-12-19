package dev.fediim.anysdui.agent.schema

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Emits a Gemini-safe flat-component array JSON Schema (`components`, `dataModelEntries`,
 * `requirements`, `explanation`) with at most 4 `$defs` (`<= 10`) and zero recursive `$ref` cycles.
 */
internal class ShallowFlatSchemaLowering(
    private val profileComponents: JsonObject,
    private val selectedComponents: List<String>,
    private val selectedComposites: List<String>,
) {
    fun build(): JsonObject {
        val defs = LinkedHashMap<String, JsonObject>()
        defs["ComponentId"] = buildJsonObject {
            put("type", "string")
            put("minLength", 1)
        }
        defs["DynamicValue"] = buildDynamicValueDef()
        defs["DataModelEntry"] = buildDataModelEntryDef()
        defs["FlatComponent"] = buildFlatComponentDef()

        val topProps = LinkedHashMap<String, JsonElement>()
        topProps["surfaceId"] = strSchema()
        topProps["catalogId"] = strSchema()
        topProps["components"] = arrayOf(refObj("FlatComponent"))
        topProps["dataModelEntries"] = arrayOf(refObj("DataModelEntry"))
        topProps["requirements"] = arrayOf(strSchema())
        topProps["explanation"] = strSchema()

        return buildJsonObject {
            put("\$schema", StrictSchemaBuilder.SCHEMA_DRAFT_2020_12)
            put("type", "object")
            put("additionalProperties", false)
            put("properties", JsonObject(topProps))
            put("required", strArray(listOf("components")))
            put(StrictSchemaBuilder.DEFS, JsonObject(defs))
        }
    }

    private fun buildFlatComponentDef(): JsonObject {
        val props = LinkedHashMap<String, JsonElement>()
        props["id"] = refObj("ComponentId")

        val hasComponents = selectedComponents.isNotEmpty()
        val hasComposites = selectedComposites.isNotEmpty()

        if (hasComponents) {
            props["component"] = buildJsonObject {
                put("type", "string")
                put("enum", strArray(selectedComponents))
            }
            val unionKeys = LinkedHashSet<String>()
            for (name in selectedComponents) {
                val raw = profileComponents[name] as? JsonObject ?: continue
                collectDeclaredPropertyKeys(raw, unionKeys)
            }
            unionKeys.remove("id")
            unionKeys.remove("component")
            for (key in unionKeys) {
                props[key] = refObj("DynamicValue")
            }
            if ("modifier" !in props) {
                props["modifier"] = arrayOf(buildJsonObject { put("type", "object") })
            }
            if ("weight" !in props) {
                props["weight"] = buildJsonObject { put("type", "number") }
            }
            if ("@accessibility" !in props) {
                props["@accessibility"] = buildJsonObject { put("type", "object") }
            }
        }

        if (hasComposites) {
            props["\$composite"] = buildJsonObject {
                put("type", "string")
                put("enum", strArray(selectedComposites))
            }
            props["props"] = buildJsonObject { put("type", "object") }
            props["slots"] = buildJsonObject { put("type", "object") }
        }

        val required =
            when {
                hasComponents && !hasComposites -> listOf("id", "component")
                !hasComponents && hasComposites -> listOf("id", "\$composite")
                else -> listOf("id")
            }

        return buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            put("properties", JsonObject(props))
            put("required", strArray(required))
        }
    }

    private fun collectDeclaredPropertyKeys(schema: JsonObject, out: MutableSet<String>) {
        (schema["properties"] as? JsonObject)?.keys?.forEach { out.add(it) }
        val allOf = schema["allOf"] as? JsonArray ?: return
        for (part in allOf) {
            val obj = part as? JsonObject ?: continue
            (obj["properties"] as? JsonObject)?.keys?.forEach { out.add(it) }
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
