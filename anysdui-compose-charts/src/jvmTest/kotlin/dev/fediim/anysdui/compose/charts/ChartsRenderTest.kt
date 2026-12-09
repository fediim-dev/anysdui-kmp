package dev.fediim.anysdui.compose.charts

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.compose.charts.anysdui.generated.ComposeChartsRenderer
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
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
 * #1153: every chart draws from bound data under STRICT validation, keeps its bounds, and never
 * throws on empty, extreme or oversized data. Frames are drawn off screen; the runtime's
 * unknown-component box has a pure red border (`0xFFFF0000`), so a red pixel means a component did
 * not render.
 */
class ChartsRenderTest {

    // Gradle runs this module's tests from its directory; an IDE may run them from the root.
    private fun contract(path: String): File =
        listOf(File("../contract/catalogs/$path"), File("contract/catalogs/$path")).first {
            it.exists()
        }

    private fun strictHost(): SurfaceHost =
        SurfaceHost(
            listOf(
                CatalogRegistration(
                    ComposeChartsRenderer,
                    CatalogValidator.fromJsonString(
                        contract("compose-charts-catalog.json").readText()
                    ),
                )
            ),
            validationMode = ValidationMode.STRICT,
        )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun component(
        type: String,
        props: String,
        width: Int = 380,
        height: Int = 260,
        label: String = "\"label\":\"A chart\",",
    ): String =
        """{"id":"root","component":"$type",$label$props,"modifier":[{"type":"size","width":$width,"height":$height}]}"""

    private fun create(host: SurfaceHost, componentJson: String, data: String = "{}") {
        host.apply(
            CreateSurface(
                SURFACE,
                ComposeChartsRenderer.catalogId,
                components = listOf(json(componentJson)),
                dataModel = json(data),
            )
        )
    }

    private data class Example(
        val name: String,
        val surface: String,
        val width: Int,
        val height: Int,
    )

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
                        renderer = ComposeChartsRenderer,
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

    private fun series(name: String, values: List<String>) =
        """{"name":"$name","values":[${values.joinToString(",")}]}"""

    private fun numbers(count: Int, value: (Int) -> String = { (it % 7 + 1).toString() }) =
        List(count) { value(it) }

    private fun labels(count: Int) = List(count) { "\"x$it\"" }

    private fun lineData(seriesJson: List<String>, xLabels: List<String> = labels(3)) =
        """{"d":{"series":[${seriesJson.joinToString(",")}],"labels":[${xLabels.joinToString(",")}]}}"""

    private val lineProps = """"series":{"@path":"/d/series"},"xLabels":{"@path":"/d/labels"}"""
    private val barProps = """"series":{"@path":"/d/series"},"categories":{"@path":"/d/labels"}"""

    private fun sliceData(slices: List<Pair<String, String>>) =
        """{"d":{"slices":[${slices.joinToString(",") { (l, v) -> """{"label":"$l","value":$v}""" }}]}}"""

    private val pieProps = """"slices":{"@path":"/d/slices"}"""

    // --- T2: a path-bound series passes STRICT and renders -------------------------------------

    @Test
    fun aPathBoundSeriesPassesStrictValidationAndDraws() {
        val host = strictHost()
        host.apply(
            CreateSurface(
                "sales",
                ComposeChartsRenderer.catalogId,
                components =
                    listOf(
                        json(
                            component(
                                "LineChart",
                                """"series":{"@path":"/sales/series"},"xLabels":{"@path":"/sales/months"}""",
                                label = "\"label\":\"Monthly sales by region\",",
                            )
                        )
                    ),
                dataModel =
                    json(
                        """{"sales":{"months":["Jan","Feb","Mar"],"series":[{"name":"North","values":[12,15,11]},{"name":"South","values":[8,9,14]}]}}"""
                    ),
            )
        )
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertTrue(host.surfaces.containsKey("sales"), "STRICT accepted the surface")
        val frame = draw(host, "sales")
        frame.assertNoErrorBox("a component drew the runtime's error box")
        assertTrue(frame.hasDrawing(), "the frame is blank")
    }

