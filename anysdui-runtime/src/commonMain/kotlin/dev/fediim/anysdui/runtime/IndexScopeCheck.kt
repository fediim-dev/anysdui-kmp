package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.validation.componentIdOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Ingress check that `@index` is used only inside a `ChildList` template's component subtree, the
 * one scope where a loop index exists (common_types `IndexSystemFunction`).
 *
 * [Invariant] Checked against the merged component map (the surface's components plus the batch),
 * so a batch that updates only a template child is valid when its list is already on the surface
 * (ledger `fn01-index-scope-order`). Catalog-agnostic: [SurfaceHost] runs it on `createSurface` and
 * `updateComponents` only when a validator is configured; STRICT drops the batch, LENIENT only
 * reports.
 */
internal object IndexScopeCheck {

    const val MESSAGE =
        "@index function can only be evaluated inside a collection template iteration scope."

    /** One error per component of [batch] that uses `@index` outside every template subtree. */
    fun check(
        batch: List<JsonObject>,
        existing: Map<String, JsonObject>,
        surfaceId: String,
    ): List<A2uiError.Validation> {
        val merged = LinkedHashMap(existing)
        for (component in batch) {
            val id = componentIdOf(component) ?: continue
            merged[id] = component
        }
        val inTemplate = templateSubtrees(merged)
        return batch.mapIndexedNotNull { i, component ->
            val id = componentIdOf(component) ?: return@mapIndexedNotNull null
            if (id !in inTemplate && usesIndex(component)) {
                A2uiError.Validation(
                    message = MESSAGE,
                    surfaceId = surfaceId,
                    path = "/components/$i",
                )
            } else {
                null
            }
        }
    }

    /**
     * [check], skipped (an empty result, as it would give) when no [batch] component uses `@index`.
     */
    fun checkIfUsed(
        batch: List<JsonObject>,
        existing: () -> Map<String, JsonObject>,
        surfaceId: String,
    ): List<A2uiError> =
        if (batch.none { componentIdOf(it) != null && usesIndex(it) }) emptyList()
        else check(batch, existing(), surfaceId)

    /**
     * Ids reachable from any `ChildList` template root. A component's children are every string
     * value in its properties (at any depth) that names a component in [components], so every child
     * slot counts: `children`, `child`, `content`, `trigger`, `tabs[].child` and so on. Iterative,
     * so hostile nesting cannot overflow.
     */
    private fun templateSubtrees(components: Map<String, JsonObject>): Set<String> {
        val roots =
            components.values.mapNotNull { node ->
                ((node["children"] as? JsonObject)?.get("componentId") as? JsonPrimitive)?.content
            }
        val seen = mutableSetOf<String>()
        val queue = ArrayDeque(roots)
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (!seen.add(id)) continue
            val node = components[id] ?: continue
            forEachElement(node) { element ->
                if (
                    element is JsonPrimitive &&
                        element.isString &&
                        element.content in components &&
                        element.content != id
                ) {
                    queue.add(element.content)
                }
                false
            }
        }
        return seen
    }

    /**
     * True when [element] uses `@index`: a `{"@call": "@index"}`, the legacy `{"@path": "@index"}`,
     * or `${…@index…}` inside a `formatString` template argument. Iterative over the JSON, so
     * hostile nesting cannot overflow the stack.
     */
    private fun usesIndex(element: JsonElement): Boolean =
        forEachElement(element) { e ->
            e is JsonObject &&
                ((e[A2uiMessageSerializer.KEY_CALL] as? JsonPrimitive)?.content == "@index" ||
                    (e[A2uiMessageSerializer.KEY_BINDING_PATH] as? JsonPrimitive)?.content.let {
                        it == "@index" || it == "/@index"
                    } ||
                    ((e[A2uiMessageSerializer.KEY_CALL] as? JsonPrimitive)?.content ==
                        "formatString" &&
                        (e["args"] as? JsonObject)?.let { args ->
                            listOf("value", "format", "template").any { key ->
                                (args[key] as? JsonPrimitive)
                                    ?.takeIf { it.isString }
                                    ?.let { templateUsesIndex(it.content) } == true
                            }
                        } == true))
        }

    /**
     * Visits [root] and every nested element with an explicit stack; returns true as soon as
     * [visit] does.
     */
    private inline fun forEachElement(root: JsonElement, visit: (JsonElement) -> Boolean): Boolean {
        val stack = ArrayDeque<JsonElement>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val element = stack.removeLast()
            if (visit(element)) return true
            when (element) {
                is JsonObject -> element.values.forEach(stack::addLast)
                is JsonArray -> element.forEach(stack::addLast)
                else -> Unit
            }
        }
        return false
    }

    /**
     * Linear scan for `@index` inside a `${…}` interpolation; no regex, so no backtracking on
     * hostile input.
     */
    private fun templateUsesIndex(text: String): Boolean {
        if (!text.contains("@index")) return false
        var depth = 0
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("\\\${", i) -> i += 3
                text.startsWith("\${", i) -> {
                    depth++
                    i += 2
                }
                text[i] == '}' && depth > 0 -> {
                    depth--
                    i++
                }
                depth > 0 && text.startsWith("@index", i) -> return true
                else -> i++
            }
        }
        return false
    }
}
