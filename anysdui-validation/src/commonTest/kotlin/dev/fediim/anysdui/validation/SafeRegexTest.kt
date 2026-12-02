package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

// Built at run time: an astral or lone-surrogate literal in a test source changes how the JS test
// bundle encodes other tests' surrogates (their echoed text turns into "?").
private fun chars(vararg codePoints: Int): String = codePoints.map { it.toChar() }.joinToString("")

private val SMILE = charArrayOf(0xD83D.toChar(), 0xDE00.toChar()).concatToString()
private val GRIN = charArrayOf(0xD83D.toChar(), 0xDE01.toChar()).concatToString()

/**
 * A2UI v1.0 `a2ui_protocol.md` "The `regex` function": the dialect, the safety check and the
 * engine, asserted on exact results and tokens.
 */
class SafeRegexTest {

    private fun accepted(pattern: String): A2uiRegex {
        val verdict = SafeRegex.compile(pattern)
        assertIs<SafeRegex.Verdict.Accepted>(verdict, "Expected '$pattern' to be accepted")
        return verdict.regex
    }

    private fun matches(pattern: String, value: String): Boolean =
        accepted(pattern).containsMatchIn(value)

    private fun rejection(pattern: String): RegexRejection {
        val verdict = SafeRegex.compile(pattern)
        assertIs<SafeRegex.Verdict.Rejected>(verdict, "Expected '$pattern' to be rejected")
        return verdict.rejection
    }

    private fun assertRejected(expected: RegexRejection, pattern: String) =
        assertEquals(expected, rejection(pattern), "Rejection of '$pattern'")

    // Spec "regex dialect" item 1: matching semantics.
    @Test
    fun testDollarDoesNotMatchBeforeTrailingNewline() {
        assertFalse(matches("^abc$", "abc\n"))
        assertTrue(matches("^abc$", "abc"))
    }

    @Test
    fun testClassEscapesAreAsciiOnly() {
        assertFalse(matches("^\\d+$", chars(0x661, 0x662)))
        assertTrue(matches("^\\d+$", "0129"))
        assertFalse(matches("^\\w+$", "caf" + chars(0xE9)))
        assertTrue(matches("^\\w+$", "Az_09"))
        assertFalse(matches("\\b", chars(0xE9)))
        assertTrue(matches("\\bab\\b", "x ab y"))
        assertFalse(matches("\\Bab", "x ab"))
        assertTrue(matches("\\Bb", "ab"))
    }

    @Test
    fun testDotExcludesTheFourLineTerminators() {
        for (terminator in listOf("\n", "\r", chars(0x2028), chars(0x2029))) {
            assertFalse(matches("^a.b$", "a${terminator}b"), "U+${terminator[0].code}")
        }
        assertTrue(matches("^a.b$", "a\u000Bb"))
    }

    @Test
    fun testMatchingIsCaseSensitiveWithSearchSemantics() {
        assertFalse(matches("^abc$", "ABC"))
        assertTrue(matches("abc", "xxabcxx"))
        assertFalse(matches("abc", "xxabxcx"))
    }

    @Test
    fun testAstralCodePointsAreOneCharacter() {
        assertTrue(matches("^.$", SMILE))
        assertTrue(matches("^\\u{1F600}+$", (SMILE + SMILE)))
        assertTrue(matches("^\\uD83D\\uDE00$", SMILE))
        assertFalse(matches("^\\u{1F600}$", 0xD83D.toChar().toString()))
    }

    @Test
    fun testWhitespaceTable() {
        val members =
            listOf(
                0x09,
                0x0A,
                0x0B,
                0x0C,
                0x0D,
                0x20,
                0xA0,
                0x1680,
                0x2000,
                0x2005,
                0x200A,
                0x2028,
                0x2029,
                0x202F,
                0x205F,
                0x3000,
                0xFEFF,
            )
        for (cp in members) assertTrue(matches("^\\s$", cp.toChar().toString()), "U+$cp")
        for (cp in listOf(0x08, 0x0E, 0x21, 0x85, 0x180E, 0x200B, 0x2010, 0x2027, 0x2030, 0xFFFE)) {
            assertFalse(matches("^\\s$", cp.toChar().toString()), "U+$cp")
            assertTrue(matches("^\\S$", cp.toChar().toString()), "U+$cp")
        }
    }

