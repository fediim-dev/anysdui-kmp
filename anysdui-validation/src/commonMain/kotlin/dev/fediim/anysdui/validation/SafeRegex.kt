package dev.fediim.anysdui.validation

/**
 * Why [SafeRegex.compile] refused a pattern. The enum name is the wire token carried in error
 * messages.
 */
@AnysduiInternalApi
enum class RegexRejection {
    /** The pattern is outside the A2UI regex dialect or does not parse in it. */
    UNSUPPORTED_SYNTAX,

    /** The pattern is longer than [SafeRegex.MAX_PATTERN_CODE_POINTS] code points. */
    PATTERN_TOO_LONG,

    /** Safety rule 2: a quantifier above 1 over an unbounded quantifier. */
    NESTED_QUANTIFIER,

    /** Safety rule 3: an unbounded quantifier over an alternation with overlapping branches. */
    OVERLAPPING_ALTERNATION,

    /** Safety rule 4: adjacent unbounded atoms with overlapping character sets. */
    ADJACENT_OVERLAP,

    /**
     * Not a spec token: the pattern is valid, but its compiled program (counted repeats expanded,
     * lookahead programs included) would exceed [SafeRegex.MAX_PROGRAM_WEIGHT].
     */
    PATTERN_TOO_COMPLEX,
}

/**
 * The A2UI regex dialect and its static safety check (spec "The `regex` function"), implemented
 * without the platform regex engine: [compile] parses the pattern, applies the safety rules and
 * returns a matcher whose cost is bounded by the pattern's program weight.
 *
 * [Invariant] Pure common Kotlin: the verdict and every match are the same on every target. The
 * checks run in a fixed order and the first hit wins: length, syntax, rule 2
 * ([RegexRejection.NESTED_QUANTIFIER]), rule 3, rule 4, then the program weight. [Invariant] The
 * limits bound untrusted input: pattern length, value length, program weight and, as a backstop,
 * steps. The dialect, the engine and its bounds are in
 * `docs/reference/protocol/actions-and-checks.md`, in the `regex` check function.
 */
@AnysduiInternalApi
object SafeRegex {

    /** Longest pattern [compile] accepts, in code points (spec safety rule 1). */
    const val MAX_PATTERN_CODE_POINTS = 256

    /** Longest value a compiled pattern matches, in code points; a longer value does not match. */
    const val MAX_INPUT_CODE_POINTS = 4096

    /**
     * Most instructions a pattern's programs may total: the forward program and every lookahead's
     * reverse program, a counted repeat of a single set counting as one instruction plus its bitset
     * words.
     */
    const val MAX_PROGRAM_WEIGHT = 8192

    /**
     * The step limit of one run (a step is one thread added to a thread list). A run's steps are at
     * most `A2uiRegex.stepBound`, about 50.4 million at the caps, under this; so reaching it is a
     * defect (or a build the caller did not pay for, without a bucket) and the check fails closed.
     */
    const val MAX_STEPS: Long = 1L shl 26

    /**
     * Steps charged to the bucket for each UTF-16 unit of a pattern it analyses; see
     * [analysisSteps].
     */
    const val ANALYSIS_STEPS_PER_UNIT = 32

    /**
     * Prefix of the validation message for a check whose literal pattern [compile] rejected.
     *
     * [Invariant] `LenientRecovery` drops the check only for an error with this prefix at the
     * check's own pointer (`…/checks/<i>`); changing either makes the error fatal in LENIENT.
     */
    const val UNSAFE_CHECK_MESSAGE_PREFIX = "Unsafe regex pattern in check: "

    sealed interface Verdict {
        /** [regex] matches values of at most [MAX_INPUT_CODE_POINTS] code points. */
        class Accepted(val regex: A2uiRegex) : Verdict

        data class Rejected(val rejection: RegexRejection) : Verdict
    }

    /** Whether [value] has more than [MAX_INPUT_CODE_POINTS] code points; no allocation. */
    fun exceedsValueCap(value: String): Boolean {
        if (value.length > 2 * MAX_INPUT_CODE_POINTS) return true
        var n = 0
        var k = 0
        while (k < value.length) {
            val c = value[k]
            val pair = c.isHighSurrogate() && k + 1 < value.length && value[k + 1].isLowSurrogate()
            k += if (pair) 2 else 1
            n++
        }
        return n > MAX_INPUT_CODE_POINTS
    }

    /**
     * Steps charged to a host's bucket for analysing a pattern that is not cached:
     * [ANALYSIS_STEPS_PER_UNIT] a UTF-16 unit, at most 513 units (a longer pattern is rejected at
     * once). Derived from the slowest target: 3,000 analyses of 256-code-point worst-case patterns
     * took 0.48 s on Kotlin/JS, which is 0.63 µs a code point, and a step takes about 26 ns there,
     * so 24 steps a code point; 32 leaves a third of margin. A 256-code-point pattern costs 8,192
     * steps, about 0.2 ms on JS.
     */
    fun analysisSteps(pattern: String): Int = ANALYSIS_STEPS_PER_UNIT * minOf(pattern.length, 513)

