package dev.fediim.anysdui.runtime

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.jetbrains.skia.Bitmap

/**
 * #1366: `graphicsLayer` drawn through `Modifier.graphicsLayer`, and a `linearGradient` that
 * follows its `angleDegrees`. Frames are drawn off screen on a white ground; the runtime's error
 * boxes have a pure red border (`0xFFFF0000`).
 */
class GraphicsLayerRenderTest {

    private val renderer =
        object : CatalogRenderer {
            override val catalogId = "urn:test:graphics-layer"
            override val supportedComponentNames: Set<String> = emptySet()

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private fun ops(text: String): List<ModifierOp> =
        decodeModifierOps(Json.parseToJsonElement("[$text]") as JsonArray).getOrThrow()

    private fun layerOp(text: String): ModifierOp.GraphicsLayer =
        ops(text).single() as ModifierOp.GraphicsLayer

    private class Frame(val width: Int, val pixels: IntArray) {
        fun at(x: Int, y: Int): Int = pixels[y * width + x]
    }

    private fun red(c: Int) = (c shr 16) and 0xFF

    private fun green(c: Int) = (c shr 8) and 0xFF

    private fun blue(c: Int) = c and 0xFF

    /** Composes [content] in a scene, settles three frames, and returns the last one. */
    private fun draw(
        width: Int,
        height: Int,
        density: Float = 1f,
        content: @Composable () -> Unit,
    ): Frame {
        val scene =
            ImageComposeScene(width, height, Density(density), Dispatchers.Unconfined) {
                content()
            }
        try {
            scene.render(0)
            scene.render(16_000_000)
            val bitmap = Bitmap.makeFromImage(scene.render(32_000_000))
            return Frame(
                width,
                IntArray(width * height) { bitmap.getColor(it % width, it / width) },
            )
        } finally {
            scene.close()
        }
    }

    /** The ops applied to a box at the top left of a white scene. */
    private fun drawOps(width: Int, height: Int, opsJson: String): Frame {
        val decoded = ops(opsJson)
        return draw(width, height) {
            val scope = remember { RenderScope(SurfaceState("s", "urn:test"), renderer) }
            val node = remember { ComponentNode("root", "Box", JsonObject(emptyMap())) }
            Box(Modifier.fillMaxSize().background(Color.White)) {
                Box(scope.modifier(node, decoded))
            }
        }
    }

    private val redBox =
        """{"type":"size","width":40,"height":40},{"type":"background","color":"#FF0000"}"""

    private fun redOutside(frame: Frame, x: IntRange, y: IntRange): Int =
        frame.pixels.indices.count {
            frame.pixels[it] == ERROR_RED && !(it % frame.width in x && it / frame.width in y)
        }

    // --- the renderer builds the parameterized Modifier.graphicsLayer ---------------------------

    @Test
    fun theModifierEqualsGraphicsLayerBuiltFromTheExpectedValuesAtDensityTwo() {
        val op =
            layerOp(
                """{"type":"graphicsLayer","scaleX":2,"scaleY":3,"rotationX":10,"rotationY":20,
                "rotationZ":30,"translationX":4,"translationY":5,"alpha":0.5,"shadowElevation":6,
                "ambientShadowColor":"#112233","spotShadowColor":"#445566","cameraDistance":12,
                "transformOriginX":0.25,"transformOriginY":0.75,"shape":{"type":"circle"},
                "clip":true,"compositingStrategy":"offscreen"}"""
            )
        var built: Modifier = Modifier
        draw(10, 10, density = 2f) {
            val scope = remember { RenderScope(SurfaceState("s", "urn:test"), renderer) }
            built = with(scope) { graphicsLayerModifier(op) }
        }
        val expected =
            Modifier.graphicsLayer(
                scaleX = 2f,
                scaleY = 3f,
                alpha = 0.5f,
                translationX = 8f,
                translationY = 10f,
                shadowElevation = 12f,
                rotationX = 10f,
                rotationY = 20f,
                rotationZ = 30f,
                cameraDistance = 12f,
                transformOrigin = TransformOrigin(0.25f, 0.75f),
                shape = CircleShape,
                clip = true,
                ambientShadowColor = Color(0xFF112233),
                spotShadowColor = Color(0xFF445566),
                compositingStrategy = CompositingStrategy.Offscreen,
            )
        assertEquals(expected, built)
    }

