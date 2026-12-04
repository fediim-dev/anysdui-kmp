package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.ComponentIntegrity
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.componentIdOf
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Components by [componentIdOf], the last one winning as [SurfaceState.apply] does; one with no id
 * is left out.
 */
internal fun List<JsonObject>.associateByComponentId(): Map<String, JsonObject> =
    mapNotNull { component ->
        componentIdOf(component)?.let { it to component }
    }
    .toMap()

/**
 * A derived index of the props graph a surface holds, so [SurfaceHost] can show that an
 * `updateComponents` message adds no graph fault at a cost proportional to the message. The held
 * component map stays the source of truth; this is a cache of it.
 *
 * [Invariant] [isClean] only proves a message clean. It never reports an error: any fault, any
 * doubt (a cycle, a fact about the held graph that is false, a depth past the limit) returns false,
 * and the host then runs the full check over the whole candidate, so every refusal keeps its code,
 * message and order.
 *
 * [Invariant] Mutable: [applied] updates the index in place, for the message just applied; drop the
 * graph when the held components change by any other path.
 */
internal class HeldComponentGraph
private constructor(
    private val validator: SduiValidator?,
    private val catalogId: String?,
    private val strict: Boolean,
    private val maxDepth: Int,
) {
    private val nodes = HashMap<String, JsonObject>()
    private val texts = HashMap<String, Set<String>>()
    private val outTexts = HashMap<String, Set<String>>()
    private val holders = HashMap<String, MutableSet<String>>()
    private val outHolders = HashMap<String, MutableSet<String>>()
    private val byComponent = HashMap<String, MutableSet<String>>()
    private val declaredCache = HashMap<String, List<String>>()
    private var valueAcyclic = false
    private var depthOk = false
    private var noSelfRef = false
    private var noDeclaredCycle = false
    private var danglingFree = false

    companion object {
        /**
         * The ids of the held components named [name]: from [graph] when there is one, else a scan.
         */
        fun modelIds(
            graph: HeldComponentGraph?,
            held: Map<String, ComponentNode>,
            name: String?,
        ): Set<String> =
            if (name == null) emptySet()
            else
                graph?.idsOf(name)
                    ?: held.values.filter { it.component == name }.mapTo(HashSet()) { it.id }

        /**
         * [surface]'s index, built from [held] on first use and kept on the surface until an apply
         * drops it.
         */
        fun of(
            surface: SurfaceState,
            held: Map<String, ComponentNode>,
            validator: SduiValidator?,
            mode: ValidationMode,
        ): HeldComponentGraph =
            surface.heldGraph
                ?: build(held, validator, mode, SurfaceHost.MAX_NESTING_DEPTH, surface.catalogId)
                    .also { surface.heldGraph = it }

        /** The index of [held], with the facts about its graph [isClean] relies on. */
        fun build(
            held: Map<String, ComponentNode>,
            validator: SduiValidator?,
            mode: ValidationMode,
            maxDepth: Int,
            catalogId: String?,
        ): HeldComponentGraph {
            val graph =
                HeldComponentGraph(
                    validator,
                    catalogId,
                    strict = validator != null && mode == ValidationMode.STRICT,
                    maxDepth,
                )
            held.forEach { (id, node) -> graph.reindex(id, node.props) }
            graph.depthOk = ComponentIntegrity.depthError(graph.nodes, "", maxDepth) == null
            graph.valueAcyclic = graph.depthOk && graph.noValueCycle()
            if (graph.strict) {
                val codes =
                    ComponentIntegrity.graphErrors(
                            graph.nodes,
                            emptySet(),
                            null,
                            "",
                            declaredChildren = { validator!!.childReferences(it, catalogId) },
                        )
                        .map { it.code }
                graph.noSelfRef = A2uiError.SELF_REFERENCE !in codes
                graph.noDeclaredCycle = A2uiError.CIRCULAR_REFERENCE !in codes
                graph.danglingFree = A2uiError.DANGLING_REFERENCE !in codes
            }
            return graph
        }
    }

    /**
     * Whether holding [batch] over the indexed components adds no fault [SurfaceHost] refuses:
     * chain length always, and in STRICT with a validator also self-reference, cycle, dangling
     * (judged unless [inTurn]) and orphan against [rootId]. False means "run the full check".
     */
    fun isClean(batch: Map<String, JsonObject>, rootId: String?, inTurn: Boolean): Boolean {
        if (!valueAcyclic || !depthOk) return false
        val pass = Pass(batch)
        if (!pass.depthWithin()) return false
        if (!strict) return true
        if (!noSelfRef || !noDeclaredCycle || (!inTurn && !danglingFree)) return false
        return pass.declaredFine(inTurn) && pass.reachesRoot(rootId)
    }

    /**
     * Updates the index in place for [batch], read back from [held] as stored (a message's
     * `@metadata` is not kept); call only after [isClean] held for it and the message was applied.
     */
    fun applied(
        batch: Map<String, JsonObject>,
        held: Map<String, ComponentNode>,
    ): HeldComponentGraph {
        for (id in batch.keys) {
            val stored = held[id]
            if (stored == null) valueAcyclic = false else reindex(id, stored.props)
        }
        if (strict) {
            for (id in batch.keys) {
                val children = declaredOf(id) ?: continue
                if (id in children) noSelfRef = false
                if (children.any { it !in nodes }) danglingFree = false
            }
        }
        return this
    }

    private fun reindex(id: String, props: JsonObject) {
        texts.remove(id)?.forEach { holders.drop(it, id) }
        outTexts.remove(id)?.forEach { outHolders.drop(it, id) }
        declaredCache.remove(id)
        nodes[id]?.let { byComponent.drop(componentName(it), id) }
        nodes[id] = props
        byComponent.getOrPut(componentName(props)) { HashSet() } += id
        val all = ComponentIntegrity.primitiveTexts(props)
        texts[id] = all
        all.forEach { holders.getOrPut(it) { HashSet() } += id }
        if (strict) {
            val out =
                ComponentIntegrity.primitiveTexts(
                    props,
                    validator!!.valueProperties(props, catalogId),
                )
            outTexts[id] = out
            out.forEach { outHolders.getOrPut(it) { HashSet() } += id }
        }
    }

    /** Removes [id] from [key]'s set, and the key once its set is empty, so no old text stays. */
    private fun HashMap<String, MutableSet<String>>.drop(key: String, id: String) {
        val ids = get(key) ?: return
        ids.remove(id)
        if (ids.isEmpty()) remove(key)
    }

    /** The number of keys the index holds; bounded by the held components' texts. */
    fun indexedKeys(): Int = holders.size + outHolders.size + byComponent.size

    private fun componentName(props: JsonObject): String =
        (props["component"] as? JsonPrimitive)?.content.orEmpty()

    /** The ids of the indexed components named [name]. */
    fun idsOf(name: String): Set<String> = byComponent[name].orEmpty()

    private fun declaredOf(id: String): List<String>? =
        nodes[id]?.let {
            declaredCache.getOrPut(id) { validator!!.childReferences(it, catalogId).orEmpty() }
        }

    /**
     * Whether the indexed value edges hold no cycle (a text equal to the node's own id is no edge).
     */
    private fun noValueCycle(): Boolean {
        val state = HashMap<String, Boolean>()
        for (start in nodes.keys) {
            if (start in state) continue
            val stack = ArrayDeque<Pair<String, Iterator<String>>>()
            state[start] = false
            stack.addLast(start to texts.getValue(start).iterator())
            while (stack.isNotEmpty()) {
                val (id, edges) = stack.last()
                var descended = false
                while (edges.hasNext()) {
                    val child = edges.next()
                    if (child == id || child !in nodes) continue
                    when (state[child]) {
                        false -> return false
                        true -> continue
                        null -> {
                            state[child] = false
                            stack.addLast(child to texts.getValue(child).iterator())
                            descended = true
                        }
                    }
                    if (descended) break
                }
                if (!descended) {
                    stack.removeLast()
                    state[id] = true
                }
            }
        }
        return true
    }

    /** The checks of one [isClean] call, over the held index overlaid with [batch]. */
    private inner class Pass(private val batch: Map<String, JsonObject>) {
        private val batchTexts = batch.mapValues { ComponentIntegrity.primitiveTexts(it.value) }
        private val batchOutTexts: Map<String, Set<String>> =
            if (strict)
                batch.mapValues {
                    ComponentIntegrity.primitiveTexts(
                        it.value,
                        validator!!.valueProperties(it.value, catalogId),
                    )
                }
            else emptyMap()
        private val batchHolders = reverse(batchTexts)
        private val batchOutHolders = reverse(batchOutTexts)
        private val batchDeclared =
            if (strict)
                batch.mapValues { validator!!.childReferences(it.value, catalogId).orEmpty() }
            else emptyMap()
        private val downMemo = HashMap<String, Int>()
        private val upMemo = HashMap<String, Int>()
        private val open = HashSet<String>()
        private var doubt = false

        private fun reverse(byNode: Map<String, Set<String>>): Map<String, List<String>> {
            val out = HashMap<String, MutableList<String>>()
            byNode.forEach { (id, set) -> set.forEach { out.getOrPut(it) { ArrayList() } += id } }
            return out
        }

        private fun inCandidate(id: String) = id in batch || id in nodes

        /**
         * The longest value chain through any batch node is within the limit, and there is no
         * cycle.
         */
        fun depthWithin(): Boolean {
            for (id in batch.keys) {
                val below = down(id, 0)
                if (doubt) return false
                val above = up(id, 0)
                if (doubt || above + below > maxDepth) return false
            }
            return true
        }

        private fun down(id: String, level: Int): Int {
            downMemo[id]?.let {
                return it
            }
            if (level > maxDepth || !open.add(id)) {
                doubt = true
                return 0
            }
            var height = 0
            for (child in batchTexts[id] ?: texts.getValue(id)) {
                if (child == id || !inCandidate(child)) continue
                height = maxOf(height, down(child, level + 1) + 1)
                if (doubt) return 0
            }
            open.remove(id)
            downMemo[id] = height
            return height
        }

        private fun up(id: String, level: Int): Int {
            upMemo[id]?.let {
                return it
            }
            if (level > maxDepth) {
                doubt = true
                return 0
            }
            var height = 0
            val parents =
                (holders[id]?.filter { it != id && it !in batch }.orEmpty()) +
                    batchHolders[id].orEmpty().filter { it != id }
            for (parent in parents) {
                height = maxOf(height, up(parent, level + 1) + 1)
                if (doubt) return 0
            }
            upMemo[id] = height
            return height
        }

        private fun declared(id: String): List<String> =
            batchDeclared[id] ?: declaredOf(id).orEmpty()

        /**
         * No batch node names itself or (unless [inTurn]) a missing child, and no declared cycle.
         */
        fun declaredFine(inTurn: Boolean): Boolean {
            for (id in batch.keys) {
                val children = batchDeclared.getValue(id)
                if (id in children) return false
                if (!inTurn && children.any { !inCandidate(it) }) return false
            }
            val done = HashSet<String>()
            val path = HashSet<String>()
            fun cyclic(id: String): Boolean {
                if (id in done) return false
                if (path.size > maxDepth + 1) return true
                path += id
                for (child in declared(id)) {
                    if (child == id || !inCandidate(child) || child in done) continue
                    if (child in path || cyclic(child)) return true
                }
                path -= id
                done += id
                return false
            }
            return batch.keys.none { cyclic(it) }
        }

        /**
         * Every batch node is reached from [rootId] by value edges; true when nothing is judged.
         * False (doubt) once the walks together pass about twice the candidate's size.
         */
        fun reachesRoot(rootId: String?): Boolean {
            if (rootId == null || !inCandidate(rootId)) return true
            val reached = HashSet<String>()
            var budget = 2 * (nodes.size + batch.size)
            for (id in batch.keys) {
                val seen = HashSet<String>()
                val queue = ArrayDeque(listOf(id))
                var found = false
                while (queue.isNotEmpty() && !found) {
                    val node = queue.removeFirst()
                    if (node == rootId || node in reached) found = true
                    else if (seen.add(node)) {
                        if (--budget < 0) return false
                        outHolders[node]?.forEach { if (it != node && it !in batch) queue += it }
                        batchOutHolders[node]?.forEach { if (it != node) queue += it }
                    }
                }
                if (!found) return false
                reached += id
            }
            return true
        }
    }
}
