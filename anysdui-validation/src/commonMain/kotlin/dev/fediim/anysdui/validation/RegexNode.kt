package dev.fediim.anysdui.validation

/** The upper bound of an unbounded quantifier (`*`, `+`, `{n,}`). */
internal const val UNBOUNDED = -1

/** Saturation limit of widths and weights, so no arithmetic on untrusted bounds overflows. */
internal const val SATURATION = 1L shl 40

private fun satAdd(a: Long, b: Long): Long = minOf(SATURATION, a + b)

private fun satMul(a: Long, b: Long): Long =
    if (a == 0L || b == 0L) 0L else if (a > SATURATION / b) SATURATION else minOf(SATURATION, a * b)

/**
 * A node of a parsed A2UI regex pattern.
 *
 * [Invariant] Each node computes its analysis values once, in its constructor, from its children,
 * so the safety rules and the program weight are single passes with no recomputation.
 */
internal sealed class RegexNode {
    /** The fewest code points the node consumes; saturated at [SATURATION]. */
    abstract val minWidth: Long

    /** The code points the node can consume first. */
    abstract val first: CodePointSet

    /** Every code point any atom in the node can consume. */
    abstract val all: CodePointSet

    /** Whether the node or anything inside it carries an unbounded quantifier. */
    abstract val hasUnbounded: Boolean

    /** Instructions of the node in the forward program, a lookahead counting as one. */
    abstract val weight: Long

    /** Instructions of the reverse programs of the lookaheads inside, each counted once. */
    abstract val lookWeight: Long

    /**
     * Nodes the forward program's emission visits for this node, a node of weight 0 counting one
     * and none of its children (the emission returns at once); saturated.
     */
    abstract val visits: Long

    /**
     * Nodes the emissions of the reverse programs of the lookaheads inside visit, each lookahead
     * counted once; saturated.
     */
    abstract val lookVisits: Long

    val nullable: Boolean
        get() = minWidth == 0L
}

internal class SetNode(val set: CodePointSet) : RegexNode() {
    override val minWidth = 1L
    override val first = set
    override val all = set
    override val hasUnbounded = false
    override val weight = 1L
    override val lookWeight = 0L
    override val visits = 1L
    override val lookVisits = 0L
}

internal class AssertNode(val kind: Int) : RegexNode() {
    override val minWidth = 0L
    override val first = CodePointSet.EMPTY
    override val all = CodePointSet.EMPTY
    override val hasUnbounded = false
    override val weight = 1L
    override val lookWeight = 0L
    override val visits = 1L
    override val lookVisits = 0L

    companion object {
        const val START = 0
        const val END = 1
        const val WORD_BOUNDARY = 2
        const val NOT_WORD_BOUNDARY = 3
    }
}

internal class LookNode(val body: RegexNode, val negative: Boolean) : RegexNode() {
    /** The lookahead's table in the matcher; assigned once when the program is compiled. */
    var index = -1
    override val minWidth = 0L
    override val first = CodePointSet.EMPTY
    override val all = CodePointSet.EMPTY
    override val hasUnbounded = body.hasUnbounded
    override val weight = 1L
    override val lookWeight = satAdd(satAdd(body.weight, 1), body.lookWeight)
    override val visits = 1L
    override val lookVisits = satAdd(body.visits, body.lookVisits)
}

/** A group; [captureIndex] is its number from 1 in source order, or -1 when it does not capture. */
internal class GroupNode(val body: RegexNode, val captureIndex: Int = -1) : RegexNode() {
    override val minWidth = body.minWidth
    override val first = body.first
    override val all = body.all
    override val hasUnbounded = body.hasUnbounded
    override val weight = body.weight
    override val lookWeight = body.lookWeight
    override val visits = if (weight == 0L) 1L else satAdd(1, body.visits)
    override val lookVisits = body.lookVisits
}

internal class AltNode(val branches: List<RegexNode>) : RegexNode() {
    override val minWidth = branches.minOf { it.minWidth }
    override val first = unionOf(branches.map { it.first })
    override val all = unionOf(branches.map { it.all })
    override val hasUnbounded = branches.any { it.hasUnbounded }
    override val weight =
        branches.fold(2L * (branches.size - 1)) { acc, b -> satAdd(acc, b.weight) }
    override val lookWeight = branches.fold(0L) { acc, b -> satAdd(acc, b.lookWeight) }
    override val visits = branches.fold(1L) { acc, b -> satAdd(acc, b.visits) }
    override val lookVisits = branches.fold(0L) { acc, b -> satAdd(acc, b.lookVisits) }
}