    /**
     * Parses and checks [pattern]; never throws. The verdict comes from the pattern's length, parse
     * and weight alone: the matcher's programs are built on the first match, so this costs time
     * proportional to the pattern's length. Any throwable (a defect, an out-of-memory) is a
     * [RegexRejection.PATTERN_TOO_COMPLEX] rejection, so a caller fails closed.
     */
    fun compile(pattern: String): Verdict =
        try {
            analyse(pattern)
        } catch (_: Throwable) {
            Verdict.Rejected(RegexRejection.PATTERN_TOO_COMPLEX)
        }

    private fun analyse(pattern: String): Verdict {
        // A code point is at most two units, so a longer string is over the limit.
        if (pattern.length > 2 * MAX_PATTERN_CODE_POINTS) {
            return Verdict.Rejected(RegexRejection.PATTERN_TOO_LONG)
        }
        val cps = codePoints(pattern)
        if (cps.size > MAX_PATTERN_CODE_POINTS) {
            return Verdict.Rejected(RegexRejection.PATTERN_TOO_LONG)
        }
        val root =
            try {
                RegexParser(cps).parse()
            } catch (_: RegexSyntaxException) {
                return Verdict.Rejected(RegexRejection.UNSUPPORTED_SYNTAX)
            }
        val rejection =
            when {
                nestedQuantifier(root) -> RegexRejection.NESTED_QUANTIFIER
                overlappingAlternation(root) -> RegexRejection.OVERLAPPING_ALTERNATION
                adjacentOverlap(root) -> RegexRejection.ADJACENT_OVERLAP
                root.weight + 1 + root.lookWeight > MAX_PROGRAM_WEIGHT ->
                    RegexRejection.PATTERN_TOO_COMPLEX
                else -> null
            }
        return if (rejection != null) Verdict.Rejected(rejection)
        else Verdict.Accepted(A2uiRegex(root))
    }

    private fun codePoints(s: String): IntArray {
        val out = IntArray(s.length)
        var n = 0
        var k = 0
        while (k < s.length) {
            val c = s[k]
            if (c.isHighSurrogate() && k + 1 < s.length && s[k + 1].isLowSurrogate()) {
                out[n++] = 0x10000 + ((c.code - 0xD800) shl 10) + (s[k + 1].code - 0xDC00)
                k += 2
            } else {
                out[n++] = c.code
                k++
            }
        }
        return out.copyOf(n)
    }

    private fun children(node: RegexNode): List<RegexNode> =
        when (node) {
            is GroupNode -> listOf(node.body)
            is LookNode -> listOf(node.body)
            is RepeatNode -> listOf(node.body)
            is AltNode -> node.branches
            is SeqNode -> node.items
            is SetNode,
            is AssertNode -> emptyList()
        }

    /** Whether any node of the tree satisfies [hit]; one pass. */
    private fun anyNode(node: RegexNode, hit: (RegexNode) -> Boolean): Boolean =
        hit(node) || children(node).any { anyNode(it, hit) }

    /** Rule 2: a quantifier with an upper bound above 1 over an unbounded quantifier. */
    private fun nestedQuantifier(root: RegexNode): Boolean =
        anyNode(root) {
            it is RepeatNode && (it.max == UNBOUNDED || it.max > 1) && it.body.hasUnbounded
        }

    /**
     * Rule 3: an unbounded quantifier over an alternation whose branches share a first code point.
     */
    private fun overlappingAlternation(root: RegexNode): Boolean =
        anyNode(root) { node ->
            if (node !is RepeatNode || node.max != UNBOUNDED) return@anyNode false
            var body = node.body
            while (body is GroupNode) body = body.body
            if (body !is AltNode) return@anyNode false
            var seen = CodePointSet.EMPTY
            for (branch in body.branches) {
                if (seen.intersects(branch.first)) return@anyNode true
                seen = seen.union(branch.first)
            }
            false
        }

    /**
     * Rule 4: in one concatenation, two unbounded-quantified atoms with overlapping sets with only
     * zero-width or nullable items between them. A group around one quantified atom, also under a
     * `?`, counts as that atom.
     */
    private fun adjacentOverlap(root: RegexNode): Boolean =
        anyNode(root) { node ->
            if (node !is SeqNode) return@anyNode false
            var pending = CodePointSet.EMPTY
            for (item in node.items) {
                val atom = unboundedAtom(item)
                if (atom != null) {
                    if (pending.intersects(atom.all)) return@anyNode true
                    pending = if (item.nullable) pending.union(atom.all) else atom.all
                } else if (!item.nullable) {
                    pending = CodePointSet.EMPTY
                }
            }
            false
        }

    private fun unboundedAtom(item: RegexNode): RepeatNode? {
        var n = item
        while (n is GroupNode) n = n.body
        if (n is RepeatNode && n.max == UNBOUNDED) return n
        if (n is RepeatNode && n.max == 1) {
            var inner = n.body
            while (inner is GroupNode) inner = inner.body
            if (inner is RepeatNode && inner.max == UNBOUNDED) return inner
        }
        return null
    }
}
