package dev.fediim.anysdui.validation

/**
 * A leftmost-first Pike VM over the AST of [regex], carrying capture slots per thread.
 *
 * [Invariant] Linear: a state (an instruction, or a counted repeat's instruction with its count) is
 * visited once per position, and a visit costs `2k + 2` steps (the slots copied), so a run takes at
 * most [requiredCaptureSteps] steps. A counted repeat of a single set keeps one thread per count
 * and holds no group of its own beyond the span of its last iteration. The truth of a lookahead
 * comes from the reverse programs of [regex] ([A2uiRegex.lookTables]). [Anti-Pattern] Running it
 * without charging [requiredCaptureSteps] first.
 */
internal class CaptureEngine(private val regex: A2uiRegex) {
    private val root = regex.root

    /** The capture groups, counting those inside lookaheads. */
    private val groupCount = countGroups(root)

    private val hasLooks = root.lookWeight > 0

    /** Counts of the states of the emitted counted repeats, with copies. */
    private val countStates = countStatesOf(root)

    private val instructionBound = 3L * root.weight + 3 + captureSavesOf(root)

    private val stateBound = instructionBound + countStates

    /**
     * An upper bound of the steps [capture] takes on [input], the build and the lookahead tables
     * included, saturated; 0 for a value over the cap, which is not run, and [Long.MAX_VALUE] for a
     * pattern whose states would not fit [MAX_STATES] or whose slots would not fit
     * [MAX_CAPTURE_SLOTS].
     */
    fun requiredCaptureSteps(input: String): Long {
        val n = codePointCount(input)
        if (n > SafeRegex.MAX_INPUT_CODE_POINTS) return 0
        val unit = 2L * groupCount + 2
        if (stateBound > MAX_STATES || stateBound * unit > MAX_CAPTURE_SLOTS) return Long.MAX_VALUE
        val build = minOf(root.visits, SATURATION) + instructionBound
        val run = stateBound * (n + 1) * unit + 4 * stateBound + build
        return run + if (hasLooks) regex.requiredSteps(input) else 0L
    }

    /**
     * The groups 1..k of the first match in [input] (null for a group that did not take part), or
     * null for no match. Adds the steps taken to `used[0]`, also when it throws
     * [RegexStepLimitException] past [maxSteps].
     */
    fun capture(input: String, maxSteps: Int, used: IntArray): List<String?>? {
        val cps = IntArray(input.length)
        val offsets = IntArray(input.length + 1)
        var n = 0
        var u = 0
        while (u < input.length) {
            val c = input[u]
            offsets[n] = u
            if (c.isHighSurrogate() && u + 1 < input.length && input[u + 1].isLowSurrogate()) {
                cps[n++] = 0x10000 + ((c.code - 0xD800) shl 10) + (input[u + 1].code - 0xDC00)
                u += 2
            } else {
                cps[n++] = c.code
                u++
            }
        }
        offsets[n] = input.length
        if (n > SafeRegex.MAX_INPUT_CODE_POINTS) return null
        val text = cps.copyOf(n)
        val tables = if (hasLooks) regex.lookTables(text, maxSteps, used) else BooleanArray(0)
        val program = Program()
        program.emitAll(root)
        program.finish()
        val vm = Vm(program, text, tables, groupCount, maxSteps.toLong() - used[0])
        try {
            val best = vm.search()
            if (best == null) return null
            return List(groupCount) { k ->
                val from = best[2 * k + 2]
                val to = best[2 * k + 3]
                if (from >= 0 && to >= from) input.substring(offsets[from], offsets[to]) else null
            }
        } finally {
            used[0] += minOf(vm.steps, Int.MAX_VALUE.toLong()).toInt()
        }
    }

    private fun codePointCount(input: String): Int {
        if (input.length > 2 * SafeRegex.MAX_INPUT_CODE_POINTS) return Int.MAX_VALUE
        var n = 0
        var k = 0
        while (k < input.length) {
            val pair =
                input[k].isHighSurrogate() && k + 1 < input.length && input[k + 1].isLowSurrogate()
            k += if (pair) 2 else 1
            n++
        }
        return n
    }