internal class SeqNode(val items: List<RegexNode>) : RegexNode() {
    override val minWidth = items.fold(0L) { acc, n -> satAdd(acc, n.minWidth) }
    override val first: CodePointSet
    override val all = unionOf(items.map { it.all })
    override val hasUnbounded = items.any { it.hasUnbounded }
    override val weight = items.fold(0L) { acc, n -> satAdd(acc, n.weight) }
    override val lookWeight = items.fold(0L) { acc, n -> satAdd(acc, n.lookWeight) }
    override val visits =
        if (weight == 0L) 1L else items.fold(1L) { acc, n -> satAdd(acc, n.visits) }
    override val lookVisits = items.fold(0L) { acc, n -> satAdd(acc, n.lookVisits) }

    init {
        val firsts = ArrayList<CodePointSet>()
        for (item in items) {
            firsts.add(item.first)
            if (!item.nullable) break
        }
        first = unionOf(firsts)
    }
}

/**
 * A quantified [body]. [min] and [max] are the pattern's bounds, saturated; the matcher uses the
 * clamped [cmin] and [cmax], which give the same boolean result for a value of at most 4,096 code
 * points (see [plan]).
 */
internal class RepeatNode(
    val body: RegexNode,
    val min: Int,
    val max: Int,
    /** Whether the quantifier is lazy (`*?`); only the capture run reads it. */
    val lazy: Boolean = false,
) : RegexNode() {

    enum class Plan {
        /** Cannot match: the body needs more code points than any value has. */
        NEVER,
        /** One instruction holding a bitset of live counts; the body is a single code-point set. */
        COUNT,
        /** The body is copied [cmin] times, then a star or `cmax - cmin` optional copies. */
        EXPAND,
    }

    val plan: Plan
    val cmin: Int
    val cmax: Int
    val countSet: CodePointSet?
    val countWords: Int

    override val minWidth = satMul(min.toLong(), body.minWidth)
    override val first = if (max == 0) CodePointSet.EMPTY else body.first
    override val all = body.all
    override val hasUnbounded = max == UNBOUNDED || body.hasUnbounded
    override val weight: Long
    override val lookWeight: Long
    override val visits: Long
    override val lookVisits: Long

    /** Whether the programs emit copies of [body]; false for NEVER, COUNT and zero copies. */
    val bodyEmitted: Boolean

    init {
        val bodyWidth = body.minWidth
        var never = false
        if (bodyWidth >= 1) {
            // At most 4,096 / width iterations can consume a value.
            val cap = (MAX_VALUE_CODE_POINTS / bodyWidth).toInt()
            never = min > cap
            cmin = min
            cmax = if (max == UNBOUNDED) UNBOUNDED else minOf(max, cap)
        } else {
            // Past the minimum every counted iteration consumes; empty ones collapse.
            cmin = minOf(min, MAX_NULLABLE_MIN)
            cmax =
                if (max == UNBOUNDED) UNBOUNDED
                else minOf(max, cmin + MAX_VALUE_CODE_POINTS.toInt())
        }
        val single = singleSet(body)
        countSet = if (never) null else single
        plan =
            when {
                never -> Plan.NEVER
                single != null -> Plan.COUNT
                else -> Plan.EXPAND
            }
        if (plan == Plan.COUNT) {
            countWords = ((if (cmax == UNBOUNDED) cmin else cmax) + 1 + 31) / 32
            weight = 1L + countWords
        } else {
            countWords = 0
            weight =
                when {
                    plan == Plan.NEVER -> 1L
                    cmax == UNBOUNDED ->
                        satAdd(satMul(cmin.toLong(), body.weight), satAdd(body.weight, 2))
                    else ->
                        satAdd(
                            satMul(cmin.toLong(), body.weight),
                            satMul((cmax - cmin).toLong(), satAdd(body.weight, 1)),
                        )
                }
        }
        val copies = if (cmax == UNBOUNDED) cmin + 1L else cmax.toLong()
        bodyEmitted = plan == Plan.EXPAND && body.weight != 0L && copies > 0
        lookWeight = if (bodyEmitted) body.lookWeight else 0L
        lookVisits = if (bodyEmitted) body.lookVisits else 0L
        visits = if (bodyEmitted) satAdd(1, satMul(copies, body.visits)) else 1L
    }

    private companion object {
        const val MAX_VALUE_CODE_POINTS = 4096L
        const val MAX_NULLABLE_MIN = 8193

        fun singleSet(node: RegexNode): CodePointSet? {
            var n = node
            while (n is GroupNode) n = n.body
            return (n as? SetNode)?.set
        }
    }
}

private fun unionOf(sets: List<CodePointSet>): CodePointSet {
    var out = CodePointSet.EMPTY
    for (s in sets) if (!s.isEmpty) out = out.union(s)
    return out
}
