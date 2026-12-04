package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.catalog.isUax31Identifier
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Ingress integrity rules [SurfaceHost] applies to `createSurface`, `updateComponents` and
 * `updateDataModel`. Which host runs which rule is [SurfaceHost.apply]'s decision; these functions
 * only find the faults.
 *
 * Two edge sets are used. *Declared* edges are the child slots a catalog definition names
 * (`declaredChildren`), at any depth below a property; they decide self-reference, cycle and
 * dangling, where a false edge would reject a valid tree. *Value* edges are every primitive value,
 * at any depth, that names a candidate component. They decide reachability, where a missed edge
 * would reject a valid tree, and chain length, where a missed edge would let a deep chain through.
 * Their ceiling: a text equal to a component's id is an edge too, so it can lengthen a chain, and
 * hide an orphan unless the text is in a property the validator says holds a value
 * (`valueProperties`).
 *
 * [Invariant] The chain check is an early rejection, not the depth guarantee: a back edge is
 * skipped, so a chain that runs through a reference cycle can be undercounted. `RenderScope` caps
 * the render depth for every surface.
 *
 * [Invariant] Pure, iterative and linear: each call is O(nodes + edges + JSON size), with explicit
 * stacks, so hostile nesting or a long chain cannot overflow the call stack. [Invariant] Output is
 * bounded: at most one error per rule per call, at most [MAX_ECHOED_CYCLE_IDS] offending ids per
 * error, each cut to [MAX_ECHOED_ID_LENGTH], with the rest counted.
 */
@AnysduiInternalApi
object ComponentIntegrity {

    /**
     * True when [path] is RFC 6901 syntax: empty, or `/`-led with every `~` followed by `0` or `1`.
     */
    fun isJsonPointer(path: String): Boolean {
        if (path.isEmpty()) return true
        if (path[0] != '/') return false
        return hasValidEscapes(path)
    }

    /**
     * True when every `~` in [path] is followed by `0` or `1`, whether or not [path] is absolute.
     */
    fun hasValidEscapes(path: String): Boolean {
        for (i in path.indices) {
            if (path[i] == '~' && path.getOrNull(i + 1).let { it != '0' && it != '1' }) return false
        }
        return true
    }

    /**
     * Levels a message puts above each component: the message, `updateComponents`, `components`.
     */
    private const val ENVELOPE_LEVELS = 3

    /**
     * True when [id] is a UAX #31 identifier: `_` or an XID_Start character first, then
     * XID_Continue characters, judged by code point. A leading `@` is never valid, and a lone
     * surrogate is refused.
     */
    fun isIdentifier(id: String): Boolean = !id.startsWith("@") && isUax31Identifier(id)

    /**
     * Faults visible in [batch] alone: a component whose JSON nests deeper than [maxDepth] levels
     * counted from the message, as upstream's global limit counts them (the message, its
     * `updateComponents` and its `components` list are the [ENVELOPE_LEVELS] above a component; a
     * level is an object or array, a primitive leaf adds none), an id carried twice, and, when
     * [checkIdentifiers], an id that fails [isIdentifier].
     */
    fun messageErrors(
        batch: List<JsonObject>,
        surfaceId: String,
        maxDepth: Int,
        checkIdentifiers: Boolean,
    ): List<A2uiError> {
        val errors = mutableListOf<A2uiError>()

        batch
            .firstOrNull { exceedsJsonDepth(it, maxDepth - ENVELOPE_LEVELS) }
            ?.let { deep ->
                errors +=
                    A2uiError.Surface(
                        A2uiError.RECURSION_LIMIT_EXCEEDED,
                        "Global recursion limit exceeded: component '${echoedId(componentIdOf(deep))}' nests JSON deeper than $maxDepth levels from the message",
                        surfaceId,
                    )
            }

        val seen = mutableSetOf<String>()
        val duplicates = LinkedHashSet<String>()
        for (component in batch) {
            val id = componentIdOf(component) ?: continue
            if (!seen.add(id)) duplicates += id
        }
        if (duplicates.isNotEmpty()) {
            errors +=
                A2uiError.Surface(
                    A2uiError.DUPLICATE_COMPONENT_ID,
                    "Duplicate component id in one message: ${echoed(duplicates)}",
                    surfaceId,
                )
        }

        if (checkIdentifiers) {
            val invalid =
                batch.withIndex().filter { (_, component) ->
                    componentIdOf(component)?.let { !isIdentifier(it) } == true
                }
            invalid.firstOrNull()?.let { (index, component) ->
                val more = if (invalid.size > 1) " (and ${invalid.size - 1} more)" else ""
                errors +=
                    A2uiError.Validation(
                        message =
                            "Component id '${echoedId(componentIdOf(component))}' must be a valid UAX #31 identifier: " +
                                "'_' or an XID_Start character first, then XID_Continue characters$more",
                        surfaceId = surfaceId,
                        path = "/components/$index/id",
                        detailCode = A2uiError.INVALID_VALUE,
                    )
            }
        }
        return errors
    }

