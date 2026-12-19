package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.ontology.ComponentSelection
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Shared synthesis context holding deterministic ID state, data model paths, card wrapping, and
 * catalog capability probes (`hasFunction`, `selectIconWithToken`).
 */
internal class SemanticSynthContext(
    val adapter: SemanticCatalogAdapter,
    val screenKind: String = "detail",
) {
    val dataModel: LinkedHashMap<String, JsonElement> = LinkedHashMap()
    val fieldPaths: LinkedHashMap<String, String> = LinkedHashMap()
    val listPaths: ArrayList<String> = ArrayList()
    private var idCounter = 0

    fun nextActionId(prefix: String): String = "${prefix}_${idCounter++}"

    fun initDataPath(pointer: String, value: JsonElement) {
        val segs = pointer.trimStart('/').split('/').filter { it.isNotEmpty() }
        if (segs.isEmpty()) return
        setNested(dataModel, segs, value)
    }

    @Suppress("UNCHECKED_CAST")
    private fun setNested(
        root: MutableMap<String, JsonElement>,
        segs: List<String>,
        value: JsonElement,
    ) {
        if (segs.size == 1) {
            root[segs[0]] = value
            return
        }
        var cur: MutableMap<String, JsonElement> = root
        for (i in 0 until segs.lastIndex) {
            val k = segs[i]
            val existing = cur[k] as? JsonObject
            val child = LinkedHashMap<String, JsonElement>(existing.orEmpty())
            cur[k] = JsonObject(child)
            cur = child
        }
        cur[segs.last()] = value
    }

    fun childWrapNode(
        sel: ComponentSelection,
        id: String,
        extra: Map<String, JsonElement> = emptyMap(),
        children: List<JsonObject>,
    ): JsonObject? {
        val def = adapter.schemaIndex.definitionOf(sel.catalogId, sel.componentName) ?: return null
        val node = LinkedHashMap<String, JsonElement>(6 + extra.size)
        node["id"] = JsonPrimitive(id)
        node["component"] = JsonPrimitive(sel.componentName)
        if (sel.catalogId != adapter.primaryCatalogId) {
            node["@catalogId"] = JsonPrimitive(sel.catalogId)
        }
        for ((k, v) in extra) {
            if (k != "weight" || "weight" in def.properties) node[k] = v
        }
        val listSlot = adapter.childListSlotOf(sel.catalogId, sel.componentName)
        if (listSlot != null) {
            node[listSlot] = JsonArray(children)
        } else {
            val singleSlot =
                adapter.childSlotOf(sel.catalogId, sel.componentName)?.first ?: return null
            val childNode =
                when {
                    children.isEmpty() -> null
                    children.size == 1 -> children.first()
                    else -> {
                        val vSel = adapter.selectVerticalContainer(scrollable = false)
                        if (vSel != null) childWrapNode(vSel, "${id}_inner", children = children)
                        else children.first()
                    }
                }
            if (childNode != null) node[singleSlot] = childNode
        }
        adapter.fillMissingRequiredPrimitives(sel.catalogId, sel.componentName, node)
        return JsonObject(node)
    }

    fun wrapInCardIfSupported(
        id: String,
        children: List<JsonObject>,
        extra: Map<String, JsonElement> = emptyMap(),
    ): JsonObject? {
        if (children.isEmpty()) return null
        val cardSel = adapter.selectCardContainer() ?: return null
        return childWrapNode(cardSel, id, extra, children)
    }

    fun hasFunction(catalogId: String, name: String): Boolean =
        adapter.catalogsById[catalogId]?.functions?.containsKey(name) == true

    fun selectIconWithToken(token: String): Pair<ComponentSelection, String>? {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return null
        val validatorById = adapter.validators.associateBy { it.catalogId }
        for (cid in adapter.catalogIds) {
            val validator = validatorById[cid] ?: continue
            val iconTokens = validator.iconTokens
            for (name in adapter.reasoner.resolveRole("display", cid)) {
                val ont = adapter.reasoner.ontologyOf(name, cid)
                val def = adapter.schemaIndex.definitionOf(cid, name) ?: continue
                val tokenProp =
                    when {
                        "icon" in ont.traits || name.contains("Icon", ignoreCase = true) ->
                            listOf("name", "icon").firstOrNull { it in def.properties }
                        else -> null
                    } ?: continue
                val propDef = def.properties.getValue(tokenProp)
                val accepted =
                    adapter.isEnumAccepted(propDef, trimmed) &&
                        (iconTokens.isEmpty() || trimmed in iconTokens)
                if (accepted) return ComponentSelection(cid, name, ont) to tokenProp
            }
        }
        return null
    }
}
