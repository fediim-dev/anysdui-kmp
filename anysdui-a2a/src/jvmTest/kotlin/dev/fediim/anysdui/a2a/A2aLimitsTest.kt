package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.echoed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class A2aLimitsTest {

    @Test
    fun depthBoundCountsNestingOutsideStringsOnly() {
        assertFalse(jsonDepthExceeds("[".repeat(32) + "]".repeat(32), 32))
        assertTrue(jsonDepthExceeds("[".repeat(33) + "]".repeat(33), 32))
        assertFalse(jsonDepthExceeds("""{"a":"[[[[{{{{"}""", 1))
        assertFalse(jsonDepthExceeds("""{"a":"\"[[[[","b":1}""", 1))
        assertTrue(jsonDepthExceeds("""{"a":{"b":1}}""", 1))
    }

    @Test
    fun rateWindowCapsMessagesAndBytesPerSecond() {
        val clock = TestTimeSource()
        val messages = RateWindow(maxMessages = 100, maxBytes = Int.MAX_VALUE, clock = clock)
        repeat(100) { assertTrue(messages.admit(1), "message ${it + 1}") }
        assertFalse(messages.admit(1), "message 101")
        clock += 1.seconds
        assertTrue(messages.admit(1), "a new window")

        val bytes = RateWindow(maxMessages = 100, maxBytes = 10, clock = TestTimeSource())
        assertTrue(bytes.admit(10))
        assertFalse(bytes.admit(1))
    }

    @Test
    fun echoedReplacesControlFormatAndSeparatorCharactersAndCaps() {
        assertEquals("\uFFFDevil\uFFFDx\uFFFDy\uFFFDz", echoed("\u202eevil\u2028x\u2029y\u0000z"))
        assertEquals(65, echoed("a".repeat(100))!!.length)
    }

    @Test
    fun echoedRedactedFindsASecretSplitByALoneSurrogate() {
        // A JSON string escape can deliver a lone surrogate; the filter drops it before the secret
        // match.
        val secret = "not-real-1"
        for (half in listOf(Char(0xD800), Char(0xDC41))) {
            val echo = echoedRedacted("bad token not-r${half}eal-1 here", listOf(secret))
            assertTrue("[redacted]" in echo.orEmpty(), echo)
            assertFalse(secret in echo.orEmpty(), echo)
        }
    }

    @Test
    fun headersMustBeTokensWithoutCrOrLf() {
        requireValidHeader("X-A2A-Extensions", "https://a2ui.org/a2a-extension/a2ui/v1.0")
        for ((name, value) in
            listOf("X A" to "v", "" to "v", "X\nA" to "v", "X-A" to "a\r\nb", "X-A" to "a\nb")) {
            val error =
                assertFailsWith<A2aException>("$name=$value") { requireValidHeader(name, value) }
            assertEquals(A2aErrorKind.INVALID_HEADER, error.error.kind)
        }
    }
}