    private fun countGroups(node: RegexNode): Int =
        when (node) {
            is GroupNode -> maxOf(node.captureIndex, countGroups(node.body))
            is LookNode -> countGroups(node.body)
            is RepeatNode -> countGroups(node.body)
            is AltNode -> node.branches.maxOf { countGroups(it) }
            is SeqNode -> node.items.maxOfOrNull { countGroups(it) } ?: 0
            is SetNode,
            is AssertNode -> 0
        }

    /** States of the counted repeats the program emits, a repeat's body once per copy. */
    private fun countStatesOf(node: RegexNode): Long {
        if (node.weight == 0L) return 0
        return when (node) {
            is GroupNode -> countStatesOf(node.body)
            is AltNode ->
                node.branches.fold(0L) { acc, b -> minOf(SATURATION, acc + countStatesOf(b)) }
            is SeqNode ->
                node.items.fold(0L) { acc, b -> minOf(SATURATION, acc + countStatesOf(b)) }
            is RepeatNode ->
                when {
                    node.plan == RepeatNode.Plan.COUNT ->
                        (if (node.cmax == UNBOUNDED) node.cmin else node.cmax) + 1L
                    node.bodyEmitted -> {
                        val copies =
                            if (node.cmax == UNBOUNDED) node.cmin + 1L else node.cmax.toLong()
                        val body = countStatesOf(node.body)
                        if (body != 0L && copies > SATURATION / body) SATURATION else copies * body
                    }
                    else -> 0L
                }
            is SetNode,
            is AssertNode,
            is LookNode -> 0L
        }
    }

    /** Details of a counted repeat instruction. */
    private class CountInfo(
        val min: Int,
        val width: Int,
        val unbounded: Boolean,
        val lazy: Boolean,
        val set: CodePointSet,
        val groups: IntArray,
    )

    /** The program: parallel lists, one entry per instruction. */
    private class Program {
        val op = ArrayList<Int>()
        val x = ArrayList<Int>()
        val y = ArrayList<Int>()
        val sets = ArrayList<CodePointSet?>()
        val counts = ArrayList<CountInfo?>()

        /** The first state id of each instruction; a counted repeat has `width` states. */
        lateinit var base: IntArray
        lateinit var statePc: IntArray
        lateinit var stateCount: IntArray

        val pc: Int
            get() = op.size

        fun add(
            o: Int,
            a: Int = 0,
            b: Int = 0,
            set: CodePointSet? = null,
            info: CountInfo? = null,
        ): Int {
            op.add(o)
            x.add(a)
            y.add(b)
            sets.add(set)
            counts.add(info)
            return op.size - 1
        }

        /** Points the exit of the split at [s] to the current pc; a lazy split prefers the exit. */
        fun exitSplit(s: Int, lazy: Boolean) {
            if (lazy) {
                y[s] = s + 1
                x[s] = pc
            } else {
                y[s] = pc
            }
        }

        fun emitAll(root: RegexNode) {
            add(OP_SAVE, 0)
            emit(root)
            add(OP_SAVE, 1)
            add(OP_MATCH)
        }

        fun finish() {
            base = IntArray(op.size)
            var total = 0
            for (k in op.indices) {
                base[k] = total
                total += counts[k]?.width ?: 1
            }
            statePc = IntArray(total)
            stateCount = IntArray(total)
            for (k in op.indices) {
                for (c in 0 until (counts[k]?.width ?: 1)) {
                    statePc[base[k] + c] = k
                    stateCount[base[k] + c] = c
                }
            }
        }

