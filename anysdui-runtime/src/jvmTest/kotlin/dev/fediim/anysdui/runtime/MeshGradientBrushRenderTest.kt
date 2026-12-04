package dev.fediim.anysdui.runtime

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.validation.BrushSpec
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlin.math.abs
import kotlin.system.measureNanoTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.jetbrains.skia.Bitmap

/**
 * #1459: the `meshGradient` brush drawn through the real painter on JVM, as `background` and
 * `border`, and the bounds on its bitmaps.
 */
class MeshGradientBrushRenderTest {

    private val renderer =
        object : CatalogRenderer {
            override val catalogId = "urn:test:mesh-brush"
            override val supportedComponentNames: Set<String> = emptySet()

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private val messages = mutableListOf<String>()
    private val previousHandler = SduiDiagnostics.handler

    init {
        SduiDiagnostics.handler = { messages += it }
    }

    @AfterTest
    fun restoreHandler() {
        SduiDiagnostics.handler = previousHandler
    }

    private class Frame(val width: Int, val pixels: IntArray) {
        fun at(x: Int, y: Int): Int = pixels[y * width + x]
    }

    private fun red(c: Int) = (c shr 16) and 0xFF

    private fun green(c: Int) = (c shr 8) and 0xFF

    private fun blue(c: Int) = c and 0xFF

    private fun distance(a: Int, b: Int): Int =
        abs(red(a) - red(b)) + abs(green(a) - green(b)) + abs(blue(a) - blue(b))

    /** The index in [PALETTE] of the color nearest [pixel]. */
    private fun nearest(pixel: Int): Int = PALETTE.indices.minBy { distance(pixel, PALETTE[it]) }

    private fun snapshot(scene: ImageComposeScene, width: Int, height: Int, nanos: Long): Frame {
        val bitmap = Bitmap.makeFromImage(scene.render(nanos))
        return Frame(width, IntArray(width * height) { bitmap.getColor(it % width, it / width) })
    }

    private fun draw(content: @Composable () -> Unit): Frame {
        val scene = ImageComposeScene(SIZE, SIZE, Density(1f), Dispatchers.Unconfined) { content() }
        try {
            scene.render(0)
            scene.render(16_000_000)
            return snapshot(scene, SIZE, SIZE, 32_000_000)
        } finally {
            scene.close()
        }
    }

    private fun colorJson(hex: String) = """{"type":"color","value":"$hex"}"""

    private fun meshJson(
        rows: Int,
        columns: Int,
        colors: List<String>,
        extra: String = "",
    ): String =
        """{"type":"meshGradient","rows":$rows,"columns":$columns,"colors":[${colors.joinToString(",") { colorJson(it) }}]$extra}"""

    private fun paintOps(paint: String): List<ModifierOp> =
        decodeModifierOps(
                Json.parseToJsonElement("""[{"type":"size","width":64,"height":64},$paint]""")
                    as JsonArray
            )
            .getOrThrow()

    private fun paintJson(brush: String, border: Boolean, shape: String?): String {
        val shapeText = if (shape == null) "" else ""","shape":$shape"""
        return if (border) """{"type":"border","width":16,"brush":$brush$shapeText}"""
        else """{"type":"background","brush":$brush$shapeText}"""
    }

    /** [brush] as a 64 px background or 16 px border over a white backdrop. */
    private fun opFrame(
        brush: String,
        border: Boolean = false,
        shape: String? = null,
        child: Boolean = false,
    ): Frame {
        val ops = paintOps(paintJson(brush, border, shape))
        return draw {
            val scope = remember { RenderScope(SurfaceState("s", "urn:test"), renderer) }
            val node = remember { ComponentNode("root", "Box", JsonObject(emptyMap())) }
            Box(Modifier.fillMaxSize().background(Color.White)) {
                Box(scope.modifier(node, ops)) {
                    if (child) Box(Modifier.size(8.dp).background(Color(CHILD)))
                }
            }
        }
    }

    /** The brush from [resolve] painted as a 64 px background, over nothing. */
    private fun brushFrame(resolve: @Composable RenderScope.() -> Brush): Frame = draw {
        val scope = remember { RenderScope(SurfaceState("s", "urn:test"), renderer) }
        val brush = with(scope) { resolve() }
        Box(Modifier.size(64.dp).background(brush))
    }

    private fun literal(argb: Int) = ColorSpec.Literal(argb)

    private val cornerHex = listOf("#F03C3C", "#3C3CF0", "#3CF03C", "#F0F03C")

