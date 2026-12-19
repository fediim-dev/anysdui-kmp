package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.validation.NormalizerCatalogIndex.Companion.BODY_SLOT_KEYS
import dev.fediim.anysdui.agent.validation.NormalizerCatalogIndex.Companion.DIRECTIVE_OR_STRUCTURAL_KEYS
import dev.fediim.anysdui.agent.validation.NormalizerCatalogIndex.Companion.PROP_ALIASES
import dev.fediim.anysdui.agent.validation.NormalizerCatalogIndex.Companion.WRAPPER_RESERVED
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

internal data class ParentScopeInfo(
    val knownParentCount: Int,
    val scopes: Set<String?>,
) {
    fun satisfies(requiredScopes: Set<String>): Boolean {
        if (knownParentCount == 0 || requiredScopes.isEmpty()) return true
        return scopes.all { it != null && it in requiredScopes }
    }
}

/**
 * Per-component node transforms (properties unwrap, slot remapping, prop alias rescue, scope
 * sanitization, unknown/invalid optional prop stripping, dangling-ref pruning, and missing root
 * synthesis) shared across Structure IR and flat A2UI normalization.
 */
internal object SurfaceNormalizerNode {

    fun isComponentNode(obj: JsonObject): Boolean = normStrOf(obj["component"]) != null

    fun preNormalizeNode(
        node: JsonObject,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
        isFlatMode: Boolean,
    ): JsonObject {
        val (_, meta) = index.resolve(node, defaultCatalogId) ?: return node
        val unwrapped = unwrapProperties(node, meta)
        return repairSlots(unwrapped, meta, isFlatMode)
    }

    private fun unwrapProperties(node: JsonObject, meta: NormalizerComponentMeta): JsonObject {
        val wrapper = node["properties"] as? JsonObject ?: return node
        if ("properties" in meta.declaredProps) return node
        if (wrapper.keys.any { it in node || it in WRAPPER_RESERVED }) return node
        val merged = LinkedHashMap<String, JsonElement>(node.size + wrapper.size)
        for ((k, v) in node) {
            if (k != "properties") merged[k] = v
        }
        merged.putAll(wrapper)
        return JsonObject(merged)
    }

    private fun repairSlots(
        node: JsonObject,
        meta: NormalizerComponentMeta,
        isFlatMode: Boolean,
    ): JsonObject {
        var mutable: LinkedHashMap<String, JsonElement>? = null
        fun ensureMutable(): LinkedHashMap<String, JsonElement> =
            mutable ?: LinkedHashMap(node).also { mutable = it }

        val primary = meta.primaryBodySlot
        if (primary != null && primary.first !in node) {
            val alias = BODY_SLOT_KEYS.firstOrNull { key ->
                key != primary.first && key in node && key !in meta.declaredProps
            }
            if (alias != null) {
                val map = ensureMutable()
                val rawVal = map.remove(alias)
                if (rawVal != null) {
                    map[primary.first] = adaptSlotShape(rawVal, primary.second, isFlatMode)
                }
            }
        }

        val snapshot = mutable ?: node
        for ((slotKey, slotKind) in meta.slotKindByProp) {
            val existing = snapshot[slotKey] ?: continue
            val adapted = adaptSlotShape(existing, slotKind, isFlatMode)
            if (adapted !== existing) {
                ensureMutable()[slotKey] = adapted
            }
        }
        return mutable?.let(::JsonObject) ?: node
    }

    private fun adaptSlotShape(
        value: JsonElement,
        kind: NormalizerSlotKind,
        isFlatMode: Boolean,
    ): JsonElement =
        when (kind) {
            NormalizerSlotKind.LIST ->
                when (value) {
                    is JsonArray -> value
                    is JsonObject ->
                        if (isTemplateObject(value) || isFlatMode) value
                        else JsonArray(listOf(value))
                    is JsonPrimitive -> if (value.isString) JsonArray(listOf(value)) else value
                }
            NormalizerSlotKind.SINGLE ->
                when (value) {
                    is JsonArray -> if (value.size == 1) value[0] else value
                    else -> value
                }
        }

