package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.ontology.ComponentSelection
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Lowers specialized & trait-gated [SemanticSection] blocks (`Content`, `Actions`, `Tabs`,
 * `Overlay`, `Model3D`, `Chart`, `Markdown`, `McpApp`, `XrOrbiter`) to Nested Structure IR.
 */
internal object SemanticSpecializedBuilders {

    fun buildContent(
        prefix: String,
        sec: SemanticSection.Content,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val kids = ArrayList<JsonObject>(4)
        sec.body
            ?.takeIf { it.isNotBlank() }
            ?.let { b ->
                ctx.adapter
                    .buildTextNode(b, variant = "body", id = "${prefix}_body")
                    ?.let(kids::add)
            }
        sec.imageUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { url ->
                ctx.adapter.select("display", setOf("media_image"))?.let { img ->
                    val def = ctx.adapter.schemaIndex.definitionOf(img.catalogId, img.componentName)
                    val n = LinkedHashMap<String, JsonElement>()
                    n["id"] = JsonPrimitive("${prefix}_img")
                    n["component"] = JsonPrimitive(img.componentName)
                    if (img.catalogId != ctx.adapter.primaryCatalogId)
                        n["@catalogId"] = JsonPrimitive(img.catalogId)
                    n["url"] = JsonPrimitive(url)
                    val desiredVariant =
                        if (ctx.screenKind == "hero") "largeFeature" else "mediumFeature"
                    def?.properties?.get("variant")?.let { vDef ->
                        if (ctx.adapter.isEnumAccepted(vDef, desiredVariant)) {
                            n["variant"] = JsonPrimitive(desiredVariant)
                        }
                    }
                    sec.caption
                        ?.takeIf { it.isNotBlank() }
                        ?.let {
                            n["description"] = JsonPrimitive(it)
                        }
                    ctx.adapter.fillMissingRequiredPrimitives(img.catalogId, img.componentName, n)
                    kids.add(JsonObject(n))
                }
            }
        sec.videoUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { url ->
                ctx.adapter.select("display", setOf("media_video"))?.let { vid ->
                    val n = LinkedHashMap<String, JsonElement>()
                    n["id"] = JsonPrimitive("${prefix}_vid")
                    n["component"] = JsonPrimitive(vid.componentName)
                    if (vid.catalogId != ctx.adapter.primaryCatalogId)
                        n["@catalogId"] = JsonPrimitive(vid.catalogId)
                    n["url"] = JsonPrimitive(url)
                    ctx.adapter.fillMissingRequiredPrimitives(vid.catalogId, vid.componentName, n)
                    kids.add(JsonObject(n))
                }
            }
        sec.audioUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { url ->
                ctx.adapter.select("display", setOf("media_audio"))?.let { aud ->
                    val n = LinkedHashMap<String, JsonElement>()
                    n["id"] = JsonPrimitive("${prefix}_aud")
                    n["component"] = JsonPrimitive(aud.componentName)
                    if (aud.catalogId != ctx.adapter.primaryCatalogId)
                        n["@catalogId"] = JsonPrimitive(aud.catalogId)
                    n["url"] = JsonPrimitive(url)
                    sec.caption?.let { n["description"] = JsonPrimitive(it) }
                    ctx.adapter.fillMissingRequiredPrimitives(aud.catalogId, aud.componentName, n)
                    kids.add(JsonObject(n))
                }
            }
        if (kids.isEmpty()) return null
        if (ctx.screenKind == "detail" || ctx.screenKind == "hero") {
            ctx.wrapInCardIfSupported("${prefix}_content_card", kids)?.let {
                return it
            }
        }
        if (kids.size == 1) return kids[0]
        val vSel = ctx.adapter.selectVerticalContainer(scrollable = false) ?: return kids[0]
        return ctx.childWrapNode(vSel, "${prefix}_content", children = kids) ?: kids[0]
    }

