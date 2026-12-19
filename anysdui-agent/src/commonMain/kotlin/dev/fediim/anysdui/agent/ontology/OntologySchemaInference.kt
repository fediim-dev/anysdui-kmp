package dev.fediim.anysdui.agent.ontology

import dev.fediim.anysdui.agent.validation.SLOT_TYPES
import dev.fediim.anysdui.agent.validation.STRUCTURAL_KEYS
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.agent.validation.typeOf
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.catalog.ComponentOntology
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val ACTION_REF_TYPES = setOf("Action")

/**
 * Pure JSON-Schema fallback ontology inference for raw third-party A2UI catalogs or
 * `CodeFirstComponent` entries omitting `metadata.extensions.anysdui_ontology`.
 *
 * Zero hardcoded catalog IDs, slugs, component names, or token lists.
 */
internal object OntologySchemaInference {

    fun inferMissingOntology(
        base: ComponentOntology,
        props: Map<String, JsonObject>,
        hasChildrenSlot: Boolean,
        hasActionProp: Boolean,
        hasTwoWayProp: Boolean,
        hasHorizontalScope: Boolean,
        hasVerticalScope: Boolean,
        valueType: String?,
        paramOrder: List<String>,
    ): ComponentOntology {
        if (base.role != null) {
            return if (base.paramOrder.isNotEmpty() || paramOrder.isEmpty()) base
            else base.copy(paramOrder = paramOrder)
        }
        val inferredRole =
            when {
                hasTwoWayProp && !hasChildrenSlot -> "input"
                hasActionProp && !hasTwoWayProp -> "action"
                hasChildrenSlot -> "container"
                looksLikeStandaloneInput(props, valueType) -> "input"
                else -> "display"
            }
        val traits = buildSet {
            addAll(base.traits)
            if (hasChildrenSlot) add("has_children")
            if (hasHorizontalScope) add("horizontal_container")
            if (hasVerticalScope) add("vertical_container")
            if (hasTwoWayProp) add("two_way")
            if (
                inferredRole == "input" ||
                    inferredRole == "action" ||
                    hasTwoWayProp ||
                    hasActionProp
            ) {
                add("interactive")
            }
            if (!base.allowedParents.isNullOrEmpty()) add("requires_parent")
            if (!base.allowedChildren.isNullOrEmpty()) add("bounded_children")
            if (inferredRole == "input") {
                val hasExplicitInput = any { it.endsWith("_input") }
                if (!hasExplicitInput) {
                    when {
                        hasChoiceOptions(props) || valueType == "stringList" -> add("choice_input")
                        valueType == "boolean" && !hasChildrenSlot -> add("toggle_input")
                        valueType == "number" -> add("slider_input")
                        valueType == "string" && !hasChildrenSlot -> add("text_input")
                    }
                }
            }
            if (inferredRole == "display" && looksLikePlainTextDisplay(props, base)) {
                add("plain_text")
            }
        }
        return base.copy(
            role = inferredRole,
            traits = traits,
            valueType = base.valueType ?: valueType,
            paramOrder = if (base.paramOrder.isNotEmpty()) base.paramOrder else paramOrder,
        )
    }

    fun inferFromRcSchema(
        base: ComponentOntology,
        schema: JsonObject,
        definitions: JsonObject,
    ): ComponentOntology {
        val props = collectMergedProperties(schema, definitions)
        var hasChildrenSlot = false
        var hasActionProp = false
        var hasTwoWayProp = "two_way" in base.traits
        var hasHorizontalScope = false
        var hasVerticalScope = false
        val paramOrder = ArrayList<String>(props.size)

        for ((propName, propSchema) in props) {
            if (propName !in STRUCTURAL_KEYS && propName != "modifier") paramOrder.add(propName)
            val ref = findSchemaRef(propSchema)
            val refType = typeOf(ref)
            if (
                propName !in STRUCTURAL_KEYS &&
                    (refType in SLOT_TYPES || hasNestedArraySlot(propSchema))
            ) {
                hasChildrenSlot = true
            }
            if (refType in ACTION_REF_TYPES || looksLikeActionObject(propSchema))
                hasActionProp = true
            if (propSchema["x-twoWay"] == JsonPrimitive(true)) hasTwoWayProp = true
            val scope = base.propertyScopes[propName] ?: stringOf(propSchema["x-scope"])
            if (scope == ROW_SCOPE) hasHorizontalScope = true
            if (scope == COLUMN_SCOPE) hasVerticalScope = true
        }
        val valueType = base.valueType ?: inferValueType(props)
        return inferMissingOntology(
            base = base,
            props = props,
            hasChildrenSlot = hasChildrenSlot,
            hasActionProp = hasActionProp,
            hasTwoWayProp = hasTwoWayProp,
            hasHorizontalScope = hasHorizontalScope,
            hasVerticalScope = hasVerticalScope,
            valueType = valueType,
            paramOrder = paramOrder,
        )
    }

