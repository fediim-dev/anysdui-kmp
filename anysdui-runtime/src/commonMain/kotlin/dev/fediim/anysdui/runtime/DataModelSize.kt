package dev.fediim.anysdui.runtime

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * The encoded size of [tree] ([encodedBytes]) as the ceiling check last knew it. Immutable: a hit
 * is `===` on [tree], so a stale read is only a miss.
 */
internal class HeldSize(val tree: JsonObject, val bytes: Long)

/**
 * `encodedBytes(new) - encodedBytes(old)` for a [new] that differs from [old] only along
 * [segments], without counting the unchanged parts; 0 when `old === new`.
 *
 * [Invariant] Walks the changed spine only, and at the first point where the trees diverge counts
 * the new subtree and the old one it replaces: the cost is the spine plus the written value.
 */
internal fun encodedSizeDelta(old: JsonElement, new: JsonElement, segments: List<String>): Long {
    if (old === new) return 0
    val head = segments.firstOrNull()
    if (head != null && old is JsonObject && new is JsonObject) {
        val before = old[head]
        val after = new[head]
        return when {
            before == null && after == null -> 0
            after == null -> -(memberBytes(head, before!!) + comma(old.size))
            before == null -> memberBytes(head, after) + comma(old.size + 1)
            else -> encodedSizeDelta(before, after, segments.subList(1, segments.size))
        }
    }
    val index = head?.toIntOrNull()
    if (index != null && old is JsonArray && new is JsonArray) {
        if (new.size == old.size && index < old.size) {
            return encodedSizeDelta(old[index], new[index], segments.subList(1, segments.size))
        }
        if (new.size > old.size) {
            var added = 0L
            for (i in old.size until new.size) added += sizeOf(new[i])
            return added + (new.size - old.size) - (if (old.isEmpty()) 1 else 0)
        }
        if (new.size == old.size - 1 && index < old.size) {
            return -(sizeOf(old[index]) + comma(old.size))
        }
    }
    return sizeOf(new) - sizeOf(old)
}

/** The comma a container of [count] children has next to one child: 1 unless it is the only one. */
private fun comma(count: Int): Long = if (count > 1) 1 else 0

private fun sizeOf(element: JsonElement): Long =
    if (element is JsonNull) 4 else encodedBytes(element)

private fun memberBytes(key: String, value: JsonElement): Long =
    utf8Bytes(key, quoted = true, budget = Long.MAX_VALUE) + 1 + sizeOf(value)

/**
 * The UTF-8 bytes of [text] as JSON prints it, with the two quotes when [quoted] (a string, with
 * `"`, `\` and the control characters below 0x20 escaped as kotlinx-serialization-json does). Stops
 * once the count passes [budget], returning a value at most the exact one. A lone surrogate is 3
 * bytes, a valid pair 4.
 */
internal fun utf8Bytes(text: String, quoted: Boolean, budget: Long): Long {
    var bytes = if (quoted) 2L else 0L
    var i = 0
    while (i < text.length && bytes <= budget) {
        val c = text[i]
        val code = c.code
        bytes +=
            when {
                code >= 0x800 ->
                    if (
                        c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()
                    ) {
                        i++
                        4
                    } else {
                        3
                    }
                code >= 0x80 -> 2
                !quoted -> 1
                c == '"' || c == '\\' -> 2
                code >= 0x20 -> 1
                code == 8 || code == 9 || code == 10 || code == 12 || code == 13 -> 2
                else -> 6
            }
        i++
    }
    return bytes
}
