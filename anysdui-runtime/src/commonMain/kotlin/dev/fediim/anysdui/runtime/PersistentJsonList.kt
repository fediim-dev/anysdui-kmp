package dev.fediim.anysdui.runtime

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/**
 * An immutable list in a 32-way radix trie: [with] copies one node per level (at most 7 for an Int
 * index), so replacing one item costs O(log32 n) instead of a copy of the list.
 *
 * [Invariant] Behaves as any [List] (equals, hashCode, iteration) and is the content of a
 * [JsonArray] built by [withItem]; [subList] over the whole range returns this list.
 */
@Suppress("UNCHECKED_CAST")
internal class PersistentJsonList
private constructor(
    private val trie: Array<Any?>,
    private val shift: Int,
    override val size: Int,
) : AbstractList<JsonElement>() {

    override fun get(index: Int): JsonElement {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("index $index, size $size")
        var node = trie
        var level = shift
        while (level > 0) {
            node = node[(index ushr level) and MASK] as Array<Any?>
            level -= BITS
        }
        return node[index and MASK] as JsonElement
    }

    /** A list equal to this one with [element] at [index], which must be below [size]. */
    fun with(index: Int, element: JsonElement): PersistentJsonList {
        require(index in 0 until size) { "index $index, size $size" }
        return PersistentJsonList(set(trie, shift, index, element), shift, size)
    }

    // ponytail: JsonArray keeps its list private, so withItem recovers the trie through
    // subList(0, size), which JsonArray forwards to its content; ceiling is that delegation (T1
    // pins it), upgrade path is reading the content directly if kotlinx-serialization exposes it.
    override fun subList(fromIndex: Int, toIndex: Int): List<JsonElement> =
        if (fromIndex == 0 && toIndex == size) this else super.subList(fromIndex, toIndex)

    private fun set(node: Array<Any?>, level: Int, index: Int, element: JsonElement): Array<Any?> {
        val copy = node.copyOf()
        if (level == 0) {
            copy[index and MASK] = element
        } else {
            val slot = (index ushr level) and MASK
            copy[slot] = set(copy[slot] as Array<Any?>, level - BITS, index, element)
        }
        return copy
    }

    companion object {
        private const val BITS = 5
        private const val WIDTH = 1 shl BITS
        private const val MASK = WIDTH - 1

        /** The persistent list with the items of [items], built in O(n). */
        fun of(items: List<JsonElement>): PersistentJsonList {
            if (items is PersistentJsonList) return items
            var level: List<Array<Any?>> = items.chunked(WIDTH) { it.toTypedArray<Any?>() }
            if (level.isEmpty()) return PersistentJsonList(arrayOfNulls(0), 0, 0)
            var shift = 0
            while (level.size > 1) {
                level = level.chunked(WIDTH) { it.toTypedArray<Any?>() }
                shift += BITS
            }
            return PersistentJsonList(level[0], shift, items.size)
        }
    }
}

/**
 * This list with the item at [index] replaced by `update(item)`.
 *
 * Below [JsonArray.size] it path-copies and costs O(log32 n) once the content is a trie (a plain
 * list is converted on the first call, O(n)); [update] returning the same item returns this array.
 * At or past the size it pads with [JsonNull] up to [index] and rebuilds in O(n), passing
 * [JsonNull] to [update].
 */
internal fun JsonArray.withItem(index: Int, update: (JsonElement) -> JsonElement): JsonArray {
    val trie = subList(0, size) as? PersistentJsonList ?: PersistentJsonList.of(this)
    if (index < trie.size) {
        val current = trie[index]
        val updated = update(current)
        return if (updated === current) this else JsonArray(trie.with(index, updated))
    }
    val padded = ArrayList<JsonElement>(index + 1)
    padded.addAll(trie)
    while (padded.size < index) padded.add(JsonNull)
    padded.add(update(JsonNull))
    return JsonArray(PersistentJsonList.of(padded))
}
