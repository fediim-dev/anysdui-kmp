package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1478: a toast shows its message and its action sends `onAction`; a host shows what is written to
 * its path, ends it on a timer, on its action or on a dismiss, replaces it by a new message, and
 * places it at the bottom of its box.
 *
 * [Invariant] The test density is 1, so a pixel is a dp. Every timer runs on `mainClock`, never on
 * a sleep. A timing counts from the write, which is followed by two frames (32 ms); the margins in
 * the cases are wider than that.
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoToastInteractionTest {

    private fun controller(): SduiTestController =
        SduiTestController(
            listOf(
                CatalogRegistration(
                    ComposeCupertinoRenderer,
                    CatalogValidator.fromJsonString(
                        listOf(
                                File("../contract/catalogs/compose-cupertino-catalog.json"),
                                File("contract/catalogs/compose-cupertino-catalog.json"),
                            )
                            .first { it.exists() }
                            .readText()
                    ),
                )
            )
        )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun ComposeUiTest.show(
        controller: SduiTestController,
        components: List<String>,
        data: String = EMPTY,
        manager: AccessibilityManager? = null,
        host: @Composable (@Composable () -> Unit) -> Unit = { content ->
            Box(Modifier.size(300.dp, 200.dp).testTag("host")) { content() }
        },
    ) {
        controller.createSurface(components.map(::json), json(data))
        setContent {
            CompositionLocalProvider(LocalAccessibilityManager provides manager) {
                host { SduiTestSurface(controller) }
            }
        }
        waitForIdle()
    }

    private fun events(controller: SduiTestController) = controller.actions.map { it.name }

    private fun ComposeUiTest.write(controller: SduiTestController, message: String) {
        controller.updateDataModel("/toast/message", JsonPrimitive(message))
        repeat(2) { mainClock.advanceTimeByFrame() }
    }

    private fun live() =
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    private fun hostNode(extra: String = "", content: Boolean = false) =
        """{"id":"root","component":"CupertinoToastHost","message":{"@path":"/toast/message"},"onDismiss":{"event":{"name":"dismissed","context":{"message":{"@path":"/toast/message"}}}},"onAction":{"event":{"name":"acted","context":{"message":{"@path":"/toast/message"}}}}${if (content) ""","content":"pg"""" else ""}$extra}"""

    private fun host(extra: String = "", content: Boolean = false) =
        listOf(hostNode(extra, content)) + (if (content) listOf(pageNode) else emptyList())

    private val pageNode = """{"id":"pg","component":"CupertinoBadge"}"""

    // --- the stateless toast
    // ----------------------------------------------------------------------

    @Test
    fun aToastDrawsItsMessageAndActionAndTheActionSendsOnActionOnceAndItNeverHides() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val controller = controller()
            show(
                controller,
                listOf(
                    """{"id":"root","component":"CupertinoToast","message":"Deleted","actionLabel":"Undo","onAction":{"event":{"name":"undo"}}}"""
                ),
            )
            onNodeWithText("Deleted").assertExists()
            val action = onNodeWithText("Undo").fetchSemanticsNode()
            assertEquals(Role.Button, action.config.getOrNull(SemanticsProperties.Role))
            assertTrue(action.config.contains(SemanticsActions.OnClick), "no click action")
            onNodeWithText("Undo").performTouchInput { click() }
            mainClock.advanceTimeByFrame()
            assertEquals(listOf("undo"), events(controller))
            mainClock.advanceTimeBy(60_000)
            onNodeWithText("Deleted").assertExists()
            controller.close()
        }

    @Test
    fun aToastWithABlankActionLabelHasNoButton() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"CupertinoToast","message":"Deleted","actionLabel":"  "}"""
            ),
        )
        onNodeWithText("Deleted").assertExists()
        onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertCountEquals(0)
        controller.close()
    }

    @Test
    fun anActionLabelBoundToNothingUsableHasNoButton() = runComposeUiTest {
        for (path in listOf("/none", "/obj", "/z")) {
            val controller = controller()
            show(
                controller,
                listOf(
                    """{"id":"root","component":"CupertinoToast","message":"Deleted","actionLabel":{"@path":"$path"}}"""
                ),
                data = """{"obj":{"a":1},"z":null}""",
            )
            onNodeWithText("Deleted").assertExists()
            onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assertCountEquals(0)
            controller.close()
        }
    }

    /** The height of the host's toast strip, which the live-region wrapper has exactly. */
    private fun ComposeUiTest.toastHeight(controller: SduiTestController, message: String): Int {
        mainClock.autoAdvance = false
        show(controller, host(""","duration":"indefinite""""))
        write(controller, message)
        val height = onNode(live()).fetchSemanticsNode().size.height
        controller.close()
        return height
    }

    @Test
    fun aToastIsAtLeastFortyFourDpTallAndItsMessageTakesAtMostTwoLines() = runComposeUiTest {
        assertEquals(44, toastHeight(controller(), "Hi"))
        val long = toastHeight(controller(), "m".repeat(300))
        assertEquals(long, toastHeight(controller(), "m".repeat(1000)), "the message kept growing")
        assertTrue(long in 45..64, "two lines are $long dp tall")
    }

    // --- host action and dismiss
    // --------------------------------------------------------------------

    @Test
    fun theHostsActionClearsThePathThenSendsOnActionOnceAndNoDismissFollows() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, host(""","actionLabel":"Undo""""))
        write(controller, "Saved")
        onNodeWithText("Saved").assertExists()
        onNodeWithText("Undo").performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        assertEquals(JsonPrimitive(""), controller.value("/toast/message"))
        val event = controller.actions.single()
        assertEquals("acted", event.name)
        assertEquals(JsonPrimitive(""), event.context["message"])
        onNodeWithText("Saved").assertDoesNotExist()
        mainClock.advanceTimeBy(15_000)
        assertEquals(listOf("acted"), events(controller), "a dismiss followed the action")
        controller.close()

        val literal = controller()
        show(
            literal,
            listOf(
                """{"id":"root","component":"CupertinoToastHost","message":"Hi","actionLabel":"Undo","onAction":{"event":{"name":"acted"}},"onDismiss":{"event":{"name":"dismissed"}}}"""
            ),
        )
        mainClock.advanceTimeByFrame()
        onNodeWithText("Hi").assertExists()
        onNodeWithText("Undo").performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        onNodeWithText("Hi").assertDoesNotExist()
        mainClock.advanceTimeBy(15_000)
        assertEquals(listOf("acted"), events(literal))
        literal.close()
    }

    @Test
    fun theDismissActionClearsThePathAndSendsOnDismissOnceOnAPoliteLiveRegion() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, host(""","duration":"indefinite""""))
        write(controller, "Saved")
        onNode(live()).assertExists()
        onNode(live()).performSemanticsAction(SemanticsActions.Dismiss)
        mainClock.advanceTimeByFrame()
        assertEquals(JsonPrimitive(""), controller.value("/toast/message"))
        val event = controller.actions.single()
        assertEquals("dismissed", event.name)
        assertEquals(JsonPrimitive(""), event.context["message"])
        onNodeWithText("Saved").assertDoesNotExist()
        controller.close()
    }

    // --- timing
    // -----------------------------------------------------------------------------------

    private fun ComposeUiTest.assertEndsBetween(
        controller: SduiTestController,
        extra: String,
        presentAt: Long,
        goneAt: Long,
    ) {
        show(controller, host(extra))
        write(controller, "Saved")
        onNodeWithText("Saved").assertExists()
        mainClock.advanceTimeBy(presentAt - 32)
        onNodeWithText("Saved").assertExists()
        mainClock.advanceTimeBy(goneAt - presentAt)
        onNodeWithText("Saved").assertDoesNotExist()
        assertEquals(JsonPrimitive(""), controller.value("/toast/message"))
        val event = controller.actions.single()
        assertEquals("dismissed", event.name)
        assertEquals(JsonPrimitive(""), event.context["message"])
    }

    @Test
    fun shortEndsAtAboutFourSecondsAndLongAtAboutTen() = runComposeUiTest {
        mainClock.autoAdvance = false
        val short = controller()
        assertEndsBetween(short, "", 3_900, 4_100)
        short.close()
        val long = controller()
        assertEndsBetween(long, ""","duration":"long"""", 9_900, 10_100)
        long.close()
    }

    @Test
    fun indefiniteStaysUntilAnEmptyWriteRemovesItWithoutAnEvent() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, host(""","duration":"indefinite""""))
        write(controller, "Saved")
        mainClock.advanceTimeBy(60_000)
        onNodeWithText("Saved").assertExists()
        write(controller, "")
        onNodeWithText("Saved").assertDoesNotExist()
        mainClock.advanceTimeBy(15_000)
        assertEquals(emptyList(), events(controller))
        controller.close()
    }

    @Test
    fun theRecommendedTimeoutOfTheAccessibilityManagerReplacesTheDuration() = runComposeUiTest {
        mainClock.autoAdvance = false
        val asked = mutableListOf<Triple<Long, Boolean, Boolean>>()
        val manager =
            object : AccessibilityManager {
                override fun calculateRecommendedTimeoutMillis(
                    originalTimeoutMillis: Long,
                    containsIcons: Boolean,
                    containsText: Boolean,
                    containsControls: Boolean,
                ): Long {
                    asked += Triple(originalTimeoutMillis, containsText, containsControls)
                    return 20_000
                }
            }
        val controller = controller()
        show(controller, host(""","actionLabel":"Undo""""), manager = manager)
        write(controller, "Saved")
        mainClock.advanceTimeBy(19_900 - 32)
        onNodeWithText("Saved").assertExists()
        mainClock.advanceTimeBy(200)
        onNodeWithText("Saved").assertDoesNotExist()
        assertEquals(listOf(Triple(4_000L, true, true)), asked)
        controller.close()
    }

    @Test
    fun aNewMessageReplacesTheShownOneAndRestartsTheTimer() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, host())
        write(controller, "First")
        mainClock.advanceTimeBy(2_968)
        write(controller, "Second")
        onNodeWithText("First").assertDoesNotExist()
        onNodeWithText("Second").assertExists()
        assertEquals(emptyList(), events(controller), "a replaced message sent an event")
        assertEquals(JsonPrimitive("Second"), controller.value("/toast/message"))
        mainClock.advanceTimeBy(3_900 - 32)
        onNodeWithText("Second").assertExists()
        mainClock.advanceTimeBy(200)
        onNodeWithText("Second").assertDoesNotExist()
        assertEquals(listOf("dismissed"), events(controller))
        onAllNodes(live()).assertCountEquals(0)
        controller.close()
    }

    @Test
    fun aLiteralMessageShowsOnceThenHidesWithOneDismissAndDoesNotComeBack() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"CupertinoToastHost","message":"Hi","onDismiss":{"event":{"name":"dismissed"}}}"""
            ),
        )
        mainClock.advanceTimeByFrame()
        onNodeWithText("Hi").assertExists()
        mainClock.advanceTimeBy(4_100)
        onNodeWithText("Hi").assertDoesNotExist()
        mainClock.advanceTimeBy(15_000)
        onNodeWithText("Hi").assertDoesNotExist()
        assertEquals(listOf("dismissed"), events(controller))
        controller.close()
    }

    @Test
    fun aNumberMessageReadsAsItsText() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"CupertinoToastHost","message":{"@path":"/n"},"duration":"indefinite"}"""
            ),
            data = """{"n":5}""",
        )
        mainClock.advanceTimeByFrame()
        onNodeWithText("5").assertExists()
        controller.close()
    }

    // --- placement
    // --------------------------------------------------------------------------------

    private fun ComposeUiTest.stubPage(
        controller: SduiTestController,
        taps: IntArray,
        modifier: Modifier,
    ) {
        controller.stubById("pg") {
            Box(modifier.testTag("page").clickable { taps[0]++ })
        }
    }

    private fun ComposeUiTest.rect(node: androidx.compose.ui.test.SemanticsNodeInteraction) =
        node.fetchSemanticsNode().boundsInRoot

    @Test
    fun theToastSitsAtTheBottomOfItsBoxOverThePageWithoutMovingIt() = runComposeUiTest {
        mainClock.autoAdvance = false
        val taps = intArrayOf(0)
        val controller = controller()
        stubPage(controller, taps, Modifier.size(100.dp, 50.dp))
        show(controller, host(""","duration":"indefinite"""", content = true))
        val before = rect(onNodeWithTag("page"))
        write(controller, "Saved")
        val toast = rect(onNode(live()))
        assertEquals(184f, toast.bottom, "toast bottom")
        assertEquals(16f, toast.left, "toast left")
        assertEquals(284f, toast.right, "toast right")
        assertEquals(before, rect(onNodeWithTag("page")), "the page moved")
        onNodeWithTag("page").performTouchInput { click() }
        assertEquals(1, taps[0], "the page beside the toast took no tap")
        write(controller, "Other")
        onAllNodes(live()).assertCountEquals(1)
        controller.close()
    }

    @Test
    fun aHostWithoutContentTakesNoSpaceUntilItShowsAToast() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(
            controller,
            host(""","duration":"indefinite""""),
            host = { content ->
                Box(Modifier.size(300.dp, 200.dp)) {
                    Box(Modifier.testTag("surface")) { content() }
                }
            },
        )
        assertEquals(0f, rect(onNodeWithTag("surface")).height, "empty height")
        write(controller, "Saved")
        val toast = rect(onNode(live()))
        assertEquals(toast.height + 32f, rect(onNodeWithTag("surface")).height, "shown height")
        controller.close()
    }

    private fun scaffold() =
        listOf(
            """{"id":"root","component":"CupertinoScaffold","bottomBar":"bar","content":"th"}""",
            """{"id":"bar","component":"CupertinoBadge"}""",
            hostNode(""","duration":"indefinite"""", content = true)
                .replace("\"id\":\"root\"", "\"id\":\"th\""),
            pageNode,
        )

    @Test
    fun inAScaffoldTheToastIsSixteenAboveTheBottomBarWhateverThePageHeight() = runComposeUiTest {
        mainClock.autoAdvance = false
        for (pageModifier in listOf(Modifier.fillMaxSize(), Modifier.size(100.dp, 50.dp))) {
            val taps = intArrayOf(0)
            val controller = controller()
            stubPage(controller, taps, pageModifier)
            controller.stubById("bar") {
                Box(Modifier.fillMaxWidth().height(44.dp).testTag("bar"))
            }
            show(controller, scaffold())
            write(controller, "Saved")
            val bar = rect(onNodeWithTag("bar"))
            assertEquals(bar.top - 16f, rect(onNode(live())).bottom, "toast above the bar")
            controller.close()
        }
    }

    @Test
    fun inAnUnboundedHeightTheHostTakesThePagesHeight() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        stubPage(controller, intArrayOf(0), Modifier.fillMaxWidth().height(500.dp))
        show(
            controller,
            host(""","duration":"indefinite"""", content = true),
            host = { content ->
                Box(Modifier.size(300.dp, 200.dp).verticalScroll(rememberScrollState())) {
                    Box(Modifier.testTag("surface")) { content() }
                }
            },
        )
        assertEquals(500, onNodeWithTag("surface").fetchSemanticsNode().size.height)
        controller.close()
    }

    private companion object {
        const val EMPTY = """{"toast":{"message":""}}"""
    }
}