    fun normalizeComponentProps(
        node: JsonObject,
        parentInfo: ParentScopeInfo?,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
    ): JsonObject {
        val (entry, meta) = index.resolve(node, defaultCatalogId) ?: return node
        var mutable: LinkedHashMap<String, JsonElement>? = null
        fun ensureMutable(): LinkedHashMap<String, JsonElement> =
            mutable ?: LinkedHashMap(node).also { mutable = it }

        // 1. Rescue missing declared non-slot properties from obvious undeclared aliases.
        for ((targetKey, aliases) in PROP_ALIASES) {
            if (targetKey !in meta.declaredProps || targetKey in meta.slotKindByProp) continue
            val currentMap = mutable ?: node
            if (targetKey in currentMap) continue
            val hit = aliases.firstOrNull { alias ->
                alias in currentMap &&
                    alias !in meta.declaredProps &&
                    alias !in DIRECTIVE_OR_STRUCTURAL_KEYS &&
                    !looksLikeInlineComponent(currentMap[alias])
            }
            if (hit != null) {
                val map = ensureMutable()
                val moved = map.remove(hit)
                if (moved != null) map[targetKey] = moved
            }
        }

        // 2. Strip out-of-scope top-level properties using ComponentOntology x-requiresScope.
        if (parentInfo != null && meta.ontology.propertyRequiredScopes.isNotEmpty()) {
            val currentMap = mutable ?: node
            for ((propName, requiredScopes) in meta.ontology.propertyRequiredScopes) {
                if (propName in currentMap && !parentInfo.satisfies(requiredScopes)) {
                    ensureMutable().remove(propName)
                }
            }
        }

        // 3. Repair, scope-filter, and prune malformed items in Compose modifier array.
        val currentForMod = mutable ?: node
        val rawModifier = currentForMod["modifier"]
        if ("modifier" in meta.declaredProps && rawModifier != null) {
            if (rawModifier is JsonArray) {
                val repairedMod =
                    SurfaceNormalizerModifiers.normalizeModifierArray(
                        array = rawModifier,
                        satisfiesScope = { req -> parentInfo == null || parentInfo.satisfies(req) },
                        catalogEntry = entry,
                    )
                if (repairedMod != rawModifier) {
                    ensureMutable()["modifier"] = repairedMod
                }
            } else if ("modifier" !in meta.requiredProps) {
                ensureMutable().remove("modifier")
            }
        }

        // 4. Canonicalize enum values, coerce safe literal primitives, and upgrade legacy property
        //    bindings (`{"$bind": "/..."}` or v0.9 `{"path": "/..."}` -> `{"@path": "/..."}`).
        val snapshot = (mutable ?: node).entries.toList()
        for ((key, value) in snapshot) {
            if (key in DIRECTIVE_OR_STRUCTURAL_KEYS || key in meta.slotKindByProp) continue
            val schema = meta.propSchemas[key] ?: continue
            when (value) {
                is JsonPrimitive -> {
                    val coerced = coercePrimitive(value, schema)
                    if (coerced != value) ensureMutable()[key] = coerced
                }
                is JsonObject -> {
                    val upgraded = upgradePropertyBinding(value)
                    if (upgraded !== value) ensureMutable()[key] = upgraded
                }
                else -> Unit
            }
        }

        // 5. Strip remaining undeclared/unknown keys on closed-schema components (leaving a
        //    colliding `properties` object that `unwrapProperties` intentionally kept intact).
        if (meta.closedSchema) {
            val currentMap = mutable ?: node
            val keysToStrip =
                currentMap.keys.filter { key ->
                    key !in meta.declaredProps &&
                        key !in DIRECTIVE_OR_STRUCTURAL_KEYS &&
                        !(key == "properties" && currentMap[key] is JsonObject)
                }
            if (keysToStrip.isNotEmpty()) {
                val map = ensureMutable()
                for (key in keysToStrip) map.remove(key)
            }
        }

        // 6. Drop un-coercible optional literal properties (preserving required props and dynamic
        //    @path / @call binding objects).
        val postSnapshot = (mutable ?: node).entries.toList()
        for ((key, value) in postSnapshot) {
            if (
                key in DIRECTIVE_OR_STRUCTURAL_KEYS ||
                    key in meta.slotKindByProp ||
                    key in meta.requiredProps
            ) {
                continue
            }
            val schema = meta.propSchemas[key] ?: continue
            if (isInvalidOptionalProp(value, schema)) ensureMutable().remove(key)
        }

        return mutable?.let(::JsonObject) ?: node
    }

