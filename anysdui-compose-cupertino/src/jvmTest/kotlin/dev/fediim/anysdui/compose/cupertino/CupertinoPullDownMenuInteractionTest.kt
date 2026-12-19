package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.LocalColumnScope
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.LocalRowScope
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.MotionComponentSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEnterExit
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import java.io.File
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * #1477: the pull-down menu opens from its trigger or its data, an item runs its action and closes
 * it, every close route behaves per mode, the panel stays in the window, and only the item takes
 * `enabled`.
 *
 * [Invariant] The test density is 1, so a pixel is a dp; the menu sits in a 400 x 300 dp box. JVM
 * insets are zero (L10).
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoPullDownMenuInteractionTest {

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
        data: String = CLOSED,
        host:
            @androidx.compose.runtime.Composable
            (@androidx.compose.runtime.Composable () -> Unit) -> Unit =
            { content ->
                Box(Modifier.size(400.dp, 300.dp).testTag("host")) { content() }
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
        onNodeWithTag("host").performTouchInput { click(Offset(x, y)) }
        waitForIdle()
    }

    private fun ComposeUiTest.press(key: Key) {
        pane().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    /** The test window: the largest of the roots, which are the page and the popups. */
    private fun ComposeUiTest.windowSize(): IntSize {
        val roots = onAllNodes(isRoot()).fetchSemanticsNodes()
        return IntSize(roots.maxOf { it.size.width }, roots.maxOf { it.size.height })
    }

    private val paneTitle = SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)

    private fun ComposeUiTest.pane() = onNode(paneTitle)

    private fun ComposeUiTest.runDismiss() {
        val action =
            pane().fetchSemanticsNode().config.getOrNull(SemanticsActions.Dismiss)?.action
                ?: error("the pane has no dismiss action")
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

    private val dismissEvent =
        ""","onDismissRequest":{"event":{"name":"dismissed","context":{"open":{"@path":"/o/open"}}}}"""

    private val moreButton =
        """{"id":"btn","component":"CupertinoButton","label":"More","onClick":{"event":{"name":"more","context":{"open":{"@path":"/o/open"}}}}}"""

    private fun item(id: String, label: String, extra: String = "") =
        """{"id":"$id","component":"CupertinoPullDownMenuItem","label":"$label","onClick":{"event":{"name":"$id","context":{"open":{"@path":"/o/open"}}}}$extra}"""

    /** A menu with a Copy and a Delete item; [open] is the whole `open` property. */
    private fun parts(
        open: String? = BOUND_OPEN,
        extra: String = "",
        trigger: String = moreButton,
        copy: String = item("copy", "Copy"),
    ): List<String> =
        listOf(
            """{"id":"root","component":"CupertinoPullDownMenu","trigger":"btn","content":["copy","delete"]${
                open?.let { ""","open":$it""" }.orEmpty()
            }$dismissEvent$extra}""",
            trigger,
            copy,
            item("delete", "Delete"),
        )

    // --- T5: opening -----------------------------------------------------------------------------

    @Test
    fun aLocalMenuStartsClosedAndATriggerTapOpensItAndRunsTheTriggersOwnActionOnce() =
        runComposeUiTest {
            val controller = controller()
            show(controller, parts(open = null))
            onNodeWithText("Copy").assertDoesNotExist()
            tap(onNodeWithText("More"))
            onNodeWithText("Copy").assertExists()
            assertEquals(listOf("more"), events(controller))
            controller.close()
        }

    @Test
    fun aBoundMenuOpensFromTheDataAndATriggerTapWritesTrueBeforeTheTriggersEventReadsIt() =
        runComposeUiTest {
            val controller = controller()
            show(controller, parts())
            openByData(controller)
            onNodeWithText("Copy").assertExists()
            controller.updateDataModel("/o/open", JsonPrimitive(false))
            waitForIdle()
            onNodeWithText("Copy").assertDoesNotExist()
            tap(onNodeWithText("More"))
            onNodeWithText("Copy").assertExists()
            assertOpen(controller, true)
            assertEquals(listOf("more"), events(controller))
            assertEquals(JsonPrimitive(true), controller.actions.single().context["open"])
            controller.close()
        }

    @Test
    fun aLiteralFalseMenuShowsNothingOnATriggerTapButTheTriggersActionRuns() = runComposeUiTest {
        val controller = controller()
        show(controller, parts("false"))
        tap(onNodeWithText("More"))
        onNodeWithText("Copy").assertDoesNotExist()
        assertEquals(listOf("more"), events(controller))
        controller.close()
    }

    @Test
    fun aPressDraggedOffTheTriggerOpensNothing() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(open = null))
        onNodeWithText("More").performTouchInput {
            down(center)
            moveTo(Offset(center.x + 300f, center.y + 200f))
            up()
        }
        waitForIdle()
        onNodeWithText("Copy").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aDisabledButtonTriggerTakesNoActionAndStillOpensTheMenuAsTheAlertDoes() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            parts(
                open = null,
                trigger =
                    moreButton.replace(
                        """"label":"More",""",
                        """"label":"More","enabled":false,""",
                    ),
            ),
        )
        tap(onNodeWithText("More"))
        onNodeWithText("Copy").assertExists()
        assertEquals(emptyList(), events(controller))
        controller.close()
    }

    // --- T5: the item ----------------------------------------------------------------------------

    @Test
    fun anItemTapAndItsClickActionEachSendOneEventAndCloseTheMenuWithoutADismissEvent() =
        runComposeUiTest {
            for (way in listOf("tap", "action")) {
                val controller = controller()
                show(controller, parts(), OPEN)
                if (way == "tap") tap(onNodeWithText("Copy"))
                else runOnClick(onNodeWithText("Copy"))
                assertEquals(listOf("copy"), events(controller), way)
                assertEquals(JsonPrimitive(false), controller.actions.single().context["open"], way)
                assertOpen(controller, false)
                onNodeWithText("Copy").assertDoesNotExist()
                controller.close()
            }
        }

    @Test
    fun anItemOfALocalMenuClosesItAndOnALiteralTrueMenuItsActionRunsAndTheMenuStays() =
        runComposeUiTest {
            val local = controller()
            show(local, parts(open = null))
            tap(onNodeWithText("More"))
            tap(onNodeWithText("Copy"))
            assertEquals(listOf("more", "copy"), events(local))
            onNodeWithText("Copy").assertDoesNotExist()
            local.close()

            val literal = controller()
            show(literal, parts("true"))
            tap(onNodeWithText("Copy"))
            assertEquals(listOf("copy"), events(literal))
            onNodeWithText("Copy").assertExists()
            literal.close()
        }

    // --- T5: close routes ------------------------------------------------------------------------

    private fun ComposeUiTest.close(way: String) {
        when (way) {
            "outside" -> tapAt(380f, 280f)
            "dismiss" -> runDismiss()
            "escape" -> press(Key.Escape)
            else -> tap(onNodeWithText("More"))
        }
    }

    private val ways = listOf("outside", "dismiss", "escape", "trigger")

    @Test
    fun everyCloseRouteOnABoundMenuClosesItOnceWithOneEventHoldingFalse() = runComposeUiTest {
        for (way in ways) {
            val controller = controller()
            show(controller, parts(), OPEN)
            close(way)
            assertOpen(controller, false)
            onNodeWithText("Copy").assertDoesNotExist()
            val sent = events(controller).filter { it != "more" }
            assertEquals(listOf("dismissed"), sent, way)
            assertEquals(
                JsonPrimitive(false),
                controller.actions.last { it.name == "dismissed" }.context["open"],
                way,
            )
            controller.close()
        }
    }

    @Test
    fun everyCloseRouteOnALocalMenuClosesItWithOneDismissEvent() = runComposeUiTest {
        for (way in ways) {
            val controller = controller()
            show(controller, parts(open = null))
            tap(onNodeWithText("More"))
            onNodeWithText("Copy").assertExists()
            close(way)
            onNodeWithText("Copy").assertDoesNotExist()
            assertEquals(listOf("dismissed"), events(controller).filter { it != "more" }, way)
            controller.close()
        }
    }

    @Test
    fun aTriggerTapOnAnOpenMenuClosesItWithOneDismissEventAndDoesNotReopenIt() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(), OPEN)
        tap(onNodeWithText("More"))
        onNodeWithText("Copy").assertDoesNotExist()
        assertOpen(controller, false)
        waitForIdle()
        onNodeWithText("Copy").assertDoesNotExist()
        assertEquals(listOf("dismissed"), events(controller))
        controller.close()
    }

    @Test
    fun aClickActionOnAButtonTriggerRunsTheButtonsOwnActionOnceAndOpensNoMenu() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(open = null))
        runOnClick(onNodeWithText("More"))
        assertEquals(listOf("more"), events(controller))
        onNodeWithText("Copy").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aTriggerBoxOpensOnATapOnlyIfItWasArmedWhenThePressBegan() = runComposeUiTest {
        var armed = true
        var opened = 0
        setContent {
            TriggerBox(
                armed = { armed },
                onOpen = { opened++ },
                modifier = Modifier.testTag("trigger"),
                trigger = { Box(Modifier.size(40.dp)) },
            )
        }
        // Armed at the press, disarmed before the release: opens.
        onNodeWithTag("trigger").performTouchInput { down(center) }
        armed = false
        onNodeWithTag("trigger").performTouchInput { up() }
        assertEquals(1, opened, "armed at the press")
        // Disarmed at the press, armed before the release: does not open.
        onNodeWithTag("trigger").performTouchInput { down(center) }
        armed = true
        onNodeWithTag("trigger").performTouchInput { up() }
        assertEquals(1, opened, "disarmed at the press")
    }

    @Test
    fun onALiteralTrueMenuOutsideTapDismissAndEscapeSendOneEventEachAndItStays() =
        runComposeUiTest {
            for (way in listOf("outside", "dismiss", "escape")) {
                val controller = controller()
                show(controller, parts("true"))
                close(way)
                assertEquals(listOf("dismissed"), events(controller), way)
                onNodeWithText("Copy").assertExists()
                close(way)
                assertEquals(listOf("dismissed", "dismissed"), events(controller), way)
                controller.close()
            }
        }

    @Test
    fun anOutsideTapOnAnOpenMenuClosesItAndDoesNotReachTheClickablePageBehindIt() =
        runComposeUiTest {
            val taps = intArrayOf(0)
            val controller = controller()
            show(
                controller,
                parts(),
                OPEN,
                host = { content ->
                    Box(Modifier.size(400.dp, 300.dp).testTag("host")) {
                        Box(Modifier.fillMaxSize().clickable { taps[0]++ })
                        content()
                    }
                },
            )
            tapAt(380f, 280f)
            assertOpen(controller, false)
            assertEquals(0, taps[0], "the page behind the menu")
            tapAt(380f, 280f)
            assertEquals(1, taps[0], "the page once the menu is closed")
            controller.close()
        }

    // --- T5: focus -------------------------------------------------------------------------------

    @Test
    fun theOpenPaneTakesFocusAfterEveryWayOfOpening() = runComposeUiTest {
        val local = controller()
        show(local, parts(open = null))
        tap(onNodeWithText("More"))
        pane().assertIsFocused()
        local.close()

        val bound = controller()
        show(bound, parts())
        openByData(bound)
        pane().assertIsFocused()
        bound.close()

        val literal = controller()
        show(literal, parts("true"))
        pane().assertIsFocused()
        literal.close()
    }

    @Test
    fun tabAndShiftTabNeverMoveFocusToAFocusablePageStubBehindTheMenu() = runComposeUiTest {
        val focused = booleanArrayOf(false)
        val controller = controller()
        show(
            controller,
            parts("true"),
            host = { content ->
                Box(Modifier.size(400.dp, 300.dp).testTag("host")) {
                    Box(
                        Modifier.size(20.dp)
                            .onFocusChanged { if (it.isFocused) focused[0] = true }
                            .focusable()
                    )
                    content()
                }
            },
        )
        pane().assertIsFocused()
        // More presses than there are focusable elements (the pane and the stub).
        repeat(6) { index ->
            press(Key.Tab)
            assertEquals(false, focused[0], "focus after Tab $index")
        }
        repeat(6) { index ->
            pane().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
            waitForIdle()
            assertEquals(false, focused[0], "focus after Shift+Tab $index")
        }
        controller.close()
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

    @Test
    fun anOpenMenuInALeavingChildIsClosedWhileTheChildLeaves() = runComposeUiTest {
        val fade =
            MotionEnterExit(
                listOf(MotionPreset.Fade),
                MotionTransition(duration = "d300", easing = "linear"),
            )
        val theme =
            ThemeSpec(
                mode = ThemeMode.LIGHT,
                motion =
                    ThemeMotion(
                        durations = mapOf("d300" to MotionDurationToken(millis = 300)),
                        components =
                            mapOf(
                                "CupertinoPullDownMenu" to
                                    MotionComponentSpec(enter = fade, exit = fade)
                            ),
                    ),
            )
        val host =
            SurfaceHost(
                validator = unvalidatingValidator(),
                validationMode = ValidationMode.LENIENT,
            )
        val renderer =
            object : CatalogRenderer by ComposeCupertinoRenderer {
                override fun isReady(node: ComponentNode, scope: RenderScope): Boolean =
                    node.id == "root" || ComposeCupertinoRenderer.isReady(node, scope)

                @Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {
                    if (node.id == "root") {
                        Column {
                            CompositionLocalProvider(
                                LocalColumnScope provides this,
                                LocalRowScope provides null,
                            ) {
                                LocalRenderScope.current!!.RenderChildren(node, "content")
                            }
                        }
                    } else {
                        ComposeCupertinoRenderer.Render(node, scope)
                    }
                }
            }
        fun list(vararg ids: String) =
            """{"id":"root","component":"CupertinoSidebar","value":"x","content":[${ids.joinToString(",") { "\"$it\"" }}]}"""
        val menu = parts("true").first().replace("\"id\":\"root\"", "\"id\":\"menu\"")
        mainClock.autoAdvance = false
        host.apply(
            CreateSurface(
                "test",
                ComposeCupertinoRenderer.catalogId,
                components =
                    listOf(
                            list("menu", "keep"),
                            menu,
                            moreButton,
                            item("copy", "Copy"),
                            item("delete", "Delete"),
                            keep,
                        )
                        .map(::json),
            )
        )
        host.getSurface("test")!!.updateTheme(theme)
        setContent {
            Box(Modifier.size(400.dp, 300.dp).testTag("host")) {
                SduiSurface(host = host, surfaceId = "test", renderer = renderer)
            }
        }
        mainClock.advanceTimeBy(48)
        onNodeWithText("Copy").assertExists()
        host.apply(UpdateComponents("test", listOf(json(list("keep")))))
        mainClock.advanceTimeBy(16)
        mainClock.advanceTimeBy(100)
        onNodeWithText("Copy").assertDoesNotExist()
        host.coroutineScope.cancel()
    }

    private val keep = """{"id":"keep","component":"CupertinoActivityIndicator"}"""

    // --- T5: position ----------------------------------------------------------------------------

    private fun at(
        anchor: IntRect,
        window: IntSize,
        panel: IntSize,
        dir: LayoutDirection = LayoutDirection.Ltr,
    ) = pullDownMenuPosition(anchor, window, dir, panel, marginPx = 8, gapPx = 4)

    private val window = IntSize(400, 300)
    private val panel = IntSize(250, 100)

    @Test
    fun theMenuSitsBelowItsTriggerAlignedToItsStartEdge() {
        assertEquals(IntOffset(40, 54), at(IntRect(40, 10, 100, 50), window, panel))
    }

    @Test
    fun theMenuFlipsAboveItsTriggerAtTheWindowsBottom() {
        assertEquals(IntOffset(40, 146), at(IntRect(40, 250, 100, 290), window, panel))
    }

    @Test
    fun whenNeitherSideFitsTheMenuSitsAtTheTopMargin() {
        assertEquals(IntOffset(40, 8), at(IntRect(40, 40, 100, 80), IntSize(400, 120), panel))
    }

    @Test
    fun aTriggerAtEitherEdgeKeepsTheMenu8DpInsideTheWindow() {
        assertEquals(IntOffset(142, 54), at(IntRect(380, 10, 400, 50), window, panel))
        assertEquals(IntOffset(8, 54), at(IntRect(0, 10, 20, 50), window, panel))
    }

    @Test
    fun inRightToLeftTheMenuAlignsToTheTriggersRightEdgeAndStaysInsideTheWindow() {
        assertEquals(
            IntOffset(8, 54),
            at(IntRect(40, 10, 100, 50), window, panel, LayoutDirection.Rtl),
        )
        assertEquals(
            IntOffset(142, 54),
            at(IntRect(300, 10, 392, 50), window, panel, LayoutDirection.Rtl),
        )
        assertEquals(
            IntOffset(100, 54),
            at(IntRect(100, 10, 350, 50), window, panel, LayoutDirection.Rtl),
        )
    }

    @Test
    fun aPanelWiderThanTheWindowIsPlacedAtZeroAndNeverThrows() {
        assertEquals(IntOffset(0, 54), at(IntRect(40, 10, 100, 50), IntSize(200, 300), panel))
        assertEquals(IntOffset(0, 8), at(IntRect(0, 0, 0, 0), IntSize(0, 0), panel))
    }

    @Test
    fun anOpenMenuAtTheWindowsBottomRightIsPlacedWhereThePositionFunctionSaysInsideTheWindow() =
        runComposeUiTest {
            val controller = controller()
            show(
                controller,
                parts(),
                OPEN,
                host = { content ->
                    Box(
                        Modifier.fillMaxSize().testTag("host"),
                        contentAlignment = Alignment.BottomEnd,
                    ) {
                        content()
                    }
                },
            )
            val size = windowSize()
            val trigger = onNodeWithText("More").fetchSemanticsNode().boundsInWindow
            val panel = pane().fetchSemanticsNode().boundsInWindow
            val want =
                pullDownMenuPosition(
                    IntRect(
                        trigger.left.roundToInt(),
                        trigger.top.roundToInt(),
                        trigger.right.roundToInt(),
                        trigger.bottom.roundToInt(),
                    ),
                    size,
                    LayoutDirection.Ltr,
                    IntSize(panel.width.roundToInt(), panel.height.roundToInt()),
                    marginPx = 8,
                    gapPx = 4,
                )
            assertEquals(want.x.toFloat(), panel.left, "left")
            assertEquals(want.y.toFloat(), panel.top, "top")
            assertEquals(size.width - 8f, panel.right, "kept 8 dp inside on the right")
            assertTrue(panel.bottom <= trigger.top, "flipped above the trigger: $panel $trigger")
            controller.close()
        }

    // --- T5: a tall menu -------------------------------------------------------------------------

    @Test
    fun aMenuOf40ItemsFitsTheWindowAndScrollsToItsLastItemInsideThePanel() = runComposeUiTest {
        val controller = controller()
        val ids = (1..40).map { "i$it" }
        show(
            controller,
            listOf(
                """{"id":"root","component":"CupertinoPullDownMenu","open":true,"trigger":"btn","content":[${ids.joinToString(",") { "\"$it\"" }}]}""",
                moreButton,
            ) + ids.map { item(it, "Item ${it.drop(1)}") },
        )
        val window = windowSize()
        // boundsInWindow is clipped to the window, so the unclipped position and size are read.
        val paneNode = pane().fetchSemanticsNode()
        val panelTop = paneNode.positionInWindow.y
        val panelBottom = panelTop + paneNode.size.height
        assertEquals(0f, panelTop, "a window-tall panel is moved to the window's top edge")
        assertTrue(panelBottom <= window.height, "panel bottom $panelBottom in $window")
        onNodeWithText("Item 1", substring = false).assertIsDisplayed()
        onNodeWithText("Item 40", substring = false).assertIsNotDisplayed()
        pane().performTouchInput { swipeUp() }
        waitForIdle()
        onNodeWithText("Item 40", substring = false).assertIsDisplayed()
        val node = onNodeWithText("Item 40", substring = false).fetchSemanticsNode()
        val top = node.positionInWindow.y
        val bottom = top + node.size.height
        assertTrue(
            bottom <= panelBottom && top >= panelTop,
            "last $top..$bottom in $panelTop..$panelBottom",
        )
        controller.close()
    }

    // --- T6: semantics ---------------------------------------------------------------------------

    @Test
    fun aButtonTriggerKeepsItsRoleAndTextAndAPlainStubTriggerGetsTheButtonRoleAndAnOpeningClick() =
        runComposeUiTest {
            val button = controller()
            show(button, parts(open = null))
            onNodeWithText("More")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assertTextEquals("More")
            button.close()

            val plain = controller()
            plain.stubById("btn") { Box(Modifier.size(40.dp).testTag("plain")) }
            show(plain, parts(open = null))
            val trigger =
                onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            trigger.assertHasClickAction()
            runOnClick(trigger)
            onNodeWithText("Copy").assertExists()
            plain.close()
        }

    @Test
    fun theOpenPaneIsNamedWithADismissActionAndTheLabelOrItsDefault() = runComposeUiTest {
        val cases =
            listOf(
                ""","label":"Actions"""" to "Actions",
                "" to "Menu",
                ""","label":{"@path":"/none"}""" to "Menu",
                ""","label":{"@path":"/obj"}""" to "Menu",
                ""","label":{"@path":"/z"}""" to "Menu",
                ""","label":"  """" to "Menu",
            )
        for ((extra, name) in cases) {
            val controller = controller()
            show(controller, parts(extra = extra), """{"o":{"open":true},"obj":{"a":1},"z":null}""")
            assertEquals(
                name,
                pane().fetchSemanticsNode().config[SemanticsProperties.PaneTitle],
                extra,
            )
            pane().assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            controller.close()
        }
    }

    @Test
    fun anItemIsAButtonWithItsTextAndAClickActionAndAClosedMenuHasNoItems() = runComposeUiTest {
        val controller = controller()
        show(controller, parts())
        onNodeWithText("Copy").assertDoesNotExist()
        onNodeWithText("Delete").assertDoesNotExist()
        openByData(controller)
        onNodeWithText("Copy")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertHasClickAction()
            .assertTextEquals("Copy")
        controller.close()
    }

    @Test
    fun anItemLabelBoundToJsonNullIsDrawnAsTheWordNull() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            parts(
                copy = item("copy", "x").replace(""""label":"x"""", """"label":{"@path":"/z"}""")
            ),
            """{"o":{"open":true},"z":null}""",
        )
        onNodeWithText("null").assertExists()
        controller.close()
    }

    // --- T8: enabled -----------------------------------------------------------------------------

    private val disabledCopy = item("copy", "Copy", ""","enabled":false""")

    @Test
    fun aDisabledItemTakesNoTapAndNoClickActionAndItsSiblingStillWorks() = runComposeUiTest {
        val controller = controller()
        show(controller, parts(copy = disabledCopy), OPEN)
        onNodeWithText("Copy").assertIsNotEnabled()
        tap(onNodeWithText("Copy"))
        runOnClick(onNodeWithText("Copy"))
        assertEquals(emptyList(), events(controller))
        assertOpen(controller, true)
        onNodeWithText("Copy").assertExists()
        tap(onNodeWithText("Delete"))
        assertEquals(listOf("delete"), events(controller))
        controller.close()
    }

    @Test
    fun aBoundEnabledFalseThenTrueAllowsTheNextTapWithoutRecreation() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            parts(copy = item("copy", "Copy", ""","enabled":{"@path":"/on"}""")),
            """{"o":{"open":true},"on":false}""",
        )
        tap(onNodeWithText("Copy"))
        assertEquals(emptyList(), events(controller))
        controller.updateDataModel("/on", JsonPrimitive(true))
        waitForIdle()
        tap(onNodeWithText("Copy"))
        assertEquals(listOf("copy"), events(controller))
        controller.close()
    }

    /** The darkest channel value among the pixels of the item "Copy" drawn at 3x in light mode. */
    private fun ComposeUiTest.darkestLabelChannel(copy: String): Int {
        val controller = controller()
        controller.createSurface(parts(copy = copy).map(::json), json(OPEN))
        controller.host.getSurface(controller.surfaceId)!!.updateMode(ThemeMode.LIGHT)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(3f)) {
                Box(Modifier.size(400.dp, 300.dp)) { SduiTestSurface(controller) }
            }
        }
        waitForIdle()
        val image = onNodeWithText("Copy", useUnmergedTree = true).captureToImage().toPixelMap()
        var darkest = 255
        for (y in 0 until image.height) for (x in 0 until image.width) {
            darkest = minOf(darkest, (image[x, y].red * 255f).roundToInt())
        }
        controller.close()
        return darkest
    }

    @Test
    fun aDisabledItemsLabelIsHalfwayBetweenItsFullColourAndTheMenuBackground() = runComposeUiTest {
        // Light: the label is black on the 0xF2 bar surface, so half opacity gives 0x79 = 121.
        val enabled = darkestLabelChannel(item("copy", "Copy"))
        assertTrue(enabled <= 8, "an enabled label is the full colour: $enabled")
        val disabled = darkestLabelChannel(disabledCopy)
        val bar = 0xF2
        assertTrue(
            disabled in (bar * 0.4).roundToInt()..(bar * 0.6).roundToInt() + 1,
            "disabled label is $disabled",
        )
    }

    @Test
    fun theCatalogGivesOnlyTheItemEnabledAndDisabledSupport() {
        val components =
            json(
                    listOf(
                            File("../contract/catalogs/compose-cupertino-catalog.json"),
                            File("contract/catalogs/compose-cupertino-catalog.json"),
                        )
                        .first { it.exists() }
                        .readText()
                )["components"]!!
                .jsonObject
        fun component(name: String) = components[name]!!.jsonObject
        fun properties(name: String) =
            component(name)["allOf"]!!.jsonArray[1].jsonObject["properties"]!!.jsonObject
        fun states(name: String) =
            component(name)["x-stateSupport"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue("enabled" in properties("CupertinoPullDownMenuItem"))
        assertTrue("disabled" in states("CupertinoPullDownMenuItem"))
        for (name in listOf("CupertinoPullDownMenu", "CupertinoSheet")) {
            assertTrue("enabled" !in properties(name), "$name enabled")
            assertTrue("disabled" !in states(name), "$name disabled")
        }
        assertTrue("enabled" !in properties("CupertinoListRow"), "row enabled")
        assertEquals(null, component("CupertinoListRow")["x-stateSupport"])
    }

    private companion object {
        const val BOUND_OPEN = """{"@path":"/o/open"}"""
        const val CLOSED = """{"o":{"open":false}}"""
        const val OPEN = """{"o":{"open":true}}"""
    }
}
