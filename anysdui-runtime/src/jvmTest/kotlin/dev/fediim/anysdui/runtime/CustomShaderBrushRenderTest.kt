@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.runtime

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.BrushSpec
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.MAX_SHADER_SOURCE_LENGTH
import dev.fediim.anysdui.validation.MAX_SHADER_UNIFORMS
import dev.fediim.anysdui.validation.SduiDiagnostics
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.skia.Bitmap

/**
 * #1414: a custom shader brush through the real skiko runtime shader on JVM: off by default, caps,
 * compile failure and the Android API gate, each ending in the fallback with one diagnostic.
 */
class CustomShaderBrushRenderTest {

    private val renderer =
        object : CatalogRenderer {
            override val catalogId = "urn:test:custom-shader"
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

    private class Frame(val pixels: IntArray) {
        fun at(x: Int, y: Int): Int = pixels[y * SIZE + x]
    }

    private val redColor = 0xFFFF0000.toInt()
    private val blueColor = 0xFF0000FF.toInt()
    private val fallbackRed = BrushSpec.Solid(ColorSpec.Literal(redColor))

    private fun blueSource(tag: String) =
        "// $tag\nhalf4 main(float2 p) { return half4(0.0, 0.0, 1.0, 1.0); }"

    private fun custom(
        source: String,
        floats: Map<String, Float> = emptyMap(),
        colors: Map<String, ColorSpec> = emptyMap(),
    ) = BrushSpec.CustomShader(source, fallbackRed, floats, colors)

    private var factoryCalls = 0

    private val realFactory: (String, Map<String, FloatArray>) -> Shader? = { source, uniforms ->
        factoryCalls++
        makeRuntimeShader(source, uniforms)
    }

    @Composable
    private fun Boxes(
        host: SurfaceHost?,
        spec: BrushSpec.CustomShader,
        make: (String, Map<String, FloatArray>) -> Shader?,
        boxes: Int,
        sideDp: Int,
    ) {
        val scope = remember {
            val state = SurfaceState("s", "urn:test")
            state.attachHost(host)
            RenderScope(state, renderer)
        }
        Box(Modifier.fillMaxSize().background(Color.White)) {
            Row {
                repeat(boxes) {
                    val brush = with(scope) { resolveCustomShaderBrush(spec, make) }
                    Box(Modifier.size(sideDp.dp).background(brush))
                }
            }
        }
    }

    /** Renders [boxes] boxes of the first side of [sides] for three frames, cycling [sides]. */
    private fun render(
        host: SurfaceHost?,
        spec: BrushSpec.CustomShader,
        make: (String, Map<String, FloatArray>) -> Shader? = realFactory,
        boxes: Int = 2,
        sides: List<Int> = listOf(24),
    ): Frame {
        val side = mutableStateOf(sides.first())
        val scene =
            ImageComposeScene(SIZE, SIZE, Density(1f), Dispatchers.Unconfined) {
                Boxes(host, spec, make, boxes, side.value)
            }
        try {
            var image = scene.render(0)
            for ((i, nanos) in listOf(16_000_000L, 32_000_000L).withIndex()) {
                side.value = sides[(i + 1) % sides.size]
                image = scene.render(nanos)
            }
            val bitmap = Bitmap.makeFromImage(image)
            return Frame(IntArray(SIZE * SIZE) { bitmap.getColor(it % SIZE, it / SIZE) })
        } finally {
            scene.close()
        }
    }

    private fun assertEveryProbe(frame: Frame, side: Int, expected: Int, label: String) {
        for (x in listOf(4, side - 4, side + 4, 2 * side - 4)) {
            for (y in listOf(4, side - 4)) {
                assertEquals(expected, frame.at(x, y), "$label at $x,$y")
            }
        }
    }

    private val onHost = { SurfaceHost(allowCustomShaderSource = true) }

    // AC2

