package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Dynamically generates a catalog- and overlay-gated Draft 2020-12 JSON Schema for `ScreenSpec`
 * strictly bounded within provider structured-output complexity caps (`<= 6` `$defs`, `<= 12`
 * unions, `<= 20` optionals, `additionalProperties = false`, acyclic `$defs`).
 *
 * reversible · confirm at the tag gate
 */
object SemanticSpecSchema {

    /**
     * Returns `true` when [catalogs] (primarily [catalogs.first()]) plus [overlay] advertise at
     * least one synthesizable ontology role or trait.
     */
    fun hasSynthesizableRoles(
        catalogs: List<RcCatalog>,
        overlay: OntologyOverlay = OntologyOverlay.EMPTY,
    ): Boolean {
        if (catalogs.isEmpty()) return false
        return SemanticCatalogAdapter(catalogs, overlay).hasSynthesizableRoles()
    }

    /**
     * Builds the strict Draft 2020-12 `ScreenSpec` JSON Schema gated to active [catalogs] and
     * [overlay].
     */
    fun build(
        catalogs: List<RcCatalog>,
        overlay: OntologyOverlay = OntologyOverlay.EMPTY,
        includeRequirements: Boolean = true,
        includeExplanation: Boolean = true,
        includeRefusal: Boolean = false,
        limits: AgentLimits = AgentLimits(),
    ): JsonObject {
        require(catalogs.isNotEmpty()) { "SemanticSpecSchema.build requires at least one catalog." }
        val adapter = SemanticCatalogAdapter(catalogs, overlay, limits)
        val branches = ArrayList<JsonObject>(14)

        // Core blocks
        branches.add(headerBranch(adapter.hasImageMedia))
        if (adapter.supportedInputKinds.isNotEmpty()) branches.add(fieldsBranch())
        branches.add(metricsBranch())
        branches.add(listBranch())
        branches.add(
            contentBranch(
                hasImage = adapter.hasImageMedia,
                hasVideo = adapter.hasVideoMedia,
                hasAudio = adapter.hasAudioMedia,
            )
        )
        if (adapter.hasActionSupport) branches.add(actionsBranch())
        if (adapter.hasTabsSupport) branches.add(tabsBranch())
        if (adapter.hasOverlaySupport) branches.add(overlayBranch())

        // Trait-gated specialized blocks (included ONLY when active catalogs advertise matching
        // traits)
        if (adapter.hasModel3d) branches.add(model3dBranch())
        if (adapter.hasCharts) branches.add(chartBranch(adapter.supportedChartKinds))
        if (adapter.hasMarkdown) branches.add(markdownBranch())
        if (adapter.hasMcpApp) branches.add(mcpAppBranch())
        if (adapter.hasXrOrbiter) branches.add(xrOrbiterBranch())

        // Uncovered custom catalog components (D22) and user OntologyOverlay archetypes (D23)
        val uncovered = adapter.uncoveredCustomComponents
        val archetypes = overlay.archetypes.keys.sorted()
        val needsCustomProp = uncovered.isNotEmpty() || archetypes.isNotEmpty()
        if (uncovered.isNotEmpty()) branches.add(customBranch(uncovered))
        if (archetypes.isNotEmpty()) branches.add(archetypeBranch(archetypes))

        val defs = LinkedHashMap<String, JsonElement>(4)
        defs["Section"] = JsonObject(mapOf("anyOf" to JsonArray(branches)))
        if (adapter.supportedInputKinds.isNotEmpty()) {
            defs["Field"] = fieldDef(adapter.supportedInputKinds)
        }
        if (needsCustomProp) {
            defs["CustomProp"] = customPropDef()
        }

        val rootProps = LinkedHashMap<String, JsonElement>(6)
        val rootReq = ArrayList<String>(5)
        // Visual keys FIRST for immediate streaming first paint
        rootProps["title"] = strSchema("Concise screen title.")
        rootReq.add("title")
        rootProps["kind"] =
            enumSchema(
                listOf("form", "dashboard", "list", "detail", "hero", "workspace"),
                "Primary screen archetype.",
            )
        rootReq.add("kind")
        rootProps["sections"] =
            obj(
                "type" to JsonPrimitive("array"),
                "items" to refObj("#/\$defs/Section"),
                "description" to JsonPrimitive("Ordered semantic sections."),
            )
        rootReq.add("sections")
        // Metadata keys LAST
        if (includeRequirements) {
            rootProps["requirements"] =
                obj(
                    "type" to JsonPrimitive("array"),
                    "items" to strSchema("Key user requirement."),
                )
            rootReq.add("requirements")
        }
        if (includeExplanation) {
            rootProps["explanation"] = strSchema("Short rationale.")
            rootReq.add("explanation")
        }
        if (includeRefusal) {
            rootProps["refusal"] = strSchema("Brief refusal reason only when off-topic.")
        }

        return obj(
            "\$schema" to JsonPrimitive("https://json-schema.org/draft/2020-12/schema"),
            "type" to JsonPrimitive("object"),
            "\$defs" to JsonObject(defs),
            "properties" to JsonObject(rootProps),
            "required" to JsonArray(rootReq.map(::JsonPrimitive)),
            "additionalProperties" to JsonPrimitive(false),
        )
    }

