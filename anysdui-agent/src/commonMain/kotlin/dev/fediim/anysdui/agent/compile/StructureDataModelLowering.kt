package dev.fediim.anysdui.agent.compile

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.ontology.FormInputBinding
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.protocol.UpdateDataModel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class LoweredDataResult(
    val components: List<JsonObject>,
    val finalDataModel: JsonObject,
    val dataUpdates: List<UpdateDataModel>,
)

internal class StructureDataModelLowering(
    private val index: CatalogSchemaIndex,
    private val limits: AgentLimits,
    private val surfaceId: String,
    private val surfaceCatalogId: String?,
) {
    fun lower(
        input: JsonObject,
        walkedComponents: List<JsonObject>,
        baseComponents: Map<String, JsonObject>,
        baseDataModel: JsonObject,
        deleteIds: Set<String>,
        isCreateMode: Boolean,
    ): LoweredDataResult {
        val autoWireIds = LinkedHashSet<String>()
        val lowered = ArrayList<JsonObject>(walkedComponents.size)
        for (i in walkedComponents.indices) {
            lowered += lowerDirectives(walkedComponents[i], "/components/$i", autoWireIds)
        }

        val mergedMap = LinkedHashMap<String, JsonObject>(baseComponents.size + lowered.size)
        for ((id, comp) in baseComponents) {
            if (id !in deleteIds) mergedMap[id] = comp
        }
        for (comp in lowered) {
            val id = stringOf(comp["id"]) ?: continue
            mergedMap[id] = comp
        }

        if (autoWireIds.isNotEmpty()) {
            for (i in lowered.indices) {
                val comp = lowered[i]
                val id = stringOf(comp["id"]) ?: continue
                if (id in autoWireIds) {
                    val wired = autoWireAction(comp, id, mergedMap)
                    lowered[i] = wired
                    mergedMap[id] = wired
                }
            }
        }

        val weightTargetIds = LinkedHashSet<String>()
        for (parent in mergedMap.values) {
            val parentName = stringOf(parent["component"]) ?: continue
            val parentCatalog = index.resolveComponentCatalog(parent, parentName, surfaceCatalogId)
            weightTargetIds.addAll(
                index.reasoner.rowFlexibleChildIds(parent, mergedMap, parentCatalog)
            )
        }
        if (weightTargetIds.isNotEmpty()) {
            for (i in lowered.indices) {
                val child = lowered[i]
                val id = stringOf(child["id"]) ?: continue
                if (id !in weightTargetIds) continue
                val weighted = applyFlexibleRowWeight(child) ?: continue
                lowered[i] = weighted
                mergedMap[id] = weighted
            }
        }

        val boundTypes = collectBoundValueTypes(lowered)
        val patchState = extractPatchData(input, baseDataModel, boundTypes, isCreateMode)
        val dataUpdates =
            if (isCreateMode) {
                listOf(UpdateDataModel(surfaceId, UpdateDataModel.ROOT_PATH, patchState.merged))
            } else {
                patchState.pointerUpdates.map { (ptr, value) ->
                    UpdateDataModel(surfaceId, ptr, value)
                }
            }
        return LoweredDataResult(lowered, patchState.merged, dataUpdates)
    }

    private fun applyFlexibleRowWeight(child: JsonObject): JsonObject? {
        val childName = stringOf(child["component"]) ?: return null
        val childCatalog = index.resolveComponentCatalog(child, childName, surfaceCatalogId)
        return when (index.weightApplicationTarget(childCatalog, childName)) {
            CatalogSchemaIndex.WeightTarget.TOP_LEVEL_PROP -> {
                if ("weight" in child) return null
                JsonObject(child + ("weight" to JsonPrimitive(1)))
            }
            CatalogSchemaIndex.WeightTarget.MODIFIER_OP -> {
                val existingMods = child["modifier"] as? JsonArray
                val hasModWeight =
                    existingMods?.any {
                        (it as? JsonObject)?.let { o -> stringOf(o["type"]) == "weight" } == true
                    } == true
                if (hasModWeight) return null
                val weightOp =
                    JsonObject(
                        mapOf("type" to JsonPrimitive("weight"), "weight" to JsonPrimitive(1))
                    )
                val newMods = JsonArray(existingMods?.toList().orEmpty() + weightOp)
                JsonObject(child + ("modifier" to newMods))
            }
            CatalogSchemaIndex.WeightTarget.NONE -> null
        }
    }

    private fun lowerDirectives(
        comp: JsonObject,
        pointer: String,
        autoWireIds: MutableSet<String>,
    ): JsonObject {
        val compName = stringOf(comp["component"])
        val compCatalog = index.resolveComponentCatalog(comp, compName, surfaceCatalogId)
        val hasBind = "\$bind" in comp
        val hasEvent = "\$event" in comp
        if (!hasBind && !hasEvent) return comp

        val out = LinkedHashMap<String, JsonElement>(comp.size)
        for ((k, v) in comp) {
            if (k != "\$bind" && k != "\$event") out[k] = v
        }
        if (hasBind) {
            val bindEl = comp.getValue("\$bind")
            val path =
                stringOf(bindEl)?.takeIf { it.isNotEmpty() }
                    ?: compileError(
                        "$pointer/\$bind",
                        "\$bind must be a non-empty pointer string",
                        limits,
                    )
            val valueProp =
                if (compName != null) index.valuePropertyOf(compCatalog, compName) else "value"
            if (valueProp !in out) {
                out[valueProp] = JsonObject(mapOf("@path" to JsonPrimitive(path)))
            }
        }
        if (hasEvent) {
            val eventEl = comp.getValue("\$event")
            val actionProp =
                if (compName != null) index.actionPropertyOf(compCatalog, compName) else "action"
            val (actionObj, explicitContext) = lowerEventDirective(eventEl, "$pointer/\$event")
            if (actionProp !in out) {
                out[actionProp] = actionObj
                if (!explicitContext) {
                    stringOf(comp["id"])?.let { autoWireIds += it }
                }
            }
        }
        return JsonObject(out)
    }

    private fun lowerEventDirective(
        eventEl: JsonElement,
        pointer: String,
    ): Pair<JsonObject, Boolean> {
        if (eventEl is JsonPrimitive && eventEl.isString) {
            val name = eventEl.content
            if (name.isBlank()) {
                compileError(pointer, "\$event name must not be blank", limits)
            }
            return JsonObject(mapOf("event" to JsonObject(mapOf("name" to eventEl)))) to false
        }
        if (eventEl !is JsonObject) {
            compileError(pointer, "\$event must be a string or an event object", limits)
        }
        val name =
            stringOf(eventEl["name"])?.takeIf { it.isNotBlank() }
                ?: compileError(
                    "$pointer/name",
                    "\$event object requires a non-blank name",
                    limits,
                    ModelErrorKind.MISSING_REQUIRED,
                )
        val eventMap = LinkedHashMap<String, JsonElement>()
        eventMap["name"] = JsonPrimitive(name)
        val rawContext = eventEl["context"]
        if (rawContext != null && rawContext !is JsonNull && rawContext !is JsonObject) {
            compileError("$pointer/context", "\$event.context must be a JSON object", limits)
        }
        val ctx = lowerEventContext(eventEl)
        if (ctx != null) eventMap["context"] = ctx
        eventEl["userMessage"]?.let { eventMap["userMessage"] = it }
        return JsonObject(mapOf("event" to JsonObject(eventMap))) to (ctx != null)
    }

    private fun autoWireAction(
        comp: JsonObject,
        compId: String,
        mergedMap: Map<String, JsonObject>,
    ): JsonObject {
        val compName = stringOf(comp["component"]) ?: return comp
        val compCatalog = index.resolveComponentCatalog(comp, compName, surfaceCatalogId)
        if (index.reasoner.ontologyOf(compName, compCatalog).role != "action") return comp
        val bindings = index.reasoner.enclosingFormInputs(mergedMap, compId, surfaceCatalogId)
        if (bindings.isEmpty()) return comp

        val actionProp = index.actionPropertyOf(compCatalog, compName)
        val actionObj = comp[actionProp] as? JsonObject ?: return comp
        val eventObj = actionObj["event"] as? JsonObject ?: return comp
        if ("context" in eventObj) return comp

        val ctxMap = buildAutoWireContext(bindings)
        val newEvent = LinkedHashMap<String, JsonElement>(eventObj.size + 1)
        for ((k, v) in eventObj) newEvent[k] = v
        newEvent["context"] = ctxMap
        val newAction = LinkedHashMap<String, JsonElement>(actionObj.size)
        for ((k, v) in actionObj) newAction[k] = if (k == "event") JsonObject(newEvent) else v
        val newComp = LinkedHashMap<String, JsonElement>(comp.size)
        for ((k, v) in comp) newComp[k] = if (k == actionProp) JsonObject(newAction) else v
        return JsonObject(newComp)
    }

    private fun buildAutoWireContext(bindings: List<FormInputBinding>): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(bindings.size)
        for (binding in bindings) {
            val seg =
                binding.path.substringAfterLast('/').replace("~1", "/").replace("~0", "~").takeIf {
                    it.isNotBlank() && it !in out
                } ?: binding.componentId
            val key = if (seg in out) "${binding.componentId}_${out.size}" else seg
            out[key] = JsonObject(mapOf("@path" to JsonPrimitive(binding.path)))
        }
        return JsonObject(out)
    }

    private fun collectBoundValueTypes(components: List<JsonObject>): Map<String, String> {
        val types = LinkedHashMap<String, String>()
        for (comp in components) {
            val compName = stringOf(comp["component"]) ?: continue
            val compCatalog = index.resolveComponentCatalog(comp, compName, surfaceCatalogId)
            val valueType = index.reasoner.ontologyOf(compName, compCatalog).valueType ?: continue
            val valueProp = index.valuePropertyOf(compCatalog, compName)
            val path = stringOf((comp[valueProp] as? JsonObject)?.get("@path")) ?: continue
            if (path.startsWith("/") && path !in types) {
                types[path] = valueType
            }
        }
        return types
    }

    private class PatchDataState(
        val merged: JsonObject,
        val pointerUpdates: List<Pair<String, JsonElement>>,
    )

    private fun extractPatchData(
        input: JsonObject,
        baseDataModel: JsonObject,
        boundTypes: Map<String, String>,
        isCreateMode: Boolean,
    ): PatchDataState {
        val rootMutable = toMutableMap(baseDataModel)
        val explicitUpdates = LinkedHashMap<String, JsonElement>()

        val rawDataModel = input["dataModel"]
        if (rawDataModel != null && rawDataModel !is JsonNull) {
            val dmObj =
                rawDataModel as? JsonObject
                    ?: compileError("/dataModel", "dataModel must be a JSON object", limits)
            if (isCreateMode) {
                mergeObjectInto(rootMutable, dmObj)
            } else {
                for ((ptr, leafVal) in flattenLeafPointers(dmObj)) {
                    setAtPointer(rootMutable, ptr, leafVal, "/dataModel")
                    explicitUpdates[ptr] = leafVal
                }
            }
        }

        val rawEntries = input["dataModelEntries"]
        if (rawEntries != null && rawEntries !is JsonNull) {
            val arr =
                rawEntries as? JsonArray
                    ?: compileError(
                        "/dataModelEntries",
                        "dataModelEntries must be an array",
                        limits,
                    )
            for (i in arr.indices) {
                val entry =
                    arr[i] as? JsonObject
                        ?: compileError(
                            "/dataModelEntries/$i",
                            "entry must be a JSON object",
                            limits,
                        )
                val ptr =
                    stringOf(entry["path"])
                        ?: compileError(
                            "/dataModelEntries/$i/path",
                            "entry requires path",
                            limits,
                            ModelErrorKind.MISSING_REQUIRED,
                        )
                val value = entryValue(entry, "/dataModelEntries/$i")
                setAtPointer(rootMutable, ptr, value, "/dataModelEntries/$i")
                explicitUpdates[ptr] = value
            }
        }

        for ((path, valueType) in boundTypes) {
            val existing = getAtPointer(rootMutable, path)
            if (existing == null) {
                val defaultVal = defaultValueFor(valueType) ?: continue
                setAtPointer(rootMutable, path, defaultVal, "/dataModel")
                explicitUpdates[path] = defaultVal
            } else {
                val coerced = coerceValue(existing, valueType)
                if (coerced !== existing) {
                    setAtPointer(rootMutable, path, coerced, "/dataModel")
                    if (!isCreateMode) {
                        explicitUpdates[path] = coerced
                    }
                }
            }
        }

        return PatchDataState(
            freezeMap(rootMutable),
            explicitUpdates.entries.map { it.key to it.value },
        )
    }

    private fun entryValue(entry: JsonObject, pointer: String): JsonElement =
        entry["stringValue"]
            ?: entry["numberValue"]
            ?: entry["booleanValue"]
            ?: entry["stringListValue"]
            ?: compileError(
                pointer,
                "dataModelEntry requires stringValue, numberValue, booleanValue, or stringListValue",
                limits,
            )

    private fun setAtPointer(
        root: LinkedHashMap<String, Any?>,
        pointer: String,
        value: JsonElement,
        errPtr: String,
    ) {
        if (!isValidPointer(pointer)) {
            val safePtr = sanitizeEchoed(pointer, limits.maxEchoedValueChars)
            compileError(errPtr, "invalid JSON Pointer '$safePtr'", limits)
        }
        if (pointer == "/") {
            if (value is JsonObject) {
                root.clear()
                mergeObjectInto(root, value)
            }
            return
        }
        val segments = pointer.removePrefix("/").split('/').map(::unescapePointer)
        if (segments.size > limits.maxJsonDepth) {
            compileError(
                errPtr,
                "dataModel path depth exceeds maxJsonDepth (${limits.maxJsonDepth})",
                limits,
            )
        }
        var current = root
        for (i in 0 until segments.lastIndex) {
            val seg = segments[i]
            val next = current[seg]
            @Suppress("UNCHECKED_CAST")
            current =
                if (next is LinkedHashMap<*, *>) {
                    next as LinkedHashMap<String, Any?>
                } else {
                    LinkedHashMap<String, Any?>().also { current[seg] = it }
                }
        }
        current[segments.last()] = freezeOrKeepMutable(value)
    }

    private fun getAtPointer(root: LinkedHashMap<String, Any?>, pointer: String): JsonElement? {
        if (pointer == "/") return freezeMap(root)
        if (!pointer.startsWith("/")) return null
        val segments = pointer.removePrefix("/").split('/').map(::unescapePointer)
        var current: Any? = root
        for (seg in segments) {
            if (current is LinkedHashMap<*, *>) {
                current = current[seg]
            } else {
                return null
            }
        }
        return when (current) {
            null -> null
            is JsonElement -> current
            is LinkedHashMap<*, *> -> {
                @Suppress("UNCHECKED_CAST") freezeMap(current as LinkedHashMap<String, Any?>)
            }
            else -> null
        }
    }
}

private fun defaultValueFor(valueType: String): JsonElement? =
    when (valueType) {
        "string" -> JsonPrimitive("")
        "boolean" -> JsonPrimitive(false)
        "number" -> JsonPrimitive(0)
        "stringList" -> JsonArray(emptyList())
        else -> null
    }

private fun coerceValue(value: JsonElement, valueType: String): JsonElement {
    if (value !is JsonPrimitive || !value.isString) return value
    return when (valueType) {
        "boolean" -> {
            when (value.content.lowercase()) {
                "true" -> JsonPrimitive(true)
                "false" -> JsonPrimitive(false)
                else -> value
            }
        }
        "number" -> {
            val l = value.content.toLongOrNull()
            if (l != null) return JsonPrimitive(l)
            val d = value.content.toDoubleOrNull()
            if (d != null && d.isFinite()) JsonPrimitive(d) else value
        }
        else -> value
    }
}