    @Test
    fun offHostDrawsTheFallbackWithOneDiagnosticAndCompilesNothing() {
        val frame = render(SurfaceHost(), custom(blueSource("off-host")))
        assertEveryProbe(frame, 24, redColor, "default host")
        assertEquals(1, messages.size, messages.toString())
        assertTrue("off on this host" in messages.single())
        assertEquals(0, factoryCalls)
    }

    @Test
    fun noHostDrawsTheFallbackWithOneDiagnosticAndCompilesNothing() {
        val frame = render(null, custom(blueSource("no-host")))
        assertEveryProbe(frame, 24, redColor, "no host")
        assertEquals(1, messages.size, messages.toString())
        assertEquals(0, factoryCalls)
    }

    // AC3

    @Test
    fun validSourceDrawsOnTheRealFactoryWithNoDiagnostic() {
        val frame = render(onHost(), custom(blueSource("valid")))
        assertEveryProbe(frame, 24, blueColor, "blue")
        assertEquals(emptyList(), messages)
    }

    @Test
    fun aFloatAndAColorUniformReachThePixels() {
        val source =
            "uniform float g;\nuniform half4 c;\nhalf4 main(float2 p) { return half4(c.r, g, c.b, 1.0); }"
        val cyan =
            render(
                onHost(),
                custom(source, mapOf("g" to 1f), mapOf("c" to ColorSpec.Literal(blueColor))),
            )
        assertEveryProbe(cyan, 24, 0xFF00FFFF.toInt(), "g=1, c=blue")
        val yellow =
            render(
                onHost(),
                custom(source, mapOf("g" to 1f), mapOf("c" to ColorSpec.Literal(redColor))),
            )
        assertEveryProbe(yellow, 24, 0xFFFFFF00.toInt(), "g=1, c=red")
        val blueOnly =
            render(
                onHost(),
                custom(source, mapOf("g" to 0f), mapOf("c" to ColorSpec.Literal(blueColor))),
            )
        assertEveryProbe(blueOnly, 24, blueColor, "g=0, c=blue")
        assertEquals(emptyList(), messages)
    }

    @Test
    fun invalidSourceDrawsTheFallbackWithOneDiagnosticAndDoesNotThrow() {
        // Two sides, so the boxes recompose: each box compiles once, not once per frame.
        val frame = render(onHost(), custom("half4 main("), sides = listOf(24, 20))
        assertEveryProbe(frame, 24, redColor, "invalid source")
        assertEquals(1, messages.size, messages.toString())
        assertTrue("did not compile" in messages.single())
        assertEquals(2, factoryCalls)
    }

    @Test
    fun anOverLengthSourceDrawsTheFallbackWithOneCapsDiagnosticAndNoFactoryCall() {
        val source =
            blueSource("long").let { it + " ".repeat(MAX_SHADER_SOURCE_LENGTH + 1 - it.length) }
        assertEquals(MAX_SHADER_SOURCE_LENGTH + 1, source.length)
        val frame = render(onHost(), custom(source))
        assertEveryProbe(frame, 24, redColor, "over length")
        assertEquals(1, messages.size, messages.toString())
        assertTrue("is over the caps" in messages.single())
        assertEquals(0, factoryCalls)
    }

    @Test
    fun tooManyUniformsDrawTheFallbackWithOneCapsDiagnosticAndNoFactoryCall() {
        val floats = (0..MAX_SHADER_UNIFORMS).associate { "u$it" to 1f }
        assertEquals(MAX_SHADER_UNIFORMS + 1, floats.size)
        val frame = render(onHost(), custom(blueSource("many"), floats))
        assertEveryProbe(frame, 24, redColor, "33 uniforms")
        assertEquals(1, messages.size, messages.toString())
        assertTrue("is over the caps" in messages.single())
        assertEquals(0, factoryCalls)
    }

