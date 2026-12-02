package dev.fediim.anysdui.validation

/** The code points of [input], or null over [SafeRegex.MAX_INPUT_CODE_POINTS] of them. */
internal fun decodeRegexInput(input: String): IntArray? {
    if (input.length > 2 * SafeRegex.MAX_INPUT_CODE_POINTS) return null
    val out = IntArray(input.length)
    var n = 0
    var k = 0
    while (k < input.length) {
        val c = input[k]
        if (c.isHighSurrogate() && k + 1 < input.length && input[k + 1].isLowSurrogate()) {
            out[n++] = 0x10000 + ((c.code - 0xD800) shl 10) + (input[k + 1].code - 0xDC00)
            k += 2
        } else {
            out[n++] = c.code
            k++
        }
    }
    return if (n > SafeRegex.MAX_INPUT_CODE_POINTS) null else out.copyOf(n)
}

/** Appends each lookahead under [node] to [out] once, numbering it by its position. */
internal fun indexRegexLooks(node: RegexNode, out: MutableList<LookNode>) {
    when (node) {
        is LookNode -> {
            indexRegexLooks(node.body, out)
            if (node.index < 0) {
                node.index = out.size
                out.add(node)
            }
        }
        is GroupNode -> indexRegexLooks(node.body, out)
        is AltNode -> node.branches.forEach { indexRegexLooks(it, out) }
        is SeqNode -> node.items.forEach { indexRegexLooks(it, out) }
        // A body the programs never emit has no lookahead to answer.
        is RepeatNode -> if (node.bodyEmitted) indexRegexLooks(node.body, out)
        is SetNode,
        is AssertNode -> {}
    }
}
