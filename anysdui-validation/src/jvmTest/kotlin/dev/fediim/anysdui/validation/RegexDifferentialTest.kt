package dev.fediim.anysdui.validation

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #1575: random patterns that [SafeRegex] accepts must give the same answer as the JDK engine, an
 * independent oracle, on short ASCII values with no line terminators (where the JDK and the A2UI
 * dialect agree). Replaces the #381 timing fuzz, which measured the platform engine.
 */
class RegexDifferentialTest {

    private val atoms =
        listOf(
            "a",
            "b",
            "c",
            "x",
            "1",
            " ",
            "_",
            "[ab]",
            "[^a]",
            "[a-c]",
            "[\\w ]",
            "[^\\s]",
            ".",
            "\\d",
            "\\w",
            "\\s",
            "\\S",
            "\\W",
            "\\D",
            "\\x61",
            "[b-cd-e]",
        )
    private val anchors = listOf("^", "$", "\\b", "\\B")
    private val quantifiers =
        listOf("*", "+", "?", "{0,3}", "{2,5}", "{1,}", "{3}", "{0,1}", "*?", "+?", "??", "{2,}?")

    private fun Random.atom(depth: Int): String {
        val roll = nextDouble()
        if (depth < 3 && roll < 0.15) {
            val branches =
                List(listOf(1, 1, 2, 3).random(this)) { sequence(depth + 1, nextInt(0, 3)) }
            return (if (nextBoolean()) "(" else "(?:") + branches.joinToString("|") + ")"
        }
        if (depth < 3 && roll < 0.25) {
            return (if (nextBoolean()) "(?=" else "(?!") + sequence(depth + 1, nextInt(0, 3)) + ")"
        }
        return atoms.random(this)
    }

    private fun Random.sequence(depth: Int, length: Int): String = buildString {
        repeat(length) {
            if (nextDouble() < 0.12) {
                append(anchors.random(this@sequence))
            } else {
                val atom = atom(depth)
                append(atom)
                // A lookahead is not quantified in the dialect.
                if (!atom.startsWith("(?=") && !atom.startsWith("(?!") && nextDouble() < 0.45) {
                    append(quantifiers.random(this@sequence))
                }
            }
        }
    }

    private fun Random.pattern(): String = buildString {
        if (nextDouble() < 0.3) append('^')
        append(sequence(0, nextInt(1, 6)))
        if (nextDouble() < 0.3) append('$')
    }

    private val units = listOf("a", "b", "ab", "a ", "1", " ", "abc", "x", "_", "c", "b1")

    private fun Random.value(): String = buildString {
        repeat(nextInt(0, 9)) { append(units.random(this@value)) }
    }
        .take(16)

    @Test
    fun testAcceptedPatternsAgreeWithTheJdkEngine() {
        val random = Random(1575)
        var compared = 0
        var attempts = 0
        while (compared < 1500 && attempts < 200_000) {
            attempts++
            val pattern = random.pattern()
            if (pattern.length > 24) continue
            val verdict = SafeRegex.compile(pattern) as? SafeRegex.Verdict.Accepted ?: continue
            val oracle = Regex(pattern)
            verdict.regex.containsMatchIn("a")
            assertTrue(verdict.regex.instructionCount <= verdict.regex.weight, pattern)
            val value0 = random.value()
            val first = IntArray(1)
            val second = IntArray(1)
            verdict.regex.containsMatchIn(value0, SafeRegex.MAX_STEPS, first)
            verdict.regex.containsMatchIn(value0, SafeRegex.MAX_STEPS, second)
            assertTrue(second[0] <= verdict.regex.stepBound(value0), "steps of '$pattern'")
            assertTrue(first[0] - second[0] <= verdict.regex.buildVisits, "build of '$pattern'")
            repeat(12) {
                val value = random.value()
                assertEquals(
                    oracle.containsMatchIn(value),
                    verdict.regex.containsMatchIn(value),
                    "pattern '$pattern' on '$value'",
                )
            }
            compared++
        }
        assertTrue(compared >= 1500, "only $compared patterns were accepted in $attempts attempts")
    }
}