    @Test
    fun floatsAndColorsCountTogetherTowardsTheUniformCap() {
        val floats = (1..17).associate { "f$it" to 1f }
        val colors = (1..16).associate { "c$it" to ColorSpec.Literal(blueColor) }
        val frame = render(onHost(), custom(blueSource("mixed"), floats, colors))
        assertEveryProbe(frame, 24, redColor, "17 floats and 16 colors")
        assertEquals(1, messages.size, messages.toString())
        assertTrue("is over the caps" in messages.single())
        assertEquals(0, factoryCalls)
    }

    @Test
    fun aNonFiniteFloatDrawsTheFallbackWithOneCapsDiagnosticAndNoFactoryCall() {
        val frame = render(onHost(), custom(blueSource("nan"), mapOf("u" to Float.NaN)))
        assertEveryProbe(frame, 24, redColor, "NaN uniform")
        assertEquals(1, messages.size, messages.toString())
        assertTrue("is over the caps" in messages.single())
        assertEquals(0, factoryCalls)
    }

    @Test
    fun threeBoxSizesCostOneFactoryCall() {
        val frame =
            render(onHost(), custom(blueSource("sizes")), boxes = 1, sides = listOf(16, 20, 24))
        assertEquals(blueColor, frame.at(8, 8))
        assertEquals(1, factoryCalls)
        assertEquals(emptyList(), messages)
    }

    @Test
    fun anUndeclaredUniformIsPinnedAtItsObservedBehaviour() {
        val frame = render(onHost(), custom(blueSource("undeclared"), mapOf("nope" to 1f)))
        // Observed: skia's RuntimeShaderBuilder ignores an undeclared uniform, so the shader draws
        // with no diagnostic. Android's setFloatUniform throws instead, and its factory then gives
        // null (the fallback with one FAILED diagnostic).
        assertEveryProbe(frame, 24, blueColor, "undeclared uniform")
        assertEquals(emptyList(), messages)
    }

    @Test
    fun theSchemaCapsEqualTheConstants() {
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
                .single { "source" in it.getValue("properties").jsonObject }
        val props = branch.getValue("properties").jsonObject
        assertEquals(
            MAX_SHADER_SOURCE_LENGTH,
            props.getValue("source").jsonObject.getValue("maxLength").jsonPrimitive.int,
        )
        assertEquals(
            MAX_SHADER_UNIFORMS,
            props.getValue("uniforms").jsonObject.getValue("maxProperties").jsonPrimitive.int,
        )
    }

    // AC4

    @Test
    fun theApiGateIsClosedBelow33AndOpenFrom33() {
        assertFalse(runtimeShaderAllowedOn(28))
        assertFalse(runtimeShaderAllowedOn(32))
        assertTrue(runtimeShaderAllowedOn(33))
        assertTrue(runtimeShaderAllowedOn(37))
    }

    @Test
    fun aFactoryGatedAt32DrawsTheFallbackWithOneDiagnostic() {
        val gated: (String, Map<String, FloatArray>) -> Shader? = { source, uniforms ->
            if (runtimeShaderAllowedOn(32)) makeRuntimeShader(source, uniforms) else null
        }
        val frame = render(onHost(), custom(blueSource("gate-32")), make = gated)
        assertEveryProbe(frame, 24, redColor, "gated at 32")
        assertEquals(1, messages.size, messages.toString())
        assertTrue("cannot run on this platform" in messages.single())
    }

    @Test
    fun aFactoryGatedAt33DrawsTheShader() {
        val gated: (String, Map<String, FloatArray>) -> Shader? = { source, uniforms ->
            if (runtimeShaderAllowedOn(33)) makeRuntimeShader(source, uniforms) else null
        }
        val frame = render(onHost(), custom(blueSource("gate-33")), make = gated)
        assertEveryProbe(frame, 24, blueColor, "gated at 33")
        assertEquals(emptyList(), messages)
    }

    private companion object {
        const val SIZE = 64
    }
}
