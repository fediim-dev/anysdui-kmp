package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jetbrains.skia.Bitmap

/**
 * #1474: the navigation bar, toolbar and scaffold draw inside their box and in the colours of the
 * surface theme or the mode, under STRICT validation unless a case says LENIENT. Frames are drawn
 * off screen at 3x, the surface in a sized box that is not clipped, inside a page.
 *
 * [Invariant] JVM insets are zero, so these tests exercise the zero-inset case only (L9).
 */
class CupertinoBarsRenderTest {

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

    /** One surface in a [BOX_W] x [BOX_H] dp box at [BOX_X], [BOX_X] of a 3x scene. */
    private inner class Rig(
        validation: ValidationMode,
        private val surfaceId: String,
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

        var page by mutableStateOf(Color.White)
        private var nanos = 0L

        init {
            setup(host)
        }

        val scene =
            ImageComposeScene(W, H, Density(3f), Dispatchers.Unconfined) {
                Box(Modifier.fillMaxSize().background(page)) {
                    Box(Modifier.offset(BOX_X.dp, BOX_X.dp).size(BOX_W.dp, BOX_H.dp)) {
                        SduiSurface(host, surfaceId, ComposeCupertinoRenderer)
                    }
                }
            }

        val state
            get() = host.getSurface(surfaceId)!!

        fun mode(mode: ThemeMode) {
            state.updateMode(mode)
            page = if (mode == ThemeMode.DARK) Color.Black else Color.White
        }

        fun frame(): IntArray {
            repeat(2) {
                nanos += 100_000_000
                scene.render(nanos)
            }
            nanos += 100_000_000
            val bitmap = Bitmap.makeFromImage(scene.render(nanos))
            return IntArray(W * H) { bitmap.getColor(it % W, it / W) }
        }

        fun close() = scene.close()
    }

    private fun created(components: List<String>, data: String = "{}"): (SurfaceHost) -> Unit = {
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
        val want = color.toArgb()
        var found = 0
        for (y in ys) for (x in xs) {
            val got = this[y * W + x]
            if (
                (0..2).all { shift ->
                    val s = shift * 8
                    kotlin.math.abs(((got shr s) and 0xFF) - ((want shr s) and 0xFF)) <= tol
                }
            ) {
                found++
            }
        }
        return found
    }

    /** The pixels of a dp rectangle inside the box, as pixel ranges. */
    private fun dp(from: Float, to: Float): IntRange =
        ((BOX_X + from) * 3).toInt()..((BOX_X + to) * 3).toInt()

    private fun IntArray.outsideBoxIs(page: Color): Boolean {
        val xs = BOX_X * 3 until (BOX_X + BOX_W) * 3
        val ys = BOX_X * 3 until (BOX_X + BOX_H) * 3
        for (y in 0 until H) for (x in 0 until W) {
            if (x in xs && y in ys) continue
            if (this[y * W + x] != page.toArgb()) return false
        }
        return true
    }

    private fun IntArray.drawsInsideBox(page: Color): Boolean {
        val xs = BOX_X * 3 until (BOX_X + BOX_W) * 3
        val ys = BOX_X * 3 until (BOX_X + BOX_H) * 3
        for (y in ys) for (x in xs) if (this[y * W + x] != page.toArgb()) return true
        return false
    }

    private fun CupertinoColor.of(dark: Boolean) = if (dark) this.dark else light

    private fun CupertinoColor.otherThan(dark: Boolean) = if (dark) light else this.dark

    private fun Int.isColor(color: Color, tol: Int = 1): Boolean {
        val want = color.toArgb()
        return (0..2).all { shift ->
            val s = shift * 8
            kotlin.math.abs(((this shr s) and 0xFF) - ((want shr s) and 0xFF)) <= tol
        }
    }

    // --- components ------------------------------------------------------------------------------

    private val done =
        """{"id":"done","component":"CupertinoButton","label":"Done","onClick":{"event":{"name":"d"}}}"""
    private val indicator = """{"id":"body","component":"CupertinoActivityIndicator"}"""
    private val bar =
        """{"id":"root","component":"CupertinoNavigationBar","title":"Settings","trailing":["done"]}"""
    private val toolbar = """{"id":"root","component":"CupertinoToolbar","actions":["done"]}"""
    private val scaffold =
        """{"id":"root","component":"CupertinoScaffold","topBar":"bar","bottomBar":"tools","content":"body"}"""
    private val innerBar =
        """{"id":"bar","component":"CupertinoNavigationBar","title":"Settings"}"""
    private val innerTools = """{"id":"tools","component":"CupertinoToolbar","actions":["done"]}"""
    private val scaffoldParts = listOf(scaffold, innerBar, innerTools, done, indicator)

    private class Case(
        val name: String,
        val validation: ValidationMode,
        val surface: String,
        val setup: (SurfaceHost) -> Unit,
        val errors: Int = 0,
        val redBox: Boolean = false,
    )

