package dev.fediim.anysdui.validation

/** Thrown when a run exceeds its step limit; a defect backstop, see [A2uiRegex]. */
internal class RegexStepLimitException : RuntimeException("regex step limit reached")

/**
 * A compiled A2UI regex pattern: a boolean Thompson-NFA simulation with no recursion, no priority
 * and no captures.
 *
 * [Invariant] A run's steps are at most [stepBound]: the passes take at most the weight per
 * position and the setup one step per instruction and per lookahead table entry, so about 50.4
 * million steps at the caps ([SafeRegex.MAX_PROGRAM_WEIGHT] and [SafeRegex.MAX_INPUT_CODE_POINTS]),
 * under [SafeRegex.MAX_STEPS], which is a backstop a run with a bucket never reaches. Building the
 * programs is charged apart ([buildVisits]). All per-run state is local, so one instance may be
 * used by several threads. [Invariant] The programs are built on the first match, not when the
 * pattern is checked, so a pattern that is only checked (ingress) costs time and memory
 * proportional to its length. A built program has at most as many instructions as the weight
 * [SafeRegex] bounded. [Anti-Pattern] Constructing one directly: obtain it from
 * [SafeRegex.compile], which applies the dialect and the safety check.
 */
@AnysduiInternalApi
class A2uiRegex internal constructor(internal val root: RegexNode) {

    /** [buildSteps] is the nodes visited and instructions emitted when the programs were built. */
    private class Programs(val forward: Program, val reverse: List<Program>, val buildSteps: Int)

    private val lazyPrograms = lazy {
        val looks = ArrayList<LookNode>()
        indexRegexLooks(root, looks)
        val visited = IntArray(1)
        val forward = compile(root, reversed = false, visited)
        val reverse = looks.map { compile(it.body, reversed = true, visited) }
        Programs(forward, reverse, visited[0])
    }

    private val programs: Programs
        get() = lazyPrograms.value

    /** Whether the programs have been built (by a match or [instructionCount]). */
    internal val programsBuilt: Boolean
        get() = lazyPrograms.isInitialized()

    /** The weight [SafeRegex] bounded: an upper bound of [instructionCount]. */
    internal val weight: Long
        get() = root.weight + 1 + root.lookWeight

    /**
     * An upper bound of the steps a run on [input] takes, without building the programs and not
     * counting the build: the passes take at most the weight per position, and the setup one step
     * per instruction and per lookahead table entry (at most half the weight in lookaheads). 0 for
     * a value over the cap, which is not run.
     */
    internal fun stepBound(input: String): Long {
        if (input.length > 2 * SafeRegex.MAX_INPUT_CODE_POINTS) return 0
        var n = 0
        var k = 0
        while (k < input.length) {
            val c = input[k]
            k +=
                if (c.isHighSurrogate() && k + 1 < input.length && input[k + 1].isLowSurrogate()) 2
                else 1
            n++
        }
        if (n > SafeRegex.MAX_INPUT_CODE_POINTS) return 0
        val w = weight
        return (w + w / 2) * (n + 1) + w
    }

    /**
     * The most steps building the programs takes, known from the analysis without building: the
     * nodes the emissions visit (a node of weight 0 counts one, whatever its depth below) and the
     * instructions, at most the weight. The visits are not bounded by the weight, hence this value.
     */
    internal val buildVisits: Long
        get() = minOf(root.visits + root.lookVisits + weight, Int.MAX_VALUE.toLong())

    /**
     * The steps a caller must hold before running on [input]: [stepBound], and [buildVisits] while
     * the programs are not built; 0 for a value over the cap, which neither builds nor runs.
     */
    internal fun requiredSteps(input: String): Long {
        val run = stepBound(input)
        return if (run == 0L) 0L else run + (if (programsBuilt) 0L else buildVisits)
    }

    /** The instructions of all built programs; builds them. */
    internal val instructionCount: Int
        get() = programs.forward.op.size + programs.reverse.sumOf { it.op.size }

    /**
     * Whether the pattern matches anywhere in [input] (search semantics). A value of more than
     * [SafeRegex.MAX_INPUT_CODE_POINTS] code points does not match.
     */
    fun containsMatchIn(input: String): Boolean = containsMatchIn(input, SafeRegex.MAX_STEPS)

    /**
     * Throws [RegexStepLimitException] when the run needs more than [maxSteps] steps. When [used]
     * is given, `used[0]` is set to the steps taken, also when the run throws. The steps include
     * the work of building the programs, when this call builds them, and of setting the run up (one
     * per instruction and per table entry), so no work is free.
     */
    internal fun containsMatchIn(input: String, maxSteps: Long, used: IntArray? = null): Boolean {
        val limit = maxSteps.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        // A value over the cap does not match and costs neither a build nor a run.
        val cps = decodeRegexInput(input) ?: return false
        val builds = !lazyPrograms.isInitialized()
        val built = programs
        val steps = if (builds) built.buildSteps else 0
        if (used != null) used[0] = steps
        if (steps > limit) throw RegexStepLimitException()
        val run = Run(built, cps, limit)
        run.steps = steps
        try {
            run.chargeSetup()
            return run.search()
        } finally {
            if (used != null) used[0] = run.steps
        }
    }

