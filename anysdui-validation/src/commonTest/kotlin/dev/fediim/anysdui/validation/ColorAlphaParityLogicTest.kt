package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The integer alpha rule of the modifier model gives what Compose's `Color.copy` gave before #920.
 */
class ColorAlphaParityLogicTest {

    @Test
    fun theDecoderAppliesTheRule() {
        for (factor in listOf(0.08, 0.35, 1.5)) {
            val spec =
                decodeColorSpec(
                    buildJsonObject {
                        put("value", "#80FF0000")
                        put("alpha", factor)
                    }
                )
            assertEquals(
                scaledAlpha(0x80FF0000.toInt(), factor.toFloat()),
                assertIs<ColorSpec.Literal>(spec).argb,
                "factor $factor",
            )
        }
        val plain = decodeColorSpec(buildJsonObject { put("value", "#80FF0000") })
        assertEquals(0x80FF0000.toInt(), assertIs<ColorSpec.Literal>(plain).argb)
        // 0x80 is 128: half of it rounds to 64.
        val half =
            decodeColorSpec(
                buildJsonObject {
                    put("value", "#80FF0000")
                    put("alpha", 0.5)
                }
            )
        assertEquals(0x40FF0000, assertIs<ColorSpec.Literal>(half).argb)
    }
}
