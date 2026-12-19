package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.ontology.ComponentSelection
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Lowers `Actions` and `Overlay` semantic sections into `ValidationMode.STRICT`-valid Nested
 * Structure IR with disabled-state preference, validated icon tokens, non-event overlay triggers,
 * and schema-aware overlay slot wiring (`M3AlertDialog`, `Modal`, `CupertinoAlertDialog`).
 */
internal object SemanticActionOverlayBuilders {

    fun buildActions(
        prefix: String,
        sec: SemanticSection.Actions,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val buttons =
            sec.items.mapIndexedNotNull { idx, item ->
                buildButton(
                    id = "${prefix}_act_$idx",
                    label = item.label,
                    emphasis = item.emphasis,
                    submitsForm = item.submitsForm,
                    ctx = ctx,
                    disabled = item.disabled,
                    icon = item.icon,
                )
            }
        if (buttons.isEmpty()) return null
        if (buttons.size == 1) return buttons[0]
        val rowSel =
            ctx.adapter.selectHorizontalContainer()
                ?: ctx.adapter.selectVerticalContainer(false)
                ?: return buttons[0]
        return ctx.childWrapNode(rowSel, "${prefix}_actions", children = buttons) ?: buttons[0]
    }

    fun buildButton(
        id: String,
        label: String,
        emphasis: String,
        submitsForm: Boolean,
        ctx: SemanticSynthContext,
        disabled: Boolean = false,
        icon: String? = null,
    ): JsonObject? {
        val adapter = ctx.adapter
        val sel = selectActionComponent(adapter, emphasis, disabled) ?: return null
        val def = adapter.schemaIndex.definitionOf(sel.catalogId, sel.componentName) ?: return null
        val node = LinkedHashMap<String, JsonElement>(8)
        node["id"] = JsonPrimitive(id)
        node["component"] = JsonPrimitive(sel.componentName)
        if (sel.catalogId != adapter.primaryCatalogId) {
            node["@catalogId"] = JsonPrimitive(sel.catalogId)
        }
        if (disabled) {
            when {
                "enabled" in def.properties -> node["enabled"] = JsonPrimitive(false)
                "disabled" in def.properties -> node["disabled"] = JsonPrimitive(true)
            }
        }
        adapter.eventPropertyOf(sel.catalogId, sel.componentName)?.let { evProp ->
            val evCtx =
                if (submitsForm && ctx.fieldPaths.isNotEmpty()) {
                    JsonObject(
                        ctx.fieldPaths.entries.associate { (k, p) ->
                            k to JsonObject(mapOf("\$bind" to JsonPrimitive(p)))
                        }
                    )
                } else null
            val evObj = LinkedHashMap<String, JsonElement>(2)
            evObj["name"] =
                JsonPrimitive(
                    if (submitsForm) "submit_${ctx.nextActionId("act")}"
                    else ctx.nextActionId("act")
                )
            if (evCtx != null) evObj["context"] = evCtx
            node[evProp] = JsonObject(mapOf("event" to JsonObject(evObj)))
        }

        val iconNode = icon?.let { buildIconNode("${id}_ico", it, ctx) }
        var iconHandled = false
        val iconPropDef = def.properties["icon"]
        if (icon != null && iconPropDef != null) {
            val iconSlotKind =
                adapter.schemaIndex.slotKindOf(sel.catalogId, sel.componentName, "icon")
            when {
                iconSlotKind == "Child" && iconNode != null -> {
                    node["icon"] = iconNode
                    iconHandled = true
                }
                iconSlotKind == null &&
                    adapter.isStringProperty(iconPropDef) &&
                    adapter.isEnumAccepted(iconPropDef, icon.trim()) -> {
                    node["icon"] = JsonPrimitive(icon.trim())
                    iconHandled = true
                }
            }
        }

        val slot = adapter.childSlotOf(sel.catalogId, sel.componentName)
        if (slot != null) {
            val childTxt = adapter.buildTextNode(label, id = "${id}_txt")
            if (childTxt != null) {
                val contentKids =
                    if (!iconHandled && iconNode != null) listOf(iconNode, childTxt)
                    else listOf(childTxt)
                node[slot.first] =
                    if (slot.second == "ChildList") {
                        JsonArray(contentKids)
                    } else if (contentKids.size > 1) {
                        val rowSel = adapter.selectHorizontalContainer()
                        if (rowSel != null) {
                            ctx.childWrapNode(rowSel, "${id}_row", children = contentKids)
                                ?: childTxt
                        } else childTxt
                    } else {
                        childTxt
                    }
            }
        } else {
            adapter.labelPropertyOf(sel.catalogId, sel.componentName)?.let { lblProp ->
                node[lblProp] = JsonPrimitive(label)
            }
        }
        adapter.fillMissingRequiredPrimitives(sel.catalogId, sel.componentName, node)
        return JsonObject(node)
    }