    @Test
    fun testControlAndHexEscapes() {
        assertTrue(matches("^\\v$", "\u000B"))
        assertTrue(matches("^\\t\\n\\f\\r$", "\t\n\u000C\r"))
        assertTrue(matches("^\\0$", "\u0000"))
        assertTrue(matches("^\\x41$", "A"))
        assertTrue(matches("^\\u0041$", "A"))
        assertTrue(matches("^[\\b]$", "\u0008"))
        assertTrue(matches("^[a\\-z]+$", "a-z"))
        assertFalse(matches("[]", "abc"))
        assertTrue(matches("^[^]$", "\n"))
        assertTrue(matches("^[^]$", SMILE))
        assertTrue(matches("^\\/\\.$", "/."))
    }

    @Test
    fun testLazyQuantifierMatchesLikeGreedy() {
        assertTrue(matches("^a+?$", "aaa"))
        assertFalse(matches("^a+?$", "aab"))
        assertTrue(matches("^a??b", "ab"))
    }

    // Counted repeats, clamps and the Count instruction.
    @Test
    fun testCountedRepeatBounds() {
        val expected = listOf(false, false, true, true, true, false)
        for (length in 1..6) {
            assertEquals(expected[length - 1], matches("^[ab]{3,5}$", "ababab".take(length)))
        }
        assertFalse(matches("^[ab]{3,5}$", ""))
        assertFalse(matches("^.{8,}$", "a".repeat(7)))
        assertTrue(matches("^.{8,}$", "a".repeat(8)))
        assertTrue(matches("^.{8,}$", "a".repeat(100)))
    }

    @Test
    fun testCountClearsOnANonMember() {
        assertFalse(matches("^a{3}$", "aaba"))
        assertFalse(matches("^[ab]{4}$", "abxa"))
        assertTrue(matches("a{3}b", "aabaaab"))
        assertFalse(matches("a{3}b", "aabaab"))
    }

    @Test
    fun testLargeExactCounts() {
        assertTrue(matches("^a{1000}$", "a".repeat(1000)))
        assertFalse(matches("^a{1000}$", "a".repeat(999)))
        assertFalse(matches("^a{1000}$", "a".repeat(1001)))
        assertTrue(matches("^(?:abc){400}$", "abc".repeat(400)))
        assertFalse(matches("^(?:abc){400}$", "abc".repeat(399)))
        assertTrue(matches("^(?:a?){3}$", ""))
        assertTrue(matches("^(?:a?){3}$", "aaa"))
        assertFalse(matches("^(?:a?){3}$", "aaaa"))
    }

    @Test
    fun testHugeBoundsAreAcceptedNeverMatchAndCompileFast() {
        for (pattern in listOf("a{99999999999}", "(?:ab){99999999999}", "a{5000}", "a{4097,}")) {
            assertFalse(accepted(pattern).containsMatchIn("ab".repeat(2048)), pattern)
        }
        val compile = measureTime { accepted("a{99999999999}") }
        assertTrue(compile < 50.milliseconds, "compile took $compile")
        assertTrue(matches("a{4096}", "a".repeat(4096)))
    }

    @Test
    fun testLookaheads() {
        assertTrue(matches("^(?=a)", "ab"))
        assertFalse(matches("^(?=a)", "ba"))
        assertFalse(matches("^(?!a)", "ab"))
        assertTrue(matches("^(?!a)", "ba"))
        assertTrue(matches("^(?=(?!b)a)", "a"))
        assertFalse(matches("^(?=(?!b)a)", "b"))
        assertTrue(matches("a(?=\\b)", "a"))
        assertFalse(matches("a(?=\\b)", "ab"))
        assertTrue(matches("a(?=$)", "ba"))
        assertFalse(matches("a(?=$)", "ab"))
        assertTrue(matches("^(?=.*\\d).{8,}$", "secret42"))
        assertFalse(matches("^(?=.*\\d).{8,}$", "secretxx"))
        assertTrue(matches("(?=)", ""))
        assertTrue(matches("(?=[ab]*c)", "a".repeat(4095) + "c"))
        assertFalse(matches("(?=[ab]*c)", "a".repeat(4096)))
    }