    /**
     * An error when the longest chain of value edges in [candidate] runs more than [maxDepth]
     * levels below a component (a childless component is 0 levels, so [maxDepth] + 1 components are
     * the longest chain accepted); null otherwise. A back edge is skipped, so a cycle is not a long
     * chain.
     */
    fun depthError(
        candidate: Map<String, JsonObject>,
        surfaceId: String,
        maxDepth: Int,
    ): A2uiError? {
        val edges = mutableMapOf<String, List<String>>()
        fun edgesOf(id: String) = edges.getOrPut(id) { valueEdges(id, candidate) }
        val height = mutableMapOf<String, Int>()
        val open = mutableSetOf<String>()
        for (start in candidate.keys) {
            if (start in height) continue
            val stack = ArrayDeque<Pair<String, Iterator<String>>>()
            open += start
            stack.addLast(start to edgesOf(start).iterator())
            while (stack.isNotEmpty()) {
                val (id, children) = stack.last()
                var descended = false
                while (children.hasNext()) {
                    val child = children.next()
                    if (child in open || child in height) continue
                    open += child
                    stack.addLast(child to edgesOf(child).iterator())
                    descended = true
                    break
                }
                if (descended) continue
                stack.removeLast()
                open -= id
                // A child is finished (dangling ones at 0) or an open ancestor: a back edge adds no
                // level.
                val tallest = edgesOf(id).mapNotNull { height[it] }.maxOfOrNull { it + 1 } ?: 0
                height[id] = tallest
                if (tallest > maxDepth) {
                    return A2uiError.Surface(
                        A2uiError.RECURSION_LIMIT_EXCEEDED,
                        "Global recursion limit exceeded: the chain of child references under component " +
                            "'${echoedId(id)}' is more than $maxDepth levels deep",
                        surfaceId,
                    )
                }
            }
        }
        return null
    }

