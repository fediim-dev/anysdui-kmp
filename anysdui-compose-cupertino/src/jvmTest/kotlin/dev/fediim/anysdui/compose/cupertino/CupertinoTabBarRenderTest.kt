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
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jetbrains.skia.Bitmap

/**
 * #1475: the tab bar, tab item, badge and badged box draw inside their box and in the colours of
 * the surface theme or the mode, under STRICT validation unless a case says LENIENT. Frames are
 * drawn off screen at 3x, the surface in a sized box that is not clipped, inside a page.
 *
 * [Invariant] JVM insets are zero, so these tests exercise the zero-inset case only (L9).
 */
class CupertinoTabBarRenderTest {

    private fun contract(path: String): File =
        listOf(File("../contract/catalogs/$path"), File("contract/catalogs/$path")).first {
            it.exists()
        }

    private fun unvalidatingValidator(): SduiValidator =
        object : SduiValidator {
            override val supportedCatalogIds: List<String> =
                listOf(ComposeCupertinoRenderer.catalogId)

            override fun validateComponent(
                componentJson: JsonObject,
                surfaceId: String,
                componentIndex: Int?,
                defaultCatalogId: String?,
            ): List<A2uiError.Validation> = emptyList()

            override fun validateTree(
                components: List<JsonObject>,
                surfaceId: String,
                mode: ValidationMode,
                defaultCatalogId: String?,
            ): ValidationResult =
                ValidationResult(isValid = true, validComponents = components, errors = emptyList())
        }

