package dev.fediim.anysdui.agent.ontology

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.validation.LintSeverity
import dev.fediim.anysdui.agent.validation.SurfaceLinter
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.ComponentOntology
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonObject

/**
 * Semantic, scope, accessibility, or layout defect reported by [OntologyReasoner.evaluate].
 *
 * [Invariant] All text fields are sanitized against prompt injection and bounded by `AgentLimits`.
 *
 * reversible · confirm at the tag gate
 */
data class OntologyFinding(
    val code: String,
    val severity: LintSeverity,
    val jsonPointer: String,
    val message: String,
    val hint: String,
)

/**
 * Deterministic component selection result returned by [OntologyReasoner.selectComponent].
 *
 * reversible · confirm at the tag gate
 */
data class ComponentSelection(
    val catalogId: String,
    val componentName: String,
    val ontology: ComponentOntology,
)

/**
 * Bound input control discovered within an action trigger's enclosing form container.
 *
 * reversible · confirm at the tag gate
 */
data class FormInputBinding(
    val componentId: String,
    val path: String,
    val valueType: String?,
)

/**
 * Iterative, closed-world ontology reasoner over parsed catalog component schemas.
 *
 * Evaluates nested interactive controls, property and modifier-op `x-requiresScope` compatibility
 * against parent slot `x-scope`, icon-only action accessibility labels, static layout heuristics,
 * and cycle/depth bounds without recursion. Also provides pure read-only role resolution and
 * enclosing-form input queries.
 *
 * [Invariant] Never mutates input component maps and performs zero network, I/O, or OWL/RDF
 * operations.
 *
 * reversible · confirm at the tag gate
 */
