package dev.fediim.anysdui.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.serialization.SerializationException

class ValueRefsTest {

    private val json = A2uiJson

    @Test
    fun testColorRefRoundTrip() {
        // Token color
        val tokenColor = ColorRef(value = "primary")
        val tokenJson = json.encodeToString(ColorRef.serializer(), tokenColor)
        val decodedToken = json.decodeFromString(ColorRef.serializer(), tokenJson)
        assertEquals(tokenColor, decodedToken)
        assertEquals("color", decodedToken.type)
        assertEquals("primary", decodedToken.value)
        assertNull(decodedToken.alpha)

        // Hex color with alpha
        val hexColor = ColorRef(value = "#FF6750A4", alpha = 0.5)
        val hexJson = json.encodeToString(ColorRef.serializer(), hexColor)
        val decodedHex = json.decodeFromString(ColorRef.serializer(), hexJson)
        assertEquals(hexColor, decodedHex)
        assertEquals(0.5, decodedHex.alpha)

        // Negative: invalid alpha multiplier
        assertFailsWith<IllegalArgumentException> {
            ColorRef(value = "primary", alpha = 1.5)
        }
        assertFailsWith<IllegalArgumentException> {
            ColorRef(value = "primary", alpha = -0.1)
        }
    }

    @Test
    fun testTypographyRefRoundTrip() {
        val typography = TypographyRef(value = "title")
        val encoded = json.encodeToString(TypographyRef.serializer(), typography)
        val decoded = json.decodeFromString(TypographyRef.serializer(), encoded)
        assertEquals(typography, decoded)
        assertEquals("typography", decoded.type)
        assertEquals("title", decoded.value)
    }

    @Test
    fun testIconRefRoundTrip() {
        val icon = IconRef(value = "settings")
        val encoded = json.encodeToString(IconRef.serializer(), icon)
        val decoded = json.decodeFromString(IconRef.serializer(), encoded)
        assertEquals(icon, decoded)
        assertEquals("icon", decoded.type)
        assertEquals("settings", decoded.value)
    }

    @Test
    fun testDimenRefLiteralRoundTrip() {
        val literal = DimenRef.dp(16)
        val encoded = json.encodeToString(DimenRef.serializer(), literal)
        assertEquals("16", encoded)
        val decoded = json.decodeFromString(DimenRef.serializer(), encoded)
        assertIs<DimenRef.Literal>(decoded)
        assertEquals(16.0, decoded.value)

        val fractional = DimenRef.dp(16.5)
        val encodedFrac = json.encodeToString(DimenRef.serializer(), fractional)
        assertEquals("16.5", encodedFrac)
        val decodedFrac = json.decodeFromString(DimenRef.serializer(), encodedFrac)
        assertIs<DimenRef.Literal>(decodedFrac)
        assertEquals(16.5, decodedFrac.value)
    }

    @Test
    fun testDimenRefTokenRoundTrip() {
        val token = DimenRef.token("lg")
        val encoded = json.encodeToString(DimenRef.serializer(), token)
        val decoded = json.decodeFromString(DimenRef.serializer(), encoded)
        assertIs<DimenRef.Token>(decoded)
        assertEquals("lg", decoded.value)
        assertEquals("dimen", decoded.type)
    }

    @Test
    fun testDimenRefNegativeCases() {
        assertFailsWith<IllegalArgumentException> {
            DimenRef.Literal(-4.0)
        }
        assertFailsWith<SerializationException> {
            json.decodeFromString(DimenRef.serializer(), "true")
        }
        assertFailsWith<SerializationException> {
            json.decodeFromString(DimenRef.serializer(), """{"type":"unknown","value":"lg"}""")
        }
    }

