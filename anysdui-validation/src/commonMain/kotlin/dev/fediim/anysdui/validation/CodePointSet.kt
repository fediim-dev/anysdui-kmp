package dev.fediim.anysdui.validation

/**
 * An immutable set of Unicode code points, stored as sorted, disjoint, non-adjacent inclusive
 * ranges.
 *
 * [Invariant] Every operation returns a normalised set, so equal sets have equal ranges.
 */
internal class CodePointSet private constructor(private val ranges: IntArray) {

    val isEmpty: Boolean
        get() = ranges.isEmpty()

    // A bitmap of U+0000..U+007F in four ints, so an ASCII test is one shift on a 32-bit value
    // (a Long is a slow object on Kotlin/JS).
    private val ascii = IntArray(4)

    init {
        var k = 0
        while (k < ranges.size && ranges[k] < 128) {
            for (cp in ranges[k]..minOf(ranges[k + 1], 127)) {
                ascii[cp ushr 5] = ascii[cp ushr 5] or (1 shl (cp and 31))
            }
            k += 2
        }
    }

    /** Whether [cp] is in the set. */
    fun contains(cp: Int): Boolean =
        if (cp < 128) (ascii[cp ushr 5] ushr (cp and 31)) and 1 != 0 else containsSlow(cp)

    /** A binary search over the ranges. */
    private fun containsSlow(cp: Int): Boolean {
        var lo = 0
        var hi = ranges.size / 2 - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            when {
                cp < ranges[2 * mid] -> hi = mid - 1
                cp > ranges[2 * mid + 1] -> lo = mid + 1
                else -> return true
            }
        }
        return false
    }

    fun intersects(other: CodePointSet): Boolean {
        var i = 0
        var j = 0
        while (i < ranges.size && j < other.ranges.size) {
            if (ranges[i + 1] < other.ranges[j]) i += 2
            else if (other.ranges[j + 1] < ranges[i]) j += 2 else return true
        }
        return false
    }

    /** A linear merge of the two sorted range arrays: no sort, no boxing. */
    fun union(other: CodePointSet): CodePointSet {
        if (other.ranges.isEmpty()) return this
        if (ranges.isEmpty()) return other
        val a = ranges
        val b = other.ranges
        val out = IntArray(a.size + b.size)
        var n = 0
        var i = 0
        var j = 0
        while (i < a.size || j < b.size) {
            val takeA = j >= b.size || (i < a.size && a[i] <= b[j])
            val lo = if (takeA) a[i] else b[j]
            val hi = if (takeA) a[i + 1] else b[j + 1]
            if (takeA) i += 2 else j += 2
            if (n > 0 && lo <= out[n - 1] + 1) {
                if (hi > out[n - 1]) out[n - 1] = hi
            } else {
                out[n++] = lo
                out[n++] = hi
            }
        }
        return CodePointSet(out.copyOf(n))
    }

    /** Every code point from U+0000 to U+10FFFF that is not in this set. */
    fun complement(): CodePointSet {
        val out = ArrayList<Int>()
        var next = 0
        for (k in ranges.indices step 2) {
            if (ranges[k] > next) {
                out.add(next)
                out.add(ranges[k] - 1)
            }
            next = ranges[k + 1] + 1
        }
        if (next <= MAX_CODE_POINT) {
            out.add(next)
            out.add(MAX_CODE_POINT)
        }
        return CodePointSet(out.toIntArray())
    }

    companion object {
        const val MAX_CODE_POINT = 0x10FFFF

        val EMPTY = CodePointSet(IntArray(0))

        val DIGIT = of(0x30, 0x39)

        val WORD = of(intArrayOf(0x30, 0x39, 0x41, 0x5A, 0x5F, 0x5F, 0x61, 0x7A))

        /** The ECMAScript WhiteSpace and LineTerminator code points. */
        val SPACE =
            of(
                intArrayOf(
                    0x09,
                    0x0D,
                    0x20,
                    0x20,
                    0xA0,
                    0xA0,
                    0x1680,
                    0x1680,
                    0x2000,
                    0x200A,
                    0x2028,
                    0x2029,
                    0x202F,
                    0x202F,
                    0x205F,
                    0x205F,
                    0x3000,
                    0x3000,
                    0xFEFF,
                    0xFEFF,
                )
            )

        /** Everything `.` matches: all code points except U+000A, U+000D, U+2028 and U+2029. */
        val DOT = of(intArrayOf(0x0A, 0x0A, 0x0D, 0x0D, 0x2028, 0x2029)).complement()

        fun of(lo: Int, hi: Int): CodePointSet = CodePointSet(intArrayOf(lo, hi))

        /** [pairs] is `lo0, hi0, lo1, hi1, …` in any order; overlapping ranges are merged. */
        fun of(pairs: IntArray): CodePointSet {
            val n = pairs.size / 2
            if (n == 0) return EMPTY
            val packed =
                LongArray(n) { (pairs[2 * it].toLong() shl 32) or pairs[2 * it + 1].toLong() }
            packed.sort()
            val out = ArrayList<Int>()
            var lo = (packed[0] ushr 32).toInt()
            var hi = packed[0].toInt()
            for (k in 1 until n) {
                val l = (packed[k] ushr 32).toInt()
                val h = packed[k].toInt()
                if (l <= hi + 1) {
                    if (h > hi) hi = h
                } else {
                    out.add(lo)
                    out.add(hi)
                    lo = l
                    hi = h
                }
            }
            out.add(lo)
            out.add(hi)
            return CodePointSet(out.toIntArray())
        }
    }
}