    private fun assertCorners(frame: Frame, label: String) {
        assertEquals(0, nearest(frame.at(1, 1)), "$label top-left")
        assertEquals(1, nearest(frame.at(62, 1)), "$label top-right")
        assertEquals(2, nearest(frame.at(1, 62)), "$label bottom-left")
        assertEquals(3, nearest(frame.at(62, 62)), "$label bottom-right")
        assertEquals(0, frame.pixels.count { it == ERROR_RED }, "$label error box")
    }

    @Test
    fun eachCornerShowsItsOwnColorAsBackgroundAndAsBorder() {
        for (border in listOf(false, true)) {
            val frame = opFrame(meshJson(1, 1, cornerHex), border)
            assertCorners(frame, "1x1 border=$border")
        }
        assertEquals(emptyList(), messages)
    }

    @Test
    fun aOneByTwoMeshKeepsItsLeftColorsOnTheLeftAndItsRightColorsOnTheRight() {
        val gray = "#808080"
        val colors = listOf("#F03C3C", gray, "#3C3CF0", "#3CF03C", gray, "#F0F03C")
        for (border in listOf(false, true)) {
            val frame = opFrame(meshJson(1, 2, colors), border)
            assertCorners(frame, "1x2 border=$border")
            // Gray at the top middle, no blue halfway down the left and no green halfway down
            // the right: swapped rows and columns would put those colors there.
            assertTrue(distance(frame.at(32, 1), 0xFF808080.toInt()) < 40, "gray at the top middle")
            assertNotEquals(1, nearest(frame.at(1, 32)), "no blue halfway down the left")
            assertNotEquals(2, nearest(frame.at(62, 32)), "no green halfway down the right")
        }
        assertEquals(emptyList(), messages)
    }

    @Test
    fun aCircleLeavesTheCornersAndAChildIsNotClipped() {
        val brush = meshJson(1, 1, cornerHex)
        val circle = """{"type":"circle"}"""
        val frame = opFrame(brush, shape = circle)
        assertEquals(WHITE, frame.at(0, 0), "corner is the backdrop")
        assertNotEquals(WHITE, frame.at(32, 32), "centre is painted")
        val withChild = opFrame(brush, shape = circle, child = true)
        assertEquals(CHILD, withChild.at(3, 3), "child draws its own color in the corner")
        assertEquals(emptyList(), messages)
    }

    private val nineColors =
        List(9) { "#%02X%02X%02X".format(20 + it * 25, 230 - it * 20, 40 + it * 18) }

    private fun evenPositions() =
        ""","positions":[[0,0],[0.5,0],[1,0],[0,0.5],[0.5,0.5],[1,0.5],[0,1],[0.5,1],[1,1]]"""

    @Test
    fun positionsAndBicubicChangeTheFrame() {
        val omitted = opFrame(meshJson(2, 2, nineColors))
        val even = opFrame(meshJson(2, 2, nineColors, evenPositions()))
        assertEquals(omitted.pixels.toList(), even.pixels.toList(), "even grid equals omitted")
        val moved =
            opFrame(
                meshJson(
                    2,
                    2,
                    nineColors,
                    evenPositions().replace("[0.5,0.5]", "[0.2,0.8]"),
                )
            )
        assertNotEquals(omitted.pixels.toList(), moved.pixels.toList(), "moved centre vertex")
        val bicubic = opFrame(meshJson(2, 2, nineColors, ""","bicubic":true"""))
        assertNotEquals(omitted.pixels.toList(), bicubic.pixels.toList(), "bicubic")
        assertEquals(emptyList(), messages)
    }

    @Test
    fun aFourByFourMeshPaintsEveryInteriorPixelOpaque() {
        val colors = List(25) { "#%02X%02X%02X".format(10 + it * 9, 200 - it * 7, 30 + it * 8) }
        val ops = paintOps(paintJson(meshJson(4, 4, colors), border = false, shape = null))
        val frame = draw {
            val scope = remember { RenderScope(SurfaceState("s", "urn:test"), renderer) }
            val node = remember { ComponentNode("root", "Box", JsonObject(emptyMap())) }
            Box(scope.modifier(node, ops))
        }
        for (y in 1..62) for (x in 1..62) {
            assertEquals(0xFF, frame.at(x, y) ushr 24, "alpha at $x,$y")
        }
        assertEquals(emptyList(), messages)
    }

    private val corners = listOf(Color(RED), Color(BLUE), Color(GREEN), Color(YELLOW))

