package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal enum class NormalizerWeightTarget {
    TOP_LEVEL_PROP,
    MODIFIER_OP,
    NONE,
}

internal data class ScrollableContainerSpec(
    val catalogId: String,
    val componentName: String,
    val listSlot: String,
    val slotScope: String?,
)

internal data class ScrollRootWrapPlan(
    val innerRootId: String,
    val wrapperRoot: JsonObject,
    val wrapperSlotScope: String?,
)

/**
 * Ontology-driven layout parity helpers for flat A2UI normalization: flexible `Row` child `weight`
 * injection and bounded deep non-scrollable root wrapping. Pure KMP, iterative, and idempotent.
 */
internal object SurfaceNormalizerLayout {
    private const val ROW_SCOPE = "RowScope"
    private const val COLUMN_SCOPE = "ColumnScope"

    fun weightApplicationTarget(
        node: JsonObject,
        parentInfo: ParentScopeInfo?,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
    ): NormalizerWeightTarget {
        val (entry, meta) =
            index.resolve(node, defaultCatalogId) ?: return NormalizerWeightTarget.NONE
        if ("weight" in meta.declaredProps) {
            val req = meta.ontology.propertyRequiredScopes["weight"]
            val prim = meta.propSchemas["weight"]?.primitive
            val numeric =
                prim == null ||
                    prim == NormalizerPrimitiveKind.NUMBER ||
                    prim == NormalizerPrimitiveKind.INTEGER
            if (numeric && scopeAllowsRow(req, parentInfo))
                return NormalizerWeightTarget.TOP_LEVEL_PROP
        }
        if ("modifier" in meta.declaredProps && "weight" in entry.knownModifierOps) {
            if (scopeAllowsRow(entry.modifierRequiredScopes["weight"], parentInfo)) {
                return NormalizerWeightTarget.MODIFIER_OP
            }
        }
        return NormalizerWeightTarget.NONE
    }

    fun collectRowWeightTargetIds(
        allSurfaceComponents: List<JsonObject>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
    ): Set<String> {
        if (allSurfaceComponents.size < 3) return emptySet()
        val compMap = buildComponentMap(allSurfaceComponents)
        if (compMap.isEmpty()) return emptySet()
        val targets = LinkedHashSet<String>()
        for (parent in compMap.values) {
            targets.addAll(index.reasoner.rowFlexibleChildIds(parent, compMap, defaultCatalogId))
        }
        return targets
    }

    fun applyRowWeights(
        targetComponents: List<JsonObject>,
        weightTargetIds: Set<String>,
        parentScopes: Map<String, ParentScopeInfo>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
    ): List<JsonObject> {
        if (weightTargetIds.isEmpty() || targetComponents.isEmpty()) return targetComponents
        var changed = false
        val out = ArrayList<JsonObject>(targetComponents.size)
        for (child in targetComponents) {
            val id = normStrOf(child["id"])
            val weighted =
                if (id != null && id in weightTargetIds) {
                    applyWeightToChild(child, parentScopes[id], index, defaultCatalogId)
                } else null
            if (weighted != null) {
                changed = true
                out.add(weighted)
            } else out.add(child)
        }
        return if (changed) out else targetComponents
    }

    fun planDeepNonScrollableRootWrap(
        allSurfaceComponents: List<JsonObject>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
        limits: AgentLimits,
    ): ScrollRootWrapPlan? {
        if (
            allSurfaceComponents.isEmpty() ||
                allSurfaceComponents.size + 1 > limits.maxComponentsPerSurface
        ) {
            return null
        }
        if (allSurfaceComponents.count { normStrOf(it["id"]) == "root" } != 1) return null
        val compMap = buildComponentMap(allSurfaceComponents)
        val rootComp = compMap["root"] ?: return null
        val rootName = normStrOf(rootComp["component"]) ?: return null
        val (rootEntry, _) = index.resolve(rootComp, defaultCatalogId) ?: return null
        val rootOnt = index.reasoner.ontologyOf(rootName, rootEntry.catalogId)
        if (
            rootOnt.role != "container" ||
                "scrollable" in rootOnt.traits ||
                "bounded_height" in rootOnt.traits
        ) {
            return null
        }
        if (COLUMN_SCOPE !in rootOnt.propertyScopes.values) return null
        if (isIdReferenced("root", allSurfaceComponents, index, defaultCatalogId)) return null
        if (
            index.reasoner.evaluate(compMap, defaultCatalogId).none {
                it.code == SurfaceLinter.DEEP_NON_SCROLLABLE
            }
        ) {
            return null
        }
        val scroll =
            defaultScrollableContainer(index, defaultCatalogId ?: rootEntry.catalogId)
                ?: return null
        val innerRootId = allocateUniqueId("root_content", compMap.keys)
        val wrapperProps =
            linkedMapOf<String, JsonElement>(
                "id" to JsonPrimitive("root"),
                "component" to JsonPrimitive(scroll.componentName),
            )
        if (defaultCatalogId == null || scroll.catalogId != defaultCatalogId) {
            wrapperProps["@catalogId"] = JsonPrimitive(scroll.catalogId)
        }
        wrapperProps[scroll.listSlot] = JsonArray(listOf(JsonPrimitive(innerRootId)))
        return ScrollRootWrapPlan(innerRootId, JsonObject(wrapperProps), scroll.slotScope)
    }