    private fun headerBranch(hasImage: Boolean): JsonObject {
        val props = LinkedHashMap<String, JsonElement>(6)
        props["type"] = constStr("header")
        props["title"] = strSchema("Header headline.")
        props["subtitle"] = strSchema("Subtitle, or \"\" if omitted.")
        props["icon"] = strSchema("Icon token, or \"\" if omitted.")
        if (hasImage) props["avatarUrl"] = strSchema("Avatar URL, or \"\" if omitted.")
        props["badge"] = strSchema("Badge text, or \"\" if omitted.")
        return strictObj(props, props.keys.toList())
    }

    private fun fieldsBranch(): JsonObject =
        strictObj(
            mapOf(
                "type" to constStr("fields"),
                "fields" to
                    obj(
                        "type" to JsonPrimitive("array"),
                        "items" to refObj("#/\$defs/Field"),
                    ),
            ),
            listOf("type", "fields"),
        )

    private fun fieldDef(kinds: List<String>): JsonObject =
        strictObj(
            mapOf(
                "id" to strSchema("Stable camelCase field key."),
                "label" to strSchema("Visible field label."),
                "kind" to enumSchema(kinds, "Semantic input control kind."),
                "placeholder" to strSchema("Input hint, or \"\" if none."),
                "defaultValue" to strSchema("Default value as string, or \"\" if none."),
                "options" to
                    obj(
                        "type" to JsonPrimitive("array"),
                        "items" to strSchema("Choice option."),
                    ),
                "range" to strSchema("Bounds min..max, or \"\" if not ranged."),
                "required" to obj("type" to JsonPrimitive("boolean")),
            ),
            listOf(
                "id",
                "label",
                "kind",
                "placeholder",
                "defaultValue",
                "options",
                "range",
                "required",
            ),
        )

    private fun metricsBranch(): JsonObject {
        val itemSchema =
            strictObj(
                mapOf(
                    "label" to strSchema("Metric label."),
                    "value" to strSchema("Formatted metric value."),
                    "trend" to strSchema("Delta string, or \"\" if omitted."),
                ),
                listOf("label", "value", "trend"),
            )
        return strictObj(
            mapOf(
                "type" to constStr("metrics"),
                "items" to obj("type" to JsonPrimitive("array"), "items" to itemSchema),
            ),
            listOf("type", "items"),
        )
    }

    private fun listBranch(): JsonObject {
        val sampleItem =
            strictObj(
                mapOf(
                    "title" to strSchema("Item title."),
                    "subtitle" to strSchema("Item subtitle."),
                ),
                listOf("title", "subtitle"),
            )
        return strictObj(
            mapOf(
                "type" to constStr("list"),
                "dataPath" to strSchema("JSON Pointer to list data, e.g. /items."),
                "titlePath" to strSchema("Relative item title key."),
                "sampleItems" to obj("type" to JsonPrimitive("array"), "items" to sampleItem),
                "subtitlePath" to strSchema("Item subtitle key, or \"\" if single-line."),
                "checkable" to obj("type" to JsonPrimitive("boolean")),
                "trailingAction" to strSchema("Trailing action label, or \"\" if omitted."),
            ),
            listOf(
                "type",
                "dataPath",
                "titlePath",
                "sampleItems",
                "subtitlePath",
                "checkable",
                "trailingAction",
            ),
        )
    }

    private fun contentBranch(hasImage: Boolean, hasVideo: Boolean, hasAudio: Boolean): JsonObject {
        val props = LinkedHashMap<String, JsonElement>(6)
        props["type"] = constStr("content")
        props["body"] = strSchema("Prose paragraph, or \"\" if media-only.")
        if (hasImage) props["imageUrl"] = strSchema("Image URL, or \"\" if omitted.")
        if (hasVideo) props["videoUrl"] = strSchema("Video URL, or \"\" if omitted.")
        if (hasAudio) props["audioUrl"] = strSchema("Audio URL, or \"\" if omitted.")
        if (hasImage || hasVideo || hasAudio) {
            props["caption"] = strSchema("Media caption, or \"\" if omitted.")
        }
        return strictObj(props, props.keys.toList())
    }

    private fun actionsBranch(): JsonObject {
        val itemSchema =
            strictObj(
                mapOf(
                    "label" to strSchema("Button label."),
                    "emphasis" to
                        enumSchema(
                            listOf("primary", "secondary", "tertiary", "destructive"),
                            "Action emphasis.",
                        ),
                    "submitsForm" to obj("type" to JsonPrimitive("boolean")),
                    "disabled" to obj("type" to JsonPrimitive("boolean")),
                    "icon" to strSchema("Icon token, or \"\" if none."),
                ),
                listOf("label", "emphasis", "submitsForm", "disabled", "icon"),
            )
        return strictObj(
            mapOf(
                "type" to constStr("actions"),
                "items" to obj("type" to JsonPrimitive("array"), "items" to itemSchema),
            ),
            listOf("type", "items"),
        )
    }

