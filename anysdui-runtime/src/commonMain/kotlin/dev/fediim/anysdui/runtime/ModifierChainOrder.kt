package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.ModifierOrder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val RANK_SHIFT = 32
private const val PHASE_SHIFT = 48

/**
 * The sort key of one op in a node's modifier chain under [order]; ops sort ascending.
 *
 * [rank] and [index] are the op's segment rank and its index in the segment. [afterSegmentPadding]
 * is true from the first `padding` of the op's own segment on.
 *
 * [Invariant] Within one segment the order never changes under any [order], because the phase of a
 * segment's ops never decreases. [Invariant] Under [ModifierOrder.OUTER_BEFORE_PADDING] a later
 * segment's leading ops sort before an earlier segment's ops from its first padding on. Any [index]
 * (an `Int` of at most 2^31 - 1) fits below the rank bits, and [rank] is at most 100, so the parts
 * never overlap.
 */
internal fun modifierChainSortKey(
    order: ModifierOrder,
    rank: Int,
    index: Int,
    afterSegmentPadding: Boolean,
): Long {
    val layer =
        when (order) {
            ModifierOrder.PREPEND -> THEME_NODE_SEGMENT_RANK - rank
            else -> rank
        }
    val phase = if (order == ModifierOrder.OUTER_BEFORE_PADDING && afterSegmentPadding) 1L else 0L
    return (phase shl PHASE_SHIFT) or (layer.toLong() shl RANK_SHIFT) or index.toLong()
}

/**
 * The ops of [segments] as one chain under [order].
 *
 * [Invariant] [ModifierOrder.APPEND] is the plain concatenation of the segments. [Invariant] The
 * sort is stable and each segment keeps its own op order under every [order].
 */
internal fun orderedChainOps(
    segments: List<ThemeModifierSegment>,
    order: ModifierOrder,
): List<JsonElement> {
    if (order == ModifierOrder.APPEND) return segments.flatMap { it.ops }
    val keyed = ArrayList<Pair<Long, JsonElement>>()
    for (segment in segments) {
        var seenPadding = false
        segment.ops.forEachIndexed { index, op ->
            if (((op as? JsonObject)?.get("type") as? JsonPrimitive)?.content == "padding") {
                seenPadding = true
            }
            keyed.add(modifierChainSortKey(order, segment.rank, index, seenPadding) to op)
        }
    }
    return keyed.sortedBy { it.first }.map { it.second }
}