    fun buildOverlay(
        prefix: String,
        sec: SemanticSection.Overlay,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val adapter = ctx.adapter
        val ovSel =
            adapter.select("overlay", setOf("dialog_overlay"))
                ?: adapter.select("overlay")
                ?: return null
        val def =
            adapter.schemaIndex.definitionOf(ovSel.catalogId, ovSel.componentName) ?: return null
        val confirmText = sec.confirmLabel?.takeIf { it.isNotBlank() } ?: "OK"
        val confirmBtn =
            buildButton(
                "${prefix}_ov_confirm",
                confirmText,
                "primary",
                submitsForm = false,
                ctx = ctx,
            )

        val node = LinkedHashMap<String, JsonElement>(8)
        node["id"] = JsonPrimitive("${prefix}_overlay")
        node["component"] = JsonPrimitive(ovSel.componentName)
        if (ovSel.catalogId != adapter.primaryCatalogId) {
            node["@catalogId"] = JsonPrimitive(ovSel.catalogId)
        }
        if ("trigger" in def.properties) {
            adapter.buildTextNode(sec.triggerLabel, id = "${prefix}_ov_trig")?.let {
                node["trigger"] = it
            }
        }

        val titleSlot =
            adapter.schemaIndex.slotKindOf(ovSel.catalogId, ovSel.componentName, "title")
        val textSlot = adapter.schemaIndex.slotKindOf(ovSel.catalogId, ovSel.componentName, "text")
        val confirmSlot =
            adapter.schemaIndex.slotKindOf(ovSel.catalogId, ovSel.componentName, "confirmButton")
        val contentSlot =
            listOf("content", "sheet", "child").firstOrNull {
                adapter.schemaIndex.slotKindOf(ovSel.catalogId, ovSel.componentName, it) != null
            }

        if (titleSlot != null) {
            adapter.buildTextNode(sec.title, variant = "h3", id = "${prefix}_ov_title")?.let {
                node["title"] = if (titleSlot == "ChildList") JsonArray(listOf(it)) else it
            }
        } else if ("title" in def.properties) {
            node["title"] = JsonPrimitive(sec.title)
        }

        if (textSlot != null && sec.body.isNotBlank()) {
            adapter.buildTextNode(sec.body, variant = "body", id = "${prefix}_ov_text")?.let {
                node["text"] = if (textSlot == "ChildList") JsonArray(listOf(it)) else it
            }
        } else if ("message" in def.properties) {
            node["message"] = JsonPrimitive(sec.body)
        }

        if (confirmSlot != null && confirmBtn != null) {
            node["confirmButton"] =
                if (confirmSlot == "ChildList") JsonArray(listOf(confirmBtn)) else confirmBtn
        } else if ("confirmLabel" in def.properties) {
            node["confirmLabel"] = JsonPrimitive(confirmText)
            if ("onConfirm" in def.properties) {
                node["onConfirm"] =
                    JsonObject(
                        mapOf(
                            "event" to
                                JsonObject(
                                    mapOf("name" to JsonPrimitive(ctx.nextActionId("confirm")))
                                )
                        )
                    )
            }
        }

        if (contentSlot != null) {
            val contentKids = buildList {
                adapter
                    .buildTextNode(sec.title, variant = "h3", id = "${prefix}_ov_hdr")
                    ?.let(::add)
                if (sec.body.isNotBlank()) {
                    adapter
                        .buildTextNode(sec.body, variant = "body", id = "${prefix}_ov_body")
                        ?.let(::add)
                }
                if (confirmBtn != null) add(confirmBtn)
            }
            if (contentKids.isNotEmpty()) {
                val slotKind =
                    adapter.schemaIndex.slotKindOf(
                        ovSel.catalogId,
                        ovSel.componentName,
                        contentSlot,
                    )
                node[contentSlot] =
                    if (slotKind == "ChildList") {
                        JsonArray(contentKids)
                    } else if (contentKids.size > 1) {
                        val vSel = adapter.selectVerticalContainer(scrollable = false)
                        if (vSel != null) {
                            ctx.childWrapNode(vSel, "${prefix}_ov_col", children = contentKids)
                                ?: contentKids.first()
                        } else contentKids.first()
                    } else {
                        contentKids.first()
                    }
            }
        }
        adapter.fillMissingRequiredPrimitives(ovSel.catalogId, ovSel.componentName, node)
        return JsonObject(node)
    }

    private fun selectActionComponent(
        adapter: SemanticCatalogAdapter,
        emphasis: String,
        disabled: Boolean,
    ): ComponentSelection? {
        val trait =
            when (emphasis) {
                "secondary" -> "secondary_action"
                "tertiary" -> "tertiary_action"
                else -> "primary_action"
            }
        val preferred = adapter.select("action", setOf(trait)) ?: adapter.select("action")
        if (!disabled) return preferred
        if (preferred != null && supportsDisabledProp(adapter, preferred)) return preferred
        for (cid in adapter.catalogIds) {
            for (req in listOf(setOf(trait), emptySet())) {
                for (name in adapter.reasoner.resolveRole("action", cid, req)) {
                    val cand = ComponentSelection(cid, name, adapter.reasoner.ontologyOf(name, cid))
                    if (supportsDisabledProp(adapter, cand)) return cand
                }
            }
        }
        return preferred
    }

    private fun supportsDisabledProp(
        adapter: SemanticCatalogAdapter,
        sel: ComponentSelection,
    ): Boolean {
        val props =
            adapter.schemaIndex.definitionOf(sel.catalogId, sel.componentName)?.properties
                ?: return false
        return "enabled" in props || "disabled" in props
    }

    private fun buildIconNode(id: String, token: String, ctx: SemanticSynthContext): JsonObject? {
        val (sel, tokenProp) = ctx.selectIconWithToken(token) ?: return null
        val node = LinkedHashMap<String, JsonElement>(4)
        node["id"] = JsonPrimitive(id)
        node["component"] = JsonPrimitive(sel.componentName)
        if (sel.catalogId != ctx.adapter.primaryCatalogId) {
            node["@catalogId"] = JsonPrimitive(sel.catalogId)
        }
        node[tokenProp] = JsonPrimitive(token.trim())
        ctx.adapter.fillMissingRequiredPrimitives(sel.catalogId, sel.componentName, node)
        return JsonObject(node)
    }
}
