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
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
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
 * #1477: the list row, the pull-down menu and its item, and the sheet draw inside their box (an
 * open menu: inside its box and its panel) and in the colours of the surface theme or the mode,
 * under STRICT validation unless a case says LENIENT. Frames are drawn off screen at 3x, the
 * surface in a sized box that is not clipped, inside a page.
 *
 * [Invariant] JVM insets are zero, so these tests exercise the zero-inset case only (L10).
 */
class CupertinoListMenuSheetRenderTest {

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

    /** One surface in a [boxW] x [boxH] dp box at [BOX_X], [BOX_X] of a 3x scene. */
    private inner class Rig(
        validation: ValidationMode,
        private val surfaceId: String,
        hosting: Hosting = Hosting.Plain,
        val boxW: Int = BOX_W,
        val boxH: Int = BOX_H,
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

        /** Renders 300 ms in three steps, then one more frame, and reads it. */
        fun frame(): IntArray {
            repeat(2) {
                nanos += 100_000_000
                scene.render(nanos)
            }
            return step(100)
        }

        /** Renders one frame [millis] after the last one. */
        fun step(millis: Long): IntArray {
            nanos += millis * 1_000_000
            val bitmap = Bitmap.makeFromImage(scene.render(nanos))
            return IntArray(W * H) { bitmap.getColor(it % W, it / W) }
        }

        fun close() = scene.close()
    }