    @Test
    fun aChartWithoutALabelFailsStrictValidationNamingLabel() {
        val host = strictHost()
        create(
            host,
            component("LineChart", lineProps, label = ""),
            lineData(listOf(series("a", numbers(3)))),
        )
        val errors = host.emittedErrors.toList()
        assertTrue(errors.isNotEmpty(), "STRICT accepted a chart without a label")
        assertTrue(errors.any { "label" in it.toString() }, "no error names label: $errors")
    }

    @Test
    fun anUnknownComponentDrawsNoErrorBoxAndIsLogged() {
        val host = SurfaceHost()
        host.apply(
            CreateSurface(
                SURFACE,
                ComposeChartsRenderer.catalogId,
                components = listOf(json("""{"id":"root","component":"NoSuchChart"}""")),
            )
        )
        val frame = draw(host)
        assertFalse(frame.hasErrorBox(), "the unknown type draws no red box")
        assertTrue(frame.fallbackLogged(), "the unknown type is logged: ${frame.diagnostics}")
    }

    // --- T3: every shape of data draws ---------------------------------------------------------

    private fun example(name: String): List<A2uiMessage> =
        Json.parseToJsonElement(contract("compose-charts/examples/$name.json").readText())
            .jsonArray
            .map { A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, it) }

    @Test
    fun everyAppendixAExampleDrawsUnderStrictValidation() {
        for ((name, surface, width, height) in
            listOf(
                Example("line-chart-sales", "sales", 400, 300),
                Example("bar-chart-visits", "visits", 400, 300),
                Example("pie-chart-budget", "budget", 300, 300),
                Example("sparkline-price", "price", 96, 24),
            )) {
            val host = strictHost()
            example(name).forEach(host::apply)
            assertEquals(emptyList(), host.emittedErrors.toList(), name)
            val frame = draw(host, surface, width, height)
            frame.assertNoErrorBox("$name drew the error box")
            assertTrue(frame.hasDrawing(), "$name is blank")
            assertEquals(emptyList(), frame.diagnostics, name)
        }
    }

    private fun drawsChart(type: String, props: String, data: String): Frame {
        val host = strictHost()
        create(host, component(type, props), data)
        assertEquals(emptyList(), host.emittedErrors.toList())
        val frame = draw(host)
        frame.assertNoErrorBox("$type drew the error box")
        return frame
    }

    @Test
    fun aStackedBarAndASinglePointDraw() {
        assertTrue(
            drawsChart(
                    "BarChart",
                    "$barProps,\"stacked\":true",
                    lineData(listOf(series("a", numbers(3)), series("b", numbers(3)))),
                )
                .hasDrawing()
        )
        assertTrue(
            drawsChart("BarChart", barProps, lineData(listOf(series("a", numbers(1))), labels(1)))
                .hasDrawing()
        )
        assertTrue(
            drawsChart("LineChart", lineProps, lineData(listOf(series("a", numbers(1))), labels(1)))
                .hasDrawing()
        )
    }

    @Test
    fun aValidSeriesNextToAnAllGapOrEmptySeriesDraws() {
        for (type in listOf("LineChart" to lineProps, "BarChart" to barProps)) {
            val gaps = series("gaps", listOf("null", "\"x\"", "\"NaN\""))
            for (other in listOf(gaps, series("empty", emptyList()))) {
                val frame =
                    drawsChart(
                        type.first,
                        type.second,
                        lineData(listOf(series("ok", numbers(3)), other)),
                    )
                assertTrue(frame.hasDrawing(), "${type.first} with $other is blank")
            }
        }
    }

    @Test
    fun shortBlankAndMissingLabelsDraw() {
        for (type in listOf("LineChart" to lineProps, "BarChart" to barProps)) {
            for (xLabels in
                listOf(listOf("\"a\""), listOf("\"\"", "\" \"", "\"c\""), emptyList<String>())) {
                val frame =
                    drawsChart(
                        type.first,
                        type.second,
                        lineData(listOf(series("ok", numbers(5))), xLabels),
                    )
                assertTrue(frame.hasDrawing(), "${type.first} with labels $xLabels is blank")
            }
            // A labels path with no data yet.
            val noLabels =
                drawsChart(
                    type.first,
                    type.second.replace("/d/labels", "/nothing/yet"),
                    lineData(listOf(series("ok", numbers(5)))),
                )
            assertTrue(noLabels.hasDrawing(), "${type.first} without labels is blank")
        }
    }

    /**
     * The rows of [frame] that hold the donut and nothing else. The legend is left-aligned, so each
     * of its lines starts at the left edge with an icon; the donut is centred and, when the legend
     * takes half the height or more, no wider than half the frame. A row is the donut's when it has
     * a pixel and every pixel lies in the middle half of the width.
     */
    private fun donutRows(frame: Frame, width: Int, height: Int): List<Int> =
        (0 until height).filter { y ->
            val xs = (0 until width).filter { x -> frame.pixels[y * width + x] != 0 }
            xs.isNotEmpty() && xs.all { it in width / 4..width * 3 / 4 }
        }

    @Test
    fun aDonutWithFiftySlicesAndATallLegendKeepsTheCircleInTheTopHalf() =
        assertFiftySliceDonutInTopHalf(220)

    @Test
    fun aShortDonutWithFiftySlicesStillDrawsItsCircle() {
        // The 50-label legend is taller than these boxes on every platform.
        assertFiftySliceDonutInTopHalf(160)
        assertFiftySliceDonutInTopHalf(100)
    }

    @Test
    fun aDonutWithFiftySlicesAndNoSetHeightKeepsItsWholeLegend() {
        val host = strictHost()
        create(
            host,
            """{"id":"root","component":"PieChart","label":"A chart",$pieProps,"donut":true,"modifier":[{"type":"size","width":220}]}""",
            sliceData(List(50) { "Cat $it" to (it + 1).toString() }),
        )
        val frame = draw(host, SURFACE, 220, 800)
        frame.assertNoErrorBox()
        val lastRow =
            (0 until 800).last { y -> (0 until 220).any { frame.pixels[y * 220 + it] != 0 } }
        // With room to grow, Vico's 232-px chart area keeps the circle and the whole legend goes
        // below it: far past 348, where a legend cut to half of that area would end.
        assertTrue(lastRow in 379 until 799, "the chart ends at row $lastRow of 800")
    }

    private fun assertFiftySliceDonutInTopHalf(height: Int) {
        val host = strictHost()
        create(
            host,
            component("PieChart", "$pieProps,\"donut\":true", 220, height),
            sliceData(List(50) { "Cat $it" to (it + 1).toString() }),
        )
        assertEquals(emptyList(), host.emittedErrors.toList())
        // The scene is 100 px taller than the chart, so a legend drawn past its bottom edge shows.
        val frame = draw(host, SURFACE, 220, height + 100)
        frame.assertNoErrorBox()
        assertTrue(frame.hasDrawing(), "the legend and the donut left nothing to draw at $height")
        val rows = donutRows(frame, 220, height)
        // Strictly below full height: the circle is drawn. At least half: the circle fits in the
        // top half, so the legend has the rest. A legend that would leave the circle no room is
        // cut, so Vico always keeps a circle.
        assertTrue(rows.isNotEmpty(), "no donut was drawn at $height")
        assertTrue(rows.max() < height / 2, "the donut reaches row ${rows.max()} of $height: $rows")
        val below =
            (height until height + 100).filter { y ->
                (0 until 220).any { frame.pixels[y * 220 + it] != 0 }
            }
        assertEquals(
            emptyList(),
            below,
            "the legend is drawn past the chart's bottom edge at $height",
        )
    }

    @Test
    fun anEmptyOrAllGapSeriesDrawsTheBoxWithoutThrowing() {
        for (data in
            listOf(
                lineData(emptyList()),
                lineData(listOf(series("e", emptyList()))),
                lineData(listOf(series("g", listOf("null", "\"x\"")))),
                "{}",
            )) {
            for (type in listOf("LineChart" to lineProps, "BarChart" to barProps)) {
                val frame = drawsChart(type.first, type.second, data)
                assertEquals(emptyList(), frame.diagnostics)
            }
        }
        val spark = strictHost()
        create(
            spark,
            component("Sparkline", """"values":{"@path":"/d/v"}""", 96, 24),
            """{"d":{"v":[]}}""",
        )
        draw(spark, SURFACE, 96, 24).assertNoErrorBox()
    }

    // --- T4: the bounds report once per count --------------------------------------------------

    private fun cutMessages(frame: Frame) = frame.diagnostics.filter { "draws the first" in it }

    @Test
    fun oneDiagnosticNamesEachCutCount() {
        fun report(type: String, props: String, data: String, width: Int = 380) =
            strictHost().let { host ->
                create(host, component(type, props, width), data)
                cutMessages(draw(host))
            }

        assertEquals(
            listOf("AnySDUI: LineChart draws the first 12 of 13 series."),
            report("LineChart", lineProps, lineData(List(13) { series("s$it", numbers(3)) })),
        )
        assertEquals(
            listOf("AnySDUI: BarChart draws the first 500 of 501 points."),
            report("BarChart", barProps, lineData(listOf(series("a", numbers(501))))),
        )
        assertEquals(
            listOf("AnySDUI: PieChart draws the first 50 of 51 slices."),
            report("PieChart", pieProps, sliceData(List(51) { "s$it" to "${it + 1}" })),
        )
        assertEquals(
            listOf("AnySDUI: Sparkline draws the first 500 of 501 values."),
            report(
                "Sparkline",
                """"values":{"@path":"/d/v"}""",
                """{"d":{"v":[${numbers(501).joinToString(",")}]}}""",
            ),
        )
    }

    @Test
    fun theBoundItselfReportsNothing() {
        fun report(type: String, props: String, data: String) =
            strictHost().let { host ->
                create(host, component(type, props), data)
                cutMessages(draw(host))
            }
        assertEquals(
            emptyList(),
            report("LineChart", lineProps, lineData(List(12) { series("s$it", numbers(500)) })),
        )
        assertEquals(
            emptyList(),
            report("PieChart", pieProps, sliceData(List(50) { "s$it" to "${it + 1}" })),
        )
        assertEquals(
            emptyList(),
            report(
                "Sparkline",
                """"values":{"@path":"/d/v"}""",
                """{"d":{"v":[${numbers(500).joinToString(",")}]}}""",
            ),
        )
    }

    private fun updateSeries(host: SurfaceHost, count: Int) {
        host.apply(
            UpdateDataModel(
                SURFACE,
                "/d",
                json(lineData(List(count) { series("s$it", numbers(3)) }))["d"]!!,
            )
        )
    }

    @Test
    fun aSecondFrameRepeatsNothing() {
        val host = strictHost()
        create(
            host,
            component("LineChart", lineProps),
            lineData(List(13) { series("s$it", numbers(3)) }),
        )
        // The same count again, from fresh data: nothing more is reported.
        val frame = draw(host) { updateSeries(host, 13) }
        assertEquals(1, cutMessages(frame).size, "${frame.diagnostics}")
    }

    @Test
    fun aDataUpdateToAHigherCountReportsOneMore() {
        val host = strictHost()
        create(
            host,
            component("LineChart", lineProps),
            lineData(List(13) { series("s$it", numbers(3)) }),
        )
        val frame = draw(host) { updateSeries(host, 14) }
        assertEquals(
            listOf(
                "AnySDUI: LineChart draws the first 12 of 13 series.",
                "AnySDUI: LineChart draws the first 12 of 14 series.",
            ),
            cutMessages(frame),
        )
    }

    // --- T5: extremes --------------------------------------------------------------------------

    private val timings = mutableListOf<String>()

    private fun timed(name: String, block: () -> Frame): Frame {
        val start = System.nanoTime()
        val frame = block()
        val millis = (System.nanoTime() - start) / 1_000_000
        timings += "$name: $millis ms"
        println("T5 timing: $name: $millis ms")
        frame.assertNoErrorBox("$name drew the error box")
        return frame
    }

    private fun draws(
        type: String,
        props: String,
        data: String,
        w: Int = 380,
        h: Int = 260,
    ): Frame {
        val host = strictHost()
        create(host, component(type, props, w, h), data)
        return draw(host, SURFACE, w + 20, h + 20)
    }

    @Test
    fun extremeValuesNeverThrow() {
        val big = 12
        val pm = numbers(500) { if (it % 2 == 0) "1.0E15" else "-1.0E15" }
        val tiny = numbers(500) { "1.0E-300" }
        val equal = numbers(500) { "5" }
        for ((type, props) in listOf("LineChart" to lineProps, "BarChart" to barProps)) {
            for ((name, values) in
                listOf(
                    "alternating ±1e15" to pm,
                    "all 1e-300" to tiny,
                    "all 5e-324" to numbers(500) { "5.0E-324" },
                    "all equal" to equal,
                )) {
                val data = lineData(List(big) { series("s$it", values) }, labels(500))
                val frame = timed("$type $name 12x500") { draws(type, props, data) }
                assertTrue(frame.hasDrawing(), "$type $name is blank")
            }
            timed("$type single points") {
                draws(type, props, lineData(List(big) { series("s$it", numbers(1)) }, labels(1)))
            }
        }
    }

    @Test
    fun aStackedBarAboveTheBoundDrawsTheBoxAndNeverThrows() {
        val data = lineData(List(12) { series("s$it", numbers(10) { "1.0E308" }) })
        val frame =
            timed("stacked 12 x +1e308") { draws("BarChart", "$barProps,\"stacked\":true", data) }
        assertFalse(frame.hasDrawing(), "values above 1e15 are gaps, so only the box remains")
    }

    @Test
    fun extremePieSlicesNeverThrow() {
        val dropped =
            timed("pie 3.5e38 slice") {
                draws(
                    "PieChart",
                    pieProps,
                    sliceData(listOf("big" to "3.5E38", "a" to "2", "b" to "3")),
                )
            }
        assertTrue(dropped.hasDrawing())
        val zeros =
            timed("pie all zero") {
                draws("PieChart", pieProps, sliceData(listOf("a" to "0", "b" to "0")))
            }
        assertFalse(zeros.hasDrawing())
        val tiny =
            timed("pie only 1e-50") {
                draws("PieChart", pieProps, sliceData(listOf("a" to "1.0E-50")))
            }
        assertFalse(tiny.hasDrawing())
    }

    @Test
    fun twelveLongNamesNeverThrowInASmallLineChartOrAPieChart() {
        val name = "n".repeat(64)
        timed("legend 12x64 on 96x24 line") {
            draws(
                "LineChart",
                lineProps,
                lineData(List(12) { series("$name$it".take(64), numbers(3)) }),
                96,
                24,
            )
        }
        timed("legend 12x64 on 220x220 pie") {
            draws(
                "PieChart",
                pieProps,
                sliceData(List(12) { "$name$it".take(64) to "${it + 1}" }),
                220,
                220,
            )
        }
    }

    private companion object {
        const val SURFACE = "test"
        const val ERROR_RED = 0xFFFF0000.toInt()
    }
}