    /**
     * The lookahead tables of a run on [cps] (a flat `lookahead * (n + 1)` array, empty without
     * lookaheads), for the capture run; the steps of the build, the setup and the fills are added
     * to `used[0]`, also when it throws [RegexStepLimitException] past [maxSteps].
     */
    internal fun lookTables(cps: IntArray, maxSteps: Int, used: IntArray): BooleanArray {
        val builds = !lazyPrograms.isInitialized()
        val built = programs
        val run = Run(built, cps, maxSteps)
        run.steps = if (builds) built.buildSteps else 0
        try {
            if (run.steps > maxSteps) throw RegexStepLimitException()
            run.chargeSetup()
            run.fillTables()
            return run.tables
        } finally {
            used[0] += run.steps
        }
    }

    /** A program: parallel instruction arrays. [sets] is filled for SET and COUNT. */
    private class Program(
        val op: IntArray,
        val a: IntArray,
        val b: IntArray,
        val c: IntArray,
        val d: IntArray,
        val sets: Array<CodePointSet?>,
        val words: Int,
    )

    private class IntBuf {
        var data = IntArray(16)
        var size = 0

        fun add(v: Int) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = v
        }
    }

    private class Emitter {
        val op = IntBuf()
        val a = IntBuf()
        val b = IntBuf()
        val c = IntBuf()
        val d = IntBuf()
        val sets = ArrayList<CodePointSet?>()
        var words = 0

        /** Nodes the emission visited, counted before any is skipped. */
        var visited = 0

        val pc: Int
            get() = op.size

        fun emit(
            o: Int,
            x: Int = 0,
            y: Int = 0,
            z: Int = 0,
            w: Int = 0,
            set: CodePointSet? = null,
        ): Int {
            op.add(o)
            a.add(x)
            b.add(y)
            c.add(z)
            d.add(w)
            sets.add(set)
            return op.size - 1
        }
    }

    private fun compile(root: RegexNode, reversed: Boolean, visited: IntArray): Program {
        val e = Emitter()
        emit(e, root, reversed)
        e.emit(OP_MATCH)
        visited[0] =
            minOf(visited[0].toLong() + e.visited + e.op.size, Int.MAX_VALUE.toLong()).toInt()
        return Program(
            e.op.data.copyOf(e.op.size),
            e.a.data.copyOf(e.op.size),
            e.b.data.copyOf(e.op.size),
            e.c.data.copyOf(e.op.size),
            e.d.data.copyOf(e.op.size),
            e.sets.toTypedArray(),
            e.words,
        )
    }

    private fun emit(e: Emitter, node: RegexNode, rev: Boolean) {
        e.visited++
        // A node of weight 0 emits nothing and matches only the empty string.
        if (node.weight == 0L) return
        when (node) {
            is SetNode -> e.emit(OP_SET, set = node.set)
            is AssertNode -> e.emit(OP_ASSERT, node.kind)
            is LookNode -> e.emit(OP_LOOK, node.index, if (node.negative) 1 else 0)
            is GroupNode -> emit(e, node.body, rev)
            is SeqNode -> {
                if (rev) for (k in node.items.indices.reversed()) emit(e, node.items[k], rev)
                else for (item in node.items) emit(e, item, rev)
            }
            is AltNode -> {
                val jumps = ArrayList<Int>()
                for (k in node.branches.indices) {
                    if (k < node.branches.size - 1) {
                        val split = e.emit(OP_SPLIT, e.pc + 1)
                        emit(e, node.branches[k], rev)
                        jumps.add(e.emit(OP_JMP))
                        e.b.data[split] = e.pc
                    } else {
                        emit(e, node.branches[k], rev)
                    }
                }
                for (j in jumps) e.a.data[j] = e.pc
            }
            is RepeatNode -> emitRepeat(e, node, rev)
        }
    }

    private fun emitRepeat(e: Emitter, node: RepeatNode, rev: Boolean) {
        when (node.plan) {
            RepeatNode.Plan.NEVER -> e.emit(OP_SET, set = CodePointSet.EMPTY)
            RepeatNode.Plan.COUNT -> {
                val inf = node.cmax == UNBOUNDED
                val bits = (if (inf) node.cmin else node.cmax) + 1
                e.emit(OP_COUNT, node.cmin, bits, e.words, if (inf) 1 else 0, node.countSet)
                e.words += node.countWords
            }
            RepeatNode.Plan.EXPAND -> {
                // A body of weight 0 emits nothing, so any number of copies is the empty program;
                // looping over the count would cost time the weight does not bound.
                if (node.body.weight == 0L) return
                repeat(node.cmin) { emit(e, node.body, rev) }
                if (node.cmax == UNBOUNDED) {
                    val loop = e.pc
                    val split = e.emit(OP_SPLIT, e.pc + 1)
                    emit(e, node.body, rev)
                    e.emit(OP_JMP, loop)
                    e.b.data[split] = e.pc
                } else {
                    val splits = ArrayList<Int>()
                    repeat(node.cmax - node.cmin) {
                        splits.add(e.emit(OP_SPLIT, e.pc + 1))
                        emit(e, node.body, rev)
                    }
                    for (s in splits) e.b.data[s] = e.pc
                }
            }
        }
    }

    /** A sparse set of program counters; [bits] holds the count bitsets of the COUNT threads. */
    private class Threads(size: Int, words: Int) {
        val dense = IntArray(size)
        val sparse = IntArray(size)
        val bits = IntArray(words)
        var count = 0
    }

    /** One run on one value: all passes share the step counter and the thread lists. */
    private class Run(val programs: Programs, val cps: IntArray, val maxSteps: Int) {
        val n = cps.size
        val reverse = programs.reverse
        val tables = BooleanArray(reverse.size * (n + 1))
        val size = maxOf(programs.forward.op.size, reverse.maxOfOrNull { it.op.size } ?: 0)
        val words = maxOf(programs.forward.words, reverse.maxOfOrNull { it.words } ?: 0)
        var cur = Threads(size, words)
        var nxt = Threads(size, words)
        val stack = IntArray(3 * size + 2)
        var steps = 0
        var matched = false

        /** One step per instruction of the largest program and per lookahead table entry. */
        fun chargeSetup() {
            steps = minOf(steps.toLong() + size + tables.size, Int.MAX_VALUE.toLong()).toInt()
            if (steps > maxSteps) throw RegexStepLimitException()
        }

        // The program of the pass being run.
        var op = programs.forward.op
        var a = programs.forward.a
        var b = programs.forward.b
        var c = programs.forward.c
        var d = programs.forward.d
        var sets = programs.forward.sets

        fun bind(p: Program) {
            op = p.op
            a = p.a
            b = p.b
            c = p.c
            d = p.d
            sets = p.sets
        }

        fun fillTables() {
            for (k in reverse.indices) {
                bind(reverse[k])
                fillTable(k)
            }
        }

        fun search(): Boolean {
            fillTables()
            bind(programs.forward)
            cur.count = 0
            for (i in 0..n) {
                add(cur, 0, i)
                if (matched) return true
                if (i == n) break
                nxt.count = 0
                step(cur, nxt, cps[i], i + 1)
                if (matched) return true
                val t = cur
                cur = nxt
                nxt = t
            }
            return false
        }

        /** Sets table k at p when the body matches some span starting at p, scanning backwards. */
        fun fillTable(k: Int) {
            cur.count = 0
            matched = false
            for (i in n downTo 0) {
                add(cur, 0, i)
                if (matched) {
                    tables[k * (n + 1) + i] = true
                    matched = false
                }
                if (i == 0) break
                nxt.count = 0
                step(cur, nxt, cps[i - 1], i - 1)
                val t = cur
                cur = nxt
                nxt = t
            }
            matched = false
        }

        fun isWord(i: Int): Boolean {
            if (i < 0 || i >= n) return false
            val ch = cps[i]
            return ch in 0x30..0x39 || ch in 0x41..0x5A || ch == 0x5F || ch in 0x61..0x7A
        }

        fun assertion(kind: Int, pos: Int): Boolean =
            when (kind) {
                AssertNode.START -> pos == 0
                AssertNode.END -> pos == n
                AssertNode.WORD_BOUNDARY -> isWord(pos - 1) != isWord(pos)
                else -> isWord(pos - 1) == isWord(pos)
            }

        /** [add], skipped when it would change nothing: [pc] is already in [list] and settled. */
        fun addUnlessSettled(list: Threads, pc: Int, pos: Int) {
            val sparsePc = list.sparse[pc]
            if (sparsePc < list.count && list.dense[sparsePc] == pc) {
                if (op[pc] != OP_COUNT || list.bits[c[pc]] and 1 != 0) return
            }
            add(list, pc, pos)
        }

        /** Adds [pc0] and everything reachable from it without consuming, at position [pos]. */
        fun add(list: Threads, pc0: Int, pos: Int) {
            var sp = 0
            stack[sp++] = pc0
            while (sp > 0) {
                val pc = stack[--sp]
                val sparsePc = list.sparse[pc]
                if (sparsePc < list.count && list.dense[sparsePc] == pc) {
                    if (op[pc] == OP_COUNT) {
                        val exit = enterCount(list, pc)
                        if (exit >= 0) stack[sp++] = exit
                    }
                    continue
                }
                list.dense[list.count] = pc
                list.sparse[pc] = list.count
                list.count++
                when (op[pc]) {
                    OP_SET -> steps++
                    OP_JMP -> {
                        steps++
                        stack[sp++] = a[pc]
                    }
                    OP_SPLIT -> {
                        steps++
                        stack[sp++] = b[pc]
                        stack[sp++] = a[pc]
                    }
                    OP_ASSERT -> {
                        steps++
                        if (assertion(a[pc], pos)) stack[sp++] = pc + 1
                    }
                    OP_LOOK -> {
                        steps++
                        if (tables[a[pc] * (n + 1) + pos] != (b[pc] == 1)) stack[sp++] = pc + 1
                    }
                    OP_MATCH -> {
                        steps++
                        matched = true
                    }
                    else -> {
                        val nw = (b[pc] + 31) ushr 5
                        val off = c[pc]
                        for (w in off until off + nw) list.bits[w] = 0
                        steps += 1 + nw
                        val exit = enterCount(list, pc)
                        if (exit >= 0) stack[sp++] = exit
                    }
                }
                if (steps > maxSteps) throw RegexStepLimitException()
            }
        }

        /**
         * Adds count 0 to the COUNT thread [pc]; returns the exit pc when it may leave at once,
         * else -1.
         */
        fun enterCount(list: Threads, pc: Int): Int {
            val w = c[pc]
            val fresh = list.bits[w] and 1 == 0
            list.bits[w] = list.bits[w] or 1
            return if (fresh && a[pc] == 0) pc + 1 else -1
        }

        /** Consumes [ch] from every thread of [from] into [to], whose closure is at [newPos]. */
        fun step(from: Threads, to: Threads, ch: Int, newPos: Int) {
            val ops = op
            val setOf = sets
            val dense = from.dense
            for (t in 0 until from.count) {
                val pc = dense[t]
                val o = ops[pc]
                if (o == OP_SET) {
                    if (setOf[pc]?.contains(ch) == true) addUnlessSettled(to, pc + 1, newPos)
                } else if (o == OP_COUNT) {
                    if (setOf[pc]?.contains(ch) == true) stepCount(from, to, pc, newPos)
                }
            }
        }

        fun stepCount(from: Threads, to: Threads, pc: Int, newPos: Int) {
            val off = c[pc]
            val width = b[pc]
            val nw = (width + 31) ushr 5
            val min = a[pc]
            val sparsePc = to.sparse[pc]
            if (!(sparsePc < to.count && to.dense[sparsePc] == pc)) {
                to.dense[to.count] = pc
                to.sparse[pc] = to.count
                to.count++
                for (w in off until off + nw) to.bits[w] = 0
                steps += 1 + nw
                if (steps > maxSteps) throw RegexStepLimitException()
            }
            if (nw == 1) {
                // The common case: every count fits one word (at most 31 iterations).
                val cw = from.bits[off]
                var bitsNow = to.bits[off] or (cw shl 1)
                if (width < 32) bitsNow = bitsNow and ((1 shl width) - 1)
                if (d[pc] == 1 && (cw ushr min) and 1 != 0) bitsNow = bitsNow or (1 shl min)
                to.bits[off] = bitsNow
                if ((bitsNow ushr min) != 0) addUnlessSettled(to, pc + 1, newPos)
                return
            }
            var carry = 0
            for (w in 0 until nw) {
                val cw = from.bits[off + w]
                var sw = (cw shl 1) or carry
                carry = cw ushr 31
                if (w == nw - 1 && width - 32 * w < 32) sw = sw and ((1 shl (width - 32 * w)) - 1)
                to.bits[off + w] = to.bits[off + w] or sw
            }
            if (d[pc] == 1 && (from.bits[off + (min ushr 5)] ushr (min and 31)) and 1 != 0) {
                to.bits[off + (min ushr 5)] = to.bits[off + (min ushr 5)] or (1 shl (min and 31))
            }
            // Leave when a live count lies in [min, width - 1].
            var live = false
            for (w in (min ushr 5) until nw) {
                var word = to.bits[off + w]
                if (w == min ushr 5) word = word and (-1 shl (min and 31))
                if (word != 0) {
                    live = true
                    break
                }
            }
            if (live) addUnlessSettled(to, pc + 1, newPos)
        }
    }

    private companion object {
        const val OP_SET = 0
        const val OP_SPLIT = 1
        const val OP_JMP = 2
        const val OP_ASSERT = 3
        const val OP_LOOK = 4
        const val OP_MATCH = 5
        const val OP_COUNT = 6
    }
}
