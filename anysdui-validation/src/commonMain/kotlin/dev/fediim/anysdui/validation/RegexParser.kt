package dev.fediim.anysdui.validation

/** Thrown by [RegexParser] for a pattern outside the A2UI regex dialect. */
internal class RegexSyntaxException : RuntimeException("unsupported syntax")

/**
 * Parses an A2UI regex pattern (an ECMAScript `u`-mode subset, spec "The `regex` function") into a
 * [RegexNode] tree.
 *
 * [Invariant] Throws only [RegexSyntaxException]. Recursion is bounded by [MAX_GROUP_DEPTH], so no
 * pattern overflows the stack. Quantifier bounds saturate and are never expanded here.
 */
internal class RegexParser(private val p: IntArray) {
    private var i = 0
    private var depth = 0

    /** The number of capturing groups opened so far. */
    private var captures = 0

    fun parse(): RegexNode {
        val node = parseDisjunction()
        if (i < p.size) fail() // an unbalanced ')'
        return node
    }

    private fun fail(): Nothing = throw RegexSyntaxException()

    private fun peek(): Int = if (i < p.size) p[i] else -1

    private fun at(c: Char): Boolean = peek() == c.code

    private fun parseDisjunction(): RegexNode {
        val branches = ArrayList<RegexNode>()
        branches.add(parseAlternative())
        while (at('|')) {
            i++
            branches.add(parseAlternative())
        }
        return if (branches.size == 1) branches[0] else AltNode(branches)
    }

    private fun parseAlternative(): RegexNode {
        val items = ArrayList<RegexNode>()
        while (i < p.size && !at('|') && !at(')')) items.add(parseTerm())
        return if (items.size == 1) items[0] else SeqNode(items)
    }

    private fun parseTerm(): RegexNode {
        val c = p[i]
        when (c) {
            '^'.code -> {
                i++
                return zeroWidth(AssertNode(AssertNode.START))
            }
            '$'.code -> {
                i++
                return zeroWidth(AssertNode(AssertNode.END))
            }
            '('.code -> return parseGroup()
            '*'.code,
            '+'.code,
            '?'.code,
            '{'.code,
            '}'.code,
            ']'.code -> fail()
        }
        val atom: RegexNode
        when (c) {
            '.'.code -> {
                i++
                atom = SetNode(CodePointSet.DOT)
            }
            '['.code -> atom = parseClass()
            '\\'.code -> {
                i++
                val escape = parseAtomEscape()
                if (escape is AssertNode) return zeroWidth(escape)
                atom = escape
            }
            else -> {
                i++
                atom = SetNode(CodePointSet.of(c, c))
            }
        }
        return parseQuantifier(atom)
    }

    /** An assertion or lookahead cannot be quantified. */
    private fun zeroWidth(node: RegexNode): RegexNode {
        if (isQuantifierStart()) fail()
        return node
    }

    private fun isQuantifierStart(): Boolean = at('*') || at('+') || at('?') || at('{')

    private fun parseGroup(): RegexNode {
        if (++depth > MAX_GROUP_DEPTH) fail()
        i++ // (
        var kind = 0 // 0 capturing, 1 non-capturing, 2 lookahead, 3 negative lookahead
        if (at('?')) {
            i++
            kind =
                when (peek()) {
                    ':'.code -> 1
                    '='.code -> 2
                    '!'.code -> 3
                    else -> fail()
                }
            i++
        }
        val captureIndex = if (kind == 0) ++captures else -1
        val body = parseDisjunction()
        if (!at(')')) fail()
        i++
        depth--
        return when (kind) {
            2,
            3 -> zeroWidth(LookNode(body, negative = kind == 3))
            else -> parseQuantifier(GroupNode(body, captureIndex))
        }
    }

    private fun parseQuantifier(atom: RegexNode): RegexNode {
        val min: Int
        val max: Int
        when (peek()) {
            '*'.code -> {
                i++
                min = 0
                max = UNBOUNDED
            }
            '+'.code -> {
                i++
                min = 1
                max = UNBOUNDED
            }
            '?'.code -> {
                i++
                min = 0
                max = 1
            }
            '{'.code -> {
                i++
                val aStart = i
                while (isDigit(peek())) i++
                val aEnd = i
                if (aEnd == aStart) fail()
                min = saturated(aStart, aEnd)
                if (at(',')) {
                    i++
                    val bStart = i
                    while (isDigit(peek())) i++
                    val bEnd = i
                    if (bEnd == bStart) {
                        max = UNBOUNDED
                    } else {
                        if (compareDigits(aStart, aEnd, bStart, bEnd) > 0) fail()
                        max = saturated(bStart, bEnd)
                    }
                } else {
                    max = min
                }
                if (!at('}')) fail()
                i++
            }
            else -> return atom
        }
        // Laziness does not change a boolean result; only the capture run reads it.
        val lazy = at('?')
        if (lazy) i++
        if (isQuantifierStart()) fail() // stacked quantifier
        return RepeatNode(atom, min, max, lazy)
    }

    private fun isDigit(c: Int): Boolean = c >= '0'.code && c <= '9'.code

    private fun saturated(start: Int, end: Int): Int {
        var v = 0L
        for (k in start until end) v = minOf(BOUND_CAP, v * 10 + (p[k] - '0'.code))
        return v.toInt()
    }

