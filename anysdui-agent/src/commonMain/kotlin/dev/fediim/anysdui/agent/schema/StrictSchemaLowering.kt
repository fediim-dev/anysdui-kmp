package dev.fediim.anysdui.agent.schema

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeDefinition
import dev.fediim.anysdui.agent.composite.CompositeProperty
import dev.fediim.anysdui.agent.composite.CompositePropertyType
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.sanitizeForPrompt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

internal class StrictSchemaLowering(
    private val profileComponents: JsonObject,
    private val profileDefs: JsonObject,
    private val profileFunctions: JsonObject,
    private val selectedComponents: List<String>,
    private val selectedComposites: List<String>,
    private val composites: CompositeRegistry,
    private val maxTreeDepth: Int,
    private val mode: StructureSchemaMode,
    private val limits: AgentLimits,
) {
    private val defs = LinkedHashMap<String, JsonObject>()
    private val pendingDefs = ArrayDeque<String>()
    private val enqueuedDefs = HashSet<String>()
    private val pendingFuncs = ArrayDeque<String>()
    private val enqueuedFuncs = HashSet<String>()
    private val sanitizer =
        StrictSchemaSanitizer(
            limits = limits,
            onEnqueueDef = { name -> if (enqueuedDefs.add(name)) pendingDefs.addLast(name) },
            onEnqueueFunc = { fn -> if (enqueuedFuncs.add(fn)) pendingFuncs.addLast(fn) },
        )

    fun build(): JsonObject {
        emitCoreDefs()
        val compHasSlot = selectedComponents.associateWith {
            sanitizer.hasSlotReference(profileComponents[it]!!.jsonObject)
        }
        val compositeHasSlot = selectedComposites.associateWith { name ->
            composites.definitions.getValue(name).properties.values.any { it.type.isSlotType }
        }

        for (name in selectedComponents) {
            val raw = profileComponents[name]!!.jsonObject
            if (compHasSlot.getValue(name)) {
                for (d in 0..maxTreeDepth) defs["Comp_${name}_d$d"] = lowerComponent(name, raw, d)
            } else {
                defs["Comp_$name"] = lowerComponent(name, raw, null)
            }
        }

        for (name in selectedComposites) {
            val def = composites.definitions.getValue(name)
            val valueProps = def.properties.values.filter { it.type.isValueType }
            if (valueProps.isNotEmpty()) {
                defs["CompositeProps_$name"] = lowerCompositeProps(valueProps)
            }
            if (compositeHasSlot.getValue(name)) {
                for (d in 0..maxTreeDepth) {
                    defs["Composite_${name}_d$d"] = lowerComposite(def, d, valueProps.isNotEmpty())
                }
            } else {
                defs["Composite_$name"] = lowerComposite(def, null, valueProps.isNotEmpty())
            }
        }

        for (d in 0..maxTreeDepth) {
            defs["Child_d$d"] = childDef(d)
            defs["ChildList_d$d"] = childListDef(d)
            defs["StructureNode_d$d"] = structureNodeDef(d, compHasSlot, compositeHasSlot)
        }

        drainPendingDefinitions()
        sanitizer.assertAcyclicDefs(defs)

        val topProps = LinkedHashMap<String, JsonElement>()
        val required = ArrayList<String>()
        topProps["surfaceId"] = strSchema()
        if (mode == StructureSchemaMode.CREATE_SURFACE) {
            topProps["catalogId"] = strSchema()
            topProps["root"] = refObj("StructureNode_d0")
            required += "root"
        } else {
            topProps["upsert"] = arrayOf(refObj("StructureNode_d0"))
            topProps["deleteIds"] = arrayOf(refObj("ComponentId"))
            required += "upsert"
        }
        topProps["dataModelEntries"] = arrayOf(refObj("DataModelEntry"))

        return buildJsonObject {
            put("\$schema", StrictSchemaBuilder.SCHEMA_DRAFT_2020_12)
            put("type", "object")
            put("additionalProperties", false)
            put("properties", JsonObject(topProps))
            put("required", strArray(required))
            put(StrictSchemaBuilder.DEFS, JsonObject(defs))
        }
    }

    private fun emitCoreDefs() {
        val rawCompId = profileDefs["ComponentId"] as? JsonObject
        defs["ComponentId"] =
            if (rawCompId != null) sanitizer.stripAndLowerSchema(rawCompId, null, isOwnId = true)
            else strSchema()
        enqueuedDefs += "ComponentId"

        defs["IrBind"] = strSchema("Data model JSON Pointer path bound to this component.")
        defs["IrRole"] = strSchema("Semantic UI role override.")
        defs["IrEventContextEntry"] =
            closedObj(
                mapOf(
                    "key" to strSchema(),
                    "path" to strSchema(),
                    "stringValue" to strSchema(),
                    "numberValue" to numSchema(),
                    "booleanValue" to boolSchema(),
                ),
                listOf("key"),
            )
        defs["IrEvent"] = buildJsonObject {
            put(
                "anyOf",
                JsonArray(
                    listOf(
                        strSchema(),
                        closedObj(
                            mapOf(
                                "name" to strSchema(),
                                "contextEntries" to arrayOf(refObj("IrEventContextEntry")),
                            ),
                            listOf("name"),
                        ),
                    )
                ),
            )
        }
        defs["DataModelEntry"] =
            closedObj(
                mapOf(
                    "path" to strSchema(),
                    "stringValue" to strSchema(),
                    "numberValue" to numSchema(),
                    "booleanValue" to boolSchema(),
                    "stringListValue" to arrayOf(strSchema()),
                ),
                listOf("path"),
            )
    }

    private fun childDef(depth: Int): JsonObject =
        when {
            depth >= maxTreeDepth -> refObj("ComponentId")
            mode == StructureSchemaMode.EDIT_PATCH ->
                buildJsonObject {
                    put(
                        "anyOf",
                        JsonArray(
                            listOf(refObj("StructureNode_d${depth + 1}"), refObj("ComponentId"))
                        ),
                    )
                }
            else -> refObj("StructureNode_d${depth + 1}")
        }

    private fun childListDef(depth: Int): JsonObject = buildJsonObject {
        put(
            "anyOf",
            JsonArray(
                listOf(
                    arrayOf(refObj("Child_d$depth")),
                    closedObj(
                        mapOf("componentId" to refObj("Child_d$depth"), "path" to strSchema()),
                        listOf("componentId", "path"),
                    ),
                )
            ),
        )
    }

    private fun structureNodeDef(
        depth: Int,
        compHasSlot: Map<String, Boolean>,
        compositeHasSlot: Map<String, Boolean>,
    ): JsonObject {
        val branches = ArrayList<JsonObject>(selectedComponents.size + selectedComposites.size)
        for (name in selectedComponents) {
            branches +=
                refObj(if (compHasSlot.getValue(name)) "Comp_${name}_d$depth" else "Comp_$name")
        }
        for (name in selectedComposites) {
            branches +=
                refObj(
                    if (compositeHasSlot.getValue(name)) "Composite_${name}_d$depth"
                    else "Composite_$name"
                )
        }
        return buildJsonObject { put("anyOf", JsonArray(branches)) }
    }

    private fun lowerComponent(name: String, raw: JsonObject, depth: Int?): JsonObject {
        val rawProps = raw["properties"] as? JsonObject ?: JsonObject(emptyMap())
        val rawReq = (raw["required"] as? JsonArray).orEmpty().mapNotNull(::stringOf).toSet()

        val props = LinkedHashMap<String, JsonElement>()
        for ((propName, propEl) in rawProps) {
            val propObj = propEl as? JsonObject ?: continue
            if (sanitizer.isUnclosableOpenObject(propObj)) {
                require(propName !in rawReq) {
                    "Required property '$propName' on '$name' is an open object"
                }
                continue
            }
            props[propName] =
                sanitizer.stripAndLowerSchema(propObj, depth, isOwnId = propName == "id")
        }
        if ("id" !in props) props["id"] = refObj("ComponentId")
        if ("@accessibility" !in props && "AccessibilityAttributes" in profileDefs) {
            if (enqueuedDefs.add("AccessibilityAttributes")) {
                pendingDefs.addLast("AccessibilityAttributes")
            }
            props["@accessibility"] = refObj("AccessibilityAttributes")
        }
        props["component"] = buildJsonObject { put("const", name) }
        props["\$bind"] = refObj("IrBind")
        props["\$event"] = refObj("IrEvent")
        props["\$role"] = refObj("IrRole")

        val required = LinkedHashSet<String>()
        for (req in rawReq) {
            if (req == "id" || isRelaxedForDirective(req, rawProps[req] as? JsonObject)) continue
            if (req in props) required += req
        }
        required += "component"

        return closedObj(props, required.toList(), stringOf(raw["description"]))
    }

    private fun lowerCompositeProps(valueProps: List<CompositeProperty>): JsonObject {
        val props = LinkedHashMap<String, JsonElement>()
        val required = ArrayList<String>()
        for (prop in valueProps) {
            props[prop.name] = compositePropSchema(prop)
            if (prop.default == null) required += prop.name
        }
        return closedObj(props, required)
    }

    private fun compositePropSchema(prop: CompositeProperty): JsonObject =
        when (prop.type) {
            CompositePropertyType.TEXT,
            CompositePropertyType.DATA_PATH -> strSchema()
            CompositePropertyType.BOOLEAN -> boolSchema()
            CompositePropertyType.NUMBER -> numSchema()
            CompositePropertyType.VARIANT ->
                buildJsonObject {
                    put("type", "string")
                    val opts = prop.variantOptions.orEmpty()
                    if (opts.isNotEmpty()) put("enum", strArray(opts))
                }
            CompositePropertyType.ACTION -> refObj("IrEvent")
            CompositePropertyType.INSTANCE_SWAP,
            CompositePropertyType.SLOT -> error("Slot property in valueProps: ${prop.name}")
        }

    private fun lowerComposite(
        def: CompositeDefinition,
        depth: Int?,
        hasProps: Boolean,
    ): JsonObject {
        val props = LinkedHashMap<String, JsonElement>()
        val required = ArrayList<String>()
        props["\$composite"] = buildJsonObject { put("const", def.name) }
        props["id"] = refObj("ComponentId")
        required += "\$composite"

        if (hasProps) {
            props["props"] = refObj("CompositeProps_${def.name}")
            if (def.properties.values.any { it.type.isValueType && it.default == null }) {
                required += "props"
            }
        }
        val slotProps = def.properties.values.filter { it.type.isSlotType }
        if (slotProps.isNotEmpty() && depth != null) {
            val slotMap = LinkedHashMap<String, JsonElement>()
            val slotReq = ArrayList<String>()
            for (slot in slotProps) {
                slotMap[slot.name] = buildJsonObject {
                    put("type", "array")
                    put("items", refObj("Child_d$depth"))
                    if (slot.type == CompositePropertyType.INSTANCE_SWAP) {
                        put("minItems", 1)
                        slotReq += slot.name
                    }
                }
            }
            props["slots"] = closedObj(slotMap, slotReq)
            if (slotReq.isNotEmpty()) required += "slots"
        }
        return closedObj(props, required, def.description)
    }

    private fun drainPendingDefinitions() {
        while (pendingDefs.isNotEmpty() || pendingFuncs.isNotEmpty()) {
            while (pendingDefs.isNotEmpty()) {
                val name = pendingDefs.removeFirst()
                if (name in defs) continue
                val raw =
                    profileDefs[name] as? JsonObject
                        ?: throw IllegalArgumentException(
                            "Missing \$defs entry '${sanitizeForPrompt(name, limits.maxEchoedValueChars)}'"
                        )
                defs[name] = sanitizer.stripAndLowerSchema(raw, null, isOwnId = false)
            }
            while (pendingFuncs.isNotEmpty()) {
                val fn = pendingFuncs.removeFirst()
                val key = "Func_$fn"
                if (key in defs) continue
                val raw =
                    profileFunctions[fn] as? JsonObject
                        ?: throw IllegalArgumentException(
                            "Missing function '${sanitizeForPrompt(fn, limits.maxEchoedValueChars)}'"
                        )
                defs[key] = sanitizer.stripAndLowerSchema(raw, null, isOwnId = false)
            }
        }
    }

    private fun isRelaxedForDirective(propName: String, propSchema: JsonObject?): Boolean {
        if (propName in BINDABLE_REQUIRED_NAMES || propName in ACTION_REQUIRED_NAMES) return true
        return (propSchema?.get(StrictSchemaBuilder.REF) as? JsonPrimitive)?.content ==
            "#/\$defs/Action"
    }

    private fun refObj(defName: String) = buildJsonObject {
        put(StrictSchemaBuilder.REF, "#/\$defs/$defName")
    }

    private fun strSchema(desc: String? = null) = buildJsonObject {
        put("type", "string")
        desc?.let { put("description", it) }
    }

    private fun numSchema() = buildJsonObject { put("type", "number") }

    private fun boolSchema() = buildJsonObject { put("type", "boolean") }

    private fun arrayOf(item: JsonObject) = buildJsonObject {
        put("type", "array")
        put("items", item)
    }

    private fun strArray(items: List<String>) = JsonArray(items.map(::JsonPrimitive))

    private fun closedObj(
        props: Map<String, JsonElement>,
        req: List<String> = emptyList(),
        desc: String? = null,
    ) = buildJsonObject {
        desc?.let { put("description", it) }
        put("type", "object")
        put("additionalProperties", false)
        put("properties", JsonObject(props))
        if (req.isNotEmpty()) put("required", strArray(req))
    }

    private fun stringOf(element: JsonElement?) =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content

    companion object {
        private val BINDABLE_REQUIRED_NAMES = setOf("value", "values", "checked", "selected")
        private val ACTION_REQUIRED_NAMES = setOf("action", "onClick")
    }
}