    fun buildTabs(
        prefix: String,
        sec: SemanticSection.Tabs,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        if (sec.tabs.isEmpty()) return null
        val navSel =
            ctx.adapter.catalogIds
                .asSequence()
                .flatMap { cid ->
                    ctx.adapter.reasoner
                        .resolveRole("navigation", cid, setOf("has_children"))
                        .asSequence()
                        .mapNotNull { name ->
                            val d = ctx.adapter.schemaIndex.definitionOf(cid, name)
                            if (d != null && "tabs" in d.properties) {
                                ComponentSelection(
                                    cid,
                                    name,
                                    ctx.adapter.reasoner.ontologyOf(name, cid),
                                ) to d
                            } else {
                                null
                            }
                        }
                }
                .firstOrNull()
                ?.first ?: return null
        val def =
            ctx.adapter.schemaIndex.definitionOf(navSel.catalogId, navSel.componentName)
                ?: return null
        val vSel = ctx.adapter.selectVerticalContainer(scrollable = false)
        if ("tabs" in def.properties) {
            val tabsArr =
                sec.tabs.mapIndexed { tIdx, tab ->
                    val cardKids =
                        tab.items.mapIndexedNotNull { cIdx, item ->
                            ctx.adapter.buildTextNode(
                                "${item.title}: ${item.body}",
                                id = "${prefix}_t_${tIdx}_c_$cIdx",
                            )
                        }
                    val childNode =
                        when {
                            cardKids.size > 1 && vSel != null ->
                                ctx.childWrapNode(
                                    vSel,
                                    "${prefix}_t_${tIdx}_body",
                                    children = cardKids,
                                ) ?: cardKids[0]
                            cardKids.isNotEmpty() -> cardKids[0]
                            else ->
                                ctx.adapter.buildTextNode(
                                    tab.title,
                                    id = "${prefix}_t_${tIdx}_empty",
                                ) ?: return null
                        }
                    JsonObject(mapOf("title" to JsonPrimitive(tab.title), "child" to childNode))
                }
            val out = LinkedHashMap<String, JsonElement>(5)
            out["id"] = JsonPrimitive("${prefix}_tabs")
            out["component"] = JsonPrimitive(navSel.componentName)
            if (navSel.catalogId != ctx.adapter.primaryCatalogId) {
                out["@catalogId"] = JsonPrimitive(navSel.catalogId)
            }
            out["tabs"] = JsonArray(tabsArr)
            ctx.adapter.fillMissingRequiredPrimitives(navSel.catalogId, navSel.componentName, out)
            return JsonObject(out)
        }
        val firstCard =
            sec.tabs.firstOrNull()?.items?.firstOrNull()?.let {
                ctx.adapter.buildTextNode("${it.title}: ${it.body}", id = "${prefix}_tab_body")
            }
        return firstCard
            ?: ctx.adapter.buildTextNode(sec.tabs.first().title, id = "${prefix}_tab_lbl")
    }

    fun buildModel3d(
        prefix: String,
        sec: SemanticSection.Model3D,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val sel = ctx.adapter.select("embed", setOf("model3d")) ?: return null
        val node = LinkedHashMap<String, JsonElement>(5)
        node["id"] = JsonPrimitive("${prefix}_m3d")
        node["component"] = JsonPrimitive(sel.componentName)
        if (sel.catalogId != ctx.adapter.primaryCatalogId)
            node["@catalogId"] = JsonPrimitive(sel.catalogId)
        node["src"] = JsonPrimitive(sec.src)
        sec.alt?.takeIf { it.isNotBlank() }?.let { node["alt"] = JsonPrimitive(it) }
        ctx.adapter.fillMissingRequiredPrimitives(sel.catalogId, sel.componentName, node)
        return JsonObject(node)
    }

    fun buildChart(
        prefix: String,
        sec: SemanticSection.Chart,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val trait =
            when (sec.chartKind) {
                "line" -> "line_chart"
                "pie" -> "pie_chart"
                "sparkline" -> "sparkline"
                else -> "bar_chart"
            }
        val sel =
            ctx.adapter.select("display", setOf(trait))
                ?: ctx.adapter.select("display", setOf("bar_chart"))
                ?: return null
        val def =
            ctx.adapter.schemaIndex.definitionOf(sel.catalogId, sel.componentName) ?: return null
        val labels = JsonArray(sec.series.map { JsonPrimitive(it.label) })
        val nums = JsonArray(sec.series.map { JsonPrimitive(it.value) })
        val node = LinkedHashMap<String, JsonElement>(6)
        node["id"] = JsonPrimitive("${prefix}_chart")
        node["component"] = JsonPrimitive(sel.componentName)
        if (sel.catalogId != ctx.adapter.primaryCatalogId)
            node["@catalogId"] = JsonPrimitive(sel.catalogId)
        node["label"] = JsonPrimitive(sec.title)
        if ("categories" in def.properties) node["categories"] = labels
        if ("xLabels" in def.properties) node["xLabels"] = labels
        if ("series" in def.properties) {
            node["series"] =
                JsonArray(
                    listOf(JsonObject(mapOf("name" to JsonPrimitive(sec.title), "values" to nums)))
                )
        }
        if ("slices" in def.properties) {
            node["slices"] =
                JsonArray(
                    sec.series.map { pt ->
                        JsonObject(
                            mapOf(
                                "label" to JsonPrimitive(pt.label),
                                "value" to JsonPrimitive(pt.value),
                            )
                        )
                    }
                )
        }
        if ("values" in def.properties) node["values"] = nums
        ctx.adapter.fillMissingRequiredPrimitives(sel.catalogId, sel.componentName, node)
        return JsonObject(node)
    }

