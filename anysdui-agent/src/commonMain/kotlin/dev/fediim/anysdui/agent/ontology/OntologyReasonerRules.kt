package dev.fediim.anysdui.agent.ontology

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.validation.LintSeverity
import dev.fediim.anysdui.agent.validation.SurfaceLinter
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.validation.catalog.ComponentOntology
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

internal class EvalFrame(
    val id: String,
    val depth: Int,
    val parentId: String?,
    val parentName: String?,
    val parentCatalogModel: CatalogModel?,
    val parentOntology: ComponentOntology?,
    val parentSlotScope: String?,
    val interactiveAncestor: String?,
    val insideScrollable: Boolean,
    val columnDepth: Int,
)

internal fun isInteractiveControl(ontology: ComponentOntology): Boolean =
    ontology.role !in OVERLAY_OR_NAV_ROLES &&
        ontology.role != "container" &&
        ("interactive" in ontology.traits || ontology.role == "action" || ontology.role == "input")

internal fun checkNestedInteractive(
    frame: EvalFrame,
    compName: String?,
    ontology: ComponentOntology,
    limits: AgentLimits,
    out: MutableList<OntologyFinding>,
) {
    val ancestorId = frame.interactiveAncestor ?: return
    if (!isInteractiveControl(ontology)) return
    val parentName = frame.parentName
    val schemaAllowed =
        parentName != null &&
            compName != null &&
            (frame.parentOntology?.allowedChildren?.contains(compName) == true ||
                ontology.allowedParents?.contains(parentName) == true)
    if (schemaAllowed) return
    out.add(
        sanitizedFinding(
            SurfaceLinter.NESTED_INTERACTIVE,
            LintSeverity.ERROR,
            "/${frame.id}",
            "interactive '${echoId(frame.id, limits)}' is nested inside interactive '${echoId(ancestorId, limits)}'",
            "move '${echoId(frame.id, limits)}' outside '${echoId(ancestorId, limits)}' or use a non-interactive display child",
        )
    )
}

internal fun checkScopes(
    frame: EvalFrame,
    component: JsonObject,
    model: CatalogModel?,
    ontology: ComponentOntology,
    limits: AgentLimits,
    out: MutableList<OntologyFinding>,
) {
    if (frame.parentId == null) return
    val parentModel = frame.parentCatalogModel
    val parentName = frame.parentName
    if (parentModel == null || parentName == null || parentName !in parentModel.ontologies) return
    val parentScope = frame.parentSlotScope

    for ((propName, requiredScopes) in ontology.propertyRequiredScopes) {
        if (propName !in component || requiredScopes.isEmpty()) continue
        if (parentScope == null || parentScope !in requiredScopes) {
            val needed = requiredScopes.joinToString("/")
            out.add(
                sanitizedFinding(
                    SurfaceLinter.SCOPE_MISMATCH,
                    LintSeverity.ERROR,
                    "/${frame.id}/$propName",
                    "'${echoId(frame.id, limits)}' uses '$propName' requiring $needed inside '${echoId(frame.parentId, limits)}' (scope ${parentScope ?: "none"})",
                    "place '${echoId(frame.id, limits)}' in a $needed container or drop '$propName'",
                )
            )
        }
    }

    val modScopes = model?.modifierRequiredScopes ?: return
    val ops = component["modifier"] as? JsonArray ?: return
    for ((index, op) in ops.withIndex()) {
        val opType = stringOf((op as? JsonObject)?.get("type")) ?: continue
        val requiredScopes = modScopes[opType] ?: continue
        if (requiredScopes.isEmpty()) continue
        if (parentScope == null || parentScope !in requiredScopes) {
            val needed = requiredScopes.joinToString("/")
            out.add(
                sanitizedFinding(
                    SurfaceLinter.SCOPE_MISMATCH,
                    LintSeverity.ERROR,
                    "/${frame.id}/modifier/$index",
                    "'${echoId(frame.id, limits)}' uses modifier '$opType' requiring $needed inside '${echoId(frame.parentId, limits)}' (scope ${parentScope ?: "none"})",
                    "place '${echoId(frame.id, limits)}' in a $needed container or remove the '$opType' modifier",
                )
            )
        }
    }
}

internal fun checkMissingA11yLabel(
    frame: EvalFrame,
    component: JsonObject,
    ontology: ComponentOntology,
    components: Map<String, JsonObject>,
    resolveCatalog: (JsonObject) -> CatalogModel?,
    limits: AgentLimits,
    out: MutableList<OntologyFinding>,
) {
    if (ontology.role != "action") return
    if (hasAccessibilityLabel(component) || hasDirectLabelProperty(component)) return
    val (hasResolvedChild, hasTextChild) =
        hasVisibleTextDescendant(frame.id, components, resolveCatalog, limits.maxJsonDepth)
    if (hasTextChild) return
    if (!hasResolvedChild && "icon" !in component) return
    out.add(
        sanitizedFinding(
            SurfaceLinter.MISSING_A11Y_LABEL,
            LintSeverity.WARNING,
            "/${frame.id}",
            "icon-only action '${echoId(frame.id, limits)}' has no @accessibility.label",
            "add \"@accessibility\": {\"label\": \"<description>\"} on '${echoId(frame.id, limits)}'",
        )
    )
}

