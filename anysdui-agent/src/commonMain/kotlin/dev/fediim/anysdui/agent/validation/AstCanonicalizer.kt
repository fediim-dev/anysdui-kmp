package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Fixes three structural slips a model makes in a component list, without a repair turn: a
 * `properties` object wrapping a component's properties, an inline component object where a slot
 * wants an id, and children listed before their parents.
 *
 * The step is explicit: nothing in the SDK calls it for you, so [AgentMessageValidator] and
 * `DirectJsonParser` keep refusing the raw forms. It works on parsed [JsonObject]s only; it never
 * parses a string and reads a string's content only for `id`, `component`, `@catalogId` and the ids
 * in a slot. A string that looks like JSON stays a string.
 *
 * [Invariant] Deterministic and idempotent; never throws. A list over
 * [AgentLimits.maxComponentsPerSurface] is returned unchanged, and hoisting stops at that size.
 * Only the transforms below are applied, to components whose catalog and name are known:
 * - Unwrap: a `properties` object the definition does not declare is removed and its entries are
 *   added after the existing keys. Any collision (an inner key that the component already has, or
 *   `id`, `component`, `catalogId`, `@catalogId`, `properties`) leaves the wrapper in place.
 * - Hoist: in a top-level property whose type is `Child`, `ChildList` or `ComponentId`, an object
 *   with a string `id` and `component` whose id is not yet in the list is appended to the list and
 *   replaced by its id. Hoisted objects are processed in turn. Templates and nested slots such as
 *   `tabs[].child` are left as they are.
 * - Order: root first, then a stable topological order, parents before children. A cycle keeps its
 *   relative order after the acyclic part. A list with a missing or repeated id is not reordered.
 *
 * @param catalogs the validators components are resolved against; a component whose catalog is not
 *   among them is not unwrapped or hoisted.
 */
class AstCanonicalizer(
    catalogs: List<CatalogValidator>,
    private val limits: AgentLimits = AgentLimits(),
) {
    private val linter = SurfaceLinter(catalogs, limits)

    /**
     * The canonical form of [components], resolved against [catalogId] unless a component names its
     * own `@catalogId`; null resolves no component. An inline child whose id is in [reservedIds]
     * (components held elsewhere, such as an edit's base) is not hoisted and stays inline.
     */
    fun canonicalize(
        components: List<JsonObject>,
        catalogId: String?,
        reservedIds: Set<String> = emptySet(),
    ): List<JsonObject> {
        if (components.size > limits.maxComponentsPerSurface) return components
        val ids = HashSet<String>(reservedIds)
        for (component in components) stringOf(component["id"])?.let { ids += it }
        val queue = ArrayList<JsonObject>(components)
        val done = ArrayList<JsonObject>(components.size)
        var at = 0
        while (at < queue.size) {
            val hoisted = ArrayList<JsonObject>()
            val room = limits.maxComponentsPerSurface - queue.size
            done += hoistChildren(unwrap(queue[at], catalogId), catalogId, ids, room, hoisted)
            queue += hoisted
            at++
        }
        return order(done, catalogId)
    }

    /**
     * [messages] with the `components` of every `createSurface` and `updateComponents` made
     * canonical; other messages are returned as they are. An update uses the catalog of the earlier
     * `createSurface` of its surface, else none.
     */
    fun canonicalize(messages: List<A2uiMessage>): List<A2uiMessage> {
        val catalogs = HashMap<String, String?>()
        return messages.map { message ->
            when (message) {
                is CreateSurface -> {
                    catalogs[message.surfaceId] = message.catalogId
                    message.components?.let {
                        message.copy(components = canonicalize(it, message.catalogId))
                    } ?: message
                }
                is UpdateComponents ->
                    message.copy(
                        components = canonicalize(message.components, catalogs[message.surfaceId])
                    )
                else -> message
            }
        }
    }

    private fun unwrap(component: JsonObject, catalogId: String?): JsonObject {
        val wrapper = component["properties"] as? JsonObject ?: return component
        val definition = linter.definitionOf(component, catalogId) ?: return component
        if ("properties" in definition.properties) return component
        if (wrapper.keys.any { it in component || it in WRAPPER_RESERVED }) return component
        val merged = LinkedHashMap<String, JsonElement>()
        for ((key, value) in component) if (key != "properties") merged[key] = value
        merged.putAll(wrapper)
        return JsonObject(merged)
    }

    private fun hoistChildren(
        component: JsonObject,
        catalogId: String?,
        ids: MutableSet<String>,
        room: Int,
        hoisted: MutableList<JsonObject>,
    ): JsonObject {
        val definition = linter.definitionOf(component, catalogId) ?: return component
        var result: LinkedHashMap<String, JsonElement>? = null
        var changed = false

        fun hoist(value: JsonElement): JsonElement {
            val child = value as? JsonObject ?: return value
            val id = stringOf(child["id"]) ?: return value
            if (stringOf(child["component"]) == null || id in ids) return value
            if (hoisted.size >= room) return value
            ids += id
            hoisted += child
            changed = true
            return JsonPrimitive(id)
        }

        for ((key, property) in definition.properties) {
            if (typeOf(property.ref) !in SLOT_TYPES) continue
            val value = component[key] ?: continue
            changed = false
            val replaced =
                when (value) {
                    is JsonObject -> hoist(value)
                    is JsonArray -> JsonArray(value.map { hoist(it) })
                    else -> value
                }
            if (changed) {
                val target = result ?: LinkedHashMap(component).also { result = it }
                target[key] = replaced
            }
        }
        return result?.let { JsonObject(it) } ?: component
    }

    private fun order(components: List<JsonObject>, catalogId: String?): List<JsonObject> {
        val index = HashMap<String, Int>()
        for ((at, component) in components.withIndex()) {
            val id = stringOf(component["id"]) ?: return components
            if (index.put(id, at) != null) return components
        }
        val children = List(components.size) { LinkedHashSet<Int>() }
        val waiting = IntArray(components.size)
        for ((at, component) in components.withIndex()) {
            for (target in linter.slotTargets(component, catalogId)) {
                val child = index[target] ?: continue
                if (child != at && children[at].add(child)) waiting[child]++
            }
        }
        val placed = BooleanArray(components.size)
        val result = ArrayList<JsonObject>(components.size)

        fun place(at: Int) {
            placed[at] = true
            result += components[at]
            for (child in children[at]) waiting[child]--
        }

        index["root"]?.let { place(it) }
        while (result.size < components.size) {
            val next =
                components.indices.firstOrNull { !placed[it] && waiting[it] <= 0 }
                    ?: components.indices.first { !placed[it] }
            place(next)
        }
        return result
    }

    private companion object {
        val WRAPPER_RESERVED = setOf("id", "component", "catalogId", "@catalogId", "properties")
    }
}