    private fun host(
        mode: ValidationMode,
        transport: SduiTransport? = null,
        validate: Boolean = true,
    ): SurfaceHost =
        if (validate) {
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
        } else {
            SurfaceHost(
                transport = transport,
                validator = unvalidatingValidator(),
                validationMode = mode,
            )
        }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    /** One surface in a [BOX_W] x [BOX_H] dp box at [BOX_X], [BOX_X] of a 3x scene. */
    private inner class Rig(
        validation: ValidationMode,
        private val surfaceId: String,
        validate: Boolean = true,
        setup: (SurfaceHost) -> Unit,
    ) {
        val transport = FixtureTransport(emptyList())
        val host = host(validation, transport, validate = validate)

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

    private val bar =
        """{"id":"root","component":"CupertinoTabBar","value":{"@path":"/nav/page"},"content":["home","inbox"]}"""
    private val home = item("home", "home", "Home")
    private val inbox = item("inbox", "inbox", "Inbox")
    private val navData = """{"nav":{"page":"home"}}"""
    private val indicator = """{"id":"ind","component":"CupertinoActivityIndicator"}"""
    private val dot = """{"id":"dot","component":"CupertinoBadge"}"""

    private fun item(id: String, key: String, label: String, extra: String = "") =
        """{"id":"$id","component":"CupertinoTabBarItem","key":"$key","label":"$label"$extra}"""

    private fun tabBar(extra: String) = """{"id":"root","component":"CupertinoTabBar"$extra}"""

    private fun badge(extra: String) = """{"id":"root","component":"CupertinoBadge"$extra}"""

    private fun badged(extra: String) = """{"id":"root","component":"CupertinoBadgedBox"$extra}"""

    private fun hosted(itemJson: String, extra: List<String> = emptyList()) =
        listOf(
            tabBar(""","value":{"@path":"/nav/page"},"content":["it"]"""),
            itemJson.replace("\"id\":\"home\"", "\"id\":\"it\""),
            *extra.toTypedArray(),
        )

    private class Case(
        val name: String,
        val validation: ValidationMode,
        val surface: String,
        val setup: (SurfaceHost) -> Unit,
        val errors: Int = 0,
        val redBox: Boolean = false,
        val validate: Boolean = true,
    )

    private fun strict(name: String, components: List<String>, data: String = navData) =
        Case(name, ValidationMode.STRICT, SURFACE, created(components, data))

    private fun lenient(
        name: String,
        components: List<String>,
        data: String = navData,
        errors: Int = 0,
        redBox: Boolean = false,
        validate: Boolean = true,
    ) =
        Case(
            name,
            ValidationMode.LENIENT,
            SURFACE,
            created(components, data),
            errors,
            redBox,
            validate,
        )

    private val longText = "W".repeat(100)

    private fun cases(): List<Case> =
        listOf(
            Case(
                "example tab bar",
                ValidationMode.STRICT,
                "sections_bar",
                exampleSetup("cupertino-tab-bar-sections"),
            ),
            Case(
                "example tab item",
                ValidationMode.STRICT,
                "inbox_tab",
                exampleSetup("cupertino-tab-bar-item-inbox"),
            ),
            Case(
                "example badge",
                ValidationMode.STRICT,
                "unread_count",
                exampleSetup("cupertino-badge-count"),
            ),
            Case(
                "example badged box",
                ValidationMode.STRICT,
                "inbox_badge",
                exampleSetup("cupertino-badged-box-inbox"),
            ),
            // CupertinoTabBar
            strict("required tab bar", hosted(item("it", "k", "L"))),
            strict(
                "bar content empty",
                listOf(tabBar(""","value":{"@path":"/nav/page"},"content":[]""")),
            ),
            strict(
                "bar value absent path",
                listOf(tabBar(""","value":{"@path":"/none"},"content":["home"]"""), home),
            ),
            strict(
                "bar value number",
                listOf(tabBar(""","value":{"@path":"/n"},"content":["home"]"""), home),
                """{"n":5}""",
            ),
            strict(
                "bar value object",
                listOf(tabBar(""","value":{"@path":"/o"},"content":["home"]"""), home),
                """{"o":{"a":1}}""",
            ),
            lenient(
                "bar content missing id",
                listOf(tabBar(""","value":{"@path":"/nav/page"},"content":["missing"]""")),
                redBox = true,
            ),
            lenient(
                "bar content number entry",
                listOf(tabBar(""","value":{"@path":"/nav/page"},"content":["home",5]"""), home),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "bar content template over non-array",
                listOf(
                    tabBar(
                        ""","value":{"@path":"/nav/page"},"content":{"componentId":"home","path":"/v"}"""
                    ),
                    home,
                ),
                """{"v":"x"}""",
            ),
            lenient(
                "bar without value",
                listOf(tabBar(""","content":["home"]"""), home),
                errors = 1,
                redBox = true,
            ),
            // CupertinoTabBarItem
            strict(
                "item enabled absent path",
                hosted(item("home", "k", "L", ""","enabled":{"@path":"/none"}""")),
            ),
            strict(
                "item enabled string",
                hosted(item("home", "k", "L", ""","enabled":{"@path":"/x"}""")),
                """{"x":"x"}""",
            ),
            lenient(
                "item icon missing id",
                hosted(item("home", "k", "L", ""","icon":"missing"""")),
                redBox = true,
            ),
            lenient(
                "item icon number",
                hosted(item("home", "k", "L", ""","icon":5""")),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "item icon number and enabled string",
                hosted(item("home", "k", "L", ""","icon":5,"enabled":"x"""")),
                errors = 3, // two faults and the #1574 summary
                redBox = true,
            ),
            lenient(
                "item key absent path",
                hosted(item("home", "k", "L").replace("\"k\"", """{"@path":"/none"}""")),
                redBox = true,
            ),
            lenient(
                "item key object",
                hosted(item("home", "k", "L").replace("\"k\"", """{"@path":"/o"}""")),
                """{"o":{"a":1}}""",
                redBox = true,
            ),
            lenient(
                "item label absent path",
                hosted(item("home", "k", "L").replace("\"L\"", """{"@path":"/none"}""")),
                redBox = true,
            ),
            lenient(
                "item label object",
                hosted(item("home", "k", "L").replace("\"L\"", """{"@path":"/o"}""")),
                """{"o":{"a":1}}""",
                redBox = true,
            ),
            lenient(
                "item outside a bar",
                listOf(item("root", "k", "L")),
                redBox = true,
                validate = false,
            ),
            // CupertinoBadge
            strict("required badge", listOf(badge(""))),
            strict("badge empty text", listOf(badge(""","text":"" """))),
            strict("badge blank text", listOf(badge(""","text":"   """"))),
            strict("badge long text", listOf(badge(""","text":"$longText""""))),
            strict("badge text absent path", listOf(badge(""","text":{"@path":"/none"}"""))),
            strict(
                "badge text object",
                listOf(badge(""","text":{"@path":"/o"}""")),
                """{"o":{"a":1}}""",
            ),
            lenient(
                "badge text number",
                listOf(badge(""","text":5""")),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "badge text object literal",
                listOf(badge(""","text":{"a":1}""")),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "badge text boolean",
                listOf(badge(""","text":true""")),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "badge text list",
                listOf(badge(""","text":["x"]""")),
                errors = 1,
                redBox = true,
            ),
            // CupertinoBadgedBox
            strict(
                "required badged box",
                listOf(badged(""","badge":"dot","content":"ind""""), dot, indicator),
            ),
            lenient(
                "badged box badge missing id",
                listOf(badged(""","badge":"missing","content":"ind""""), indicator),
                redBox = true,
            ),
            lenient(
                "badged box content missing id",
                listOf(badged(""","badge":"dot","content":"missing""""), dot),
                redBox = true,
            ),
            lenient(
                "badged box both missing ids",
                listOf(badged(""","badge":"missing","content":"missing"""")),
                redBox = true,
            ),
            lenient(
                "badged box badge number",
                listOf(badged(""","badge":5,"content":"ind""""), indicator),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "badged box badge number and content object",
                listOf(badged(""","badge":5,"content":{"a":1}""")),
                errors = 3, // two faults and the #1574 summary
                redBox = true,
            ),
            strict(
                "badged box larger child",
                listOf(
                    badged(""","badge":"dot","content":"big""""),
                    dot,
                    """{"id":"big","component":"CupertinoButton","label":"${"Wide ".repeat(600)}","onClick":{"event":{"name":"b"}}}""",
                ),
            ),
        )

    // --- T2 --------------------------------------------------------------------------------------

    @Test
    fun itemOutsideABarIsRefusedByCatalogValidatorInStrictMode() {
        val validator =
            CatalogValidator.fromJsonString(contract("compose-cupertino-catalog.json").readText())
        val result =
            validator.validateTree(
                listOf(json(item("root", "k", "L"))),
                SURFACE,
                ValidationMode.STRICT,
            )
        assertFalse(result.isValid)
        assertEquals(emptyList(), result.validComponents)
        val error = result.errors.single()
        assertEquals(A2uiError.UNALLOWED_PARENT, error.code)
        assertEquals("/components/0", error.path)
    }

    @Test
    fun everyCaseDrawsInsideItsBoxInLightAndDarkAndNeverThrows() {
        for (case in cases()) {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                val label = "${case.name} $mode"
                val rig = Rig(case.validation, case.surface, case.validate, case.setup)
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
        data: String = navData,
    ): Pair<IntArray, Rig> {
        val rig = Rig(ValidationMode.STRICT, SURFACE, setup = created(components, data))
        if (theme != null) rig.state.updateTheme(theme)
        rig.frame()
        rig.mode(mode)
        return rig.frame() to rig
    }

    private val barParts = listOf(bar, home, inbox)
    private val textBadge = listOf(badge(""","text":"3""""))
    private val dotBadge = listOf(badge(""))
    private val badgedButton =
        listOf(
            badged(""","badge":"dot","content":"btn""""),
            dot,
            """{"id":"btn","component":"CupertinoButton","label":"Inbox","filled":true,"onClick":{"event":{"name":"b"}}}""",
        )

    /** The selected label's cell, the unselected one, the badge's text and its dot, in dp. */
    private fun selectedLabel(frame: IntArray, color: Color) =
        frame.count(color, xs = dp(2f, 58f), ys = dp(12f, 40f))

    private fun unselectedLabel(frame: IntArray, color: Color) =
        frame.count(color, xs = dp(62f, 118f), ys = dp(12f, 40f))

    private fun badgeText(frame: IntArray, color: Color) =
        frame.count(color, xs = dp(5f, 13f), ys = dp(5f, 13f))

    @Test
    fun theTabBarAndBadgesDrawTheModesColoursInLightAndDark() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (barFrame, tabs) = lit(barParts, mode)
            assertTrue(
                barFrame.at(4f, 10f).isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode bar",
            )
            assertTrue(
                barFrame.at(4f, 0.4f).isColor(CupertinoColor.Separator.of(dark)),
                "$mode hairline",
            )
            assertTrue(barFrame.at(4f, 100f).isColor(tabs.page), "$mode page below the bar")
            assertTrue(
                unselectedLabel(barFrame, CupertinoColor.SecondaryLabel.of(dark)) >= 1,
                "$mode unselected label",
            )
            assertTrue(
                selectedLabel(barFrame, CupertinoColor.Tint.of(dark)) >= 1,
                "$mode selected label",
            )
            assertEquals(0, barFrame.count(CupertinoColor.Tint.otherThan(dark)), "$mode other tint")
            tabs.close()

            val (textFrame, text) = lit(textBadge, mode)
            assertTrue(
                badgeText(textFrame, CupertinoColor.OnDestructive.of(dark)) >= 1,
                "$mode text",
            )
            assertTrue(
                textFrame.at(3.5f, 9f).isColor(CupertinoColor.Destructive.of(dark)),
                "$mode capsule",
            )
            text.close()

            val (dotFrame, dotRig) = lit(dotBadge, mode)
            assertTrue(
                dotFrame.at(5f, 5f).isColor(CupertinoColor.Destructive.of(dark)),
                "$mode dot",
            )
            assertEquals(
                0,
                dotFrame.count(
                    CupertinoColor.Destructive.otherThan(dark),
                    tol = 0,
                    xs = dp(2f, 8f),
                    ys = dp(2f, 8f),
                ),
                "$mode other destructive inside the dot",
            )
            dotRig.close()

            // The dot's footprint is about 78 dp2, 706 px at 3x; a dot under the button would lose
            // its lower-start quarter.
            val (boxFrame, boxRig) = lit(badgedButton, mode)
            val corner =
                boxFrame.count(
                    CupertinoColor.Destructive.of(dark),
                    xs = dp(40f, 120f),
                    ys = dp(0f, 11f),
                )
            assertTrue(corner >= 640, "$mode dot on the child's corner, $corner px")
            assertEquals(
                0,
                boxFrame.count(
                    CupertinoColor.Destructive.of(dark),
                    xs = dp(0f, 30f),
                    ys = dp(30f, 200f),
                ),
                "$mode no badge away from the corner",
            )
            boxRig.close()
        }
    }

    @Test
    fun aLiveModeChangeRecoloursTheTabBarInTheSameScene() {
        val rig = Rig(ValidationMode.STRICT, SURFACE, setup = created(barParts, navData))
        val surface = rig.state
        rig.frame()
        rig.mode(ThemeMode.LIGHT)
        val light = rig.frame()
        assertTrue(light.at(4f, 10f).isColor(CupertinoColor.BarSurface.light), "light")
        assertTrue(selectedLabel(light, CupertinoColor.Tint.light) >= 1, "light tint")
        rig.mode(ThemeMode.DARK)
        val dark = rig.frame()
        assertTrue(dark.at(4f, 10f).isColor(CupertinoColor.BarSurface.dark), "dark")
        assertTrue(selectedLabel(dark, CupertinoColor.Tint.dark) >= 1, "dark tint")
        assertEquals(0, dark.count(CupertinoColor.Tint.light), "light tint gone")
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
    fun eachTabBarTokenChangesTheRoleThatReadsIt() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val want = if (mode == ThemeMode.DARK) tokenDark else tokenLight
            val (primary, a) = lit(barParts, mode, themed("primary"))
            assertTrue(selectedLabel(primary, want) >= 1, "$mode primary")
            a.close()
            val (variant, b) = lit(barParts, mode, themed("onSurfaceVariant"))
            assertTrue(unselectedLabel(variant, want) >= 1, "$mode onSurfaceVariant")
            b.close()
            val (surface, c) = lit(barParts, mode, themed("surface"))
            assertTrue(surface.at(4f, 10f).isColor(want), "$mode surface")
            c.close()
            val (line, d) = lit(barParts, mode, themed("outlineVariant"))
            assertTrue(line.at(4f, 0.4f).isColor(want), "$mode outlineVariant")
            d.close()
            val (error, e) = lit(dotBadge, mode, themed("error"))
            assertTrue(error.at(5f, 5f).isColor(want), "$mode error")
            e.close()
            val (onError, f) = lit(textBadge, mode, themed("onError"))
            assertTrue(badgeText(onError, want) >= 1, "$mode onError")
            f.close()
        }
    }

    @Test
    fun anUnrelatedTokenGivesTheModesDefaults() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (frame, rig) = lit(barParts, mode, themed("tertiary"))
            assertTrue(frame.at(4f, 10f).isColor(CupertinoColor.BarSurface.of(dark)), "$mode bar")
            assertTrue(selectedLabel(frame, CupertinoColor.Tint.of(dark)) >= 1, "$mode tint")
            assertEquals(0, frame.count(tokenLight) + frame.count(tokenDark), "$mode token used")
            rig.close()
            val (badgeFrame, badgeRig) = lit(dotBadge, mode, themed("tertiary"))
            assertTrue(
                badgeFrame.at(5f, 5f).isColor(CupertinoColor.Destructive.of(dark)),
                "$mode dot",
            )
            badgeRig.close()
        }
    }

    // --- the dot and the half-opacity item -----------------------------------------------------

    @Test
    fun aBadgeTextBoundToAnAbsentPathAnObjectOrNullIsATenDpDotInLightAndDark() {
        val cases =
            listOf(
                "absent path" to ("""{"@path":"/none"}""" to navData),
                "object" to ("""{"@path":"/o"}""" to """{"o":{"a":1}}"""),
                "null" to ("""{"@path":"/z"}""" to """{"z":null}"""),
            )
        for ((name, bound) in cases) {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                val dark = mode == ThemeMode.DARK
                val (frame, rig) =
                    lit(listOf(badge(""","text":${bound.first}""")), mode, data = bound.second)
                val fill = CupertinoColor.Destructive.of(dark)
                assertTrue(frame.at(5f, 5f).isColor(fill), "$name $mode centre")
                // A 10 dp circle is 30 px across at 3x, in its middle row and its middle column.
                val across = frame.count(fill, xs = dp(0f, 20f), ys = dp(5f, 5f))
                val down = frame.count(fill, xs = dp(5f, 5f), ys = dp(0f, 20f))
                assertTrue(across in 28..30, "$name $mode is $across px wide")
                assertTrue(down in 28..30, "$name $mode is $down px high")
                if (dark) {
                    assertEquals(0, frame.count(CupertinoColor.OnDestructive.dark), "$name text")
                }
                rig.close()
            }
        }
    }

    @Test
    fun anItemThatCannotTakeInputIsDrawnAtHalfOpacityAndOneThatCanIsNot() {
        val flags = """{"nav":{"page":"home"},"f":"false","x":"x"}"""
        val literalValueBar = bar.replace("""{"@path":"/nav/page"}""", "\"home\"")
        val cases =
            listOf(
                Triple(
                    "literal false",
                    listOf(bar, item("home", "home", "Home", ""","enabled":false"""), inbox),
                    false,
                ),
                Triple(
                    "string false",
                    listOf(
                        bar,
                        item("home", "home", "Home", ""","enabled":{"@path":"/f"}"""),
                        inbox,
                    ),
                    false,
                ),
                Triple("literal bar value", listOf(literalValueBar, home, inbox), false),
                Triple(
                    "absent path",
                    listOf(
                        bar,
                        item("home", "home", "Home", ""","enabled":{"@path":"/none"}"""),
                        inbox,
                    ),
                    false,
                ),
                Triple(
                    "string x",
                    listOf(
                        bar,
                        item("home", "home", "Home", ""","enabled":{"@path":"/x"}"""),
                        inbox,
                    ),
                    false,
                ),
                Triple("default", listOf(bar, home, inbox), true),
            )
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val tint = CupertinoColor.Tint.of(dark)
            // Plain sRGB: Compose's `lerp` blends in Oklab.
            val page = CupertinoColor.BarSurface.of(dark)
            fun mix(share: Float) =
                Color(
                    page.red + (tint.red - page.red) * share,
                    page.green + (tint.green - page.green) * share,
                    page.blue + (tint.blue - page.blue) * share,
                )
            for ((name, components, enabled) in cases) {
                val (frame, rig) = lit(components, mode, data = flags)
                val full = frame.count(tint, tol = 0, xs = dp(2f, 58f), ys = dp(12f, 40f))
                val faded = frame.count(mix(0.5f), tol = 3, xs = dp(2f, 58f), ys = dp(12f, 40f))
                // A 70% item reaches this mix within the tolerance; a 50% one never does.
                val tooStrong =
                    frame.count(mix(0.75f), tol = 15, xs = dp(2f, 58f), ys = dp(12f, 40f))
                assertTrue(faded >= 1, "$name $mode has no half-opacity pixel")
                if (enabled) assertTrue(full >= 1, "$name $mode is not full colour")
                else {
                    assertEquals(0, full, "$name $mode draws full colour")
                    assertEquals(0, tooStrong, "$name $mode is more opaque than half")
                }
                rig.close()
            }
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
