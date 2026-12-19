package dev.fediim.anysdui.agent.composite

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Outcome of iteratively expanding composite instances inside a component list. */
sealed interface CompositeExpansionResult {
    /** Number of body nodes materialized before completion or refusal. */
    val emittedNodes: Int

    /** All composite instances expanded within [CompositeLimits] into [components]. */
    class Expanded(val components: List<JsonObject>, override val emittedNodes: Int) :
        CompositeExpansionResult

    /** Expansion stopped early at [error] before exceeding configured limits. */
    class Refused(val error: CompositeError, override val emittedNodes: Int) :
        CompositeExpansionResult
}

/**
 * Iterative, cycle-safe, bounded expander for composite instances against [registry].
 *
 * [Invariant] Zero recursion, live depth/node/payload bounds enforced before full allocation, and
 * literal `$prop` values are spliced directly without re-expansion or ID rewriting.
 */
class CompositeExpander(
    val registry: CompositeRegistry,
    val limits: CompositeLimits = CompositeLimits(),
    val strictRfc0012: Boolean = false,
) {
    /**
     * Expands every composite instance in [components], accounting for [initialPayloadBytes] in the
     * frame payload budget. Returns immediately with `emittedNodes == 0` if no instance exists.
     */
    fun expand(
        components: List<JsonObject>,
        initialPayloadBytes: Int = 0,
    ): CompositeExpansionResult {
        require(initialPayloadBytes >= 0) {
            "initialPayloadBytes must be non-negative, got $initialPayloadBytes"
        }
        if (initialPayloadBytes.toLong() > limits.maxPayloadBytes.toLong()) {
            return CompositeExpansionResult.Refused(
                CompositeError(
                    message = "frame exceeds max payload bytes (${limits.maxPayloadBytes})",
                    limit = CompositeLimitKind.MAX_PAYLOAD_BYTES,
                ),
                0,
            )
        }
        if (
            components.none {
                COMPOSITE_KEY in it || (!strictRfc0012 && DOLLAR_COMPOSITE_KEY in it)
            }
        ) {
            return CompositeExpansionResult.Expanded(components, 0)
        }
        return ExpansionRunner(registry, limits, strictRfc0012, components, initialPayloadBytes)
            .run()
    }
}

private val NAME_KEYS = setOf(COMPOSITE_KEY, DOLLAR_COMPOSITE_KEY, "component")
private val STRICT_KEYS = setOf("id", COMPOSITE_KEY, "props", "slots")
private val AGENT_KEYS = setOf("id", COMPOSITE_KEY, DOLLAR_COMPOSITE_KEY, "props", "slots")
private val CHILD_REF_KEYS = setOf("content", "children", "child")

private class ExpansionStop(val error: CompositeError) : RuntimeException()

private class Level(val nodes: Iterator<JsonObject>, val depth: Int)

private class Resolved(val props: Map<String, JsonElement>, val slots: Map<String, List<String>>)

private sealed interface BuildFrame

private class BuildObjFrame(
    val entries: Iterator<Map.Entry<String, JsonElement>>,
    val out: LinkedHashMap<String, JsonElement>,
    val inLiteralData: Boolean = false,
    var pendingKey: String? = null,
) : BuildFrame

private class BuildArrFrame(
    val items: Iterator<JsonElement>,
    val out: MutableList<JsonElement>,
    val inLiteralData: Boolean = false,
) : BuildFrame

