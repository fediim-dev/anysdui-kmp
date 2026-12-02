package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class ModifierOpsTest {

    @Test
    fun testDecodeClip() {
        val json = buildJsonObject {
            put("type", "clip")
            putJsonObject("shape") {
                put("type", "circle")
            }
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.Clip>(ops.first())
        assertEquals(ShapeSpec.Circle, op.shape)
    }

    @Test
    fun testDecodeShadow() {
        val json = buildJsonObject {
            put("type", "shadow")
            put("elevation", 4.0)
            putJsonObject("shape") {
                put("type", "rectangle")
            }
            put("clip", true)
            putJsonObject("ambientColor") {
                put("type", "color")
                put("value", "#000000")
            }
            putJsonObject("spotColor") {
                put("type", "color")
                put("value", "#333333")
            }
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.Shadow>(ops.first())
        val elev = assertIs<ElevationSpec.Literal>(op.elevation)
        assertEquals(4f, elev.value)
        assertEquals(ShapeSpec.Rectangle, op.shape)
        assertEquals(true, op.clip)
        assertNotNull(op.ambientColor)
        assertNotNull(op.spotColor)
    }

    @Test
    fun testDecodeShadowElevationToken() {
        val json = buildJsonObject {
            put("type", "shadow")
            putJsonObject("elevation") {
                put("type", "elevation")
                put("value", "level2")
            }
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.Shadow>(ops.first())
        val elev = assertIs<ElevationSpec.Token>(op.elevation)
        assertEquals("level2", elev.token)
    }

    @Test
    fun testDecodeAlpha() {
        val json = buildJsonObject {
            put("type", "alpha")
            put("alpha", 0.5)
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.Alpha>(ops.first())
        assertEquals(0.5f, op.alpha)
    }

    @Test
    fun testDecodeSizeIn() {
        val json = buildJsonObject {
            put("type", "sizeIn")
            put("minWidth", 10.0)
            put("maxWidth", 100.0)
            put("minHeight", 20.0)
            put("maxHeight", 200.0)
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.SizeIn>(ops.first())
        assertEquals(10f, op.minWidth)
        assertEquals(100f, op.maxWidth)
        assertEquals(20f, op.minHeight)
        assertEquals(200f, op.maxHeight)
    }

    @Test
    fun testDecodeAspectRatio() {
        val json = buildJsonObject {
            put("type", "aspectRatio")
            put("ratio", 1.777)
            put("matchHeightConstraintsFirst", true)
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.AspectRatio>(ops.first())
        assertEquals(1.777f, op.ratio)
        assertEquals(true, op.matchHeightConstraintsFirst)
    }

    @Test
    fun testDecodeOffset() {
        val json = buildJsonObject {
            put("type", "offset")
            put("x", 12.0)
            put("y", -5.0)
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.Offset>(ops.first())
        assertEquals(12f, op.x)
        assertEquals(-5f, op.y)
    }

    @Test
    fun testDecodeRotate() {
        val json = buildJsonObject {
            put("type", "rotate")
            put("degrees", 45.0)
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.Rotate>(ops.first())
        assertEquals(45f, op.degrees)
    }

    @Test
    fun testDecodeScale() {
        val json = buildJsonObject {
            put("type", "scale")
            put("scaleX", 1.5)
            put("scaleY", 2.0)
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.Scale>(ops.first())
        assertEquals(1.5f, op.scaleX)
        assertEquals(2.0f, op.scaleY)
    }

    @Test
    fun testDecodeZIndex() {
        val json = buildJsonObject {
            put("type", "zIndex")
            put("z", 3.0)
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.ZIndex>(ops.first())
        assertEquals(3f, op.z)
    }

    @Test
    fun testDecodeTestTag() {
        val json = buildJsonObject {
            put("type", "testTag")
            put("tag", "my_tag")
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.TestTag>(ops.first())
        assertEquals("my_tag", op.tag)
    }

    @Test
    fun testDecodeWrapContent() {
        val wJson = buildJsonObject {
            put("type", "wrapContentWidth")
            put("align", "Start")
            put("unbounded", true)
        }
        val wOp =
            assertIs<ModifierOp.WrapContentWidth>(decodeModifierOps(wJson).getOrThrow().first())
        assertEquals("Start", wOp.align)
        assertEquals(true, wOp.unbounded)

        val hJson = buildJsonObject {
            put("type", "wrapContentHeight")
            put("align", "Bottom")
        }
        val hOp =
            assertIs<ModifierOp.WrapContentHeight>(decodeModifierOps(hJson).getOrThrow().first())
        assertEquals("Bottom", hOp.align)
        assertEquals(false, hOp.unbounded)

        val sJson = buildJsonObject {
            put("type", "wrapContentSize")
            put("align", "CenterEnd")
        }
        val sOp =
            assertIs<ModifierOp.WrapContentSize>(decodeModifierOps(sJson).getOrThrow().first())
        assertEquals("CenterEnd", sOp.align)
    }

    @Test
    fun testDecodeFillMaxFraction() {
        val wJson = buildJsonObject {
            put("type", "fillMaxWidth")
            put("fraction", 0.75)
        }
        val wOp = assertIs<ModifierOp.FillMaxWidth>(decodeModifierOps(wJson).getOrThrow().first())
        assertEquals(0.75f, wOp.fraction)

        val hJson = buildJsonObject {
            put("type", "fillMaxHeight")
            put("fraction", 0.5)
        }
        val hOp = assertIs<ModifierOp.FillMaxHeight>(decodeModifierOps(hJson).getOrThrow().first())
        assertEquals(0.5f, hOp.fraction)

        val sJson = buildJsonObject {
            put("type", "fillMaxSize")
            put("fraction", 0.8)
        }
        val sOp = assertIs<ModifierOp.FillMaxSize>(decodeModifierOps(sJson).getOrThrow().first())
        assertEquals(0.8f, sOp.fraction)

        // Default fraction
        val defJson = buildJsonObject { put("type", "fillMaxWidth") }
        val defOp =
            assertIs<ModifierOp.FillMaxWidth>(decodeModifierOps(defJson).getOrThrow().first())
        assertEquals(1f, defOp.fraction)
        assertEquals(ModifierOp.FillMaxWidth, defOp)
    }

    @Test
    fun testDecodeBackgroundBrushAndShape() {
        val json = buildJsonObject {
            put("type", "background")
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
                putJsonArray("stops") {
                    add(kotlinx.serialization.json.JsonPrimitive(0.0))
                    add(kotlinx.serialization.json.JsonPrimitive(1.0))
                }
                put("angleDegrees", 90.0)
            }
            putJsonObject("shape") {
                put("type", "roundedCorner")
                put("topStart", 12.0)
                put("bottomEnd", 12.0)
            }
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.Background>(ops.first())
        val brush = assertIs<BrushSpec.LinearGradient>(op.brush)
        assertEquals(2, brush.colors.size)
        assertEquals(listOf(0f, 1f), brush.stops)
        assertEquals(90f, brush.angleDegrees)
        val shape = assertIs<ShapeSpec.RoundedCorner>(op.shape)
        assertEquals(12f, shape.topStart)
        assertEquals(12f, shape.bottomEnd)
    }

    @Test
    fun testDecodeClickableExtended() {
        val json = buildJsonObject {
            put("type", "clickable")
            putJsonObject("action") {
                put("name", "submit")
            }
            put("enabled", false)
            put("role", "button")
            put("indication", "none")
        }
        val ops = decodeModifierOps(json).getOrThrow()
        val op = assertIs<ModifierOp.Clickable>(ops.first())
        assertEquals(false, op.enabled)
        assertEquals("button", op.role)
        assertEquals("none", op.indication)
    }

    @Test
    fun testDecodePreservesChainOrder() {
        val json = buildJsonArray {
            add(
                buildJsonObject {
                    put("type", "padding")
                    put("all", 8.0)
                }
            )
            add(
                buildJsonObject {
                    put("type", "border")
                    put("width", 1.0)
                    put("color", "#FF0000")
                }
            )
            add(
                buildJsonObject {
                    put("type", "clip")
                    putJsonObject("shape") { put("type", "circle") }
                }
            )
            add(
                buildJsonObject {
                    put("type", "alpha")
                    put("alpha", 0.8)
                }
            )
            add(
                buildJsonObject {
                    put("type", "testTag")
                    put("tag", "card")
                }
            )
        }
        val ops = decodeModifierOps(json).getOrThrow()
        assertEquals(5, ops.size)
        assertIs<ModifierOp.Padding>(ops[0])
        assertIs<ModifierOp.Border>(ops[1])
        assertIs<ModifierOp.Clip>(ops[2])
        assertIs<ModifierOp.Alpha>(ops[3])
        assertIs<ModifierOp.TestTag>(ops[4])
    }

    @Test
    fun testDecodeUnknownOpDoesNotThrow() {
        val json = buildJsonObject {
            put("type", "fancyCustomBlur")
            put("radius", 10.0)
        }
        val ops = decodeModifierOps(json).getOrThrow()
        assertEquals(1, ops.size)
        val op = assertIs<ModifierOp.Unknown>(ops.first())
        assertEquals("fancyCustomBlur", op.type)
    }

    @Test
    fun testDecodeMalformedColorReturnsFailure() {
        val json = buildJsonObject {
            put("type", "background")
            put("color", "#GGGGGG") // invalid hex
        }
        val result = decodeModifierOps(json)
        assertTrue(result.isFailure, "Malformed color hex should cause decode failure")
    }

    @Test
    fun testDecodeDimenSpec() {
        // Numeric literal
        val literalNum = kotlinx.serialization.json.JsonPrimitive(16.0)
        val specNum = decodeDimenSpec(literalNum)
        val literalSpec = assertIs<DimenSpec.Literal>(specNum)
        assertEquals(16f, literalSpec.value)

        // String token
        val tokenPrim = kotlinx.serialization.json.JsonPrimitive("md")
        val specToken = decodeDimenSpec(tokenPrim)
        val tokenSpec = assertIs<DimenSpec.Token>(specToken)
        assertEquals("md", tokenSpec.token)

        // Object with numeric value
        val objNum = buildJsonObject {
            put("type", "dimen")
            put("value", 24.0)
        }
        val specObjNum = decodeDimenSpec(objNum)
        val objLiteralSpec = assertIs<DimenSpec.Literal>(specObjNum)
        assertEquals(24f, objLiteralSpec.value)

        // Object with string token
        val objToken = buildJsonObject {
            put("type", "dimen")
            put("value", "lg")
        }
        val specObjToken = decodeDimenSpec(objToken)
        val objTokenSpec = assertIs<DimenSpec.Token>(specObjToken)
        assertEquals("lg", objTokenSpec.token)

        // Malformed
        kotlin.test.assertFailsWith<SduiDecodeException> {
            decodeDimenSpec(buildJsonObject { put("invalid", true) })
        }
    }

    private fun sizeOp() = buildJsonObject {
        put("type", "size")
        put("width", 10)
    }

    /** #806: no more than [CatalogValidator.MAX_MODIFIER_OPS] + 1 ops of a list are decoded. */
    @Test
    fun aListOfFortyOpsDecodesToThirtyThree() {
        val ops = decodeModifierOps(JsonArray(List(40) { sizeOp() })).getOrThrow()
        assertEquals(CatalogValidator.MAX_MODIFIER_OPS + 1, ops.size)
    }

    @Test
    fun aMalformedOpPastTheBoundIsNotReadButOneInsideIsStillAFailure() {
        val malformed = JsonPrimitive("not an op")
        fun listWithMalformedAt(index: Int) =
            JsonArray(List(40) { if (it == index) malformed else sizeOp() })

        assertEquals(
            CatalogValidator.MAX_MODIFIER_OPS + 1,
            decodeModifierOps(listWithMalformedAt(39)).getOrThrow().size,
            "an op past the bound is never read",
        )
        assertTrue(decodeModifierOps(listWithMalformedAt(10)).isFailure, "an op inside is read")
    }
}
