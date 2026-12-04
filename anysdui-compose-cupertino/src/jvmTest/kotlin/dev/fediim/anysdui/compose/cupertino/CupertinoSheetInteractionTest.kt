package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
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
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.MotionPolicy
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1477: the sheet and its triggers reach screen readers, and the sheet opens and closes through
 * its trigger, its bound path, a swipe, the scrim and keys, slides over time, and never lets input
 * reach the page behind it.
 *
 * [Invariant] The test density is 1, so a pixel is a dp; the sheet is 400 x 300 dp unless a test
 * says otherwise. A sheet of one list row and a handle is 61 dp tall, so its top is at 239. JVM
 * insets are zero (L10).
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoSheetInteractionTest {

    private fun registrations() =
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

    private fun controller(): SduiTestController = SduiTestController(registrations())

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun ComposeUiTest.show(
        controller: SduiTestController,
        components: List<String>,
        data: String = CLOSED,
        host: @Composable (@Composable () -> Unit) -> Unit = { content ->
            Box(Modifier.size(400.dp, 300.dp).testTag("modal")) { content() }
        },
    ) {
        controller.createSurface(components.map(::json), json(data))
        setContent { host { SduiTestSurface(controller) } }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)
    }

    private fun events(controller: SduiTestController) = controller.actions.map { it.name }

    private fun ComposeUiTest.tap(node: SemanticsNodeInteraction) {
        node.performTouchInput { click() }
        waitForIdle()
    }

    private fun ComposeUiTest.tapAt(x: Float, y: Float) {
        onNodeWithTag("modal").performTouchInput { click(Offset(x, y)) }
        waitForIdle()
    }

    private fun ComposeUiTest.swipeAcross(fromY: Float, toY: Float, x: Float = 200f) {
        onNodeWithTag("modal").performTouchInput { swipe(Offset(x, fromY), Offset(x, toY), 300) }
        waitForIdle()
    }

    private fun ComposeUiTest.press(key: Key) {
        pane().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private val paneTitle = SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)

    private fun ComposeUiTest.pane() = onNode(paneTitle)

    private fun ComposeUiTest.scrim(description: String = CLOSE) =
        onNodeWithContentDescription(description)

    /** The unclipped top of the panel, in dp. */
    private fun ComposeUiTest.top(): Float = pane().fetchSemanticsNode().positionInRoot.y

    private fun same(want: Float, got: Float, what: String) = assertEquals(want, got, what)

    private fun ComposeUiTest.runDismiss() {
        val action =
            pane().fetchSemanticsNode().config.getOrNull(SemanticsActions.Dismiss)?.action
                ?: error("the pane has no dismiss action")
        runOnUiThread { action() }
        waitForIdle()
    }

    private fun ComposeUiTest.runScrimClick() {
        val action =
            scrim().fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.action
                ?: error("the scrim has no click action")
        runOnUiThread { action() }
        waitForIdle()
    }

    private fun ComposeUiTest.runOnClick(node: SemanticsNodeInteraction) {
        val action =
            node.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.action
                ?: error("no click action")
        runOnUiThread { action() }
        waitForIdle()
    }

    private fun ComposeUiTest.assertOpen(controller: SduiTestController, want: Boolean) =
        assertEquals(JsonPrimitive(want), controller.value("/o/open"))

    private fun ComposeUiTest.openByData(controller: SduiTestController) {
        controller.updateDataModel("/o/open", JsonPrimitive(true))
        waitForIdle()
    }

    private fun SemanticsNodeInteraction.isAbsent(): Boolean = runCatching {
        fetchSemanticsNode()
    }
        .isFailure

    private val dismissEvent =
        ""","onDismissRequest":{"event":{"name":"dismissed","context":{"open":{"@path":"/o/open"}}}}"""

    private val shareButton =
        """{"id":"btn","component":"CupertinoButton","label":"Share","onClick":{"event":{"name":"share","context":{"open":{"@path":"/o/open"}}}}}"""

    private val page =
        """{"id":"page","component":"CupertinoButton","label":"Page","onClick":{"event":{"name":"page_tapped"}}}"""

    private val row = """{"id":"row","component":"CupertinoListRow","title":"Copy link"}"""

    /** A sheet with a trigger, a page and one list row; [open] is the whole `open` property. */
    private fun parts(
        open: String? = BOUND_OPEN,
        extra: String = "",
        sheetChild: String = row,
        sheetId: String = "row",
    ): List<String> =
        listOf(
            """{"id":"root","component":"CupertinoSheet","trigger":"btn","content":"page","sheet":["$sheetId"]${
                open?.let { ""","open":$it""" }.orEmpty()
            }$dismissEvent$extra}""",
            shareButton,
            page,
            sheetChild,
        )

    private fun tall(controller: SduiTestController) {
        controller.stubById("tall") { Box(Modifier.size(100.dp, 600.dp).testTag("tall")) }
    }

    private val tallParts =
        parts(
            sheetChild = """{"id":"tall","component":"CupertinoActivityIndicator"}""",
            sheetId = "tall",
        )

    // --- T6: semantics ---------------------------------------------------------------------------

    @Test
    fun aClosedSheetHasNoPaneScrimOrSheetChildrenButItsPageAndTrigger() = runComposeUiTest {
        val controller = controller()
        show(controller, parts())
        pane().assertDoesNotExist()
        scrim().assertDoesNotExist()
        onNodeWithText("Copy link").assertDoesNotExist()
        onNodeWithText("Page").assertExists()
        onNodeWithText("Share").assertExists()
        controller.close()
    }

    @Test
    fun anOpenSheetNamesItsPaneAndScrimHidesThePageAndTriggerAndRestoresThemOnClosing() =
        runComposeUiTest {
            val controller = controller()
            show(controller, parts(), OPEN)
            assertEquals("Sheet", pane().fetchSemanticsNode().config[SemanticsProperties.PaneTitle])
            pane().assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            scrim().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            scrim().assertHasClickAction()
            onNodeWithText("Copy link").assertExists()
            onNodeWithText("Page").assertDoesNotExist()
            onNodeWithText("Share").assertDoesNotExist()

            controller.updateDataModel("/o/open", JsonPrimitive(false))
            waitForIdle()
            onNodeWithText("Page").assertExists()
            onNodeWithText("Share").assertExists()
            pane().assertDoesNotExist()
            controller.close()
        }

    @Test
    fun theLabelsAreNamedAndABlankAbsentOrUnreadableOneGivesTheDefault() = runComposeUiTest {
        val data = """{"o":{"open":true},"obj":{"a":1},"z":null}"""
        val cases =
            listOf(
                Triple(""","label":"Share sheet","closeLabel":"Hide"""", "Share sheet", "Hide"),
                Triple("", "Sheet", CLOSE),
                Triple(
                    ""","label":{"@path":"/none"},"closeLabel":{"@path":"/none"}""",
                    "Sheet",
                    CLOSE,
                ),
                Triple(
                    ""","label":{"@path":"/obj"},"closeLabel":{"@path":"/obj"}""",
                    "Sheet",
                    CLOSE,
                ),
                Triple(""","label":{"@path":"/z"},"closeLabel":{"@path":"/z"}""", "Sheet", CLOSE),
                Triple(""","label":"   ","closeLabel":"  """", "Sheet", CLOSE),
            )
        for ((extra, paneName, closeName) in cases) {
            val controller = controller()
            show(controller, parts(extra = extra), data)
            assertEquals(
                paneName,
                pane().fetchSemanticsNode().config[SemanticsProperties.PaneTitle],
                extra,
            )
            onNodeWithContentDescription(closeName).assertHasClickAction()
            controller.close()
        }
    }

    @Test
    fun aButtonTriggerKeepsItsRoleAndAPlainStubTriggerGetsTheButtonRoleAndAnOpeningClick() =
        runComposeUiTest {
            val button = controller()
            show(button, parts(open = null))
            onNodeWithText("Share")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            button.close()

            val plain = controller()
            plain.stubById("btn") { Box(Modifier.size(40.dp).testTag("plain")) }
            show(plain, parts(open = null))
            val trigger =
                onNode(
                    SemanticsMatcher("the 40 dp trigger") {
                        it.config.getOrNull(SemanticsProperties.Role) == Role.Button &&
                            it.size.width == 40
                    }
                )
            trigger.assertHasClickAction()
            runOnClick(trigger)
            pane().assertExists()
            plain.close()
        }

    // --- T7: opening -----------------------------------------------------------------------------

    @Test
    fun aLocalSheetStartsClosedAndATriggerTapOpensItAtItsPlaceAndRunsTheTriggersOwnActionOnce() =
        runComposeUiTest {
            val controller = controller()
            show(controller, parts(open = null))
            pane().assertDoesNotExist()
            tap(onNodeWithText("Share"))
            same(239f, top(), "open")
            assertEquals(listOf("share"), events(controller))
            controller.close()
        }

    @Test
    fun aBoundSheetOpensFromTheDataAndATriggerTapWritesTrueBeforeTheTriggersEventReadsIt() =
        runComposeUiTest {
            val controller = controller()
            show(controller, parts())
            openByData(controller)
            same(239f, top(), "opened by data")
            controller.updateDataModel("/o/open", JsonPrimitive(false))
            waitForIdle()
            pane().assertDoesNotExist()
            tap(onNodeWithText("Share"))
            same(239f, top(), "opened by the trigger")
            assertOpen(controller, true)
            assertEquals(JsonPrimitive(true), controller.actions.single().context["open"])
            controller.close()
        }

    @Test
    fun aLiteralTrueSheetIsFirstShownAtItsFinalPlaceAndALiteralFalseOneOpensForNoTap() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val shown = controller()
            show(shown, parts("true"))
            mainClock.advanceTimeByFrame()
            same(239f, top(), "first frame")
            shown.close()

            val hidden = controller()
            show(hidden, parts("false"))
            tap(onNodeWithText("Share"))
            mainClock.advanceTimeBy(500)
            pane().assertDoesNotExist()
            assertEquals(listOf("share"), events(hidden))
            hidden.close()
        }

    @Test
    fun aSwipeUpOnAClosedSheetBoundToAnAbsentPathOpensNothingAndWritesNothing() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(open = """{"@path":"/none/open"}"""))
        swipeAcross(280f, 20f)
        pane().assertDoesNotExist()
        assertNull(controller.value("/none/open"))
        assertEquals(emptyList(), events(controller))
        controller.close()
    }

    @Test
    fun aSwipeUpOnASheetClosedByAnEarlierSwipeDownStaysClosed() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(), OPEN)
        swipeAcross(100f, 299f)
        assertOpen(controller, false)
        pane().assertDoesNotExist()
        swipeAcross(280f, 20f)
        assertOpen(controller, false)
        pane().assertDoesNotExist()
        assertEquals(listOf("dismissed"), events(controller))
        controller.close()
    }

    // --- T7: closing -----------------------------------------------------------------------------

    private fun ComposeUiTest.close(way: String) {
        when (way) {
            "scrim" -> tapAt(200f, 20f)
            "dismiss" -> runDismiss()
            "escape" -> press(Key.Escape)
            "back" -> press(Key.Back)
            else -> swipeAcross(245f, 299f)
        }
    }

    private val ways = listOf("scrim", "dismiss", "escape", "back", "swipe")

    @Test
    fun everyCloseRouteOnABoundSheetClosesItOnceWithOneEventHoldingFalse() = runComposeUiTest {
        for (way in ways) {
            val controller = controller()
            show(controller, parts(), OPEN)
            close(way)
            assertOpen(controller, false)
            pane().assertDoesNotExist()
            assertEquals(listOf("dismissed"), events(controller), way)
            assertEquals(JsonPrimitive(false), controller.actions.single().context["open"], way)
            controller.close()
        }
    }

    @Test
    fun everyCloseRouteOnALocalSheetClosesItWithOneDismissEvent() = runComposeUiTest {
        for (way in ways) {
            val controller = controller()
            show(controller, parts(open = null))
            tap(onNodeWithText("Share"))
            pane().assertExists()
            close(way)
            pane().assertDoesNotExist()
            assertEquals(listOf("share", "dismissed"), events(controller), way)
            controller.close()
        }
    }

    @Test
    fun twoScrimTapsDuringTheCloseSendOneEvent() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, parts())
        openByData(controller)
        mainClock.advanceTimeBy(500)
        tapAt(200f, 20f)
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        scrim().assertExists()
        tapAt(200f, 20f)
        mainClock.advanceTimeBy(500)
        assertEquals(listOf("dismissed"), events(controller))
        pane().assertDoesNotExist()
        controller.close()
    }

    // --- T7: literal true ------------------------------------------------------------------------

    @Test
    fun onALiteralTrueSheetTheScrimTapAndDismissSendOneEventEachAndItStays() = runComposeUiTest {
        val controller = controller()
        show(controller, parts("true"))
        tapAt(200f, 20f)
        assertEquals(listOf("dismissed"), events(controller))
        runDismiss()
        assertEquals(listOf("dismissed", "dismissed"), events(controller))
        runScrimClick()
        assertEquals(listOf("dismissed", "dismissed", "dismissed"), events(controller))
        same(239f, top(), "still open")
        controller.close()
    }

    @Test
    fun onALiteralTrueSheetEscapeAndBackSendNothingStayAndReachAnOuterKeyHandler() =
        runComposeUiTest {
            val reached = mutableListOf<Key>()
            val controller = controller()
            show(
                controller,
                parts("true"),
                host = { content ->
                    Box(
                        Modifier.size(400.dp, 300.dp).testTag("modal").onKeyEvent {
                            if (it.type == KeyEventType.KeyDown) reached += it.key
                            false
                        }
                    ) {
                        content()
                    }
                },
            )
            press(Key.Escape)
            press(Key.Back)
            same(239f, top(), "open")
            assertEquals(emptyList(), events(controller))
            assertEquals(listOf(Key.Escape, Key.Back), reached)
            controller.close()
        }

    @Test
    fun aSwipeDoesNotMoveALiteralTrueSheetAndSendsNothing() = runComposeUiTest {
        val controller = controller()
        show(controller, parts("true"))
        swipeAcross(245f, 299f)
        same(239f, top(), "open")
        assertEquals(emptyList(), events(controller))
        controller.close()
    }

    // --- T7: swipes ------------------------------------------------------------------------------

    @Test
    fun aSwipeDownUnderHalfSettlesBackWithNoWriteAndNoEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(), OPEN)
        swipeAcross(245f, 265f)
        same(239f, top(), "open again")
        assertOpen(controller, true)
        assertEquals(emptyList(), events(controller))
        controller.close()
    }

    @Test
    fun aDragPastTheBottomHeldThenReleasedClosesABoundSheetOnceAndTheDataCanReopenIt() =
        runComposeUiTest {
            val controller = controller()
            show(controller, parts(), OPEN)
            onNodeWithTag("modal").performTouchInput {
                down(Offset(200f, 100f))
                moveTo(Offset(200f, 250f))
                moveTo(Offset(200f, 299f))
            }
            waitForIdle()
            pane().assertDoesNotExist()
            onNodeWithTag("modal").performTouchInput { up() }
            waitForIdle()
            assertOpen(controller, false)
            assertEquals(listOf("dismissed"), events(controller))
            openByData(controller)
            same(239f, top(), "reopened by the data")
            controller.close()
        }

    @Test
    fun aDragPastTheBottomThenBackUpAndReleasedKeepsABoundSheetOpenWithNoWriteAndNoEvent() =
        runComposeUiTest {
            val controller = controller()
            show(controller, parts(), OPEN)
            onNodeWithTag("modal").performTouchInput {
                down(Offset(200f, 100f))
                moveTo(Offset(200f, 299f))
            }
            waitForIdle()
            pane().assertDoesNotExist()
            onNodeWithTag("modal").performTouchInput {
                moveTo(Offset(200f, 200f))
                up()
            }
            waitForIdle()
            same(239f, top(), "open again")
            assertOpen(controller, true)
            assertEquals(emptyList(), events(controller))
            controller.close()
        }

    @Test
    fun aClickActionOnAButtonTriggerRunsTheButtonsOwnActionOnceAndOpensNoPane() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(open = null))
        runOnClick(onNodeWithText("Share"))
        assertEquals(listOf("share"), events(controller))
        pane().assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aDragReleasedAboveHalfDuringTheClosingSlideDoesNotReopenTheSheet() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, parts(), OPEN)
        mainClock.advanceTimeBy(500)
        tapAt(200f, 20f)
        mainClock.advanceTimeBy(100)
        pane().assertExists()
        onNodeWithTag("modal").performTouchInput {
            down(Offset(200f, 150f))
            moveTo(Offset(200f, 100f))
            moveTo(Offset(200f, 20f))
        }
        mainClock.advanceTimeByFrame()
        // 239 is the open top and the panel is 61 dp tall, so above half is a top under 269.5.
        assertTrue(top() < 269.5f, "the drag put the panel above half: ${top()}")
        onNodeWithTag("modal").performTouchInput { up() }
        mainClock.advanceTimeBy(600)
        assertOpen(controller, false)
        assertEquals(listOf("dismissed"), events(controller))
        pane().assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aSwipeDownOnShortContentClosesTheSheet() = runComposeUiTest {
        val controller = controller()
        controller.stubById("short") { Box(Modifier.size(100.dp, 100.dp).testTag("short")) }
        show(
            controller,
            parts(
                sheetChild = """{"id":"short","component":"CupertinoActivityIndicator"}""",
                sheetId = "short",
            ),
            OPEN,
        )
        // The panel is 117 dp tall, so its top is at 183 and the content starts at 200.
        swipeAcross(210f, 299f, x = 50f)
        assertOpen(controller, false)
        assertEquals(listOf("dismissed"), events(controller))
        controller.close()
    }

    @Test
    fun aSwipeDownOnTheHandleOfTallContentClosesTheSheet() = runComposeUiTest {
        val controller = controller()
        tall(controller)
        show(controller, tallParts, OPEN)
        // The panel top is 56; the handle row is the first 17 dp below it.
        swipeAcross(60f, 299f)
        assertOpen(controller, false)
        assertEquals(listOf("dismissed"), events(controller))
        controller.close()
    }

    @Test
    fun aSwipeUpOnTallContentScrollsItAndTheSheetStaysOpen() = runComposeUiTest {
        val controller = controller()
        tall(controller)
        show(controller, tallParts, OPEN)
        val before = onNodeWithTag("tall").fetchSemanticsNode().positionInRoot.y
        swipeAcross(280f, 150f)
        assertOpen(controller, true)
        same(56f, top(), "sheet top")
        assertTrue(
            onNodeWithTag("tall").fetchSemanticsNode().positionInRoot.y < before,
            "the content scrolled: $before to ${onNodeWithTag("tall").fetchSemanticsNode().positionInRoot.y}",
        )
        assertEquals(emptyList(), events(controller))
        controller.close()
    }

    // --- T7: input and focus ---------------------------------------------------------------------

    private fun stubs(
        controller: SduiTestController,
        taps: IntArray,
        focus: FocusRequester,
        focused: BooleanArray,
    ) {
        controller.stubById("page") {
            Box(Modifier.fillMaxSize().clickable { taps[0]++ }) {
                Box(
                    Modifier.size(20.dp)
                        .focusRequester(focus)
                        .onFocusChanged { if (it.isFocused) focused[0] = true }
                        .focusable()
                )
            }
        }
    }

    @Test
    fun aTapOnThePageRunsNothingWhileOpenAlsoDuringTheCloseAndRunsOnceAfter() = runComposeUiTest {
        mainClock.autoAdvance = false
        val taps = intArrayOf(0)
        val controller = controller()
        stubs(controller, taps, FocusRequester(), booleanArrayOf(false))
        show(controller, parts())
        tapAt(200f, 100f)
        assertEquals(1, taps[0], "tap on the closed sheet")
        openByData(controller)
        mainClock.advanceTimeBy(500)
        taps[0] = 0
        tapAt(200f, 100f)
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        pane().assertExists()
        tapAt(200f, 100f)
        assertEquals(0, taps[0], "taps while open or closing")
        mainClock.advanceTimeBy(500)
        pane().assertDoesNotExist()
        tapAt(200f, 100f)
        assertEquals(1, taps[0], "tap after the close")
        controller.close()
    }

    @Test
    fun aTapOnThePanelsBlankAreaKeepsItOpenWithNoEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(), OPEN)
        tapAt(380f, 280f)
        same(239f, top(), "open")
        assertEquals(emptyList(), events(controller))
        controller.close()
    }

    @Test
    fun aSliderInTheSheetKeepsItsHorizontalDragAndTheSheetStaysOpen() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            parts(
                sheetChild =
                    """{"id":"row","component":"CupertinoSlider","value":{"@path":"/vol"},"min":0,"max":100}"""
            ),
            """{"o":{"open":true},"vol":0}""",
        )
        swipeAcrossHorizontally()
        assertTrue(
            (controller.value("/vol") as JsonPrimitive).content.toDouble() > 50.0,
            "the slider moved",
        )
        assertOpen(controller, true)
        controller.close()
    }

    private fun ComposeUiTest.swipeAcrossHorizontally() {
        onNodeWithTag("modal").performTouchInput {
            swipe(Offset(20f, 270f), Offset(380f, 270f), 300)
        }
        waitForIdle()
    }

    @Test
    fun thePaneTakesFocusAfterEveryWayOfOpening() = runComposeUiTest {
        val update = controller()
        show(update, parts())
        openByData(update)
        pane().assertIsFocused()
        update.close()

        val local = controller()
        show(local, parts(open = null))
        tap(onNodeWithText("Share"))
        pane().assertIsFocused()
        local.close()

        val literal = controller()
        show(literal, parts("true"))
        pane().assertIsFocused()
        literal.close()
    }

    @Test
    fun thePageTakesNoFocusWhileOpenTabAndShiftTabKeepItOutAndEscapeStillCloses() =
        runComposeUiTest {
            val focus = FocusRequester()
            val focused = booleanArrayOf(false)
            val controller = controller()
            stubs(controller, intArrayOf(0), focus, focused)
            show(controller, parts(), OPEN)
            runOnUiThread { focus.requestFocus() }
            waitForIdle()
            assertEquals(false, focused[0], "focus after requestFocus")
            // More presses than there are focusable elements (the pane and the stub).
            repeat(6) { index ->
                press(Key.Tab)
                assertEquals(false, focused[0], "focus after Tab $index")
                scrim().assertIsNotFocused()
            }
            repeat(6) { index ->
                pane().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
                waitForIdle()
                assertEquals(false, focused[0], "focus after Shift+Tab $index")
                scrim().assertIsNotFocused()
            }
            press(Key.Escape)
            assertOpen(controller, false)
            assertEquals(listOf("dismissed"), events(controller))
            controller.close()
        }

    // --- T7: motion ------------------------------------------------------------------------------

    @Test
    fun theSheetSlidesUpOverTimeAndDownAgain() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, parts())
        controller.updateDataModel("/o/open", JsonPrimitive(true))
        var elapsed = 0L
        pane().assertDoesNotExist()
        while (pane().isAbsent()) {
            mainClock.advanceTimeByFrame()
            elapsed += FRAME_MS
            assertTrue(elapsed <= 100, "the panel appears within a few frames")
        }
        val first = top()
        assertTrue(first > 239f && first <= 300f, "first frame at $first")
        mainClock.advanceTimeBy(150 - elapsed)
        val middle = top()
        assertTrue(middle > 239f && middle < first, "after 150 ms at $middle")
        mainClock.advanceTimeBy(500)
        same(239f, top(), "settled open")

        controller.updateDataModel("/o/open", JsonPrimitive(false))
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        val leaving = top()
        assertTrue(leaving >= 239f && leaving < 300f, "leaving at $leaving")
        mainClock.advanceTimeBy(150)
        val halfway = top()
        assertTrue(halfway > leaving && halfway < 300f, "closing after 150 ms at $halfway")
        mainClock.advanceTimeBy(500)
        pane().assertDoesNotExist()
        controller.close()
    }

    @Test
    fun underReducedMotionTheSheetSnapsToItsPlaceWithinTwoFrames() = runComposeUiTest {
        mainClock.autoAdvance = false
        val host = SurfaceHost(registrations = registrations(), motionPolicy = MotionPolicy.REDUCED)
        host.apply(
            CreateSurface(
                "s",
                ComposeCupertinoRenderer.catalogId,
                components = parts().map(::json),
                dataModel = json(CLOSED),
            )
        )
        setContent {
            Box(Modifier.size(400.dp, 300.dp).testTag("modal")) {
                SduiSurface(host, "s", ComposeCupertinoRenderer)
            }
        }
        mainClock.advanceTimeByFrame()
        pane().assertDoesNotExist()
        host.apply(UpdateDataModel("s", "/o/open", JsonPrimitive(true)))
        mainClock.advanceTimeByFrame()
        if (!pane().isAbsent()) same(239f, top(), "after one frame")
        mainClock.advanceTimeByFrame()
        same(239f, top(), "after two frames")
        host.coroutineScope.cancel()
    }

    // --- T7: edges -------------------------------------------------------------------------------

    @Test
    fun inA300DpTallSheetTheTallPanelLeavesA56DpStripThatCloses() = runComposeUiTest {
        val controller = controller()
        tall(controller)
        show(controller, tallParts, OPEN)
        same(56f, top(), "panel top")
        tapAt(200f, 28f)
        assertOpen(controller, false)
        assertEquals(listOf("dismissed"), events(controller))
        controller.close()
    }

    private companion object {
        const val BOUND_OPEN = """{"@path":"/o/open"}"""
        const val CLOSED = """{"o":{"open":false}}"""
        const val OPEN = """{"o":{"open":true}}"""
        const val CLOSE = "Close sheet"
        const val FRAME_MS = 16L
    }
}
