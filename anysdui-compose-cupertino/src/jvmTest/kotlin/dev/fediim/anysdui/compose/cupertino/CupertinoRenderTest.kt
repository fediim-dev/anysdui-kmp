package dev.fediim.anysdui.compose.cupertino

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jetbrains.skia.Bitmap

/**
 * #1154: every Cupertino control draws from bound data under STRICT validation, keeps its bounds,
 * and never throws on empty, extreme or oversized data. Frames are drawn off screen; the runtime's
 * unknown-component box has a pure red border (`0xFFFF0000`), so a red pixel means a component did
 * not render.
 */
class CupertinoRenderTest {

    // Gradle runs this module's tests from its directory; an IDE may run them from the root.
    private fun contract(path: String): File =
        listOf(File("../contract/catalogs/$path"), File("contract/catalogs/$path")).first {
            it.exists()
        }

    private fun strictHost(): SurfaceHost =
        SurfaceHost(
            listOf(
                CatalogRegistration(
                    ComposeCupertinoRenderer,
                    CatalogValidator.fromJsonString(
                        contract("compose-cupertino-catalog.json").readText()
                    ),
                )
            ),
            validationMode = ValidationMode.STRICT,
        )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun component(type: String, props: String): String =
        """{"id":"root","component":"$type",$props}"""

    private fun create(host: SurfaceHost, componentJson: String, data: String = "{}") {
        host.apply(
            CreateSurface(
                SURFACE,
                ComposeCupertinoRenderer.catalogId,
                components = listOf(json(componentJson)),
                dataModel = json(data),
            )
        )
    }

    private class Frame(val pixels: IntArray, val diagnostics: List<String>) {
        fun hasErrorBox() = pixels.any { it == ERROR_RED }

        /** Whether the runtime logged a render fallback: an unknown type or a reference cycle. */
        fun fallbackLogged() = diagnostics.any {
            "[UNKNOWN_COMPONENT_TYPE]" in it || "[CYCLIC_REFERENCE]" in it
        }

        /** The absence check: no red box and no fallback line in the log. */
        fun assertNoErrorBox(message: String = "drew the error box") {
            assertFalse(hasErrorBox(), message)
            assertFalse(fallbackLogged(), "$message: a render fallback was logged")
        }

        fun hasDrawing() = pixels.distinct().size > 4
    }

