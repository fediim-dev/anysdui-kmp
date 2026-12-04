package dev.fediim.anysdui.runtime

import androidx.compose.ui.graphics.Color
import dev.fediim.anysdui.validation.BrushSpec
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.SduiDecodeException
import dev.fediim.anysdui.validation.ShapeSpec
import dev.fediim.anysdui.validation.decodeBorderSpec
import dev.fediim.anysdui.validation.decodeModifierOps
import dev.fediim.anysdui.validation.decodeTextStyleSpec
import dev.fediim.anysdui.validation.decodeThemeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class ModifierOpsRuntimeTest {

    @Test
    fun testDecodeBorder() {
        val json = buildJsonObject {
            put("type", "border")
            put("width", 2.0)
            putJsonObject("color") {
                put("type", "color")
                put("value", "#FF0000")
            }
            putJsonObject("shape") {
                put("type", "roundedCorner")
                put("all", 8.0)
            }
        }
        val ops = decodeModifierOps(json).getOrThrow()
        assertEquals(1, ops.size)
        val op = assertIs<ModifierOp.Border>(ops.first())
        assertEquals(2f, op.width)
        val color = assertIs<ColorSpec.Literal>(op.color)
        assertEquals(Color(0xFFFF0000.toInt()), color.color)
        val shape = assertIs<ShapeSpec.RoundedCorner>(op.shape)
        assertEquals(8f, shape.all)
    }

    @Test
    fun testDecodeBorderSpec() {
        val jsonColor = buildJsonObject {
            put("width", 1.5)
            putJsonObject("color") {
                put("type", "color")
                put("value", "#00FF00")
            }
        }
        val spec = decodeBorderSpec(jsonColor)
        assertEquals(1.5f, spec.width)
        val color = assertIs<ColorSpec.Literal>(spec.color)
        assertEquals(Color(0xFF00FF00.toInt()), color.color)
        assertEquals(null, spec.brush)

        val jsonBrush = buildJsonObject {
            put("width", 2.0)
            putJsonObject("brush") {
                put("type", "linearGradient")
                putJsonArray("colors") {
                    add(
                        buildJsonObject {
                            put("type", "color")
                            put("value", "#FF0000")
                        }
                    )
                    add(
                        buildJsonObject {
                            put("type", "color")
                            put("value", "#0000FF")
                        }
                    )
                }
            }
        }
        val specBrush = decodeBorderSpec(jsonBrush)
        assertEquals(2.0f, specBrush.width)
        assertIs<BrushSpec.LinearGradient>(specBrush.brush)
        assertEquals(null, specBrush.color)

        // Missing width throws
        kotlin.test.assertFailsWith<SduiDecodeException> {
            decodeBorderSpec(buildJsonObject { put("color", "#FF0000") })
        }
    }

    @Test
    fun testDecodeTextStyleSpec() {
        val json = buildJsonObject {
            put("base", "titleLarge")
            put("fontSize", 20.0)
            put("fontWeight", 700)
            put("lineHeight", 28.0)
            put("letterSpacing", 0.5)
            put("fontFamily", "sans-serif")
            put("textAlign", "center")
            put("textDecoration", "underline")
            putJsonObject("color") {
                put("type", "color")
                put("value", "#112233")
            }
        }
        val spec = decodeTextStyleSpec(json)
        assertEquals("titleLarge", spec.base)
        assertEquals(20f, spec.fontSize)
        assertEquals(700, spec.fontWeight)
        assertEquals(28f, spec.lineHeight)
        assertEquals(0.5f, spec.letterSpacing)
        assertEquals("sans-serif", spec.fontFamily)
        assertEquals("center", spec.textAlign)
        assertEquals("underline", spec.textDecoration)
        val color = assertIs<ColorSpec.Literal>(spec.color)
        assertEquals(Color(0xFF112233.toInt()), color.color)

        // Empty object gives spec with null fields
        val emptySpec = decodeTextStyleSpec(buildJsonObject {})
        assertEquals(null, emptySpec.base)
        assertEquals(null, emptySpec.fontSize)

        // Missing property on node returns null
        val emptyNode = ComponentNode("test-id", "test-type", buildJsonObject {})
        assertEquals(null, decodeTextStyleSpec(emptyNode, "style"))
    }

    /**
     * #1067: a weight outside what Compose's FontWeight takes is skipped by the renderer, never
     * constructed.
     */
    @Test
    fun aFontWeightOutsideComposesRangeIsNoFontWeight() {
        for (weight in listOf(0, -1, 1001, 5000, Int.MAX_VALUE, Int.MIN_VALUE)) assertEquals(
            null,
            fontWeightOrNull(weight),
            "$weight",
        )
        for (weight in listOf(1, 400, 1000)) assertEquals(
            androidx.compose.ui.text.font.FontWeight(weight),
            fontWeightOrNull(weight),
        )
    }

    /**
     * #1067: a theme's typography token goes through the same guard; before, a weight of 5000 threw
     * in the resolve.
     */
    @Test
    fun aThemeFontWeightOutsideComposesRangeIsSkipped() {
        val theme =
            decodeThemeSpec(
                    kotlinx.serialization.json.Json.parseToJsonElement(
                        """{"schemaVersion":"1.0.0","typography":{"big":{"fontWeight":5000,"fontSize":12},"ok":{"fontWeight":700}}}"""
                    ) as kotlinx.serialization.json.JsonObject
                )
                .getOrThrow()
        assertEquals(null, theme.resolveTypography("big")?.fontWeight)
        assertEquals(12f, theme.resolveTypography("big")?.fontSize?.value)
        assertEquals(
            androidx.compose.ui.text.font.FontWeight(700),
            theme.resolveTypography("ok")?.fontWeight,
        )
    }

    /**
     * #1067: a negative line height, which the theme validator refuses and Compose throws on, is
     * left out by the resolve.
     */
    @Test
    fun aNegativeThemeLineHeightIsSkipped() {
        val theme =
            decodeThemeSpec(
                    kotlinx.serialization.json.Json.parseToJsonElement(
                        """{"schemaVersion":"1.0.0","typography":{"bad":{"lineHeight":-4,"fontSize":12},"ok":{"lineHeight":0}}}"""
                    ) as kotlinx.serialization.json.JsonObject
                )
                .getOrThrow()
        assertEquals(
            androidx.compose.ui.unit.TextUnit.Unspecified,
            theme.resolveTypography("bad")?.lineHeight,
        )
        assertEquals(12f, theme.resolveTypography("bad")?.fontSize?.value)
        assertEquals(0f, theme.resolveTypography("ok")?.lineHeight?.value)
    }

    /**
     * #1067: the same truncation from the 32-bit float as `decodeTextStyleSpec`; parsed at run time
     * for Kotlin/JS.
     */
    @Test
    fun aFractionalFontWeightDecodesAsInATextStyle() {
        fun weight(text: String) =
            decodeFontWeight(kotlinx.serialization.json.Json.parseToJsonElement(text))
        assertEquals(androidx.compose.ui.text.font.FontWeight(400), weight("399.99999999"))
        assertEquals(androidx.compose.ui.text.font.FontWeight(400), weight("400.5"))
        kotlin.test.assertFailsWith<SduiDecodeException> { weight("1e39") }
        kotlin.test.assertFailsWith<SduiDecodeException> { weight("99.5") }
    }

    @Test
    fun testDecodeFontWeight() {
        val w400 = kotlinx.serialization.json.JsonPrimitive(400)
        assertEquals(androidx.compose.ui.text.font.FontWeight.W400, decodeFontWeight(w400))

        val w700 = kotlinx.serialization.json.JsonPrimitive(700)
        assertEquals(androidx.compose.ui.text.font.FontWeight.W700, decodeFontWeight(w700))

        // Out of range (100..900) throws
        kotlin.test.assertFailsWith<SduiDecodeException> {
            decodeFontWeight(kotlinx.serialization.json.JsonPrimitive(50))
        }
        kotlin.test.assertFailsWith<SduiDecodeException> {
            decodeFontWeight(kotlinx.serialization.json.JsonPrimitive(1000))
        }

        // Null returns null
        assertEquals(null, decodeFontWeight(null))
    }

    @Test
    fun testEightDigitHexIsReadAlphaFirst() {
        // 50% red: alpha 0x80, red 0xFF. Alpha last would make this fully transparent.
        assertEquals(Color(0x80FF0000.toInt()), parseHexColorOrNull("#80FF0000"))
        assertEquals(Color(0x11223344), parseHexColorOrNull("#11223344"))
    }
}