internal fun checkLayoutHeuristics(
    frame: EvalFrame,
    component: JsonObject,
    model: CatalogModel?,
    compName: String?,
    ontology: ComponentOntology,
    components: Map<String, JsonObject>,
    resolveCatalog: (JsonObject) -> CatalogModel?,
    limits: AgentLimits,
    out: MutableList<OntologyFinding>,
) {
    if (model == null || compName == null || ontology.role != "container") return
    val rowSlots = model.rowScopeSlotsByComponent[compName].orEmpty()
    for (slotKey in rowSlots) {
        val flexible =
            rowFlexibleChildrenForSlot(
                component = component,
                slotKey = slotKey,
                components = components,
                resolveCatalog = resolveCatalog,
                maxDepth = limits.maxJsonDepth,
            )
        if (flexible.flexibleTotal >= 2 && flexible.unconstrainedUnweighted.size >= 2) {
            out.add(
                sanitizedFinding(
                    SurfaceLinter.ROW_MISSING_WEIGHT,
                    LintSeverity.WARNING,
                    "/${frame.id}",
                    "row '${echoId(frame.id, limits)}' has ${flexible.unconstrainedUnweighted.size} unweighted text/input children that may overflow",
                    "add a 'weight' modifier to the flexible children of '${echoId(frame.id, limits)}'",
                )
            )
        }
    }

    val isScrollable = "scrollable" in ontology.traits
    if (!frame.insideScrollable && !isScrollable) {
        val slots = model.slotKeysByComponent[compName].orEmpty()
        val templateSlot =
            if (compName in model.explicitOntologyComponents) hasChildListTemplate(component, slots)
            else null
        if (templateSlot != null) {
            out.add(
                sanitizedFinding(
                    SurfaceLinter.DEEP_NON_SCROLLABLE,
                    LintSeverity.WARNING,
                    "/${frame.id}/$templateSlot",
                    "'${echoId(frame.id, limits)}' uses a ChildList template outside a scrollable container",
                    "move the template into a scrollable list container",
                )
            )
        } else {
            val colSlots = model.columnScopeSlotsByComponent[compName].orEmpty()
            if (colSlots.isNotEmpty()) {
                val childCount = colSlots.sumOf { key -> (component[key] as? JsonArray)?.size ?: 0 }
                if (
                    childCount >= NON_SCROLLABLE_STACK_CHILD_THRESHOLD ||
                        frame.columnDepth + 1 >= NON_SCROLLABLE_COLUMN_DEPTH_THRESHOLD
                ) {
                    out.add(
                        sanitizedFinding(
                            SurfaceLinter.DEEP_NON_SCROLLABLE,
                            LintSeverity.WARNING,
                            "/${frame.id}",
                            "vertical stack '${echoId(frame.id, limits)}' is not scrollable and may clip content",
                            "wrap '${echoId(frame.id, limits)}' in or replace it with a scrollable container",
                        )
                    )
                }
            }
        }
    }
}

internal fun buildParentMap(
    components: Map<String, JsonObject>,
    resolveCatalog: (JsonObject) -> CatalogModel?,
    maxDepth: Int,
): Map<String, String> {
    val parentOf = HashMap<String, String>(components.size)
    val queue = ArrayDeque<Pair<String, Int>>()
    val visited = HashSet<String>(components.size)

    fun visitFrom(start: String) {
        queue.addLast(start to 0)
        while (queue.isNotEmpty()) {
            val (id, depth) = queue.removeFirst()
            if (depth > maxDepth || !visited.add(id)) continue
            val comp = components[id] ?: continue
            val model = resolveCatalog(comp) ?: continue
            val name = stringOf(comp["component"]) ?: continue
            val slots = model.slotKeysByComponent[name].orEmpty()
            for (edge in extractSlotEdges(comp, slots)) {
                if (!edge.isTemplate && edge.targetId !in parentOf) {
                    parentOf[edge.targetId] = id
                    queue.addLast(edge.targetId to depth + 1)
                }
            }
        }
    }

    if ("root" in components) visitFrom("root")
    for (id in components.keys) {
        if (id !in visited) visitFrom(id)
    }
    return parentOf
}

