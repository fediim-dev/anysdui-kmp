package dev.fediim.anysdui.agent.ontology

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.agent.sanitizePathForPrompt
import dev.fediim.anysdui.agent.validation.LintSeverity
import dev.fediim.anysdui.agent.validation.SLOT_TYPES
import dev.fediim.anysdui.agent.validation.STRUCTURAL_KEYS
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.agent.validation.typeOf
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.catalog.ComponentOntology
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.catalog.collectModifierRequiredScopes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val MAX_FINDING_TEXT_CHARS = 200
internal const val MAX_FINDING_POINTER_CHARS = 1024
internal const val ROW_SCOPE = "RowScope"
internal const val COLUMN_SCOPE = "ColumnScope"
internal const val NON_SCROLLABLE_STACK_CHILD_THRESHOLD = 8
internal const val NON_SCROLLABLE_COLUMN_DEPTH_THRESHOLD = 5

internal val OVERLAY_OR_NAV_ROLES = setOf("overlay", "navigation", "feedback")

internal class CatalogModel(
    val catalogId: String,
    val ontologies: Map<String, ComponentOntology>,
    val explicitOntologyComponents: Set<String>,
    val priorities: Map<String, Int>,
    val slotKeysByComponent: Map<String, Set<String>>,
    val templateSlotKeysByComponent: Map<String, Set<String>>,
    val rowScopeSlotsByComponent: Map<String, List<String>>,
    val columnScopeSlotsByComponent: Map<String, List<String>>,
    val hasValuePropertyByComponent: Set<String>,
    val modifierRequiredScopes: Map<String, Set<String>>,
    val roleIndex: Map<String, List<String>>,
) {
    fun ontologyOf(componentName: String): ComponentOntology =
        ontologies[componentName] ?: ComponentOntology.EMPTY

    fun priorityOf(componentName: String): Int = priorities[componentName] ?: 0
}

internal class SlotEdge(
    val slotKey: String,
    val targetId: String,
    val isTemplate: Boolean,
)

internal fun buildCatalogModel(
    catalog: RcCatalog,
    overlay: OntologyOverlay = OntologyOverlay.EMPTY,
): CatalogModel {
    val ontologies = LinkedHashMap<String, ComponentOntology>(catalog.components.size)
    val explicitOntologyComponents = HashSet<String>()
    val priorities = LinkedHashMap<String, Int>()
    val slotKeysByComponent = LinkedHashMap<String, Set<String>>(catalog.components.size)
    val templateSlotKeysByComponent = LinkedHashMap<String, Set<String>>(catalog.components.size)
    val hasValueProperty = HashSet<String>()
    val overrides = overlay.overridesFor(catalog.catalogId)

    for ((name, schema) in catalog.components) {
        val baseOntology = catalog.ontologyOf(name)
        val inferred =
            OntologySchemaInference.inferFromRcSchema(baseOntology, schema, catalog.definitions)
        val ov = overrides[name]
        if (baseOntology.role != null || ov != null) explicitOntologyComponents.add(name)
        ontologies[name] = if (ov != null) ov.applyTo(inferred) else inferred
        ov?.priority?.let { priorities[name] = it }
        val slots = LinkedHashSet<String>()
        val templateSlots = LinkedHashSet<String>()
        var hasValue = false
        scanComponentSlots(schema, catalog.definitions) { propName, refType ->
            if (propName == "value") hasValue = true
            if (propName !in STRUCTURAL_KEYS && refType in SLOT_TYPES) {
                slots.add(propName)
                if (refType == "ChildList") templateSlots.add(propName)
            }
        }
        slotKeysByComponent[name] = slots
        templateSlotKeysByComponent[name] = templateSlots
        if (hasValue) hasValueProperty.add(name)
    }

    val modifierScopes =
        collectModifierRequiredScopes(catalog.definitions, components = catalog.components)
    val (rowSlots, columnSlots) = buildScopeSlotIndex(ontologies)
    return CatalogModel(
        catalogId = catalog.catalogId,
        ontologies = ontologies,
        explicitOntologyComponents = explicitOntologyComponents,
        priorities = priorities,
        slotKeysByComponent = slotKeysByComponent,
        templateSlotKeysByComponent = templateSlotKeysByComponent,
        rowScopeSlotsByComponent = rowSlots,
        columnScopeSlotsByComponent = columnSlots,
        hasValuePropertyByComponent = hasValueProperty,
        modifierRequiredScopes = modifierScopes,
        roleIndex = buildRoleIndex(ontologies),
    )
}

