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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.FixtureTransport
import dev.fediim.anysdui.runtime.MotionPolicy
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
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jetbrains.skia.Bitmap

/**
 * #1478: the tooltip box and tooltip, the toast and its host, and the progress bar draw inside
 * their box (an open tooltip: inside its box and its panel) and in the colours of the surface theme
 * or the mode, under STRICT validation unless a case says LENIENT. Frames are drawn off screen at
 * 3x, the surface in a sized box that is not clipped, inside a page.
 *
 * [Invariant] This scene has no test clock, so a `delay` runs on real time: an open tooltip here is
 * always one with an action (it never hides itself), and a host that draws a toast uses
 * `Indefinite`, unless it is a vendored example. No pixel check rests on a timer. JVM insets are
 * zero.
 */
class CupertinoFeedbackRenderTest {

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
        motion: MotionPolicy,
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
                motionPolicy = motion,
            )
        } else {
            SurfaceHost(
                transport = transport,
                validator = unvalidatingValidator(),
                validationMode = mode,
                motionPolicy = motion,
            )
        }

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
        motion: MotionPolicy = MotionPolicy.SYSTEM,
        validate: Boolean = true,
        setup: (SurfaceHost) -> Unit,
    ) {
        val transport = FixtureTransport(emptyList())
        val host = host(validation, motion, transport, validate = validate)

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

        /** Moves the mouse onto the middle of the 40 x 20 dp tooltip box and draws the result. */
        fun hover(): IntArray {
            scene.sendPointerEvent(
                PointerEventType.Move,
                Offset((BOX_X + ANCHOR_W / 2f) * 3, (BOX_X + ANCHOR_H / 2f) * 3),
            )
            frame()
            return frame()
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

    private fun created(components: List<String>, data: String = DATA): (SurfaceHost) -> Unit = {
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

    private fun IntArray.pixel(x: Int, y: Int): Int = this[y * W + x]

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

    /** Whether every pixel outside the box is the page. */
    private fun IntArray.outsideIs(page: Color, boxW: Int, boxH: Int): Boolean {
        for (y in 0 until H) for (x in 0 until W) {
            if (!inBox(x, y, boxW, boxH) && this[y * W + x] != page.toArgb()) return false
        }
        return true
    }

    /** The bounds of what is not the page outside the box, or null when there is none. */
    private fun IntArray.outsideBounds(page: Color, boxW: Int, boxH: Int): IntRect? {
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = -1
        var bottom = -1
        for (y in 0 until H) for (x in 0 until W) {
            if (inBox(x, y, boxW, boxH) || this[y * W + x] == page.toArgb()) continue
            left = minOf(left, x)
            top = minOf(top, y)
            right = maxOf(right, x + 1)
            bottom = maxOf(bottom, y + 1)
        }
        return if (right < 0) null else IntRect(left, top, right, bottom)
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

    // --- components ------------------------------------------------------------------------------

    /** The 40 x 20 dp child of a tooltip box, so the box's bounds are known exactly. */
    private val sq =
        """{"id":"c","component":"CupertinoBadge","modifier":[{"type":"size","width":$ANCHOR_W,"height":$ANCHOR_H}]}"""

    private fun tipBox(extra: String = "") =
        """{"id":"root","component":"CupertinoTooltipBox"$extra,"tooltip":"tip","content":"c"}"""

    private fun tip(extra: String = "", text: String = """"text":"Hello"""") =
        """{"id":"tip","component":"CupertinoTooltip",$text$extra}"""

    private val act =
        """{"id":"act","component":"CupertinoButton","label":"Learn","onClick":{"event":{"name":"learn"}}}"""

    /** A tooltip with an action, so it is persistent and the box keeps it open. */
    private fun richTip(extra: String = "", text: String = """"text":"Hello tooltip"""") =
        tip(""","action":"act"$extra""", text)

    private fun box(boxExtra: String = "", tipExtra: String = "") =
        listOf(tipBox(boxExtra), tip(tipExtra), sq)

    private fun openBox(tipExtra: String = "", text: String = """"text":"Hello tooltip"""") =
        listOf(tipBox(), richTip(tipExtra, text), sq, act)

    private fun toast(extra: String = "", message: String = """"message":"Saved"""") =
        listOf("""{"id":"root","component":"CupertinoToast",$message$extra}""")

    private val page = """{"id":"pg","component":"CupertinoBadge"}"""

    private fun toastHost(
        extra: String = "",
        message: String = """"message":"Saved"""",
        withPage: Boolean = true,
    ) =
        listOf(
            """{"id":"root","component":"CupertinoToastHost",$message${if (withPage) ""","content":"pg"""" else ""},"duration":"indefinite"$extra}"""
        ) + (if (withPage) listOf(page) else emptyList())

    private fun progress(extra: String = "") =
        listOf("""{"id":"root","component":"CupertinoProgressView"$extra}""")

    /**
     * One rendering case.
     *
     * @property hover Whether the mouse moves onto the tooltip box, which opens a persistent one.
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
        val hover: Boolean = false,
        val blank: Boolean = false,
        val errorPanel: Boolean = false,
        val validate: Boolean = true,
    )

    private val tipBoxSize = ANCHOR_W to ANCHOR_H
    private val toastBox = 300 to 60

    private fun strict(
        name: String,
        components: List<String>,
        data: String = DATA,
        box: Pair<Int, Int> = BOX_W to BOX_H,
        hover: Boolean = false,
        blank: Boolean = false,
    ) =
        Case(
            name,
            ValidationMode.STRICT,
            SURFACE,
            created(components, data),
            box = box,
            hover = hover,
            blank = blank,
        )

    private fun lenient(
        name: String,
        components: List<String>,
        data: String = DATA,
        errors: Int = 0,
        redBox: Boolean = false,
        message: String? = null,
        box: Pair<Int, Int> = BOX_W to BOX_H,
        hover: Boolean = false,
        hosting: Hosting = Hosting.Plain,
        errorPanel: Boolean = false,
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
            box,
            hover,
            errorPanel = errorPanel,
            validate = validate,
        )

    private fun cases(): List<Case> =
        listOf(
            Case(
                "example tooltip box",
                ValidationMode.STRICT,
                "save_tip",
                exampleSetup("cupertino-tooltip-box-save"),
            ),
            Case(
                "example tooltip",
                ValidationMode.STRICT,
                "sync_tip",
                exampleSetup("cupertino-tooltip-sync"),
            ),
            Case(
                "example toast",
                ValidationMode.STRICT,
                "undo_toast",
                exampleSetup("cupertino-toast-undo"),
            ),
            Case(
                "example toast host",
                ValidationMode.STRICT,
                "saved_toast",
                exampleSetup("cupertino-toast-host-saved"),
            ),
            Case(
                "example progress",
                ValidationMode.STRICT,
                "upload_progress",
                exampleSetup("cupertino-progress-view-upload"),
            ),
            // CupertinoTooltipBox
            strict("box required only", box(), box = tipBoxSize),
            strict("box label", box(""","label":"About""""), box = tipBoxSize),
            strict("box label blank", box(""","label":"  """"), box = tipBoxSize),
            strict(
                "box label absent path",
                box(""","label":{"@path":"/none"}"""),
                box = tipBoxSize,
            ),
            strict("box label object", box(""","label":{"@path":"/obj"}"""), box = tipBoxSize),
            strict("box label json null", box(""","label":{"@path":"/z"}"""), box = tipBoxSize),
            lenient(
                "box tooltip id missing",
                listOf(
                    """{"id":"root","component":"CupertinoTooltipBox","tooltip":"missing","content":"c"}""",
                    sq,
                ),
                box = tipBoxSize,
            ),
            lenient(
                "box content id missing",
                listOf(
                    """{"id":"root","component":"CupertinoTooltipBox","tooltip":"tip","content":"missing"}""",
                    tip(),
                ),
                redBox = true,
            ),
            lenient(
                "box tooltip number",
                listOf(
                    """{"id":"root","component":"CupertinoTooltipBox","tooltip":5,"content":"c"}""",
                    sq,
                ),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "box without tooltip",
                listOf("""{"id":"root","component":"CupertinoTooltipBox","content":"c"}""", sq),
                errors = 1,
                redBox = true,
            ),
            lenient(
                "box without content",
                listOf(
                    """{"id":"root","component":"CupertinoTooltipBox","tooltip":"tip"}""",
                    tip(),
                ),
                errors = 1,
                redBox = true,
            ),
            // CupertinoTooltip, open by hover
            strict("tooltip open", openBox(), hover = true, box = tipBoxSize),
            strict(
                "tooltip title",
                openBox(""","title":"Heading""""),
                hover = true,
                box = tipBoxSize,
            ),
            strict(
                "tooltip title blank",
                openBox(""","title":"  """"),
                hover = true,
                box = tipBoxSize,
            ),
            strict(
                "tooltip title absent path",
                openBox(""","title":{"@path":"/none"}"""),
                hover = true,
                box = tipBoxSize,
            ),
            strict(
                "tooltip title object",
                openBox(""","title":{"@path":"/obj"}"""),
                hover = true,
                box = tipBoxSize,
            ),
            strict(
                "tooltip title json null",
                openBox(""","title":{"@path":"/z"}"""),
                hover = true,
                box = tipBoxSize,
            ),
            strict(
                "tooltip title number",
                openBox(""","title":{"@path":"/n"}"""),
                hover = true,
                box = tipBoxSize,
            ),
            strict(
                "tooltip long text",
                openBox(text = """"text":"${"t".repeat(100)}""""),
                hover = true,
                box = tipBoxSize,
            ),
            lenient(
                "tooltip action id missing",
                listOf(tipBox(), tip(""","action":"missing""""), sq),
                redBox = true,
                hover = true,
                box = tipBoxSize,
            ),
            lenient(
                "tooltip action number stays closed",
                listOf(tipBox(), tip(""","action":5"""), sq),
                errors = 1,
                box = tipBoxSize,
            ),
            lenient(
                "tooltip without text stays closed",
                listOf(tipBox(), """{"id":"tip","component":"CupertinoTooltip"}""", sq),
                errors = 1,
                box = tipBoxSize,
            ),
            lenient(
                "tooltip text absent path",
                listOf(tipBox(), richTip(text = """"text":{"@path":"/none"}"""), sq, act),
                redBox = true,
                errorPanel = true,
                hover = true,
                box = tipBoxSize,
            ),
            lenient(
                "tooltip text object",
                listOf(tipBox(), richTip(text = """"text":{"@path":"/obj"}"""), sq, act),
                redBox = true,
                errorPanel = true,
                hover = true,
                box = tipBoxSize,
            ),
            lenient(
                "tooltip text json null",
                listOf(tipBox(), richTip(text = """"text":{"@path":"/z"}"""), sq, act),
                hover = true,
                box = tipBoxSize,
            ),
            lenient(
                "tooltip outside a box",
                listOf("""{"id":"root","component":"CupertinoTooltip","text":"Hello"}"""),
                redBox = true,
                message = "CupertinoTooltip must be the tooltip of a CupertinoTooltipBox",
                validate = false,
            ),
            // CupertinoToast
            strict("toast required only", toast(), box = toastBox),
            strict("toast action", toast(""","actionLabel":"Undo""""), box = toastBox),
            strict("toast action blank", toast(""","actionLabel":"  """"), box = toastBox),
            strict(
                "toast action absent path",
                toast(""","actionLabel":{"@path":"/none"}"""),
                box = toastBox,
            ),
            strict(
                "toast action object",
                toast(""","actionLabel":{"@path":"/obj"}"""),
                box = toastBox,
            ),
            strict(
                "toast action json null",
                toast(""","actionLabel":{"@path":"/z"}"""),
                box = toastBox,
            ),
            strict(
                "toast action without handler",
                toast(""","actionLabel":"Undo""""),
                box = toastBox,
            ),
            strict(
                "toast long message",
                toast(""","actionLabel":"Undo"""", """"message":"${"m".repeat(100)}""""),
                box = toastBox,
            ),
            lenient(
                "toast action list",
                toast(""","actionLabel":["a"]"""),
                errors = 1,
                redBox = true,
                box = toastBox,
            ),
            lenient(
                "toast message absent path",
                toast(message = """"message":{"@path":"/none"}"""),
                redBox = true,
                box = toastBox,
            ),
            lenient(
                "toast message object",
                toast(message = """"message":{"@path":"/obj"}"""),
                redBox = true,
                box = toastBox,
            ),
            lenient(
                "toast message json null",
                toast(message = """"message":{"@path":"/z"}"""),
                box = toastBox,
            ),
            lenient(
                "toast without message",
                listOf("""{"id":"root","component":"CupertinoToast"}"""),
                errors = 1,
                redBox = true,
                box = toastBox,
            ),
            // CupertinoToastHost
            strict("host shows its toast", toastHost(), box = toastBox.first to 200),
            strict(
                "host message empty",
                toastHost(message = """"message":"""""),
                box = toastBox.first to 200,
                blank = false,
            ),
            strict(
                "host message absent path",
                toastHost(message = """"message":{"@path":"/none"}"""),
                box = toastBox.first to 200,
            ),
            strict(
                "host message object",
                toastHost(message = """"message":{"@path":"/obj"}"""),
                box = toastBox.first to 200,
            ),
            strict(
                "host message json null",
                toastHost(message = """"message":{"@path":"/z"}"""),
                box = toastBox.first to 200,
            ),
            strict(
                "host without content",
                toastHost(withPage = false),
                box = toastBox.first to 200,
                blank = true,
            ),
            strict(
                "host 20 dp tall",
                toastHost(""","actionLabel":"Undo""""),
                box = toastBox.first to 20,
            ),
            lenient(
                "host content id missing",
                listOf(
                    """{"id":"root","component":"CupertinoToastHost","message":"Saved","duration":"indefinite","content":"missing"}"""
                ),
                redBox = true,
                box = toastBox.first to 200,
            ),
            lenient(
                "host content number",
                listOf(
                    """{"id":"root","component":"CupertinoToastHost","message":"Saved","duration":"indefinite","content":5}"""
                ),
                errors = 1,
                redBox = true,
                box = toastBox.first to 200,
            ),
            lenient(
                "host duration unknown",
                listOf(
                    """{"id":"root","component":"CupertinoToastHost","message":"Saved","duration":"x"}"""
                ),
                errors = 1,
                redBox = true,
                box = toastBox.first to 200,
            ),
            lenient(
                "host without message",
                listOf("""{"id":"root","component":"CupertinoToastHost"}"""),
                errors = 1,
                redBox = true,
                box = toastBox.first to 200,
            ),
            // CupertinoProgressView
            strict("progress 0", progress(""","value":0"""), box = 300 to 20),
            strict("progress half", progress(""","value":0.5"""), box = 300 to 20),
            strict("progress 1", progress(""","value":1"""), box = 300 to 20),
            strict("progress negative", progress(""","value":-1"""), box = 300 to 20),
            strict("progress above 1", progress(""","value":2"""), box = 300 to 20),
            strict("progress absent", progress(), box = 300 to 20),
            strict(
                "progress absent path",
                progress(""","value":{"@path":"/none"}"""),
                box = 300 to 20,
            ),
            strict(
                "progress string path",
                progress(""","value":{"@path":"/s"}"""),
                box = 300 to 20,
            ),
            strict(
                "progress object path",
                progress(""","value":{"@path":"/obj"}"""),
                box = 300 to 20,
            ),
            strict("progress json null", progress(""","value":{"@path":"/z"}"""), box = 300 to 20),
            lenient(
                "progress literal string",
                progress(""","value":"x""""),
                errors = 1,
                redBox = true,
                box = 300 to 20,
            ),
            Case(
                "progress in an unbounded width",
                ValidationMode.STRICT,
                SURFACE,
                created(progress(""","value":0.5""")),
                box = tipBoxSize,
                hosting = Hosting.TinyHorizontalScroll,
                blank = true,
            ),
        )

    private fun anchor() =
        IntRect(BOX_X * 3, BOX_X * 3, (BOX_X + ANCHOR_W) * 3, (BOX_X + ANCHOR_H) * 3)

    @Test
    fun tooltipOutsideABoxIsRefusedByCatalogValidatorInStrictMode() {
        val validator =
            CatalogValidator.fromJsonString(contract("compose-cupertino-catalog.json").readText())
        val result =
            validator.validateTree(
                listOf(json("""{"id":"root","component":"CupertinoTooltip","text":"Hello"}""")),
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
                val rig =
                    Rig(
                        case.validation,
                        case.surface,
                        case.hosting,
                        case.box.first,
                        case.box.second,
                        validate = case.validate,
                        setup = case.setup,
                    )
                rig.frame()
                assertTrue(rig.host.getSurface(case.surface) != null, "$label created no surface")
                rig.mode(mode)
                val frame = if (case.hover) rig.hover() else rig.frame()
                if (case.validation == ValidationMode.STRICT) {
                    assertEquals(emptyList(), rig.host.emittedErrors.toList(), label)
                    assertEquals(0, frame.count(Color.Red, tol = 0), "$label drew the error box")
                    if (!case.blank) {
                        assertTrue(
                            frame.drawsInsideBox(rig.page, case.box.first, case.box.second),
                            "$label drew nothing",
                        )
                    }
                } else {
                    assertEquals(case.errors, rig.host.emittedErrors.size, "$label errors")
                    // A replaced node is zero-size and reported to the agent instead of drawn red
                    //; the case still expects the failure to show, drawn or reported.
                    val red = frame.count(Color.Red, tol = 0) > 0
                    assertEquals(case.redBox, red || rig.unknownReported(), "$label red")
                    if (case.message != null) {
                        assertEquals(listOf(case.message), rig.messages.distinct(), label)
                    }
                }
                if (case.hover) {
                    val panel = frame.outsideBounds(rig.page, case.box.first, case.box.second)
                    assertTrue(panel != null, "$label opened no panel")
                    val want =
                        tooltipPosition(
                            anchor(),
                            IntSize(W, H),
                            LayoutDirection.Ltr,
                            IntSize(panel.width, panel.height),
                            24,
                            12,
                        )
                    assertEquals(want, IntOffset(panel.left, panel.top), "$label panel position")
                    assertTrue(
                        panel.left >= 0 && panel.top >= 0 && panel.right <= W && panel.bottom <= H,
                        "$label panel outside the window",
                    )
                    val bar = CupertinoColor.BarSurface.of(mode == ThemeMode.DARK)
                    assertTrue(
                        case.errorPanel ||
                            frame.count(
                                bar,
                                tol = 0,
                                xs = panel.left until panel.right,
                                ys = panel.top until panel.bottom,
                            ) > 0,
                        "$label drew no panel",
                    )
                } else {
                    assertTrue(
                        frame.outsideIs(rig.page, case.box.first, case.box.second),
                        "$label drew outside its box",
                    )
                }
                rig.close()
            }
        }
    }

    @Test
    fun aHostWithNothingToShowDrawsNoToastInLightAndDark() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val bar = CupertinoColor.BarSurface.of(mode == ThemeMode.DARK)
            fun barPixels(message: String): Int {
                val rig =
                    Rig(
                        ValidationMode.STRICT,
                        SURFACE,
                        boxW = 300,
                        boxH = 200,
                        setup = created(toastHost(message = message)),
                    )
                rig.frame()
                rig.mode(mode)
                val frame = rig.frame()
                rig.close()
                return frame.count(bar, tol = 0, xs = dp(0f, 300f), ys = dp(0f, 200f))
            }
            assertTrue(barPixels(""""message":"Saved"""") > 0, "$mode control: no toast drawn")
            for (message in
                listOf(
                    """"message":""""",
                    """"message":{"@path":"/none"}""",
                    """"message":{"@path":"/obj"}""",
                    """"message":{"@path":"/z"}""",
                )) {
                assertEquals(0, barPixels(message), "$mode $message drew a toast")
            }
        }
    }

    @Test
    fun aBlankOrUnreadableTitleLeavesTheTooltipAsTallAsOneWithoutATitle() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            fun panelHeight(extra: String): Int {
                val rig =
                    Rig(
                        ValidationMode.STRICT,
                        SURFACE,
                        boxW = ANCHOR_W,
                        boxH = ANCHOR_H,
                        setup = created(openBox(extra)),
                    )
                rig.frame()
                rig.mode(mode)
                val panel = rig.hover().outsideBounds(rig.page, ANCHOR_W, ANCHOR_H)!!
                rig.close()
                return panel.height
            }
            val plain = panelHeight("")
            assertTrue(panelHeight(""","title":"Heading"""") > plain, "$mode a title adds no line")
            for (title in
                listOf(
                    ",\"title\":\"  \"",
                    ",\"title\":{\"@path\":\"/none\"}",
                    ",\"title\":{\"@path\":\"/obj\"}",
                    ",\"title\":{\"@path\":\"/z\"}",
                )) {
                assertEquals(plain, panelHeight(title), "$mode $title")
            }
        }
    }

    @Test
    fun aToastActionLabelBoundToNothingUsableDrawsNoButtonText() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            fun tinted(extra: String): Int {
                val (frame, rig) = lit(toast(extra), mode, toastBox)
                rig.close()
                return frame.count(CupertinoColor.Tint.of(mode == ThemeMode.DARK), tol = 0)
            }
            assertTrue(tinted(""","actionLabel":"Undo"""") > 0, "$mode control: no button text")
            for (path in listOf("/none", "/obj", "/z")) {
                assertEquals(0, tinted(""","actionLabel":{"@path":"$path"}"""), "$mode $path")
            }
        }
    }

    @Test
    fun theIndeterminateBarMovesInsideItsBoxAndStandsStillUnderReducedMotion() {
        val moving =
            Rig(ValidationMode.STRICT, SURFACE, boxW = 300, boxH = 20, setup = created(progress()))
        moving.frame()
        moving.mode(ThemeMode.LIGHT)
        val frames = List(6) { moving.step(200) }
        frames.forEachIndexed { index, frame ->
            assertTrue(frame.outsideIs(moving.page, 300, 20), "frame $index outside its box")
        }
        assertTrue(frames.any { !it.contentEquals(frames[0]) }, "the segment never moved")
        moving.close()

        val still =
            Rig(
                ValidationMode.STRICT,
                SURFACE,
                boxW = 300,
                boxH = 20,
                motion = MotionPolicy.REDUCED,
                setup = created(progress()),
            )
        still.frame()
        still.mode(ThemeMode.LIGHT)
        val stills = List(6) { still.step(200) }
        stills.forEachIndexed { index, frame ->
            assertTrue(frame.contentEquals(stills[0]), "reduced frame $index moved")
        }
        assertTrue(stills[0].count(CupertinoColor.Tint.light) > 0, "no segment drawn")
        still.close()
    }

    // --- T2: colours -----------------------------------------------------------------------------

    private fun themed(token: String) =
        ThemeSpec(
            colors = mapOf(token to ColorToken(light = "#00AA55", dark = "#AA0055", ref = null))
        )

    private val tokenLight = Color(0xFF00AA55)
    private val tokenDark = Color(0xFFAA0055)

    private fun IntArray.centre(dpX: Float, dpY: Float) = at(dpX, dpY)

    private fun lit(
        parts: List<String>,
        mode: ThemeMode,
        box: Pair<Int, Int>,
        theme: ThemeSpec? = null,
        hover: Boolean = false,
    ): Pair<IntArray, Rig> {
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
        return (if (hover) rig.hover() else rig.frame()) to rig
    }

    /** The probes of a toast in a 300 x 60 dp box: 44 dp tall at the top-left. */
    private inner class ToastProbes(val frame: IntArray) {
        val surface = frame.centre(200f, 22f)
        val border = frame.centre(150f, 0.5f)

        fun label(color: Color) = frame.count(color, xs = dp(16f, 50f), ys = dp(10f, 34f))
    }

    /** The probes of an open tooltip: relative to the panel found beside the 40 x 20 dp box. */
    private inner class TooltipProbes(val frame: IntArray, page: Color) {
        val panel = frame.outsideBounds(page, ANCHOR_W, ANCHOR_H)!!
        val surface = frame.pixel(panel.right - 12, (panel.top + panel.bottom) / 2)
        val border = frame.pixel(panel.left + 1, (panel.top + panel.bottom) / 2)

        fun label(color: Color) =
            frame.count(
                color,
                xs = panel.left + 30..panel.left + 150,
                ys = panel.top + 30..panel.top + 60,
            )
    }

    private val progressBox = 300 to 20

    @Test
    fun everyComponentDrawsTheModesColoursInLightAndDark() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val (toastFrame, toastRig) = lit(toast(message = """"message":"Hi""""), mode, toastBox)
            val toast = ToastProbes(toastFrame)
            assertTrue(
                toast.surface.isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode toast surface",
            )
            assertTrue(
                toast.border.isColor(CupertinoColor.Separator.of(dark)),
                "$mode toast border",
            )
            assertTrue(toast.label(CupertinoColor.Label.of(dark)) >= 1, "$mode toast text")
            toastRig.close()

            val (tipFrame, tipRig) = lit(openBox(), mode, tipBoxSize, hover = true)
            val tooltip = TooltipProbes(tipFrame, tipRig.page)
            assertTrue(
                tooltip.surface.isColor(CupertinoColor.BarSurface.of(dark)),
                "$mode tooltip surface",
            )
            assertTrue(
                tooltip.border.isColor(CupertinoColor.Separator.of(dark)),
                "$mode tooltip border",
            )
            assertTrue(tooltip.label(CupertinoColor.Label.of(dark)) >= 1, "$mode tooltip text")
            tipRig.close()

            val (barFrame, barRig) = lit(progress(""","value":0.5"""), mode, progressBox)
            assertTrue(barFrame.centre(75f, 2f).isColor(CupertinoColor.Tint.of(dark)), "$mode fill")
            assertTrue(
                barFrame.centre(225f, 2f).isColor(CupertinoColor.Track.of(dark)),
                "$mode track",
            )
            barRig.close()
        }
    }

    @Test
    fun theThemesTokensRecolourTheirRolesAndAnUnrelatedTokenChangesNothing() {
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            val dark = mode == ThemeMode.DARK
            val token = if (dark) tokenDark else tokenLight
            fun toastWith(theme: ThemeSpec?) =
                lit(toast(message = """"message":"Hi""""), mode, toastBox, theme)
            fun tooltipWith(theme: ThemeSpec?) =
                lit(openBox(), mode, tipBoxSize, theme, hover = true)
            fun barWith(theme: ThemeSpec?) =
                lit(progress(""","value":0.5"""), mode, progressBox, theme)

            toastWith(themed("surface")).let { (f, r) ->
                assertTrue(ToastProbes(f).surface.isColor(token), "$mode toast surface token")
                r.close()
            }
            toastWith(themed("outlineVariant")).let { (f, r) ->
                assertTrue(ToastProbes(f).border.isColor(token), "$mode toast border token")
                r.close()
            }
            toastWith(themed("onSurface")).let { (f, r) ->
                assertTrue(ToastProbes(f).label(token) >= 1, "$mode toast text token")
                r.close()
            }
            tooltipWith(themed("surface")).let { (f, r) ->
                assertTrue(
                    TooltipProbes(f, r.page).surface.isColor(token),
                    "$mode tooltip surface token",
                )
                r.close()
            }
            tooltipWith(themed("outlineVariant")).let { (f, r) ->
                assertTrue(
                    TooltipProbes(f, r.page).border.isColor(token),
                    "$mode tooltip border token",
                )
                r.close()
            }
            tooltipWith(themed("onSurface")).let { (f, r) ->
                assertTrue(TooltipProbes(f, r.page).label(token) >= 1, "$mode tooltip text token")
                r.close()
            }
            barWith(themed("primary")).let { (f, r) ->
                assertTrue(f.centre(75f, 2f).isColor(token), "$mode fill token")
                assertTrue(
                    f.centre(225f, 2f).isColor(CupertinoColor.Track.of(dark)),
                    "$mode track kept",
                )
                r.close()
            }
            barWith(themed("surfaceVariant")).let { (f, r) ->
                assertTrue(f.centre(225f, 2f).isColor(token), "$mode track token")
                assertTrue(
                    f.centre(75f, 2f).isColor(CupertinoColor.Tint.of(dark)),
                    "$mode fill kept",
                )
                r.close()
            }
            val unrelated = themed("tertiary")
            toastWith(unrelated).let { (f, r) ->
                val probes = ToastProbes(f)
                assertTrue(
                    probes.surface.isColor(CupertinoColor.BarSurface.of(dark)),
                    "$mode toast kept",
                )
                assertNotEquals(token.toArgb(), probes.surface, "$mode unrelated token leaked")
                r.close()
            }
            barWith(unrelated).let { (f, r) ->
                assertTrue(
                    f.centre(75f, 2f).isColor(CupertinoColor.Tint.of(dark)),
                    "$mode bar kept",
                )
                r.close()
            }
        }
    }

    companion object {
        const val SURFACE = "s"
        const val BOX_X = 20
        const val BOX_W = 400
        const val BOX_H = 300
        const val ANCHOR_W = 40
        const val ANCHOR_H = 20
        const val W = (BOX_X * 2 + BOX_W) * 3
        const val H = (BOX_X * 2 + BOX_H) * 3
        const val DATA = """{"obj":{"a":1},"n":5,"x":"x","s":"0.5","z":null}"""
    }
}