        private fun emit(node: RegexNode) {
            // A node of weight 0 matches only the empty string and emits nothing.
            if (node.weight == 0L) return
            when (node) {
                is SetNode -> add(OP_SET, set = node.set)
                is AssertNode -> add(OP_ASSERT, node.kind)
                is LookNode -> add(OP_LOOK, node.index, if (node.negative) 1 else 0)
                is GroupNode -> {
                    if (node.captureIndex >= 0) add(OP_SAVE, 2 * node.captureIndex)
                    emit(node.body)
                    if (node.captureIndex >= 0) add(OP_SAVE, 2 * node.captureIndex + 1)
                }
                is SeqNode -> node.items.forEach { emit(it) }
                is AltNode -> {
                    val jumps = ArrayList<Int>()
                    for (k in node.branches.indices) {
                        if (k < node.branches.size - 1) {
                            val split = add(OP_SPLIT, pc + 1)
                            emit(node.branches[k])
                            jumps.add(add(OP_JMP))
                            y[split] = pc
                        } else {
                            emit(node.branches[k])
                        }
                    }
                    for (j in jumps) x[j] = pc
                }
                is RepeatNode -> emitRepeat(node)
            }
        }

        private fun emitRepeat(node: RepeatNode) {
            when (node.plan) {
                RepeatNode.Plan.NEVER -> add(OP_SET, set = CodePointSet.EMPTY)
                RepeatNode.Plan.COUNT -> {
                    val unbounded = node.cmax == UNBOUNDED
                    val width = (if (unbounded) node.cmin else node.cmax) + 1
                    val groups = ArrayList<Int>()
                    var inner = node.body
                    while (inner is GroupNode) {
                        if (inner.captureIndex >= 0) groups.add(inner.captureIndex)
                        inner = inner.body
                    }
                    val info =
                        CountInfo(
                            node.cmin,
                            width,
                            unbounded,
                            node.lazy,
                            node.countSet!!,
                            groups.toIntArray(),
                        )
                    add(OP_COUNT, info = info)
                }
                RepeatNode.Plan.EXPAND -> {
                    if (!node.bodyEmitted) return
                    repeat(node.cmin) { emit(node.body) }
                    if (node.cmax == UNBOUNDED) {
                        val loop = pc
                        val split = add(OP_SPLIT, pc + 1)
                        emit(node.body)
                        add(OP_JMP, loop)
                        exitSplit(split, node.lazy)
                    } else {
                        val splits = ArrayList<Int>()
                        repeat(node.cmax - node.cmin) {
                            splits.add(add(OP_SPLIT, pc + 1))
                            emit(node.body)
                        }
                        for (s in splits) exitSplit(s, node.lazy)
                    }
                }
            }
        }
    }

    /** One thread list: a set of states with the order of their priority and their slots. */
    private class Threads(size: Int) {
        val dense = IntArray(size)
        val mark = IntArray(size)
        val caps = arrayOfNulls<IntArray>(size)
        var count = 0
        var gen = 1

        fun clear() {
            count = 0
            gen++
        }
    }

