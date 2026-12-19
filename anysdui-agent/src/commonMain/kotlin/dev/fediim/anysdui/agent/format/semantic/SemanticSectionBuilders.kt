package dev.fediim.anysdui.agent.format.semantic

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Lowers core and trait-gated [SemanticSection] blocks to deterministic-ID Nested Structure IR. */
internal object SemanticSectionBuilders {

    fun buildCoreSection(
        secIdx: Int,
        sec: SemanticSection,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val prefix = "sec_${secIdx}"
        return when (sec) {
            is SemanticSection.Header -> buildHeader(prefix, sec, ctx)
            is SemanticSection.Fields -> buildFields(prefix, sec, ctx)
            is SemanticSection.Metrics -> buildMetrics(prefix, sec, ctx)
            is SemanticSection.ListBlock -> buildList(prefix, sec, ctx)
            is SemanticSection.Content -> SemanticSpecializedBuilders.buildContent(prefix, sec, ctx)
            is SemanticSection.Actions ->
                SemanticActionOverlayBuilders.buildActions(prefix, sec, ctx)
            is SemanticSection.Tabs -> SemanticSpecializedBuilders.buildTabs(prefix, sec, ctx)
            is SemanticSection.Overlay ->
                SemanticActionOverlayBuilders.buildOverlay(prefix, sec, ctx)
            is SemanticSection.Model3D -> SemanticSpecializedBuilders.buildModel3d(prefix, sec, ctx)
            is SemanticSection.Chart -> SemanticSpecializedBuilders.buildChart(prefix, sec, ctx)
            is SemanticSection.Markdown ->
                SemanticSpecializedBuilders.buildMarkdown(prefix, sec, ctx)
            is SemanticSection.McpApp -> SemanticSpecializedBuilders.buildMcpApp(prefix, sec, ctx)
            is SemanticSection.XrOrbiter ->
                SemanticSpecializedBuilders.buildXrOrbiter(prefix, sec, ctx)
            else -> null
        }
    }

    private fun buildHeader(
        prefix: String,
        sec: SemanticSection.Header,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val kids = ArrayList<JsonObject>(4)
        sec.avatarUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { url ->
                ctx.adapter.select("display", setOf("media_image"))?.let { img ->
                    val def = ctx.adapter.schemaIndex.definitionOf(img.catalogId, img.componentName)
                    val node = LinkedHashMap<String, JsonElement>()
                    node["id"] = JsonPrimitive("${prefix}_avatar")
                    node["component"] = JsonPrimitive(img.componentName)
                    if (img.catalogId != ctx.adapter.primaryCatalogId)
                        node["@catalogId"] = JsonPrimitive(img.catalogId)
                    node["url"] = JsonPrimitive(url)
                    def?.properties?.get("variant")?.let { vDef ->
                        if (ctx.adapter.isEnumAccepted(vDef, "avatar")) {
                            node["variant"] = JsonPrimitive("avatar")
                        }
                    }
                    ctx.adapter.fillMissingRequiredPrimitives(
                        img.catalogId,
                        img.componentName,
                        node,
                    )
                    kids.add(JsonObject(node))
                }
            }
        ctx.adapter.buildTextNode(sec.title, variant = "h2", id = "${prefix}_hdr")?.let(kids::add)
        sec.subtitle
            ?.takeIf { it.isNotBlank() }
            ?.let { sub ->
                ctx.adapter
                    .buildTextNode(sub, variant = "body", id = "${prefix}_sub")
                    ?.let(kids::add)
            }
        sec.badge
            ?.takeIf { it.isNotBlank() }
            ?.let { badge ->
                ctx.adapter
                    .buildTextNode(badge, variant = "caption", id = "${prefix}_badge")
                    ?.let(kids::add)
            }
        if (kids.isEmpty()) return null
        val wrapInCard =
            ctx.screenKind == "detail" || ctx.screenKind == "hero" || !sec.avatarUrl.isNullOrBlank()
        if (wrapInCard) {
            ctx.wrapInCardIfSupported("${prefix}_hdr_card", kids)?.let {
                return it
            }
        }
        if (kids.size == 1) return kids[0]
        val vSel = ctx.adapter.selectVerticalContainer(scrollable = false) ?: return kids[0]
        return ctx.childWrapNode(vSel, "${prefix}_hdr_col", children = kids) ?: kids[0]
    }