    private fun strict(name: String, components: List<String>, data: String = "{}") =
        Case(name, ValidationMode.STRICT, SURFACE, created(components, data))

    private fun lenient(
        name: String,
        components: List<String>,
        data: String = "{}",
        errors: Int = 0,
        redBox: Boolean = false,
    ) = Case(name, ValidationMode.LENIENT, SURFACE, created(components, data), errors, redBox)

    private fun nav(extra: String) = """{"id":"root","component":"CupertinoNavigationBar"$extra}"""

    private fun cases(): List<Case> =
        listOf(
            Case(
                "example nav",
                ValidationMode.STRICT,
                "settings_bar",
                exampleSetup("cupertino-navigation-settings"),
            ),
            Case(
                "example toolbar",
                ValidationMode.STRICT,
                "editing_bar",
                exampleSetup("cupertino-toolbar-editing"),
            ),
            Case(
                "example scaffold",
                ValidationMode.STRICT,
                "settings_screen",
                exampleSetup("cupertino-scaffold-settings"),
            ),
            strict("required nav", listOf(nav(""","title":"Settings""""))),
            strict(
                "required toolbar",
                listOf("""{"id":"root","component":"CupertinoToolbar","actions":[]}"""),
            ),
            strict(
                "required scaffold",
                listOf(
                    """{"id":"root","component":"CupertinoScaffold","content":"body"}""",
                    indicator,
                ),
            ),
            strict(
                "largeTitle absent path",
                listOf(nav(""","title":"Settings","largeTitle":{"@path":"/none"}""")),
            ),
            strict(
                "largeTitle string",
                listOf(nav(""","title":"Settings","largeTitle":{"@path":"/v"}""")),
                """{"v":"x"}""",
            ),
            strict("trailing empty", listOf(nav(""","title":"Settings","trailing":[]"""))),
            lenient(
                "leading missing id",
                listOf(nav(""","title":"Settings","leading":["missing"]""")),
                redBox = true,
            ),
            lenient(
                "trailing template over non-array",
                listOf(
                    nav(""","title":"Settings","trailing":{"componentId":"done","path":"/v"}"""),
                    done,
                ),
                """{"v":"x"}""",
            ),
            lenient(
                "actions number entry",
                listOf(
                    """{"id":"root","component":"CupertinoToolbar","actions":["done",5]}""",
                    done,
                ),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "largeTitle literal string",
                listOf(nav(""","title":"Settings","largeTitle":"x"""")),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "title absent path",
                listOf(nav(""","title":{"@path":"/none"}""")),
                redBox = true,
            ),
            lenient(
                "title object",
                listOf(nav(""","title":{"@path":"/o"}""")),
                """{"o":{"a":1}}""",
                redBox = true,
            ),
            lenient(
                "scaffold bars missing ids",
                listOf(
                    """{"id":"root","component":"CupertinoScaffold","topBar":"x","bottomBar":"y","content":"body"}""",
                    indicator,
                ),
                redBox = true,
            ),
            lenient(
                "scaffold bars non-id",
                listOf(
                    """{"id":"root","component":"CupertinoScaffold","topBar":5,"bottomBar":{"a":1},"content":"body"}""",
                    indicator,
                ),
                errors = 3, // two faults and the #1574 summary
                redBox = true,
            ),
        )

    // --- T2 --------------------------------------------------------------------------------------

    @Test
    fun everyCaseDrawsInsideItsBoxInLightAndDarkAndNeverThrows() {
        for (case in cases()) {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                val label = "${case.name} $mode"
                val rig = Rig(case.validation, case.surface, case.setup)
                rig.frame()
                rig.mode(mode)
                val frame = rig.frame()
                if (case.validation == ValidationMode.STRICT) {
                    assertEquals(emptyList(), rig.host.emittedErrors.toList(), label)
                    assertEquals(0, frame.count(Color.Red, tol = 0), "$label drew the error box")
                    assertTrue(frame.drawsInsideBox(rig.page), "$label drew nothing")
                }
                if (case.validation == ValidationMode.LENIENT) {
                    val red = frame.count(Color.Red, tol = 0) > 0
                    assertEquals(case.errors, rig.host.emittedErrors.size, "$label errors")
                    // A replaced node is zero-size and reported to the agent instead of drawn red
                    //; the case still expects the failure to show, drawn or reported.
                    assertEquals(case.redBox, red || rig.unknownReported(), "$label error box")
                }
                assertTrue(frame.outsideBoxIs(rig.page), "$label drew outside its box")
                rig.close()
            }
        }
    }

    // --- T3 --------------------------------------------------------------------------------------

    private fun lit(
        components: List<String>,
        mode: ThemeMode,
        theme: ThemeSpec? = null,
    ): Pair<IntArray, Rig> {
        val rig = Rig(ValidationMode.STRICT, SURFACE, created(components))
        if (theme != null) rig.state.updateTheme(theme)
        rig.frame()
        rig.mode(mode)
        return rig.frame() to rig
    }

    private fun titleRegion(frame: IntArray, color: Color) =
        frame.count(color, tol = 2, xs = dp(25f, 95f), ys = dp(5f, 40f))

    @Test
    fun barsDrawTheModesColoursInLightAndDark() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (navFrame, nav) = lit(listOf(bar, done), mode)
            assertTrue(
                navFrame.at(4f, 10f).isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode bar",
            )
            assertTrue(
                navFrame.at(4f, 44.5f).isColor(CupertinoColor.Separator.of(dark)),
                "$mode line",
            )
            assertTrue(navFrame.at(4f, 100f).isColor(nav.page), "$mode page below the bar")
            assertTrue(titleRegion(navFrame, CupertinoColor.Label.of(dark)) >= 3, "$mode title")
            assertEquals(
                0,
                navFrame.count(CupertinoColor.Tint.otherThan(dark)),
                "$mode other tint",
            )
            assertTrue(navFrame.count(CupertinoColor.Tint.of(dark)) >= 3, "$mode tint")
            nav.close()

            val (toolFrame, tool) = lit(listOf(toolbar, done), mode)
            assertTrue(
                toolFrame.at(4f, 0.4f).isColor(CupertinoColor.Separator.of(dark)),
                "$mode top line",
            )
            assertTrue(
                toolFrame.at(4f, 20f).isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode toolbar",
            )
            tool.close()

            val (pageFrame, pageRig) = lit(scaffoldParts, mode)
            assertTrue(
                pageFrame.at(60f, 120f).isColor(CupertinoColor.PageBackground.of(dark)),
                "$mode page",
            )
            assertTrue(
                pageFrame.at(4f, 10f).isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode top bar",
            )
            assertTrue(
                pageFrame.at(4f, 190f).isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode bottom bar",
            )
            pageRig.close()
        }
    }

    @Test
    fun aLiveModeChangeRecoloursTheBarsInTheSameScene() {
        val rig = Rig(ValidationMode.STRICT, SURFACE, created(listOf(bar, done)))
        val surface = rig.state
        rig.frame()
        rig.mode(ThemeMode.LIGHT)
        assertTrue(rig.frame().at(4f, 10f).isColor(CupertinoColor.BarSurface.light), "light")
        rig.mode(ThemeMode.DARK)
        assertTrue(rig.frame().at(4f, 10f).isColor(CupertinoColor.BarSurface.dark), "dark")
        rig.mode(ThemeMode.LIGHT)
        assertTrue(rig.frame().at(4f, 10f).isColor(CupertinoColor.BarSurface.light), "light again")
        assertSame(surface, rig.host.getSurface(SURFACE))
        rig.close()
    }

    // --- T4 --------------------------------------------------------------------------------------

    private val tokenLight = Color(0xFF00AA55)
    private val tokenDark = Color(0xFFAA0055)

    private fun themed(token: String) =
        ThemeSpec(
            colors = mapOf(token to ColorToken(light = "#00AA55", dark = "#AA0055", ref = null))
        )

    @Test
    fun eachBarTokenChangesTheRoleThatReadsIt() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val want = if (mode == ThemeMode.DARK) tokenDark else tokenLight
            val (surface, a) = lit(listOf(bar, done), mode, themed("surface"))
            assertTrue(surface.at(4f, 10f).isColor(want), "$mode surface")
            a.close()
            val (line, b) = lit(listOf(bar, done), mode, themed("outlineVariant"))
            assertTrue(line.at(4f, 44.5f).isColor(want), "$mode outlineVariant")
            b.close()
            val (title, c) = lit(listOf(bar, done), mode, themed("onSurface"))
            assertTrue(titleRegion(title, want) >= 3, "$mode onSurface")
            c.close()
            val (page, d) = lit(scaffoldParts, mode, themed("background"))
            assertTrue(page.at(60f, 120f).isColor(want), "$mode background")
            d.close()
        }
    }

    @Test
    fun anUnrelatedTokenGivesTheModesDefaults() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (frame, rig) = lit(scaffoldParts, mode, themed("tertiary"))
            assertTrue(frame.at(4f, 10f).isColor(CupertinoColor.BarSurface.of(dark)), "$mode bar")
            assertTrue(
                frame.at(60f, 120f).isColor(CupertinoColor.PageBackground.of(dark)),
                "$mode page",
            )
            assertEquals(0, frame.count(tokenLight) + frame.count(tokenDark), "$mode token used")
            rig.close()
        }
    }

    private companion object {
        const val SURFACE = "s"
        const val W = 600
        const val H = 900
        const val BOX_X = 40
        const val BOX_W = 120
        const val BOX_H = 200
    }
}
