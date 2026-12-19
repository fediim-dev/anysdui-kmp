package dev.fediim.anysdui.agent.composite

import dev.fediim.anysdui.agent.AgentLimits
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Element accepted inside [SduiNode] child slots: either a nested [SduiNode] or a composite
 * [SduiSlotMarker] spliced as `{"$slot": "<name>"}`.
 *
 * reversible · confirm at the tag gate
 */
sealed interface SduiElement

/**
 * Placeholder splicing a declared composite `SLOT` or `INSTANCE_SWAP` property into a parent's
 * child slot during [SduiTreeBuilder.flatten].
 *
 * @throws IllegalArgumentException when [slotName] is blank.
 *
 * reversible · confirm at the tag gate
 */
data class SduiSlotMarker(val slotName: String) : SduiElement {
    init {
        require(slotName.isNotBlank()) { "slotName must not be blank" }
    }
}

/**
 * Immutable nested UI node compiled to flat A2UI 1.0 component entries by
 * [SduiTreeBuilder.flatten].
 *
 * [Invariant] [component] and [childrenSlot] are non-blank, [id] is non-blank when supplied, and
 * [props] never declares `"id"`, `"component"`, or a key already claimed by [childrenSlot] (when
 * [children] is non-empty), [namedSlots], or [namedListSlots].
 *
 * @throws IllegalArgumentException when any structural invariant is violated.
 *
 * reversible · confirm at the tag gate
 */
data class SduiNode(
    val component: String,
    val id: String? = null,
    val props: Map<String, JsonElement> = emptyMap(),
    val children: List<SduiElement> = emptyList(),
    val childrenSlot: String = "children",
    val namedSlots: Map<String, SduiElement> = emptyMap(),
    val namedListSlots: Map<String, List<SduiElement>> = emptyMap(),
) : SduiElement {
    init {
        require(component.isNotBlank()) { "component must not be blank" }
        require(id == null || id.isNotBlank()) { "id must not be blank when provided" }
        require(childrenSlot.isNotBlank()) { "childrenSlot must not be blank" }
        require(childrenSlot != "id" && childrenSlot != "component") {
            "childrenSlot '$childrenSlot' cannot be reserved key"
        }
        require("id" !in props && "component" !in props) {
            "props must not declare reserved keys 'id' or 'component'"
        }
        if (children.isNotEmpty()) {
            require(childrenSlot !in props) {
                "childrenSlot '$childrenSlot' collides with props key"
            }
            require(childrenSlot !in namedSlots) {
                "childrenSlot '$childrenSlot' collides with namedSlots key"
            }
            require(childrenSlot !in namedListSlots) {
                "childrenSlot '$childrenSlot' collides with namedListSlots key"
            }
        }
        for (slotKey in namedSlots.keys) {
            require(slotKey.isNotBlank()) { "namedSlots key must not be blank" }
            require(slotKey != "id" && slotKey != "component") {
                "namedSlots key '$slotKey' cannot be reserved key"
            }
            require(slotKey !in props) { "namedSlots key '$slotKey' collides with props key" }
            require(slotKey !in namedListSlots) {
                "namedSlots key '$slotKey' collides with namedListSlots key"
            }
        }
        for (slotKey in namedListSlots.keys) {
            require(slotKey.isNotBlank()) { "namedListSlots key must not be blank" }
            require(slotKey != "id" && slotKey != "component") {
                "namedListSlots key '$slotKey' cannot be reserved key"
            }
            require(slotKey !in props) { "namedListSlots key '$slotKey' collides with props key" }
        }
    }
}

/**
 * Pure `commonMain` deterministic tree builder compiling nested [SduiNode] trees into flat A2UI 1.0
 * component lists with deterministic `${rootId}__${component}_${n}` ID stitching.
 *
 * [Invariant] Iterative traversal only (zero recursion), deterministic pre-order emission, and
 * strict `maxComponents` and duplicate-ID enforcement.
 *
 * reversible · confirm at the tag gate
 */
object SduiTreeBuilder {

    /**
     * Constructs an [SduiNode] with optional explicit [id], scalar/object [props], default list
     * [children] under [childrenSlot], single-child [namedSlots], and multi-child [namedListSlots].
     *
     * reversible · confirm at the tag gate
     */
    fun h(
        component: String,
        id: String? = null,
        props: Map<String, JsonElement> = emptyMap(),
        children: List<SduiElement> = emptyList(),
        childrenSlot: String = "children",
        namedSlots: Map<String, SduiElement> = emptyMap(),
        namedListSlots: Map<String, List<SduiElement>> = emptyMap(),
    ): SduiNode =
        SduiNode(
            component = component,
            id = id,
            props = props,
            children = children,
            childrenSlot = childrenSlot,
            namedSlots = namedSlots,
            namedListSlots = namedListSlots,
        )

