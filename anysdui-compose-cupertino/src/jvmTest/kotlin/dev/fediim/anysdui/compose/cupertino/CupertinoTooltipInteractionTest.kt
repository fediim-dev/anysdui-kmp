package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * #1478: a tooltip shows for its child by long press, hover and focus, hides on its timer unless it
 * has an action, and a long press does not run the child's action; the box and tooltip expose roles
 * and labels; a tooltip in a leaving child is closed.
 *
 * [Invariant] The test density is 1, so a pixel is a dp. Every timer runs on `mainClock`, never on
 * a sleep, and every timing counts from the show, which these tests cause with the box's semantics
 * action, because a long press releases a little after it shows.
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoTooltipInteractionTest {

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

    /** Where the page stub, a counting button beside the surface, sits. */
    private class Page(val taps: IntArray = intArrayOf(0))

    private fun ComposeUiTest.show(
        controller: SduiTestController,
        components: List<String>,
        renderErrors: MutableList<String>? = null,
        page: Page? = null,
        focus: FocusRequester? = null,
        data: String? = null,
    ) {
        controller.createSurface(components.map(::json), data?.let(::json))
        setContent {
            Box(Modifier.size(400.dp, 300.dp).testTag("host")) {
                if (focus != null) {
                    Box(Modifier.offset(300.dp, 0.dp).size(20.dp).focusRequester(focus).focusable())
                }
                if (page != null) {
                    Box(
                        Modifier.offset(300.dp, 200.dp).size(50.dp).testTag("page").clickable {
                            page.taps[0]++
                        }
                    )
                }
                Box(Modifier.offset(0.dp, 100.dp)) {
                    if (renderErrors == null) SduiTestSurface(controller)
                    else
                        SduiTestSurface(controller) { _, error ->
                            renderErrors += error.message.orEmpty()
                        }
                }
            }
        }
        waitForIdle()
    }

    private val btn =
        """{"id":"btn","component":"CupertinoButton","label":"Save","onClick":{"event":{"name":"save"}}}"""
    private val note = """{"id":"btn","component":"CupertinoBadge","text":"Note"}"""
    private val plain = """{"id":"tip","component":"CupertinoTooltip","text":"Save the file"}"""
    private val titled =
        """{"id":"tip","component":"CupertinoTooltip","title":"Sync","text":"Keeps files the same."}"""
    private val rich =
        """{"id":"tip","component":"CupertinoTooltip","title":"Sync","text":"Keeps files the same.","action":"act"}"""

    private fun act(extra: String = "") =
        """{"id":"act","component":"CupertinoButton","label":"Learn more","onClick":{"event":{"name":"learn"}}$extra}"""

    private fun box(tip: String, child: String = btn, extra: String = ""): List<String> =
        listOf(
            """{"id":"root","component":"CupertinoTooltipBox"$extra,"tooltip":"tip","content":"btn"}""",
            tip,
            child,
            act(),
        )

    private fun boxNode(label: String = "Show tooltip") = hasContentDescription(label)

    private fun ComposeUiTest.openBySemantics(label: String = "Show tooltip") {
        onNode(boxNode(label)).performSemanticsAction(SemanticsActions.OnLongClick)
        repeat(2) { mainClock.advanceTimeByFrame() }
    }

    private fun events(controller: SduiTestController) = controller.actions.map { it.name }

    // --- long press
    // -------------------------------------------------------------------------------

    @Test
    fun aLongPressShowsTheTooltipAndDoesNotRunTheChildsAction() = runComposeUiTest {
        val controller = controller()
        show(controller, box(plain))
        onNodeWithText("Save the file").assertDoesNotExist()
        onNodeWithText("Save").performTouchInput { longClick() }
        waitForIdle()
        onNodeWithText("Save the file").assertExists()
        assertEquals(emptyList(), events(controller), "the long press ran the child's action")
        assertEquals(emptyList(), controller.errors)
        controller.close()
    }

    @Test
    fun aTapRunsTheChildsActionOnceAndShowsNoTooltip() = runComposeUiTest {
        val controller = controller()
        show(controller, box(plain))
        onNodeWithText("Save").performTouchInput { click() }
        waitForIdle()
        assertEquals(listOf("save"), events(controller))
        onNodeWithText("Save the file").assertDoesNotExist()
        controller.close()
    }

    // --- timers
    // -------------------------------------------------------------------------------------

    @Test
    fun aTooltipWithoutAnActionHidesAfterAboutOneAndAHalfSeconds() = runComposeUiTest {
        mainClock.autoAdvance = false
        for (tip in listOf(plain, titled)) {
            val controller = controller()
            show(controller, box(tip))
            openBySemantics()
            val text = if (tip === plain) "Save the file" else "Keeps files the same."
            onNodeWithText(text).assertExists()
            mainClock.advanceTimeBy(1_368)
            onNodeWithText(text).assertExists()
            mainClock.advanceTimeBy(200)
            onNodeWithText(text).assertDoesNotExist()
            controller.close()
        }
    }

    @Test
    fun aTooltipWithAnActionStaysAndAPlainOneShowsNoNullText() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, box(rich))
        openBySemantics()
        mainClock.advanceTimeBy(30_000)
        onNodeWithText("Keeps files the same.").assertExists()
        onNodeWithText("Learn more").assertExists()
        controller.close()

        val plainController = controller()
        show(plainController, box(plain))
        openBySemantics()
        onNodeWithText("Save the file").assertExists()
        onNodeWithText("null").assertDoesNotExist()
        plainController.close()
    }

    private fun live() =
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    @Test
    fun anOpenTooltipWithABadTooltipChildDrawsThePlaceholderOrFallbackAndTheTimerStillApplies() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val placeholder = hasText("Error component id=missing", substring = true)
            val missing = controller()
            show(
                missing,
                listOf(
                    """{"id":"root","component":"CupertinoTooltipBox","tooltip":"missing","content":"btn"}""",
                    btn,
                ),
            )
            onNode(placeholder).assertDoesNotExist()
            openBySemantics()
            onNode(placeholder).assertExists()
            assertEquals(emptyList(), missing.errors)
            missing.close()

            val kept = controller()
            show(
                kept,
                listOf(
                    """{"id":"root","component":"CupertinoTooltipBox","tooltip":"tip","content":"btn"}""",
                    """{"id":"tip","component":"CupertinoTooltip","text":"Still here","action":"missing"}""",
                    btn,
                ),
            )
            openBySemantics()
            mainClock.advanceTimeBy(30_000)
            onNodeWithText("Still here").assertExists()
            onNode(placeholder).assertExists()
            assertEquals(emptyList(), kept.errors)
            kept.close()

            val number = controller()
            show(
                number,
                listOf(
                    """{"id":"root","component":"CupertinoTooltipBox","tooltip":"tip","content":"btn"}""",
                    """{"id":"tip","component":"CupertinoTooltip","text":"Gone","action":5}""",
                    btn,
                ),
            )
            assertEquals(1, number.errors.size, "the schema fault is emitted once")
            openBySemantics()
            onNode(live()).assertExists()
            onNodeWithText("Gone").assertDoesNotExist()
            mainClock.advanceTimeBy(1_700)
            onNode(live()).assertDoesNotExist()
            number.close()
        }

    // --- hover and focus
    // --------------------------------------------------------------------------

    @Test
    fun mouseHoverShowsAPlainTooltipAndExitHidesItButAPersistentOneStays() = runComposeUiTest {
        val controller = controller()
        show(controller, box(plain))
        onNodeWithTag("host").performMouseInput { moveTo(Offset(10f, 110f)) }
        waitForIdle()
        onNodeWithText("Save the file").assertExists()
        onNodeWithTag("host").performMouseInput { moveTo(Offset(380f, 20f)) }
        waitForIdle()
        onNodeWithText("Save the file").assertDoesNotExist()
        controller.close()

        val persistent = controller()
        show(persistent, box(rich))
        onNodeWithTag("host").performMouseInput { moveTo(Offset(10f, 110f)) }
        waitForIdle()
        onNodeWithText("Keeps files the same.").assertExists()
        onNodeWithTag("host").performMouseInput { moveTo(Offset(380f, 20f)) }
        waitForIdle()
        onNodeWithText("Keeps files the same.").assertExists()
        persistent.close()
    }

    @Test
    fun keyboardFocusShowsAPlainTooltipAndLosingItHidesItButNeverShowsAPersistentOne() =
        runComposeUiTest {
            val stub = FocusRequester()
            val controller = controller()
            show(controller, box(plain), focus = stub)
            runOnUiThread { stub.requestFocus() }
            waitForIdle()
            onNodeWithText("Save the file").assertDoesNotExist()
            onNodeWithTag("host").performKeyInput { pressKey(Key.Tab) }
            waitForIdle()
            onNodeWithText("Save the file").assertExists()
            onNodeWithTag("host").performKeyInput { pressKey(Key.Tab) }
            waitForIdle()
            onNodeWithText("Save the file").assertDoesNotExist()
            controller.close()

            val persistentStub = FocusRequester()
            val persistent = controller()
            show(persistent, box(rich), focus = persistentStub)
            runOnUiThread { persistentStub.requestFocus() }
            waitForIdle()
            onNodeWithTag("host").performKeyInput { pressKey(Key.Tab) }
            waitForIdle()
            onNodeWithText("Keeps files the same.").assertDoesNotExist()
            persistent.close()
        }

    // --- rich ------------------------------------------------------------------------------------

    @Test
    fun aRichTooltipDrawsTheTitleAboveTheTextAndItsActionRunsOnEveryTapWhileItStays() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val controller = controller()
            show(controller, box(rich))
            openBySemantics()
            val title = onNodeWithText("Sync").fetchSemanticsNode().boundsInRoot
            val text = onNodeWithText("Keeps files the same.").fetchSemanticsNode().boundsInRoot
            assertTrue(title.bottom <= text.top, "title $title is not above text $text")
            repeat(2) { index ->
                onNodeWithText("Learn more").performTouchInput { click() }
                mainClock.advanceTimeByFrame()
                assertEquals(index + 1, events(controller).count { it == "learn" })
                onNodeWithText("Keeps files the same.").assertExists()
            }
            controller.close()
        }

    @Test
    fun aTapOutsideClosesAPersistentTooltipWithoutReachingThePageButAPlainOneLetsItThrough() =
        runComposeUiTest {
            val page = Page()
            val controller = controller()
            show(controller, box(rich), page = page)
            openBySemantics()
            onNodeWithText("Keeps files the same.").assertExists()
            onNodeWithTag("page").performTouchInput { click() }
            waitForIdle()
            onNodeWithText("Keeps files the same.").assertDoesNotExist()
            assertEquals(0, page.taps[0], "the persistent tooltip's outside tap reached the page")
            controller.close()

            val plainPage = Page()
            val plainController = controller()
            show(plainController, box(plain), page = plainPage)
            openBySemantics()
            onNodeWithText("Save the file").assertExists()
            onNodeWithTag("page").performTouchInput { click() }
            waitForIdle()
            assertEquals(1, plainPage.taps[0], "a plain tooltip lets the tap through")
            plainController.close()
        }

    @Test
    fun aDisabledActionInsideATooltipTakesNoInputAndTheTooltipStays() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"CupertinoTooltipBox","tooltip":"tip","content":"btn"}""",
                rich,
                btn,
                act(""","enabled":false"""),
            ),
        )
        openBySemantics()
        onNodeWithText("Learn more").assertIsNotEnabled()
        onNodeWithText("Learn more").performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        assertEquals(emptyList(), events(controller))
        onNodeWithText("Keeps files the same.").assertExists()
        controller.close()
    }

    // --- semantics
    // ---------------------------------------------------------------------------------

    @Test
    fun aRealLongClickOpensAPersistentTooltipAndItStaysOpenAfterTheFingerLifts() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val controller = controller()
            show(controller, box(rich))
            onNodeWithText("Save").performTouchInput { longClick() }
            repeat(2) { mainClock.advanceTimeByFrame() }
            onNodeWithText("Keeps files the same.").assertExists()
            mainClock.advanceTimeBy(30_000)
            onNodeWithText("Keeps files the same.").assertExists()
            assertEquals(emptyList(), events(controller))
            controller.close()
        }

    @Test
    fun aNumberTitleReadsAsItsText() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(
            controller,
            box(rich.replace("\"title\":\"Sync\"", "\"title\":{\"@path\":\"/n\"}")),
            data = """{"n":5}""",
        )
        openBySemantics()
        onNodeWithText("5").assertExists()
        controller.close()
    }

    @Test
    fun theTooltipIsAtMostTwoHundredEightyDpWide() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(
            controller,
            box(rich.replace("Keeps files the same.", "w".repeat(300))),
        )
        openBySemantics()
        assertEquals(280, onNode(live()).fetchSemanticsNode().size.width)
        controller.close()
    }

    @Test
    fun theBoxIsALabelledButtonWithALongClickThatShowsTheTooltip() = runComposeUiTest {
        val controller = controller()
        show(controller, box(plain, extra = ""","label":"About saving""""))
        val node = onNode(boxNode("About saving")).fetchSemanticsNode()
        assertEquals(Role.Button, node.config.getOrNull(SemanticsProperties.Role))
        assertEquals(
            "About saving",
            node.config.getOrNull(SemanticsActions.OnLongClick)?.label,
            "the long click is labelled by the label",
        )
        onNodeWithText("Save the file").assertDoesNotExist()
        onNode(boxNode("About saving")).performSemanticsAction(SemanticsActions.OnLongClick)
        waitForIdle()
        onNodeWithText("Save the file").assertExists()
        controller.close()

        val defaulted = controller()
        show(defaulted, box(plain, extra = ""","label":"  """"))
        assertEquals(
            "Show tooltip",
            onNode(boxNode())
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsActions.OnLongClick)
                ?.label,
        )
        defaulted.close()
    }

    @Test
    fun aClickableChildStaysItsOwnNodeAndATextChildIsOnTheBoxsNode() = runComposeUiTest {
        val controller = controller()
        show(controller, box(plain))
        val child = onNodeWithText("Save").fetchSemanticsNode()
        assertEquals(Role.Button, child.config.getOrNull(SemanticsProperties.Role))
        assertTrue(child.config.contains(SemanticsActions.OnClick), "the child lost its click")
        assertNull(
            child.config.getOrNull(SemanticsActions.OnLongClick),
            "the child gained a long click",
        )
        controller.close()

        val text = controller()
        show(text, box(plain, child = note))
        val boxText =
            onNode(boxNode()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)
        assertEquals(listOf("Note"), boxText?.map { it.text })
        text.close()
    }

    @Test
    fun theShownTooltipIsAPoliteLiveRegionAndItsDismissActionClosesIt() = runComposeUiTest {
        val controller = controller()
        show(controller, box(rich))
        openBySemantics()
        val live = onNode(live())
        live.assertExists()
        live.performSemanticsAction(SemanticsActions.Dismiss)
        waitForIdle()
        onNodeWithText("Keeps files the same.").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aClosedTooltipHasNoNodes() = runComposeUiTest {
        val controller = controller()
        show(controller, box(rich))
        onNodeWithText("Sync").assertDoesNotExist()
        onNodeWithText("Keeps files the same.").assertDoesNotExist()
        onNodeWithText("Learn more").assertDoesNotExist()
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

    private fun catalogText(): String =
        listOf(
                File("../contract/catalogs/compose-cupertino-catalog.json"),
                File("contract/catalogs/compose-cupertino-catalog.json"),
            )
            .first { it.exists() }
            .readText()

    @Test
    fun aTooltipOutsideABoxDrawsAnErrorNamingTheBox() = runComposeUiTest {
        val components =
            listOf(json("""{"id":"root","component":"CupertinoTooltip","text":"Alone"}"""))
        val validator = CatalogValidator.fromJsonString(catalogText())
        val strict = validator.validateTree(components, "test", ValidationMode.STRICT)
        assertFalse(strict.isValid)
        assertEquals(emptyList(), strict.validComponents)
        val parentError = strict.errors.single()
        assertEquals(A2uiError.UNALLOWED_PARENT, parentError.code)
        assertEquals("/components/0", parentError.path)

        val host =
            SurfaceHost(
                validator = unvalidatingValidator(),
                validationMode = ValidationMode.LENIENT,
            )
        val errors = mutableListOf<String>()
        host.apply(
            CreateSurface(
                "test",
                ComposeCupertinoRenderer.catalogId,
                components = components,
            )
        )
        setContent {
            Box(Modifier.size(400.dp, 300.dp).testTag("host")) {
                Box(Modifier.offset(0.dp, 100.dp)) {
                    SduiSurface(
                        host = host,
                        surfaceId = "test",
                        renderer = ComposeCupertinoRenderer,
                        errorComponent = { _, error -> errors += error.message.orEmpty() },
                    )
                }
            }
        }
        waitForIdle()
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertTrue(
            errors
                .single()
                .contains("CupertinoTooltip must be the tooltip of a CupertinoTooltipBox"),
            errors.toString(),
        )
        host.coroutineScope.cancel()
    }

    // --- position (pure)
    // ---------------------------------------------------------------------------

    private val window = IntSize(400, 300)
    private val panel = IntSize(100, 40)

    private fun place(
        anchor: IntRect,
        window: IntSize = this.window,
        panel: IntSize = this.panel,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) = tooltipPosition(anchor, window, direction, panel, marginPx = 8, gapPx = 4)

    @Test
    fun theTooltipPositionGoesAboveThenBelowThenToTheTopMargin() {
        // Above: 4 px over an anchor at y 100.
        assertEquals(IntOffset(50, 56), place(IntRect(50, 100, 90, 120)))
        // No room above, so below with the gap.
        assertEquals(IntOffset(50, 34), place(IntRect(50, 10, 90, 30)))
        // Neither fits: the top margin.
        assertEquals(IntOffset(50, 8), place(IntRect(50, 20, 90, 290), window = IntSize(400, 100)))
    }

    @Test
    fun theTooltipPositionMirrorsInRightToLeftAndNeverThrows() {
        assertEquals(
            IntOffset(8, 56),
            place(IntRect(50, 100, 90, 120), direction = LayoutDirection.Rtl),
        )
        place(IntRect(0, 0, 10, 10), window = IntSize(0, 0))
        place(IntRect(0, 0, 10, 10), panel = IntSize(1000, 1000))
        place(IntRect(-50, -50, -10, -10), window = IntSize(20, 20), panel = IntSize(500, 5))
    }

    // --- leaving
    // ----------------------------------------------------------------------------------

    @Test
    fun anOpenTooltipInALeavingChildIsClosedWhileTheChildLeaves() = runComposeUiTest {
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
                                "CupertinoTooltipBox" to
                                    MotionComponentSpec(enter = fade, exit = fade)
                            ),
                    ),
            )
        val host =
            SurfaceHost(
                validator = unvalidatingValidator(),
                validationMode = ValidationMode.LENIENT,
            )
        fun list(vararg ids: String) =
            """{"id":"root","component":"CupertinoSidebar","value":"x","content":[${ids.joinToString(",") { "\"$it\"" }}]}"""
        val tipBox = box(plain).first().replace("\"id\":\"root\"", "\"id\":\"tb\"")
        val keep = """{"id":"keep","component":"CupertinoActivityIndicator"}"""
        val components =
            listOf(
                    list("tb", "keep"),
                    tipBox,
                    rich,
                    btn,
                    act(),
                    keep,
                )
                .map(::json)
        val validator = CatalogValidator.fromJsonString(catalogText())
        val strict = validator.validateTree(components, "test", ValidationMode.STRICT)
        assertFalse(strict.isValid)
        assertEquals(emptyList(), strict.validComponents)
        assertEquals(2, strict.errors.size)
        assertEquals(
            listOf("/components/0/content/0", "/components/0/content/1"),
            strict.errors.map {
                assertEquals(A2uiError.UNALLOWED_CHILD, it.code)
                it.path
            },
        )

        mainClock.autoAdvance = false
        host.apply(
            CreateSurface(
                "test",
                ComposeCupertinoRenderer.catalogId,
                components = components,
            )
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
        host.getSurface("test")!!.updateTheme(theme)
        setContent {
            Box(Modifier.size(400.dp, 300.dp).testTag("host")) {
                SduiSurface(host = host, surfaceId = "test", renderer = renderer)
            }
        }
        mainClock.advanceTimeBy(48)
        // The mouse rests over the box, so the copy that takes its place would be hovered too.
        onNodeWithTag("host").performMouseInput { moveTo(Offset(10f, 10f)) }
        repeat(2) { mainClock.advanceTimeByFrame() }
        onNodeWithText("Keeps files the same.").assertExists()
        host.apply(UpdateComponents("test", listOf(json(list("keep")))))
        mainClock.advanceTimeBy(16)
        mainClock.advanceTimeBy(100)
        onNodeWithText("Save", useUnmergedTree = true).assertExists()
        onNodeWithText("Keeps files the same.").assertDoesNotExist()
        host.coroutineScope.cancel()
    }
}
