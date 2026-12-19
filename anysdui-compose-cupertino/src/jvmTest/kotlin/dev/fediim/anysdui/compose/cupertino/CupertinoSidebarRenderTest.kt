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
import androidx.compose.foundation.verticalScroll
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
import dev.fediim.anysdui.protocol.UpdateDataModel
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
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jetbrains.skia.Bitmap

/**
 * #1476: the sidebar, its item and the modal sidebar draw inside their box and in the colours of
 * the surface theme or the mode, under STRICT validation unless a case says LENIENT. Frames are
 * drawn off screen at 3x, the surface in a sized box that is not clipped, inside a page.
 *
 * [Invariant] JVM insets are zero, so these tests exercise the zero-inset case only (L10).
 */
class CupertinoSidebarRenderTest {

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

    /** How the surface is hosted inside its box. */
    private enum class Hosting {
        Plain,
        VerticalScroll,
        TinyHorizontalScroll,
    }

    /** One surface in a [BOX_W] x [BOX_H] dp box at [BOX_X], [BOX_X] of a 3x scene. */
    private inner class Rig(
        validation: ValidationMode,
        private val surfaceId: String,
        hosting: Hosting = Hosting.Plain,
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

        val messages = mutableListOf<String>()
        var page by mutableStateOf(Color.White)
        private var nanos = 0L

        init {
            setup(host)
        }

        val scene =
            ImageComposeScene(W, H, Density(3f), Dispatchers.Unconfined) {
                Box(Modifier.fillMaxSize().background(page)) {
                    Box(Modifier.offset(BOX_X.dp, BOX_X.dp).size(BOX_W.dp, BOX_H.dp)) {
                        val surface: @androidx.compose.runtime.Composable () -> Unit = {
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
                            Hosting.VerticalScroll ->
                                Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                    surface()
                                }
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

        fun frame(): IntArray {
            repeat(2) {
                nanos += 100_000_000
                scene.render(nanos)
            }
            nanos += 100_000_000
            val bitmap = Bitmap.makeFromImage(scene.render(nanos))
            return IntArray(W * H) { bitmap.getColor(it % W, it / W) }
        }

        /** Renders one frame [millis] after the last one. */
        fun step(millis: Long): IntArray {
            nanos += millis * 1_000_000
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
                    abs(((got shr s) and 0xFF) - ((want shr s) and 0xFF)) <= tol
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
            abs(((this shr s) and 0xFF) - ((want shr s) and 0xFF)) <= tol
        }
    }

    private fun Int.channel(index: Int): Int = (this shr (index * 8)) and 0xFF

    // --- components ------------------------------------------------------------------------------

    private val navData = """{"nav":{"page":"home","open":false}}"""
    private val openData = """{"nav":{"page":"home","open":true}}"""

    private fun side(extra: String) = """{"id":"root","component":"CupertinoSidebar"$extra}"""

    private fun item(id: String, key: String, label: String, extra: String = "") =
        """{"id":"$id","component":"CupertinoSidebarItem","key":"$key","label":"$label"$extra}"""

    private val bound = ""","value":{"@path":"/nav/page"}"""
    private val home = item("home", "home", "Home")
    private val inbox = item("inbox", "inbox", "Inbox")
    private val sidebarParts = listOf(side("""$bound,"content":["home","inbox"]"""), home, inbox)

    private fun modal(extra: String) =
        """{"id":"root","component":"CupertinoModalSidebar","sidebar":"bar","content":"body"$extra}"""

    private val bar =
        """{"id":"bar","component":"CupertinoSidebar","value":{"@path":"/nav/page"},"content":["home","inbox"]}"""
    private val menu =
        """{"id":"body","component":"CupertinoButton","label":"Menu","onClick":{"event":{"name":"menu_tapped"}}}"""
    private val quiet =
        """{"id":"body","component":"CupertinoActivityIndicator","animating":false}"""

    private fun modalParts(extra: String, content: String = menu) =
        listOf(modal(extra), bar, home, inbox, content)

    private fun hosted(itemJson: String, extra: List<String> = emptyList()) =
        listOf(
            side("""$bound,"content":["it"]"""),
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
        val message: String? = null,
        val hosting: Hosting = Hosting.Plain,
        val dimmed: Boolean = false,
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
        message: String? = null,
        hosting: Hosting = Hosting.Plain,
        dimmed: Boolean = false,
        validate: Boolean = true,
    ) =
        Case(
            name,
            ValidationMode.LENIENT,
            SURFACE,
            created(components, data),
            errors,
            redBox,
            message,
            hosting,
            dimmed,
            validate,
        )

    private val objectData = """{"nav":{"page":"home","open":false},"o":{"a":1},"n":5,"x":"x"}"""
    private val glyph = """{"id":"ind","component":"CupertinoActivityIndicator"}"""
    private val fallback = "CupertinoSidebarItem must be a child of a CupertinoSidebar"

    private fun cases(): List<Case> =
        listOf(
            Case(
                "example sidebar",
                ValidationMode.STRICT,
                "sections_sidebar",
                exampleSetup("cupertino-sidebar-sections"),
            ),
            Case(
                "example item",
                ValidationMode.STRICT,
                "inbox_item",
                exampleSetup("cupertino-sidebar-item-inbox"),
            ),
            Case(
                "example modal",
                ValidationMode.STRICT,
                "mail_modal",
                exampleSetup("cupertino-modal-sidebar-mail"),
            ),
            // CupertinoSidebar
            strict("required sidebar", hosted(item("home", "k", "L")), objectData),
            strict("sidebar content empty", listOf(side("""$bound,"content":[]"""))),
            strict(
                "sidebar value absent path",
                listOf(side(""","value":{"@path":"/none"},"content":["home"]"""), home),
            ),
            strict(
                "sidebar value number",
                listOf(side(""","value":{"@path":"/n"},"content":["home"]"""), home),
                objectData,
            ),
            strict(
                "sidebar value object",
                listOf(side(""","value":{"@path":"/o"},"content":["home"]"""), home),
                objectData,
            ),
            strict(
                "sidebar compact absent path",
                listOf(side("""$bound,"compact":{"@path":"/none"},"content":["home"]"""), home),
            ),
            strict(
                "sidebar compact string",
                listOf(side("""$bound,"compact":{"@path":"/x"},"content":["home"]"""), home),
                objectData,
            ),
            lenient(
                "sidebar content missing id",
                listOf(side("""$bound,"content":["missing"]""")),
                redBox = true,
            ),
            lenient(
                "sidebar content number entry",
                listOf(side("""$bound,"content":["home",5]"""), home),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "sidebar content template over non-array",
                listOf(
                    side("""$bound,"content":{"componentId":"home","path":"/v"}"""),
                    home,
                ),
                """{"v":"x"}""",
            ),
            lenient(
                "sidebar without value",
                listOf(side(""","content":["home"]"""), home),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "sidebar compact string literal",
                listOf(side("""$bound,"compact":"x","content":["home"]"""), home),
                errors = 1,
                redBox = true,
            ),
            // CupertinoSidebarItem
            strict("item without icon or action", hosted(item("home", "k", "L"))),
            // The item is disabled: an absent or non-`true` `enabled` reads false.
            strict(
                "item enabled absent path",
                hosted(item("home", "k", "L", ""","enabled":{"@path":"/none"}""")),
            ),
            strict(
                "item enabled string",
                hosted(item("home", "k", "L", ""","enabled":{"@path":"/x"}""")),
                objectData,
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
                objectData,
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
                objectData,
                redBox = true,
            ),
            lenient(
                "item label json null",
                hosted(item("home", "k", "L").replace("\"L\"", """{"@path":"/z"}""")),
                """{"nav":{"page":"home"},"z":null}""",
            ),
            lenient(
                "item outside a sidebar",
                listOf(item("root", "k", "L")),
                redBox = true,
                message = fallback,
                validate = false,
            ),
            lenient(
                "item inside a tab bar",
                listOf(
                    """{"id":"root","component":"CupertinoTabBar","value":{"@path":"/nav/page"},"content":["it"]}""",
                    item("it", "k", "L"),
                ),
                redBox = true,
                message = fallback,
                validate = false,
            ),
            lenient(
                "tab item inside a sidebar",
                hosted("""{"id":"it","component":"CupertinoTabBarItem","key":"k","label":"L"}"""),
                redBox = true,
                message = "CupertinoTabBarItem must be a child of a CupertinoTabBar",
                validate = false,
            ),
            // CupertinoModalSidebar
            strict("required modal closed", modalParts("")),
            strict("required modal open", modalParts(""","open":true""")),
            strict("modal open absent path", modalParts(""","open":{"@path":"/none"}""")),
            strict("modal open string", modalParts(""","open":{"@path":"/x"}"""), objectData),
            strict("modal open object", modalParts(""","open":{"@path":"/o"}"""), objectData),
            strict(
                "modal open bound true",
                modalParts(""","open":{"@path":"/nav/open"}"""),
                openData,
            ),
            strict(
                "modal gestures absent path",
                modalParts(""","gesturesEnabled":{"@path":"/none"}"""),
            ),
            strict(
                "modal gestures string",
                modalParts(""","gesturesEnabled":{"@path":"/x"}"""),
                objectData,
            ),
            strict(
                "modal labels",
                modalParts(""","open":true,"label":"Mail","closeLabel":"Hide""""),
            ),
            strict(
                "modal labels absent path",
                modalParts(
                    ""","open":true,"label":{"@path":"/none"},"closeLabel":{"@path":"/none"}"""
                ),
            ),
            strict(
                "modal labels object",
                modalParts(""","open":true,"label":{"@path":"/o"},"closeLabel":{"@path":"/o"}"""),
                objectData,
            ),
            strict(
                "modal labels json null",
                modalParts(""","open":true,"label":{"@path":"/z"},"closeLabel":{"@path":"/z"}"""),
                """{"nav":{"page":"home"},"z":null}""",
            ),
            strict(
                "modal labels blank",
                modalParts(""","open":true,"label":" ","closeLabel":" """"),
            ),
            lenient(
                "modal sidebar missing id",
                listOf(modal(""","open":true""").replace("\"bar\"", "\"missing\""), menu),
                redBox = true,
            ),
            lenient(
                "modal content missing id",
                listOf(
                    modal(""","open":true""").replace("\"body\"", "\"missing\""),
                    bar,
                    home,
                    inbox,
                ),
                redBox = true,
                dimmed = true,
            ),
            lenient(
                "modal sidebar and content missing ids",
                listOf(
                    modal(""","open":true""")
                        .replace("\"bar\"", "\"missing\"")
                        .replace("\"body\"", "\"missing\"")
                ),
                redBox = true,
            ),
            lenient(
                "modal sidebar number",
                listOf(modal(""","open":true""").replace("\"bar\"", "5"), menu),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "modal sidebar number and open string",
                listOf(modal(""","open":"true"""").replace("\"bar\"", "5"), menu),
                errors = 3, // two faults and the #1574 summary
                redBox = true,
            ),
            lenient(
                "modal without sidebar",
                listOf(
                    """{"id":"root","component":"CupertinoModalSidebar","open":true,"content":"body"}""",
                    menu,
                ),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "modal open string literal",
                modalParts(""","open":"true""""),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "modal open json null",
                modalParts(""","open":null"""),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "modal in a scrolling parent",
                modalParts(""","open":true"""),
                redBox = true,
                message =
                    "CupertinoModalSidebar needs a bounded height; do not put it in a scrolling parent",
                hosting = Hosting.VerticalScroll,
            ),
            // sizes
            strict(
                "forty items",
                listOf(side("""$bound,"content":[${(1..40).joinToString(",") { "\"i$it\"" }}]""")) +
                    (1..40).map { item("i$it", "k$it", "Item $it") },
            ),
            lenient(
                "tiny modal in a horizontal scroll",
                modalParts(""","open":true"""),
                hosting = Hosting.TinyHorizontalScroll,
            ),
            lenient(
                "sidebar in a vertical scroll",
                sidebarParts,
                hosting = Hosting.VerticalScroll,
            ),
        )

    // --- T2 --------------------------------------------------------------------------------------

    @Test
    fun misplacedItemsAreRefusedByCatalogValidatorInStrictMode() {
        val validator =
            CatalogValidator.fromJsonString(contract("compose-cupertino-catalog.json").readText())

        val outsideSidebar =
            validator.validateTree(
                listOf(json(item("root", "k", "L"))),
                SURFACE,
                ValidationMode.STRICT,
            )
        assertFalse(outsideSidebar.isValid)
        assertEquals(emptyList(), outsideSidebar.validComponents)
        val outsideSidebarError = outsideSidebar.errors.single()
        assertEquals(A2uiError.UNALLOWED_PARENT, outsideSidebarError.code)
        assertEquals("/components/0", outsideSidebarError.path)

        val itemInTabBar =
            validator.validateTree(
                listOf(
                        """{"id":"root","component":"CupertinoTabBar","value":{"@path":"/nav/page"},"content":["it"]}""",
                        item("it", "k", "L"),
                    )
                    .map(::json),
                SURFACE,
                ValidationMode.STRICT,
            )
        assertFalse(itemInTabBar.isValid)
        assertEquals(emptyList(), itemInTabBar.validComponents)
        assertEquals(2, itemInTabBar.errors.size)
        val tabBarChildError = itemInTabBar.errors.single { it.code == A2uiError.UNALLOWED_CHILD }
        assertEquals("/components/0/content/0", tabBarChildError.path)
        val sidebarParentError =
            itemInTabBar.errors.single { it.code == A2uiError.UNALLOWED_PARENT }
        assertEquals("/components/1", sidebarParentError.path)

        val tabItemInSidebar =
            validator.validateTree(
                hosted("""{"id":"it","component":"CupertinoTabBarItem","key":"k","label":"L"}""")
                    .map(::json),
                SURFACE,
                ValidationMode.STRICT,
            )
        assertFalse(tabItemInSidebar.isValid)
        assertEquals(emptyList(), tabItemInSidebar.validComponents)
        assertEquals(2, tabItemInSidebar.errors.size)
        val sidebarChildError =
            tabItemInSidebar.errors.single { it.code == A2uiError.UNALLOWED_CHILD }
        assertEquals("/components/0/content/0", sidebarChildError.path)
        val tabItemParentError =
            tabItemInSidebar.errors.single { it.code == A2uiError.UNALLOWED_PARENT }
        assertEquals("/components/1", tabItemParentError.path)
    }

    @Test
    fun everyCaseDrawsInsideItsBoxInLightAndDarkAndNeverThrows() {
        for (case in cases()) {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                val label = "${case.name} $mode"
                val rig =
                    Rig(case.validation, case.surface, case.hosting, case.validate, case.setup)
                rig.frame()
                rig.mode(mode)
                val frame = rig.frame()
                if (case.validation == ValidationMode.STRICT) {
                    assertEquals(emptyList(), rig.host.emittedErrors.toList(), label)
                    assertEquals(0, frame.count(Color.Red, tol = 0), "$label drew the error box")
                    assertTrue(frame.drawsInsideBox(rig.page), "$label drew nothing")
                }
                if (case.validation == ValidationMode.LENIENT) {
                    // Under the scrim an error box in the content is red at 68%.
                    val red =
                        frame.count(Color.Red, tol = 0) +
                            (if (case.dimmed) frame.count(Color(0xFFAD0000), tol = 3) else 0) > 0
                    assertEquals(case.errors, rig.host.emittedErrors.size, "$label errors")
                    // A replaced node is zero-size and reported to the agent instead of drawn red
                    //; the case still expects the failure to show, drawn or reported.
                    assertEquals(case.redBox, red || rig.unknownReported(), "$label error box")
                    if (case.message != null) {
                        assertEquals(
                            listOf(case.message),
                            rig.messages.distinct(),
                            "$label message",
                        )
                    }
                }
                assertTrue(frame.outsideBoxIs(rig.page), "$label drew outside its box")
                rig.close()
            }
        }
    }

    @Test
    fun aModalMidSlideDrawsNothingOutsideItsBox() {
        val rig =
            Rig(
                ValidationMode.STRICT,
                SURFACE,
                setup = created(modalParts(""","open":{"@path":"/nav/open"}"""), navData),
            )
        rig.frame()
        rig.mode(ThemeMode.LIGHT)
        rig.frame()
        rig.host.apply(UpdateDataModel(SURFACE, "/nav/open", JsonPrimitive(true)))
        var sawPanelPartly = false
        repeat(8) { index ->
            val frame = rig.step(40)
            assertTrue(frame.outsideBoxIs(rig.page), "frame $index drew outside its box")
            val panelEdge = frame.at(2f, 150f).isColor(CupertinoColor.BarSurface.light)
            val stripClear = !frame.at(310f, 150f).isColor(CupertinoColor.BarSurface.light)
            if (panelEdge && stripClear) sawPanelPartly = true
        }
        assertTrue(sawPanelPartly, "no frame showed the panel part way")
        rig.close()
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

    /**
     * The selected item's pill, away from its label; the unselected item's row; the pill's text.
     */
    private fun IntArray.pillFill() = at(250f, 22f)

    private fun IntArray.marginBackground() = at(100f, 150f)

    private fun IntArray.hairline() = at(319.5f, 150f)

    private fun IntArray.unselectedLabel(color: Color) =
        count(color, xs = dp(12f, 200f), ys = dp(46f, 86f))

    private fun IntArray.selectedLabel(color: Color) =
        count(color, xs = dp(12f, 100f), ys = dp(2f, 42f))

    /** The strip of the modal the open panel leaves uncovered. */
    private fun IntArray.strip() = at(380f, 150f)

    @Test
    fun theSidebarDrawsTheModesColoursInLightAndDark() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (frame, rig) = lit(sidebarParts, mode)
            assertTrue(
                frame.marginBackground().isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode bar",
            )
            assertTrue(
                frame.hairline().isColor(CupertinoColor.Separator.of(dark)),
                "$mode hairline",
            )
            assertTrue(frame.pillFill().isColor(CupertinoColor.Tint.of(dark)), "$mode pill")
            assertTrue(
                frame.unselectedLabel(CupertinoColor.Label.of(dark)) >= 1,
                "$mode unselected label",
            )
            assertTrue(
                frame.selectedLabel(CupertinoColor.OnTint.of(dark)) >= 1,
                "$mode selected label",
            )
            assertEquals(0, frame.count(CupertinoColor.Tint.otherThan(dark)), "$mode other tint")
            assertEquals(
                0,
                frame.count(CupertinoColor.BarSurface.otherThan(dark), tol = 0),
                "$mode other bar",
            )
            rig.close()
        }
    }

    private fun scrimmed(
        mode: ThemeMode,
        open: Boolean,
        theme: ThemeSpec? = null,
    ): Pair<IntArray, Rig> {
        val rig =
            Rig(
                ValidationMode.STRICT,
                SURFACE,
                setup = created(modalParts(""","open":$open""", quiet), navData),
            )
        if (theme != null) rig.state.updateTheme(theme)
        rig.frame()
        rig.mode(mode)
        // The page is the white content stub in both modes.
        rig.page = Color.White
        return rig.frame() to rig
    }

    @Test
    fun theScrimDarkensAWhiteContentStubByAboutAThirdWhenOpenAndNotWhenClosed() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val (open, openRig) = scrimmed(mode, open = true)
            for (channel in 0..2) {
                val got = open.strip().channel(channel)
                assertTrue(got in 171..176, "$mode open channel $channel is $got")
            }
            openRig.close()
            val (closed, closedRig) = scrimmed(mode, open = false)
            assertTrue(closed.strip().isColor(Color.White, tol = 0), "$mode closed stub")
            closedRig.close()
        }
    }

    @Test
    fun aLiveModeChangeRecoloursTheSidebarInTheSameScene() {
        val rig = Rig(ValidationMode.STRICT, SURFACE, setup = created(sidebarParts, navData))
        val surface = rig.state
        rig.frame()
        rig.mode(ThemeMode.LIGHT)
        val light = rig.frame()
        assertTrue(light.marginBackground().isColor(CupertinoColor.BarSurface.light), "light")
        assertTrue(light.pillFill().isColor(CupertinoColor.Tint.light), "light tint")
        rig.mode(ThemeMode.DARK)
        val dark = rig.frame()
        assertTrue(dark.marginBackground().isColor(CupertinoColor.BarSurface.dark), "dark")
        assertTrue(dark.pillFill().isColor(CupertinoColor.Tint.dark), "dark tint")
        assertEquals(0, dark.count(CupertinoColor.Tint.light), "light tint gone")
        rig.mode(ThemeMode.LIGHT)
        assertTrue(rig.frame().marginBackground().isColor(CupertinoColor.BarSurface.light), "again")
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
    fun eachSidebarTokenChangesTheRoleThatReadsIt() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val want = if (mode == ThemeMode.DARK) tokenDark else tokenLight
            val (primary, a) = lit(sidebarParts, mode, themed("primary"))
            assertTrue(primary.pillFill().isColor(want), "$mode primary")
            a.close()
            val (onPrimary, b) = lit(sidebarParts, mode, themed("onPrimary"))
            assertTrue(onPrimary.selectedLabel(want) >= 1, "$mode onPrimary")
            b.close()
            val (onSurface, c) = lit(sidebarParts, mode, themed("onSurface"))
            assertTrue(onSurface.unselectedLabel(want) >= 1, "$mode onSurface")
            c.close()
            val (surface, d) = lit(sidebarParts, mode, themed("surface"))
            assertTrue(surface.marginBackground().isColor(want), "$mode surface")
            d.close()
            val (line, e) = lit(sidebarParts, mode, themed("outlineVariant"))
            assertTrue(line.hairline().isColor(want), "$mode outlineVariant")
            e.close()
            val (scrim, f) = scrimmed(mode, open = true, theme = themed("scrim"))
            // The token's colour at 32% over white.
            for (channel in 0..2) {
                val tokenChannel = want.toArgb().channel(channel)
                val expected = 255 * 0.68f + tokenChannel * 0.32f
                val got = scrim.strip().channel(channel)
                assertTrue(abs(got - expected) <= 2f, "$mode scrim channel $channel is $got")
            }
            f.close()
        }
    }

    @Test
    fun anUnrelatedTokenGivesTheModesDefaults() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (frame, rig) = lit(sidebarParts, mode, themed("tertiary"))
            assertTrue(
                frame.marginBackground().isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode bar",
            )
            assertTrue(frame.pillFill().isColor(CupertinoColor.Tint.of(dark)), "$mode tint")
            assertEquals(0, frame.count(tokenLight) + frame.count(tokenDark), "$mode token used")
            rig.close()
            val (scrim, scrimRig) = scrimmed(mode, open = true, theme = themed("tertiary"))
            for (channel in 0..2) {
                val got = scrim.strip().channel(channel)
                assertTrue(got in 171..176, "$mode default scrim channel $channel is $got")
            }
            scrimRig.close()
        }
    }

    private companion object {
        const val SURFACE = "s"
        const val BOX_X = 20
        const val BOX_W = 400
        const val BOX_H = 300
        const val W = (BOX_X * 2 + BOX_W) * 3
        const val H = (BOX_X * 2 + BOX_H) * 3
    }
}