    /** Compares two digit runs as numbers of any size. */
    private fun compareDigits(aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Int {
        var a = aStart
        var b = bStart
        while (a < aEnd - 1 && p[a] == '0'.code) a++
        while (b < bEnd - 1 && p[b] == '0'.code) b++
        if (aEnd - a != bEnd - b) return (aEnd - a).compareTo(bEnd - b)
        for (k in 0 until aEnd - a) {
            if (p[a + k] != p[b + k]) return p[a + k].compareTo(p[b + k])
        }
        return 0
    }

    /** After a backslash outside a class: a class escape, an assertion or a character. */
    private fun parseAtomEscape(): RegexNode {
        if (i >= p.size) fail()
        val c = p[i]
        classEscape(c)?.let {
            i++
            return SetNode(it)
        }
        if (c == 'b'.code) {
            i++
            return AssertNode(AssertNode.WORD_BOUNDARY)
        }
        if (c == 'B'.code) {
            i++
            return AssertNode(AssertNode.NOT_WORD_BOUNDARY)
        }
        val cp = parseCharacterEscape(inClass = false)
        return SetNode(CodePointSet.of(cp, cp))
    }

    private fun classEscape(c: Int): CodePointSet? =
        when (c) {
            'd'.code -> CodePointSet.DIGIT
            'D'.code -> CodePointSet.DIGIT.complement()
            'w'.code -> CodePointSet.WORD
            'W'.code -> CodePointSet.WORD.complement()
            's'.code -> CodePointSet.SPACE
            'S'.code -> CodePointSet.SPACE.complement()
            else -> null
        }

    /** Reads the escaped character after a backslash and returns its code point. */
    private fun parseCharacterEscape(inClass: Boolean): Int {
        if (i >= p.size) fail()
        val c = p[i++]
        return when (c) {
            't'.code -> 0x09
            'n'.code -> 0x0A
            'v'.code -> 0x0B
            'f'.code -> 0x0C
            'r'.code -> 0x0D
            '0'.code -> if (isDigit(peek())) fail() else 0
            'x'.code -> hex(2)
            'u'.code -> parseUnicodeEscape()
            'b'.code -> if (inClass) 0x08 else fail()
            '-'.code -> if (inClass) c else fail()
            else -> if (c < 128 && "^$\\.*+?()[]{}|/".indexOf(c.toChar()) >= 0) c else fail()
        }
    }

    private fun hex(count: Int): Int {
        var v = 0
        for (k in 0 until count) {
            val d = hexValue(peek())
            if (d < 0) fail()
            v = v * 16 + d
            i++
        }
        return v
    }

    private fun hexValue(c: Int): Int =
        when (c) {
            in '0'.code..'9'.code -> c - '0'.code
            in 'a'.code..'f'.code -> c - 'a'.code + 10
            in 'A'.code..'F'.code -> c - 'A'.code + 10
            else -> -1
        }

    private fun parseUnicodeEscape(): Int {
        if (at('{')) {
            i++
            var v = 0L
            var digits = 0
            while (hexValue(peek()) >= 0) {
                v = minOf(v * 16 + hexValue(peek()), CodePointSet.MAX_CODE_POINT.toLong() + 1)
                digits++
                i++
            }
            if (digits == 0 || !at('}') || v > CodePointSet.MAX_CODE_POINT) fail()
            i++
            return v.toInt()
        }
        val hi = hex(4)
        // A surrogate pair of two \uHHHH escapes is one code point in u-mode.
        if (hi in 0xD800..0xDBFF && at('\\') && i + 1 < p.size && p[i + 1] == 'u'.code) {
            val save = i
            i += 2
            if (i + 4 <= p.size && (0 until 4).all { hexValue(p[i + it]) >= 0 }) {
                val lo = hex(4)
                if (lo in 0xDC00..0xDFFF) return 0x10000 + ((hi - 0xD800) shl 10) + (lo - 0xDC00)
            }
            i = save
        }
        return hi
    }

    private fun parseClass(): RegexNode {
        i++ // [
        val negated = at('^')
        if (negated) i++
        val pairs = ArrayList<Int>()
        var sets = CodePointSet.EMPTY
        while (true) {
            if (i >= p.size) fail()
            if (at(']')) break
            val startSet = classAtomSet()
            val start = if (startSet == null) lastClassCodePoint else -1
            if (at('-') && i + 1 < p.size && p[i + 1] != ']'.code) {
                i++
                val endSet = classAtomSet()
                if (startSet != null || endSet != null) fail()
                if (start > lastClassCodePoint) fail()
                pairs.add(start)
                pairs.add(lastClassCodePoint)
            } else if (startSet != null) {
                sets = sets.union(startSet)
            } else {
                pairs.add(start)
                pairs.add(start)
            }
        }
        i++ // ]
        var set = sets.union(CodePointSet.of(pairs.toIntArray()))
        if (negated) set = set.complement()
        return SetNode(set)
    }

    private var lastClassCodePoint = 0

    /** Reads one class atom: a class escape's set, or null with [lastClassCodePoint] set. */
    private fun classAtomSet(): CodePointSet? {
        if (i >= p.size) fail()
        val c = p[i]
        if (c == '\\'.code) {
            i++
            if (i >= p.size) fail()
            classEscape(p[i])?.let {
                i++
                return it
            }
            lastClassCodePoint = parseCharacterEscape(inClass = true)
            return null
        }
        i++
        lastClassCodePoint = c
        return null
    }

    companion object {
        /** Each group level costs two of the 256 pattern code points. */
        const val MAX_GROUP_DEPTH = 128
        private const val BOUND_CAP = 1L shl 30
    }
}
