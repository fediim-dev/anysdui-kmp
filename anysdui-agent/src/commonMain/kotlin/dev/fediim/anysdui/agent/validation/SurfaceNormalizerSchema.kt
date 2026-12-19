package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.ontology.OntologyReasoner
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.catalog.ComponentOntology
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.catalog.collectModifierRequiredScopes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

internal enum class NormalizerSlotKind {
    SINGLE,
    LIST,
}

internal enum class NormalizerPrimitiveKind {
    STRING,
    NUMBER,
    INTEGER,
    BOOLEAN,
}

internal data class NormalizerPropSchema(
    val primitive: NormalizerPrimitiveKind? = null,
    val enumValues: List<String>? = null,
    val enumIsExhaustive: Boolean = false,
    val acceptsDynamicObject: Boolean = false,
)

internal data class NormalizerComponentMeta(
    val declaredProps: Set<String>,
    val requiredProps: Set<String>,
    val closedSchema: Boolean,
    val slotKindByProp: Map<String, NormalizerSlotKind>,
    val arrayObjectChildSlots: Map<String, Set<String>>,
    val primaryBodySlot: Pair<String, NormalizerSlotKind>?,
    val propSchemas: Map<String, NormalizerPropSchema>,
    val ontology: ComponentOntology,
)

internal data class NormalizerCatalogEntry(
    val catalogId: String,
    val components: Map<String, NormalizerComponentMeta>,
    val modifierRequiredScopes: Map<String, Set<String>>,
    val knownModifierOps: Set<String>,
)

