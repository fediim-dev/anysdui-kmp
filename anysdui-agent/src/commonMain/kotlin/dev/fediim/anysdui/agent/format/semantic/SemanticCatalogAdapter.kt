package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.checkedValidator
import dev.fediim.anysdui.agent.compile.CatalogSchemaIndex
import dev.fediim.anysdui.agent.ontology.ComponentSelection
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.ontology.OntologyReasoner
import dev.fediim.anysdui.agent.validation.STRUCTURAL_KEYS
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Zero-hardcoded ontology & schema capability adapter bridging all 8 vendored catalogs and
 * arbitrary user design systems / overlays into deterministic semantic synthesis.
 */
internal class SemanticCatalogAdapter(
    catalogs: List<RcCatalog>,
    val overlay: OntologyOverlay = OntologyOverlay.EMPTY,
    limits: AgentLimits = AgentLimits(),
) {
    val catalogList: List<RcCatalog> = catalogs.toList()
    val primaryCatalogId: String = catalogList.first().catalogId
    val catalogIds: List<String> = catalogList.map { it.catalogId }
    val catalogsById: Map<String, RcCatalog> = catalogList.associateBy { it.catalogId }
    internal val validators: List<CatalogValidator> = catalogList.map {
        checkedValidator(it, limits)
    }
    val reasoner: OntologyReasoner = OntologyReasoner.fromValidators(validators, limits, overlay)
    val schemaIndex: CatalogSchemaIndex =
        CatalogSchemaIndex(
            validatorsById = validators.associateBy { it.catalogId },
            defaultCatalogId = primaryCatalogId,
            reasoner = reasoner,
            limits = limits,
        )

    val allTraits: Set<String> by lazy {
        buildSet {
            for (cat in catalogList) {
                for (name in cat.components.keys) {
                    addAll(effectiveTraits(cat.catalogId, name))
                }
            }
        }
    }

    val supportedInputKinds: List<String> by lazy {
        INPUT_KIND_SPECS.filter { (_, trait, valueType) ->
                select(role = "input", requiredTraits = setOf(trait), valueType = valueType) !=
                    null || select(role = "input", valueType = valueType) != null
            }
            .map { it.first }
            .ifEmpty {
                if (select(role = "input") != null) listOf("text") else emptyList()
            }
    }

    val supportedChartKinds: List<String> by lazy {
        buildList {
            if ("bar_chart" in allTraits) add("bar")
            if ("line_chart" in allTraits) add("line")
            if ("pie_chart" in allTraits) add("pie")
            if ("sparkline" in allTraits) add("sparkline")
        }
    }

    val uncoveredCustomComponents: List<String> by lazy {
        val covered = coveredPrimaryComponents()
        catalogList
            .first()
            .components
            .keys
            .filter { name ->
                if (name in covered) return@filter false
                schemaIndex.definitionOf(primaryCatalogId, name) ?: return@filter false
                "requires_parent" !in effectiveTraits(primaryCatalogId, name)
            }
            .sorted()
    }

    val hasModel3d: Boolean
        get() = "model3d" in allTraits

    val hasCharts: Boolean
        get() = supportedChartKinds.isNotEmpty()

    val hasMarkdown: Boolean
        get() =
            "markdown" in allTraits &&
                select(role = "display", requiredTraits = setOf("markdown")) != null

    val hasMcpApp: Boolean
        get() = "mcp_app" in allTraits

    val hasXrOrbiter: Boolean
        get() = "xr_orbiter" in allTraits

    val hasImageMedia: Boolean
        get() = "media_image" in allTraits

    val hasVideoMedia: Boolean
        get() = "media_video" in allTraits

    val hasAudioMedia: Boolean
        get() = "media_audio" in allTraits

    val hasTabsSupport: Boolean
        get() = catalogIds.any { cid ->
            reasoner.resolveRole("navigation", cid, setOf("has_children")).any { name ->
                "tabs" in schemaIndex.definitionOf(cid, name)?.properties.orEmpty()
            }
        }

    val hasOverlaySupport: Boolean
        get() = select(role = "overlay") != null

    val hasActionSupport: Boolean
        get() = select(role = "action") != null

    fun hasSynthesizableRoles(): Boolean {
        val primary = catalogList.first()
        if (overlay.catalogs[primary.catalogId]?.overrides?.isNotEmpty() == true) return true
        for (name in primary.components.keys) {
            val role = primary.ontologyOf(name).role
            if (role != null) return true
            val traits = primary.ontologyOf(name).traits
            if (traits.any { it in SPECIALIZED_TRAITS }) return true
        }
        // Unannotated catalog fallback: infer synthesizability from structural/text/input/action
        // props
        for (name in primary.components.keys) {
            val inferred = reasoner.ontologyOf(name, primary.catalogId)
            if (
                inferred.role in
                    setOf("container", "input", "action", "navigation", "overlay", "embed")
            ) {
                return true
            }
            if (
                inferred.role == "display" && primaryTextProperty(primary.catalogId, name) != null
            ) {
                return true
            }
        }
        return false
    }

    fun select(
        role: String,
        requiredTraits: Set<String> = emptySet(),
        preferredTraits: Set<String> = emptySet(),
        valueType: String? = null,
    ): ComponentSelection? =
        reasoner.selectComponent(
            catalogIds = catalogIds,
            role = role,
            requiredTraits = requiredTraits,
            preferredTraits = preferredTraits,
            valueType = valueType,
        )

    fun selectVerticalContainer(scrollable: Boolean = false): ComponentSelection? {
        if (scrollable) {
            select("container", setOf("scrollable", "has_children"))?.let {
                if (childListSlotOf(it.catalogId, it.componentName) != null) return it
            }
        }
        select("container", setOf("vertical_container", "has_children"))?.let {
            if (childListSlotOf(it.catalogId, it.componentName) != null) return it
        }
        for (cid in catalogIds) {
            for (name in reasoner.resolveRole("container", cid, setOf("has_children"))) {
                if (
                    "horizontal_container" !in effectiveTraits(cid, name) &&
                        childListSlotOf(cid, name) != null
                ) {
                    return ComponentSelection(cid, name, reasoner.ontologyOf(name, cid))
                }
            }
        }
        return null
    }

    fun selectHorizontalContainer(): ComponentSelection? {
        select("container", setOf("horizontal_container", "has_children"))?.let {
            if (childListSlotOf(it.catalogId, it.componentName) != null) return it
        }
        for (cid in catalogIds) {
            for (name in reasoner.resolveRole("container", cid, setOf("has_children"))) {
                val lower = name.lowercase()
                if (
                    ("row" in lower || "horizontal" in lower) && childListSlotOf(cid, name) != null
                ) {
                    return ComponentSelection(cid, name, reasoner.ontologyOf(name, cid))
                }
            }
        }
        return null
    }

    fun selectCardContainer(): ComponentSelection? {
        for (req in listOf(setOf("card_container"), setOf("card"))) {
            val sel = select("container", req)
            if (sel != null && childSlotOf(sel.catalogId, sel.componentName) != null) return sel
        }
        return null
    }

    fun selectDisplay(): Pair<ComponentSelection, String>? {
        val candidates = ArrayList<Triple<ComponentSelection, String, Int>>()
        for (cid in catalogIds) {
            for (name in reasoner.resolveRole("display", cid)) {
                val prop = primaryTextProperty(cid, name) ?: continue
                val traits = effectiveTraits(cid, name)
                val ont = reasoner.ontologyOf(name, cid)
                val traitScore =
                    when {
                        "plain_text" in traits -> 0
                        "markdown" in traits -> 20
                        else -> 40
                    }
                val catPenalty = if (cid == primaryCatalogId) 0 else 5
                val nonTextPenalty =
                    if (
                        traits.any {
                            it.startsWith("media_") || it.endsWith("_chart") || it == "sparkline"
                        } || "interactive" in traits
                    ) {
                        50
                    } else {
                        0
                    }
                val def = schemaIndex.definitionOf(cid, name)
                val requiredNonPrimPenalty =
                    if (
                        def != null &&
                            def.required.any { req ->
                                req !in STRUCTURAL_KEYS &&
                                    req != "component" &&
                                    req != prop &&
                                    def.properties[req]?.let {
                                        !isStringProperty(it) &&
                                            !isBoolProperty(it) &&
                                            !isNumProperty(it)
                                    } == true
                            }
                    ) {
                        100
                    } else {
                        0
                    }
                candidates.add(
                    Triple(
                        ComponentSelection(cid, name, ont),
                        prop,
                        traitScore + nonTextPenalty + requiredNonPrimPenalty + catPenalty,
                    )
                )
            }
        }
        return candidates.minByOrNull { it.third }?.let { it.first to it.second }
    }

    fun selectMultiSlotContainer(): Pair<ComponentSelection, List<String>>? {
        for (cid in catalogIds) {
            for (name in reasoner.resolveRole("container", cid, setOf("has_children"))) {
                val def = schemaIndex.definitionOf(cid, name) ?: continue
                val childSlots =
                    def.properties.keys
                        .filter { schemaIndex.slotKindOf(cid, name, it) == "Child" }
                        .sortedWith(compareBy<String>({ it !in def.required }, { it }))
                if (childSlots.size >= 2) {
                    return ComponentSelection(cid, name, reasoner.ontologyOf(name, cid)) to
                        childSlots
                }
            }
        }
        return null
    }

    fun buildTextNode(
        text: String,
        variant: String? = null,
        id: String? = null,
        weight: Int? = null,
    ): JsonObject? {
        val (sel, prop) = selectDisplay() ?: return null
        val def = schemaIndex.definitionOf(sel.catalogId, sel.componentName) ?: return null
        val node = LinkedHashMap<String, JsonElement>(6)
        if (id != null) node["id"] = JsonPrimitive(id)
        node["component"] = JsonPrimitive(sel.componentName)
        if (sel.catalogId != primaryCatalogId) node["@catalogId"] = JsonPrimitive(sel.catalogId)
        node[prop] = JsonPrimitive(text)
        if (
            variant != null &&
                "variant" in def.properties &&
                isEnumAccepted(def.properties.getValue("variant"), variant)
        ) {
            node["variant"] = JsonPrimitive(variant)
        }
        if (weight != null) node["weight"] = JsonPrimitive(weight)
        fillMissingRequiredPrimitives(sel.catalogId, sel.componentName, node)
        return JsonObject(node)
    }

    fun childSlotOf(catalogId: String, compName: String): Pair<String, String>? {
        val def = schemaIndex.definitionOf(catalogId, compName) ?: return null
        val preferred = listOf("children", "content", "child", "sheet")
        for (k in preferred) {
            val kind = schemaIndex.slotKindOf(catalogId, compName, k)
            if (kind != null) return k to kind
        }
        for (k in def.properties.keys) {
            val kind = schemaIndex.slotKindOf(catalogId, compName, k)
            if (kind != null) return k to kind
        }
        return null
    }

    fun childListSlotOf(catalogId: String, compName: String): String? {
        val def = schemaIndex.definitionOf(catalogId, compName) ?: return null
        for (k in listOf("children", "content", "items")) {
            if (schemaIndex.slotKindOf(catalogId, compName, k) == "ChildList") return k
        }
        return def.properties.keys.firstOrNull {
            schemaIndex.slotKindOf(catalogId, compName, it) == "ChildList"
        }
    }

    fun primaryTextProperty(catalogId: String, compName: String): String? {
        val def = schemaIndex.definitionOf(catalogId, compName) ?: return null
        for (candidate in listOf("text", "title", "label", "message", "value")) {
            if (
                candidate in def.properties && isStringProperty(def.properties.getValue(candidate))
            ) {
                return candidate
            }
        }
        return def.properties.entries
            .firstOrNull { (k, p) ->
                k !in STRUCTURAL_KEYS && isStringProperty(p)
            }
            ?.key
    }

    fun eventPropertyOf(catalogId: String, compName: String): String? {
        val def = schemaIndex.definitionOf(catalogId, compName) ?: return null
        for (candidate in listOf("onClick", "action", "onTap", "onAction")) {
            if (candidate in def.properties) return candidate
        }
        return def.properties.keys.firstOrNull {
            val ref = def.properties[it]?.ref.orEmpty()
            ref.endsWith("Action") || it.startsWith("on")
        }
    }

    fun labelPropertyOf(catalogId: String, compName: String): String? {
        val def = schemaIndex.definitionOf(catalogId, compName) ?: return null
        return listOf("label", "title", "text").firstOrNull {
            it in def.properties && isStringProperty(def.properties.getValue(it))
        }
    }

    fun fillMissingRequiredPrimitives(
        catalogId: String,
        compName: String,
        out: MutableMap<String, JsonElement>,
    ) {
        val def = schemaIndex.definitionOf(catalogId, compName) ?: return
        for (req in def.required) {
            if (req in STRUCTURAL_KEYS || req == "component" || req in out) continue
            if (schemaIndex.slotKindOf(catalogId, compName, req) != null) continue
            val p = def.properties[req] ?: continue
            val enumVal = firstEnum(p)
            when {
                enumVal != null -> out[req] = JsonPrimitive(enumVal)
                isStringProperty(p) -> out[req] = JsonPrimitive(req)
                isBoolProperty(p) -> out[req] = JsonPrimitive(false)
                isNumProperty(p) -> out[req] = JsonPrimitive(if (req == "max") 100.0 else 0.0)
            }
        }
    }

    fun isStringProperty(p: CatalogValidator.PropertyDefinition): Boolean {
        val r = p.ref.orEmpty()
        if (r.endsWith("/DynamicString") || r.endsWith("IconName") || r.endsWith("String"))
            return true
        val t = stringOf(p.schema?.get("type"))
        if (t == "string") return true
        return p.schema?.containsKey("enum") == true
    }

    fun isBoolProperty(p: CatalogValidator.PropertyDefinition): Boolean {
        val r = p.ref.orEmpty()
        if (r.endsWith("/DynamicBoolean")) return true
        return stringOf(p.schema?.get("type")) == "boolean"
    }

    fun isNumProperty(p: CatalogValidator.PropertyDefinition): Boolean {
        val r = p.ref.orEmpty()
        if (r.endsWith("/DynamicNumber")) return true
        val t = stringOf(p.schema?.get("type"))
        return t == "number" || t == "integer"
    }

    private fun firstEnum(p: CatalogValidator.PropertyDefinition): String? =
        (p.schema?.get("enum") as? JsonArray)?.firstNotNullOfOrNull { stringOf(it) }

    internal fun isEnumAccepted(p: CatalogValidator.PropertyDefinition, v: String): Boolean {
        val direct = (p.schema?.get("enum") as? JsonArray)?.mapNotNull(::stringOf).orEmpty()
        if (direct.isNotEmpty()) return v in direct
        val union = (p.schema?.get("oneOf") as? JsonArray) ?: (p.schema?.get("anyOf") as? JsonArray)
        val unionEnums =
            union
                ?.flatMap {
                    (it as? JsonObject)
                        ?.get("enum")
                        ?.let { e -> (e as? JsonArray)?.mapNotNull(::stringOf) }
                        .orEmpty()
                }
                .orEmpty()
        return unionEnums.isEmpty() || v in unionEnums
    }

    private fun effectiveRole(cid: String, name: String): String? =
        reasoner.ontologyOf(name, cid).role

    private fun effectiveTraits(cid: String, name: String): Set<String> =
        reasoner.ontologyOf(name, cid).traits

    private fun coveredPrimaryComponents(): Set<String> = buildSet {
        val standardRoles =
            setOf("container", "display", "input", "action", "navigation", "overlay", "feedback")
        for (name in catalogList.first().components.keys) {
            val role = effectiveRole(primaryCatalogId, name)
            val traits = effectiveTraits(primaryCatalogId, name)
            if (role in standardRoles || traits.any { it in SPECIALIZED_TRAITS }) {
                add(name)
            }
        }
    }

    companion object {
        private val SPECIALIZED_TRAITS =
            setOf(
                "model3d",
                "bar_chart",
                "line_chart",
                "pie_chart",
                "sparkline",
                "markdown",
                "mcp_app",
                "xr_orbiter",
            )

        private val INPUT_KIND_SPECS =
            listOf(
                Triple("text", "text_input", "string"),
                Triple("multiline", "multiline_input", "string"),
                Triple("password", "password_input", "string"),
                Triple("email", "text_input", "string"),
                Triple("toggle", "toggle_input", "boolean"),
                Triple("checkbox", "checkbox_input", "boolean"),
                Triple("slider", "slider_input", "number"),
                Triple("choice", "choice_input", "stringList"),
                Triple("date", "date_input", "string"),
                Triple("datetime", "date_input", "string"),
            )
    }
}