internal fun buildCatalogModel(
    validator: CatalogValidator,
    overlay: OntologyOverlay = OntologyOverlay.EMPTY,
): CatalogModel {
    val ontologies = LinkedHashMap<String, ComponentOntology>(validator.components.size)
    val explicitOntologyComponents = HashSet<String>()
    val priorities = LinkedHashMap<String, Int>()
    val slotKeysByComponent = LinkedHashMap<String, Set<String>>(validator.components.size)
    val templateSlotKeysByComponent = LinkedHashMap<String, Set<String>>(validator.components.size)
    val hasValueProperty = HashSet<String>()
    val overrides = overlay.overridesFor(validator.catalogId)

    for ((name, def) in validator.components) {
        val baseOntology = validator.ontologyOf(name)
        val inferred = OntologySchemaInference.inferFromValidatorDef(baseOntology, def)
        val ov = overrides[name]
        if (baseOntology.role != null || ov != null) explicitOntologyComponents.add(name)
        ontologies[name] = if (ov != null) ov.applyTo(inferred) else inferred
        ov?.priority?.let { priorities[name] = it }
        val slots = LinkedHashSet<String>()
        val templateSlots = LinkedHashSet<String>()
        if ("value" in def.properties) hasValueProperty.add(name)
        for ((propName, propDef) in def.properties) {
            val refType = typeOf(propDef.ref)
            if (propName !in STRUCTURAL_KEYS && refType in SLOT_TYPES) {
                slots.add(propName)
                if (refType == "ChildList") templateSlots.add(propName)
            }
        }
        slotKeysByComponent[name] = slots
        templateSlotKeysByComponent[name] = templateSlots
    }

    val (rowSlots, columnSlots) = buildScopeSlotIndex(ontologies)
    return CatalogModel(
        catalogId = validator.catalogId,
        ontologies = ontologies,
        explicitOntologyComponents = explicitOntologyComponents,
        priorities = priorities,
        slotKeysByComponent = slotKeysByComponent,
        templateSlotKeysByComponent = templateSlotKeysByComponent,
        rowScopeSlotsByComponent = rowSlots,
        columnScopeSlotsByComponent = columnSlots,
        hasValuePropertyByComponent = hasValueProperty,
        modifierRequiredScopes = validator.modifierRequiredScopes,
        roleIndex = buildRoleIndex(ontologies),
    )
}

private fun buildScopeSlotIndex(
    ontologies: Map<String, ComponentOntology>
): Pair<Map<String, List<String>>, Map<String, List<String>>> {
    val rows = LinkedHashMap<String, List<String>>()
    val cols = LinkedHashMap<String, List<String>>()
    for ((name, ontology) in ontologies) {
        if (ontology.propertyScopes.isEmpty()) continue
        val r = ontology.propertyScopes.filterValues { it == ROW_SCOPE }.keys.toList()
        val c = ontology.propertyScopes.filterValues { it == COLUMN_SCOPE }.keys.toList()
        if (r.isNotEmpty()) rows[name] = r
        if (c.isNotEmpty()) cols[name] = c
    }
    return rows to cols
}

private fun buildRoleIndex(ontologies: Map<String, ComponentOntology>): Map<String, List<String>> {
    val grouped = LinkedHashMap<String, MutableList<String>>()
    for ((name, ontology) in ontologies) {
        val role = ontology.role ?: continue
        grouped.getOrPut(role) { ArrayList() }.add(name)
    }
    for (list in grouped.values) list.sort()
    return grouped
}

