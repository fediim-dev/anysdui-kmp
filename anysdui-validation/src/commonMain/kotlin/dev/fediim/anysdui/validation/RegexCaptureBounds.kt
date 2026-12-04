package dev.fediim.anysdui.validation

/**
 * Most capture slots, over all states, a capture run may hold (states times `2k + 2`); a pattern
 * over it is refused before any program is built.
 */
internal const val MAX_CAPTURE_SLOTS = 1L shl 21

/**
 * The save instructions the capture program emits for [node]: two per capturing group, once per
 * copy of an expanded repeat, saturated. [RegexNode.weight] does not count them.
 */
internal fun captureSavesOf(node: RegexNode): Long {
    if (node.weight == 0L) return 0
    return when (node) {
        is GroupNode ->
            minOf(SATURATION, (if (node.captureIndex >= 0) 2L else 0L) + captureSavesOf(node.body))
        is AltNode ->
            node.branches.fold(0L) { acc, b -> minOf(SATURATION, acc + captureSavesOf(b)) }
        is SeqNode -> node.items.fold(0L) { acc, b -> minOf(SATURATION, acc + captureSavesOf(b)) }
        is RepeatNode ->
            if (node.plan == RepeatNode.Plan.EXPAND && node.bodyEmitted) {
                val copies = if (node.cmax == UNBOUNDED) node.cmin + 1L else node.cmax.toLong()
                val body = captureSavesOf(node.body)
                if (body != 0L && copies > SATURATION / body) SATURATION else copies * body
            } else {
                0L
            }
        is SetNode,
        is AssertNode,
        is LookNode -> 0L
    }
}
