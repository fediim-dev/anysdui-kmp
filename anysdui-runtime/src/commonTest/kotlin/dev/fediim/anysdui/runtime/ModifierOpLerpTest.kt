package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.BrushSpec
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ElevationSpec
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.ShapeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModifierOpLerpTest {
    private fun colour(argb: Int) = ColorSpec.Literal(argb)

    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()

    private fun lerp(from: ModifierOp, to: ModifierOp, f: Float) =
        assertNotNull(lerpModifierOp(from, to, f), "$from -> $to at $f")

    @Test
    fun backgroundMixesChannelsInSrgb() {
        val a = ModifierOp.Background(colour(red))
        val b = ModifierOp.Background(colour(blue))
        assertEquals(a, lerp(a, b, 0f))
        assertEquals(b, lerp(a, b, 1f))
        assertEquals(ModifierOp.Background(colour(0xFF800080.toInt())), lerp(a, b, 0.5f))
    }

    @Test
    fun backgroundAppearsFromItsColourAtAlphaZeroAndLeavesTowardsIt() {
        val b = ModifierOp.Background(colour(0xFF336699.toInt()))
        val identity = assertNotNull(b.motionIdentity())
        assertEquals(ModifierOp.Background(colour(0x00336699)), identity)
        assertEquals(identity, lerp(identity, b, 0f))
        assertEquals(b, lerp(identity, b, 1f))
        assertEquals(ModifierOp.Background(colour(0x80336699.toInt())), lerp(identity, b, 0.5f))
        assertEquals(identity, lerp(b, identity, 1f))
    }

    @Test
    fun borderAnimatesWidthAndColourFromZero() {
        val b = ModifierOp.Border(width = 4f, color = colour(red))
        val identity = assertNotNull(b.motionIdentity()) as ModifierOp.Border
        assertEquals(0f, identity.width)
        assertEquals(colour(0x00FF0000), identity.color)
        val half = lerp(identity, b, 0.5f) as ModifierOp.Border
        assertEquals(2f, half.width)
        assertEquals(colour(0x80FF0000.toInt()), half.color)
        assertEquals(b, lerp(identity, b, 1f))
    }

    @Test
    fun alphaMovesToAndFromOne() {
        val a = ModifierOp.Alpha(0.4f)
        val identity = assertNotNull(a.motionIdentity())
        assertEquals(ModifierOp.Alpha(1f), identity)
        assertEquals(ModifierOp.Alpha(0.4f), lerp(identity, a, 1f))
        assertEquals(ModifierOp.Alpha(0.7f), lerp(identity, a, 0.5f))
        assertEquals(identity, lerp(identity, a, 0f))
    }

    @Test
    fun shadowAnimatesElevationAndColoursAndKeepsItsShape() {
        val s =
            ModifierOp.Shadow(
                elevation = ElevationSpec.Literal(8f),
                shape = ShapeSpec.Circle,
                clip = true,
                spotColor = colour(red),
            )
        val identity = assertNotNull(s.motionIdentity()) as ModifierOp.Shadow
        assertEquals(ElevationSpec.Literal(0f), identity.elevation)
        assertEquals(s, lerp(identity, s, 1f))
        assertEquals(identity, lerp(identity, s, 0f))
        val half = lerp(identity, s, 0.5f) as ModifierOp.Shadow
        assertEquals(ElevationSpec.Literal(4f), half.elevation)
        assertEquals(ShapeSpec.Circle, half.shape)
        assertEquals(true, half.clip)
    }

    @Test
    fun scaleRotateAndOffsetMoveToAndFromTheirIdentity() {
        val scale = ModifierOp.Scale(2f, 3f)
        assertEquals(ModifierOp.Scale(1f, 1f), scale.motionIdentity())
        assertEquals(ModifierOp.Scale(1.5f, 2f), lerp(scale.motionIdentity()!!, scale, 0.5f))
        val rotate = ModifierOp.Rotate(90f)
        assertEquals(ModifierOp.Rotate(0f), rotate.motionIdentity())
        assertEquals(ModifierOp.Rotate(45f), lerp(rotate.motionIdentity()!!, rotate, 0.5f))
        val offset = ModifierOp.Offset(10f, -4f)
        assertEquals(ModifierOp.Offset(0f, 0f), offset.motionIdentity())
        assertEquals(ModifierOp.Offset(5f, -2f), lerp(offset.motionIdentity()!!, offset, 0.5f))
        assertEquals(offset, lerp(offset.motionIdentity()!!, offset, 1f))
    }

    @Test
    fun paddingIsReadAsFourSidesWhateverItsForm() {
        val all = ModifierOp.Padding(all = 8f)
        val sides = ModifierOp.Padding(horizontal = 16f, vertical = 4f)
        val identity = assertNotNull(all.motionIdentity())
        assertEquals(ModifierOp.Padding(top = 0f, bottom = 0f, start = 0f, end = 0f), identity)
        assertEquals(
            ModifierOp.Padding(top = 6f, bottom = 6f, start = 12f, end = 12f),
            lerp(all, sides, 0.5f),
        )
        assertEquals(
            ModifierOp.Padding(top = 4f, bottom = 4f, start = 4f, end = 4f),
            lerp(identity, all, 0.5f),
        )
        assertEquals(
            ModifierOp.Padding(top = 8f, bottom = 8f, start = 8f, end = 8f),
            lerp(identity, all, 1f),
        )
    }

    @Test
    fun sizeAndSizeInInterpolateOnlyBetweenTwoMatchedOps() {
        val a = ModifierOp.Size(width = 10f, height = 20f)
        val b = ModifierOp.Size(width = 30f, height = 40f)
        assertEquals(ModifierOp.Size(20f, 30f), lerp(a, b, 0.5f))
        assertNull(a.motionIdentity())
        assertNull(lerpModifierOp(a, ModifierOp.Size(width = 30f), 0.5f))
        val inA = ModifierOp.SizeIn(minWidth = 10f, maxHeight = 20f)
        val inB = ModifierOp.SizeIn(minWidth = 30f, maxHeight = 60f)
        assertEquals(ModifierOp.SizeIn(minWidth = 20f, maxHeight = 40f), lerp(inA, inB, 0.5f))
        assertNull(lerpModifierOp(inA, ModifierOp.SizeIn(minWidth = 30f), 0.5f))
        assertNull(inA.motionIdentity())
    }

    @Test
    fun fillMaxInterpolatesBetweenTwoMatchedOpsAndNeverAppears() {
        val a = ModifierOp.FillMaxWidth(0.2f)
        val b = ModifierOp.FillMaxWidth(0.8f)
        assertEquals(ModifierOp.FillMaxWidth(0.5f), lerp(a, b, 0.5f))
        assertEquals(
            ModifierOp.FillMaxHeight(0.5f),
            lerp(ModifierOp.FillMaxHeight(0f), ModifierOp.FillMaxHeight(1f), 0.5f),
        )
        assertEquals(
            ModifierOp.FillMaxSize(0.5f),
            lerp(ModifierOp.FillMaxSize(0f), ModifierOp.FillMaxSize(1f), 0.5f),
        )
        assertNull(a.motionIdentity())
        assertNull(ModifierOp.FillMaxSize(1f).motionIdentity())
    }

    @Test
    fun theSnapRowsGiveNull() {
        val bg = ModifierOp.Background(colour(red))
        val brush = ModifierOp.Background(brush = BrushSpec.Solid(colour(red)))
        assertNull(lerpModifierOp(bg, brush, 0.5f))
        assertNull(brush.motionIdentity())
        assertNull(lerpModifierOp(bg, ModifierOp.Alpha(0.5f), 0.5f))
        assertNull(
            lerpModifierOp(
                bg,
                ModifierOp.Background(colour(blue), shape = ShapeSpec.Circle),
                0.5f,
            )
        )
        assertNull(lerpModifierOp(bg, ModifierOp.Background(ColorSpec.Token("primary")), 0.5f))
        assertNull(ModifierOp.Background(ColorSpec.Token("primary")).motionIdentity())
        val clip = ModifierOp.Clip(ShapeSpec.Circle)
        assertNull(lerpModifierOp(clip, ModifierOp.Clip(ShapeSpec.Rectangle), 0.5f))
        assertNull(clip.motionIdentity())
        for (op in
            listOf(
                ModifierOp.AspectRatio(1f),
                ModifierOp.Weight(1f, true),
                ModifierOp.AlignHorizontally("Start"),
                ModifierOp.WrapContentWidth(),
                ModifierOp.ZIndex(1f),
                ModifierOp.Clickable(null),
                ModifierOp.TestTag("t"),
            )) {
            assertNull(op.motionIdentity(), "$op")
            assertNull(lerpModifierOp(op, op, 0.5f), "$op")
        }
        assertNull(lerpModifierOp(ModifierOp.Alpha(0.5f), ModifierOp.Alpha(1f), Float.NaN))
    }

    @Test
    fun onlyColourAndOpacityOpsAreEffects() {
        assertTrue(ModifierOp.Background(colour(red)).isEffectsOp())
        assertTrue(ModifierOp.Border(1f, colour(red)).isEffectsOp())
        assertTrue(ModifierOp.Alpha(1f).isEffectsOp())
        assertTrue(ModifierOp.Shadow(ElevationSpec.Literal(1f)).isEffectsOp())
        for (op in
            listOf(
                ModifierOp.Padding(all = 1f),
                ModifierOp.Scale(),
                ModifierOp.Rotate(1f),
                ModifierOp.Offset(),
                ModifierOp.Size(1f, 1f),
                ModifierOp.FillMaxWidth(0.5f),
            )) {
            assertFalse(op.isEffectsOp(), "$op")
        }
    }

    @Test
    fun everyValueStaysInsideItsDomainWhenTheFractionOvershoots() {
        for (f in listOf(1.3f, -0.3f)) {
            val padding =
                lerp(ModifierOp.Padding(all = 24f), ModifierOp.Padding(all = 0f), f)
                    as ModifierOp.Padding
            for (side in listOf(padding.top, padding.bottom, padding.start, padding.end)) {
                assertTrue(side!! >= 0f, "padding $side at $f")
            }
            val size =
                lerp(ModifierOp.Size(48f, 48f), ModifierOp.Size(0f, 0f), f) as ModifierOp.Size
            assertTrue(size.width!! >= 0f && size.height!! >= 0f, "size at $f")
            val sizeIn =
                lerp(ModifierOp.SizeIn(minWidth = 10f), ModifierOp.SizeIn(minWidth = 0f), f)
                    as ModifierOp.SizeIn
            assertTrue(sizeIn.minWidth!! >= 0f, "sizeIn at $f")
            val border =
                lerp(ModifierOp.Border(4f, colour(red)), ModifierOp.Border(0f, colour(red)), f)
                    as ModifierOp.Border
            assertTrue(border.width >= 0f, "border at $f")
            val shadow =
                lerp(
                    ModifierOp.Shadow(ElevationSpec.Literal(8f)),
                    ModifierOp.Shadow(ElevationSpec.Literal(0f)),
                    f,
                )
                    as ModifierOp.Shadow
            assertTrue((shadow.elevation as ElevationSpec.Literal).value >= 0f, "shadow at $f")
            val alpha = lerp(ModifierOp.Alpha(0f), ModifierOp.Alpha(1f), f) as ModifierOp.Alpha
            assertTrue(alpha.alpha in 0f..1f, "alpha $f")
            val fill =
                lerp(ModifierOp.FillMaxWidth(0f), ModifierOp.FillMaxWidth(1f), f)
                    as ModifierOp.FillMaxWidth
            assertTrue(fill.fraction in 0f..1f, "fill at $f")
            val bg =
                lerp(
                    ModifierOp.Background(colour(0x00000000)),
                    ModifierOp.Background(colour(0xFFFFFFFF.toInt())),
                    f,
                )
                    as ModifierOp.Background
            val argb = (bg.color as ColorSpec.Literal).argb
            assertEquals(if (f > 1f) 0xFFFFFFFF.toInt() else 0x00000000, argb, "channels at $f")
        }
    }

    @Test
    fun anEndpointNearFloatMaxAndAnOvershootingFractionStayFinite() {
        val big = Float.MAX_VALUE
        val offset =
            lerp(ModifierOp.Offset(big, big), ModifierOp.Offset(-big, -big), 1.3f)
                as ModifierOp.Offset
        assertEquals(-big, offset.x)
        assertEquals(-big, offset.y)
        val padding =
            lerp(ModifierOp.Padding(all = big), ModifierOp.Padding(all = 0f), -0.3f)
                as ModifierOp.Padding
        assertEquals(big, padding.top)
        val scale =
            lerp(ModifierOp.Scale(big, -big), ModifierOp.Scale(-big, big), 1e30f)
                as ModifierOp.Scale
        assertTrue(scale.scaleX.isFinite() && scale.scaleY.isFinite())
        val size = lerp(ModifierOp.Size(big, big), ModifierOp.Size(0f, 0f), -5f) as ModifierOp.Size
        assertEquals(big, size.width)
    }

    @Test
    fun aFractionThatIsNotFiniteSnapsOpsAndReadsAsTheEndForColours() {
        for (f in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertNull(lerpModifierOp(ModifierOp.Alpha(0f), ModifierOp.Alpha(1f), f), "$f")
            assertEquals(
                0xFF336699.toInt(),
                mixArgb(0xFFFF0000.toInt(), 0xFF336699.toInt(), f),
                "$f",
            )
        }
    }

    private val layerFrom =
        ModifierOp.GraphicsLayer(
            scaleX = 1f,
            scaleY = 2f,
            rotationX = 0f,
            rotationY = 10f,
            rotationZ = 20f,
            translationX = 0f,
            translationY = 4f,
            alpha = 0.25f,
            shadowElevation = ElevationSpec.Literal(2f),
            ambientShadowColor = colour(red),
            spotShadowColor = colour(blue),
            cameraDistance = 8f,
            transformOriginX = 0f,
            transformOriginY = 0.5f,
            shape = ShapeSpec.Circle,
            clip = true,
            compositingStrategy = "offscreen",
        )

    private val layerTo =
        layerFrom.copy(
            scaleX = 3f,
            scaleY = 4f,
            rotationX = 40f,
            rotationY = 30f,
            rotationZ = 60f,
            translationX = 10f,
            translationY = 8f,
            alpha = 0.75f,
            shadowElevation = ElevationSpec.Literal(6f),
            ambientShadowColor = colour(blue),
            spotShadowColor = colour(red),
            cameraDistance = 16f,
            transformOriginX = 1f,
            transformOriginY = 1f,
        )

    @Test
    fun graphicsLayerIdentityResetsTheTransformsAlphaAndElevationAndKeepsTheRest() {
        val identity = assertNotNull(layerFrom.motionIdentity()) as ModifierOp.GraphicsLayer
        assertEquals(1f, identity.scaleX)
        assertEquals(1f, identity.scaleY)
        assertEquals(0f, identity.rotationX)
        assertEquals(0f, identity.rotationY)
        assertEquals(0f, identity.rotationZ)
        assertEquals(0f, identity.translationX)
        assertEquals(0f, identity.translationY)
        assertEquals(1f, identity.alpha)
        assertEquals(ElevationSpec.Literal(0f), identity.shadowElevation)
        assertEquals(
            layerFrom.copy(
                scaleX = 1f,
                scaleY = 1f,
                rotationX = 0f,
                rotationY = 0f,
                rotationZ = 0f,
                translationX = 0f,
                translationY = 0f,
                alpha = 1f,
                shadowElevation = ElevationSpec.Literal(0f),
            ),
            identity,
        )
        assertNull(layerFrom.copy(shadowElevation = ElevationSpec.Token("level2")).motionIdentity())
    }

    @Test
    fun graphicsLayerMixesTwelveNumbersAndBothColoursAtTheMidpoint() {
        val half = lerp(layerFrom, layerTo, 0.5f) as ModifierOp.GraphicsLayer
        assertEquals(2f, half.scaleX)
        assertEquals(3f, half.scaleY)
        assertEquals(20f, half.rotationX)
        assertEquals(20f, half.rotationY)
        assertEquals(40f, half.rotationZ)
        assertEquals(5f, half.translationX)
        assertEquals(6f, half.translationY)
        assertEquals(0.5f, half.alpha)
        assertEquals(ElevationSpec.Literal(4f), half.shadowElevation)
        assertEquals(12f, half.cameraDistance)
        assertEquals(0.5f, half.transformOriginX)
        assertEquals(0.75f, half.transformOriginY)
        assertEquals(colour(0xFF800080.toInt()), half.ambientShadowColor)
        assertEquals(colour(0xFF800080.toInt()), half.spotShadowColor)
        assertEquals(ShapeSpec.Circle, half.shape)
        assertEquals(true, half.clip)
        assertEquals("offscreen", half.compositingStrategy)
    }

    @Test
    fun graphicsLayerIsExactAtZeroAndOne() {
        assertEquals(layerFrom, lerp(layerFrom, layerTo, 0f))
        assertEquals(layerTo, lerp(layerFrom, layerTo, 1f))
    }

    @Test
    fun graphicsLayerStaysInsideItsDomainWhenTheFractionOvershoots() {
        val from = ModifierOp.GraphicsLayer(alpha = 1f, shadowElevation = ElevationSpec.Literal(4f))
        val to =
            ModifierOp.GraphicsLayer(
                alpha = 0f,
                shadowElevation = ElevationSpec.Literal(0f),
                cameraDistance = 2f,
            )
        val past = lerp(from, to, 1.5f) as ModifierOp.GraphicsLayer
        assertEquals(0f, past.alpha)
        assertEquals(ElevationSpec.Literal(0f), past.shadowElevation)
        assertTrue(past.cameraDistance > 0f, "cameraDistance ${past.cameraDistance}")
        val before = lerp(from, to, -0.5f) as ModifierOp.GraphicsLayer
        assertEquals(1f, before.alpha)
        assertTrue(before.cameraDistance > 0f)
    }

    @Test
    fun graphicsLayerSnapsWhenShapeClipStrategyOrElevationTokenDiffer() {
        assertNull(lerpModifierOp(layerFrom, layerTo.copy(shape = ShapeSpec.Rectangle), 0.5f))
        assertNull(lerpModifierOp(layerFrom, layerTo.copy(clip = false), 0.5f))
        assertNull(lerpModifierOp(layerFrom, layerTo.copy(compositingStrategy = "auto"), 0.5f))
        assertNull(
            lerpModifierOp(
                layerFrom,
                layerTo.copy(shadowElevation = ElevationSpec.Token("level2")),
                0.5f,
            )
        )
        assertNull(lerpModifierOp(layerFrom, ModifierOp.Alpha(0.5f), 0.5f))
    }

    @Test
    fun graphicsLayerSnapsWhenOneShadowColourIsNullAndTheOtherALiteral() {
        assertNull(lerpModifierOp(layerFrom, layerTo.copy(ambientShadowColor = null), 0.5f))
        assertNull(lerpModifierOp(layerFrom.copy(spotShadowColor = null), layerTo, 0.5f))
        val noColours = layerFrom.copy(ambientShadowColor = null, spotShadowColor = null)
        assertEquals(
            null,
            (lerp(noColours, layerTo.copy(ambientShadowColor = null, spotShadowColor = null), 0.5f)
                    as ModifierOp.GraphicsLayer)
                .ambientShadowColor,
        )
    }

    @Test
    fun graphicsLayerIsASpatialOp() {
        assertFalse(layerFrom.isEffectsOp())
    }
}