private fun scanComponentSlots(
    rootSchema: JsonObject,
    definitions: JsonObject,
    visitProperty: (propName: String, refType: String?) -> Unit,
) {
    val stack = ArrayDeque<Pair<JsonObject, Int>>()
    val visitedDefs = HashSet<String>()
    stack.addLast(rootSchema to 0)
    while (stack.isNotEmpty()) {
        val (schema, depth) = stack.removeLast()
        if (depth > MAX_JSON_DEPTH) continue
        val ref = stringOf(schema["\$ref"])
        if (ref != null && ref.startsWith("#/\$defs/")) {
            val defKey = ref.removePrefix("#/\$defs/")
            if (visitedDefs.add(defKey)) {
                (definitions[defKey] as? JsonObject)?.let { stack.addLast(it to depth + 1) }
            }
        }
        (schema["allOf"] as? JsonArray)?.forEach { item ->
            (item as? JsonObject)?.let { stack.addLast(it to depth + 1) }
        }
        (schema["properties"] as? JsonObject)?.forEach { (propName, propVal) ->
            val propObj = propVal as? JsonObject ?: return@forEach
            val propRef = stringOf(propObj["\$ref"])
            visitProperty(propName, typeOf(propRef))
        }
    }
}

internal fun extractSlotEdges(
    component: JsonObject,
    slotKeys: Set<String>,
): List<SlotEdge> {
    if (slotKeys.isEmpty()) return emptyList()
    var edges: MutableList<SlotEdge>? = null
    for (key in slotKeys) {
        when (val value = component[key]) {
            is JsonPrimitive -> {
                if (value.isString) {
                    if (edges == null) edges = ArrayList(4)
                    edges.add(SlotEdge(key, value.content, isTemplate = false))
                }
            }
            is JsonArray -> {
                for (item in value) {
                    val id = stringOf(item) ?: continue
                    if (edges == null) edges = ArrayList(value.size)
                    edges.add(SlotEdge(key, id, isTemplate = false))
                }
            }
            is JsonObject -> {
                val templateId = stringOf(value["componentId"])
                val path = stringOf(value["path"])
                if (templateId != null && path != null) {
                    if (edges == null) edges = ArrayList(2)
                    edges.add(SlotEdge(key, templateId, isTemplate = true))
                }
            }
            else -> Unit
        }
    }
    return edges ?: emptyList()
}

internal fun hasChildListTemplate(
    component: JsonObject,
    slotKeys: Set<String>,
): String? {
    for (key in slotKeys) {
        val obj = component[key] as? JsonObject ?: continue
        if (stringOf(obj["componentId"]) != null && stringOf(obj["path"]) != null) return key
    }
    return null
}

internal fun hasWeight(component: JsonObject): Boolean {
    if (component["weight"] != null) return true
    val ops = component["modifier"] as? JsonArray ?: return false
    for (op in ops) {
        val obj = op as? JsonObject ?: continue
        if (stringOf(obj["type"]) == "weight" || "weight" in obj) return true
    }
    return false
}

internal fun hasFixedWidthConstraint(component: JsonObject): Boolean {
    val ops = component["modifier"] as? JsonArray ?: return false
    for (op in ops) {
        val obj = op as? JsonObject ?: continue
        val opType = stringOf(obj["type"]) ?: continue
        if (opType == "width") return true
        if (
            opType == "size" &&
                obj["width"] != null &&
                obj["width"] !is kotlinx.serialization.json.JsonNull
        ) {
            return true
        }
    }
    return false
}

internal fun selectBestComponent(
    models: Map<String, CatalogModel>,
    catalogIds: List<String>,
    role: String,
    requiredTraits: Set<String>,
    preferredTraits: Set<String>,
    valueType: String?,
): ComponentSelection? {
    var best: ComponentSelection? = null
    var bestPreferredCount = -1
    var bestPriority = Int.MIN_VALUE
    var bestCatalogRank = Int.MAX_VALUE

    for ((catalogRank, catalogId) in catalogIds.withIndex()) {
        val model = models[catalogId] ?: continue
        val candidates = model.roleIndex[role] ?: continue
        for (name in candidates) {
            val ont = model.ontologyOf(name)
            if (!requiredTraits.all { it in ont.traits }) continue
            if (valueType != null && ont.valueType != valueType) continue
            val prefHits =
                if (preferredTraits.isEmpty()) 0 else preferredTraits.count { it in ont.traits }
            val priority = model.priorityOf(name)
            val better =
                best == null ||
                    prefHits > bestPreferredCount ||
                    (prefHits == bestPreferredCount && priority > bestPriority) ||
                    (prefHits == bestPreferredCount &&
                        priority == bestPriority &&
                        catalogRank < bestCatalogRank) ||
                    (prefHits == bestPreferredCount &&
                        priority == bestPriority &&
                        catalogRank == bestCatalogRank &&
                        name < best.componentName)
            if (better) {
                best = ComponentSelection(catalogId, name, ont)
                bestPreferredCount = prefHits
                bestPriority = priority
                bestCatalogRank = catalogRank
            }
        }
    }
    return best
}