    /**
     * Graph faults of [candidate] (the surface's components overlaid with the message): a
     * self-reference, a cycle and a dangling child over the edges [declaredChildren] gives (null:
     * none known for that component), and each of [messageIds] that value edges do not reach from
     * [rootId]; the top-level properties [valueProperties] names for a node add no value edge.
     *
     * Only the [messageIds] are judged for reachability: A2UI has no component delete, so an update
     * that detaches a component already on the surface leaves it there, unrendered, and that is no
     * error. A caller that passes every candidate id judges the whole surface.
     *
     * The dangling error names, from [childField] (parent node, child id), the field of the parent
     * that holds the child; it names none when that gives null.
     */
    fun graphErrors(
        candidate: Map<String, JsonObject>,
        messageIds: Set<String>,
        rootId: String?,
        surfaceId: String,
        declaredChildren: (JsonObject) -> List<String>?,
        valueProperties: (JsonObject) -> Set<String> = { emptySet() },
        childField: (JsonObject, String) -> String? = { _, _ -> null },
    ): List<A2uiError> {
        val errors = mutableListOf<A2uiError>()
        val declared = candidate.mapValues { (_, node) -> declaredChildren(node).orEmpty() }

        val selfReferencing = declared.filter { (id, children) -> id in children }.keys
        if (selfReferencing.isNotEmpty()) {
            errors +=
                A2uiError.Surface(
                    A2uiError.SELF_REFERENCE,
                    "Self-reference detected: a component names itself as its child: ${echoed(selfReferencing)}",
                    surfaceId,
                )
        }

        val dangling = declared.flatMap { (id, children) ->
            children.filter { it !in candidate }.map { id to it }
        }
        dangling.firstOrNull()?.let { (parent, child) ->
            val field =
                candidate[parent]
                    ?.let { childField(it, child) }
                    ?.let { " in field '${echoedId(it)}'" }
                    .orEmpty()
            val more = if (dangling.size > 1) " (and ${dangling.size - 1} more)" else ""
            errors +=
                A2uiError.Surface(
                    A2uiError.DANGLING_REFERENCE,
                    "Dangling reference: component '${echoedId(parent)}' references non-existent component '${echoedId(child)}'$field, " +
                        "which is neither on the surface nor in the message$more",
                    surfaceId,
                )
        }

        firstCycle(declared)?.let { cycle ->
            val shown =
                cycle.take(MAX_ECHOED_CYCLE_IDS).joinToString(" → ") { echoedId(it).orEmpty() }
            val path =
                if (cycle.size > MAX_ECHOED_CYCLE_IDS)
                    "$shown → … (+${cycle.size - MAX_ECHOED_CYCLE_IDS})"
                else shown
            errors +=
                A2uiError.Surface(
                    A2uiError.CIRCULAR_REFERENCE,
                    "Circular reference detected: circular component reference $path",
                    surfaceId,
                )
        }

        if (rootId != null && rootId in candidate) {
            val reached = mutableSetOf<String>()
            val queue = ArrayDeque(listOf(rootId))
            while (queue.isNotEmpty()) {
                val id = queue.removeFirst()
                if (reached.add(id))
                    queue.addAll(valueEdges(id, candidate, valueProperties(candidate.getValue(id))))
            }
            val orphans = messageIds.filter { it in candidate && it !in reached }
            if (orphans.isNotEmpty()) {
                val subject =
                    if (orphans.size == 1) "Component ${echoed(orphans)} is"
                    else "Components ${echoed(orphans)} are"
                errors +=
                    A2uiError.Surface(
                        A2uiError.ORPHANED_COMPONENT,
                        "$subject not reachable from '${echoedId(rootId)}'",
                        surfaceId,
                    )
            }
        }
        return errors
    }

    /**
     * The first cycle of two or more components in [edges], as the ids along it ending where it
     * started; null if none.
     */
    private fun firstCycle(edges: Map<String, List<String>>): List<String>? {
        val done = mutableSetOf<String>()
        val path = LinkedHashSet<String>()
        for (start in edges.keys) {
            if (start in done) continue
            val stack = ArrayDeque<Pair<String, Iterator<String>>>()
            path += start
            stack.addLast(start to edges.getValue(start).iterator())
            while (stack.isNotEmpty()) {
                val (id, children) = stack.last()
                var descended = false
                while (children.hasNext()) {
                    val child = children.next()
                    if (child == id || child !in edges || child in done) continue
                    if (child in path) return path.dropWhile { it != child } + child
                    path += child
                    stack.addLast(child to edges.getValue(child).iterator())
                    descended = true
                    break
                }
                if (!descended) {
                    stack.removeLast()
                    path -= id
                    done += id
                }
            }
        }
        return null
    }

