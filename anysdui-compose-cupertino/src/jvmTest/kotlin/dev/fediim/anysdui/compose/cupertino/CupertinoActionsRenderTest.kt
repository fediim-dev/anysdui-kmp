package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.FixtureTransport
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SduiTransport
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jetbrains.skia.Bitmap

/**
 * #1479: the floating button, the three chip styles and the multi-select segmented control draw
 * inside their box in the colours of the surface theme or the mode, under STRICT validation unless
 * a case says LENIENT. Frames are drawn off screen at 3x, the surface in a sized box that is not
 * clipped, inside a page.
 */
class CupertinoActionsRenderTest {

    private fun contract(path: String): File =
        listOf(File("../contract/catalogs/$path"), File("contract/catalogs/$path")).first {
            it.exists()
        }

    private fun host(mode: ValidationMode, transport: SduiTransport? = null): SurfaceHost =
        SurfaceHost(
            listOf(
                CatalogRegistration(
                    ComposeCupertinoRenderer,
                    CatalogValidator.fromJsonString(
                        contract("compose-cupertino-catalog.json").readText()
                    ),
                )
            ),
            validationMode = mode,
            transport = transport,
        )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private enum class Hosting {
        Plain,
        TinyHorizontalScroll,
    }

    /** One surface in a [boxW] x [boxH] dp box at [BOX_X], [BOX_X] of a 3x scene. */
    private inner class Rig(
        validation: ValidationMode,
        private val surfaceId: String,
        hosting: Hosting = Hosting.Plain,
        val boxW: Int = BOX_W,
        val boxH: Int = BOX_H,
        setup: (SurfaceHost) -> Unit,
    ) {
        val transport = FixtureTransport(emptyList())
        val host = host(validation, transport)

        /**
         * Whether the runtime told the agent about a node it replaced with a zero-size fallback.
         */
        fun unknownReported() =
            transport.sentMessages.any {
                it is A2uiError.Surface && it.code == A2uiError.UNKNOWN_COMPONENT_TYPE
            }

        val messages = mutableListOf<String>()
        var page by mutableStateOf(Color.White)
        private var nanos = 0L

        init {
            setup(host)
        }

        val scene =
            ImageComposeScene(W, H, Density(3f), Dispatchers.Unconfined) {
                Box(Modifier.fillMaxSize().background(page)) {
                    Box(Modifier.offset(BOX_X.dp, BOX_X.dp).size(boxW.dp, boxH.dp)) {
                        val surface: @Composable () -> Unit = {
                            SduiSurface(
                                host,
                                surfaceId,
                                ComposeCupertinoRenderer,
                                errorComponent = { _, error ->
                                    messages += error.message.orEmpty()
                                    Box(Modifier.border(1.dp, Color.Red).padding(8.dp)) {
                                        BasicText(
                                            error.message.orEmpty(),
                                            style = TextStyle(color = Color.Red),
                                        )
                                    }
                                },
                            )
                        }
                        when (hosting) {
                            Hosting.Plain -> surface()
                            Hosting.TinyHorizontalScroll ->
                                Box(
                                    Modifier.size(40.dp, 20.dp)
                                        .horizontalScroll(rememberScrollState())
                                ) {
                                    surface()
                                }
                        }
                    }
                }
            }

        val state
            get() = host.getSurface(surfaceId)!!

        fun mode(mode: ThemeMode) {
            state.updateMode(mode)
            page = if (mode == ThemeMode.DARK) Color.Black else Color.White
        }

        /** Renders 300 ms in three steps and reads the last frame. */
        fun frame(): IntArray {
            repeat(3) {
                nanos += 100_000_000
                val image = scene.render(nanos)
                if (it == 2) {
                    val bitmap = Bitmap.makeFromImage(image)
                    return IntArray(W * H) { index -> bitmap.getColor(index % W, index / W) }
                }
            }
            error("unreachable")
        }

        fun close() = scene.close()
    }

    private fun created(components: List<String>, data: String = DATA): (SurfaceHost) -> Unit = {
        it.apply(
            CreateSurface(
                SURFACE,
                ComposeCupertinoRenderer.catalogId,
                components = components.map(::json),
                dataModel = json(data),
            )
        )
    }