internal fun hasAccessibilityLabel(component: JsonObject): Boolean {
    for (key in listOf("@accessibility", "accessibility")) {
        val a11y = component[key] as? JsonObject ?: continue
        val label = a11y["label"] ?: continue
        val literal = stringOf(label)
        if (literal != null && literal.isNotBlank()) return true
        if (label is JsonObject && ("@path" in label || "@call" in label)) return true
    }
    return false
}

internal fun hasDirectLabelProperty(component: JsonObject): Boolean {
    for (key in listOf("label", "text")) {
        val value = component[key] ?: continue
        val literal = stringOf(value)
        if (literal != null && literal.isNotBlank()) return true
        if (value is JsonObject && ("@path" in value || "@call" in value)) return true
    }
    return false
}

internal fun isVisibleTextComponent(component: JsonObject, ontology: ComponentOntology): Boolean =
    "plain_text" in ontology.traits || (ontology.role == "display" && "text" in component)

internal fun isTextOrInputComponent(component: JsonObject, ontology: ComponentOntology): Boolean =
    ontology.role == "input" || isVisibleTextComponent(component, ontology)

internal fun hasVisibleTextDescendant(
    rootId: String,
    components: Map<String, JsonObject>,
    resolveCatalog: (JsonObject) -> CatalogModel?,
    maxDepth: Int,
): Pair<Boolean, Boolean> {
    val root = components[rootId] ?: return false to false
    val rootModel = resolveCatalog(root) ?: return false to false
    val rootName = stringOf(root["component"]) ?: return false to false
    val rootSlots = rootModel.slotKeysByComponent[rootName].orEmpty()
    val queue = ArrayDeque<Pair<String, Int>>()
    val visited = HashSet<String>()
    visited.add(rootId)

    for (edge in extractSlotEdges(root, rootSlots)) {
        queue.addLast(edge.targetId to 1)
    }

    var hasResolvedChild = false
    while (queue.isNotEmpty()) {
        val (id, depth) = queue.removeFirst()
        if (depth > maxDepth || !visited.add(id)) continue
        val child = components[id] ?: continue
        hasResolvedChild = true
        val model = resolveCatalog(child) ?: continue
        val childName = stringOf(child["component"]) ?: continue
        val ontology = model.ontologyOf(childName)
        if (isVisibleTextComponent(child, ontology) || hasDirectLabelProperty(child)) {
            return true to true
        }
        val slots = model.slotKeysByComponent[childName].orEmpty()
        for (edge in extractSlotEdges(child, slots)) {
            queue.addLast(edge.targetId to depth + 1)
        }
    }
    return hasResolvedChild to false
}

internal fun sanitizedFinding(
    code: String,
    severity: LintSeverity,
    pointer: String,
    message: String,
    hint: String,
): OntologyFinding =
    OntologyFinding(
        code = code,
        severity = severity,
        jsonPointer = sanitizePathForPrompt(pointer, MAX_FINDING_POINTER_CHARS),
        message = sanitizeForPrompt(message, MAX_FINDING_TEXT_CHARS),
        hint = sanitizeForPrompt(hint, MAX_FINDING_TEXT_CHARS),
    )

internal fun echoId(value: String, limits: AgentLimits): String =
    sanitizeForPrompt(value, limits.maxEchoedValueChars).replace('\'', '\u2019')