    private fun meshBrush(
        rows: Int = 1,
        columns: Int = 1,
        colors: List<Color> = listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow),
        positions: List<Offset> =
            listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(0f, 1f), Offset(1f, 1f)),
        bicubic: Boolean = false,
    ) = MeshGradientBrush(rows, columns, colors, positions, bicubic)

    @Test
    fun aZeroOrFractionalSizeDrawsAndEqualBrushesAreEqual() {
        val brush = meshBrush()
        brush.createShader(Size.Zero)
        brush.createShader(Size(0f, 100f))
        brush.createShader(Size(0.5f, 0.5f))
        draw { Box(Modifier.size(0.dp).background(brush)) }
        assertEquals(emptyList(), messages)
        assertEquals(brush, meshBrush())
        assertEquals(brush.hashCode(), meshBrush().hashCode())
        val others =
            listOf(
                meshBrush(rows = 2),
                meshBrush(columns = 2),
                meshBrush(colors = listOf(Color.Red, Color.Green, Color.Blue, Color.Black)),
                meshBrush(
                    positions =
                        listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(0f, 1f), Offset(0.9f, 1f))
                ),
                meshBrush(bicubic = true),
            )
        for (other in others) assertNotEquals(brush, other)
    }

    @Test
    fun aHugeBoxDrawsWithoutRasterisingMoreOrReporting() {
        val brush = meshBrush()
        brush.createShader(Size(20_000f, 20_000f))
        brush.createShader(Size(20_000f, 20_000f))
        assertEquals(emptyList(), messages)
        assertEquals(1, brush.rasterCount)
    }

    @Test
    fun aSizeChangeScalesTheOneBitmapOnBothAxesAndRasterisesOnce() {
        val brush = meshBrush(colors = corners)
        var width by mutableIntStateOf(64)
        var height by mutableIntStateOf(64)
        val scene =
            ImageComposeScene(200, 200, Density(1f), Dispatchers.Unconfined) {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    Box(Modifier.size(width.dp, height.dp).background(brush))
                }
            }
        try {
            var clock = 0L
            fun frame(): Frame {
                repeat(4) {
                    Snapshot.sendApplyNotifications()
                    scene.render(clock)
                    clock += 16_000_000
                }
                return snapshot(scene, 200, 200, clock)
            }

            fun assertAt(frame: Frame, w: Int, h: Int, label: String) {
                assertEquals(0, nearest(frame.at(1, 1)), "$label top-left")
                assertEquals(1, nearest(frame.at(w - 2, 1)), "$label top-right")
                assertEquals(2, nearest(frame.at(1, h - 2)), "$label bottom-left")
                assertEquals(3, nearest(frame.at(w - 2, h - 2)), "$label bottom-right")
                assertEquals(0, nearest(frame.at(w / 4, 1)), "$label quarter across the top")
                assertEquals(1, nearest(frame.at(3 * w / 4, 1)), "$label three quarters across")
                assertEquals(0, nearest(frame.at(1, h / 4)), "$label quarter down the left")
                assertEquals(2, nearest(frame.at(1, 7 * h / 8)), "$label seven eighths down")
            }
            assertAt(frame(), 64, 64, "64x64")
            width = 200
            height = 100
            assertAt(frame(), 200, 100, "200x100")
            assertEquals(1, brush.rasterCount)
            brush.createShader(Size(300f, 300f))
            assertEquals(1, brush.rasterCount)
        } finally {
            repeat(6) { scene.render(1_000_000_000L + it * 16_000_000L) }
            scene.close()
        }
        assertEquals(emptyList(), messages)
    }

    @Test
    fun aRasterisationThatFailsDrawsTheGradientWithOneDiagnostic() {
        val brush = meshBrush(colors = listOf(Color.Red))
        brush.createShader(Size(64f, 64f))
        assertEquals(0, brush.rasterCount)
        assertEquals(1, messages.size, messages.toString())
        assertTrue("could not be rasterised" in messages.single())
        brush.createShader(Size(100f, 100f))
        assertEquals(0, brush.rasterCount)
        assertEquals(1, messages.size, messages.toString())
    }

    /** The frame of [brush] as a 64 px background, and the budget units held while it drew. */
    private fun foldFrame(brush: String): Pair<Frame, Int> {
        val state = SurfaceState("s", "urn:test")
        val scope = RenderScope(state, renderer)
        val ops = paintOps(paintJson(brush, border = false, shape = null))
        var live = -1
        val frame = draw {
            Box(scope.modifier(node, ops))
            SideEffect { live = state.meshBrushBudget.live }
        }
        return frame to live
    }

    @Test
    fun aFullyFoldedMeshDrawsAsAMeshAndHoldsOneUnit() {
        val positions = List(25) { "[${(it % 5) % 2},${(it / 5) % 2}]" }.joinToString(",")
        val colors = listOf("#F03C3C") + List(24) { "#3CF03C" }
        val (frame, live) = foldFrame(meshJson(4, 4, colors, ""","positions":[$positions]"""))
        assertEquals(1, live, "a unit taken")
        assertEquals(2, nearest(frame.at(1, 1)), "the last patch covers the box")
        assertTrue(ERROR_RED !in frame.pixels, "no error box")
        assertEquals(emptyList(), messages)
    }

    @Test
    fun aRecompositionKeepsTheBrushAndItsBitmap() {
        val spec = BrushSpec.MeshGradient(1, 1, List(4) { literal(GREEN) })
        val scope = RenderScope(SurfaceState("s", "urn:test"), renderer)
        val brushes = mutableListOf<Brush>()
        var tick by mutableIntStateOf(0)
        val scene =
            ImageComposeScene(SIZE, SIZE, Density(1f), Dispatchers.Unconfined) {
                tick
                brushes += scope.brush(spec)
            }
        try {
            scene.render(0)
            tick = 1
            Snapshot.sendApplyNotifications()
            scene.render(16_000_000)
        } finally {
            scene.close()
        }
        assertTrue(brushes.size >= 2, "recomposed ${brushes.size} times")
        assertSame(brushes.first(), brushes.last())
    }

    @Test
    fun anUnresolvedTokenLeavesItsOwnVertexTransparentAndShiftsNothing() {
        val colors = listOf("#F03C3C", "missingToken", "#3CF03C", "#F0F03C")
        val frame = opFrame(meshJson(1, 1, colors))
        assertEquals(0, nearest(frame.at(1, 1)), "top-left")
        assertEquals(2, nearest(frame.at(1, 62)), "bottom-left")
        assertEquals(3, nearest(frame.at(62, 62)), "bottom-right")
        assertTrue(distance(frame.at(63, 0), WHITE) < 40, "top-right shows the backdrop")
        assertEquals(1, messages.size, messages.toString())
    }

    @Test
    fun degenerateAndHandBuiltSpecsNeverThrow() {
        val zeros = List(25) { "[0,0]" }.joinToString(",")
        val colors = List(25) { "#3CF03C" }
        opFrame(meshJson(4, 4, colors, ""","positions":[$zeros]"""))
        val four = List(4) { literal(GREEN) }
        val tooFew = BrushSpec.MeshGradient(1, 1, listOf(literal(RED), literal(BLUE)))
        brushFrame { brush(tooFew) }
        brushFrame { brush(BrushSpec.MeshGradient(0, 0, four)) }
        brushFrame { brush(BrushSpec.MeshGradient(99, 99, List(25) { literal(GREEN) })) }
        val even = List(9) { index -> (index % 3) / 2f to (index / 3) / 2f }
        val spec = BrushSpec.MeshGradient(2, 2, nineColors.map { literal(hex(it)) })
        val withHole =
            spec.copy(positions = even.toMutableList().also { it[4] = Float.NaN to Float.NaN })
        val a = brushFrame { brush(spec) }
        val b = brushFrame { brush(withHole) }
        assertEquals(
            a.pixels.toList(),
            b.pixels.toList(),
            "NaN vertex is at its even-grid position",
        )
    }

    private fun hex(text: String): Int = (0xFF000000L or text.drop(1).toLong(16)).toInt()

    // ---- the per-surface cap (L4) ----

    /** A row of 20x20 mesh boxes, one `scope.modifier` call each, over a scene 220 px wide. */
    private inner class Rig(content: @Composable (RenderScope, List<ModifierOp>) -> Unit) {
        val state = SurfaceState("s", "urn:test")
        val scope = RenderScope(state, renderer)
        private val ops =
            decodeModifierOps(
                    Json.parseToJsonElement(
                        """[{"type":"size","width":20,"height":20},{"type":"background","brush":${meshJson(1, 1, cornerHex)}}]"""
                    ) as JsonArray
                )
                .getOrThrow()
        private val scene =
            ImageComposeScene(220, 20, Density(1f), Dispatchers.Unconfined) { content(scope, ops) }
        private var clock = 0L

        /** Renders frames until nothing is left to recompose, and returns the last. */
        fun settle(): Frame {
            repeat(8) {
                Snapshot.sendApplyNotifications()
                scene.render(clock)
                clock += 16_000_000
            }
            return snapshot(scene, 220, 20, clock)
        }

        fun close() = scene.close()

        /** True when box [index] drew a mesh: its top-right pixel is nearest blue. */
        fun isMesh(frame: Frame, index: Int): Boolean = nearest(frame.at(index * 20 + 18, 1)) == 1
    }

    private fun withRig(
        content: @Composable (RenderScope, List<ModifierOp>) -> Unit,
        body: Rig.() -> Unit,
    ) {
        val rig = Rig(content)
        try {
            rig.body()
        } finally {
            rig.close()
        }
    }

    private val node = ComponentNode("root", "Box", JsonObject(emptyMap()))

    @Test
    fun theNinthBoxOnASurfaceDrawsTheFallbackAndReportsTheLimitOnce() {
        withRig({ scope, ops ->
            Row { repeat(9) { Box(scope.modifier(node, ops)) } }
        }) {
            val frame = settle()
            for (index in 0 until 8) assertTrue(isMesh(frame, index), "box $index")
            assertTrue(!isMesh(frame, 8), "the ninth box is the fallback")
            assertEquals(1, messages.size, messages.toString())
            assertTrue("limit of 8" in messages.single())
            assertEquals(8, state.meshBrushBudget.live)
        }
    }

    @Test
    fun aRefusedBoxBecomesAMeshWhenAGrantedOneLeaves() {
        val ids = mutableStateListOf(0, 1, 2, 3, 4, 5, 6, 7, 8)
        withRig({ scope, ops ->
            Row { for (id in ids) key(id) { Box(scope.modifier(node, ops)) } }
        }) {
            settle()
            assertEquals(8, state.meshBrushBudget.live)
            ids.removeAt(0)
            val frame = settle()
            for (index in 0 until 8) assertTrue(isMesh(frame, index), "box $index")
            assertEquals(8, state.meshBrushBudget.live)
        }
    }

    @Test
    fun twoMeshOpsOnOnePlacementHoldTwoUnits() {
        withRig({ scope, ops ->
            Box(scope.modifier(node, ops + ops.last()))
        }) {
            settle()
            assertEquals(2, state.meshBrushBudget.live)
        }
    }

    @Test
    fun fiveMeshesSwappedForFiveNewSitesAreAllMeshesOnceFramesSettle() {
        var generation by mutableIntStateOf(0)
        withRig({ scope, ops ->
            Row { for (i in 0 until 5) key(generation to i) { Box(scope.modifier(node, ops)) } }
        }) {
            settle()
            generation++
            val frame = settle()
            for (index in 0 until 5) assertTrue(isMesh(frame, index), "box $index")
            assertEquals(5, state.meshBrushBudget.live)
        }
    }

    @Test
    fun removingEveryBoxReturnsEveryUnitAndANewBoxGetsAMesh() {
        var count by mutableIntStateOf(3)
        withRig({ scope, ops ->
            Row { repeat(count) { Box(scope.modifier(node, ops)) } }
        }) {
            settle()
            assertEquals(3, state.meshBrushBudget.live)
            count = 0
            settle()
            assertEquals(0, state.meshBrushBudget.live)
            count = 1
            val frame = settle()
            assertTrue(isMesh(frame, 0))
            assertEquals(1, state.meshBrushBudget.live)
        }
    }

    // ---- cost (T8): printed, never asserted ----

    @Test
    fun printTheCostOfAThreeByThreeMeshAtPhoneSize() {
        val colors = List(16) { Color(0xFF000000.toInt() or (it * 0x101010)) }
        val positions = List(16) { Offset((it % 4) / 3f, (it / 4) / 3f) }
        val phone = Size(1080f, 2400f)
        val resized = Size(1080f, 2200f)
        fun median(runs: List<Long>) = runs.drop(2).sorted().let { it[it.size / 2] / 1_000_000.0 }
        for (bicubic in listOf(false, true)) {
            val fresh =
                List(12) {
                    val brush = MeshGradientBrush(3, 3, colors, positions, bicubic)
                    measureNanoTime { brush.createShader(phone) }
                }
            val sizeChange =
                List(12) {
                    val brush = MeshGradientBrush(3, 3, colors, positions, bicubic)
                    brush.createShader(phone)
                    measureNanoTime { brush.createShader(resized) }
                }
            println(
                "mesh 3x3 bicubic=$bicubic fresh brush createShader median ms: ${median(fresh)}"
            )
            println(
                "mesh 3x3 bicubic=$bicubic size change createShader median ms: ${median(sizeChange)}"
            )
        }
    }

    private companion object {
        const val SIZE = 64
        const val ERROR_RED = 0xFFFF0000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val CHILD = 0xFF123456.toInt()
        const val RED = 0xFFF03C3C.toInt()
        const val BLUE = 0xFF3C3CF0.toInt()
        const val GREEN = 0xFF3CF03C.toInt()
        const val YELLOW = 0xFFF0F03C.toInt()
        val PALETTE = listOf(RED, BLUE, GREEN, YELLOW)
    }
}