    private fun buildFields(
        prefix: String,
        sec: SemanticSection.Fields,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val nodes = ArrayList<JsonObject>(sec.fields.size + 1)
        sec.title
            ?.takeIf { it.isNotBlank() }
            ?.let { t ->
                ctx.adapter
                    .buildTextNode(t, variant = "h3", id = "${prefix}_title")
                    ?.let(nodes::add)
            }
        sec.fields.forEachIndexed { idx, field ->
            buildFieldNode("${prefix}_f_$idx", field, ctx)?.let(nodes::add)
        }
        if (nodes.isEmpty()) return null
        if (nodes.size == 1) return nodes[0]
        val vSel = ctx.adapter.selectVerticalContainer(scrollable = false) ?: return nodes[0]
        return ctx.childWrapNode(vSel, "${prefix}_fields", children = nodes) ?: nodes[0]
    }

    private fun buildFieldNode(
        id: String,
        field: SemanticField,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val adapter = ctx.adapter
        val trait =
            when (field.kind) {
                "toggle" -> "toggle_input"
                "checkbox" -> "checkbox_input"
                "slider" -> "slider_input"
                "choice" -> "choice_input"
                "date",
                "datetime" -> "date_input"
                else -> "text_input"
            }
        val expectedValType =
            when (field.kind) {
                "toggle",
                "checkbox" -> "boolean"
                "slider" -> "number"
                "choice" -> "stringList"
                else -> "string"
            }
        val sel =
            (if (field.required) {
                selectCheckableInput(adapter, ctx, trait, expectedValType)
            } else null)
                ?: adapter.select("input", requiredTraits = setOf(trait))
                ?: adapter.select("input", valueType = expectedValType)
                ?: adapter.select("input")
                ?: return null
        val def = adapter.schemaIndex.definitionOf(sel.catalogId, sel.componentName) ?: return null
        val pointer = "/fields/${field.id}"
        ctx.fieldPaths[field.id] = pointer
        val initVal = SemanticSpecializedBuilders.defaultFieldJson(field)
        ctx.initDataPath(pointer, initVal)

        val compNode = LinkedHashMap<String, JsonElement>(8)
        compNode["id"] = JsonPrimitive(id)
        compNode["component"] = JsonPrimitive(sel.componentName)
        if (sel.catalogId != adapter.primaryCatalogId)
            compNode["@catalogId"] = JsonPrimitive(sel.catalogId)

        val valueProp =
            listOf("value", "checked", "selected", "values").firstOrNull { it in def.properties }
        if (valueProp != null) {
            compNode[valueProp] = JsonObject(mapOf("\$bind" to JsonPrimitive(pointer)))
        }
        field.placeholder
            ?.takeIf { it.isNotBlank() && "placeholder" in def.properties }
            ?.let { ph ->
                compNode["placeholder"] = JsonPrimitive(ph)
            }
        if ("options" in def.properties) {
            val opts = field.options.ifEmpty { listOf("Option A", "Option B") }
            val propDef = def.properties.getValue("options")
            val itemsObj = propDef.schema?.get("items") as? JsonObject
            val expectsObject = itemsObj?.get("properties") != null
            compNode["options"] =
                if (expectsObject) {
                    JsonArray(
                        opts.map { o ->
                            JsonObject(
                                mapOf(
                                    "label" to JsonPrimitive(o),
                                    "value" to JsonPrimitive(o.lowercase().replace(' ', '_')),
                                )
                            )
                        }
                    )
                } else {
                    JsonArray(opts.map(::JsonPrimitive))
                }
        }
        val minDef = def.properties["min"]
        val maxDef = def.properties["max"]
        if (
            (minDef != null && adapter.isNumProperty(minDef)) ||
                (maxDef != null && adapter.isNumProperty(maxDef))
        ) {
            val (minV, maxV) = SemanticSpecializedBuilders.parseRange(field.range)
            if (minDef != null && adapter.isNumProperty(minDef))
                compNode["min"] = JsonPrimitive(minV)
            if (maxDef != null && adapter.isNumProperty(maxDef))
                compNode["max"] = JsonPrimitive(maxV)
        }
        if (field.kind == "date" || field.kind == "datetime") {
            if ("enableDate" in def.properties) compNode["enableDate"] = JsonPrimitive(true)
            if (field.kind == "datetime" && "enableTime" in def.properties) {
                compNode["enableTime"] = JsonPrimitive(true)
            }
        }
        adapter.eventPropertyOf(sel.catalogId, sel.componentName)?.let { evProp ->
            if (evProp in def.required) {
                compNode[evProp] =
                    JsonObject(
                        mapOf(
                            "event" to
                                JsonObject(mapOf("name" to JsonPrimitive("update_${field.id}")))
                        )
                    )
            }
        }

        if (
            field.required &&
                "@checks" in def.properties &&
                ctx.hasFunction(sel.catalogId, "required")
        ) {
            val cond =
                JsonObject(
                    mapOf(
                        "@call" to JsonPrimitive("required"),
                        "args" to
                            JsonObject(
                                mapOf(
                                    "value" to JsonObject(mapOf("@path" to JsonPrimitive(pointer)))
                                )
                            ),
                    )
                )
            compNode["@checks"] =
                JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "condition" to cond,
                                "message" to JsonPrimitive("${field.label} is required"),
                            )
                        )
                    )
                )
        }
        val labelProp = adapter.labelPropertyOf(sel.catalogId, sel.componentName)
        if (labelProp != null) {
            compNode[labelProp] = JsonPrimitive(field.label)
            adapter.fillMissingRequiredPrimitives(sel.catalogId, sel.componentName, compNode)
            return JsonObject(compNode)
        }

        adapter.fillMissingRequiredPrimitives(sel.catalogId, sel.componentName, compNode)
        val lblNode =
            adapter.buildTextNode(field.label, variant = "body", id = "${id}_lbl", weight = 1)
        val row =
            if (field.kind in setOf("toggle", "checkbox")) adapter.selectHorizontalContainer()
            else null
        if (row != null && lblNode != null) {
            return ctx.childWrapNode(
                row,
                "${id}_wrap",
                children = listOf(lblNode, JsonObject(compNode)),
            )
        }
        val col = adapter.selectVerticalContainer(scrollable = false)
        if (col != null && lblNode != null) {
            val plainLbl =
                adapter.buildTextNode(field.label, variant = "caption", id = "${id}_lbl") ?: lblNode
            return ctx.childWrapNode(
                col,
                "${id}_wrap",
                children = listOf(plainLbl, JsonObject(compNode)),
            )
        }
        return JsonObject(compNode)
    }

    private fun buildMetrics(
        prefix: String,
        sec: SemanticSection.Metrics,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        if (sec.items.isEmpty()) return null
        val cards =
            sec.items.mapIndexedNotNull { idx, item ->
                val kids = ArrayList<JsonObject>(3)
                ctx.adapter
                    .buildTextNode(item.label, variant = "caption", id = "${prefix}_m_${idx}_l")
                    ?.let(kids::add)
                ctx.adapter
                    .buildTextNode(item.value, variant = "h3", id = "${prefix}_m_${idx}_v")
                    ?.let(kids::add)
                item.trend
                    ?.takeIf { it.isNotBlank() }
                    ?.let { tr ->
                        ctx.adapter
                            .buildTextNode(tr, variant = "caption", id = "${prefix}_m_${idx}_t")
                            ?.let(kids::add)
                    }
                if (kids.isEmpty()) return@mapIndexedNotNull null
                ctx.wrapInCardIfSupported(
                    id = "${prefix}_m_$idx",
                    children = kids,
                    extra = mapOf("weight" to JsonPrimitive(1)),
                )
                    ?: run {
                        val vSel = ctx.adapter.selectVerticalContainer(scrollable = false)
                        if (vSel != null && kids.size > 1) {
                            ctx.childWrapNode(vSel, "${prefix}_m_${idx}_col", children = kids)
                                ?: kids[0]
                        } else kids[0]
                    }
            }
        if (cards.isEmpty()) return null
        val rowSel = ctx.adapter.selectHorizontalContainer()
        if (rowSel != null && cards.size > 1) {
            return ctx.childWrapNode(rowSel, "${prefix}_metrics", children = cards)
        }
        val colSel = ctx.adapter.selectVerticalContainer(scrollable = false) ?: return cards[0]
        return if (cards.size == 1) cards[0]
        else ctx.childWrapNode(colSel, "${prefix}_metrics", children = cards)
    }

    private fun buildList(
        prefix: String,
        sec: SemanticSection.ListBlock,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val vSel = ctx.adapter.selectVerticalContainer(scrollable = false) ?: return null
        val pointer = if (sec.dataPath.startsWith("/")) sec.dataPath else "/${sec.dataPath}"
        ctx.listPaths.add(pointer)
        val initialItems =
            JsonArray(
                sec.sampleItems.mapIndexed { i, it ->
                    val map = LinkedHashMap<String, JsonElement>(4)
                    map[sec.titlePath] = JsonPrimitive(it.title)
                    sec.subtitlePath?.let { sp -> map[sp] = JsonPrimitive(it.subtitle ?: it.title) }
                    if (sec.checkable) map["checked"] = JsonPrimitive(i == 0)
                    JsonObject(map)
                }
            )
        ctx.initDataPath(pointer, initialItems)

        val itemKids = ArrayList<JsonObject>(3)
        if (sec.checkable) {
            ctx.adapter.select("input", setOf("checkbox_input"))?.let { cb ->
                val def = ctx.adapter.schemaIndex.definitionOf(cb.catalogId, cb.componentName)
                if (def != null) {
                    val cnode = LinkedHashMap<String, JsonElement>()
                    cnode["id"] = JsonPrimitive("${prefix}_item_cb")
                    cnode["component"] = JsonPrimitive(cb.componentName)
                    if (cb.catalogId != ctx.adapter.primaryCatalogId)
                        cnode["@catalogId"] = JsonPrimitive(cb.catalogId)
                    if ("label" in def.properties)
                        cnode["label"] = JsonObject(mapOf("@path" to JsonPrimitive(sec.titlePath)))
                    if ("value" in def.properties)
                        cnode["value"] = JsonObject(mapOf("@path" to JsonPrimitive("checked")))
                    ctx.adapter.fillMissingRequiredPrimitives(cb.catalogId, cb.componentName, cnode)
                    itemKids.add(JsonObject(cnode))
                }
            }
        }
        if (itemKids.isEmpty()) {
            ctx.adapter.selectDisplay()?.let { (dsel, dprop) ->
                val t = LinkedHashMap<String, JsonElement>()
                t["id"] = JsonPrimitive("${prefix}_item_title")
                t["component"] = JsonPrimitive(dsel.componentName)
                if (dsel.catalogId != ctx.adapter.primaryCatalogId)
                    t["@catalogId"] = JsonPrimitive(dsel.catalogId)
                t[dprop] = JsonObject(mapOf("@path" to JsonPrimitive(sec.titlePath)))
                t["weight"] = JsonPrimitive(1)
                ctx.adapter.fillMissingRequiredPrimitives(dsel.catalogId, dsel.componentName, t)
                itemKids.add(JsonObject(t))
            }
        }
        sec.subtitlePath
            ?.takeIf { it.isNotBlank() }
            ?.let { sp ->
                ctx.adapter.selectDisplay()?.let { (dsel, dprop) ->
                    val st = LinkedHashMap<String, JsonElement>()
                    st["id"] = JsonPrimitive("${prefix}_item_sub")
                    st["component"] = JsonPrimitive(dsel.componentName)
                    if (dsel.catalogId != ctx.adapter.primaryCatalogId)
                        st["@catalogId"] = JsonPrimitive(dsel.catalogId)
                    st[dprop] = JsonObject(mapOf("@path" to JsonPrimitive(sp)))
                    ctx.adapter.fillMissingRequiredPrimitives(
                        dsel.catalogId,
                        dsel.componentName,
                        st,
                    )
                    itemKids.add(JsonObject(st))
                }
            }
        sec.trailingAction
            ?.takeIf { it.isNotBlank() }
            ?.let { actionLabel ->
                SemanticActionOverlayBuilders.buildButton(
                        id = "${prefix}_item_act",
                        label = actionLabel,
                        emphasis = "secondary",
                        submitsForm = false,
                        ctx = ctx,
                    )
                    ?.let(itemKids::add)
            }
        if (itemKids.isEmpty()) return null
        val rowSel = ctx.adapter.selectHorizontalContainer() ?: vSel
        val tpl =
            if (itemKids.size == 1 && sec.trailingAction == null) itemKids[0]
            else ctx.childWrapNode(rowSel, "${prefix}_item_row", children = itemKids) ?: itemKids[0]
        val listSlot =
            ctx.adapter.childListSlotOf(vSel.catalogId, vSel.componentName) ?: return null
        val out = LinkedHashMap<String, JsonElement>()
        out["id"] = JsonPrimitive("${prefix}_list")
        out["component"] = JsonPrimitive(vSel.componentName)
        if (vSel.catalogId != ctx.adapter.primaryCatalogId)
            out["@catalogId"] = JsonPrimitive(vSel.catalogId)
        out[listSlot] = JsonObject(mapOf("path" to JsonPrimitive(pointer), "template" to tpl))
        ctx.adapter.fillMissingRequiredPrimitives(vSel.catalogId, vSel.componentName, out)
        return JsonObject(out)
    }

    private fun selectCheckableInput(
        adapter: SemanticCatalogAdapter,
        ctx: SemanticSynthContext,
        trait: String,
        expectedValType: String,
    ): dev.fediim.anysdui.agent.ontology.ComponentSelection? {
        for (reqTraits in listOf(setOf(trait), emptySet())) {
            for (cid in adapter.catalogIds) {
                if (!ctx.hasFunction(cid, "required")) continue
                val names = adapter.reasoner.resolveRole("input", cid, reqTraits)
                for (name in names) {
                    val ont = adapter.reasoner.ontologyOf(name, cid)
                    if (reqTraits.isEmpty() && ont.valueType != expectedValType) continue
                    val def = adapter.schemaIndex.definitionOf(cid, name) ?: continue
                    if ("@checks" in def.properties) {
                        return dev.fediim.anysdui.agent.ontology.ComponentSelection(cid, name, ont)
                    }
                }
            }
        }
        return null
    }
}