    /** [this] without the components nothing refers to, which STRICT validation rejects. */
    private fun List<String>.reachable(): List<String> {
        val ids = map { Regex(""""id":"([^"]+)"""").find(it)!!.groupValues[1] }
        val kept = mutableSetOf("root")
        do {
            val before = kept.size
            for ((index, text) in withIndex()) {
                if (ids[index] !in kept) continue
                ids.forEach { other ->
                    if ("\"$other\"" in text.replace("\"id\":\"${ids[index]}\"", "")) kept += other
                }
            }
        } while (kept.size != before)
        return filterIndexed { index, _ -> ids[index] in kept }
    }

    private fun created(components: List<String>, data: String = "{}"): (SurfaceHost) -> Unit = {
        it.apply(
            CreateSurface(
                SURFACE,
                ComposeCupertinoRenderer.catalogId,
                components = components.reachable().map(::json),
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
            if (this[y * W + x].isColor(Color(want), tol)) found++
        }
        return found
    }

    /** The pixels of a dp range inside the box, as pixel ranges. */
    private fun dp(from: Float, to: Float): IntRange =
        ((BOX_X + from) * 3).toInt()..((BOX_X + to) * 3).toInt()

    /** Whether every pixel outside the box and outside [extra] is the page. */
    private fun IntArray.outsideIs(page: Color, boxW: Int, boxH: Int, extra: IntRect?): Boolean {
        val xs = BOX_X * 3 until (BOX_X + boxW) * 3
        val ys = BOX_X * 3 until (BOX_X + boxH) * 3
        for (y in 0 until H) for (x in 0 until W) {
            if (x in xs && y in ys) continue
            if (
                extra != null &&
                    x >= extra.left &&
                    x < extra.right &&
                    y >= extra.top &&
                    y < extra.bottom
            )
                continue
            if (this[y * W + x] != page.toArgb()) {
                return false
            }
        }
        return true
    }

    private fun IntArray.drawsInsideBox(page: Color, boxW: Int, boxH: Int): Boolean {
        val xs = BOX_X * 3 until (BOX_X + boxW) * 3
        val ys = BOX_X * 3 until (BOX_X + boxH) * 3
        for (y in ys) for (x in xs) if (this[y * W + x] != page.toArgb()) return true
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

    private fun Int.channel(index: Int): Int = (this shr (index * 8)) and 0xFF

    // --- components ------------------------------------------------------------------------------

    private val data = """{"o":{"open":false},"obj":{"a":1},"n":5,"x":"x","z":null}"""
    private val openData = """{"o":{"open":true},"obj":{"a":1},"n":5,"x":"x","z":null}"""
    private val indicator = """{"id":"ind","component":"CupertinoBadge"}"""

    private fun listRow(extra: String = "", title: String = """"title":"Title"""") =
        listOf(
            """{"id":"root","component":"CupertinoListRow",$title$extra}""",
            indicator,
            """{"id":"lead","component":"CupertinoBadge"}""",
        )

    private fun item(extra: String = "", label: String = """"label":"Copy"""") =
        """{"id":"it","component":"CupertinoPullDownMenuItem",$label,"onClick":{"event":{"name":"copy"}}$extra}"""

    private fun menu(extra: String = "", trigger: String = "ind", content: String = """["it"]""") =
        listOf(
            """{"id":"root","component":"CupertinoPullDownMenu","trigger":"$trigger","content":$content$extra}""",
            indicator,
            item(),
        )

    private fun sheet(extra: String = "", sheetIds: String = """["row"]""") =
        listOf(
            """{"id":"root","component":"CupertinoSheet","sheet":$sheetIds$extra}""",
            """{"id":"row","component":"CupertinoListRow","title":"Copy link"}""",
            """{"id":"pg","component":"CupertinoBadge"}""",
            indicator,
        )

    private val openMenu = ""","open":true"""

    /**
     * One rendering case.
     *
     * @property box The box, in dp.
     * @property items The items of an open menu; zero for everything else.
     * @property anchored Whether an open menu's trigger is a 10 dp dot at the box's corner, so the
     *   rectangle of its panel is known exactly.
     * @property blank Whether the case may legitimately draw nothing.
     */
    private class Case(
        val name: String,
        val validation: ValidationMode,
        val surface: String,
        val setup: (SurfaceHost) -> Unit,
        val errors: Int = 0,
        val redBox: Boolean = false,
        val message: String? = null,
        val hosting: Hosting = Hosting.Plain,
        val box: Pair<Int, Int> = BOX_W to BOX_H,
        val items: Int = 0,
        val anchored: Boolean = false,
        val blank: Boolean = false,
        val dimmed: Boolean = false,
        val validate: Boolean = true,
    )

    private fun strict(
        name: String,
        components: List<String>,
        data: String = this.data,
        box: Pair<Int, Int> = BOX_W to BOX_H,
        items: Int = 0,
        blank: Boolean = false,
    ) =
        Case(
            name,
            ValidationMode.STRICT,
            SURFACE,
            created(components, data),
            box = box,
            items = items,
            anchored = items > 0,
            blank = blank,
        )

    private fun lenient(
        name: String,
        components: List<String>,
        data: String = this.data,
        errors: Int = 0,
        redBox: Boolean = false,
        message: String? = null,
        hosting: Hosting = Hosting.Plain,
        items: Int = 0,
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
            items = items,
            dimmed = dimmed,
            validate = validate,
        )

    private val smallBox = 60 to 30
    private val itemOutside = "CupertinoPullDownMenuItem must be a child of a CupertinoPullDownMenu"

    private fun cases(): List<Case> =
        listOf(
            Case(
                "example row",
                ValidationMode.STRICT,
                "wifi_row",
                exampleSetup("cupertino-list-row-wifi"),
            ),
            Case(
                "example menu",
                ValidationMode.STRICT,
                "actions_menu",
                exampleSetup("cupertino-pull-down-menu-actions"),
            ),
            Case(
                "example item",
                ValidationMode.STRICT,
                "share_menu",
                exampleSetup("cupertino-pull-down-menu-item-share"),
            ),
            Case(
                "example sheet",
                ValidationMode.STRICT,
                "share_sheet",
                exampleSetup("cupertino-sheet-share"),
            ),
            // CupertinoListRow
            strict("row required only", listRow().take(2)),
            strict("row subtitle", listRow(""","subtitle":"Sub"""").take(2)),
            strict("row subtitle empty", listRow(""","subtitle":""""").take(2)),
            strict("row subtitle blank", listRow(""","subtitle":"   """").take(2)),
            strict(
                "row subtitle absent path",
                listRow(""","subtitle":{"@path":"/none"}""").take(2),
            ),
            strict("row subtitle object", listRow(""","subtitle":{"@path":"/obj"}""").take(2)),
            strict("row subtitle json null", listRow(""","subtitle":{"@path":"/z"}""").take(2)),
            strict("row subtitle number", listRow(""","subtitle":{"@path":"/n"}""").take(2)),
            strict("row slots", listRow(""","leading":"lead","trailing":"ind"""")),
            strict(
                "row long strings",
                listRow(""","subtitle":"${"s".repeat(100)}"""", """"title":"${"t".repeat(100)}"""")
                    .take(2),
            ),
            strict(
                "row child larger than the row",
                listOf(
                    """{"id":"root","component":"CupertinoListRow","title":"T","trailing":"big"}""",
                    """{"id":"big","component":"CupertinoBadge","modifier":[{"type":"size","width":60,"height":120}]}""",
                ),
            ),
            lenient(
                "row leading missing id",
                listRow(""","leading":"missing"""").take(2),
                redBox = true,
            ),
            lenient(
                "row trailing missing id",
                listRow(""","trailing":"missing"""").take(2),
                redBox = true,
            ),
            lenient(
                "row leading number",
                listRow(""","leading":5""").take(2),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "row leading number and trailing object",
                listRow(""","leading":5,"trailing":{"a":1}""").take(2),
                errors = 3, // two faults and the #1574 summary
                redBox = true,
            ),
            lenient(
                "row subtitle list",
                listRow(""","subtitle":["a"]""").take(2),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "row title absent path",
                listRow(title = """"title":{"@path":"/none"}""").take(2),
                redBox = true,
            ),
            lenient(
                "row title object",
                listRow(title = """"title":{"@path":"/obj"}""").take(2),
                redBox = true,
            ),
            lenient(
                "row without title",
                listOf("""{"id":"root","component":"CupertinoListRow"}"""),
                errors = 1,
                redBox = true,
            ),
            // CupertinoPullDownMenu
            strict("menu closed", menu().take(3)),
            strict("menu open", menu(openMenu).take(3), box = smallBox, items = 1),
            strict(
                "menu content empty",
                menu(openMenu, content = "[]").take(2),
                box = smallBox,
                items = 0,
            ),
            strict("menu open absent path", menu(""","open":{"@path":"/none"}""")),
            strict("menu open string", menu(""","open":{"@path":"/x"}""")),
            strict("menu open object", menu(""","open":{"@path":"/obj"}""")),
            strict(
                "menu open bound true",
                menu(""","open":{"@path":"/o/open"}"""),
                openData,
                smallBox,
                items = 1,
            ),
            strict(
                "menu label",
                menu("""$openMenu,"label":"Actions""""),
                box = smallBox,
                items = 1,
            ),
            strict(
                "menu label absent path",
                menu("""$openMenu,"label":{"@path":"/none"}"""),
                box = smallBox,
                items = 1,
            ),
            strict(
                "menu label object",
                menu("""$openMenu,"label":{"@path":"/obj"}"""),
                box = smallBox,
                items = 1,
            ),
            strict(
                "menu label json null",
                menu("""$openMenu,"label":{"@path":"/z"}"""),
                box = smallBox,
                items = 1,
            ),
            strict(
                "menu label blank",
                menu("""$openMenu,"label":"  """"),
                box = smallBox,
                items = 1,
            ),
            lenient(
                "menu content missing id",
                menu(openMenu, content = """["missing"]""").take(2),
                redBox = true,
            ),
            lenient(
                "menu trigger missing id",
                menu(openMenu, trigger = "missing"),
                redBox = true,
                items = 1,
            ),
            lenient(
                "menu content string and number",
                menu(openMenu, content = """["it",5]"""),
                errors = 1,
                redBox = true,
                items = 1,
            ),
            lenient(
                "menu trigger number and open string",
                listOf(
                    """{"id":"root","component":"CupertinoPullDownMenu","trigger":5,"open":"true","content":["it"]}""",
                    item(),
                ),
                errors = 3, // two faults and the #1574 summary
                redBox = true,
            ),
            lenient(
                "menu content template over a non-array",
                menu(openMenu, content = """{"componentId":"it","path":"/x"}"""),
                items = 0,
            ),
            lenient(
                "menu without trigger",
                listOf(
                    """{"id":"root","component":"CupertinoPullDownMenu","content":["it"]}""",
                    item(),
                ),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "menu without content",
                listOf(
                    """{"id":"root","component":"CupertinoPullDownMenu","trigger":"ind"}""",
                    indicator,
                ),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "menu open json null",
                menu(""","open":null""").take(3),
                errors = 1,
                redBox = true,
            ),
            // CupertinoPullDownMenuItem
            strict("item no icons", menu(openMenu).take(3), box = smallBox, items = 1),
            // The item is disabled: an absent or non-`true` `enabled` reads false.
            strict(
                "item enabled absent path",
                menu(openMenu).take(2) + item(""","enabled":{"@path":"/none"}"""),
                box = smallBox,
                items = 1,
            ),
            strict(
                "item enabled string",
                menu(openMenu).take(2) + item(""","enabled":{"@path":"/x"}"""),
                box = smallBox,
                items = 1,
            ),
            lenient(
                "item leading icon missing id",
                menu(openMenu).take(2) + item(""","leadingIcon":"missing""""),
                redBox = true,
                items = 1,
            ),
            lenient(
                "item trailing icon missing id",
                menu(openMenu).take(2) + item(""","trailingIcon":"missing""""),
                redBox = true,
                items = 1,
            ),
            lenient(
                "item leading icon number and enabled string",
                menu(openMenu).take(2) + item(""","leadingIcon":5,"enabled":"x""""),
                errors = 3, // two faults and the #1574 summary
                redBox = true,
                items = 1,
            ),
            lenient(
                "item label absent path",
                menu(openMenu).take(2) + item(label = """"label":{"@path":"/none"}"""),
                redBox = true,
                items = 1,
            ),
            lenient(
                "item label object",
                menu(openMenu).take(2) + item(label = """"label":{"@path":"/obj"}"""),
                redBox = true,
                items = 1,
            ),
            lenient(
                "item without onClick",
                menu(openMenu).take(2) +
                    """{"id":"it","component":"CupertinoPullDownMenuItem","label":"Copy"}""",
                errors = 1,
                redBox = true,
                items = 1,
            ),
            lenient(
                "item outside a menu",
                listOf(item().replace("\"it\"", "\"root\"")),
                redBox = true,
                message = itemOutside,
                validate = false,
            ),
            lenient(
                "item in a sheet",
                sheet(""","open":true""", """["it"]""") + item(),
                redBox = true,
                message = itemOutside,
                validate = false,
            ),
            lenient(
                "tab bar item in a menu",
                menu(openMenu).take(2) +
                    """{"id":"it","component":"CupertinoTabBarItem","key":"k","label":"L"}""",
                redBox = true,
                message = "CupertinoTabBarItem must be a child of a CupertinoTabBar",
                items = 1,
                validate = false,
            ),
            // CupertinoSheet
            strict("sheet required closed", sheet().take(2), blank = true),
            strict("sheet required open", sheet(""","open":true""").take(2)),
            strict("sheet open absent path", sheet(""","open":{"@path":"/none"},"content":"pg"""")),
            strict("sheet open string", sheet(""","open":{"@path":"/x"},"content":"pg"""")),
            strict("sheet open object", sheet(""","open":{"@path":"/obj"},"content":"pg"""")),
            strict("sheet no trigger no content", sheet(""","open":false""").take(2), blank = true),
            strict(
                "sheet trigger and content",
                sheet(""","open":true,"trigger":"ind","content":"pg""""),
            ),
            strict("sheet sheet empty", sheet(""","open":true""", "[]").take(1)),
            strict(
                "sheet no drag handle",
                sheet(""","open":true,"showDragHandle":false""").take(2),
            ),
            strict(
                "sheet drag handle absent path",
                sheet(""","open":true,"showDragHandle":{"@path":"/none"}""").take(2),
            ),
            strict(
                "sheet drag handle string",
                sheet(""","open":true,"showDragHandle":{"@path":"/x"}""").take(2),
            ),
            strict(
                "sheet labels",
                sheet(""","open":true,"label":"Share","closeLabel":"Hide"""").take(2),
            ),
            strict(
                "sheet labels absent path",
                sheet(""","open":true,"label":{"@path":"/none"},"closeLabel":{"@path":"/none"}""")
                    .take(2),
            ),
            strict(
                "sheet labels object",
                sheet(""","open":true,"label":{"@path":"/obj"},"closeLabel":{"@path":"/obj"}""")
                    .take(2),
            ),
            strict(
                "sheet labels json null",
                sheet(""","open":true,"label":{"@path":"/z"},"closeLabel":{"@path":"/z"}""")
                    .take(2),
            ),
            strict(
                "sheet labels blank",
                sheet(""","open":true,"label":" ","closeLabel":" """").take(2),
            ),
            lenient(
                "sheet sheet missing id",
                sheet(""","open":true""", """["missing"]""").take(1),
                redBox = true,
            ),
            lenient(
                "sheet content missing id",
                sheet(""","open":true,"content":"missing"""").take(2),
                redBox = true,
                dimmed = true,
            ),
            lenient(
                "sheet trigger missing id",
                sheet(""","open":true,"trigger":"missing"""").take(2),
                redBox = true,
                dimmed = true,
            ),
            lenient(
                "sheet content number and open string",
                sheet(""","open":"true","content":5""").take(2),
                errors = 3, // two faults and the #1574 summary
                redBox = true,
            ),
            lenient(
                "sheet sheet string and number",
                sheet(""","open":true""", """["row",5]""").take(2),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "sheet without sheet",
                listOf("""{"id":"root","component":"CupertinoSheet","open":true}"""),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "sheet open json null",
                sheet(""","open":null""").take(2),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "sheet in a scrolling parent",
                sheet(""","open":true""").take(2),
                redBox = true,
                message =
                    "CupertinoSheet needs a bounded height; do not put it in a scrolling parent",
                hosting = Hosting.VerticalScroll,
            ),
            lenient(
                "tiny sheet in a horizontal scroll",
                sheet(""","open":true""").take(2),
                hosting = Hosting.TinyHorizontalScroll,
            ),
        )

    // --- T2 --------------------------------------------------------------------------------------

    /** The window rectangle, in pixels, the panel of an open menu with [items] items may fill. */
    private fun panelRect(case: Case): IntRect? {
        if (case.items == 0 && !case.anchored) return null
        val anchor = IntRect(BOX_X * 3, BOX_X * 3, (BOX_X + 10) * 3, (BOX_X + 10) * 3)
        if (!case.anchored) return IntRect(24, 0, W - 24, H)
        val panel = IntSize(250 * 3, 44 * 3 * case.items)
        val at = pullDownMenuPosition(anchor, IntSize(W, H), LayoutDirection.Ltr, panel, 24, 12)
        return IntRect(at.x, at.y, at.x + panel.width, at.y + panel.height)
    }

    @Test
    fun misplacedItemsAreRefusedByCatalogValidatorInStrictMode() {
        val validator =
            CatalogValidator.fromJsonString(contract("compose-cupertino-catalog.json").readText())

        val outsideMenu =
            validator.validateTree(
                listOf(json(item().replace("\"it\"", "\"root\""))),
                SURFACE,
                ValidationMode.STRICT,
            )
        assertFalse(outsideMenu.isValid)
        assertEquals(emptyList(), outsideMenu.validComponents)
        val outsideMenuError = outsideMenu.errors.single()
        assertEquals(A2uiError.UNALLOWED_PARENT, outsideMenuError.code)
        assertEquals("/components/0", outsideMenuError.path)

        val itemInSheet =
            validator.validateTree(
                (sheet(""","open":true""", """["it"]""").take(1) + item()).map(::json),
                SURFACE,
                ValidationMode.STRICT,
            )
        assertFalse(itemInSheet.isValid)
        assertEquals(emptyList(), itemInSheet.validComponents)
        val inSheetError = itemInSheet.errors.single()
        assertEquals(A2uiError.UNALLOWED_PARENT, inSheetError.code)
        assertEquals("/components/1", inSheetError.path)

        val tabItemInMenu =
            validator.validateTree(
                (menu(openMenu).take(2) +
                        """{"id":"it","component":"CupertinoTabBarItem","key":"k","label":"L"}""")
                    .map(::json),
                SURFACE,
                ValidationMode.STRICT,
            )
        assertFalse(tabItemInMenu.isValid)
        assertEquals(emptyList(), tabItemInMenu.validComponents)
        val tabInMenuError = tabItemInMenu.errors.single()
        assertEquals(A2uiError.UNALLOWED_PARENT, tabInMenuError.code)
        assertEquals("/components/2", tabInMenuError.path)
    }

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
                        validate = case.validate,
                        case.setup,
                    )
                rig.frame()
                rig.mode(mode)
                val frame = rig.frame()
                if (case.validation == ValidationMode.STRICT) {
                    assertEquals(emptyList(), rig.host.emittedErrors.toList(), label)
                    assertEquals(0, frame.count(Color.Red, tol = 0), "$label drew the error box")
                    if (!case.blank) {
                        assertTrue(
                            frame.drawsInsideBox(rig.page, case.box.first, case.box.second),
                            "$label drew nothing",
                        )
                    }
                }
                if (case.validation == ValidationMode.LENIENT) {
                    assertEquals(case.errors, rig.host.emittedErrors.size, "$label errors")
                    // Under the scrim an error box in the page is red at 68%.
                    // The runtime's own missing-child box (RenderScope.RenderErrorComponent) draws
                    // its text in 0xFFB3261E since #1608; in a menu panel its red border is
                    // clipped.
                    val red =
                        frame.count(Color.Red, tol = 0) +
                            frame.count(Color(0xFFB3261E), tol = 0) +
                            (if (case.dimmed) frame.count(Color(0xFFAD0000), tol = 3) else 0) > 0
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
                val rect = panelRect(case)
                assertTrue(
                    frame.outsideIs(rig.page, case.box.first, case.box.second, rect),
                    "$label drew outside its box",
                )
                if (rect != null && case.anchored) {
                    val bar = CupertinoColor.BarSurface.of(mode == ThemeMode.DARK)
                    assertTrue(
                        frame.count(
                            bar,
                            tol = 0,
                            xs = (BOX_X + 70) * 3 until rect.right,
                            ys = rect.top until rect.bottom,
                        ) > 0,
                        "$label drew no panel",
                    )
                }
                rig.close()
            }
        }
    }

    @Test
    fun aSheetMidSlideDrawsNothingOutsideItsBoxAndShowsThePanelPartWayBothWays() {
        val rig =
            Rig(
                ValidationMode.STRICT,
                SURFACE,
                setup = created(sheet(""","open":{"@path":"/o/open"}""").take(2), data),
            )
        rig.frame()
        rig.mode(ThemeMode.LIGHT)
        rig.frame()
        val panelColor = CupertinoColor.AlertSurface.light
        fun slide(open: Boolean): Boolean {
            rig.host.apply(UpdateDataModel(SURFACE, "/o/open", JsonPrimitive(open)))
            var sawPanelPartWay = false
            repeat(8) { index ->
                val frame = rig.step(40)
                assertTrue(
                    frame.outsideIs(rig.page, BOX_W, BOX_H, null),
                    "open=$open frame $index outside its box",
                )
                // The page and the light panel are both white. The panel's bottom edge is at the
                // box's bottom, and the scrim still darkens the strip where its final top will be.
                val atBottom = frame.at(380f, 298f).isColor(panelColor)
                val notYetAtFinalTop = !frame.at(380f, 242f).isColor(Color.White)
                if (atBottom && notYetAtFinalTop) sawPanelPartWay = true
            }
            return sawPanelPartWay
        }
        assertTrue(slide(open = true), "no frame showed the panel part way up")
        rig.step(600)
        assertTrue(slide(open = false), "no frame showed the panel part way down")
        rig.close()
    }

    // --- T3 --------------------------------------------------------------------------------------

    private fun lit(
        components: List<String>,
        mode: ThemeMode,
        theme: ThemeSpec? = null,
        data: String = this.data,
        box: Pair<Int, Int> = BOX_W to BOX_H,
    ): Pair<IntArray, Rig> {
        val rig =
            Rig(
                ValidationMode.STRICT,
                SURFACE,
                boxW = box.first,
                boxH = box.second,
                setup = created(components, data),
            )
        if (theme != null) rig.state.updateTheme(theme)
        rig.frame()
        rig.mode(mode)
        return rig.frame() to rig
    }

    private val rowParts = listRow(""","subtitle":"Sub"""").take(2)
    private val menuParts = menu(openMenu)
    private val sheetParts = sheet(""","open":true""")

    // The row is 44 dp tall at the box's top-left: title above subtitle, a line on its bottom edge.
    private fun IntArray.rowBackground() = at(300f, 10f)

    private fun IntArray.rowLine() = at(100f, 43.5f)

    private fun IntArray.title(color: Color) = count(color, xs = dp(16f, 60f), ys = dp(2f, 23f))

    private fun IntArray.subtitle(color: Color) = count(color, xs = dp(16f, 60f), ys = dp(24f, 42f))

    // The menu panel is 250 dp wide, its first item 44 dp tall, 4 dp under a 10 dp trigger.
    private fun IntArray.menuBackground() = at(200f, 30f)

    private fun IntArray.menuBorder() = at(0.5f, 40f)

    private fun IntArray.menuLabel(color: Color) =
        count(color, xs = dp(16f, 80f), ys = dp(26f, 66f))

    // The sheet is 61 dp tall at the bottom of the box: a 17 dp handle row over the 44 dp row.
    private fun IntArray.sheetBackground() = at(380f, 290f)

    private fun IntArray.sheetHandle() = at(200f, 247.5f)

    private fun IntArray.strip() = at(380f, 100f)

    @Test
    fun theRowDrawsTheModesColoursInLightAndDark() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (frame, rig) = lit(rowParts, mode)
            assertTrue(
                frame.rowBackground().isColor(CupertinoColor.AlertSurface.of(dark)),
                "$mode background",
            )
            assertTrue(frame.rowLine().isColor(CupertinoColor.Separator.of(dark)), "$mode line")
            assertTrue(frame.title(CupertinoColor.Label.of(dark)) >= 1, "$mode title")
            assertTrue(
                frame.subtitle(CupertinoColor.SecondaryLabel.of(dark)) >= 1,
                "$mode subtitle",
            )
            rig.close()
        }
    }

    @Test
    fun theOpenMenuDrawsTheModesColoursInLightAndDark() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (frame, rig) = lit(menuParts, mode, box = smallBox)
            assertTrue(
                frame.menuBackground().isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode background",
            )
            assertTrue(
                frame.menuBorder().isColor(CupertinoColor.Separator.of(dark)),
                "$mode border",
            )
            assertTrue(frame.menuLabel(CupertinoColor.Label.of(dark)) >= 1, "$mode item label")
            rig.close()
        }
    }

    @Test
    fun theOpenSheetDrawsTheModesColoursInLightAndDark() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (frame, rig) = lit(sheetParts, mode)
            assertTrue(
                frame.sheetBackground().isColor(CupertinoColor.AlertSurface.of(dark)),
                "$mode background",
            )
            assertTrue(
                frame.sheetHandle().isColor(CupertinoColor.SecondaryLabel.of(dark)),
                "$mode handle",
            )
            rig.close()
        }
    }

    private fun scrimmed(
        parts: List<String>,
        mode: ThemeMode,
        open: Boolean,
        theme: ThemeSpec? = null,
    ): Pair<IntArray, Rig> {
        val rig =
            Rig(
                ValidationMode.STRICT,
                SURFACE,
                setup = created(parts, if (open) openData else data),
            )
        if (theme != null) rig.state.updateTheme(theme)
        rig.frame()
        rig.mode(mode)
        // The page is white in both modes.
        rig.page = Color.White
        return rig.frame() to rig
    }

    private val boundSheet = sheet(""","open":{"@path":"/o/open"}""").take(2)

    @Test
    fun theScrimDarkensAWhitePageByAboutAThirdWhenOpenAndNotWhenClosed() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val (open, openRig) = scrimmed(boundSheet, mode, open = true)
            for (channel in 0..2) {
                val got = open.strip().channel(channel)
                assertTrue(got in 171..176, "$mode open channel $channel is $got")
            }
            openRig.close()
            val (closed, closedRig) = scrimmed(boundSheet, mode, open = false)
            assertTrue(closed.strip().isColor(Color.White, tol = 0), "$mode closed stub")
            closedRig.close()
        }
    }

    @Test
    fun aLiveModeChangeRecoloursAnOpenSheetAndAnOpenMenuInTheSameScene() {
        val sheetRig = Rig(ValidationMode.STRICT, SURFACE, setup = created(sheetParts, data))
        val surface = sheetRig.state
        sheetRig.frame()
        sheetRig.mode(ThemeMode.LIGHT)
        val light = sheetRig.frame()
        assertTrue(
            light.sheetBackground().isColor(CupertinoColor.AlertSurface.light),
            "light sheet",
        )
        sheetRig.mode(ThemeMode.DARK)
        val dark = sheetRig.frame()
        assertTrue(dark.sheetBackground().isColor(CupertinoColor.AlertSurface.dark), "dark sheet")
        assertTrue(dark.sheetHandle().isColor(CupertinoColor.SecondaryLabel.dark), "dark handle")
        sheetRig.mode(ThemeMode.LIGHT)
        assertTrue(
            sheetRig.frame().sheetBackground().isColor(CupertinoColor.AlertSurface.light),
            "again",
        )
        assertSame(surface, sheetRig.host.getSurface(SURFACE))
        sheetRig.close()

        val menuRig =
            Rig(
                ValidationMode.STRICT,
                SURFACE,
                boxW = smallBox.first,
                boxH = smallBox.second,
                setup = created(menuParts, data),
            )
        val menuSurface = menuRig.state
        menuRig.frame()
        menuRig.mode(ThemeMode.LIGHT)
        assertTrue(
            menuRig.frame().menuBackground().isColor(CupertinoColor.BarSurface.light),
            "light menu",
        )
        menuRig.mode(ThemeMode.DARK)
        val darkMenu = menuRig.frame()
        assertTrue(darkMenu.menuBackground().isColor(CupertinoColor.BarSurface.dark), "dark menu")
        assertTrue(darkMenu.menuBorder().isColor(CupertinoColor.Separator.dark), "dark border")
        assertSame(menuSurface, menuRig.host.getSurface(SURFACE))
        menuRig.close()
    }

    // --- T4 --------------------------------------------------------------------------------------

    private val tokenLight = Color(0xFF00AA55)
    private val tokenDark = Color(0xFFAA0055)

    private fun themed(token: String) =
        ThemeSpec(
            colors = mapOf(token to ColorToken(light = "#00AA55", dark = "#AA0055", ref = null))
        )

    @Test
    fun eachTokenChangesTheRoleThatReadsIt() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val want = if (mode == ThemeMode.DARK) tokenDark else tokenLight
            fun row(token: String) = lit(rowParts, mode, themed(token))
            fun menu(token: String) = lit(menuParts, mode, themed(token), box = smallBox)
            fun sheet(token: String) = lit(sheetParts, mode, themed(token))

            val (rowSurface, a) = row("surface")
            assertTrue(rowSurface.rowBackground().isColor(want), "$mode row surface")
            a.close()
            val (rowTitle, b) = row("onSurface")
            assertTrue(rowTitle.title(want) >= 1, "$mode row title")
            b.close()
            val (rowSub, c) = row("onSurfaceVariant")
            assertTrue(rowSub.subtitle(want) >= 1, "$mode row subtitle")
            c.close()
            val (rowLine, d) = row("outlineVariant")
            assertTrue(rowLine.rowLine().isColor(want), "$mode row line")
            d.close()

            val (menuSurface, e) = menu("surface")
            assertTrue(menuSurface.menuBackground().isColor(want), "$mode menu surface")
            e.close()
            val (menuBorder, f) = menu("outlineVariant")
            assertTrue(menuBorder.menuBorder().isColor(want), "$mode menu border")
            f.close()
            val (menuLabel, g) = menu("onSurface")
            assertTrue(menuLabel.menuLabel(want) >= 1, "$mode menu label")
            g.close()

            val (sheetSurface, h) = sheet("surface")
            assertTrue(sheetSurface.sheetBackground().isColor(want), "$mode sheet surface")
            h.close()
            val (sheetHandle, i) = sheet("onSurfaceVariant")
            assertTrue(sheetHandle.sheetHandle().isColor(want), "$mode sheet handle")
            i.close()

            val (scrim, j) = scrimmed(boundSheet, mode, open = true, theme = themed("scrim"))
            // The token's colour at 32% over white.
            for (channel in 0..2) {
                val tokenChannel = want.toArgb().channel(channel)
                val expected = 255 * 0.68f + tokenChannel * 0.32f
                val got = scrim.strip().channel(channel)
                assertTrue(abs(got - expected) <= 2f, "$mode scrim channel $channel is $got")
            }
            j.close()
        }
    }

    @Test
    fun anUnrelatedTokenGivesTheModesDefaults() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val theme = themed("tertiary")
            val (row, a) = lit(rowParts, mode, theme)
            assertTrue(
                row.rowBackground().isColor(CupertinoColor.AlertSurface.of(dark)),
                "$mode row",
            )
            assertEquals(0, row.count(tokenLight) + row.count(tokenDark), "$mode row token used")
            a.close()
            val (menu, b) = lit(menuParts, mode, theme, box = smallBox)
            assertTrue(
                menu.menuBackground().isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode menu",
            )
            b.close()
            val (sheet, c) = lit(sheetParts, mode, theme)
            assertTrue(
                sheet.sheetBackground().isColor(CupertinoColor.AlertSurface.of(dark)),
                "$mode sheet",
            )
            c.close()
            val (scrim, d) = scrimmed(boundSheet, mode, open = true, theme = theme)
            for (channel in 0..2) {
                val got = scrim.strip().channel(channel)
                assertTrue(got in 171..176, "$mode default scrim channel $channel is $got")
            }
            d.close()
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