    fun pruneDanglingRefs(
        component: JsonObject,
        validIds: Set<String>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
    ): JsonObject {
        val (_, meta) = index.resolve(component, defaultCatalogId) ?: return component
        var mutable: LinkedHashMap<String, JsonElement>? = null
        fun ensureMutable(): LinkedHashMap<String, JsonElement> =
            mutable ?: LinkedHashMap(component).also { mutable = it }

        for ((slotKey, slotKind) in meta.slotKindByProp) {
            val value = component[slotKey] ?: continue
            when (slotKind) {
                NormalizerSlotKind.SINGLE -> {
                    if (value is JsonPrimitive && value.isString && value.content !in validIds) {
                        if (slotKey !in meta.requiredProps) ensureMutable().remove(slotKey)
                    }
                }
                NormalizerSlotKind.LIST -> {
                    when (value) {
                        is JsonArray -> {
                            var changed = false
                            val kept = ArrayList<JsonElement>(value.size)
                            for (item in value) {
                                if (
                                    item is JsonPrimitive &&
                                        item.isString &&
                                        item.content !in validIds
                                ) {
                                    changed = true
                                } else {
                                    kept.add(item)
                                }
                            }
                            if (changed) ensureMutable()[slotKey] = JsonArray(kept)
                        }
                        is JsonObject -> {
                            val templateId = normStrOf(value["componentId"])
                            val path = normStrOf(value["path"])
                            if (
                                templateId != null &&
                                    path != null &&
                                    templateId !in validIds &&
                                    slotKey !in meta.requiredProps
                            ) {
                                ensureMutable().remove(slotKey)
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }

        for ((arrayProp, childKeys) in meta.arrayObjectChildSlots) {
            val arr = (mutable ?: component)[arrayProp] as? JsonArray ?: continue
            var changed = false
            val kept = ArrayList<JsonElement>(arr.size)
            for (item in arr) {
                val obj = item as? JsonObject
                if (obj == null) {
                    kept.add(item)
                    continue
                }
                val hasDangling = childKeys.any { ck ->
                    val v = obj[ck]
                    v is JsonPrimitive && v.isString && v.content !in validIds
                }
                if (hasDangling) changed = true else kept.add(item)
            }
            if (changed) {
                if (kept.isNotEmpty() || arrayProp in meta.requiredProps) {
                    ensureMutable()[arrayProp] = JsonArray(kept)
                } else {
                    ensureMutable().remove(arrayProp)
                }
            }
        }

        return mutable?.let(::JsonObject) ?: component
    }

    fun maybeSynthesizeRoot(
        targetComponents: List<JsonObject>,
        allSurfaceComponents: List<JsonObject>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
        limits: AgentLimits,
    ): List<JsonObject> {
        if (allSurfaceComponents.isEmpty()) return targetComponents
        if (allSurfaceComponents.size + 1 > limits.maxComponentsPerSurface) return targetComponents
        if (allSurfaceComponents.any { normStrOf(it["id"]) == "root" }) return targetComponents

        val (containerName, listSlot) =
            index.defaultRootContainer(defaultCatalogId) ?: return targetComponents

        val allIds = LinkedHashSet<String>(allSurfaceComponents.size)
        val referenced = HashSet<String>(allSurfaceComponents.size)
        for (comp in allSurfaceComponents) {
            normStrOf(comp["id"])?.takeIf { it.isNotEmpty() }?.let { allIds.add(it) }
            val (_, meta) = index.resolve(comp, defaultCatalogId) ?: continue
            for ((slotKey, _) in meta.slotKindByProp) {
                when (val value = comp[slotKey]) {
                    is JsonPrimitive -> if (value.isString) referenced.add(value.content)
                    is JsonArray ->
                        for (item in value) {
                            normStrOf(item)?.let { referenced.add(it) }
                        }
                    is JsonObject -> {
                        val templateId = normStrOf(value["componentId"])
                        val path = normStrOf(value["path"])
                        if (templateId != null && path != null) referenced.add(templateId)
                    }
                    else -> Unit
                }
            }
            for ((arrayProp, childKeys) in meta.arrayObjectChildSlots) {
                val arr = comp[arrayProp] as? JsonArray ?: continue
                for (item in arr) {
                    val obj = item as? JsonObject ?: continue
                    for (ck in childKeys) normStrOf(obj[ck])?.let { referenced.add(it) }
                }
            }
        }
        if (allIds.isEmpty()) return targetComponents
        val topLevel = allIds.filter { it !in referenced }.ifEmpty { listOf(allIds.first()) }
        val rootObj =
            JsonObject(
                linkedMapOf(
                    "id" to JsonPrimitive("root"),
                    "component" to JsonPrimitive(containerName),
                    listSlot to JsonArray(topLevel.map(::JsonPrimitive)),
                )
            )
        return buildList(targetComponents.size + 1) {
            add(rootObj)
            addAll(targetComponents)
        }
    }

    private fun isInvalidOptionalProp(value: JsonElement, schema: NormalizerPropSchema): Boolean {
        if (value is JsonNull) return true
        if (value is JsonObject) {
            if ("@path" in value || "@call" in value) return false
            return schema.primitive != null && !schema.acceptsDynamicObject
        }
        if (value is JsonArray) return schema.primitive != null
        val prim = value as? JsonPrimitive ?: return false
        val enums = schema.enumValues
        if (enums != null && schema.enumIsExhaustive) {
            return !prim.isString || prim.content !in enums
        }
        return when (schema.primitive) {
            NormalizerPrimitiveKind.STRING -> !prim.isString
            NormalizerPrimitiveKind.BOOLEAN -> prim.isString || prim.booleanOrNull == null
            NormalizerPrimitiveKind.INTEGER ->
                prim.isString || prim.booleanOrNull != null || prim.longOrNull == null
            NormalizerPrimitiveKind.NUMBER ->
                prim.isString || prim.booleanOrNull != null || prim.doubleOrNull?.isFinite() != true
            null -> false
        }
    }

    private fun coercePrimitive(
        value: JsonPrimitive,
        schema: NormalizerPropSchema,
    ): JsonPrimitive {
        if (value is JsonNull) return value
        val enums = schema.enumValues
        if (enums != null && value.isString) {
            if (value.content in enums) return value
            val targetNorm = SurfaceNormalizerModifiers.normalizeEnumToken(value.content)
            enums
                .firstOrNull { SurfaceNormalizerModifiers.normalizeEnumToken(it) == targetNorm }
                ?.let {
                    return JsonPrimitive(it)
                }
            return value
        }
        return when (schema.primitive) {
            NormalizerPrimitiveKind.STRING ->
                if (!value.isString) JsonPrimitive(value.content) else value
            NormalizerPrimitiveKind.BOOLEAN ->
                if (value.isString) {
                    when (value.content.trim().lowercase()) {
                        "true" -> JsonPrimitive(true)
                        "false" -> JsonPrimitive(false)
                        else -> value
                    }
                } else value
            NormalizerPrimitiveKind.INTEGER ->
                if (value.isString) {
                    value.content.trim().toLongOrNull()?.let(::JsonPrimitive) ?: value
                } else value
            NormalizerPrimitiveKind.NUMBER ->
                if (value.isString) {
                    SurfaceNormalizerModifiers.coerceNumber(value, nonNegative = false) ?: value
                } else value
            null -> value
        }
    }

    private fun upgradePropertyBinding(obj: JsonObject): JsonObject {
        if (obj.size != 1 || "@path" in obj || "@call" in obj) return obj
        val pointer =
            (normStrOf(obj["\$bind"]) ?: normStrOf(obj["path"]))?.takeIf { it.startsWith("/") }
                ?: return obj
        return JsonObject(mapOf("@path" to JsonPrimitive(pointer)))
    }

    private fun looksLikeInlineComponent(el: JsonElement?): Boolean =
        el is JsonObject &&
            (normStrOf(el["component"]) != null || normStrOf(el["\$composite"]) != null)

    private fun isTemplateObject(obj: JsonObject): Boolean {
        if ("component" in obj || normStrOf(obj["path"]) == null) return false
        val componentId = obj["componentId"]
        return obj["template"] is JsonObject ||
            componentId is JsonObject ||
            normStrOf(componentId) != null
    }
}
