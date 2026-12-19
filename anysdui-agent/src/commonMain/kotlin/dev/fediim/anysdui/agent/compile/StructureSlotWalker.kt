package dev.fediim.anysdui.agent.compile

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeDefinition
import dev.fediim.anysdui.agent.composite.CompositeExpander
import dev.fediim.anysdui.agent.composite.CompositeExpansionResult
import dev.fediim.anysdui.agent.composite.CompositeLimits
import dev.fediim.anysdui.agent.composite.CompositePropertyType
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.stringOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class WalkedNodes(
    val components: List<JsonObject>,
    val synthesizedIds: Map<String, String>,
)

private class WalkTask(
    val node: JsonObject,
    val forcedId: String,
    val depth: Int,
    val pointer: String,
)

internal class StructureSlotWalker(
    private val index: CatalogSchemaIndex,
    private val composites: CompositeRegistry,
    private val limits: AgentLimits,
    private val preserveExplicitIds: Boolean,
    private val surfaceCatalogId: String?,
    private val reservedIds: Set<String> = emptySet(),
) {
    private val usedIds = HashSet<String>(reservedIds)
    private val synthesizedIds = LinkedHashMap<String, String>()
    private var nextSeq = 1
    private var editMode = false

    fun walkAndExpand(
        roots: List<JsonObject>,
        isCreateMode: Boolean,
        existingComponentBytes: Int = 0,
    ): WalkedNodes {
        editMode = !isCreateMode
        val initialTasks = ArrayList<WalkTask>(roots.size)
        val assignedForRoots = ArrayList<String>(roots.size)
        for (i in roots.indices) {
            val node = roots[i]
            val isRoot = isCreateMode && i == 0
            val ptr = if (isCreateMode) "/root" else "/upsert/$i"
            val id = assignId(node, isRoot, ptr)
            assignedForRoots += id
            initialTasks += WalkTask(node, id, 1, ptr)
        }

        val flat = runWalkQueue(initialTasks)
        val (expanded, expandedAny) = expandComposites(flat, existingComponentBytes)
        val finalList =
            if (!expandedAny) {
                flat
            } else {
                expanded.forEach { node -> stringOf(node["id"])?.let { usedIds += it } }
                val postTasks = expanded.mapIndexed { i, node ->
                    val id =
                        stringOf(node["id"])
                            ?: assignId(node, isRoot = false, pointer = "/components/$i")
                    WalkTask(node, id, 1, "/components/$i")
                }
                runWalkQueue(postTasks)
            }

        val ordered = orderTopDown(finalList, assignedForRoots.firstOrNull())
        return WalkedNodes(ordered, synthesizedIds.toMap())
    }

    private fun runWalkQueue(initialTasks: List<WalkTask>): List<JsonObject> {
        val queue = ArrayDeque<WalkTask>(initialTasks.size)
        initialTasks.forEach(queue::addLast)
        val flat = ArrayList<JsonObject>(initialTasks.size)
        while (queue.isNotEmpty()) {
            val task = queue.removeFirst()
            if (task.depth > limits.maxJsonDepth) {
                compileError(
                    task.pointer,
                    "structure depth exceeds maxJsonDepth (${limits.maxJsonDepth})",
                    limits,
                )
            }
            if (flat.size >= limits.maxComponentsPerSurface) {
                compileError(
                    task.pointer,
                    "component count exceeds maxComponentsPerSurface (${limits.maxComponentsPerSurface})",
                    limits,
                )
            }
            flat.add(processNode(task, queue))
        }
        return flat
    }

    private fun processNode(task: WalkTask, queue: ArrayDeque<WalkTask>): JsonObject {
        val node = task.node
        val compNameComposite = stringOf(node["\$composite"]) ?: stringOf(node["composite"])
        val archName = stringOf(node["\$archetype"]) ?: stringOf(node["archetype"])
        val hasComponentOrRole = "component" in node || "\$role" in node
        val hasArchKey = "\$archetype" in node || "archetype" in node
        val hasCompKey = "\$composite" in node || "composite" in node
        if (
            hasArchKey &&
                ("\$archetype" in node && "archetype" in node || hasCompKey || hasComponentOrRole)
        ) {
            compileError(
                task.pointer,
                "archetype node cannot combine \$archetype, archetype, composite, or component",
                limits,
            )
        }
        val macroName = compNameComposite ?: archName
        if (macroName != null) {
            return processCompositeNode(task, macroName, queue)
        }

        val rawComponent = stringOf(node["component"])
        val role = stringOf(node["\$role"])
        val resolvedCatalog = index.resolveComponentCatalog(node, rawComponent, surfaceCatalogId)
        val componentName =
            rawComponent
                ?: role?.let { index.resolveRoleComponent(it, resolvedCatalog, task.pointer, node) }
                ?: compileError(
                    task.pointer,
                    "node must declare 'component', '\$role', or '\$composite'",
                    limits,
                    ModelErrorKind.MISSING_REQUIRED,
                )

        val effectiveCatalog = index.resolveComponentCatalog(node, componentName, surfaceCatalogId)
        val out = LinkedHashMap<String, JsonElement>(node.size + 2)
        out["id"] = JsonPrimitive(task.forcedId)
        out["component"] = JsonPrimitive(componentName)
        if (
            effectiveCatalog != null &&
                effectiveCatalog != surfaceCatalogId &&
                "@catalogId" !in node &&
                "catalogId" !in node
        ) {
            out["@catalogId"] = JsonPrimitive(effectiveCatalog)
        }

        val nestedSlots = index.nestedArraySlotKeys(effectiveCatalog, componentName)
        for ((key, value) in node) {
            if (key == "id" || key == "component" || key == "\$role") continue
            val slotKind = index.slotKindOf(effectiveCatalog, componentName, key)
            val childPointer = "${task.pointer}/$key"
            when {
                slotKind == "Child" || slotKind == "ComponentId" -> {
                    out[key] = hoistSingleSlot(value, task.depth, childPointer, queue)
                }
                slotKind == "ChildList" -> {
                    out[key] = hoistChildListSlot(value, task.depth, childPointer, queue)
                }
                key in nestedSlots && value is JsonArray -> {
                    out[key] =
                        hoistNestedArraySlots(
                            value,
                            nestedSlots.getValue(key),
                            task.depth,
                            childPointer,
                            queue,
                        )
                }
                else -> out[key] = value
            }
        }
        return JsonObject(out)
    }

    private fun processCompositeNode(
        task: WalkTask,
        compositeName: String,
        queue: ArrayDeque<WalkTask>,
    ): JsonObject {
        val node = task.node
        val def = composites.definitions[compositeName]
        val out = LinkedHashMap<String, JsonElement>(node.size + 1)
        out["id"] = JsonPrimitive(task.forcedId)
        for ((key, value) in node) {
            if (key == "id") continue
            val outKey =
                when (key) {
                    "\$archetype" -> "\$composite"
                    "archetype" -> "composite"
                    else -> key
                }
            when {
                key == "props" && value is JsonObject && def != null -> {
                    out[outKey] = normalizeCompositeProps(value, def)
                }
                key == "slots" && value is JsonObject -> {
                    out[outKey] =
                        hoistCompositeSlots(value, task.depth, "${task.pointer}/slots", queue)
                }
                else -> out[outKey] = value
            }
        }
        return JsonObject(out)
    }

    private fun normalizeCompositeProps(
        props: JsonObject,
        def: CompositeDefinition,
    ): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(props.size)
        for ((k, v) in props) {
            val propDef = def.properties[k]
            out[k] =
                if (propDef?.type == CompositePropertyType.ACTION) normalizeActionProp(v) else v
        }
        return JsonObject(out)
    }

    private fun hoistCompositeSlots(
        slots: JsonObject,
        parentDepth: Int,
        pointer: String,
        queue: ArrayDeque<WalkTask>,
    ): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(slots.size)
        for ((slotName, slotValue) in slots) {
            val slotPtr = "$pointer/$slotName"
            out[slotName] =
                when (slotValue) {
                    is JsonArray -> {
                        val ids = ArrayList<JsonElement>(slotValue.size)
                        for (i in slotValue.indices) {
                            ids += hoistSingleSlot(slotValue[i], parentDepth, "$slotPtr/$i", queue)
                        }
                        JsonArray(ids)
                    }
                    is JsonObject -> {
                        JsonArray(listOf(hoistSingleSlot(slotValue, parentDepth, slotPtr, queue)))
                    }
                    else -> slotValue
                }
        }
        return JsonObject(out)
    }

    private fun hoistSingleSlot(
        value: JsonElement,
        parentDepth: Int,
        pointer: String,
        queue: ArrayDeque<WalkTask>,
    ): JsonElement {
        if (value !is JsonObject) return value
        val childId = assignId(value, isRoot = false, pointer = pointer)
        queue.addLast(WalkTask(value, childId, parentDepth + 1, pointer))
        return JsonPrimitive(childId)
    }

    private fun hoistChildListSlot(
        value: JsonElement,
        parentDepth: Int,
        pointer: String,
        queue: ArrayDeque<WalkTask>,
    ): JsonElement =
        when (value) {
            is JsonArray -> {
                val ids = ArrayList<JsonElement>(value.size)
                for (i in value.indices) {
                    ids += hoistSingleSlot(value[i], parentDepth, "$pointer/$i", queue)
                }
                JsonArray(ids)
            }
            is JsonObject -> {
                val templateObj =
                    (value["template"] as? JsonObject) ?: (value["componentId"] as? JsonObject)
                if (templateObj == null) {
                    value
                } else {
                    val templateId =
                        assignId(templateObj, isRoot = false, pointer = "$pointer/template")
                    queue.addLast(
                        WalkTask(templateObj, templateId, parentDepth + 1, "$pointer/template")
                    )
                    val out = LinkedHashMap<String, JsonElement>()
                    value["path"]?.let { out["path"] = it }
                    out["componentId"] = JsonPrimitive(templateId)
                    JsonObject(out)
                }
            }
            else -> value
        }

    private fun hoistNestedArraySlots(
        items: JsonArray,
        slotFields: Set<String>,
        parentDepth: Int,
        pointer: String,
        queue: ArrayDeque<WalkTask>,
    ): JsonArray {
        val out = ArrayList<JsonElement>(items.size)
        for (i in items.indices) {
            val item = items[i]
            if (item !is JsonObject) {
                out += item
                continue
            }
            val itemOut = LinkedHashMap<String, JsonElement>(item.size)
            for ((k, v) in item) {
                itemOut[k] =
                    if (k in slotFields) hoistSingleSlot(v, parentDepth, "$pointer/$i/$k", queue)
                    else v
            }
            out += JsonObject(itemOut)
        }
        return JsonArray(out)
    }

    private fun expandComposites(
        flat: List<JsonObject>,
        existingComponentBytes: Int,
    ): Pair<List<JsonObject>, Boolean> {
        if (flat.none { "composite" in it || "\$composite" in it }) return flat to false
        val compositeLimits = CompositeLimits.fromAgentLimits(limits)
        val expander = CompositeExpander(composites, compositeLimits, strictRfc0012 = false)
        return when (val result = expander.expand(flat, existingComponentBytes)) {
            is CompositeExpansionResult.Expanded -> result.components to true
            is CompositeExpansionResult.Refused ->
                compileError(
                    "/root",
                    result.error.message,
                    limits,
                    unknownName = result.error.compositeName,
                )
        }
    }

    private fun orderTopDown(
        components: List<JsonObject>,
        firstRootId: String?,
    ): List<JsonObject> {
        if (components.size <= 1) return components
        val byId = LinkedHashMap<String, JsonObject>(components.size)
        for (c in components) {
            val id = stringOf(c["id"]) ?: return components
            if (id in byId) return components
            byId[id] = c
        }
        val ordered = ArrayList<JsonObject>(components.size)
        val visited = HashSet<String>(components.size)
        val stack = ArrayDeque<String>()

        fun pushSubtree(startId: String) {
            stack.addLast(startId)
            while (stack.isNotEmpty()) {
                val id = stack.removeLast()
                if (!visited.add(id)) continue
                val comp = byId[id] ?: continue
                ordered += comp
                val cat =
                    index.resolveComponentCatalog(
                        comp,
                        stringOf(comp["component"]),
                        surfaceCatalogId,
                    )
                val edges = index.reasoner.slotEdgesOf(comp, cat)
                for (i in edges.indices.reversed()) {
                    val target = edges[i].targetId
                    if (target in byId && target !in visited) stack.addLast(target)
                }
            }
        }

        val start = if ("root" in byId) "root" else firstRootId
        if (start != null && start in byId) pushSubtree(start)
        for (id in byId.keys) {
            if (id !in visited) pushSubtree(id)
        }
        return ordered
    }

    private fun assignId(node: JsonObject, isRoot: Boolean, pointer: String): String {
        val explicit = stringOf(node["id"])?.takeIf { it.isNotBlank() }
        if (isRoot) {
            if (explicit != null && explicit != "root" && explicit !in usedIds) {
                synthesizedIds[explicit] = "root"
            } else if (explicit == null) {
                synthesizedIds[pointer] = "root"
            }
            usedIds += "root"
            return "root"
        }
        if (
            explicit != null &&
                (preserveExplicitIds ||
                    (editMode && (explicit in reservedIds || explicit == "root")))
        ) {
            if (explicit in reservedIds) return explicit
            usedIds += explicit
            return explicit
        }
        while (true) {
            val candidate = "node_${nextSeq++}"
            if (candidate !in usedIds) {
                usedIds += candidate
                synthesizedIds[explicit ?: pointer] = candidate
                return candidate
            }
        }
    }
}
