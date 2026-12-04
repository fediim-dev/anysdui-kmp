package dev.fediim.anysdui.compose.material3

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.width
import dev.fediim.anysdui.compose.material3.anysdui.generated.ComposeMaterial3Renderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.validation.MotionComponentSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEnterExit
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Material 3 Column and Row provide their scopes to their children (RFC-0006 MOT-03, #1189, O2):
 * their children enter and exit, and a child's `weight` takes effect; Box provides none, so a
 * `weight` inside it is reported and ignored.
 */
@OptIn(ExperimentalTestApi::class)
class ListEnterExitTest {

    private val diagnostics = mutableListOf<String>()
    private lateinit var previousHandler: (String) -> Unit

    @BeforeTest
    fun captureDiagnostics() {
        previousHandler = SduiDiagnostics.handler
        // Setting the handler also forgets what was reported once, so a message is seen here.
        SduiDiagnostics.handler = { diagnostics += it }
    }

    @AfterTest
    fun restoreDiagnostics() {
        SduiDiagnostics.handler = previousHandler
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun box(id: String, width: Int?, extra: String = "", content: String? = null) =
        """{"id":"$id","component":"M3Box","@accessibility":{"label":"$id"},$extra"modifier":[{"type":"size",${width?.let { "\"width\":$it," } ?: ""}"height":20},{"type":"background","color":"#FF0000"}]${content?.let { ""","content":$it""" } ?: ""}}"""

    private fun container(id: String, component: String, vararg children: String) =
        """{"id":"$id","component":"$component","content":[${children.joinToString(",") { "\"$it\"" }}]}"""

    private val fade =
        MotionEnterExit(
            listOf(MotionPreset.Fade),
            MotionTransition(duration = "d300", easing = "linear"),
        )

    private val motionTheme =
        ThemeSpec(
            mode = ThemeMode.LIGHT,
            motion =
                ThemeMotion(
                    durations = mapOf("d300" to MotionDurationToken(millis = 300)),
                    components = mapOf("M3Box" to MotionComponentSpec(enter = fade, exit = fade)),
                ),
        )

    private fun surface(theme: ThemeSpec?, vararg components: String): SurfaceState {
        val state = SurfaceState("s", ComposeMaterial3Renderer.catalogId)
        state.apply(
            CreateSurface(
                "s",
                ComposeMaterial3Renderer.catalogId,
                components = components.map(::json),
            )
        )
        if (theme != null) state.updateTheme(theme)
        return state
    }

    private fun SurfaceState.update(vararg components: String) =
        apply(UpdateComponents("s", components.map(::json)))

    private fun ComposeUiTest.show(state: SurfaceState) {
        mainClock.autoAdvance = false
        setContent {
            SduiSurface(
                state,
                ComposeMaterial3Renderer,
                errorComponent = { n, e -> throw AssertionError("render error in ${n.id}", e) },
            )
        }
        mainClock.advanceTimeBy(48)
    }

    private fun ComposeUiTest.bounds(label: String): DpRect =
        onNodeWithContentDescription(label).getBoundsInRoot()

    private fun ComposeUiTest.alphaAt(bounds: DpRect): Float {
        val pixels = onRoot().captureToImage().toPixelMap()
        val x = ((bounds.left.value + bounds.right.value) / 2f).toInt()
        val y = ((bounds.top.value + bounds.bottom.value) / 2f).toInt()
        // The root shrinks when the copy is gone: nothing is drawn there.
        return if (x < pixels.width && y < pixels.height) pixels[x, y].alpha else 0f
    }

    @Test
    fun aChildOfAnM3ColumnFadesInAndARemovedOneStaysAsAnInertCopyUntilItsExitEnds() =
        runComposeUiTest {
            val state =
                surface(
                    motionTheme,
                    container("root", "M3Column", "a"),
                    box("a", 48),
                )
            show(state)
            state.update(container("root", "M3Column", "a", "p"), box("p", 48))
            mainClock.advanceTimeBy(16)
            val p = bounds("p")
            assertTrue(alphaAt(p) < 0.15f, "enters from nothing")
            mainClock.advanceTimeBy(150)
            assertTrue(abs(alphaAt(p) - 0.5f) < 0.12f, "half-blended at 150 ms: ${alphaAt(p)}")
            mainClock.advanceTimeBy(200)
            assertEquals(1f, alphaAt(p), "full at 300 ms")

            state.update(container("root", "M3Column", "a"))
            mainClock.advanceTimeBy(16)
            mainClock.advanceTimeBy(100)
            val copy = alphaAt(p)
            assertTrue(copy > 0.2f && copy < 1f, "the copy is still drawn part-way out: $copy")
            mainClock.advanceTimeBy(300)
            assertEquals(0f, alphaAt(p), "gone when the exit ends")
        }

    @Test
    fun aWeightedChildOfAnM3RowFillsTheRemainingWidthWithoutADiagnostic() = runComposeUiTest {
        val state =
            surface(
                null,
                container("root", "M3Row", "fixed", "weighted"),
                box("fixed", 48),
                box("weighted", null, extra = "\"weight\":1,"),
            )
        show(state)
        val total = onRoot().getBoundsInRoot().width.value
        assertEquals(48f, bounds("fixed").width.value, 1f)
        assertEquals(total - 48f, bounds("weighted").width.value, 1f, "fills the rest")
        assertEquals(
            emptyList(),
            diagnostics.filter { "weight" in it },
            "no weight outside a ColumnScope or RowScope is reported",
        )
    }

    @Test
    fun aWeightOnAChildOfAnM3BoxInsideAnM3ColumnIsReportedOnceAndNotApplied() = runComposeUiTest {
        val state =
            surface(
                null,
                container("root", "M3Column", "frame"),
                box("frame", null, content = "[\"inner\"]"),
                box("inner", 48, extra = "\"weight\":1,"),
            )
        show(state)
        assertEquals(48f, bounds("inner").width.value, 1f, "not stretched")
        assertEquals(
            1,
            diagnostics.count { "a 'weight' outside a ColumnScope or RowScope is ignored" in it },
            "$diagnostics",
        )
    }

    @Test
    fun anOpenDialogInALeavingChildIsClosedWhileTheChildLeaves() = runComposeUiTest {
        val dialogTheme =
            ThemeSpec(
                mode = ThemeMode.LIGHT,
                motion =
                    ThemeMotion(
                        durations = mapOf("d300" to MotionDurationToken(millis = 300)),
                        components =
                            mapOf(
                                "M3AlertDialog" to MotionComponentSpec(enter = fade, exit = fade)
                            ),
                    ),
            )
        val state =
            surface(
                dialogTheme,
                container("root", "M3Column", "keep", "dlg"),
                box("keep", 48),
                """{"id":"dlg","component":"M3AlertDialog","open":true,"confirmButton":"ok","text":"body"}""",
                """{"id":"ok","component":"M3Text","text":"Confirm"}""",
                """{"id":"body","component":"M3Text","text":"Really?"}""",
            )
        show(state)
        // The control: the live dialog is a window of its own.
        onAllNodesWithText("Really?").assertCountEquals(1)

        state.update(container("root", "M3Column", "keep"))
        mainClock.advanceTimeBy(16)
        mainClock.advanceTimeBy(100)
        onAllNodesWithText("Really?").assertCountEquals(0)
    }
}
