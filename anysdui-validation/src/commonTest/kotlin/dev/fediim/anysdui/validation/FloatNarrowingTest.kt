package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1036: a number outside the 32-bit float range, or one that rounds differently as a float, is
 * treated the same on every target. On Kotlin/JS a Float is a JS number and `Double.toFloat()` does
 * not narrow, so every input here is parsed from text at run time and the class must run on
 * `jsBrowserTest`, not only compile there.
 */
class FloatNarrowingTest {

    private val validator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:float:1.0.0",
              "components": {
                "Cell": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Cell" },
                    "textStyle": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/TextStyleOverride" },
                    "dimen": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/DimenRef" },
                    "elevation": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ElevationRef" },
                    "shape": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ShapeRef" },
                    "brush": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/BrushRef" },
                    "color": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ColorRef" },
                    "modifier": { "${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ModifierOps" }
                  },
                  "required": ["component"]
                }
              }
            }
            """
                .trimIndent()
        )

    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

    private fun strictAccepts(prop: String, value: String): Boolean {
        val node = buildJsonObject {
            put("id", "root")
            put("component", "Cell")
            put(
                prop,
                if (prop == "modifier") buildJsonArray { add(obj(value)) }
                else Json.parseToJsonElement(value),
            )
        }
        return validator
            .validateTree(listOf(node), "s", ValidationMode.STRICT, validator.catalogId)
            .isValid
    }

    private fun themeAccepts(theme: String): Boolean = validateThemeSpec(obj(theme), "s").isEmpty()

    @Test
    fun aFractionalFontWeightIsTruncatedFromThe32BitFloat() {
        val expected =
            listOf(
                // These three round up as a 32-bit float; un-narrowed, Kotlin/JS gave 0, 399 and
                // 16777217.
                "0.99999999" to 1,
                "399.99999999" to 400,
                "16777217.0" to 16777216,
                "700" to 700,
                "4e2" to 400,
                "400.5" to 400,
                "1e39" to Int.MAX_VALUE,
                "1e-50" to 0,
            )
        for ((text, weight) in expected) {
            assertEquals(
                weight,
                decodeTextStyleSpec(obj("""{"fontWeight":$text}""")).fontWeight,
                "fontWeight $text",
            )
        }
    }

    /**
     * #1067: STRICT refuses a number that is not finite as a 32-bit float wherever it becomes one,
     * and a number that is zero as a 32-bit float where the value must be above zero. A check that
     * depended on the target would turn that target red.
     */
    @Test
    fun strictJudgesAnOutOfFloatRangeNumberTheSameOnEveryTarget() {
        // Property, value with N for the number, accepted for 1e39, accepted for 1e-50.
        val tree =
            listOf(
                Verdict("modifier", """{"type":"padding","all":N}""", false, true),
                Verdict("modifier", """{"type":"padding","horizontal":N}""", false, true),
                Verdict("modifier", """{"type":"padding","top":N}""", false, true),
                Verdict("modifier", """{"type":"size","height":N}""", false, true),
                Verdict("modifier", """{"type":"fillMaxWidth","fraction":N}""", false, true),
                Verdict("modifier", """{"type":"size","width":N}""", false, true),
                Verdict("modifier", """{"type":"sizeIn","minWidth":N}""", false, true),
                Verdict("modifier", """{"type":"aspectRatio","ratio":N}""", false, false),
                Verdict("modifier", """{"type":"offset","x":N}""", false, true),
                Verdict("modifier", """{"type":"rotate","degrees":N}""", false, true),
                Verdict("modifier", """{"type":"scale","scaleX":N}""", false, true),
                Verdict("modifier", """{"type":"graphicsLayer","rotationZ":N}""", false, true),
                Verdict("modifier", """{"type":"zIndex","z":N}""", false, true),
                Verdict("modifier", """{"type":"alpha","alpha":N}""", false, true),
                Verdict("modifier", """{"type":"weight","weight":N}""", false, false),
                Verdict("modifier", """{"type":"border","width":N,"color":COLOR}""", false, true),
                Verdict("modifier", """{"type":"shadow","elevation":N}""", false, true),
                Verdict(
                    "modifier",
                    """{"type":"clip","shape":{"type":"roundedCorner","all":N}}""",
                    false,
                    true,
                ),
                Verdict(
                    "modifier",
                    """{"type":"background","color":{"type":"color","value":"#FF0000","alpha":N}}""",
                    false,
                    true,
                ),
                Verdict(
                    "modifier",
                    """{"type":"background","brush":{"type":"linearGradient",GRADIENT,"stops":[0,N]}}""",
                    false,
                    true,
                ),
                Verdict(
                    "modifier",
                    """{"type":"background","brush":{"type":"linearGradient",GRADIENT,"startX":N}}""",
                    false,
                    true,
                ),
                Verdict(
                    "modifier",
                    """{"type":"background","brush":{"type":"radialGradient",GRADIENT,"radius":N}}""",
                    false,
                    true,
                ),
                Verdict("textStyle", """{"fontSize":N}""", false, false),
                Verdict("textStyle", """{"lineHeight":N}""", false, false),
                Verdict("textStyle", """{"letterSpacing":N}""", false, true),
                Verdict("textStyle", """{"fontWeight":N}""", false, false),
                Verdict("dimen", "N", false, true),
                Verdict("dimen", """{"type":"dimen","value":N}""", false, false),
                Verdict("elevation", "N", false, true),
                Verdict("shape", """{"type":"roundedCorner","all":N}""", false, true),
                Verdict(
                    "brush",
                    """{"type":"linearGradient",GRADIENT,"stops":[0,N]}""",
                    false,
                    true,
                ),
                Verdict("brush", """{"type":"radialGradient",GRADIENT,"radius":N}""", false, true),
                Verdict("brush", """{"type":"sweepGradient",GRADIENT,"centerX":N}""", false, true),
                Verdict(
                    "brush",
                    """{"type":"shader","preset":"aurora",GRADIENT,"speed":N}""",
                    false,
                    true,
                ),
                Verdict(
                    "brush",
                    """{"type":"shader","preset":"diagonalStripes",GRADIENT,"uniforms":{"angleDegrees":N}}""",
                    false,
                    true,
                ),
                Verdict(
                    "brush",
                    """{"type":"meshGradient","rows":1,"columns":1,$MESH_COLORS,"positions":[[N,0],[0,0],[0,0],[0,0]]}""",
                    false,
                    true,
                ),
                Verdict(
                    "brush",
                    """{"type":"meshGradient","rows":N,"columns":1,$MESH_COLORS}""",
                    false,
                    false,
                ),
                Verdict("color", """{"type":"color","value":"#FF0000","alpha":N}""", false, true),
            )
        val theme =
            listOf(
                Verdict("theme", """"typography":{"t":{"fontSize":N}}""", false, false),
                Verdict("theme", """"typography":{"t":{"lineHeight":N}}""", false, true),
                Verdict("theme", """"shapes":{"s":N}""", false, true),
                Verdict("theme", """"shapes":{"s":{"all":N}}""", false, true),
                Verdict("theme", """"spacing":{"d":N}""", false, true),
                Verdict("theme", """"spacing":{"d":{"value":N}}""", false, true),
                Verdict("theme", """"elevation":{"e":N}""", false, true),
                Verdict("theme", """"stateLayers":{"hovered":N}""", false, true),
            )
        for (case in tree + theme) {
            for ((number, accepted) in listOf("1e39" to case.overflow, "1e-50" to case.underflow)) {
                val value =
                    case.value
                        .replace("GRADIENT", GRADIENT)
                        .replace("COLOR", COLOR)
                        .replace("N", number)
                val actual =
                    when (case.prop) {
                        "theme" -> themeAccepts("""{"schemaVersion":"1.0.0",$value}""")
                        else -> strictAccepts(case.prop, value)
                    }
                assertEquals(accepted, actual, "${case.prop} $value")
            }
        }
    }

    /**
     * #1067: a theme line height is refused when Compose would throw on it; zero is one it takes.
     */
    @Test
    fun aNegativeThemeLineHeightIsRefused() {
        fun accepts(lineHeight: String) =
            themeAccepts(
                """{"schemaVersion":"1.0.0","typography":{"t":{"lineHeight":$lineHeight}}}"""
            )
        assertEquals(
            listOf(false, false, true, true),
            listOf("-1", "-1e-50", "0", "20").map(::accepts),
        )
    }

    /**
     * #1067: a host that decodes without STRICT gets no float that is infinite, and no aspect ratio
     * Compose throws on.
     */
    @Test
    fun aNumberOutsideTheFloatRangeDecodesAsAbsent() {
        fun op(text: String) = decodeModifierOps(obj(text)).getOrThrow().single()
        assertEquals(
            ModifierOp.Size(width = null, height = 4f),
            op("""{"type":"size","width":1e39,"height":4}"""),
        )
        assertEquals(
            ModifierOp.Padding(all = null, top = 2f),
            op("""{"type":"padding","all":1e39,"top":2}"""),
        )
        assertEquals(
            ModifierOp.SizeIn(minWidth = null, maxWidth = 8f),
            op("""{"type":"sizeIn","minWidth":1e39,"maxWidth":8}"""),
        )
        assertEquals(ModifierOp.Offset(x = 0f, y = 3f), op("""{"type":"offset","x":-1e39,"y":3}"""))
        for (ratio in listOf("1e39", "1e-50", "0", "-1")) {
            assertTrue(
                decodeModifierOps(obj("""{"type":"aspectRatio","ratio":$ratio}""")).isFailure,
                "aspectRatio $ratio",
            )
        }
        assertEquals(
            1.5f,
            assertIs<ModifierOp.AspectRatio>(op("""{"type":"aspectRatio","ratio":1.5}""")).ratio,
        )
        assertEquals(
            null,
            decodeTextStyleSpec(obj("""{"fontSize":1e39,"lineHeight":20}""")).fontSize,
        )
        assertEquals(
            20f,
            decodeTextStyleSpec(obj("""{"fontSize":1e39,"lineHeight":20}""")).lineHeight,
        )
        assertIs<DimenSpec.Token>(decodeDimenSpec(Json.parseToJsonElement("1e39")))
        assertIs<ElevationSpec.Token>(decodeElevationSpec(Json.parseToJsonElement("1e39")))
        val brush = decodeBrushSpec(obj("""{"type":"linearGradient",$GRADIENT,"stops":[0,1e39]}"""))
        assertEquals(listOf(0f), assertIs<BrushSpec.LinearGradient>(brush).stops)
    }

    @Test
    fun aLiteralColourClampsAnOutOfRangeAlphaToTheSameByte() {
        for ((alpha, byte) in listOf("1e39" to 255, "1e-50" to 0, "-1e39" to 0)) {
            val spec = decodeColorSpec(obj("""{"value":"#80FF0000","alpha":$alpha}"""))
            assertEquals(byte, assertIs<ColorSpec.Literal>(spec).argb ushr 24, "alpha $alpha")
        }
    }

    private class Verdict(
        val prop: String,
        val value: String,
        val overflow: Boolean,
        val underflow: Boolean,
    )

    private companion object {
        const val COLOR = """{"type":"color","value":"#FF0000"}"""
        const val GRADIENT =
            """"colors":[{"type":"color","value":"#FF0000"},{"type":"color","value":"#FF0000"}]"""
        const val MESH_COLORS =
            """"colors":[{"type":"color","value":"#FF0000"},{"type":"color","value":"#FF0000"},{"type":"color","value":"#FF0000"},{"type":"color","value":"#FF0000"}]"""
    }
}