    fun applyRowWeightsToMessages(
        messages: MutableList<A2uiMessage>,
        normBySurface: MutableMap<String, MutableList<JsonObject>>,
        catalogBySurface: Map<String, String?>,
        parentScopesBySurface: Map<String, Map<String, ParentScopeInfo>>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
        limits: AgentLimits,
    ) {
        val targetsBySurface = HashMap<String, Set<String>>(normBySurface.size)
        for ((sid, comps) in normBySurface) {
            val t =
                collectRowWeightTargetIds(comps, index, catalogBySurface[sid] ?: defaultCatalogId)
            if (t.isNotEmpty()) targetsBySurface[sid] = t
        }
        if (targetsBySurface.isEmpty()) return
        normBySurface.clear()
        for (i in messages.indices) {
            val msg = messages[i]
            val (sid, comps) = messageSurfaceAndComponents(msg) ?: continue
            if (comps.size > limits.maxComponentsPerSurface) continue
            val catId =
                (msg as? CreateSurface)?.catalogId ?: catalogBySurface[sid] ?: defaultCatalogId
            val updated =
                applyRowWeights(
                    comps,
                    targetsBySurface[sid].orEmpty(),
                    parentScopesBySurface[sid].orEmpty(),
                    index,
                    catId,
                )
            if (updated !== comps) messages[i] = withComponents(msg, updated)
            normBySurface.getOrPut(sid) { ArrayList() }.addAll(updated)
        }
    }

    fun applyScrollRootWrapToMessages(
        messages: MutableList<A2uiMessage>,
        surfaceId: String,
        allSurfaceComponents: List<JsonObject>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
        limits: AgentLimits,
    ) {
        val plan =
            planDeepNonScrollableRootWrap(allSurfaceComponents, index, defaultCatalogId, limits)
                ?: return
        for (i in messages.indices) {
            val msg = messages[i]
            val (sid, comps) = messageSurfaceAndComponents(msg) ?: continue
            if (sid != surfaceId) continue
            val wrapped = applyScrollRootWrap(comps, plan, index, defaultCatalogId)
            if (wrapped !== comps) {
                messages[i] = withComponents(msg, wrapped)
                return
            }
        }
    }

    fun applyScrollRootWrap(
        components: List<JsonObject>,
        plan: ScrollRootWrapPlan,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
    ): List<JsonObject> {
        val rootIdx = components.indexOfFirst { normStrOf(it["id"]) == "root" }
        if (rootIdx < 0) return components
        val renamedRaw = JsonObject(components[rootIdx] + ("id" to JsonPrimitive(plan.innerRootId)))
        val sanitizedInner =
            SurfaceNormalizerNode.normalizeComponentProps(
                renamedRaw,
                ParentScopeInfo(1, setOf(plan.wrapperSlotScope)),
                index,
                defaultCatalogId,
            )
        return buildList(components.size + 1) {
            add(plan.wrapperRoot)
            for (i in components.indices) add(if (i == rootIdx) sanitizedInner else components[i])
        }
    }

    internal fun defaultScrollableContainer(
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
    ): ScrollableContainerSpec? {
        val order = index.orderedEntries(defaultCatalogId)
        for (entry in order) {
            entry.components["List"]?.let {
                matchScrollableSpec(entry.catalogId, "List", it, index)?.let {
                    return it
                }
            }
        }
        for (entry in order) {
            for (name in entry.components.keys.sorted()) {
                matchScrollableSpec(entry.catalogId, name, entry.components.getValue(name), index)
                    ?.let {
                        return it
                    }
            }
        }
        return null
    }