    @Test
    fun testShapeRefRoundTrip() {
        // Token
        val token = ShapeRef.Token("medium")
        val encodedToken = json.encodeToString(ShapeRef.serializer(), token)
        val decodedToken = json.decodeFromString(ShapeRef.serializer(), encodedToken)
        assertIs<ShapeRef.Token>(decodedToken)
        assertEquals("medium", decodedToken.value)

        // RoundedCorner all
        val roundedAll = ShapeRef.RoundedCorner(all = 12.0)
        val encodedAll = json.encodeToString(ShapeRef.serializer(), roundedAll)
        val decodedAll = json.decodeFromString(ShapeRef.serializer(), encodedAll)
        assertIs<ShapeRef.RoundedCorner>(decodedAll)
        assertEquals(12.0, decodedAll.all)

        // RoundedCorner individual
        val roundedIndiv = ShapeRef.RoundedCorner(topStart = 8.0, bottomEnd = 8.0)
        val encodedIndiv = json.encodeToString(ShapeRef.serializer(), roundedIndiv)
        val decodedIndiv = json.decodeFromString(ShapeRef.serializer(), encodedIndiv)
        assertIs<ShapeRef.RoundedCorner>(decodedIndiv)
        assertEquals(8.0, decodedIndiv.topStart)
        assertEquals(8.0, decodedIndiv.bottomEnd)
        assertNull(decodedIndiv.topEnd)

        // Circle
        val circle = ShapeRef.Circle()
        val encodedCircle = json.encodeToString(ShapeRef.serializer(), circle)
        val decodedCircle = json.decodeFromString(ShapeRef.serializer(), encodedCircle)
        assertIs<ShapeRef.Circle>(decodedCircle)

        // Rectangle
        val rect = ShapeRef.Rectangle()
        val encodedRect = json.encodeToString(ShapeRef.serializer(), rect)
        val decodedRect = json.decodeFromString(ShapeRef.serializer(), encodedRect)
        assertIs<ShapeRef.Rectangle>(decodedRect)
    }

    @Test
    fun testShapeRefNegativeCases() {
        assertFailsWith<IllegalArgumentException> {
            ShapeRef.RoundedCorner(all = -1.0)
        }
        assertFailsWith<SerializationException> {
            json.decodeFromString(ShapeRef.serializer(), """{"type":"unknownShape"}""")
        }
    }

    @Test
    fun testElevationRefRoundTrip() {
        val literal = ElevationRef.dp(4)
        val encodedLit = json.encodeToString(ElevationRef.serializer(), literal)
        assertEquals("4", encodedLit)
        val decodedLit = json.decodeFromString(ElevationRef.serializer(), encodedLit)
        assertIs<ElevationRef.Literal>(decodedLit)
        assertEquals(4.0, decodedLit.value)

        val token = ElevationRef.token("level2")
        val encodedToken = json.encodeToString(ElevationRef.serializer(), token)
        val decodedToken = json.decodeFromString(ElevationRef.serializer(), encodedToken)
        assertIs<ElevationRef.Token>(decodedToken)
        assertEquals("level2", decodedToken.value)
    }

    @Test
    fun testElevationRefNegativeCases() {
        assertFailsWith<IllegalArgumentException> {
            ElevationRef.Literal(-1.0)
        }
        assertFailsWith<SerializationException> {
            json.decodeFromString(
                ElevationRef.serializer(),
                """{"type":"wrongType","value":"level1"}""",
            )
        }
    }