private class ExpansionRunner(
    private val registry: CompositeRegistry,
    private val limits: CompositeLimits,
    private val strict: Boolean,
    private val components: List<JsonObject>,
    initialPayloadBytes: Int,
) {
    private val frameIds = components.mapNotNull { stringOrNull(it["id"]) }.toSet()
    private val used = HashSet(frameIds)
    private val slotChildren = HashSet<String>()
    private val slotRefs = HashMap<String, MutableSet<String>>()
    private val origin = HashMap<String, Pair<String, String>>()
    private val out = mutableListOf<JsonObject>()
    private var built = 0
    private var count = components.count { !isInst(it) }
    private var payload: Long =
        initialPayloadBytes.toLong() +
            components.filter { !isInst(it) }.sumOf { bytesOf(it).toLong() }
    private var top = ""
    private var topName = ""

    private fun isInst(n: JsonObject) = COMPOSITE_KEY in n || (!strict && DOLLAR_COMPOSITE_KEY in n)

    private fun q(s: String) = echo(s, limits.maxEchoedChars)

    private fun stop(msg: String, limit: CompositeLimitKind? = null): Nothing =
        throw ExpansionStop(
            CompositeError(
                msg,
                limit,
                topName.takeIf { it.isNotEmpty() },
                top.takeIf { it.isNotEmpty() }?.take(limits.maxIdChars),
            )
        )

    private fun charge(bytes: Int) {
        payload += bytes.toLong()
        if (payload > limits.maxPayloadBytes.toLong()) {
            stop(
                "composite ${q(topName)} instance ${q(top)} makes the frame too large",
                CompositeLimitKind.MAX_PAYLOAD_BYTES,
            )
        }
    }

    fun run(): CompositeExpansionResult =
        try {
            expandAll()
            checkSlotCycle()
            CompositeExpansionResult.Expanded(out, built)
        } catch (e: ExpansionStop) {
            CompositeExpansionResult.Refused(e.error, built)
        }

    private fun expandAll() {
        val stack = ArrayDeque<Level>()
        stack.addLast(Level(components.iterator(), 0))
        while (stack.isNotEmpty()) {
            val level = stack.last()
            if (!level.nodes.hasNext()) {
                stack.removeLast()
                continue
            }
            val node = level.nodes.next()
            if (strict && DOLLAR_COMPOSITE_KEY in node) {
                if (level.depth == 0) {
                    top = stringOrNull(node["id"]).orEmpty()
                    topName = stringOrNull(node[DOLLAR_COMPOSITE_KEY]).orEmpty()
                }
                stop("\$composite is not allowed in strict RFC-0012 mode")
            }
            if (!isInst(node)) {
                out += node
                continue
            }
            val both = !strict && COMPOSITE_KEY in node && DOLLAR_COMPOSITE_KEY in node
            val compName =
                stringOrNull(node[COMPOSITE_KEY])
                    ?: if (!strict) stringOrNull(node[DOLLAR_COMPOSITE_KEY]) else null
            val instId = stringOrNull(node["id"])?.takeIf { it.isNotBlank() }
            if (level.depth == 0) {
                top = instId.orEmpty()
                topName = compName.orEmpty()
            }
            if (both)
                stop(
                    "instance ${q(instId.orEmpty())} cannot declare both composite and \$composite"
                )
            if (instId == null) stop("an instance needs a string id")
            val def =
                compName?.let { registry.definitions[it] }
                    ?: stop(
                        "instance ${q(instId)} uses an unknown composite ${q(compName.orEmpty())}"
                    )
            if (level.depth + 1 > limits.maxCompositeDepth) {
                stop(
                    "composite ${q(def.name)} nests deeper than ${limits.maxCompositeDepth}",
                    CompositeLimitKind.MAX_COMPOSITE_DEPTH,
                )
            }
            val resolved = resolve(node, def, if (level.depth == 0) frameIds else used)
            val ids = newIds(instId, def)
            stack.addLast(
                Level(
                    def.body.map { buildNode(it, resolved, ids, def) }.iterator(),
                    level.depth + 1,
                )
            )
        }
    }

    private fun resolve(node: JsonObject, def: CompositeDefinition, scope: Set<String>): Resolved {
        val allowed = if (strict) STRICT_KEYS else AGENT_KEYS
        val who = "instance ${q(stringOrNull(node["id"]).orEmpty())} of ${q(def.name)}"
        if (!allowed.containsAll(node.keys)) stop("$who has a key other than $allowed")
        val given =
            (node["props"] ?: JsonObject(emptyMap())) as? JsonObject
                ?: stop("$who: props must be an object")
        val slotsGiven =
            (node["slots"] ?: JsonObject(emptyMap())) as? JsonObject
                ?: stop("$who: slots must be an object")

        for ((k, v) in given) {
            val p = def.properties[k]
            if (
                p == null ||
                    !p.type.isValueType ||
                    !isValidPropertyValue(p.type, v, p.variantOptions)
            ) {
                stop("$who: prop ${q(k)} is not declared or has the wrong type")
            }
        }
        val props = HashMap<String, JsonElement>()
        for ((k, p) in def.properties) {
            if (p.type.isValueType)
                props[k] = given[k] ?: p.default ?: stop("$who: prop ${q(k)} is required")
        }
        val slots = HashMap<String, List<String>>()
        val seen = HashSet<String>()
        for ((k, v) in slotsGiven) {
            val p = def.properties[k]
            if (p == null || !p.type.isSlotType) stop("$who: slot ${q(k)} is not declared")
            val ids = (v as? JsonArray)?.map { stringOrNull(it) }
            if (ids == null || ids.any { it == null }) stop("$who: slot ${q(k)} needs an id array")
            if (p.type == CompositePropertyType.INSTANCE_SWAP && ids.size != 1)
                stop("$who: slot ${q(k)} needs exactly one id")
            val clean = ids.filterNotNull()
            for (id in clean) {
                if (id !in scope) stop("$who: slot child ${q(id)} is not in the frame")
                if (!seen.add(id)) stop("$who: slot child ${q(id)} is used twice")
            }
            slots[k] = clean
        }
        for ((k, p) in def.properties) {
            if (p.type == CompositePropertyType.INSTANCE_SWAP && k !in slots)
                stop("$who: slot ${q(k)} needs exactly one id")
            if (p.type == CompositePropertyType.SLOT && k !in slots) slots[k] = emptyList()
        }
        return Resolved(props, slots)
    }

    private fun newIds(instanceId: String, def: CompositeDefinition): Map<String, String> {
        val root = def.rootId
        val ids = HashMap<String, String>()
        for (node in def.body) {
            val bodyId = stringOrNull(node["id"])!!
            val id = if (bodyId == root) instanceId else "${instanceId}__$bodyId"
            if (id.length > limits.maxIdChars) stop("an expanded id of ${q(def.name)} is too long")
            if (bodyId != root && !used.add(id))
                stop("expanded id ${q(id)} of ${q(def.name)} collides with an existing id")
            origin[id] = top to topName
            ids[bodyId] = id
        }
        return ids
    }

    private fun resolveSlot(
        name: String,
        r: Resolved,
        def: CompositeDefinition,
        isNodeInst: Boolean,
        emittedId: String?,
    ): JsonElement {
        val children = r.slots.getValue(name)
        for (id in children) {
            if (!isNodeInst) {
                if (!slotChildren.add(id)) stop("slot child ${q(id)} is used twice")
                if (emittedId != null) slotRefs.getOrPut(emittedId) { HashSet() }.add(id)
            }
            charge(id.encodeToByteArray().size + 4)
        }
        return if (def.properties.getValue(name).type == CompositePropertyType.INSTANCE_SWAP) {
            JsonPrimitive(children.single())
        } else {
            JsonArray(children.map(::JsonPrimitive))
        }
    }

    private fun buildNode(
        node: JsonObject,
        r: Resolved,
        ids: Map<String, String>,
        def: CompositeDefinition,
    ): JsonObject {
        built++
        val isNodeInst = isInst(node)
        val emittedId = stringOrNull(node["id"])?.let { ids[it] }
        if (!isNodeInst) count++
        if (
            count > limits.maxComponents ||
                built > limits.maxComponents * (limits.maxCompositeDepth + 1)
        ) {
            stop(
                "composite ${q(topName)} instance ${q(top)} has too many components",
                CompositeLimitKind.MAX_COMPONENTS,
            )
        }
        val stack = ArrayDeque<BuildFrame>()

        fun pushOrInline(
            v: JsonElement,
            inLiteral: Boolean,
            onInline: (JsonElement) -> Unit,
            onDescend: () -> Unit,
        ) {
            when (v) {
                is JsonPrimitive -> {
                    val e =
                        if (!inLiteral && v.isString) ids[v.content]?.let(::JsonPrimitive) ?: v
                        else v
                    charge(
                        if (e.isString) e.content.encodeToByteArray().size + 2 else e.content.length
                    )
                    onInline(e)
                }
                is JsonObject -> {
                    val m = markerOf(v)
                    when {
                        m == null -> {
                            charge(v.keys.sumOf { it.encodeToByteArray().size + 4 })
                            onDescend()
                            stack.addLast(
                                BuildObjFrame(v.entries.iterator(), LinkedHashMap(), inLiteral)
                            )
                        }
                        m.first == PROP_MARKER -> {
                            val pv = r.props.getValue(m.second!!)
                            charge(bytesOf(pv))
                            onInline(pv)
                        }
                        else -> onInline(resolveSlot(m.second!!, r, def, isNodeInst, emittedId))
                    }
                }
                is JsonArray -> {
                    onDescend()
                    stack.addLast(BuildArrFrame(v.iterator(), mutableListOf(), inLiteral))
                }
            }
        }

        charge(node.keys.sumOf { it.encodeToByteArray().size + 4 })
        stack.addLast(BuildObjFrame(node.entries.iterator(), LinkedHashMap()))
        while (stack.isNotEmpty()) {
            when (val frame = stack.last()) {
                is BuildObjFrame -> {
                    if (!frame.entries.hasNext()) {
                        val obj = JsonObject(frame.out)
                        stack.removeLast()
                        if (stack.isEmpty()) return obj
                        deliverBuild(stack.last(), obj)
                        continue
                    }
                    val (k, v) = frame.entries.next()
                    if (k in NAME_KEYS && v is JsonPrimitive && v.isString) {
                        charge(v.content.encodeToByteArray().size + 2)
                        frame.out[k] = v
                    } else {
                        val childLiteral =
                            frame.inLiteralData || k in NON_UI_KEYS || (isNodeInst && k == "props")
                        pushOrInline(
                            v,
                            childLiteral,
                            { frame.out[k] = it },
                            { frame.pendingKey = k },
                        )
                    }
                }
                is BuildArrFrame -> {
                    if (!frame.items.hasNext()) {
                        stack.removeLast()
                        deliverBuild(stack.last(), JsonArray(frame.out))
                        continue
                    }
                    val item = frame.items.next()
                    val m = (item as? JsonObject)?.let(::markerOf)
                    if (m?.first == SLOT_MARKER) {
                        val spliced = resolveSlot(m.second!!, r, def, isNodeInst, emittedId)
                        if (spliced is JsonArray) frame.out.addAll(spliced)
                        else frame.out.add(spliced)
                    } else {
                        pushOrInline(item, frame.inLiteralData, { frame.out.add(it) }, {})
                    }
                }
            }
        }
        error("unreachable")
    }

    private fun checkSlotCycle() {
        val byId = out.mapNotNull { n -> stringOrNull(n["id"])?.let { it to n } }.toMap()
        val edges = byId.mapValues { (id, n) ->
            (namedStrings(n) + slotRefs[id].orEmpty()).filter { it in byId }
        }
        val state = HashMap<String, Boolean>()
        for (start in byId.keys) {
            if (start in state) continue
            val stack = ArrayDeque<Pair<String, Iterator<String>>>()
            state[start] = false
            stack.addLast(start to edges.getValue(start).iterator())
            while (stack.isNotEmpty()) {
                val (id, children) = stack.last()
                if (!children.hasNext()) {
                    state[id] = true
                    stack.removeLast()
                    continue
                }
                val child = children.next()
                when (state[child]) {
                    null -> {
                        state[child] = false
                        stack.addLast(child to edges.getValue(child).iterator())
                    }
                    false -> {
                        origin[child]?.let { (t, n) ->
                            top = t
                            topName = n
                        }
                        stop("instance ${q(top)} of ${q(topName)} is reachable from its own slots")
                    }
                    true -> Unit
                }
            }
        }
    }
}

private fun deliverBuild(parent: BuildFrame, element: JsonElement) {
    when (parent) {
        is BuildObjFrame -> {
            parent.out[parent.pendingKey!!] = element
            parent.pendingKey = null
        }
        is BuildArrFrame -> parent.out.add(element)
    }
}

private fun namedStrings(comp: JsonObject): List<String> {
    val own = stringOrNull(comp["id"])
    val out = mutableListOf<String>()
    val stack = ArrayDeque<Pair<JsonElement, Boolean>>()
    for ((k, v) in comp) {
        if (k != "id") stack.addLast(v to (k in CHILD_REF_KEYS))
    }
    while (stack.isNotEmpty()) {
        val (e, allowOwn) = stack.removeLast()
        when (e) {
            is JsonObject -> e.values.forEach { stack.addLast(it to allowOwn) }
            is JsonArray -> e.forEach { stack.addLast(it to allowOwn) }
            is JsonPrimitive -> if (e.isString && (allowOwn || e.content != own)) out += e.content
        }
    }
    return out
}
