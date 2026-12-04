package dev.fediim.anysdui.runtime

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.scaledAlpha
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The integer alpha rule of the modifier model gives what Compose's `Color.copy` gave before #920.
 */
class ColorAlphaParityTest {

    private val factors =
        listOf(
            0f,
            1f,
            0.5f,
            0.08f,
            0.35f,
            1f / 3f,
            0.999f,
            1.001f,
            2f,
            -0.5f,
            -0f,
            // Factors where dividing after the multiplication rounds to another byte (alpha 250,
            // 125, 225).
            0.01f,
            0.018f,
            0.02f,
            0.036f,
            Float.MIN_VALUE,
            Float.MAX_VALUE,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
            Float.NaN,
        )

    private fun compose(argb: Int, factor: Float): Int =
        Color(argb).let { it.copy(alpha = it.alpha * factor) }.toArgb()

    @Test
    fun everyAlphaAndFactorGivesComposesAlpha() {
        for (alpha in 0..255) for (factor in factors) {
            val argb = (alpha shl 24) or 0x336699
            assertEquals(
                compose(argb, factor),
                scaledAlpha(argb, factor),
                "alpha $alpha, factor $factor",
            )
        }
    }

    @Test
    fun redGreenAndBlueAreKept() {
        for (channel in 0..255) for (shift in listOf(16, 8, 0)) for (factor in
            listOf(0.5f, 2f, Float.NaN)) {
            val argb = (0x80 shl 24) or (channel shl shift)
            val scaled = scaledAlpha(argb, factor)
            assertEquals(
                argb and 0x00FFFFFF,
                scaled and 0x00FFFFFF,
                "channel $channel at $shift, factor $factor",
            )
            assertEquals(
                compose(argb, factor),
                scaled,
                "channel $channel at $shift, factor $factor",
            )
        }
    }

    @Test
    fun theLiteralReadsAsAComposeColour() {
        for (argb in listOf(0, -1, 0x80FF0000.toInt(), 0x11223344)) assertEquals(
            Color(argb),
            ColorSpec.Literal(argb).color,
        )
    }
}