    @Test
    fun testBrushRefRoundTrip() {
        val colors = listOf(ColorRef(value = "primary"), ColorRef(value = "surface"))

        // LinearGradient with angleDegrees and coordinates
        val linear =
            BrushRef.LinearGradient(
                colors = colors,
                stops = listOf(0.0, 1.0),
                angleDegrees = 90.0,
                startX = 0.0,
                startY = 0.0,
                endX = 100.0,
                endY = 100.0,
            )
        val encodedLinear = json.encodeToString(BrushRef.serializer(), linear)
        val decodedLinear = json.decodeFromString(BrushRef.serializer(), encodedLinear)
        assertIs<BrushRef.LinearGradient>(decodedLinear)
        assertEquals(2, decodedLinear.colors.size)
        assertEquals(90.0, decodedLinear.angleDegrees)
        assertEquals(100.0, decodedLinear.endX)

        // RadialGradient with radius and center
        val radial =
            BrushRef.RadialGradient(
                colors = colors,
                radius = 0.5,
                centerX = 0.5,
                centerY = 0.5,
            )
        val encodedRadial = json.encodeToString(BrushRef.serializer(), radial)
        val decodedRadial = json.decodeFromString(BrushRef.serializer(), encodedRadial)
        assertIs<BrushRef.RadialGradient>(decodedRadial)
        assertEquals(0.5, decodedRadial.radius)
        assertEquals(0.5, decodedRadial.centerX)

        // SweepGradient with center
        val sweep =
            BrushRef.SweepGradient(
                colors = colors,
                centerX = 0.5,
                centerY = 0.5,
            )
        val encodedSweep = json.encodeToString(BrushRef.serializer(), sweep)
        val decodedSweep = json.decodeFromString(BrushRef.serializer(), encodedSweep)
        assertIs<BrushRef.SweepGradient>(decodedSweep)
        assertEquals(0.5, decodedSweep.centerY)

        // Solid
        val solid = BrushRef.Solid(ColorRef(value = "primary"))
        val encodedSolid = json.encodeToString(BrushRef.serializer(), solid)
        val decodedSolid = json.decodeFromString(BrushRef.serializer(), encodedSolid)
        assertIs<BrushRef.Solid>(decodedSolid)
        assertEquals("primary", decodedSolid.color.value)
    }

    @Test
    fun testBrushRefNegativeCases() {
        // Less than 2 colors
        assertFailsWith<IllegalArgumentException> {
            BrushRef.LinearGradient(colors = listOf(ColorRef(value = "primary")))
        }
        // Stop out of bounds
        assertFailsWith<IllegalArgumentException> {
            BrushRef.LinearGradient(
                colors = listOf(ColorRef(value = "primary"), ColorRef(value = "surface")),
                stops = listOf(0.0, 1.5),
            )
        }
        // Stops count mismatch
        assertFailsWith<IllegalArgumentException> {
            BrushRef.LinearGradient(
                colors = listOf(ColorRef(value = "primary"), ColorRef(value = "surface")),
                stops = listOf(0.0, 0.5, 1.0),
            )
        }
        // Unknown brush type
        assertFailsWith<SerializationException> {
            json.decodeFromString(
                BrushRef.serializer(),
                """{"type":"unknownGradient","colors":[{"type":"color","value":"primary"},{"type":"color","value":"surface"}]}""",
            )
        }
    }

    @Test
    fun testTextStyleOverrideRoundTrip() {
        val override =
            TextStyleOverride(
                base = TypographyRef(value = "title"),
                color = ColorRef(value = "primary"),
                fontSize = 24.0,
                fontWeight = 700,
                lineHeight = 32.0,
                letterSpacing = 0.1,
                fontFamily = "brandSans",
                textAlign = "Center",
                textDecoration = "Underline",
                maxLines = 2,
                overflow = "Ellipsis",
            )
        val encoded = json.encodeToString(TextStyleOverride.serializer(), override)
        val decoded = json.decodeFromString(TextStyleOverride.serializer(), encoded)
        assertEquals(override, decoded)
        assertEquals("brandSans", decoded.fontFamily)
        assertEquals(2, decoded.maxLines)
        assertEquals(700, decoded.fontWeight)
    }

    @Test
    fun testTextStyleOverrideNegativeCases() {
        assertFailsWith<IllegalArgumentException> {
            TextStyleOverride(fontSize = 0.0)
        }
        assertFailsWith<IllegalArgumentException> {
            TextStyleOverride(fontWeight = 50)
        }
        assertFailsWith<IllegalArgumentException> {
            TextStyleOverride(fontWeight = 950)
        }
        assertFailsWith<IllegalArgumentException> {
            TextStyleOverride(maxLines = 0)
        }
    }
}