    // Spec "regex dialect" item 3: constructs that are not allowed.
    @Test
    fun testUnsupportedSyntax() {
        val patterns =
            listOf(
                "(a)\\1",
                "\\1",
                "(?<n>a)\\k<n>",
                "(?<=a)b",
                "(?<!a)b",
                "(?<n>a)",
                "(?i)a",
                "(?",
                "(?x)",
                "\\p{L}",
                "\\P{L}",
                "\\cA",
                "\\01",
                "\\a",
                "\\-",
                "a{",
                "a{,3}",
                "{",
                "}",
                "]",
                "a)",
                "(a",
                "a**",
                "a+*",
                "a{2}{3}",
                "*a",
                "?",
                "^*",
                "\\b+",
                "(?=a)*",
                "(?!a)+",
                "[z-a]",
                "[\\d-z]",
                "[a-\\d]",
                "[a",
                "a{3,2}",
                "a{99999999999,99999999998}",
                "\\u{110000}",
                "\\u{}",
                "\\u12",
                "\\x1",
                "\\u{1F600",
                "(".repeat(129) + ")".repeat(127),
            )
        for (pattern in patterns) assertRejected(RegexRejection.UNSUPPORTED_SYNTAX, pattern)
        accepted("(".repeat(128) + ")".repeat(128))
        accepted("a{3,3}")
        accepted("a{00003,000099}")
    }

    @Test
    fun testPatternLengthIsCountedInCodePoints() {
        assertRejected(RegexRejection.PATTERN_TOO_LONG, "a".repeat(257))
        accepted("a".repeat(256))
        assertRejected(RegexRejection.PATTERN_TOO_LONG, SMILE.repeat(257))
        accepted(SMILE.repeat(256))
        assertTrue(matches(SMILE.repeat(256), SMILE.repeat(256)))
        assertRejected(RegexRejection.PATTERN_TOO_LONG, "a".repeat(100_000))
    }

    @Test
    fun testNestedQuantifier() {
        assertRejected(RegexRejection.NESTED_QUANTIFIER, "(a+)+$")
        assertRejected(RegexRejection.NESTED_QUANTIFIER, "(a*){2,5}")
        assertRejected(RegexRejection.NESTED_QUANTIFIER, "(?:a+){2}")
        assertRejected(RegexRejection.NESTED_QUANTIFIER, "(?:x(a|b+)y)*")
        accepted("(?:ab+)?c")
        accepted("(?:a+){1}")
        accepted("(?:a+){0,1}")
        accepted("(?:a{1,1000}){1,4}")
    }

    @Test
    fun testOverlappingAlternation() {
        assertRejected(RegexRejection.OVERLAPPING_ALTERNATION, "(a|ab)*c")
        assertRejected(RegexRejection.OVERLAPPING_ALTERNATION, "(\\d|[0-5])+")
        assertRejected(RegexRejection.OVERLAPPING_ALTERNATION, "(?:(a|ab))*")
        assertRejected(RegexRejection.OVERLAPPING_ALTERNATION, "(x|y|(?:z|x))*")
        assertRejected(RegexRejection.OVERLAPPING_ALTERNATION, "(a|ab){2,}")
        accepted("(a|b)*c")
        accepted("(a|ab)?c")
        accepted("(a|ab){1,5}c")
    }

    @Test
    fun testAdjacentOverlap() {
        assertRejected(RegexRejection.ADJACENT_OVERLAP, "\\d+\\d+")
        assertRejected(RegexRejection.ADJACENT_OVERLAP, "\\d+\\s*\\d+")
        assertRejected(RegexRejection.ADJACENT_OVERLAP, ".*.*")
        assertRejected(RegexRejection.ADJACENT_OVERLAP, "a*b*a*")
        assertRejected(RegexRejection.ADJACENT_OVERLAP, "(\\d+)(\\d+)")
        assertRejected(RegexRejection.ADJACENT_OVERLAP, "(?:\\d+)?\\d+")
        assertRejected(RegexRejection.ADJACENT_OVERLAP, "a+^\\b(?=x)a+")
        accepted("\\w+\\s+\\w+")
        accepted("^(?=.*\\d).{8,}$")
        accepted("^[a-z]+@[a-z]+\\.com$")
        accepted("a+b+a+")
        accepted("\\d+x\\d+")
        accepted("a{2,5}a{2,5}")
    }

    @Test
    fun testTheFirstHitWins() {
        // Length before syntax.
        assertRejected(RegexRejection.PATTERN_TOO_LONG, "(" + "a".repeat(300))
        // Syntax before the safety rules.
        assertRejected(RegexRejection.UNSUPPORTED_SYNTAX, "(a+)+)")
        // Rule 2 before rule 3 before rule 4.
        assertRejected(RegexRejection.NESTED_QUANTIFIER, "(a+)+(a|ab)*")
        assertRejected(RegexRejection.OVERLAPPING_ALTERNATION, "(a|ab)*\\d+\\d+")
    }