class OntologyReasoner
private constructor(
    private val models: Map<String, CatalogModel>,
    private val limits: AgentLimits,
) {
    /**
     * Resolves component names in [catalogId] matching [role] and all [requiredTraits].
     *
     * Results are ordered deterministically, placing [preferredName] first when it matches. Returns
     * an empty list when [catalogId] is unknown or no component matches.
     *
     * reversible · confirm at the tag gate
     */
    fun resolveRole(
        role: String,
        catalogId: String,
        requiredTraits: Set<String> = emptySet(),
        preferredName: String? = null,
    ): List<String> {
        val model = models[catalogId] ?: return emptyList()
        val candidates = model.roleIndex[role] ?: return emptyList()
        val matched =
            if (requiredTraits.isEmpty()) candidates
            else
                candidates.filter { name ->
                    val traits = model.ontologyOf(name).traits
                    requiredTraits.all { it in traits }
                }
        if (preferredName == null || preferredName !in matched) return matched
        return buildList(matched.size) {
            add(preferredName)
            for (name in matched) {
                if (name != preferredName) add(name)
            }
        }
    }

    /**
     * Deterministically selects the best matching component across [catalogIds] for [role].
     *
     * reversible · confirm at the tag gate
     */
    fun selectComponent(
        catalogIds: List<String>,
        role: String,
        requiredTraits: Set<String> = emptySet(),
        preferredTraits: Set<String> = emptySet(),
        valueType: String? = null,
    ): ComponentSelection? =
        selectBestComponent(models, catalogIds, role, requiredTraits, preferredTraits, valueType)

    /**
     * Returns bound input components sharing the nearest enclosing form container with [triggerId].
     *
     * Walks up parent links iteratively until an enclosing container holding bound inputs is
     * reached, then collects bound `role="input"` descendants in tree order without mutating
     * [components].
     *
     * reversible · confirm at the tag gate
     */
    fun enclosingFormInputs(
        components: Map<String, JsonObject>,
        triggerId: String,
        catalogId: String? = null,
    ): List<FormInputBinding> {
        if (triggerId !in components) return emptyList()
        val resolveCatalog: (JsonObject) -> CatalogModel? = { comp -> modelFor(comp, catalogId) }
        val parentOf = buildParentMap(components, resolveCatalog, limits.maxJsonDepth)
        val containerId =
            findEnclosingFormContainer(
                components,
                triggerId,
                parentOf,
                resolveCatalog,
                limits.maxJsonDepth,
            ) ?: return emptyList()

        val bindings = ArrayList<FormInputBinding>()
        val stack = ArrayDeque<Pair<String, Int>>()
        val visited = HashSet<String>()
        stack.addLast(containerId to 0)

        while (stack.isNotEmpty()) {
            val (id, depth) = stack.removeLast()
            if (depth > limits.maxJsonDepth || !visited.add(id)) continue
            val comp = components[id] ?: continue
            val model = modelFor(comp, catalogId)
            val compName = stringOf(comp["component"])
            val ontology =
                if (model != null && compName != null) model.ontologyOf(compName)
                else ComponentOntology.EMPTY

            if (ontology.role == "input") {
                val path = stringOf((comp["value"] as? JsonObject)?.get("@path"))
                if (path != null) {
                    bindings.add(FormInputBinding(id, path, ontology.valueType))
                }
            }
            if (id != containerId && ontology.role in OVERLAY_OR_NAV_ROLES) continue

            val slots =
                if (model != null && compName != null) model.slotKeysByComponent[compName].orEmpty()
                else emptySet()
            val edges = extractSlotEdges(comp, slots)
            for (i in edges.indices.reversed()) {
                val edge = edges[i]
                if (!edge.isTemplate) stack.addLast(edge.targetId to depth + 1)
            }
        }
        return bindings
    }

    /**
     * Evaluates semantic, scope, accessibility, layout, and graph-safety rules over [components].
     *
     * Traversal is strictly iterative and stops cyclic or over-depth branches with
     * [SurfaceLinter.CYCLIC_OR_DEEP_TREE].
     *
     * reversible · confirm at the tag gate
     */
    fun evaluate(
        components: Map<String, JsonObject>,
        catalogId: String? = null,
    ): List<OntologyFinding> {
        if (components.isEmpty()) return emptyList()
        val findings = ArrayList<OntologyFinding>()
        val visited = HashSet<String>(components.size)
        var seenEdgeContexts: HashSet<String>? = null
        var seenReexpansions: HashSet<String>? = null
        val stack = ArrayDeque<EvalFrame>()
        val activePath = ArrayList<String>()
        val activeSet = HashSet<String>()
        val maxSteps = (components.size.coerceAtLeast(limits.maxComponentsPerSurface)) * 4
        val resolveCatalog: (JsonObject) -> CatalogModel? = { comp -> modelFor(comp, catalogId) }
        var steps = 0

        fun evaluateFrom(startId: String) {
            stack.addLast(EvalFrame(startId, 0, null, null, null, null, null, null, false, 0))
            while (stack.isNotEmpty()) {
                val frame = stack.removeLast()
                while (activePath.size > frame.depth) {
                    activeSet.remove(activePath.removeAt(activePath.lastIndex))
                }
                if (++steps > maxSteps) {
                    findings.add(
                        sanitizedFinding(
                            SurfaceLinter.CYCLIC_OR_DEEP_TREE,
                            LintSeverity.ERROR,
                            "/${frame.id}",
                            "component tree traversal exceeded step limit at '${echoId(frame.id, limits)}'",
                            "simplify deeply shared component references",
                        )
                    )
                    stack.clear()
                    activePath.clear()
                    activeSet.clear()
                    return
                }
                if (frame.depth > limits.maxJsonDepth) {
                    findings.add(
                        sanitizedFinding(
                            SurfaceLinter.CYCLIC_OR_DEEP_TREE,
                            LintSeverity.ERROR,
                            "/${frame.id}",
                            "component tree depth exceeds maxJsonDepth (${limits.maxJsonDepth}) at '${echoId(frame.id, limits)}'",
                            "flatten deeply nested containers",
                        )
                    )
                    continue
                }
                val firstVisit = visited.add(frame.id)
                val component = components[frame.id] ?: continue
                val model = resolveCatalog(component)
                val compName = stringOf(component["component"])
                val ontology =
                    if (model != null && compName != null) model.ontologyOf(compName)
                    else ComponentOntology.EMPTY

                val shouldRecordEdge =
                    if (firstVisit || frame.parentId == null) {
                        true
                    } else {
                        val seen =
                            seenEdgeContexts ?: HashSet<String>().also { seenEdgeContexts = it }
                        seen.add(
                            "${frame.parentId}\u0000${frame.parentSlotScope}\u0000${frame.interactiveAncestor}\u0000${frame.id}"
                        )
                    }
                if (shouldRecordEdge) {
                    if (frame.interactiveAncestor != null) {
                        checkNestedInteractive(frame, compName, ontology, limits, findings)
                    }
                    if (
                        frame.parentId != null &&
                            (ontology.propertyRequiredScopes.isNotEmpty() ||
                                "modifier" in component)
                    ) {
                        checkScopes(frame, component, model, ontology, limits, findings)
                    }
                }
                if (firstVisit) {
                    if (ontology.role == "action") {
                        checkMissingA11yLabel(
                            frame,
                            component,
                            ontology,
                            components,
                            resolveCatalog,
                            limits,
                            findings,
                        )
                    }
                    if (ontology.role == "container") {
                        checkLayoutHeuristics(
                            frame,
                            component,
                            model,
                            compName,
                            ontology,
                            components,
                            resolveCatalog,
                            limits,
                            findings,
                        )
                    }
                }

                val slots =
                    if (model != null && compName != null)
                        model.slotKeysByComponent[compName].orEmpty()
                    else emptySet()
                if (slots.isEmpty()) continue
                val edges = extractSlotEdges(component, slots)
                if (edges.isEmpty()) continue
                val shouldExpand =
                    firstVisit ||
                        (frame.interactiveAncestor != null &&
                            (seenReexpansions ?: HashSet<String>().also { seenReexpansions = it })
                                .add("${frame.id}\u0000${frame.interactiveAncestor}"))
                if (!shouldExpand) continue

                activePath.add(frame.id)
                activeSet.add(frame.id)

                val nextInteractiveAncestor =
                    when {
                        ontology.role in OVERLAY_OR_NAV_ROLES -> null
                        isInteractiveControl(ontology) -> frame.id
                        else -> frame.interactiveAncestor
                    }
                val isScrollable = "scrollable" in ontology.traits
                val nextInsideScrollable = frame.insideScrollable || isScrollable
                val isNonScrollableColumn =
                    !nextInsideScrollable &&
                        ontology.role == "container" &&
                        COLUMN_SCOPE in ontology.propertyScopes.values
                val nextColumnDepth =
                    when {
                        nextInsideScrollable -> 0
                        isNonScrollableColumn -> frame.columnDepth + 1
                        else -> frame.columnDepth
                    }

                for (i in edges.indices.reversed()) {
                    val edge = edges[i]
                    if (edge.targetId in activeSet) {
                        findings.add(
                            sanitizedFinding(
                                SurfaceLinter.CYCLIC_OR_DEEP_TREE,
                                LintSeverity.ERROR,
                                "/${frame.id}/${edge.slotKey}",
                                "component '${echoId(edge.targetId, limits)}' forms a cycle in the surface tree",
                                "remove the circular reference back to '${echoId(edge.targetId, limits)}'",
                            )
                        )
                        continue
                    }
                    stack.addLast(
                        EvalFrame(
                            id = edge.targetId,
                            depth = frame.depth + 1,
                            parentId = frame.id,
                            parentName = compName,
                            parentCatalogModel = model,
                            parentOntology = ontology,
                            parentSlotScope = ontology.propertyScopes[edge.slotKey],
                            interactiveAncestor = nextInteractiveAncestor,
                            insideScrollable = nextInsideScrollable,
                            columnDepth = nextColumnDepth,
                        )
                    )
                }
            }
            while (activePath.isNotEmpty()) {
                activeSet.remove(activePath.removeAt(activePath.lastIndex))
            }
        }

        if ("root" in components) evaluateFrom("root")
        var referencedIds: HashSet<String>? = null
        for (id in components.keys) {
            if (id in visited) continue
            val refs =
                referencedIds
                    ?: HashSet<String>(components.size).also { set ->
                        for ((_, comp) in components) {
                            val compModel = modelFor(comp, catalogId) ?: continue
                            val compName = stringOf(comp["component"]) ?: continue
                            val slots = compModel.slotKeysByComponent[compName].orEmpty()
                            if (slots.isEmpty()) continue
                            for (edge in extractSlotEdges(comp, slots)) set.add(edge.targetId)
                        }
                        referencedIds = set
                    }
            if (id !in refs) evaluateFrom(id)
        }
        for (id in components.keys) {
            if (id !in visited) evaluateFrom(id)
        }
        return findings
    }

    internal fun slotEdgesOf(component: JsonObject, catalogId: String?): List<SlotEdge> {
        val model = modelFor(component, catalogId) ?: return emptyList()
        val compName = stringOf(component["component"]) ?: return emptyList()
        val slots = model.slotKeysByComponent[compName].orEmpty()
        return if (slots.isEmpty()) emptyList() else extractSlotEdges(component, slots)
    }

    internal fun rowFlexibleChildIds(
        rowComp: JsonObject,
        components: Map<String, JsonObject>,
        catalogId: String?,
    ): Set<String> =
        collectRowFlexibleChildIds(rowComp, components, models, catalogId, limits.maxJsonDepth)

    internal fun ontologyOf(componentName: String, catalogId: String?): ComponentOntology =
        catalogId?.let { models[it]?.ontologyOf(componentName) } ?: ComponentOntology.EMPTY

    internal fun isInput(componentName: String, catalogId: String?): Boolean =
        ontologyOf(componentName, catalogId).role == "input"

    internal fun isModalOverlay(componentName: String, catalogId: String?): Boolean {
        val model = catalogId?.let { models[it] } ?: return false
        val ontology = model.ontologyOf(componentName)
        return ontology.role == "overlay" && "interactive" !in ontology.traits
    }

    internal fun isPlainText(componentName: String, catalogId: String?): Boolean =
        "plain_text" in ontologyOf(componentName, catalogId).traits

    internal fun isCard(componentName: String, catalogId: String?): Boolean =
        "card" in ontologyOf(componentName, catalogId).traits

    internal fun isLayoutContainer(componentName: String, catalogId: String?): Boolean {
        val ontology = ontologyOf(componentName, catalogId)
        return ontology.role == "container" && "card" !in ontology.traits
    }

    internal fun hasValueProperty(componentName: String, catalogId: String?): Boolean {
        val model = catalogId?.let { models[it] } ?: return false
        return componentName in model.hasValuePropertyByComponent
    }

    private fun modelFor(component: JsonObject, defaultCatalogId: String?): CatalogModel? {
        val resolvedId =
            stringOf(component["@catalogId"] ?: component["catalogId"]) ?: defaultCatalogId
        return resolvedId?.let { models[it] }
    }

    companion object {
        /**
         * Canonical warning code for multi-text `Row` containers missing flexible weights.
         * reversible · confirm at the tag gate
         */
        const val ROW_MULTI_TEXT_MISSING_WEIGHT: String = SurfaceLinter.ROW_MISSING_WEIGHT

        /**
         * Creates an [OntologyReasoner] from parsed [RcCatalog] definitions with an optional
         * [overlay]. reversible · confirm at the tag gate
         */
        fun fromCatalogs(
            catalogs: List<RcCatalog>,
            limits: AgentLimits = AgentLimits(),
            overlay: OntologyOverlay = OntologyOverlay.EMPTY,
        ): OntologyReasoner =
            OntologyReasoner(
                catalogs.associate { it.catalogId to buildCatalogModel(it, overlay) },
                limits,
            )

        /** 2-arg compatibility overload for [fromCatalogs]. reversible · confirm at the tag gate */
        fun fromCatalogs(
            catalogs: List<RcCatalog>,
            limits: AgentLimits = AgentLimits(),
        ): OntologyReasoner = fromCatalogs(catalogs, limits, OntologyOverlay.EMPTY)

        /**
         * Creates an [OntologyReasoner] from [CatalogValidator] instances with an optional
         * [overlay]. reversible · confirm at the tag gate
         */
        fun fromValidators(
            validators: List<CatalogValidator>,
            limits: AgentLimits = AgentLimits(),
            overlay: OntologyOverlay = OntologyOverlay.EMPTY,
        ): OntologyReasoner =
            OntologyReasoner(
                validators.associate { it.catalogId to buildCatalogModel(it, overlay) },
                limits,
            )

        /**
         * 2-arg compatibility overload for [fromValidators]. reversible · confirm at the tag gate
         */
        fun fromValidators(
            validators: List<CatalogValidator>,
            limits: AgentLimits = AgentLimits(),
        ): OntologyReasoner = fromValidators(validators, limits, OntologyOverlay.EMPTY)
    }
}