    /**
     * Builds a composite value-property marker `{"$prop": name}`.
     *
     * @throws IllegalArgumentException when [name] is blank.
     *
     * reversible · confirm at the tag gate
     */
    fun propMarker(name: String): JsonObject {
        require(name.isNotBlank()) { "prop name must not be blank" }
        return buildJsonObject { put(PROP_MARKER, name) }
    }

    /**
     * Builds a composite slot-splicing [SduiSlotMarker] rendered as `{"$slot": name}`.
     *
     * @throws IllegalArgumentException when [name] is blank.
     *
     * reversible · confirm at the tag gate
     */
    fun slotMarker(name: String): SduiSlotMarker = SduiSlotMarker(name)

    /**
     * Flattens [root] iteratively in pre-order into A2UI 1.0 component objects.
     *
     * The root receives `root.id ?: rootId`; every descendant without an explicit `id` receives the
     * first unused deterministic ID `${prefix}__${node.component}_${n}` (`n >= 1`, where `prefix`
     * is the resolved root ID).
     *
     * @throws IllegalArgumentException when [rootId] is blank, [maxComponents] is non-positive, the
     *   tree exceeds [maxComponents] nodes, or two nodes declare the same explicit ID.
     *
     * reversible · confirm at the tag gate
     */
    fun flatten(
        root: SduiNode,
        rootId: String = "root",
        maxComponents: Int = AgentLimits().maxComponentsPerSurface,
    ): List<JsonObject> {
        require(rootId.isNotBlank()) { "rootId must not be blank" }
        require(maxComponents > 0) { "maxComponents must be positive, got $maxComponents" }

        val prefix = root.id ?: rootId
        val usedIds = HashSet<String>()
        usedIds.add(prefix)

        // Pass 1: iteratively collect explicit IDs and enforce maxComponents before materializing.
        var nodeCount = 0
        val scanStack = ArrayDeque<SduiNode>()
        scanStack.addLast(root)
        while (scanStack.isNotEmpty()) {
            val current = scanStack.removeLast()
            nodeCount++
            require(nodeCount <= maxComponents) {
                "Tree exceeds maxComponents ($maxComponents)"
            }
            if (current !== root) {
                val explicit = current.id
                if (explicit != null) {
                    require(usedIds.add(explicit)) { "Duplicate explicit node id: '$explicit'" }
                }
            }
            pushChildNodesReversed(current, scanStack)
        }

        // Pass 2: assign deterministic IDs in pre-order and build flat A2UI component objects.
        val counters = HashMap<String, Int>()
        fun allocateId(node: SduiNode): String {
            node.id?.let {
                return it
            }
            var n = (counters[node.component] ?: 0) + 1
            while (true) {
                val candidate = "${prefix}__${node.component}_$n"
                if (usedIds.add(candidate)) {
                    counters[node.component] = n
                    return candidate
                }
                n++
            }
        }

        val out = ArrayList<JsonObject>(nodeCount)
        val emitStack = ArrayDeque<Pair<SduiNode, String>>()
        emitStack.addLast(root to prefix)
        while (emitStack.isNotEmpty()) {
            val (node, resolvedId) = emitStack.removeLast()
            val fields = LinkedHashMap<String, JsonElement>()
            fields["id"] = JsonPrimitive(resolvedId)
            fields["component"] = JsonPrimitive(node.component)
            for ((k, v) in node.props) {
                fields[k] = v
            }

            val pendingChildren = ArrayList<Pair<SduiNode, String>>()

            fun encodeElement(elem: SduiElement): JsonElement =
                when (elem) {
                    is SduiSlotMarker -> buildJsonObject { put(SLOT_MARKER, elem.slotName) }
                    is SduiNode -> {
                        val cid = allocateId(elem)
                        pendingChildren.add(elem to cid)
                        JsonPrimitive(cid)
                    }
                }

            if (node.children.isNotEmpty()) {
                fields[node.childrenSlot] = JsonArray(node.children.map(::encodeElement))
            }
            for ((slotKey, slotElem) in node.namedSlots) {
                fields[slotKey] = encodeElement(slotElem)
            }
            for ((slotKey, slotElems) in node.namedListSlots) {
                fields[slotKey] = JsonArray(slotElems.map(::encodeElement))
            }

            out.add(JsonObject(fields))
            for (i in pendingChildren.lastIndex downTo 0) {
                emitStack.addLast(pendingChildren[i])
            }
        }
        return out
    }

    private fun pushChildNodesReversed(node: SduiNode, stack: ArrayDeque<SduiNode>) {
        val childNodes = ArrayList<SduiNode>()
        for (elem in node.children) {
            if (elem is SduiNode) childNodes.add(elem)
        }
        for (elem in node.namedSlots.values) {
            if (elem is SduiNode) childNodes.add(elem)
        }
        for (list in node.namedListSlots.values) {
            for (elem in list) {
                if (elem is SduiNode) childNodes.add(elem)
            }
        }
        for (i in childNodes.lastIndex downTo 0) {
            stack.addLast(childNodes[i])
        }
    }
}
