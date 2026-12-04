package dev.fediim.anysdui.runtime

import kotlin.test.Test
import kotlin.test.assertEquals

/** #423: [diagnosticText] applies the `echoedId` rule at its own bound of 512 characters. */
class DiagnosticTextTest {

    @Test
    fun testATagPairAndALoneSurrogateAreReplaced() {
        assertEquals("a\uFFFDb", diagnosticText("a\uDB40\uDC41b"))
        assertEquals("a\uFFFDb", diagnosticText("a\uDC00b"))
        assertEquals("a\uFFFDb\uFFFD", diagnosticText("a\nb\u2028"))
    }

    @Test
    fun testACutAtFiveHundredAndTwelveThroughAPairDropsTheHighHalf() {
        assertEquals(
            "a".repeat(511) + "\u2026",
            diagnosticText("a".repeat(511) + "\uD83D\uDE00tail"),
        )
        assertEquals(
            "a".repeat(510) + "\uD83D\uDE00\u2026",
            diagnosticText("a".repeat(510) + "\uD83D\uDE00tail"),
        )
    }
}