    @Test
    fun testProgramWeight() {
        // Three lookaheads of about 2,800 instructions each exceed the cap together, though the
        // forward program is a handful of instructions.
        val look = "(?=(?:[ab]?){1400})"
        assertRejected(RegexRejection.PATTERN_TOO_COMPLEX, look + look + look)
        accepted(look + look)
        assertTrue(matches(look + look, "ab"))
        assertTrue(matches("^(?:ab){1100}$", "ab".repeat(1100)))
        assertFalse(matches("^(?:ab){1100}$", "ab".repeat(1099)))
        assertFalse(matches("(?:ab){4200}", "ab".repeat(2048)))
        assertRejected(RegexRejection.PATTERN_TOO_COMPLEX, "(?:a|bc){4096}")
        assertRejected(RegexRejection.PATTERN_TOO_COMPLEX, "(?:a?){8000}b")
    }

    @Test
    fun testValueCapIsInCodePoints() {
        assertTrue(matches("^a+$", "a".repeat(4096)))
        assertFalse(matches("^a+$", "a".repeat(4097)))
        assertTrue(matches("^.+$", SMILE.repeat(4096)))
        assertFalse(matches("^.+$", SMILE.repeat(4097)))
        assertFalse(matches("a", "a".repeat(100_000)))
    }

    @Test
    fun testALoneSurrogateInTheValueIsACodePoint() {
        // Built at run time: a lone surrogate in a source literal does not survive the JS bundle.
        val lone = 0xD83D.toChar().toString()
        assertTrue(matches("^.$", lone))
        assertTrue(matches("^\\uD83D$", lone))
    }

    // Compiled size is bounded by the weight, whatever the nesting of counts and empty bodies.
    @Test
    fun testEmptyBodyRepeatsAreCheapToAcceptAndMatch() {
        val deepest = (1..31).fold("()") { inner, _ -> "($inner){8193}" }
        assertTrue(deepest.length <= 256, "${deepest.length}")
        for (pattern in listOf("(((){8193}){8193}){8193}", "(((){8000}){8000}){8000}", deepest)) {
            val elapsed = measureTime {
                assertTrue(matches(pattern, ""), pattern)
                assertTrue(matches(pattern, "abc"), pattern)
            }
            assertTrue(elapsed < 50.milliseconds, "'${pattern.take(30)}' took $elapsed")
        }
    }

    @Test
    fun testTheProgramIsNeverLargerThanTheWeight() {
        val patterns =
            listOf(
                "(((){8193}){8193}){8193}",
                "(?:(){8000}a){8000}",
                "(?:(?:){100}a?){100}b",
                "(?:ab){1100}",
                "(?:a|bc){1000}",
                "a{1000}",
                "(?:a{0,4096}){30}b",
                "(?=(?:[ab]?){1364})(?=a)(?!b)",
                "(?=(?=(?!x)y)z)a*",
                "(?:[ab]?){4095}c",
                "(?:x{0}){1000}(?:y|){10}z",
            )
        for (pattern in patterns) {
            val regex = accepted(pattern)
            assertFalse(regex.programsBuilt, "checking '$pattern' must not build its program")
            regex.containsMatchIn("ab")
            assertTrue(regex.programsBuilt)
            assertTrue(
                regex.instructionCount <= regex.weight,
                "'$pattern': ${regex.instructionCount} instructions, weight ${regex.weight}",
            )
        }
    }

    @Test
    fun testCheckingTheHeaviestPatternsIsCheap() {
        val elapsed = measureTime {
            repeat(200) {
                accepted("(?:[ab]?){4095}c")
                accepted("(?=(?:[ab]?){1364})".repeat(3) + "c")
            }
        }
        assertTrue(elapsed < 500.milliseconds, "400 checks took $elapsed")
    }

    // Ingress analysis is not charged to a bucket, so the worst 256-code-point patterns must be
    // cheap: about 3,000 of them (a frame's worth of checks) analyse well within a frame.
    @Test
    fun testTheWorstCaseAnalysesAreCheap() {
        val classes = (0 until 85).joinToString("") { "[" + (0x100 + it).toChar() + "]" }
        val alternation = (0 until 127).joinToString("|") { (0x100 + it).toChar().toString() }
        val sequence = (0 until 128).joinToString("") { (0x100 + it).toChar().toString() }
        val patterns = listOf(classes, alternation, sequence)
        for (pattern in patterns) accepted(pattern)
        val elapsed = measureTime {
            repeat(1000) { for (pattern in patterns) SafeRegex.compile(pattern) }
        }
        // Measured 0.17 s on the JVM, 0.14 s on Wasm and 0.48 s on JS (Chrome).
        assertTrue(elapsed < 1000.milliseconds, "3,000 analyses took $elapsed")
    }
}