    @Test
    fun compositingStrategyOfMapsTheThreeNamesAndAnUnknownOneToAuto() {
        assertEquals(CompositingStrategy.Auto, compositingStrategyOf("auto"))
        assertEquals(CompositingStrategy.Offscreen, compositingStrategyOf("offscreen"))
        assertEquals(CompositingStrategy.ModulateAlpha, compositingStrategyOf("modulateAlpha"))
        assertEquals(CompositingStrategy.Auto, compositingStrategyOf("fast"))
    }

    @Test
    fun translationMovesTheBoxAndLeavesTheOriginalPlaceWhite() {
        val frame = drawOps(200, 100, """{"type":"graphicsLayer","translationX":50},$redBox""")
        assertEquals(ERROR_RED, frame.at(70, 20), "red at the moved position")
        assertEquals(WHITE, frame.at(20, 20), "white at the original position")
        assertEquals(0, redOutside(frame, 50..89, 0..39), "no red outside the moved box")
    }

    @Test
    fun halfAlphaDrawsRedAtHalfStrengthOverWhite() {
        val frame = drawOps(100, 100, """{"type":"graphicsLayer","alpha":0.5},$redBox""")
        val pixel = frame.at(20, 20)
        assertEquals(255, red(pixel))
        assertTrue(green(pixel) in 120..135, "green ${green(pixel)}")
        assertTrue(blue(pixel) in 120..135, "blue ${blue(pixel)}")
    }

    @Test
    fun clipToACircleLeavesTheCornerWhiteAndTheCentreRed() {
        val frame =
            drawOps(
                100,
                100,
                """{"type":"graphicsLayer","clip":true,"shape":{"type":"circle"}},$redBox""",
            )
        assertEquals(WHITE, frame.at(1, 1), "corner")
        assertEquals(ERROR_RED, frame.at(20, 20), "centre")
        assertEquals(0, redOutside(frame, 0..39, 0..39))
    }

    @Test
    fun theErrorBoxDetectorSeesAnErrorBoxBorder() {
        // The control: an op that does draw a pure red border outside the expected box.
        val frame =
            drawOps(
                100,
                100,
                """{"type":"size","width":60,"height":60},
                {"type":"border","width":3,"color":"#FF0000"}""",
            )
        assertTrue(redOutside(frame, 0..39, 0..39) > 0)
    }

    @Test
    fun aCameraDistanceBelowZeroRendersWithoutThrowing() {
        val frame =
            drawOps(
                100,
                100,
                """{"type":"graphicsLayer","cameraDistance":-3,"rotationX":45,"rotationY":30},$redBox""",
            )
        assertEquals(WHITE, frame.at(99, 99))
    }

    // --- angleDegrees ----------------------------------------------------------------------------

    private val box = Size(200f, 50f)

    private fun assertClose(expected: Offset, actual: Offset, message: String) {
        assertEquals(expected.x, actual.x, 0.01f, "$message x")
        assertEquals(expected.y, actual.y, 0.01f, "$message y")
    }

    /** Where [p] falls on the gradient line, 0 at its start and 1 at its end. */
    private fun projection(p: Offset, line: Pair<Offset, Offset>): Float {
        val (start, end) = line
        val d = end - start
        return ((p - start).x * d.x + (p - start).y * d.y) / (d.x * d.x + d.y * d.y)
    }

    @Test
    fun endpointsFollowTheCssAngleConvention() {
        val right = angleGradientEndpoints(90f, box)
        assertClose(Offset(0f, 25f), right.first, "90 start")
        assertClose(Offset(200f, 25f), right.second, "90 end")
        val up = angleGradientEndpoints(0f, box)
        assertClose(Offset(100f, 50f), up.first, "0 start")
        assertClose(Offset(100f, 0f), up.second, "0 end")
        val down = angleGradientEndpoints(180f, box)
        assertClose(up.second, down.first, "180 start is 0 end")
        assertClose(up.first, down.second, "180 end is 0 start")
        val turned = angleGradientEndpoints(-270f, box)
        assertClose(right.first, turned.first, "-270 start")
        assertClose(right.second, turned.second, "-270 end")
    }