    private fun exampleSetup(name: String): (SurfaceHost) -> Unit = { host ->
        Json.parseToJsonElement(contract("compose-cupertino/examples/$name.json").readText())
            .jsonArray
            .map { A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, it) }
            .forEach(host::apply)
    }

    // --- pixels ----------------------------------------------------------------------------------

    private fun IntArray.at(dpX: Float, dpY: Float): Int =
        this[((BOX_X + dpY) * 3).toInt() * W + ((BOX_X + dpX) * 3).toInt()]

    private fun IntArray.count(
        color: Color,
        tol: Int = 2,
        xs: IntRange = 0 until W,
        ys: IntRange = 0 until H,
    ): Int {
        var found = 0
        for (y in ys) for (x in xs) if (this[y * W + x].isColor(color, tol)) found++
        return found
    }

    private fun dp(from: Float, to: Float): IntRange =
        ((BOX_X + from) * 3).toInt()..((BOX_X + to) * 3).toInt()

    private fun inBox(x: Int, y: Int, boxW: Int, boxH: Int) =
        x in BOX_X * 3 until (BOX_X + boxW) * 3 && y in BOX_X * 3 until (BOX_X + boxH) * 3

    private fun IntArray.outsideIs(page: Color, boxW: Int, boxH: Int): Boolean {
        for (y in 0 until H) for (x in 0 until W) {
            if (!inBox(x, y, boxW, boxH) && this[y * W + x] != page.toArgb()) return false
        }
        return true
    }

    private fun IntArray.drawsInsideBox(page: Color, boxW: Int, boxH: Int): Boolean {
        for (y in BOX_X * 3 until (BOX_X + boxH) * 3) for (x in
            BOX_X * 3 until (BOX_X + boxW) * 3) {
            if (this[y * W + x] != page.toArgb()) return true
        }
        return false
    }

    private fun CupertinoColor.of(dark: Boolean) = if (dark) this.dark else light

    private fun Int.isColor(color: Color, tol: Int = 1): Boolean {
        val want = color.toArgb()
        return (0..2).all { shift ->
            val s = shift * 8
            abs(((this shr s) and 0xFF) - ((want shr s) and 0xFF)) <= tol
        }
    }

    /** The square inscribed in the 56 dp circle at the box's top-left. */
    private val circleSquare = dp(8.5f, 47.5f)

    /** What a case checks beyond the generic checks: the [frame] drawn in a mode. */
    private class Probe(val frame: IntArray, val dark: Boolean, val label: String)

    // --- components ------------------------------------------------------------------------------

    private val styles = listOf("assist", "input", "suggestion")

    private fun fab(extra: String = "", label: String = """"label":"Add"""") =
        """{"id":"root","component":"CupertinoFloatingButton",$label,"onClick":{"event":{"name":"go"}}$extra}"""

    private fun chip(
        style: String,
        extra: String = "",
        label: String = """"label":"Hi"""",
        onClick: String = ""","onClick":{"event":{"name":"go"}}""",
    ) = """{"id":"root","component":"CupertinoChip","style":"$style",$label$onClick$extra}"""

    private val abc =
        """[{"label":"A","value":"a"},{"label":"B","value":"b"},{"label":"C","value":"c"}]"""

    private fun multi(
        value: String = """{"@path":"/ab"}""",
        options: String = abc,
        extra: String = "",
    ) =
        """{"id":"root","component":"CupertinoMultiSegmentedControl","options":$options,"value":$value$extra}"""

    private val badge = """{"id":"b","component":"CupertinoBadge"}"""

    /**
     * One rendering case.
     *
     * @property check Further checks on the frame drawn in each mode.
     */
    private class Case(
        val name: String,
        val validation: ValidationMode,
        val surface: String,
        val setup: (SurfaceHost) -> Unit,
        val errors: Int = 0,
        val redBox: Boolean = false,
        val hosting: Hosting = Hosting.Plain,
        val box: Pair<Int, Int> = BOX_W to BOX_H,
        val check: (Probe) -> Unit = {},
    )

    private fun strict(
        name: String,
        components: List<String>,
        box: Pair<Int, Int> = BOX_W to BOX_H,
        hosting: Hosting = Hosting.Plain,
        check: (Probe) -> Unit = {},
    ) =
        Case(
            name,
            ValidationMode.STRICT,
            SURFACE,
            created(components),
            0,
            false,
            hosting,
            box,
            check,
        )

    private fun example(name: String, surface: String, check: (Probe) -> Unit) =
        Case(name, ValidationMode.STRICT, surface, exampleSetup(name), check = check)

    private fun lenient(
        name: String,
        components: List<String>,
        errors: Int = 0,
        redBox: Boolean = false,
        check: (Probe) -> Unit = {},
    ) =
        Case(
            name,
            ValidationMode.LENIENT,
            SURFACE,
            created(components),
            errors,
            redBox,
            check = check,
        )

    // --- the checks of the cases -----------------------------------------------------------------

    private fun Probe.inCircle(color: CupertinoColor) =
        frame.count(color.of(dark), xs = circleSquare, ys = circleSquare)

    private fun buttonLabelDrawn(probe: Probe) {
        assertTrue(probe.inCircle(CupertinoColor.OnTint) > 0, "${probe.label} drew no label")
        assertTrue(probe.inCircle(CupertinoColor.Tint) > 0, "${probe.label} drew no fill")
    }

    /** The fill [role] has at half opacity over the page of [dark]'s mode. */
    private fun halfOver(role: Color, dark: Boolean) =
        if (dark) Color(role.red / 2f, role.green / 2f, role.blue / 2f) else halfOverPage(role)

    /** A disabled button: its fill is the half-opacity tint, never the full one. */
    private fun buttonDrawnDisabled(probe: Probe) {
        val tint = CupertinoColor.Tint.of(probe.dark)
        assertTrue(
            probe.frame.count(halfOver(tint, probe.dark), xs = circleSquare, ys = circleSquare) > 0,
            "${probe.label} drew no half-opacity fill",
        )
        assertEquals(
            0,
            probe.frame.count(tint, xs = circleSquare, ys = circleSquare),
            "${probe.label} drew the full fill",
        )
    }

    /** A disabled chip: its fill is the half-opacity role colour, never the full one. */
    private fun chipDrawnDisabled(style: String): (Probe) -> Unit = { probe ->
        val role =
            (if (style == "suggestion") CupertinoColor.Separator else CupertinoColor.Track).of(
                probe.dark
            )
        assertTrue(
            probe.frame.count(halfOver(role, probe.dark)) >= 100,
            "${probe.label} drew no half-opacity fill",
        )
        assertTrue(probe.frame.count(role) < 100, "${probe.label} drew the full fill")
    }

    /** The 16 dp mark of an input chip in an 80 dp wide box. */
    private val markRegion = dp(56f, 72f) to dp(8f, 24f)

    private fun markCheck(style: String, whole: Boolean): (Probe) -> Unit = { probe ->
        val (xs, ys) = if (whole) dp(0f, 300f) to dp(0f, 32f) else markRegion
        // Exact colour: the antialiased edge of the label text can pass for a near match.
        val found =
            probe.frame.count(
                CupertinoColor.SecondaryLabel.of(probe.dark),
                tol = 0,
                xs = xs,
                ys = ys,
            )
        if (style == "input") assertTrue(found > 0, "${probe.label} drew no mark")
        else assertEquals(0, found, "${probe.label} drew a mark")
        val filled = probe.frame.at(5f, 16f).isColor(CupertinoColor.Track.of(probe.dark))
        assertEquals(style != "suggestion", filled, "${probe.label} fill")
    }

    /** SegmentPill in the centre row of the capsule. */
    private fun pills(probe: Probe) =
        probe.frame.count(
            CupertinoColor.SegmentPill.of(probe.dark),
            tol = 0,
            xs = dp(4f, 296f),
            ys = dp(15f, 17f),
        )

    private fun capsuleTrack(probe: Probe) =
        probe.frame.count(
            CupertinoColor.Track.of(probe.dark),
            xs = dp(4f, 296f),
            ys = dp(0f, 32f),
        )

    private fun noSelection(probe: Probe) {
        assertTrue(capsuleTrack(probe) > 0, "${probe.label} drew no capsule")
        assertEquals(0, pills(probe), "${probe.label} shows a selected segment")
    }

    /** A capsule with no segment: 4 dp tall, so only its centre row is probed. */
    private fun emptyCapsule(probe: Probe) {
        val xs = dp(10f, 290f)
        val ys = dp(1.5f, 2.5f)
        val track = CupertinoColor.Track.of(probe.dark)
        val pill = CupertinoColor.SegmentPill.of(probe.dark)
        assertTrue(probe.frame.count(track, xs = xs, ys = ys) > 0, "${probe.label} no capsule")
        assertEquals(0, probe.frame.count(pill, tol = 0, xs = xs, ys = ys), probe.label)
    }

    private fun someSelection(probe: Probe) {
        assertTrue(capsuleTrack(probe) > 0, "${probe.label} drew no capsule")
        assertTrue(pills(probe) > 0, "${probe.label} shows no selected segment")
    }

    /** A disabled control: the capsule and the selected segment are drawn at half opacity. */
    private fun someSelectionDisabled(probe: Probe) {
        val track = halfOver(CupertinoColor.Track.of(probe.dark), probe.dark)
        val pill = halfOver(CupertinoColor.SegmentPill.of(probe.dark), probe.dark)
        val xs = dp(4f, 296f)
        assertTrue(
            probe.frame.count(track, xs = xs, ys = dp(0f, 32f)) > 0,
            "${probe.label} no capsule",
        )
        assertTrue(
            probe.frame.count(pill, xs = xs, ys = dp(15f, 17f)) > 0,
            "${probe.label} no pill",
        )
    }

    private fun cases(): List<Case> {
        val long = "w".repeat(100)
        val cases = mutableListOf<Case>()
        // CupertinoFloatingButton
        cases += example("cupertino-floating-button-add", "compose", ::buttonLabelDrawn)
        cases += strict("fab required only", listOf(fab()), check = ::buttonLabelDrawn)
        cases +=
            strict(
                "fab enabled absent path",
                listOf(fab(""","enabled":{"@path":"/none"}""")),
                check = ::buttonDrawnDisabled,
            )
        cases +=
            strict(
                "fab enabled string",
                listOf(fab(""","enabled":{"@path":"/x"}""")),
                check = ::buttonDrawnDisabled,
            )
        cases +=
            strict(
                "fab long label",
                listOf(fab(label = """"label":"$long"""")),
                check = ::buttonLabelDrawn,
            )
        cases +=
            strict(
                "fab icon draws no label",
                listOf(fab(""","icon":"b""""), badge),
                check = { probe ->
                    assertTrue(
                        probe.inCircle(CupertinoColor.Destructive) > 0,
                        "${probe.label} drew no icon",
                    )
                    assertEquals(
                        0,
                        probe.inCircle(CupertinoColor.OnTint),
                        "${probe.label} drew the label beside the icon",
                    )
                },
            )
        cases +=
            lenient(
                "fab icon id missing",
                listOf(fab(""","icon":"missing"""")),
                redBox = true,
            )
        cases += lenient("fab icon number", listOf(fab(""","icon":5""")), 1, true)
        cases +=
            lenient(
                "fab without onClick",
                listOf("""{"id":"root","component":"CupertinoFloatingButton","label":"Add"}"""),
                1,
                true,
            )
        cases +=
            lenient(
                "fab without label",
                listOf(
                    """{"id":"root","component":"CupertinoFloatingButton","onClick":{"event":{"name":"go"}}}"""
                ),
                1,
                true,
            )
        cases +=
            lenient(
                "fab label absent path",
                listOf(fab(label = """"label":{"@path":"/none"}""")),
                redBox = true,
            )
        cases +=
            lenient(
                "fab label object",
                listOf(fab(label = """"label":{"@path":"/obj"}""")),
                redBox = true,
            )
        cases += strict("fab in a 20 dp tall box", listOf(fab()), box = BOX_W to 20)
        // CupertinoChip
        cases += example("cupertino-chip-reply", "replies", markCheck("suggestion", true))
        for (style in styles) {
            val mark = markCheck(style, whole = true)
            cases += strict("$style required only", listOf(chip(style)), check = mark)
            cases +=
                strict(
                    "$style enabled absent path",
                    listOf(chip(style, ""","enabled":{"@path":"/none"}""")),
                    check = chipDrawnDisabled(style),
                )
            cases +=
                strict(
                    "$style enabled string",
                    listOf(chip(style, ""","enabled":{"@path":"/x"}""")),
                    check = chipDrawnDisabled(style),
                )
            cases +=
                strict(
                    "$style long label in 80 dp",
                    listOf(chip(style, label = """"label":"$long"""")),
                    box = 80 to 100,
                    check = markCheck(style, whole = false),
                )
            cases += lenient("$style without onClick", listOf(chip(style, onClick = "")), 1, true)
            cases +=
                lenient(
                    "$style without label",
                    listOf(
                        """{"id":"root","component":"CupertinoChip","style":"$style","onClick":{"event":{"name":"go"}}}"""
                    ),
                    1,
                    true,
                )
            cases +=
                lenient(
                    "$style label absent path",
                    listOf(chip(style, label = """"label":{"@path":"/none"}""")),
                    redBox = true,
                )
            cases +=
                lenient(
                    "$style label object",
                    listOf(chip(style, label = """"label":{"@path":"/obj"}""")),
                    redBox = true,
                )
        }
        cases +=
            strict(
                "chip without style",
                listOf(
                    """{"id":"root","component":"CupertinoChip","label":"Hi","onClick":{"event":{"name":"go"}}}"""
                ),
                check = { probe ->
                    val (xs, ys) = chipLabel
                    assertTrue(
                        probe.frame.at(5f, 16f).isColor(CupertinoColor.Track.of(probe.dark)),
                        "${probe.label} default fill",
                    )
                    assertTrue(
                        probe.frame.count(CupertinoColor.Tint.of(probe.dark), xs = xs, ys = ys) >=
                            1,
                        "${probe.label} default label",
                    )
                },
            )
        cases += lenient("chip style unknown", listOf(chip("x")), 1, true)
        // CupertinoMultiSegmentedControl
        for ((name, value) in
            listOf(
                "absent path" to """{"@path":"/none"}""",
                "number" to """{"@path":"/n"}""",
                "object" to """{"@path":"/obj"}""",
                "json null" to """{"@path":"/z"}""",
                "string" to """{"@path":"/x"}""",
            )) {
            cases += strict("multi value $name", listOf(multi(value)), check = ::noSelection)
        }
        cases += strict("multi bound list", listOf(multi()), check = ::someSelection)
        cases +=
            strict(
                "multi list holding a number",
                listOf(multi("""{"@path":"/l"}""")),
                check = ::someSelection,
            )
        cases += strict("multi literal list", listOf(multi("""["a"]""")))
        cases += example("cupertino-multi-segments-toppings", "pizza", ::someSelection)
        cases +=
            strict("multi empty options", listOf(multi(options = "[]")), check = ::emptyCapsule)
        for ((name, options) in
            listOf(
                "number option" to "[5]",
                "option without value" to """[{"label":"A"},{"label":"B","value":"b"}]""",
                "blank label" to """[{"label":"  ","value":"a"},{"label":"B","value":"b"}]""",
                "label absent path" to
                    """[{"label":{"@path":"/none"},"value":"a"},{"label":"B","value":"b"}]""",
                "label json null" to
                    """[{"label":{"@path":"/z"},"value":"a"},{"label":"B","value":"b"}]""",
                "long label" to """[{"label":"$long","value":"a"},{"label":"B","value":"b"}]""",
                "seven options" to
                    (1..7).joinToString(",", "[", "]") { """{"label":"L$it","value":"v$it"}""" },
            )) {
            cases +=
                strict(
                    "multi $name",
                    listOf(multi(options = options)),
                    check = { probe ->
                        assertTrue(capsuleTrack(probe) > 0, "${probe.label} no capsule")
                    },
                )
        }
        cases += strict("multi 20 dp tall box", listOf(multi("""["a"]""")), box = BOX_W to 20)
        cases +=
            strict(
                "multi unbounded width",
                listOf(multi("""["a"]""")),
                box = 40 to 20,
                hosting = Hosting.TinyHorizontalScroll,
            )
        cases += strict("multi without onClick", listOf(multi()), check = ::someSelection)
        for (path in listOf("/none", "/x")) {
            cases +=
                strict(
                    "multi enabled bound to $path",
                    listOf(multi(extra = ""","enabled":{"@path":"$path"}""")),
                    check = ::someSelectionDisabled,
                )
        }
        // The generated renderer reads a non-array `options` as none and passes any `value` on; a
        // missing `options` or `value` is a required-property error.
        cases +=
            lenient("multi options number", listOf(multi(options = "5")), check = ::emptyCapsule)
        cases += lenient("multi value number", listOf(multi("5")), check = ::noSelection)
        cases +=
            lenient(
                "multi without options",
                listOf(
                    """{"id":"root","component":"CupertinoMultiSegmentedControl","value":["a"]}"""
                ),
                errors = 1,
                redBox = true,
            )
        cases +=
            lenient(
                "multi without value",
                listOf(
                    """{"id":"root","component":"CupertinoMultiSegmentedControl","options":$abc}"""
                ),
                errors = 1,
                redBox = true,
            )
        return cases
    }

    // --- T1: every case draws inside its box
    // ------------------------------------------------------

    @Test
    fun everyCaseDrawsInsideItsBoxInLightAndDarkAndNeverThrows() {
        for (case in cases()) {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                val label = "${case.name} $mode"
                val rig =
                    Rig(
                        case.validation,
                        case.surface,
                        case.hosting,
                        case.box.first,
                        case.box.second,
                        setup = case.setup,
                    )
                rig.frame()
                assertTrue(rig.host.getSurface(case.surface) != null, "$label created no surface")
                rig.mode(mode)
                val frame = rig.frame()
                if (case.validation == ValidationMode.STRICT) {
                    assertEquals(emptyList(), rig.host.emittedErrors.toList(), label)
                    assertEquals(0, frame.count(Color.Red, tol = 0), "$label drew the error box")
                    assertTrue(
                        frame.drawsInsideBox(rig.page, case.box.first, case.box.second),
                        "$label drew nothing",
                    )
                } else {
                    assertEquals(case.errors, rig.host.emittedErrors.size, "$label errors")
                    // A replaced node is zero-size and reported to the agent instead of drawn red
                    //; the case still expects the failure to show, drawn or reported.
                    val red = frame.count(Color.Red, tol = 0) > 0
                    assertEquals(case.redBox, red || rig.unknownReported(), "$label red")
                }
                assertTrue(
                    frame.outsideIs(rig.page, case.box.first, case.box.second),
                    "$label drew outside its box",
                )
                case.check(Probe(frame, mode == ThemeMode.DARK, label))
                rig.close()
            }
        }
    }

    /** Draws [parts] in [mode] and returns the frame. */
    private fun draw(
        parts: List<String>,
        mode: ThemeMode,
        box: Pair<Int, Int> = BOX_W to 100,
        theme: ThemeSpec? = null,
    ): IntArray {
        val rig =
            Rig(
                ValidationMode.STRICT,
                SURFACE,
                boxW = box.first,
                boxH = box.second,
                setup = created(parts),
            )
        if (theme != null) rig.state.updateTheme(theme)
        rig.frame()
        rig.mode(mode)
        val frame = rig.frame()
        assertEquals(emptyList(), rig.host.emittedErrors.toList())
        rig.close()
        return frame
    }

    private fun page(dark: Boolean) = if (dark) Color.Black else Color.White

    @Test
    fun theFillOfTheFloatingButtonAndOfEveryChipHasRoundedCorners() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val circle = draw(listOf(fab()), mode)
            assertEquals(page(dark).toArgb(), circle.at(1f, 1f), "$mode button corner")
            assertTrue(circle.at(6f, 28f).isColor(CupertinoColor.Tint.of(dark)), "$mode button row")
            for (style in styles) {
                val frame = draw(listOf(chip(style)), mode)
                assertEquals(page(dark).toArgb(), frame.at(1f, 1f), "$mode $style corner")
                val long =
                    draw(
                        listOf(chip(style, label = """"label":"${"w".repeat(100)}"""")),
                        mode,
                        80 to 100,
                    )
                assertEquals(page(dark).toArgb(), long.at(1f, 1f), "$mode $style long corner")
            }
        }
    }

    @Test
    fun anInputChipKeepsItsWholeMarkBesideALongLabelInAnEightyDpBox() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val mark = CupertinoColor.SecondaryLabel.of(mode == ThemeMode.DARK)
            fun markPixels(label: String, box: Pair<Int, Int>) =
                draw(listOf(chip("input", label = label)), mode, box)
                    .count(mark, tol = 0, xs = dp(0f, 80f), ys = dp(0f, 32f))
            val whole = markPixels(""""label":"Hi"""", BOX_W to 100)
            assertTrue(whole > 0, "$mode drew no mark beside a short label")
            assertEquals(
                whole,
                markPixels(""""label":"${"w".repeat(100)}"""", 80 to 100),
                "$mode mark beside a long label",
            )
        }
    }

    // --- T2: colours
    // -------------------------------------------------------------------------------

    private val chipLabel = dp(12f, 40f) to dp(8f, 24f)

    @Test
    fun eachFormDrawsItsRolesInLightAndDark() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (labelXs, labelYs) = chipLabel
            val button = draw(listOf(fab()), mode)
            assertTrue(
                button.at(6f, 28f).isColor(CupertinoColor.Tint.of(dark)),
                "$mode button fill",
            )
            assertTrue(
                button.count(
                    CupertinoColor.OnTint.of(dark),
                    xs = circleSquare,
                    ys = circleSquare,
                ) >= 1,
                "$mode button label",
            )

            val assist = draw(listOf(chip("assist")), mode)
            assertTrue(
                assist.at(5f, 16f).isColor(CupertinoColor.Track.of(dark)),
                "$mode assist fill",
            )
            assertTrue(
                assist.count(CupertinoColor.Tint.of(dark), xs = labelXs, ys = labelYs) >= 1,
                "$mode assist label",
            )

            val input = draw(listOf(chip("input")), mode)
            assertTrue(input.at(5f, 16f).isColor(CupertinoColor.Track.of(dark)), "$mode input fill")
            assertTrue(
                input.count(CupertinoColor.Label.of(dark), xs = labelXs, ys = labelYs) >= 1,
                "$mode input label",
            )

            val suggestion = draw(listOf(chip("suggestion")), mode)
            assertTrue(
                suggestion.at(0.5f, 16f).isColor(CupertinoColor.Separator.of(dark)),
                "$mode suggestion border",
            )
            assertEquals(page(dark).toArgb(), suggestion.at(5f, 16f), "$mode suggestion inside")
            assertTrue(
                suggestion.count(CupertinoColor.Label.of(dark), xs = labelXs, ys = labelYs) >= 1,
                "$mode suggestion label",
            )

            val toggles = draw(listOf(multi()), mode)
            val pill = CupertinoColor.SegmentPill.of(dark)
            val track = CupertinoColor.Track.of(dark)
            assertTrue(toggles.at(6f, 16f).isColor(pill), "$mode first segment")
            assertTrue(toggles.at(104f, 16f).isColor(track), "$mode second segment")
            assertTrue(toggles.at(203f, 16f).isColor(pill), "$mode third segment")
        }
    }

    private fun themed(token: String) =
        ThemeSpec(
            colors = mapOf(token to ColorToken(light = "#00AA55", dark = "#AA0055", ref = null))
        )

    /** A token, the role it decides, the parts that show it and where it shows. */
    private class Probed(
        val token: String,
        val role: CupertinoColor,
        val parts: List<String>,
        val shows: (IntArray, Color) -> Boolean,
    )

    private fun probes(): List<Probed> {
        val (labelXs, labelYs) = chipLabel
        return listOf(
            Probed("primary", CupertinoColor.Tint, listOf(fab())) { f, c ->
                f.at(6f, 28f).isColor(c)
            },
            Probed("onPrimary", CupertinoColor.OnTint, listOf(fab())) { f, c ->
                f.count(c, xs = circleSquare, ys = circleSquare) >= 1
            },
            Probed("surfaceVariant", CupertinoColor.Track, listOf(chip("assist"))) { f, c ->
                f.at(5f, 16f).isColor(c)
            },
            Probed("outlineVariant", CupertinoColor.Separator, listOf(chip("suggestion"))) { f, c ->
                f.at(0.5f, 16f).isColor(c)
            },
            Probed("onSurface", CupertinoColor.Label, listOf(chip("input"))) { f, c ->
                f.count(c, xs = labelXs, ys = labelYs) >= 1
            },
            Probed("onSurfaceVariant", CupertinoColor.SecondaryLabel, listOf(chip("input"))) { f, c
                ->
                f.count(c, tol = 0, xs = dp(0f, 300f), ys = dp(0f, 32f)) >= 1
            },
            Probed("surface", CupertinoColor.SegmentPill, listOf(multi())) { f, c ->
                f.at(6f, 16f).isColor(c)
            },
        )
    }

    @Test
    fun theThemesTokensRecolourTheirRolesAndAnUnrelatedTokenGivesTheModesDefaults() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val token = if (dark) Color(0xFFAA0055) else Color(0xFF00AA55)
            for (probe in probes()) {
                val own = draw(probe.parts, mode, theme = themed(probe.token))
                assertTrue(
                    probe.shows(own, token),
                    "$mode ${probe.token} did not recolour ${probe.role}",
                )
                val unrelated = draw(probe.parts, mode, theme = themed("tertiary"))
                val default = probe.role.of(dark)
                assertTrue(probe.shows(unrelated, default), "$mode ${probe.role} lost its default")
                assertNotEquals(token.toArgb(), default.toArgb(), "$mode ${probe.role} default")
            }
        }
    }

    /** [role] drawn at half opacity over the white page, channel by channel. */
    private fun halfOverPage(role: Color) =
        Color((role.red + 1f) / 2f, (role.green + 1f) / 2f, (role.blue + 1f) / 2f)

    @Test
    fun disabledFormsDrawHalfOpacityAndEnabledOnesDrawTheFullColour() {
        val off = ""","enabled":false"""
        val pairs =
            listOf(
                Triple("button Tint", CupertinoColor.Tint, { e: String -> fab(e) }),
                Triple("assist Track", CupertinoColor.Track, { e: String -> chip("assist", e) }),
                Triple(
                    "suggestion Separator",
                    CupertinoColor.Separator,
                    { e: String ->
                        chip("suggestion", e)
                    },
                ),
                Triple("multi Track", CupertinoColor.Track, { e: String -> multi(extra = e) }),
                Triple(
                    "literal multi Track",
                    CupertinoColor.Track,
                    { e: String ->
                        multi("""["a"]""", extra = e)
                    },
                ),
            )
        for ((name, role, build) in pairs) {
            val full = role.light
            val half = halfOverPage(full)
            val disabledExtra = if (name.startsWith("literal")) ""","enabled":true""" else off
            val disabled = draw(listOf(build(disabledExtra)), ThemeMode.LIGHT)
            assertTrue(disabled.count(half) >= 100, "$name disabled drew no half colour")
            assertTrue(disabled.count(full) < 100, "$name disabled drew the full colour")
            if (!name.startsWith("literal")) {
                val enabled = draw(listOf(build("")), ThemeMode.LIGHT)
                assertTrue(enabled.count(full) >= 100, "$name enabled drew no full colour")
                assertTrue(enabled.count(half) < 100, "$name enabled drew half opacity")
            }
        }
    }

    companion object {
        const val SURFACE = "s"
        const val BOX_X = 20
        const val BOX_W = 300
        const val BOX_H = 100
        const val W = (BOX_X * 2 + BOX_W) * 3
        const val H = (BOX_X * 2 + BOX_H) * 3
        const val DATA = """{"obj":{"a":1},"n":5,"x":"x","z":null,"l":["a",5],"ab":["a","c"]}"""
    }
}
