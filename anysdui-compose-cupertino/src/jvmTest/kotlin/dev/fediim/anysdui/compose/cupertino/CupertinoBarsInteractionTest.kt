package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1474: a large title changes the bar, an action in a bar runs once per tap, a scaffold keeps its
 * content between its bars, no bar takes `enabled` while a disabled child action takes no input,
 * and unusual widths lay out without overlap or a throw.
 *
 * [Invariant] The test density is 1, so a pixel is a dp. JVM insets are zero (L9).
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoBarsInteractionTest {

    private fun catalogText(): String =
        listOf(
                File("../contract/catalogs/compose-cupertino-catalog.json"),
                File("contract/catalogs/compose-cupertino-catalog.json"),
            )
            .first { it.exists() }
            .readText()

    private fun controller(): SduiTestController =
        SduiTestController(
            listOf(
                CatalogRegistration(
                    ComposeCupertinoRenderer,
                    CatalogValidator.fromJsonString(catalogText()),
                )
            )
        )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    /** Shows [components] in a [width] x [height] box; render errors land in [renderErrors]. */
    private fun ComposeUiTest.show(
        controller: SduiTestController,
        components: List<String>,
        data: String = "{}",
        width: Dp = 400.dp,
        height: Dp = 700.dp,
        renderErrors: MutableList<String> = mutableListOf(),
        host: @Composable (@Composable () -> Unit) -> Unit = { content ->
            Box(Modifier.size(width, height)) { content() }
        },
    ) {
        controller.createSurface(components.map(::json), json(data))
        setContent {
            host {
                SduiTestSurface(controller) { _, error -> renderErrors += error.message.orEmpty() }
            }
        }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)
        assertEquals(emptyList(), renderErrors)
    }

    private fun ComposeUiTest.rect(node: SemanticsNodeInteraction): Rect {
        val bounds = node.fetchSemanticsNode().boundsInWindow
        val scale = density.density
        return Rect(
            bounds.left / scale,
            bounds.top / scale,
            bounds.right / scale,
            bounds.bottom / scale,
        )
    }

    private fun ComposeUiTest.tap(node: SemanticsNodeInteraction) {
        node.performTouchInput { click() }
        waitForIdle()
    }

    private fun ComposeUiTest.invokeOnClick(node: SemanticsNodeInteraction) {
        val action =
            node.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.action ?: return
        runOnUiThread { action() }
        waitForIdle()
    }

    private fun ComposeUiTest.fontSizeOf(node: SemanticsNodeInteraction): Float {
        val results = mutableListOf<TextLayoutResult>()
        node
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsActions.GetTextLayoutResult)
            ?.action
            ?.invoke(results)
        return results.single().layoutInput.style.fontSize.value
    }

    private fun near(want: Float, got: Float, what: String) =
        assertTrue(abs(want - got) <= 1f, "$what: wanted $want, got $got")

    // --- components ------------------------------------------------------------------------------

    private fun button(id: String, label: String, extra: String = "") =
        """{"id":"$id","component":"CupertinoButton","label":"$label","onClick":{"event":{"name":"${id}_tapped"}}$extra}"""

    private fun bar(extra: String = "", id: String = "bar", title: String = "Settings") =
        """{"id":"$id","component":"CupertinoNavigationBar","title":"$title"$extra}"""

    private fun toolbar(actions: String, id: String = "tools") =
        """{"id":"$id","component":"CupertinoToolbar","actions":$actions}"""

    private val scaffold =
        """{"id":"root","component":"CupertinoScaffold","topBar":"bar","bottomBar":"tools","content":"body"}"""
    private val body = """{"id":"body","component":"CupertinoActivityIndicator"}"""

    /** Draws the scaffold's content as a test box filling the content area. */
    private fun SduiTestController.fillBody() =
        stubById("body") { Box(Modifier.fillMaxSize().testTag("body")) }

    // --- T5: large title -------------------------------------------------------------------------

    private fun largeScaffold(title: String = """"largeTitle":{"@path":"/ui/large"}""") =
        listOf(scaffold, bar(",$title"), toolbar("""["a1"]"""), button("a1", "A1"), body)

    @Test
    fun theLargeTitleChangesTheBarLiveAndBackWithoutRecreation() = runComposeUiTest {
        val controller = controller()
        controller.fillBody()
        show(controller, largeScaffold(), """{"ui":{"large":false}}""")
        val title = { onNodeWithText("Settings") }
        val small = rect(onNodeWithTag("body"))
        assertTrue(title().fetchSemanticsNode().layoutInfo.isPlaced)
        val smallLeft = rect(title()).left
        assertTrue(smallLeft > 100f, "inline title is centred, left $smallLeft")
        assertEquals(17f, fontSizeOf(title()))

        controller.updateDataModel("/ui/large", JsonPrimitive(true))
        waitForIdle()
        val large = rect(onNodeWithTag("body"))
        near(16f, rect(title()).left, "large title start padding")
        assertEquals(34f, fontSizeOf(title()))
        assertTrue(large.top - small.top >= 40f, "content moved down by ${large.top - small.top}")

        controller.updateDataModel("/ui/large", JsonPrimitive(false))
        waitForIdle()
        near(small.top, rect(onNodeWithTag("body")).top, "content top restored")
        near(smallLeft, rect(title()).left, "title position restored")
        assertEquals(17f, fontSizeOf(title()))
        controller.close()
    }

    @Test
    fun aLiteralTrueLargeTitleEqualsABoundTrue() = runComposeUiTest {
        val bound = controller()
        bound.fillBody()
        show(bound, largeScaffold(), """{"ui":{"large":true}}""")
        val boundTop = rect(onNodeWithTag("body")).top
        val boundLeft = rect(onNodeWithText("Settings")).left
        bound.close()

        val literal = controller()
        literal.fillBody()
        setContentAgain(literal)
        near(boundTop, rect(onNodeWithTag("body")).top, "content top")
        near(boundLeft, rect(onNodeWithText("Settings")).left, "title left")
        literal.close()
    }

    private fun ComposeUiTest.setContentAgain(controller: SduiTestController) =
        show(controller, largeScaffold(""""largeTitle":true"""))

    // --- T6: a bar action runs, roles and labels -------------------------------------------------

    private fun ComposeUiTest.assertButtonsRunOnce(
        controller: SduiTestController,
        labels: List<Pair<String, String>>,
    ) {
        var sent = 0
        for ((label, event) in labels) {
            val node = onNodeWithText(label)
            node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            node.assertHasClickAction()
            tap(node)
            assertEquals(++sent, controller.actions.size, "$label tap")
            assertEquals(event, controller.actions.last().name, "$label tap")
            invokeOnClick(node)
            assertEquals(++sent, controller.actions.size, "$label OnClick")
            assertEquals(event, controller.actions.last().name, "$label OnClick")
        }
    }

    private val slotLabels =
        listOf("L1" to "l1_tapped", "L2" to "l2_tapped", "T1" to "t1_tapped", "T2" to "t2_tapped")

    private val slotButtons =
        listOf(
            button("l1", "L1"),
            button("l2", "L2"),
            button("t1", "T1"),
            button("t2", "T2"),
        )

    @Test
    fun aButtonInLeadingTrailingAndActionsSendsOneEventPerTapAndPerClick() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                bar(""","leading":["l1","l2"],"trailing":["t1","t2"]""", id = "root"),
                *slotButtons.toTypedArray(),
            ),
        )
        assertButtonsRunOnce(controller, slotLabels)
        controller.close()

        val tools = controller()
        show(
            tools,
            listOf(toolbar("""["l1","l2"]""", id = "root"), button("l1", "L1"), button("l2", "L2")),
        )
        assertButtonsRunOnce(tools, slotLabels.take(2))
        tools.close()
    }

    @Test
    fun aButtonInsideAScaffoldsBarsSendsOneEventPerTapAndPerClick() = runComposeUiTest {
        val controller = controller()
        controller.fillBody()
        show(
            controller,
            listOf(
                scaffold,
                bar(""","leading":["l1"],"trailing":["t1"]"""),
                toolbar("""["l2","t2"]"""),
                body,
                *slotButtons.toTypedArray(),
            ),
        )
        assertButtonsRunOnce(controller, slotLabels)
        controller.close()
    }

    @Test
    fun theTitleIsAHeadingWithItsTextAlsoWhenLarge() = runComposeUiTest {
        for (large in listOf(false, true)) {
            val controller = controller()
            show(controller, listOf(bar(""","largeTitle":$large""", id = "root")))
            val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
            onAllNodes(heading).assertCountEquals(1)
            onNodeWithText("Settings").assert(heading)
            controller.close()
        }
    }

    // --- T7: scaffold ----------------------------------------------------------------------------

    private val scaffoldParts =
        listOf(
            scaffold,
            bar(),
            toolbar("""["a1"]"""),
            button("a1", "A1"),
            body,
        )

    @Test
    fun contentIsBetweenTheBars() = runComposeUiTest {
        val controller = controller()
        controller.fillBody()
        show(controller, scaffoldParts)
        val content = rect(onNodeWithTag("body"))
        val title = rect(onNodeWithText("Settings"))
        val action = rect(onNodeWithText("A1"))
        assertTrue(
            content.top >= title.bottom,
            "content ${content.top} under title ${title.bottom}",
        )
        assertTrue(
            content.bottom <= action.top,
            "content ${content.bottom} over action ${action.top}",
        )
        near(45f, content.top, "bar and its line")
        near(655f, content.bottom, "toolbar and its line")
        controller.close()
    }

    @Test
    fun withoutBarsContentFillsTheSurface() = runComposeUiTest {
        val controller = controller()
        controller.fillBody()
        show(
            controller,
            listOf("""{"id":"root","component":"CupertinoScaffold","content":"body"}""", body),
        )
        val content = rect(onNodeWithTag("body"))
        assertEquals(Rect(0f, 0f, 400f, 700f), content)
        controller.close()
    }

    @Test
    fun oversizedContentStaysBetweenTheBarsAndABarActionStillRuns() = runComposeUiTest {
        val controller = controller()
        var contentTaps = 0
        controller.stubById("body") {
            Box(
                Modifier.testTag("body")
                    .requiredHeight(2000.dp)
                    .fillMaxWidth()
                    .background(Color.Magenta)
                    .clickable { contentTaps++ }
            )
        }
        show(
            controller,
            listOf(
                scaffold,
                bar(""","trailing":["t1"]"""),
                toolbar("""["a1"]"""),
                button("a1", "A1"),
                button("t1", "T1"),
                body,
            ),
        )
        val content = rect(onNodeWithTag("body"))
        val barBottom = rect(onNodeWithText("Settings")).bottom
        val toolbarTop = rect(onNodeWithText("A1")).top
        assertTrue(content.top >= barBottom, "content ${content.top} under the bar ${barBottom}")
        assertTrue(content.bottom <= toolbarTop, "content ${content.bottom} over the toolbar")
        near(45f, content.top, "bar and its line")
        near(655f, content.bottom, "toolbar and its line")
        tap(onNodeWithText("A1"))
        tap(onNodeWithText("T1"))
        assertEquals(listOf("a1_tapped", "t1_tapped"), controller.actions.map { it.name })
        assertEquals(0, contentTaps)
        controller.close()
    }

    @Test
    fun aSurfaceShorterThanALargeBarThrowsNothing() = runComposeUiTest {
        val controller = controller()
        controller.fillBody()
        show(controller, largeScaffold(""""largeTitle":true"""), height = 40.dp)
        controller.close()
    }

    @Test
    fun withoutABoundedHeightTheScaffoldShowsTheErrorAndDoesNotCrash() = runComposeUiTest {
        val controller = controller()
        val renderErrors = mutableListOf<String>()
        controller.createSurface(scaffoldParts.map(::json))
        setContent {
            Box(Modifier.size(400.dp, 700.dp).verticalScroll(rememberScrollState())) {
                SduiTestSurface(controller) { _, error -> renderErrors += error.message.orEmpty() }
            }
        }
        waitForIdle()
        assertTrue(renderErrors.single().contains("bounded height"), renderErrors.toString())
        controller.close()
    }

    // --- T8: enabled -----------------------------------------------------------------------------

    @Test
    fun noNewComponentTakesEnabledOrStateSupport() {
        val components =
            Json.parseToJsonElement(catalogText()).jsonObject["components"]!!.jsonObject
        for (name in listOf("CupertinoNavigationBar", "CupertinoToolbar", "CupertinoScaffold")) {
            val text = components[name].toString()
            assertFalse("\"enabled\"" in text, "$name takes enabled")
            assertFalse("x-stateSupport" in text, "$name has state support")
        }
    }

    @Test
    fun aDisabledChildActionInABarTakesNoInput() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                bar(""","trailing":["t1"]""", id = "root"),
                button("t1", "T1", ""","enabled":false"""),
            ),
        )
        onNodeWithText("T1").assertIsNotEnabled()
        tap(onNodeWithText("T1"))
        invokeOnClick(onNodeWithText("T1"))
        assertEquals(emptyList(), controller.actions)
        controller.close()

        val tools = controller()
        show(
            tools,
            listOf(toolbar("""["a1"]""", id = "root"), button("a1", "A1", ""","enabled":false""")),
        )
        onNodeWithText("A1").assertIsNotEnabled()
        tap(onNodeWithText("A1"))
        invokeOnClick(onNodeWithText("A1"))
        assertEquals(emptyList(), tools.actions)
        tools.close()
    }

    @Test
    fun aBoundEnabledOnABarActionBlocksThenAllowsTheNextTapWithoutRecreation() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                toolbar("""["a1"]""", id = "root"),
                button("a1", "A1", ""","enabled":{"@path":"/form/ok"}"""),
            ),
            """{"form":{"ok":false}}""",
        )
        tap(onNodeWithText("A1"))
        assertEquals(emptyList(), controller.actions)
        controller.updateDataModel("/form/ok", JsonPrimitive(true))
        waitForIdle()
        onNodeWithText("A1").assertIsEnabled()
        tap(onNodeWithText("A1"))
        assertEquals(listOf("a1_tapped"), controller.actions.map { it.name })
        controller.close()
    }

    // --- T12: layout edges -----------------------------------------------------------------------

    @Test
    fun severalActionsInOneSlotDoNotOverlapAndEachIsTappable() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                bar(""","leading":["l1","l2"],"trailing":["t1","t2"]""", id = "root"),
                *slotButtons.toTypedArray(),
            ),
        )
        val l1 = rect(onNodeWithText("L1"))
        val l2 = rect(onNodeWithText("L2"))
        val t1 = rect(onNodeWithText("T1"))
        val t2 = rect(onNodeWithText("T2"))
        assertTrue(l1.right <= l2.left && t1.right <= t2.left, "overlap")
        assertTrue(l2.right <= t1.left, "slots overlap")
        assertButtonsRunOnce(controller, slotLabels)
        controller.close()
    }

    @Test
    fun aShortTitleIsCentredEvenWithOneWideSlot() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                bar(""","trailing":["t1"]""", id = "root", title = "Hi"),
                button("t1", "Delete everything"),
            ),
        )
        val title = rect(onNodeWithText("Hi"))
        near(200f, (title.left + title.right) / 2f, "title centre")
        assertTrue(title.right <= rect(onNodeWithText("Delete everything")).left)
        controller.close()
    }

    @Test
    fun aLongTitleEndsBetweenTheSlotsAndWideSlotsLeaveItNoWidth() = runComposeUiTest {
        val long = "A very long title that cannot possibly fit between the two slots"
        val controller = controller()
        show(
            controller,
            listOf(
                bar(""","leading":["l1"],"trailing":["t1"]""", id = "root", title = long),
                button("l1", "Back"),
                button("t1", "Done"),
            ),
        )
        val title = rect(onNodeWithText(long))
        assertTrue(title.left >= rect(onNodeWithText("Back")).right, "title over leading")
        assertTrue(title.right <= rect(onNodeWithText("Done")).left, "title over trailing")
        controller.close()

        val wide = controller()
        val label = "w".repeat(18)
        show(
            wide,
            listOf(
                bar(""","leading":["l1"],"trailing":["t1"]""", id = "root"),
                button("l1", label),
                button("t1", label),
            ),
        )
        val slots = onAllNodesWithText(label)
        val lead = rect(slots[0])
        val trail = rect(slots[1])
        val squeezed = rect(onNodeWithText("Settings"))
        assertEquals(0f, squeezed.right - squeezed.left, "title width")
        assertTrue(lead.right <= trail.left, "slots overlap: $lead $trail")
        wide.close()
    }

    @Test
    fun aBarAndAToolbarInAHorizontalScrollThrowNothing() = runComposeUiTest {
        for (parts in
            listOf(
                listOf(bar(""","trailing":["t1"]""", id = "root"), button("t1", "T1")),
                listOf(
                    toolbar("""["a1","a2"]""", id = "root"),
                    button("a1", "A1"),
                    button("a2", "A2"),
                ),
            )) {
            val controller = controller()
            show(
                controller,
                parts,
                host = { content ->
                    Row(Modifier.size(400.dp, 700.dp).horizontalScroll(rememberScrollState())) {
                        content()
                    }
                },
            )
            controller.close()
        }
    }

    @Test
    fun twelveActionsInANarrowToolbarStayInsideIt() = runComposeUiTest {
        val controller = controller()
        val ids = (1..12).map { "a$it" }
        show(
            controller,
            listOf(
                toolbar(ids.joinToString(",", "[", "]") { "\"$it\"" }, id = "root"),
                *ids.map { button(it, "Act${it.drop(1)}") }.toTypedArray(),
            ),
            width = 200.dp,
        )
        for (id in ids) {
            val right = rect(onNodeWithText("Act${id.drop(1)}")).right
            assertTrue(right <= 200f, "$id ends at $right")
        }
        controller.close()
    }
}