    @Test
    fun atFortyFiveDegreesTheCornersFallOnTheFirstAndLastStops() {
        val line = angleGradientEndpoints(45f, box)
        assertEquals(0f, projection(Offset(0f, 50f), line), 0.001f, "bottom left")
        assertEquals(1f, projection(Offset(200f, 0f), line), 0.001f, "top right")
    }

    private fun gradientOps(extra: String) =
        """{"type":"size","width":200,"height":50},
        {"type":"background","brush":{"type":"linearGradient",
        "colors":["#FF0000","#0000FF"]$extra}}"""

    @Test
    fun ninetyDegreesRunsLeftToRightAndEachColumnIsUniform() {
        val frame = drawOps(200, 50, gradientOps(""","angleDegrees":90"""))
        assertTrue(red(frame.at(2, 25)) > 240 && blue(frame.at(2, 25)) < 15, "left is red")
        assertTrue(blue(frame.at(197, 25)) > 240 && red(frame.at(197, 25)) < 15, "right is blue")
        for (x in listOf(0, 50, 100, 150, 199)) {
            assertEquals(frame.at(x, 0), frame.at(x, 49), "column $x: top equals bottom")
        }
    }

    @Test
    fun zeroDegreesRunsBottomToTop() {
        val frame = drawOps(200, 50, gradientOps(""","angleDegrees":0"""))
        assertTrue(red(frame.at(100, 47)) > 240 && blue(frame.at(100, 47)) < 15, "bottom is red")
        assertTrue(blue(frame.at(100, 2)) > 240 && red(frame.at(100, 2)) < 15, "top is blue")
        assertEquals(frame.at(0, 25), frame.at(199, 25), "a row is uniform")
    }

    @Test
    fun noAngleAndNoEndpointsKeepsTheTopLeftToBottomRightDiagonal() {
        val frame = drawOps(200, 50, gradientOps(""))
        assertTrue(red(frame.at(2, 2)) > 240, "top left is red")
        assertTrue(blue(frame.at(197, 47)) > 240, "bottom right is blue")
        assertNotEquals(frame.at(100, 2), frame.at(100, 47), "a column is not uniform")
        assertTrue(blue(frame.at(100, 47)) > blue(frame.at(100, 2)), "bluer towards the bottom")
    }

    @Test
    fun allFourEndpointsWinOverTheAngle() {
        val frame =
            drawOps(
                200,
                50,
                gradientOps(""","angleDegrees":0,"startX":0,"startY":25,"endX":200,"endY":25"""),
            )
        assertTrue(red(frame.at(2, 25)) > 240, "left is red")
        assertTrue(blue(frame.at(197, 25)) > 240, "right is blue")
        for (x in listOf(0, 50, 100, 150, 199)) {
            assertEquals(frame.at(x, 0), frame.at(x, 49), "column $x: still horizontal")
        }
    }

    @Test
    fun aZeroSizeBoxWithAnAngleBrushDrawsWithoutThrowing() {
        val frame =
            drawOps(
                20,
                20,
                """{"type":"size","width":0,"height":0},
                {"type":"background","brush":{"type":"linearGradient",
                "colors":["#FF0000","#0000FF"],"angleDegrees":45}}""",
            )
        assertEquals(WHITE, frame.at(5, 5))
    }

    @Test
    fun twoEqualAngleBrushesAreEqual() {
        val colors = listOf(Color.Red, Color.Blue)
        val a = AngleLinearGradientBrush(colors, listOf(0f, 1f), 30f)
        assertEquals(
            a,
            AngleLinearGradientBrush(listOf(Color.Red, Color.Blue), listOf(0f, 1f), 30f),
        )
        assertEquals(a.hashCode(), AngleLinearGradientBrush(colors, listOf(0f, 1f), 30f).hashCode())
        assertFalse(a == AngleLinearGradientBrush(colors, listOf(0f, 1f), 31f))
        assertFalse(a == AngleLinearGradientBrush(colors, null, 30f))
    }

    private companion object {
        const val ERROR_RED = 0xFFFF0000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