    /** Draws the surface, runs [between], draws again, and returns the last frame. */
    private fun draw(
        host: SurfaceHost,
        surfaceId: String = SURFACE,
        width: Int = 400,
        height: Int = 300,
        between: () -> Unit = {},
    ): Frame {
        val diagnostics = mutableListOf<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            val scene =
                ImageComposeScene(width, height, Density(1f), Dispatchers.Unconfined) {
                    SduiSurface(
                        host = host,
                        surfaceId = surfaceId,
                        renderer = ComposeCupertinoRenderer,
                    )
                }
            try {
                scene.render(0)
                between()
                val bitmap = Bitmap.makeFromImage(scene.render(16_000_000))
                val pixels = IntArray(width * height) { bitmap.getColor(it % width, it / width) }
                return Frame(pixels, diagnostics.toList())
            } finally {
                scene.close()
            }
        } finally {
            SduiDiagnostics.handler = previous
        }
    }

    private fun example(name: String): List<A2uiMessage> =
        Json.parseToJsonElement(contract("compose-cupertino/examples/$name.json").readText())
            .jsonArray
            .map { A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, it) }

    // --- T2: the Appendix A examples pass STRICT and render ------------------------------------

    @Test
    fun everyAppendixAExampleDrawsUnderStrictValidation() {
        for ((name, surface) in
            listOf(
                "cupertino-activity-loading" to "loading",
                "cupertino-alert-delete" to "notes",
                "cupertino-button-continue" to "onboarding",
                "cupertino-segments-range" to "stats",
                "cupertino-slider-volume" to "player",
                "cupertino-switch-wifi" to "settings",
            )) {
            val host = strictHost()
            example(name).forEach(host::apply)
            assertEquals(emptyList(), host.emittedErrors.toList(), name)
            val frame = draw(host, surface)
            frame.assertNoErrorBox("$name drew the error box")
            assertTrue(frame.hasDrawing(), "$name is blank")
            assertEquals(emptyList(), frame.diagnostics, name)
        }
    }

    @Test
    fun aSwitchWithoutALabelFailsStrictValidationNamingLabel() {
        val host = strictHost()
        create(host, component("CupertinoSwitch", """"value":{"@path":"/d/on"}"""))
        val errors = host.emittedErrors.toList()
        assertTrue(errors.isNotEmpty(), "STRICT accepted a switch without a label")
        assertTrue(errors.any { "label" in it.toString() }, "no error names label: $errors")
    }

    @Test
    fun anUnknownComponentDrawsNoErrorBoxAndIsLogged() {
        val host = SurfaceHost()
        host.apply(
            CreateSurface(
                SURFACE,
                ComposeCupertinoRenderer.catalogId,
                components = listOf(json("""{"id":"root","component":"NoSuchControl"}""")),
            )
        )
        val frame = draw(host)
        assertFalse(frame.hasErrorBox(), "the unknown type draws no red box")
        assertTrue(frame.fallbackLogged(), "the unknown type is logged: ${frame.diagnostics}")
    }

    // --- T2: edges draw without throwing and without error red ---------------------------------

    private fun drawsWithoutRed(componentJson: String, data: String = "{}"): Frame {
        val host = strictHost()
        create(host, componentJson, data)
        assertEquals(emptyList(), host.emittedErrors.toList(), componentJson)
        val frame = draw(host)
        frame.assertNoErrorBox("drew the error box: $componentJson")
        return frame
    }

    private fun options(count: Int): String =
        List(count) { """{"label":"Opt $it","value":"o$it"}""" }.joinToString(",", "[", "]")

    @Test
    fun segmentsWithZeroOneAndSevenOptionsDraw() {
        for (count in listOf(0, 1, 7)) {
            drawsWithoutRed(
                component(
                    "CupertinoSegmentedControl",
                    """"options":${options(count)},"value":{"@path":"/d/s"}""",
                ),
                """{"d":{"s":"o0"}}""",
            )
        }
        assertTrue(
            drawsWithoutRed(
                    component(
                        "CupertinoSegmentedControl",
                        """"options":${options(7)},"value":{"@path":"/d/s"}""",
                    ),
                    """{"d":{"s":"o0"}}""",
                )
                .hasDrawing()
        )
    }

    private fun slider(min: String, max: String, value: String = """{"@path":"/d/v"}""") =
        component("CupertinoSlider", """"value":$value,"min":$min,"max":$max""")

    @Test
    fun slidersWithUndrawableRangesAndAnyValueDraw() {
        for ((min, max) in listOf("10" to "0", "5" to "5", "-1e308" to "1e308", "0" to "4e38")) {
            assertTrue(drawsWithoutRed(slider(min, max), """{"d":{"v":40}}""").hasDrawing())
        }
        for (stored in listOf("\"40\"", "true", "1e9", "null", "-1e9")) {
            assertTrue(
                drawsWithoutRed(slider("0", "100"), """{"d":{"v":$stored}}""").hasDrawing(),
                "bound $stored",
            )
        }
    }

    @Test
    fun aSwitchBoundToTheStringTrueDrawsOn() {
        val frame =
            drawsWithoutRed(
                component("CupertinoSwitch", """"label":"Wi-Fi","value":{"@path":"/d/on"}"""),
                """{"d":{"on":"true"}}""",
            )
        assertTrue(frame.hasDrawing())
    }

    @Test
    fun aStoppedIndicatorDrawsNothingAndNoError() {
        val frame =
            drawsWithoutRed(component("CupertinoActivityIndicator", """"animating":false"""))
        assertFalse(frame.hasDrawing())
        assertTrue(
            drawsWithoutRed(component("CupertinoActivityIndicator", """"animating":true"""))
                .hasDrawing()
        )
    }

    @Test
    fun aButtonWithoutAFillAndWithOneBothDraw() {
        for (filled in listOf("false", "true")) {
            val frame =
                drawsWithoutRed(
                    component(
                        "CupertinoButton",
                        """"label":"Go","filled":$filled,"onClick":{"event":{"name":"go"}}""",
                    )
                )
            assertTrue(frame.hasDrawing(), "filled=$filled")
        }
    }

    // --- T4: diagnostics over two frames -------------------------------------------------------

    private fun cutMessages(frame: Frame) = frame.diagnostics.filter { "draws the first" in it }

    private fun segments(count: Int) =
        component("CupertinoSegmentedControl", """"options":${options(count)},"value":"o0"""")

    private fun resend(host: SurfaceHost, componentJson: String) {
        host.apply(UpdateComponents(SURFACE, listOf(json(componentJson))))
    }

    @Test
    fun sevenOptionsGiveOneDiagnosticAndSixGiveNone() {
        val seven = strictHost()
        create(seven, segments(7))
        assertEquals(
            listOf("AnySDUI: CupertinoSegmentedControl draws the first 6 of 7 options."),
            cutMessages(draw(seven)),
        )
        val six = strictHost()
        create(six, segments(6))
        assertEquals(emptyList(), cutMessages(draw(six)))
    }

    @Test
    fun resendingTheSameCountRepeatsNothingAndAHigherCountReportsOneMore() {
        val same = strictHost()
        create(same, segments(7))
        assertEquals(1, cutMessages(draw(same) { resend(same, segments(7)) }).size)

        val higher = strictHost()
        create(higher, segments(7))
        assertEquals(
            listOf(
                "AnySDUI: CupertinoSegmentedControl draws the first 6 of 7 options.",
                "AnySDUI: CupertinoSegmentedControl draws the first 6 of 8 options.",
            ),
            cutMessages(draw(higher) { resend(higher, segments(8)) }),
        )
    }

    private fun correctedMessages(frame: Frame) = frame.diagnostics.filter { "not drawable" in it }

    @Test
    fun aCorrectedSliderRangeGivesOneDiagnosticPerMinAndMax() {
        val bad = strictHost()
        create(bad, slider("10", "0"), """{"d":{"v":1}}""")
        assertEquals(
            listOf(
                "AnySDUI: CupertinoSlider range min=10.0 max=0.0 is not drawable; using 0.0..1.0."
            ),
            correctedMessages(draw(bad)),
        )

        val same = strictHost()
        create(same, slider("10", "0"), """{"d":{"v":1}}""")
        assertEquals(1, correctedMessages(draw(same) { resend(same, slider("10", "0")) }).size)

        val other = strictHost()
        create(other, slider("10", "0"), """{"d":{"v":1}}""")
        assertEquals(2, correctedMessages(draw(other) { resend(other, slider("5", "5")) }).size)

        val fine = strictHost()
        create(fine, slider("0", "100"), """{"d":{"v":1}}""")
        assertEquals(emptyList(), correctedMessages(draw(fine)))
    }

    private companion object {
        const val SURFACE = "s"
        const val ERROR_RED = 0xFFFF0000.toInt()
    }
}