    private fun matchScrollableSpec(
        catalogId: String,
        name: String,
        meta: NormalizerComponentMeta,
        index: NormalizerCatalogIndex,
    ): ScrollableContainerSpec? {
        val ont = index.reasoner.ontologyOf(name, catalogId)
        if (ont.role != "container" || "scrollable" !in ont.traits || "has_children" !in ont.traits)
            return null
        if (!ont.allowedParents.isNullOrEmpty() || !ont.allowedChildren.isNullOrEmpty()) return null
        val listSlot = index.findListBodySlot(meta) ?: return null
        if (!meta.requiredProps.all { it == "id" || it == "component" || it == listSlot })
            return null
        return ScrollableContainerSpec(catalogId, name, listSlot, ont.propertyScopes[listSlot])
    }

    private fun applyWeightToChild(
        child: JsonObject,
        parentInfo: ParentScopeInfo?,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
    ): JsonObject? =
        when (weightApplicationTarget(child, parentInfo, index, defaultCatalogId)) {
            NormalizerWeightTarget.TOP_LEVEL_PROP ->
                if ("weight" in child) null else JsonObject(child + ("weight" to JsonPrimitive(1)))
            NormalizerWeightTarget.MODIFIER_OP -> {
                val existing = child["modifier"] as? JsonArray
                val hasWeight =
                    existing?.any { item ->
                        (item as? JsonObject)?.let {
                            normStrOf(it["type"]) == "weight" || "weight" in it
                        } == true
                    } == true
                if (hasWeight) null
                else {
                    val op =
                        JsonObject(
                            mapOf("type" to JsonPrimitive("weight"), "weight" to JsonPrimitive(1))
                        )
                    JsonObject(child + ("modifier" to JsonArray(existing?.toList().orEmpty() + op)))
                }
            }
            NormalizerWeightTarget.NONE -> null
        }

    private fun isIdReferenced(
        targetId: String,
        components: List<JsonObject>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
    ): Boolean {
        for (comp in components) {
            val (_, meta) = index.resolve(comp, defaultCatalogId) ?: continue
            for (slotKey in meta.slotKindByProp.keys) {
                when (val v = comp[slotKey]) {
                    is JsonPrimitive -> if (v.isString && v.content == targetId) return true
                    is JsonArray -> if (v.any { normStrOf(it) == targetId }) return true
                    is JsonObject ->
                        if (normStrOf(v["componentId"]) == targetId && normStrOf(v["path"]) != null)
                            return true
                    else -> Unit
                }
            }
            for ((arrayProp, childKeys) in meta.arrayObjectChildSlots) {
                val arr = comp[arrayProp] as? JsonArray ?: continue
                if (
                    arr.any { item ->
                        (item as? JsonObject)?.let { o ->
                            childKeys.any { normStrOf(o[it]) == targetId }
                        } == true
                    }
                ) {
                    return true
                }
            }
        }
        return false
    }

    private fun scopeAllowsRow(req: Set<String>?, parentInfo: ParentScopeInfo?): Boolean =
        req == null || (ROW_SCOPE in req && (parentInfo == null || parentInfo.satisfies(req)))

    private fun buildComponentMap(components: List<JsonObject>): LinkedHashMap<String, JsonObject> {
        val map = LinkedHashMap<String, JsonObject>(components.size)
        for (c in components) normStrOf(c["id"])?.takeIf { it.isNotEmpty() }?.let { map[it] = c }
        return map
    }

    private fun messageSurfaceAndComponents(msg: A2uiMessage): Pair<String, List<JsonObject>>? =
        when (msg) {
            is CreateSurface -> msg.components?.let { msg.surfaceId to it }
            is UpdateComponents -> msg.surfaceId to msg.components
            else -> null
        }

    private fun withComponents(msg: A2uiMessage, comps: List<JsonObject>): A2uiMessage =
        when (msg) {
            is CreateSurface -> msg.copy(components = comps)
            is UpdateComponents -> msg.copy(components = comps)
            else -> msg
        }

    private fun allocateUniqueId(base: String, existingIds: Set<String>): String {
        if (base !in existingIds) return base
        var suffix = 1
        while ("${base}_$suffix" in existingIds) suffix++
        return "${base}_$suffix"
    }
}
