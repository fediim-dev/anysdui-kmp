package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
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
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1476: the modal sidebar and its items reach screen readers, and the modal opens and closes
 * through its bound path, a swipe, the scrim and keys, slides over time, and never lets input reach
 * the content behind it.
 *
 * [Invariant] The test density is 1, so a pixel is a dp; the modal is 400 x 300 dp unless a test
 * says otherwise, and its sidebar is 320 dp wide. JVM insets are zero (L10).
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoModalSidebarInteractionTest {

    private fun catalogText(): String =
        listOf(
                File("../contract/catalogs/compose-cupertino-catalog.json"),
                File("contract/catalogs/compose-cupertino-catalog.json"),
            )
            .first { it.exists() }
            .readText()

    private fun registrations() =
        listOf(
            CatalogRegistration(
                ComposeCupertinoRenderer,
                CatalogValidator.fromJsonString(catalogText()),
            )
        )

    private fun controller(): SduiTestController = SduiTestController(registrations())

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    /** Shows [components] in a [width] x [height] box tagged `modal`. */
    private fun ComposeUiTest.show(
        controller: SduiTestController,
        components: List<String>,
        data: String = CLOSED,
        width: Dp = 400.dp,
        height: Dp = 300.dp,
        host: @Composable (@Composable () -> Unit) -> Unit = { content ->
            Box(Modifier.size(width, height).testTag("modal")) { content() }
        },
    ) {
        controller.createSurface(components.map(::json), json(data))
        setContent { host { SduiTestSurface(controller) } }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)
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

    private fun ComposeUiTest.tapAt(x: Float, y: Float) {
        onNodeWithTag("modal").performTouchInput { click(Offset(x, y)) }
        waitForIdle()
    }

    private fun ComposeUiTest.swipeAcross(fromX: Float, toX: Float, y: Float = 150f) {
        onNodeWithTag("modal").performTouchInput {
            swipe(Offset(fromX, y), Offset(toX, y), 300)
        }
        waitForIdle()
    }

    private fun ComposeUiTest.press(key: Key) {
        onNode(paneTitle).performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun same(want: Float, got: Float, what: String) = assertEquals(want, got, what)

    private val paneTitle = SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)

    private val selectableGroup = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

    private fun ComposeUiTest.pane() = onNode(paneTitle)

    private fun ComposeUiTest.scrim(description: String = CLOSE) =
        onNodeWithContentDescription(description)

    private fun ComposeUiTest.right() = rect(pane()).right

    private fun ComposeUiTest.runDismiss() {
        val action =
            pane().fetchSemanticsNode().config.getOrNull(SemanticsActions.Dismiss)?.action
                ?: error("the pane has no dismiss action")
        runOnUiThread { action() }
        waitForIdle()
    }

    private fun ComposeUiTest.runScrimClick(description: String = CLOSE) {
        val action =
            scrim(description)
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsActions.OnClick)
                ?.action ?: error("the scrim has no click action")
        runOnUiThread { action() }
        waitForIdle()
    }

    // --- components ------------------------------------------------------------------------------

    private val dismissEvent =
        ""","onDismissRequest":{"event":{"name":"dismissed","context":{"open":{"@path":"/nav/open"}}}}"""

    private val menu =
        """{"id":"body","component":"CupertinoButton","label":"Menu","onClick":{"event":{"name":"menu_tapped"}}}"""

    /** A modal with a two-item sidebar and [content]; [open] is the whole `open` property. */
    private fun parts(
        open: String? = BOUND_OPEN,
        extra: String = "",
        content: String = menu,
    ): List<String> =
        listOf(
            """{"id":"root","component":"CupertinoModalSidebar","sidebar":"bar","content":"body"${
                open?.let { ""","open":$it""" }.orEmpty()
            }$dismissEvent$extra}""",
            """{"id":"bar","component":"CupertinoSidebar","value":{"@path":"/nav/page"},"content":["inbox","other"]}""",
            """{"id":"inbox","component":"CupertinoSidebarItem","key":"inbox","label":"Inbox"}""",
            """{"id":"other","component":"CupertinoSidebarItem","key":"other","label":"Other"}""",
            content,
        )

    private fun events(controller: SduiTestController) = controller.actions.map { it.name }

    private fun ComposeUiTest.assertOpen(controller: SduiTestController, want: Boolean) =
        assertEquals(JsonPrimitive(want), controller.value("/nav/open"))

    private fun ComposeUiTest.open(controller: SduiTestController) {
        controller.updateDataModel("/nav/open", JsonPrimitive(true))
        waitForIdle()
    }

    // --- T6: semantics of items ------------------------------------------------------------------

    private fun side(count: Int, value: String = BOUND_PAGE) =
        listOf(
            """{"id":"root","component":"CupertinoSidebar","value":$value,"content":${
                (1..count).joinToString(",", "[", "]") { "\"t$it\"" }
            }}"""
        ) +
            (1..count).map {
                """{"id":"t$it","component":"CupertinoSidebarItem","key":"k$it","label":"T$it"}"""
            }

    @Test
    fun everyItemIsATabWithItsLabelAndAClickActionAndTheSelectedOneIsExposed() = runComposeUiTest {
        val controller = controller()
        show(controller, side(3), """{"nav":{"page":"k2"}}""")
        for (label in listOf("T1", "T2", "T3")) {
            val node = onNodeWithText(label)
            node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            node.assertHasClickAction()
        }
        onNodeWithText("T1").assertIsNotSelected()
        onNodeWithText("T2").assertIsSelected()
        onNodeWithText("T3").assertIsNotSelected()
        tap(onNodeWithText("T3"))
        onNodeWithText("T1").assertIsNotSelected()
        onNodeWithText("T2").assertIsNotSelected()
        onNodeWithText("T3").assertIsSelected()
        onAllNodes(selectableGroup).assertCountEquals(1)
        controller.close()
    }

    @Test
    fun aValueMatchingNoKeySelectsNoneAndTwoItemsWithOneKeyAreBothSelected() = runComposeUiTest {
        val none = controller()
        show(none, side(2), """{"nav":{"page":"none"}}""")
        onNodeWithText("T1").assertIsNotSelected()
        onNodeWithText("T2").assertIsNotSelected()
        none.close()

        val twins = controller()
        show(
            twins,
            listOf(
                """{"id":"root","component":"CupertinoSidebar","value":$BOUND_PAGE,"content":["a","b","c"]}""",
                """{"id":"a","component":"CupertinoSidebarItem","key":"same","label":"A"}""",
                """{"id":"b","component":"CupertinoSidebarItem","key":"same","label":"B"}""",
                """{"id":"c","component":"CupertinoSidebarItem","key":"other","label":"C"}""",
            ),
            """{"nav":{"page":"same"}}""",
        )
        onNodeWithText("A").assertIsSelected()
        onNodeWithText("B").assertIsSelected()
        onNodeWithText("C").assertIsNotSelected()
        twins.close()
    }

    // --- T6: the closed and the open modal -------------------------------------------------------

    @Test
    fun aClosedModalHasNoItemsNoScrimAndNoPaneButItsContent() = runComposeUiTest {
        val controller = controller()
        show(controller, parts())
        onNodeWithText("Inbox").assertDoesNotExist()
        scrim().assertDoesNotExist()
        pane().assertDoesNotExist()
        onNodeWithText("Menu").assertExists()
        controller.close()
    }

    @Test
    fun anOpenModalNamesItsPaneAndScrimHidesItsContentAndRestoresItOnClosing() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(), OPEN)
        assertEquals(
            listOf("Sidebar"),
            listOf(pane().fetchSemanticsNode().config[SemanticsProperties.PaneTitle]),
        )
        pane().assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
        scrim().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        scrim().assertHasClickAction()
        onNodeWithText("Inbox").assertExists()
        onNodeWithText("Menu").assertDoesNotExist()

        controller.updateDataModel("/nav/open", JsonPrimitive(false))
        waitForIdle()
        onNodeWithText("Menu").assertExists()
        pane().assertDoesNotExist()
        controller.close()
    }

    @Test
    fun theLabelsAreNamedAndABlankAbsentOrUnreadableOneGivesTheDefault() = runComposeUiTest {
        val data = """{"nav":{"open":true,"page":"inbox"},"o":{"a":1},"z":null}"""
        val cases =
            listOf(
                Triple(""","label":"Mail","closeLabel":"Hide"""", "Mail", "Hide"),
                Triple("", "Sidebar", CLOSE),
                Triple(
                    ""","label":{"@path":"/none"},"closeLabel":{"@path":"/none"}""",
                    "Sidebar",
                    CLOSE,
                ),
                Triple(
                    ""","label":{"@path":"/o"},"closeLabel":{"@path":"/o"}""",
                    "Sidebar",
                    CLOSE,
                ),
                Triple(
                    ""","label":{"@path":"/z"},"closeLabel":{"@path":"/z"}""",
                    "Sidebar",
                    CLOSE,
                ),
                Triple(""","label":"   ","closeLabel":"  """", "Sidebar", CLOSE),
            )
        for ((extra, paneName, closeName) in cases) {
            val controller = controller()
            show(controller, parts(extra = extra), data)
            assertEquals(
                paneName,
                pane().fetchSemanticsNode().config[SemanticsProperties.PaneTitle],
                extra,
            )
            scrim(closeName).assertHasClickAction()
            controller.close()
        }
    }

    @Test
    fun theDismissActionAndTheScrimClickCloseAsAUserCloseDoes() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(), OPEN)
        runDismiss()
        assertOpen(controller, false)
        assertEquals(listOf("dismissed"), events(controller))
        assertEquals(JsonPrimitive(false), controller.actions.single().context["open"])
        pane().assertDoesNotExist()

        open(controller)
        runScrimClick()
        assertOpen(controller, false)
        assertEquals(listOf("dismissed", "dismissed"), events(controller))
        pane().assertDoesNotExist()
        controller.close()
    }

    @Test
    fun onALiteralModalTheDismissActionAndTheScrimClickOnlySendTheEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, parts("true"), OPEN)
        runDismiss()
        assertEquals(listOf("dismissed"), events(controller))
        runScrimClick()
        assertEquals(listOf("dismissed", "dismissed"), events(controller))
        pane().assertExists()
        assertEquals(320f, right())
        controller.close()
    }

    // --- T7: bound, local and literal ------------------------------------------------------------

    @Test
    fun aBoundModalOpensFromTheDataModelAndAScrimTapWritesFalseThenSendsOneEvent() =
        runComposeUiTest {
            val controller = controller()
            show(controller, parts())
            open(controller)
            same(320f, right(), "open")
            tapAt(380f, 150f)
            assertOpen(controller, false)
            assertEquals(listOf("dismissed"), events(controller))
            assertEquals(JsonPrimitive(false), controller.actions.single().context["open"])
            pane().assertDoesNotExist()
            controller.close()
        }

    @Test
    fun twoScrimTapsDuringTheCloseSendOneEvent() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, parts())
        open(controller)
        mainClock.advanceTimeBy(500)
        same(320f, right(), "open")
        tapAt(380f, 150f)
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        scrim().assertExists()
        tapAt(380f, 150f)
        mainClock.advanceTimeBy(500)
        assertEquals(listOf("dismissed"), events(controller))
        pane().assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aLocalModalStartsClosedOpensOnARightSwipeAndAScrimTapClosesItWithOneEvent() =
        runComposeUiTest {
            val controller = controller()
            show(controller, parts(open = null))
            pane().assertDoesNotExist()
            swipeAcross(20f, 380f)
            same(320f, right(), "open after the swipe")
            tapAt(380f, 150f)
            pane().assertDoesNotExist()
            assertEquals(listOf("dismissed"), events(controller))
            controller.close()
        }

    @Test
    fun aLiteralTrueStaysOpenAfterAScrimTapAndASwipeAndSendsOnlyTheTapsEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, parts("true"))
        same(320f, right(), "open")
        tapAt(380f, 150f)
        assertEquals(listOf("dismissed"), events(controller))
        same(320f, right(), "open after the tap")
        swipeAcross(380f, 50f)
        same(320f, right(), "open after the swipe")
        assertEquals(listOf("dismissed"), events(controller))
        controller.close()
    }

    @Test
    fun aLiteralFalseStaysClosedAfterASwipe() = runComposeUiTest {
        val controller = controller()
        show(controller, parts("false"))
        swipeAcross(20f, 380f)
        pane().assertDoesNotExist()
        assertEquals(emptyList(), events(controller))
        controller.close()
    }

    // --- T7: swipes ------------------------------------------------------------------------------

    @Test
    fun aLeftSwipePastHalfOnABoundModalWritesFalseAndSendsOneEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(), OPEN)
        swipeAcross(380f, 100f)
        assertOpen(controller, false)
        assertEquals(listOf("dismissed"), events(controller))
        pane().assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aRightSwipeOnABoundModalWritesTrueWithoutAnEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, parts())
        swipeAcross(20f, 380f)
        assertOpen(controller, true)
        same(320f, right(), "open")
        assertEquals(emptyList(), events(controller))
        controller.close()
    }

    @Test
    fun aSwipeUnderHalfSettlesBackWithNoWriteAndNoEvent() = runComposeUiTest {
        val closed = controller()
        show(closed, parts())
        swipeAcross(20f, 120f)
        pane().assertDoesNotExist()
        assertOpen(closed, false)
        assertEquals(emptyList(), events(closed))
        closed.close()

        val open = controller()
        show(open, parts(), OPEN)
        swipeAcross(380f, 300f)
        same(320f, right(), "open again")
        assertOpen(open, true)
        assertEquals(emptyList(), events(open))
        open.close()
    }

    @Test
    fun withGesturesOffNoSwipeMovesItAndAScrimTapStillCloses() = runComposeUiTest {
        val closed = controller()
        show(closed, parts(extra = ""","gesturesEnabled":false"""))
        swipeAcross(20f, 380f)
        pane().assertDoesNotExist()
        assertOpen(closed, false)
        closed.close()

        val open = controller()
        show(open, parts(extra = ""","gesturesEnabled":false"""), OPEN)
        swipeAcross(380f, 50f)
        same(320f, right(), "open after the swipe")
        assertOpen(open, true)
        tapAt(380f, 150f)
        pane().assertDoesNotExist()
        assertEquals(listOf("dismissed"), events(open))
        open.close()
    }

    @Test
    fun aSliderInTheContentKeepsItsDragAndTheModalStaysClosed() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            parts(
                content =
                    """{"id":"body","component":"CupertinoSlider","value":{"@path":"/vol"},"min":0,"max":100}"""
            ),
            """{"nav":{"open":false,"page":"inbox"},"vol":0}""",
        )
        swipeAcross(20f, 380f, y = 14f)
        assertTrue(
            (controller.value("/vol") as JsonPrimitive).content.toDouble() > 50.0,
            "the slider moved",
        )
        pane().assertDoesNotExist()
        assertOpen(controller, false)
        controller.close()
    }

    // --- T7: keys --------------------------------------------------------------------------------

    @Test
    fun anOpenPaneIsFocusedAndEscapeAndBackCloseItAsAUserCloseDoes() = runComposeUiTest {
        for (key in listOf(Key.Escape, Key.Back)) {
            val controller = controller()
            show(controller, parts(), OPEN)
            pane().assertIsFocused()
            press(key)
            assertOpen(controller, false)
            assertEquals(listOf("dismissed"), events(controller), "$key")
            pane().assertDoesNotExist()
            controller.close()
        }
    }

    @Test
    fun onALiteralModalNeitherKeyClosesSendsAnEventOrIsConsumed() = runComposeUiTest {
        val reached = mutableListOf<Key>()
        val controller = controller()
        show(
            controller,
            parts("true"),
            OPEN,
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
        same(320f, right(), "open")
        assertEquals(emptyList(), events(controller))
        assertTrue(Key.Escape in reached && Key.Back in reached, "reached $reached")
        controller.close()
    }

    // --- T7: input and focus ---------------------------------------------------------------------

    private fun stubs(
        controller: SduiTestController,
        taps: IntArray,
        focus: FocusRequester,
        focused: BooleanArray,
    ) {
        controller.stubById("body") {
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
    fun aTapOnTheContentRunsNothingWhileOpenAlsoDuringTheCloseAndRunsOnceAfter() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val taps = intArrayOf(0)
            val controller = controller()
            stubs(controller, taps, FocusRequester(), booleanArrayOf(false))
            show(controller, parts())
            tapAt(380f, 150f)
            assertEquals(1, taps[0], "tap on the closed modal")
            open(controller)
            mainClock.advanceTimeBy(500)
            taps[0] = 0
            tapAt(380f, 150f)
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            pane().assertExists()
            tapAt(380f, 150f)
            assertEquals(0, taps[0], "taps while open or closing")
            mainClock.advanceTimeBy(500)
            pane().assertDoesNotExist()
            tapAt(380f, 150f)
            assertEquals(1, taps[0], "tap after the close")
            controller.close()
        }

    @Test
    fun aTapOnThePanelsBlankAreaKeepsItOpenWithNoEventWhateverGesturesSay() = runComposeUiTest {
        for (extra in listOf("", ""","gesturesEnabled":false""")) {
            val controller = controller()
            show(controller, parts(extra = extra), OPEN)
            tapAt(150f, 250f)
            same(320f, right(), "open $extra")
            assertEquals(emptyList(), events(controller), extra)
            controller.close()
        }
    }

    @Test
    fun theContentTakesNoFocusWhileOpenAndEscapeStillClosesAfterTab() = runComposeUiTest {
        val focus = FocusRequester()
        val focused = booleanArrayOf(false)
        val controller = controller()
        stubs(controller, intArrayOf(0), focus, focused)
        show(controller, parts(), OPEN)
        runOnUiThread { focus.requestFocus() }
        waitForIdle()
        assertEquals(false, focused[0], "focus after requestFocus")
        // More presses than there are focusable elements (the pane, two items and the stub).
        repeat(6) { index ->
            press(Key.Tab)
            assertEquals(false, focused[0], "focus after Tab $index")
            scrim().assertIsNotFocused()
        }
        repeat(6) { index ->
            onNode(paneTitle).performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
            waitForIdle()
            assertEquals(false, focused[0], "focus after Shift+Tab $index")
            scrim().assertIsNotFocused()
        }
        press(Key.Escape)
        assertOpen(controller, false)
        assertEquals(listOf("dismissed"), events(controller))
        controller.close()
    }

    @Test
    fun thePaneTakesFocusWhenADataModelUpdateOrASwipeOpensIt() = runComposeUiTest {
        val update = controller()
        show(update, parts())
        open(update)
        pane().assertIsFocused()
        update.close()

        val swiped = controller()
        show(swiped, parts())
        swipeAcross(20f, 380f)
        pane().assertIsFocused()
        swiped.close()

        val local = controller()
        show(local, parts(open = null))
        swipeAcross(20f, 380f)
        pane().assertIsFocused()
        local.close()
    }

    @Test
    fun withGesturesOffTheKeysAndTheDismissActionStillCloseABoundModal() = runComposeUiTest {
        for (way in listOf("Escape", "Back", "dismiss")) {
            val controller = controller()
            show(controller, parts(extra = ""","gesturesEnabled":false"""), OPEN)
            when (way) {
                "Escape" -> press(Key.Escape)
                "Back" -> press(Key.Back)
                else -> runDismiss()
            }
            assertOpen(controller, false)
            assertEquals(listOf("dismissed"), events(controller), way)
            pane().assertDoesNotExist()
            controller.close()
        }
    }

    @Test
    fun aLocalModalOpenedByASwipeStillClosesByScrimDismissActionAndKeyOnceGesturesAreOff() =
        runComposeUiTest {
            for (way in listOf("scrim", "dismiss", "Escape", "Back")) {
                val controller = controller()
                show(
                    controller,
                    parts(open = null, extra = ""","gesturesEnabled":{"@path":"/g"}"""),
                    """{"nav":{"open":false,"page":"inbox"},"g":true}""",
                )
                swipeAcross(20f, 380f)
                same(320f, right(), "$way open")
                controller.updateDataModel("/g", JsonPrimitive(false))
                waitForIdle()
                when (way) {
                    "scrim" -> tapAt(380f, 150f)
                    "dismiss" -> runDismiss()
                    "Escape" -> press(Key.Escape)
                    else -> press(Key.Back)
                }
                pane().assertDoesNotExist()
                assertEquals(listOf("dismissed"), events(controller), way)
                controller.close()
            }
        }

    @Test
    fun aLocalModalWithGesturesOffCannotBeOpened() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(open = null, extra = ""","gesturesEnabled":false"""))
        swipeAcross(20f, 380f)
        pane().assertDoesNotExist()
        onNodeWithText("Menu").assertExists()
        controller.close()
    }

    @Test
    fun aSwipeThatLosesItsPermissionMidDragStillSettlesBack() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            parts(extra = ""","gesturesEnabled":{"@path":"/g"}"""),
            """{"nav":{"open":false,"page":"inbox"},"g":true}""",
        )
        onNodeWithTag("modal").performTouchInput {
            down(Offset(20f, 150f))
            moveTo(Offset(220f, 150f))
        }
        waitForIdle()
        pane().assertExists()
        controller.updateDataModel("/g", JsonPrimitive(false))
        waitForIdle()
        onNodeWithTag("modal").performTouchInput { up() }
        waitForIdle()
        pane().assertDoesNotExist()
        assertOpen(controller, false)
        assertEquals(emptyList(), events(controller))
        controller.close()
    }

    // --- T7: motion ------------------------------------------------------------------------------

    @Test
    fun theSidebarSlidesInOverTimeAndOutAgain() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, parts())
        controller.updateDataModel("/nav/open", JsonPrimitive(true))
        var elapsed = 0L
        pane().assertDoesNotExist()
        while (pane().isAbsent()) {
            mainClock.advanceTimeByFrame()
            elapsed += FRAME_MS
            assertTrue(elapsed <= 100, "the panel appears within a few frames")
        }
        val first = right()
        assertTrue(first > 0f && first < 320f, "first frame at $first")
        mainClock.advanceTimeBy(150 - elapsed)
        val middle = right()
        assertTrue(middle > first && middle < 320f, "after 150 ms at $middle")
        mainClock.advanceTimeBy(500)
        same(320f, right(), "settled open")

        controller.updateDataModel("/nav/open", JsonPrimitive(false))
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        val leaving = right()
        assertTrue(leaving > 0f && leaving <= 320f, "leaving at $leaving")
        mainClock.advanceTimeBy(150)
        val halfway = right()
        assertTrue(halfway > 0f && halfway < leaving, "closing after 150 ms at $halfway")
        mainClock.advanceTimeBy(500)
        pane().assertDoesNotExist()
        controller.close()
    }

    private fun SemanticsNodeInteraction.isAbsent(): Boolean = runCatching {
        fetchSemanticsNode()
    }
        .isFailure

    @Test
    fun aModalShownOpenIsAtItsFinalPositionOnTheFirstFrame() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, parts(), OPEN)
        mainClock.advanceTimeByFrame()
        same(320f, right(), "first frame")
        controller.close()
    }

    @Test
    fun underReducedMotionTheSidebarSnapsToItsPlaceWithinTwoFrames() = runComposeUiTest {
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
        host.apply(UpdateDataModel("s", "/nav/open", JsonPrimitive(true)))
        mainClock.advanceTimeByFrame()
        if (!pane().isAbsent()) same(320f, right(), "after one frame")
        mainClock.advanceTimeByFrame()
        same(320f, right(), "after two frames")
        host.coroutineScope.cancel()
    }

    // --- T7: edges -------------------------------------------------------------------------------

    @Test
    fun inA300DpModalThePanelLeavesA56DpStripThatCloses() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(), OPEN, width = 300.dp)
        same(244f, right(), "panel right")
        tapAt(280f, 150f)
        assertOpen(controller, false)
        assertEquals(listOf("dismissed"), events(controller))
        controller.close()
    }

    @Test
    fun inRightToLeftThePanelComesFromTheRightAndALeftSwipeOpensIt() = runComposeUiTest {
        val host: @Composable (@Composable () -> Unit) -> Unit = { content ->
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Box(Modifier.size(400.dp, 300.dp).testTag("modal")) { content() }
            }
        }
        val open = controller()
        show(open, parts(), OPEN, host = host)
        same(400f, right(), "panel right")
        same(80f, rect(pane()).left, "panel left")
        open.close()

        val local = controller()
        show(local, parts(open = null), host = host)
        pane().assertDoesNotExist()
        swipeAcross(380f, 20f)
        same(400f, right(), "opened by a left swipe")
        local.close()
    }

    private companion object {
        const val BOUND_OPEN = """{"@path":"/nav/open"}"""
        const val BOUND_PAGE = """{"@path":"/nav/page"}"""
        const val CLOSED = """{"nav":{"open":false,"page":"inbox"}}"""
        const val OPEN = """{"nav":{"open":true,"page":"inbox"}}"""
        const val CLOSE = "Close sidebar"
        const val FRAME_MS = 16L
    }
}