    /**
     * The other candidate components [id]'s JSON names in any primitive value, at any depth, as the
     * renderer resolves a child id.
     */
    private fun valueEdges(
        id: String,
        candidate: Map<String, JsonObject>,
        skipped: Set<String> = emptySet(),
    ): List<String> {
        val edges = mutableListOf<String>()
        val stack = ArrayDeque<JsonElement>()
        candidate.getValue(id).forEach { (key, value) -> if (key !in skipped) stack.addLast(value) }
        while (stack.isNotEmpty()) {
            when (val element = stack.removeLast()) {
                is JsonObject -> element.values.forEach(stack::addLast)
                is JsonArray -> element.forEach(stack::addLast)
                is JsonPrimitive ->
                    if (element.content != id && element.content in candidate)
                        edges += element.content
            }
        }
        return edges
    }

    /**
     * Every primitive value of [node] at any depth, outside the top-level keys in [skipped], as
     * text; the candidates [valueEdges] tests against a candidate map, before any membership test.
     */
    fun primitiveTexts(node: JsonObject, skipped: Set<String> = emptySet()): Set<String> {
        val texts = mutableSetOf<String>()
        val stack = ArrayDeque<JsonElement>()
        node.forEach { (key, value) -> if (key !in skipped) stack.addLast(value) }
        while (stack.isNotEmpty()) {
            when (val element = stack.removeLast()) {
                is JsonObject -> element.values.forEach(stack::addLast)
                is JsonArray -> element.forEach(stack::addLast)
                is JsonPrimitive -> texts += element.content
            }
        }
        return texts
    }

    private fun echoed(ids: Collection<String>): String {
        val shown = ids.take(MAX_ECHOED_CYCLE_IDS).joinToString(", ") { "'${echoedId(it)}'" }
        return if (ids.size > MAX_ECHOED_CYCLE_IDS)
            "$shown (and ${ids.size - MAX_ECHOED_CYCLE_IDS} more)"
        else shown
    }
}

/**
 * True when [id] is a component id a STRICT [SurfaceHost] accepts: a UAX #31 identifier (`_` or an
 * XID_Start character first, then XID_Continue characters). For a sender that must name each bad
 * id; [strictMessageErrors] names only the first.
 */
fun isComponentIdentifier(id: String): Boolean = ComponentIntegrity.isIdentifier(id)

/**
 * The errors a STRICT [SurfaceHost] emits from [components] alone, before it looks at the surface:
 * JSON nested past [MAX_COMPONENT_NESTING_DEPTH] levels counted from the message, an id carried
 * twice, an id that fails [isComponentIdentifier]. Any error means the host drops the whole
 * message.
 */
fun strictMessageErrors(components: List<JsonObject>, surfaceId: String): List<A2uiError> =
    ComponentIntegrity.messageErrors(
        components,
        surfaceId,
        MAX_COMPONENT_NESTING_DEPTH,
        checkIdentifiers = true,
    )

/**
 * The graph errors a STRICT [SurfaceHost] holding [validator] emits for [candidate], the surface's
 * components overlaid with the message's: a reference chain past [MAX_COMPONENT_NESTING_DEPTH], a
 * self-reference, a cycle, a dangling child, and each of [messageIds] not reachable from [rootId].
 * Any error means the host drops the message.
 *
 * [Invariant] Reachability is skipped when [rootId] is null or not in [candidate], as the host
 * skips it; the caller decides which component the host would take as the root. A caller that
 * passes every candidate id as [messageIds] judges the whole surface.
 */
fun strictGraphErrors(
    validator: SduiValidator,
    candidate: Map<String, JsonObject>,
    messageIds: Set<String>,
    rootId: String?,
    surfaceId: String,
    catalogId: String?,
): List<A2uiError> =
    listOfNotNull(
        ComponentIntegrity.depthError(candidate, surfaceId, MAX_COMPONENT_NESTING_DEPTH)
    ) +
        ComponentIntegrity.graphErrors(
            candidate,
            messageIds,
            rootId,
            surfaceId,
            declaredChildren = { validator.childReferences(it, catalogId) },
            valueProperties = { validator.valueProperties(it, catalogId) },
            childField = { node, id -> validator.childReferenceField(node, id, catalogId) },
        )
