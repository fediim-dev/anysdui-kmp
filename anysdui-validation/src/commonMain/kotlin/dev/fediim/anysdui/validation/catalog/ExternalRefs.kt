package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.validation.validation.childPath
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The first `$ref` in [node] that points outside the document, as its value and the JSON pointer of
 * the object holding it; null when there is none.
 *
 * A `$ref` is allowed when the part before `#` (the whole string when there is no `#`) is empty, is
 * exactly `catalog.json` (upstream's placeholder), or ends in a segment `common_types.json` or
 * `anysdui_types.<slug>.json` on any host; the pointer after `#` is not checked. Anything else is
 * external, as upstream's `_is_supported_v10_ref` decides. Only string-valued `$ref` entries count,
 * so a property named `$ref` is not one.
 *
 * [Invariant] Iterative with an explicit stack, so a deep document cannot overflow the call stack;
 * the work is linear in the document. Entries are visited in document order.
 */
internal fun firstExternalRef(node: JsonElement): Pair<String, String>? {
    val pending = ArrayList<Pair<JsonElement, String>>()
    pending.add(node to "")
    while (pending.isNotEmpty()) {
        val (current, pointer) = pending.removeAt(pending.size - 1)
        when (current) {
            is JsonObject -> {
                val ref = (current["\$ref"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (ref != null && !isSupportedRef(ref)) return ref to pointer
                for ((key, child) in current.entries.reversed()) {
                    pending.add(child to childPath(pointer, key))
                }
            }
            is JsonArray ->
                for (index in current.indices.reversed()) {
                    pending.add(current[index] to childPath(pointer, index.toString()))
                }
            else -> Unit
        }
    }
    return null
}

private fun isSupportedRef(ref: String): Boolean {
    val document = ref.substringBefore('#')
    if (document.isEmpty() || document == "catalog.json") return true
    val file = document.substringAfterLast('/')
    return file == "common_types.json" || EXTENSION_TYPES.matches(file)
}

private val EXTENSION_TYPES = Regex("anysdui_types\\..+\\.json")