    fun inferFromValidatorDef(
        base: ComponentOntology,
        def: CatalogValidator.ComponentDefinition,
    ): ComponentOntology {
        val props = LinkedHashMap<String, JsonObject>(def.properties.size)
        var hasChildrenSlot = false
        var hasActionProp = false
        var hasTwoWayProp = "two_way" in base.traits
        var hasHorizontalScope = false
        var hasVerticalScope = false
        val paramOrder = ArrayList<String>(def.properties.size)

        for ((propName, propDef) in def.properties) {
            if (propName !in STRUCTURAL_KEYS && propName != "modifier") paramOrder.add(propName)
            val propSchema = propDef.schema ?: JsonObject(emptyMap())
            props[propName] = propSchema
            val refType = typeOf(propDef.ref) ?: typeOf(findSchemaRef(propSchema))
            if (
                propName !in STRUCTURAL_KEYS &&
                    (refType in SLOT_TYPES || hasNestedArraySlot(propSchema))
            ) {
                hasChildrenSlot = true
            }
            if (refType in ACTION_REF_TYPES || looksLikeActionObject(propSchema))
                hasActionProp = true
            if (propSchema["x-twoWay"] == JsonPrimitive(true)) hasTwoWayProp = true
            val scope = base.propertyScopes[propName] ?: stringOf(propSchema["x-scope"])
            if (scope == ROW_SCOPE) hasHorizontalScope = true
            if (scope == COLUMN_SCOPE) hasVerticalScope = true
        }
        val valueType = base.valueType ?: inferValueType(props)
        return inferMissingOntology(
            base = base,
            props = props,
            hasChildrenSlot = hasChildrenSlot,
            hasActionProp = hasActionProp,
            hasTwoWayProp = hasTwoWayProp,
            hasHorizontalScope = hasHorizontalScope,
            hasVerticalScope = hasVerticalScope,
            valueType = valueType,
            paramOrder = paramOrder,
        )
    }

    private fun inferValueType(props: Map<String, JsonObject>): String? {
        for (key in listOf("value", "checked", "selected", "values")) {
            val schema = props[key] ?: continue
            valueTypeFromSchema(schema)?.let {
                return it
            }
        }
        return null
    }

    private fun looksLikeStandaloneInput(
        props: Map<String, JsonObject>,
        valueType: String?,
    ): Boolean {
        if (valueType == null) return false
        val hasInputKey = props.keys.any { it == "value" || it == "checked" || it == "values" }
        val hasInputAffordance =
            props.keys.any {
                it == "placeholder" ||
                    it == "options" ||
                    it == "min" ||
                    it == "max" ||
                    it == "readOnly"
            }
        return hasInputKey &&
            (hasInputAffordance || hasChoiceOptions(props) || valueType == "boolean")
    }

    private fun hasChoiceOptions(props: Map<String, JsonObject>): Boolean =
        props.values.any { schema ->
            if (stringOf(schema["type"]) != "array") return@any false
            val itemProps =
                (schema["items"] as? JsonObject)?.get("properties") as? JsonObject
                    ?: return@any false
            itemProps.size >= 2 && "value" in itemProps && "label" in itemProps
        }

    private fun looksLikePlainTextDisplay(
        props: Map<String, JsonObject>,
        base: ComponentOntology,
    ): Boolean {
        if ("plain_text" in base.traits) return true
        val hasText = "text" in props
        val hasMedia =
            props.keys.any { it == "url" || it == "src" || it == "posterUrl" || it == "mimeType" }
        return hasText && !hasMedia
    }

    private fun hasNestedArraySlot(schema: JsonObject): Boolean {
        if (stringOf(schema["type"]) != "array") return false
        val itemProps =
            (schema["items"] as? JsonObject)?.get("properties") as? JsonObject ?: return false
        return itemProps.values.any { field ->
            val fieldObj = field as? JsonObject ?: return@any false
            typeOf(findSchemaRef(fieldObj)) in SLOT_TYPES
        }
    }

    private fun looksLikeActionObject(schema: JsonObject): Boolean {
        val props = schema["properties"] as? JsonObject ?: return false
        return "event" in props && "functionCall" in props
    }

    private fun collectMergedProperties(
        rootSchema: JsonObject,
        definitions: JsonObject,
    ): LinkedHashMap<String, JsonObject> {
        val props = LinkedHashMap<String, JsonObject>()
        val stack = ArrayDeque<Pair<JsonObject, Int>>()
        val visited = HashSet<String>()
        stack.addLast(rootSchema to 0)
        while (stack.isNotEmpty()) {
            val (schema, depth) = stack.removeLast()
            if (depth > MAX_JSON_DEPTH) continue
            val ref = stringOf(schema["\$ref"])
            if (ref != null && ref.startsWith("#/\$defs/")) {
                val key = ref.removePrefix("#/\$defs/")
                if (visited.add(key)) {
                    (definitions[key] as? JsonObject)?.let { stack.addLast(it to depth + 1) }
                }
            }
            (schema["allOf"] as? JsonArray)?.forEach { item ->
                (item as? JsonObject)?.let { stack.addLast(it to depth + 1) }
            }
            (schema["properties"] as? JsonObject)?.forEach { (k, v) ->
                (v as? JsonObject)?.let { if (k !in props) props[k] = it }
            }
        }
        return props
    }

    private fun findSchemaRef(schema: JsonObject): String? {
        stringOf(schema["\$ref"])?.let {
            return it
        }
        (schema["allOf"] as? JsonArray)?.forEach { item ->
            (item as? JsonObject)?.let { sub ->
                stringOf(sub["\$ref"])?.let {
                    return it
                }
            }
        }
        return null
    }

    private fun valueTypeFromSchema(schema: JsonObject): String? {
        val ref = findSchemaRef(schema)
        when {
            ref?.endsWith("/DynamicString") == true -> return "string"
            ref?.endsWith("/DynamicBoolean") == true -> return "boolean"
            ref?.endsWith("/DynamicNumber") == true -> return "number"
            ref?.endsWith("/DynamicStringList") == true -> return "stringList"
        }
        when (stringOf(schema["type"])) {
            "string" -> return "string"
            "boolean" -> return "boolean"
            "number",
            "integer" -> return "number"
            "array" -> {
                val items = schema["items"] as? JsonObject
                val itemType = stringOf(items?.get("type"))
                val itemRef = items?.let { findSchemaRef(it) }
                if (itemType == "string" || itemRef?.endsWith("/DynamicString") == true) {
                    return "stringList"
                }
            }
        }
        return null
    }
}