internal fun findEnclosingFormContainer(
    components: Map<String, JsonObject>,
    triggerId: String,
    parentOf: Map<String, String>,
    resolveCatalog: (JsonObject) -> CatalogModel?,
    maxDepth: Int,
): String? {
    var current: String? = parentOf[triggerId]
    var fallbackContainer: String? = null
    var hops = 0
    val seen = HashSet<String>()
    while (current != null && hops <= maxDepth && seen.add(current)) {
        val comp = components[current]
        val model = comp?.let(resolveCatalog)
        val name = comp?.let { stringOf(it["component"]) }
        val ontology =
            if (model != null && name != null) model.ontologyOf(name) else ComponentOntology.EMPTY
        if (ontology.role == "container") {
            if (fallbackContainer == null) fallbackContainer = current
            if (subtreeHasBoundInput(current, components, resolveCatalog, maxDepth)) return current
        }
        current = parentOf[current]
        hops++
    }
    return fallbackContainer
}

private fun subtreeHasBoundInput(
    rootId: String,
    components: Map<String, JsonObject>,
    resolveCatalog: (JsonObject) -> CatalogModel?,
    maxDepth: Int,
): Boolean {
    val queue = ArrayDeque<Pair<String, Int>>()
    val visited = HashSet<String>()
    queue.addLast(rootId to 0)
    while (queue.isNotEmpty()) {
        val (id, depth) = queue.removeFirst()
        if (depth > maxDepth || !visited.add(id)) continue
        val comp = components[id] ?: continue
        val model = resolveCatalog(comp)
        val name = stringOf(comp["component"])
        val ontology =
            if (model != null && name != null) model.ontologyOf(name) else ComponentOntology.EMPTY
        if (
            ontology.role == "input" &&
                stringOf((comp["value"] as? JsonObject)?.get("@path")) != null
        ) {
            return true
        }
        if (id != rootId && ontology.role in OVERLAY_OR_NAV_ROLES) continue
        val slots =
            if (model != null && name != null) model.slotKeysByComponent[name].orEmpty()
            else emptySet()
        for (edge in extractSlotEdges(comp, slots)) {
            if (!edge.isTemplate) queue.addLast(edge.targetId to depth + 1)
        }
    }
    return false
}

internal class RowFlexibleSlotResult(
    val flexibleTotal: Int,
    val unconstrainedUnweighted: List<String>,
)

internal fun rowFlexibleChildrenForSlot(
    component: JsonObject,
    slotKey: String,
    components: Map<String, JsonObject>,
    resolveCatalog: (JsonObject) -> CatalogModel?,
    maxDepth: Int,
): RowFlexibleSlotResult {
    val childIds = component[slotKey] as? JsonArray ?: return RowFlexibleSlotResult(0, emptyList())
    var flexibleTotal = 0
    val unconstrainedUnweighted = ArrayList<String>(childIds.size)
    for (item in childIds) {
        val childId = stringOf(item) ?: continue
        val childComp = components[childId] ?: continue
        val childModel = resolveCatalog(childComp) ?: continue
        val childName = stringOf(childComp["component"]) ?: continue
        val childOntology = childModel.ontologyOf(childName)
        val isFlexibleTextOrContainer =
            isTextOrInputComponent(childComp, childOntology) ||
                (childOntology.role == "container" &&
                    hasVisibleTextDescendant(childId, components, resolveCatalog, maxDepth).second)
        if (!isFlexibleTextOrContainer || hasFixedWidthConstraint(childComp)) continue
        flexibleTotal++
        if (!hasWeight(childComp)) {
            unconstrainedUnweighted.add(childId)
        }
    }
    return RowFlexibleSlotResult(flexibleTotal, unconstrainedUnweighted)
}

internal fun collectRowFlexibleChildIds(
    rowComp: JsonObject,
    components: Map<String, JsonObject>,
    models: Map<String, CatalogModel>,
    defaultCatalogId: String?,
    maxDepth: Int,
): Set<String> {
    val resolve: (JsonObject) -> CatalogModel? = { comp ->
        val id = stringOf(comp["@catalogId"] ?: comp["catalogId"]) ?: defaultCatalogId
        id?.let { models[it] }
    }
    val model = resolve(rowComp) ?: return emptySet()
    val compName = stringOf(rowComp["component"]) ?: return emptySet()
    val rowSlots = model.rowScopeSlotsByComponent[compName].orEmpty()
    if (rowSlots.isEmpty()) return emptySet()
    val result = LinkedHashSet<String>()
    for (slotKey in rowSlots) {
        val flex = rowFlexibleChildrenForSlot(rowComp, slotKey, components, resolve, maxDepth)
        if (flex.flexibleTotal >= 2 && flex.unconstrainedUnweighted.size >= 2) {
            result.addAll(flex.unconstrainedUnweighted)
        }
    }
    return result
}
