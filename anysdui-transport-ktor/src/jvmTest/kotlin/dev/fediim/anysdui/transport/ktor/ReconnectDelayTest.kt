package dev.fediim.anysdui.transport.ktor

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReconnectDelayTest {
    private class Fixed(private val high: Boolean) : Random() {
        override fun nextBits(bitCount: Int): Int = if (high) -1 ushr (32 - bitCount) else 0

        override fun nextLong(until: Long): Long = if (high) until - 1 else 0
    }

    @Test
    fun lowAndHighEndsAreHalfAndFullBackoff() {
        assertEquals(500L, reconnectDelay(1000L, Fixed(high = false)))
        assertEquals(1000L, reconnectDelay(1000L, Fixed(high = true)))
        assertEquals(15000L, reconnectDelay(30000L, Fixed(high = false)))
        assertEquals(30000L, reconnectDelay(30000L, Fixed(high = true)))
    }

    @Test
    fun seededDrawsStayInBoundsAndVary() {
        val random = Random(42)
        val draws = List(1000) { reconnectDelay(1000L, random) }
        assertTrue(draws.all { it in 500L..1000L })
        assertTrue(draws.any { it != 1000L })
    }
}