    private fun tabsBranch(): JsonObject {
        val tabCard =
            strictObj(
                mapOf(
                    "title" to strSchema("Card headline."),
                    "body" to strSchema("Card text."),
                ),
                listOf("title", "body"),
            )
        val tabItem =
            strictObj(
                mapOf(
                    "title" to strSchema("Tab label."),
                    "items" to obj("type" to JsonPrimitive("array"), "items" to tabCard),
                ),
                listOf("title", "items"),
            )
        return strictObj(
            mapOf(
                "type" to constStr("tabs"),
                "tabs" to obj("type" to JsonPrimitive("array"), "items" to tabItem),
            ),
            listOf("type", "tabs"),
        )
    }

    private fun overlayBranch(): JsonObject =
        strictObj(
            mapOf(
                "type" to constStr("overlay"),
                "triggerLabel" to strSchema("Button text opening the overlay."),
                "title" to strSchema("Overlay title."),
                "body" to strSchema("Overlay content."),
                "confirmLabel" to strSchema("Confirm action label, or \"\" for default."),
            ),
            listOf("type", "triggerLabel", "title", "body", "confirmLabel"),
        )

    private fun model3dBranch(): JsonObject =
        strictObj(
            mapOf(
                "type" to constStr("model3d"),
                "src" to strSchema("HTTPS .glb/.gltf model URL."),
                "alt" to strSchema("Accessible model summary."),
            ),
            listOf("type", "src", "alt"),
        )

    private fun chartBranch(chartKinds: List<String>): JsonObject {
        val point =
            strictObj(
                mapOf(
                    "label" to strSchema("Data point category."),
                    "value" to obj("type" to JsonPrimitive("number")),
                ),
                listOf("label", "value"),
            )
        return strictObj(
            mapOf(
                "type" to constStr("chart"),
                "chartKind" to enumSchema(chartKinds, "Chart type."),
                "title" to strSchema("Chart title."),
                "series" to obj("type" to JsonPrimitive("array"), "items" to point),
            ),
            listOf("type", "chartKind", "title", "series"),
        )
    }

    private fun markdownBranch(): JsonObject =
        strictObj(
            mapOf(
                "type" to constStr("markdown"),
                "text" to strSchema("GFM Markdown document."),
            ),
            listOf("type", "text"),
        )

    private fun mcpAppBranch(): JsonObject =
        strictObj(
            mapOf(
                "type" to constStr("mcpApp"),
                "title" to strSchema("Embedded widget title."),
                "htmlContent" to strSchema("Self-contained HTML snippet."),
            ),
            listOf("type", "title", "htmlContent"),
        )

    private fun xrOrbiterBranch(): JsonObject =
        strictObj(
            mapOf(
                "type" to constStr("xrOrbiter"),
                "childTitle" to strSchema("Orbiter panel headline."),
                "edge" to enumSchema(listOf("top", "bottom", "start", "end"), "Orbiter edge."),
            ),
            listOf("type", "childTitle", "edge"),
        )

    private fun customBranch(uncovered: List<String>): JsonObject =
        strictObj(
            mapOf(
                "type" to constStr("custom"),
                "component" to enumSchema(uncovered, "Catalog component name."),
                "props" to
                    obj("type" to JsonPrimitive("array"), "items" to refObj("#/\$defs/CustomProp")),
            ),
            listOf("type", "component", "props"),
        )

    private fun archetypeBranch(archetypes: List<String>): JsonObject =
        strictObj(
            mapOf(
                "type" to constStr("archetype"),
                "name" to enumSchema(archetypes, "Overlay archetype name."),
                "props" to
                    obj("type" to JsonPrimitive("array"), "items" to refObj("#/\$defs/CustomProp")),
            ),
            listOf("type", "name", "props"),
        )

    private fun customPropDef(): JsonObject =
        strictObj(
            mapOf(
                "key" to strSchema("Prop name."),
                "kind" to enumSchema(listOf("string", "number", "boolean", "bind"), "Value kind."),
                "value" to strSchema("Serialized prop value or /pointer when kind is bind."),
            ),
            listOf("key", "kind", "value"),
        )

    private fun strictObj(props: Map<String, JsonElement>, req: List<String>): JsonObject =
        obj(
            "type" to JsonPrimitive("object"),
            "properties" to JsonObject(props),
            "required" to JsonArray(req.map(::JsonPrimitive)),
            "additionalProperties" to JsonPrimitive(false),
        )

    private fun constStr(v: String): JsonObject =
        obj("type" to JsonPrimitive("string"), "const" to JsonPrimitive(v))

    private fun strSchema(desc: String): JsonObject =
        obj("type" to JsonPrimitive("string"), "description" to JsonPrimitive(desc))

    private fun enumSchema(vals: List<String>, desc: String): JsonObject = buildJsonObject {
        put("type", "string")
        putJsonArray("enum") { for (v in vals) add(JsonPrimitive(v)) }
        put("description", desc)
    }

    private fun refObj(ref: String): JsonObject = obj("\$ref" to JsonPrimitive(ref))

    private fun obj(vararg pairs: Pair<String, JsonElement>): JsonObject =
        JsonObject(linkedMapOf(*pairs))
}