    /** One run on one value. */
    private class Vm(
        val p: Program,
        val cps: IntArray,
        val tables: BooleanArray,
        val groupCount: Int,
        val maxSteps: Long,
    ) {
        val n = cps.size
        val slots = 2 * groupCount + 2
        val states = p.statePc.size
        var steps = 4L * states + p.op.size
        var cur = Threads(states)
        var nxt = Threads(states)
        val stackPc = IntArray(2 * states + 2)
        val stackCount = IntArray(2 * states + 2)
        val stackCaps = arrayOfNulls<IntArray>(2 * states + 2)
        val op = p.op.toIntArray()
        val x = p.x.toIntArray()
        val y = p.y.toIntArray()
        var best: IntArray? = null

        init {
            if (steps > maxSteps) throw RegexStepLimitException()
        }

        fun search(): IntArray? {
            val none = IntArray(slots) { -1 }
            for (i in 0..n) {
                if (best == null) add(cur, 0, 0, i, none)
                nxt.clear()
                step(i)
                val t = cur
                cur = nxt
                nxt = t
                if (i < n && cur.count == 0 && best != null) break
            }
            return best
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

        /**
         * Consumes the code point at [i] from every thread of [cur] into [nxt], in priority order.
         */
        fun step(i: Int) {
            for (t in 0 until cur.count) {
                val id = cur.dense[t]
                val pc = p.statePc[id]
                val caps = cur.caps[id]!!
                when (op[pc]) {
                    OP_MATCH -> {
                        best = caps
                        return
                    }
                    OP_SET ->
                        if (i < n && p.sets[pc]!!.contains(cps[i])) add(nxt, pc + 1, 0, i + 1, caps)
                    OP_COUNT -> {
                        val info = p.counts[pc]!!
                        val count = p.stateCount[id]
                        val more = info.unbounded || count < info.width - 1
                        if (more && i < n && info.set.contains(cps[i])) {
                            var next = caps
                            if (info.groups.isNotEmpty()) {
                                next = caps.copyOf()
                                for (g in info.groups) {
                                    next[2 * g] = i
                                    next[2 * g + 1] = i + 1
                                }
                            }
                            val newCount =
                                if (info.unbounded) minOf(count + 1, info.min) else count + 1
                            add(nxt, pc, newCount, i + 1, next)
                        }
                    }
                }
            }
        }

        /** Adds the state and everything reachable without consuming, in priority order. */
        fun add(list: Threads, pc0: Int, count0: Int, pos: Int, caps0: IntArray) {
            var sp = 0
            stackPc[sp] = pc0
            stackCount[sp] = count0
            stackCaps[sp++] = caps0
            while (sp > 0) {
                sp--
                val pc = stackPc[sp]
                val count = stackCount[sp]
                val caps = stackCaps[sp]!!
                val id = p.base[pc] + count
                if (count < 0) {
                    // A lazy counted repeat's own thread, after the threads of its exit.
                    list.dense[list.count++] = -count - 1
                    continue
                }
                if (list.mark[id] == list.gen) continue
                list.mark[id] = list.gen
                list.caps[id] = caps
                steps += slots
                if (steps > maxSteps) throw RegexStepLimitException()
                when (op[pc]) {
                    OP_SET,
                    OP_MATCH -> list.dense[list.count++] = id
                    OP_JMP -> {
                        stackPc[sp] = x[pc]
                        stackCount[sp] = 0
                        stackCaps[sp++] = caps
                    }
                    OP_SPLIT -> {
                        stackPc[sp] = y[pc]
                        stackCount[sp] = 0
                        stackCaps[sp++] = caps
                        stackPc[sp] = x[pc]
                        stackCount[sp] = 0
                        stackCaps[sp++] = caps
                    }
                    OP_SAVE -> {
                        val next = caps.copyOf()
                        next[x[pc]] = pos
                        stackPc[sp] = pc + 1
                        stackCount[sp] = 0
                        stackCaps[sp++] = next
                    }
                    OP_ASSERT ->
                        if (assertion(x[pc], pos)) {
                            stackPc[sp] = pc + 1
                            stackCount[sp] = 0
                            stackCaps[sp++] = caps
                        }
                    OP_LOOK ->
                        if (tables[x[pc] * (n + 1) + pos] != (y[pc] == 1)) {
                            stackPc[sp] = pc + 1
                            stackCount[sp] = 0
                            stackCaps[sp++] = caps
                        }
                    else -> {
                        val info = p.counts[pc]!!
                        val canExit = count >= info.min
                        val more = info.unbounded || count < info.width - 1
                        if (!canExit) {
                            list.dense[list.count++] = id
                        } else if (!more) {
                            stackPc[sp] = pc + 1
                            stackCount[sp] = 0
                            stackCaps[sp++] = caps
                        } else {
                            if (info.lazy) {
                                // Popped after the exit's threads; the id is stored as -id - 1.
                                stackPc[sp] = pc
                                stackCount[sp] = -id - 1
                                stackCaps[sp++] = caps
                            } else {
                                list.dense[list.count++] = id
                            }
                            stackPc[sp] = pc + 1
                            stackCount[sp] = 0
                            stackCaps[sp++] = caps
                        }
                    }
                }
            }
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
        const val OP_SAVE = 7

        /** Most states a run holds; a pattern with more is refused. */
        const val MAX_STATES = 1L shl 20
    }
}