internal class NormalizerCatalogIndex(
    catalogs: List<RcCatalog>,
    limits: AgentLimits = AgentLimits(),
    extensionTypes: Map<String, JsonObject> = emptyMap(),
) {
    val reasoner: OntologyReasoner by lazy { OntologyReasoner.fromCatalogs(catalogs, limits) }

    private val entries: Map<String, NormalizerCatalogEntry> = catalogs.associate { catalog ->
        val extDoc = resolveExtensionDoc(catalog, extensionTypes)
        val parsedScopes =
            collectModifierRequiredScopes(
                defs = catalog.definitions,
                extensionTypes = extDoc,
                components = catalog.components,
            )
        val mergedScopes = LinkedHashMap<String, Set<String>>()
        for ((op, scopes) in DEFAULT_MODIFIER_REQUIRED_SCOPES) {
            mergedScopes[op] = scopes
        }
        for ((op, scopes) in parsedScopes) {
            val existing = mergedScopes[op]
            mergedScopes[op] = if (existing == null) scopes else existing + scopes
        }
        val parsedOps = collectKnownModifierOps(catalog.definitions, extDoc, catalog.components)
        val knownOps = if (parsedOps.isNotEmpty()) parsedOps else DEFAULT_KNOWN_MODIFIER_OPS
        val componentMetas =
            catalog.components.mapValues { (name, raw) ->
                parseComponentMeta(raw, catalog.definitions, catalog.ontologyOf(name))
            }
        catalog.catalogId to
            NormalizerCatalogEntry(
                catalogId = catalog.catalogId,
                components = componentMetas,
                modifierRequiredScopes = mergedScopes,
                knownModifierOps = knownOps,
            )
    }

    fun resolve(
        node: JsonObject,
        defaultCatalogId: String?,
    ): Pair<NormalizerCatalogEntry, NormalizerComponentMeta>? {
        val compName = normStrOf(node["component"]) ?: return null
        val explicit = normStrOf(node["@catalogId"]) ?: normStrOf(node["catalogId"])
        if (explicit != null) {
            val entry = entries[explicit] ?: return null
            val meta = entry.components[compName] ?: return null
            return entry to meta
        }
        if (defaultCatalogId != null) {
            val entry = entries[defaultCatalogId]
            val meta = entry?.components?.get(compName)
            if (entry != null && meta != null) return entry to meta
        }
        for (entry in entries.values) {
            val meta = entry.components[compName]
            if (meta != null) return entry to meta
        }
        return null
    }

    fun orderedEntries(defaultCatalogId: String?): List<NormalizerCatalogEntry> {
        val primary = defaultCatalogId?.let(entries::get) ?: entries.values.firstOrNull()
        return buildList(entries.size) {
            if (primary != null) add(primary)
            for (entry in entries.values) {
                if (entry !== primary) add(entry)
            }
        }
    }

    fun defaultRootContainer(defaultCatalogId: String?): Pair<String, String>? {
        val searchOrder = orderedEntries(defaultCatalogId)
        for (entry in searchOrder) {
            val col = entry.components["Column"]
            if (col != null) {
                val listSlot = findListBodySlot(col)
                if (listSlot != null) return "Column" to listSlot
            }
        }
        for (entry in searchOrder) {
            for ((name, meta) in entry.components) {
                if (meta.ontology.role != "container") continue
                val listSlot = findListBodySlot(meta)
                if (listSlot != null) return name to listSlot
            }
        }
        return null
    }

    internal fun findListBodySlot(meta: NormalizerComponentMeta): String? {
        for (key in BODY_SLOT_KEYS) {
            if (meta.slotKindByProp[key] == NormalizerSlotKind.LIST) return key
        }
        return meta.slotKindByProp.entries.firstOrNull { it.value == NormalizerSlotKind.LIST }?.key
    }

    companion object {
        internal val BODY_SLOT_KEYS = listOf("content", "children", "child")

        internal val WRAPPER_RESERVED =
            setOf(
                "id",
                "component",
                "catalogId",
                "@catalogId",
                "properties",
                "\$role",
                "\$composite",
            )

        internal val DIRECTIVE_OR_STRUCTURAL_KEYS =
            setOf(
                "id",
                "component",
                "catalogId",
                "@catalogId",
                "@accessibility",
                "@metadata",
                "@checks",
                "\$role",
                "\$composite",
                "\$bind",
                "\$event",
            )

        internal val PROP_ALIASES: Map<String, List<String>> =
            mapOf(
                "text" to listOf("title", "label", "caption", "body"),
                "label" to listOf("title", "text"),
                "value" to listOf("checked", "selected", "isChecked", "initialValue"),
                "placeholder" to listOf("hint", "hintText"),
                "name" to listOf("icon", "iconName"),
                "url" to listOf("src", "href", "imageUrl"),
                "action" to listOf("onClick", "onPress"),
            )

        private val DEFAULT_MODIFIER_REQUIRED_SCOPES: Map<String, Set<String>> =
            mapOf(
                "weight" to setOf("ColumnScope", "RowScope"),
                "alignHorizontally" to setOf("ColumnScope"),
                "alignVertically" to setOf("RowScope"),
                "align" to setOf("BoxScope"),
            )

        private val DEFAULT_KNOWN_MODIFIER_OPS: Set<String> =
            setOf(
                "padding",
                "fillMaxWidth",
                "fillMaxHeight",
                "fillMaxSize",
                "weight",
                "alignHorizontally",
                "alignVertically",
                "align",
                "size",
                "background",
                "clickable",
                "border",
                "clip",
                "shadow",
                "alpha",
                "sizeIn",
                "aspectRatio",
                "offset",
                "rotate",
                "scale",
                "zIndex",
                "testTag",
                "wrapContentWidth",
                "wrapContentHeight",
                "wrapContentSize",
                "graphicsLayer",
            )

        private fun resolveExtensionDoc(
            catalog: RcCatalog,
            extensionTypes: Map<String, JsonObject>,
        ): JsonObject? {
            if (extensionTypes.isEmpty()) return null
            val catalogId = catalog.catalogId
            extensionTypes[catalogId]?.let {
                return it
            }
            val slug =
                when {
                    catalogId.startsWith("urn:anysdui:") ->
                        catalogId.removePrefix("urn:anysdui:").substringBefore(":")
                    catalogId.startsWith("urn:") ->
                        catalogId.substringAfterLast(":").substringBefore("@")
                    else -> catalogId
                }
            if (slug.isNotEmpty()) {
                extensionTypes["anysdui_types.$slug.json"]?.let {
                    return it
                }
                extensionTypes[slug]?.let {
                    return it
                }
            }
            for (schema in catalog.components.values) {
                val docName = findModifierRef(schema)?.substringBefore("#") ?: continue
                if (docName.isNotEmpty()) {
                    extensionTypes[docName]?.let {
                        return it
                    }
                }
            }
            return null
        }

        private fun findModifierRef(componentSchema: JsonObject): String? {
            val direct =
                ((componentSchema["properties"] as? JsonObject)?.get("modifier") as? JsonObject)
                    ?.get("\$ref")
            normStrOf(direct)?.let {
                return it
            }
            (componentSchema["allOf"] as? JsonArray)?.forEach { member ->
                val props = (member as? JsonObject)?.get("properties") as? JsonObject
                val ref = normStrOf((props?.get("modifier") as? JsonObject)?.get("\$ref"))
                if (ref != null) return ref
            }
            return null
        }

        private fun collectKnownModifierOps(
            defs: JsonObject,
            extensionTypes: JsonObject?,
            components: Map<String, JsonObject>,
        ): Set<String> {
            val ops = LinkedHashSet<String>()
            fun scanVariants(holder: JsonObject?) {
                if (holder == null) return
                for (combiner in listOf("anyOf", "oneOf")) {
                    val variants = holder[combiner] as? JsonArray ?: continue
                    for (variant in variants) {
                        val obj = variant as? JsonObject ?: continue
                        val props = obj["properties"] as? JsonObject ?: continue
                        val typeConst =
                            normStrOf((props["type"] as? JsonObject)?.get("const")) ?: continue
                        if (typeConst.isNotEmpty()) ops.add(typeConst)
                    }
                }
            }
            fun scanModifierOps(modifierOps: JsonObject?) {
                if (modifierOps == null) return
                scanVariants(modifierOps["items"] as? JsonObject)
                scanVariants(modifierOps)
            }
            scanModifierOps(defs["ModifierOps"] as? JsonObject)
            val extDefs = extensionTypes?.get("\$defs") as? JsonObject
            scanModifierOps(extDefs?.get("ModifierOps") as? JsonObject)
            for (entry in components.values) {
                val entryDefs = entry["\$defs"] as? JsonObject ?: continue
                scanModifierOps(entryDefs["ModifierOps"] as? JsonObject)
            }
            return ops
        }

        private fun parseComponentMeta(
            componentSchema: JsonObject,
            definitions: JsonObject,
            ontology: ComponentOntology,
        ): NormalizerComponentMeta {
            val props = LinkedHashMap<String, JsonObject>()
            val required = LinkedHashSet<String>()
            var explicitOpen = false

            val stack = ArrayDeque<Pair<JsonObject, Int>>()
            val visitedDefs = HashSet<String>()
            stack.addLast(componentSchema to 0)
            while (stack.isNotEmpty()) {
                val (schema, depth) = stack.removeLast()
                if (depth > MAX_JSON_DEPTH) continue
                val addl = (schema["additionalProperties"] as? JsonPrimitive)?.booleanOrNull
                val uneval = (schema["unevaluatedProperties"] as? JsonPrimitive)?.booleanOrNull
                if (addl == true || uneval == true) explicitOpen = true

                val ref = normStrOf(schema["\$ref"])
                if (ref != null && ref.startsWith("#/\$defs/")) {
                    val defKey = ref.removePrefix("#/\$defs/")
                    if (visitedDefs.add(defKey)) {
                        (definitions[defKey] as? JsonObject)?.let { stack.addLast(it to depth + 1) }
                    }
                }
                (schema["allOf"] as? JsonArray)?.forEach { member ->
                    if (member is JsonObject) stack.addLast(member to depth + 1)
                }
                (schema["properties"] as? JsonObject)?.forEach { (k, v) ->
                    if (v is JsonObject) props[k] = v
                }
                (schema["required"] as? JsonArray)?.forEach { item ->
                    normStrOf(item)?.let { required.add(it) }
                }
            }

            val slots = LinkedHashMap<String, NormalizerSlotKind>()
            val arrayObjectSlots = LinkedHashMap<String, Set<String>>()
            val propSchemas = LinkedHashMap<String, NormalizerPropSchema>()
            for ((k, schema) in props) {
                val refType = normStrOf(schema["\$ref"])?.substringAfterLast("/")
                when (refType) {
                    "Child",
                    "ComponentId" -> slots[k] = NormalizerSlotKind.SINGLE
                    "ChildList" -> slots[k] = NormalizerSlotKind.LIST
                    else -> {
                        val itemChildKeys = extractArrayObjectChildSlots(schema)
                        if (itemChildKeys.isNotEmpty()) {
                            arrayObjectSlots[k] = itemChildKeys
                        }
                        parsePropSchema(schema, refType, definitions)?.let { propSchemas[k] = it }
                    }
                }
            }

            val declaredBodySlots = BODY_SLOT_KEYS.filter { it in slots }
            val primaryBodySlot =
                declaredBodySlots.singleOrNull()?.let { key -> key to slots.getValue(key) }

            return NormalizerComponentMeta(
                declaredProps = props.keys.toSet(),
                requiredProps = required,
                closedSchema = !explicitOpen,
                slotKindByProp = slots,
                arrayObjectChildSlots = arrayObjectSlots,
                primaryBodySlot = primaryBodySlot,
                propSchemas = propSchemas,
                ontology = ontology,
            )
        }

        private fun extractArrayObjectChildSlots(schema: JsonObject): Set<String> {
            val items = schema["items"] as? JsonObject ?: return emptySet()
            val itemProps = items["properties"] as? JsonObject ?: return emptySet()
            val keys = LinkedHashSet<String>()
            for ((propName, propVal) in itemProps) {
                val refType =
                    normStrOf((propVal as? JsonObject)?.get("\$ref"))?.substringAfterLast("/")
                if (refType == "Child" || refType == "ComponentId") {
                    keys.add(propName)
                }
            }
            return keys
        }

        private fun parsePropSchema(
            schema: JsonObject,
            refType: String?,
            definitions: JsonObject,
        ): NormalizerPropSchema? {
            val resolved =
                if (
                    refType != null && normStrOf(schema["\$ref"])?.startsWith("#/\$defs/") == true
                ) {
                    (definitions[refType] as? JsonObject) ?: schema
                } else {
                    schema
                }
            val (enums, exhaustive) =
                extractEnumStrings(resolved) ?: extractEnumStrings(schema) ?: (null to false)
            val acceptsDynamic =
                refType == "DynamicString" ||
                    refType == "DynamicBoolean" ||
                    refType == "DynamicNumber" ||
                    refType == "DynamicStringList"
            val prim =
                when (refType) {
                    "DynamicString" -> NormalizerPrimitiveKind.STRING
                    "DynamicBoolean" -> NormalizerPrimitiveKind.BOOLEAN
                    "DynamicNumber" -> NormalizerPrimitiveKind.NUMBER
                    else ->
                        when (normStrOf(resolved["type"]) ?: normStrOf(schema["type"])) {
                            "string" -> NormalizerPrimitiveKind.STRING
                            "boolean" -> NormalizerPrimitiveKind.BOOLEAN
                            "integer" -> NormalizerPrimitiveKind.INTEGER
                            "number" -> NormalizerPrimitiveKind.NUMBER
                            else -> null
                        }
                }
            return if (prim != null || enums != null) {
                NormalizerPropSchema(prim, enums, exhaustive, acceptsDynamic)
            } else {
                null
            }
        }

        private fun extractEnumStrings(schema: JsonObject): Pair<List<String>, Boolean>? {
            (schema["enum"] as? JsonArray)
                ?.mapNotNull(::normStrOf)
                ?.takeIf { it.isNotEmpty() }
                ?.let {
                    return it to true
                }
            val branches =
                (schema["oneOf"] as? JsonArray) ?: (schema["anyOf"] as? JsonArray) ?: return null
            val objs = branches.filterIsInstance<JsonObject>()
            val collected =
                objs
                    .flatMap { branch ->
                        (branch["enum"] as? JsonArray)?.mapNotNull(::normStrOf).orEmpty()
                    }
                    .distinct()
            if (collected.isEmpty()) return null
            val allBranchesAreStringEnums =
                objs.size == branches.size &&
                    objs.all { branch ->
                        val bEnums = (branch["enum"] as? JsonArray)?.mapNotNull(::normStrOf)
                        !bEnums.isNullOrEmpty()
                    }
            return collected to allBranchesAreStringEnums
        }
    }
}

internal fun normStrOf(el: JsonElement?): String? =
    (el as? JsonPrimitive)?.takeIf { it.isString }?.content