    fun buildMarkdown(
        prefix: String,
        sec: SemanticSection.Markdown,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val sel = ctx.adapter.select("display", setOf("markdown")) ?: return null
        val node = LinkedHashMap<String, JsonElement>(4)
        node["id"] = JsonPrimitive("${prefix}_md")
        node["component"] = JsonPrimitive(sel.componentName)
        if (sel.catalogId != ctx.adapter.primaryCatalogId)
            node["@catalogId"] = JsonPrimitive(sel.catalogId)
        node["text"] = JsonPrimitive(sec.text)
        ctx.adapter.fillMissingRequiredPrimitives(sel.catalogId, sel.componentName, node)
        return JsonObject(node)
    }

    fun buildMcpApp(
        prefix: String,
        sec: SemanticSection.McpApp,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val sel = ctx.adapter.select("embed", setOf("mcp_app")) ?: return null
        val node = LinkedHashMap<String, JsonElement>(5)
        node["id"] = JsonPrimitive("${prefix}_mcp")
        node["component"] = JsonPrimitive(sel.componentName)
        if (sel.catalogId != ctx.adapter.primaryCatalogId)
            node["@catalogId"] = JsonPrimitive(sel.catalogId)
        node["title"] = JsonPrimitive(sec.title)
        node["htmlContent"] = JsonPrimitive(sec.htmlContent)
        // Security D20: never synthesize permissive permissions, allowedTools, allowedFunctions, or
        // csp
        return JsonObject(node)
    }

    fun buildXrOrbiter(
        prefix: String,
        sec: SemanticSection.XrOrbiter,
        ctx: SemanticSynthContext,
    ): JsonObject? {
        val sel = ctx.adapter.select("container", setOf("xr_orbiter")) ?: return null
        val def =
            ctx.adapter.schemaIndex.definitionOf(sel.catalogId, sel.componentName) ?: return null
        val child =
            ctx.adapter.buildTextNode(sec.childTitle.ifBlank { "Panel" }, id = "${prefix}_xr_child")
        val node = LinkedHashMap<String, JsonElement>(5)
        node["id"] = JsonPrimitive("${prefix}_xr")
        node["component"] = JsonPrimitive(sel.componentName)
        if (sel.catalogId != ctx.adapter.primaryCatalogId)
            node["@catalogId"] = JsonPrimitive(sel.catalogId)
        if ("edge" in def.properties) node["edge"] = JsonPrimitive(sec.edge)
        val childSlot = ctx.adapter.childSlotOf(sel.catalogId, sel.componentName)?.first ?: "child"
        if (child != null) node[childSlot] = child
        ctx.adapter.fillMissingRequiredPrimitives(sel.catalogId, sel.componentName, node)
        return JsonObject(node)
    }

    fun defaultFieldJson(field: SemanticField): JsonElement {
        val raw = field.defaultValue?.content?.takeIf { it.isNotBlank() }
        return when (field.kind) {
            "toggle",
            "checkbox" -> JsonPrimitive(raw.equals("true", ignoreCase = true))
            "slider" -> JsonPrimitive(raw?.toDoubleOrNull() ?: parseRange(field.range).first)
            "choice" ->
                JsonArray(listOf(JsonPrimitive(raw ?: field.options.firstOrNull().orEmpty())))
            else -> JsonPrimitive(raw.orEmpty())
        }
    }

    fun parseRange(raw: String?): Pair<Double, Double> {
        if (raw.isNullOrBlank()) return 0.0 to 100.0
        val parts = raw.split("..")
        if (parts.size == 2) {
            val min = parts[0].trim().toDoubleOrNull()
            val max = parts[1].trim().toDoubleOrNull()
            if (min != null && max != null && min <= max) return min to max
        }
        return 0.0 to 100.0
    }
}
