package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.validation.SurfaceNormalizerNode.isComponentNode
import dev.fediim.anysdui.agent.validation.SurfaceNormalizerNode.maybeSynthesizeRoot
import dev.fediim.anysdui.agent.validation.SurfaceNormalizerNode.normalizeComponentProps
import dev.fediim.anysdui.agent.validation.SurfaceNormalizerNode.preNormalizeNode
import dev.fediim.anysdui.agent.validation.SurfaceNormalizerNode.pruneDanglingRefs
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Iterative, KMP-pure Structure IR tree and flat A2UI component/message normalization engine. */
internal object SurfaceNormalizerTree {
    private const val MAX_REPAIR_NODES = 1_024

    private class IrNode(
        val original: JsonElement,
        val parentScope: String?,
        val hasKnownParent: Boolean,
        val depth: Int,
    ) {
        var preNormalized: JsonElement = original
        var childRefs: List<Pair<String?, Int>> = emptyList()
        var result: JsonElement? = null
    }

    fun normalizeIr(
        irInput: JsonObject,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String,
        limits: AgentLimits,
    ): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(irInput.size)
        for ((k, v) in irInput) {
            out[k] =
                when {
                    k == "root" && v is JsonObject ->
                        normalizeIrTree(v, index, defaultCatalogId, limits)
                    k == "upsert" && v is JsonArray ->
                        JsonArray(
                            v.map { el ->
                                if (el is JsonObject) {
                                    normalizeIrTree(el, index, defaultCatalogId, limits)
                                } else {
                                    el
                                }
                            }
                        )
                    else -> v
                }
        }
        return JsonObject(out)
    }

    private fun normalizeIrTree(
        root: JsonObject,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String,
        limits: AgentLimits,
    ): JsonObject {
        val maxDepth = minOf(MAX_JSON_DEPTH, limits.maxJsonDepth)
        val maxNodes = maxOf(MAX_REPAIR_NODES, limits.maxComponentsPerSurface * 4)
        val nodes = ArrayList<IrNode>(32)
        nodes.add(IrNode(root, parentScope = null, hasKnownParent = false, depth = 1))
        val stack = ArrayDeque<Pair<Int, Boolean>>()
        stack.addLast(0 to false)
        var visited = 0

        while (stack.isNotEmpty()) {
            val (idx, expanded) = stack.removeLast()
            val node = nodes[idx]
            if (node.depth > maxDepth || (!expanded && visited >= maxNodes)) {
                node.result = node.original
                continue
            }
            if (!expanded) {
                visited++
                val pre =
                    if (node.original is JsonObject && isComponentNode(node.original)) {
                        preNormalizeNode(node.original, index, defaultCatalogId, isFlatMode = false)
                    } else {
                        node.original
                    }
                node.preNormalized = pre
                stack.addLast(idx to true)
                val refs = ArrayList<Pair<String?, Int>>()
                when (pre) {
                    is JsonObject -> {
                        val resolved =
                            if (isComponentNode(pre)) index.resolve(pre, defaultCatalogId) else null
                        val meta = resolved?.second
                        for ((k, child) in pre) {
                            if (meta != null && k == "modifier") continue
                            if (child !is JsonObject && child !is JsonArray) continue
                            val (childScope, childHasParent) =
                                when {
                                    meta != null && k in meta.slotKindByProp ->
                                        meta.ontology.propertyScopes[k] to true
                                    meta != null && k in meta.arrayObjectChildSlots -> null to true
                                    meta != null -> null to false
                                    else -> node.parentScope to node.hasKnownParent
                                }
                            val childIdx = nodes.size
                            nodes.add(IrNode(child, childScope, childHasParent, node.depth + 1))
                            refs.add(k to childIdx)
                        }
                    }
                    is JsonArray -> {
                        for (child in pre) {
                            if (child !is JsonObject && child !is JsonArray) {
                                refs.add(null to -1)
                            } else {
                                val childIdx = nodes.size
                                nodes.add(
                                    IrNode(
                                        child,
                                        node.parentScope,
                                        node.hasKnownParent,
                                        node.depth + 1,
                                    )
                                )
                                refs.add(null to childIdx)
                            }
                        }
                    }
                    else -> Unit
                }
                node.childRefs = refs
                for (i in refs.indices.reversed()) {
                    val childIdx = refs[i].second
                    if (childIdx >= 0) stack.addLast(childIdx to false)
                }
            } else {
                val base = node.preNormalized
                node.result =
                    when (base) {
                        is JsonObject -> {
                            val childMap =
                                if (node.childRefs.isEmpty()) emptyMap()
                                else
                                    node.childRefs.associate { (k, cIdx) ->
                                        k to nodes[cIdx].result
                                    }
                            val rebuilt = LinkedHashMap<String, JsonElement>(base.size)
                            for ((k, v) in base) rebuilt[k] = childMap[k] ?: v
                            val obj = JsonObject(rebuilt)
                            if (isComponentNode(obj)) {
                                val parentInfo =
                                    if (node.hasKnownParent) {
                                        ParentScopeInfo(1, setOf(node.parentScope))
                                    } else {
                                        null
                                    }
                                normalizeComponentProps(obj, parentInfo, index, defaultCatalogId)
                            } else {
                                obj
                            }
                        }
                        is JsonArray -> {
                            var refPos = 0
                            JsonArray(
                                base.map { item ->
                                    val cIdx = node.childRefs.getOrNull(refPos++)?.second ?: -1
                                    if (cIdx >= 0) nodes[cIdx].result ?: item else item
                                }
                            )
                        }
                        else -> base
                    }
            }
        }
        return (nodes[0].result as? JsonObject) ?: root
    }

    fun normalizeComponents(
        components: List<JsonObject>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
        limits: AgentLimits,
        synthesizeRoot: Boolean,
    ): List<JsonObject> {
        if (components.isEmpty() || components.size > limits.maxComponentsPerSurface) {
            return components
        }
        val preNormalized = components.map {
            preNormalizeNode(it, index, defaultCatalogId, isFlatMode = true)
        }
        val validIds = LinkedHashSet<String>(preNormalized.size)
        for (comp in preNormalized) {
            normStrOf(comp["id"])?.takeIf { it.isNotEmpty() }?.let { validIds.add(it) }
        }
        val parentScopes = computeFlatParentScopes(preNormalized, index, defaultCatalogId)
        val normalized = preNormalized.map { comp ->
            val id = normStrOf(comp["id"])
            val parentInfo = if (id != null) parentScopes[id] else null
            val propsRepaired = normalizeComponentProps(comp, parentInfo, index, defaultCatalogId)
            pruneDanglingRefs(propsRepaired, validIds, index, defaultCatalogId)
        }
        val weightTargets =
            SurfaceNormalizerLayout.collectRowWeightTargetIds(normalized, index, defaultCatalogId)
        val weighted =
            SurfaceNormalizerLayout.applyRowWeights(
                normalized,
                weightTargets,
                parentScopes,
                index,
                defaultCatalogId,
            )
        if (!synthesizeRoot) return weighted
        val withRoot = maybeSynthesizeRoot(weighted, weighted, index, defaultCatalogId, limits)
        val scrollPlan =
            SurfaceNormalizerLayout.planDeepNonScrollableRootWrap(
                withRoot,
                index,
                defaultCatalogId,
                limits,
            )
        return if (scrollPlan != null) {
            SurfaceNormalizerLayout.applyScrollRootWrap(
                withRoot,
                scrollPlan,
                index,
                defaultCatalogId,
            )
        } else {
            withRoot
        }
    }

    fun normalizeMessages(
        messages: List<A2uiMessage>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
        limits: AgentLimits,
        synthesizeRoot: Boolean,
    ): List<A2uiMessage> {
        if (messages.isEmpty()) return messages

        val createdSurfaces = LinkedHashSet<String>()
        val catalogBySurface = LinkedHashMap<String, String?>()
        val allPreBySurface = LinkedHashMap<String, MutableList<JsonObject>>()

        val preMessages = messages.map { msg ->
            when (msg) {
                is CreateSurface -> {
                    createdSurfaces.add(msg.surfaceId)
                    val catId = msg.catalogId ?: defaultCatalogId
                    catalogBySurface[msg.surfaceId] = catId
                    val comps = msg.components
                    if (comps != null && comps.size <= limits.maxComponentsPerSurface) {
                        val pre = comps.map {
                            preNormalizeNode(it, index, catId, isFlatMode = true)
                        }
                        allPreBySurface.getOrPut(msg.surfaceId) { ArrayList() }.addAll(pre)
                        msg.copy(components = pre)
                    } else {
                        msg
                    }
                }
                is UpdateComponents -> {
                    val catId = catalogBySurface[msg.surfaceId] ?: defaultCatalogId
                    if (msg.components.size <= limits.maxComponentsPerSurface) {
                        val pre =
                            msg.components.map {
                                preNormalizeNode(it, index, catId, isFlatMode = true)
                            }
                        allPreBySurface.getOrPut(msg.surfaceId) { ArrayList() }.addAll(pre)
                        msg.copy(components = pre)
                    } else {
                        msg
                    }
                }
                else -> msg
            }
        }

        val validIdsBySurface = HashMap<String, Set<String>>(allPreBySurface.size)
        val parentScopesBySurface =
            HashMap<String, Map<String, ParentScopeInfo>>(allPreBySurface.size)
        for ((surfaceId, comps) in allPreBySurface) {
            val catId = catalogBySurface[surfaceId] ?: defaultCatalogId
            val ids = LinkedHashSet<String>(comps.size)
            for (comp in comps) {
                normStrOf(comp["id"])?.takeIf { it.isNotEmpty() }?.let { ids.add(it) }
            }
            validIdsBySurface[surfaceId] = ids
            parentScopesBySurface[surfaceId] = computeFlatParentScopes(comps, index, catId)
        }

        val normBySurface = LinkedHashMap<String, MutableList<JsonObject>>()
        val lastCompMsgIdxBySurface = HashMap<String, Int>()
        val normalizedMessages = preMessages.mapIndexed { msgIdx, msg ->
            when (msg) {
                is CreateSurface -> {
                    val catId = msg.catalogId ?: defaultCatalogId
                    val comps = msg.components
                    if (comps != null && comps.size <= limits.maxComponentsPerSurface) {
                        val repaired =
                            normalizeBatchComponents(
                                comps = comps,
                                surfaceId = msg.surfaceId,
                                catalogId = catId,
                                pruneDangling = true,
                                validIdsBySurface = validIdsBySurface,
                                parentScopesBySurface = parentScopesBySurface,
                                index = index,
                            )
                        normBySurface.getOrPut(msg.surfaceId) { ArrayList() }.addAll(repaired)
                        if (repaired.isNotEmpty()) lastCompMsgIdxBySurface[msg.surfaceId] = msgIdx
                        msg.copy(components = repaired)
                    } else {
                        msg
                    }
                }
                is UpdateComponents -> {
                    val catId = catalogBySurface[msg.surfaceId] ?: defaultCatalogId
                    if (msg.components.size <= limits.maxComponentsPerSurface) {
                        val repaired =
                            normalizeBatchComponents(
                                comps = msg.components,
                                surfaceId = msg.surfaceId,
                                catalogId = catId,
                                pruneDangling = msg.surfaceId in createdSurfaces,
                                validIdsBySurface = validIdsBySurface,
                                parentScopesBySurface = parentScopesBySurface,
                                index = index,
                            )
                        normBySurface.getOrPut(msg.surfaceId) { ArrayList() }.addAll(repaired)
                        if (repaired.isNotEmpty()) lastCompMsgIdxBySurface[msg.surfaceId] = msgIdx
                        msg.copy(components = repaired)
                    } else {
                        msg
                    }
                }
                else -> msg
            }
        }

        val mutableMessages = normalizedMessages.toMutableList()
        SurfaceNormalizerLayout.applyRowWeightsToMessages(
            messages = mutableMessages,
            normBySurface = normBySurface,
            catalogBySurface = catalogBySurface,
            parentScopesBySurface = parentScopesBySurface,
            index = index,
            defaultCatalogId = defaultCatalogId,
            limits = limits,
        )

        if (!synthesizeRoot) return mutableMessages

        for (surfaceId in createdSurfaces) {
            val allSurfaceComps = normBySurface[surfaceId] ?: continue
            val targetIdx = lastCompMsgIdxBySurface[surfaceId] ?: continue
            val catId = catalogBySurface[surfaceId] ?: defaultCatalogId
            var updatedAllSurfaceComps: List<JsonObject> = allSurfaceComps
            when (val targetMsg = mutableMessages[targetIdx]) {
                is CreateSurface -> {
                    val comps = targetMsg.components ?: continue
                    val withRoot = maybeSynthesizeRoot(comps, allSurfaceComps, index, catId, limits)
                    if (withRoot !== comps) {
                        mutableMessages[targetIdx] = targetMsg.copy(components = withRoot)
                        updatedAllSurfaceComps = listOf(withRoot.first()) + allSurfaceComps
                    }
                }
                is UpdateComponents -> {
                    val comps = targetMsg.components
                    val withRoot = maybeSynthesizeRoot(comps, allSurfaceComps, index, catId, limits)
                    if (withRoot !== comps) {
                        mutableMessages[targetIdx] = targetMsg.copy(components = withRoot)
                        updatedAllSurfaceComps = listOf(withRoot.first()) + allSurfaceComps
                    }
                }
                else -> Unit
            }
            SurfaceNormalizerLayout.applyScrollRootWrapToMessages(
                messages = mutableMessages,
                surfaceId = surfaceId,
                allSurfaceComponents = updatedAllSurfaceComps,
                index = index,
                defaultCatalogId = catId,
                limits = limits,
            )
        }
        return mutableMessages
    }

    private fun normalizeBatchComponents(
        comps: List<JsonObject>,
        surfaceId: String,
        catalogId: String?,
        pruneDangling: Boolean,
        validIdsBySurface: Map<String, Set<String>>,
        parentScopesBySurface: Map<String, Map<String, ParentScopeInfo>>,
        index: NormalizerCatalogIndex,
    ): List<JsonObject> {
        val validIds = validIdsBySurface[surfaceId].orEmpty()
        val parentScopes = parentScopesBySurface[surfaceId].orEmpty()
        return comps.map { comp ->
            val id = normStrOf(comp["id"])
            val propsFixed =
                normalizeComponentProps(
                    comp,
                    if (id != null) parentScopes[id] else null,
                    index,
                    catalogId,
                )
            if (pruneDangling) pruneDanglingRefs(propsFixed, validIds, index, catalogId)
            else propsFixed
        }
    }

    private fun computeFlatParentScopes(
        components: List<JsonObject>,
        index: NormalizerCatalogIndex,
        defaultCatalogId: String?,
    ): Map<String, ParentScopeInfo> {
        val rawScopes = HashMap<String, MutableList<String?>>()
        fun record(childId: String, scope: String?) {
            rawScopes.getOrPut(childId) { ArrayList(2) }.add(scope)
        }
        for (comp in components) {
            val (_, meta) = index.resolve(comp, defaultCatalogId) ?: continue
            for ((slotKey, _) in meta.slotKindByProp) {
                val scope = meta.ontology.propertyScopes[slotKey]
                when (val value = comp[slotKey]) {
                    is JsonPrimitive -> if (value.isString) record(value.content, scope)
                    is JsonArray -> for (item in value) normStrOf(item)?.let { record(it, scope) }
                    is JsonObject -> {
                        val templateId = normStrOf(value["componentId"])
                        val path = normStrOf(value["path"])
                        if (templateId != null && path != null) record(templateId, scope)
                    }
                    else -> Unit
                }
            }
            for ((arrayProp, childKeys) in meta.arrayObjectChildSlots) {
                val arr = comp[arrayProp] as? JsonArray ?: continue
                for (item in arr) {
                    val itemObj = item as? JsonObject ?: continue
                    for (childKey in childKeys) normStrOf(itemObj[childKey])?.let {
                        record(it, null)
                    }
                }
            }
        }
        return rawScopes.mapValues { (_, list) -> ParentScopeInfo(list.size, list.toSet()) }
    }
}
