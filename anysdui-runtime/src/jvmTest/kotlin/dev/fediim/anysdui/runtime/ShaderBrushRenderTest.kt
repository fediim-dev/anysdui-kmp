package dev.fediim.anysdui.runtime

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.validation.BrushSpec
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.MAX_MESH_PATCHES
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ShaderPresets
import dev.fediim.anysdui.validation.decodeModifierOps
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.skia.Bitmap

/**
 * #1413: every shader preset drawn through the real skiko runtime shader on JVM, and the fallback
 * path for a platform that cannot run one, reached through the `makeShader` seam.
 */
class ShaderBrushRenderTest {

    private val renderer =
        object : CatalogRenderer {
            override val catalogId = "urn:test:shader-brush"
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

    private fun blue(c: Int) = c and 0xFF

    private fun green(c: Int) = (c shr 8) and 0xFF

    private fun distance(a: Int, b: Int): Int =
        Math.abs(red(a) - red(b)) + Math.abs(green(a) - green(b)) + Math.abs(blue(a) - blue(b))

    /** Renders [content] at each of [nanos] and returns the frame after the last one. */
    private fun draw(
        nanos: List<Long> = listOf(0, 16_000_000, 32_000_000),
        content: @Composable () -> Unit,
    ): Frame {
        val scene = ImageComposeScene(SIZE, SIZE, Density(1f), Dispatchers.Unconfined) { content() }
        try {
            var image = scene.render(nanos.first())
            for (n in nanos.drop(1)) image = scene.render(n)
            val bitmap = Bitmap.makeFromImage(image)
            return Frame(SIZE, IntArray(SIZE * SIZE) { bitmap.getColor(it % SIZE, it / SIZE) })
        } finally {
            scene.close()
        }
    }

    private fun spec(
        preset: String,
        speed: Float = 0f,
        fallback: ColorSpec? = null,
        uniforms: Map<String, Float> = emptyMap(),
    ) =
        BrushSpec.Shader(
            preset = preset,
            colors =
                listOf(
                    ColorSpec.Literal(0xFFF03C3C.toInt()),
                    ColorSpec.Literal(0xFF3CF03C.toInt()),
                    ColorSpec.Literal(0xFF3C3CF0.toInt()),
                ),
            uniforms = uniforms,
            speed = speed,
            fallback = fallback,
        )

    private val colorsJson =
        """"colors":[{"type":"color","value":"#F03C3C"},{"type":"color","value":"#3CF03C"},{"type":"color","value":"#3C3CF0"}]"""

    private fun opsFor(preset: String, speed: Int, border: Boolean): List<ModifierOp> {
        val brush = """{"type":"shader","preset":"$preset",$colorsJson,"speed":$speed}"""
        val paint =
            if (border) """{"type":"border","width":16,"brush":$brush}"""
            else """{"type":"background","brush":$brush}"""
        return decodeModifierOps(
                Json.parseToJsonElement("""[{"type":"size","width":64,"height":64},$paint]""")
                    as JsonArray
            )
            .getOrThrow()
    }

