package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #387: what [exceedsJsonDepth] counts. */
class JsonDepthGuardLogicTest {

    @Test
    fun exceedsJsonDepthCountsOpenArraysAndObjectsOutsideStrings() {
        assertFalse(exceedsJsonDepth("[".repeat(64) + "]".repeat(64)))
        assertFalse(exceedsJsonDepth("[".repeat(64)))
        assertTrue(exceedsJsonDepth("[".repeat(65) + "]".repeat(65)))
        assertTrue(exceedsJsonDepth("[".repeat(65)))
        assertFalse(exceedsJsonDepth("{\"a\":".repeat(64) + "1" + "}".repeat(64)))
        assertTrue(exceedsJsonDepth("{\"a\":".repeat(65) + "1" + "}".repeat(65)))
        assertFalse(exceedsJsonDepth("{\"a\":[".repeat(32)))
        assertTrue(exceedsJsonDepth("{\"a\":[".repeat(32) + "["))
        assertTrue(exceedsJsonDepth("[".repeat(50_000)))
        assertFalse(
            exceedsJsonDepth("[" + List(1_000) { "[]" }.joinToString(",") + "]", 2),
            "siblings do not add up",
        )

        assertFalse(exceedsJsonDepth("[\"" + "[".repeat(100) + "\"]"), "brackets inside a string")
        assertFalse(
            exceedsJsonDepth("[\"\\\"" + "[".repeat(100) + "\"]"),
            "an escaped quote does not end the string",
        )
        assertTrue(
            exceedsJsonDepth("[\"\\\\\"," + "[".repeat(100)),
            "an escaped backslash does not escape the quote after it",
        )

        assertFalse(exceedsJsonDepth("1", 0))
        assertTrue(exceedsJsonDepth("[]", 0))
        assertFalse(exceedsJsonDepth(""))
        assertTrue(
            exceedsJsonDepth("]".repeat(10) + "[".repeat(65)),
            "surplus closers give no credit",
        )

        // The cases of the A2A scan's own test (A2aLimitsTest), which this function replaces on the
        // server.
        assertFalse(exceedsJsonDepth("[".repeat(32) + "]".repeat(32), 32))
        assertTrue(exceedsJsonDepth("[".repeat(33) + "]".repeat(33), 32))
        assertFalse(exceedsJsonDepth("""{"a":"[[[[{{{{"}""", 1))
        assertFalse(exceedsJsonDepth("""{"a":"\"[[[[","b":1}""", 1))
        assertTrue(exceedsJsonDepth("""{"a":{"b":1}}""", 1))
    }
}