    private fun opFrame(
        preset: String,
        speed: Int = 0,
        border: Boolean = false,
        nanos: List<Long> = listOf(0, 16_000_000, 32_000_000),
        reducedMotion: Boolean = false,
    ): Frame {
        val ops = opsFor(preset, speed, border)
        return draw(nanos) {
            val scope = remember { RenderScope(SurfaceState("s", "urn:test"), renderer) }
            val node = remember { ComponentNode("root", "Box", JsonObject(emptyMap())) }
            CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    Box(scope.modifier(node, ops))
                }
            }
        }
    }

    /** The brush from [resolve] painted as a 64 px background or border over white. */
    private fun brushFrame(
        border: Boolean,
        resolve: @Composable RenderScope.() -> Brush?,
    ): Frame = draw {
        val scope = remember { RenderScope(SurfaceState("s", "urn:test"), renderer) }
        val brush = with(scope) { resolve() }
        Box(Modifier.fillMaxSize().background(Color.White)) {
            Box(
                Modifier.size(64.dp).let {
                    if (border) it.border(BorderStroke(16.dp, brush!!)) else it.background(brush!!)
                }
            )
        }
    }

    private val noSupport: (String, Map<String, FloatArray>) -> Shader? = { _, _ -> null }

    private fun distinct(frame: Frame) = frame.pixels.toSet().size

    @Test
    fun everyPresetDrawsAsBackgroundAndBorder() {
        for (preset in ShaderPresets.names) {
            for (border in listOf(false, true)) {
                val frame = opFrame(preset, border = border)
                val label = "$preset border=$border"
                assertEquals(0, frame.pixels.count { it == ERROR_RED }, "$label error box")
                assertTrue(distinct(frame) > 8, "$label has ${distinct(frame)} colours")
                assertEquals(emptyList(), messages, "$label diagnostics")
                val fallback = brushFrame(border) { resolveShaderBrush(spec(preset), noSupport) }
                assertNotEquals(fallback.pixels.toList(), frame.pixels.toList(), "$label fallback")
                messages.clear()
            }
        }
    }

    @Test
    fun radialGlowIsNearerTheFirstColorAtTheCentreThanAtTheCorner() {
        val frame = opFrame("radialGlow")
        val first = 0xFFF03C3C.toInt()
        assertTrue(distance(frame.at(32, 32), first) < distance(frame.at(0, 0), first))
    }

    @Test
    fun auroraMovesOnlyWhileSpeedIsAboveZeroAndMotionIsNotReduced() {
        val still = listOf<Long>(0, 16_000_000)
        val later = listOf<Long>(0, 16_000_000, 500_000_000, 516_000_000)
        fun same(speed: Int, reduced: Boolean = false) =
            opFrame("aurora", speed, nanos = still, reducedMotion = reduced).pixels.toList() ==
                opFrame("aurora", speed, nanos = later, reducedMotion = reduced).pixels.toList()
        assertEquals(false, same(speed = 1), "speed 1 moves")
        assertTrue(same(speed = 0), "speed 0 is static")
        assertTrue(same(speed = 1, reduced = true), "reduced motion is static")
    }

    @Test
    fun anExplicitFallbackFillsEveryPixel() {
        val red = ColorSpec.Literal(0xFFFF0000.toInt())
        val frame =
            brushFrame(border = false) {
                resolveShaderBrush(spec("aurora", fallback = red), noSupport)
            }
        assertTrue(frame.pixels.take(SIZE * SIZE).all { it == ERROR_RED })
    }

    @Test
    fun withoutAFallbackTheColorsFormALinearGradient() {
        val two =
            BrushSpec.Shader(
                "aurora",
                listOf(
                    ColorSpec.Literal(0xFFFF0000.toInt()),
                    ColorSpec.Literal(0xFF0000FF.toInt()),
                ),
            )
        val frame = brushFrame(border = false) { resolveShaderBrush(two, noSupport) }
        assertTrue(red(frame.at(1, 1)) > 200 && blue(frame.at(1, 1)) < 60)
        assertTrue(blue(frame.at(62, 62)) > 200 && red(frame.at(62, 62)) < 60)
    }

    @Test
    fun anUnsupportedPresetReportsOneDiagnosticForTwoBoxesOverThreeFrames() {
        draw {
            val scope = remember { RenderScope(SurfaceState("s", "urn:test"), renderer) }
            val a = with(scope) { resolveShaderBrush(spec("noiseGrain"), noSupport) }
            val b = with(scope) { resolveShaderBrush(spec("noiseGrain"), noSupport) }
            Box(Modifier.size(64.dp).background(a!!))
            Box(Modifier.size(64.dp).background(b!!))
        }
        assertEquals(1, messages.size, messages.toString())
        assertTrue("noiseGrain" in messages.single())
    }

    @Test
    fun aShaderThatFailsAtDrawTimeShowsTheGradient() {
        var calls = 0
        val failsAfterProbe: (String, Map<String, FloatArray>) -> Shader? = { program, uniforms ->
            if (calls++ == 0) makeRuntimeShader(program, uniforms) else null
        }
        val frame =
            brushFrame(border = false) { resolveShaderBrush(spec("aurora"), failsAfterProbe) }
        assertNotEquals(WHITE, frame.at(32, 32))
        assertTrue(calls >= 2, "drawn after the probe")
    }

    @Test
    fun aZeroSizeBoxDrawsAndEqualBrushesAreEqual() {
        val make = noSupport
        val a = PresetShaderBrush(spec("aurora"), listOf(Color.Red, Color.Blue), 0f, make)
        val b = PresetShaderBrush(spec("aurora"), listOf(Color.Red, Color.Blue), 0f, make)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        a.createShader(Size.Zero)
        draw { Box(Modifier.size(0.dp).background(a)) }
    }

    @Test
    fun theSchemaBranchAndTheShaderPresetsTableAgree() {
        val file =
            listOf("", "../")
                .map { File("${it}contract/catalogs/anysdui_types.compose-foundation.json") }
                .first { it.isFile }
        val types = Json.parseToJsonElement(file.readText()).jsonObject
        val branch =
            types
                .getValue("\$defs")
                .jsonObject
                .getValue("BrushRef")
                .jsonObject
                .getValue("oneOf")
                .jsonArray
                .map { it.jsonObject }
                .single { "preset" in it.getValue("properties").jsonObject }
        val props = branch.getValue("properties").jsonObject
        fun names(node: kotlinx.serialization.json.JsonElement) =
            node.jsonObject.getValue("enum").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(ShaderPresets.names, names(props.getValue("preset")))
        assertEquals(
            ShaderPresets.names
                .flatMap { ShaderPresets.uniforms(it)!!.map { u -> u.name } }
                .distinct(),
            names(props.getValue("uniforms").jsonObject.getValue("propertyNames")),
        )
        assertEquals(
            ShaderPresets.MAX_COLORS,
            props.getValue("colors").jsonObject.getValue("maxItems").jsonPrimitive.content.toInt(),
        )
        assertEquals(
            ShaderPresets.MIN_COLORS,
            props.getValue("colors").jsonObject.getValue("minItems").jsonPrimitive.content.toInt(),
        )
        val speed = props.getValue("speed").jsonObject
        assertEquals(
            ShaderPresets.SPEED_RANGE.start,
            speed.getValue("minimum").jsonPrimitive.content.toFloat(),
        )
        assertEquals(
            ShaderPresets.SPEED_RANGE.endInclusive,
            speed.getValue("maximum").jsonPrimitive.content.toFloat(),
        )
        assertEquals(
            ShaderPresets.names.maxOf { ShaderPresets.uniforms(it)!!.size },
            props
                .getValue("uniforms")
                .jsonObject
                .getValue("maxProperties")
                .jsonPrimitive
                .content
                .toInt(),
        )
    }

    @Test
    fun theMeshSchemaBranchAndTheMaxMeshPatchesAgree() {
        val file =
            listOf("", "../")
                .map { File("${it}contract/catalogs/anysdui_types.compose-foundation.json") }
                .first { it.isFile }
        val branch =
            Json.parseToJsonElement(file.readText())
                .jsonObject
                .getValue("\$defs")
                .jsonObject
                .getValue("BrushRef")
                .jsonObject
                .getValue("oneOf")
                .jsonArray
                .map { it.jsonObject }
                .single {
                    it.getValue("properties")
                        .jsonObject
                        .getValue("type")
                        .jsonObject["const"]
                        ?.jsonPrimitive
                        ?.content == "meshGradient"
                }
        val props = branch.getValue("properties").jsonObject
        fun number(node: kotlinx.serialization.json.JsonElement, key: String) =
            node.jsonObject.getValue(key).jsonPrimitive.content.toInt()
        val vertexCount = (MAX_MESH_PATCHES + 1) * (MAX_MESH_PATCHES + 1)
        for (field in listOf("rows", "columns")) {
            assertEquals(MAX_MESH_PATCHES, number(props.getValue(field), "maximum"), field)
            assertEquals(1, number(props.getValue(field), "minimum"), field)
        }
        for (field in listOf("colors", "positions")) {
            assertEquals(vertexCount, number(props.getValue(field), "maxItems"), field)
            assertEquals(4, number(props.getValue(field), "minItems"), field)
        }
    }

    private companion object {
        const val SIZE = 64
        const val ERROR_RED = 0xFFFF0000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
