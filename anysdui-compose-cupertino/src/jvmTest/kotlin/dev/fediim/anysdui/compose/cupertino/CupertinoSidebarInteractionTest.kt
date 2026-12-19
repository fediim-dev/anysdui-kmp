package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1476: a sidebar item's tap stores its key, closes an enclosing modal sidebar and runs its action
 * once; only the item takes `enabled`; sizes and edges are exact, and unusual sizes throw nothing.
 *
 * [Invariant] The test density is 1, so a pixel is a dp. JVM insets are zero (L10).
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoSidebarInteractionTest {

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
        data: String = NAV_HOME,
        width: Dp = 400.dp,
        height: Dp = 500.dp,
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

    private fun same(want: Float, got: Float, what: String) = assertEquals(want, got, what)

    private val selectableGroup = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

    private val paneTitle = SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)

    // --- components ------------------------------------------------------------------------------

    private fun side(
        content: String,
        value: String = BOUND,
        extra: String = "",
        id: String = "root",
    ) = """{"id":"$id","component":"CupertinoSidebar","value":$value$extra,"content":$content}"""

    private fun item(id: String, key: String, label: String, extra: String = "") =
        """{"id":"$id","component":"CupertinoSidebarItem","key":"$key","label":"$label"$extra}"""

    private fun modal(extra: String = "") =
        """{"id":"root","component":"CupertinoModalSidebar","sidebar":"bar","content":"body"$extra}"""

    private val body = """{"id":"body","component":"CupertinoActivityIndicator"}"""

    private fun sent(name: String, context: String = "") =
        ""","onClick":{"event":{"name":"$name"$context}}"""

    private val pageContext = ""","context":{"page":{"@path":"/nav/page"}}"""

    private val pageAndOpenContext =
        ""","context":{"page":{"@path":"/nav/page"},"open":{"@path":"/nav/open"}}"""

    private fun items(count: Int, extra: (Int) -> String = { "" }) =
        (1..count).map { item("t$it", "k$it", "T$it", extra(it)) }

    private fun idsOf(count: Int) = (1..count).joinToString(",", "[", "]") { "\"t$it\"" }

    private fun ComposeUiTest.assertPage(controller: SduiTestController, want: String) =
        assertEquals(JsonPrimitive(want), controller.value("/nav/page"))

    // --- T5: a tap runs the action ---------------------------------------------------------------

    @Test
    fun aTapStoresTheKeyThenSendsOneEventPerTapAndPerClick() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                side("""["home","inbox"]"""),
                item("home", "home", "Home", sent("home_tapped", pageContext)),
                item("inbox", "inbox", "Inbox", sent("inbox_tapped", pageContext)),
            ),
        )
        tap(onNodeWithText("Inbox"))
        assertEquals(listOf("inbox_tapped"), controller.actions.map { it.name })
        assertEquals(JsonPrimitive("inbox"), controller.actions.single().context["page"])
        assertPage(controller, "inbox")

        invokeOnClick(onNodeWithText("Home"))
        assertEquals(listOf("inbox_tapped", "home_tapped"), controller.actions.map { it.name })
        assertEquals(JsonPrimitive("home"), controller.actions.last().context["page"])
        assertPage(controller, "home")
        controller.close()
    }

    @Test
    fun anItemWithoutAnActionWritesTheValueAndSendsNothing() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                side("""["home","inbox"]"""),
                item("home", "home", "Home"),
                item("inbox", "inbox", "Inbox"),
            ),
        )
        tap(onNodeWithText("Inbox"))
        assertPage(controller, "inbox")
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun aDataModelUpdateMovesTheSelectionWithoutATap() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                side("""["home","inbox"]"""),
                item("home", "home", "Home"),
                item("inbox", "inbox", "Inbox"),
            ),
        )
        onNodeWithText("Home").assertIsSelected()
        controller.updateDataModel("/nav/page", JsonPrimitive("inbox"))
        waitForIdle()
        assertPage(controller, "inbox")
        onNodeWithText("Inbox").assertIsSelected()
        onNodeWithText("Home").assertIsNotSelected()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    private fun modalParts(open: String = BOUND_OPEN) =
        listOf(
            modal(""","open":$open,"onDismissRequest":{"event":{"name":"dismissed"}}"""),
            side("""["inbox","other"]""", id = "bar"),
            item("inbox", "inbox", "Inbox", sent("inbox_tapped", pageAndOpenContext)),
            item("other", "other", "Other"),
            body,
        )

    @Test
    fun anItemInAnOpenModalWritesTheKeyClosesItAndSendsOnlyItsOwnEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, modalParts(), OPEN_DATA)
        onAllNodes(paneTitle).onFirst().assertExists()
        tap(onNodeWithText("Inbox"))
        assertEquals(JsonPrimitive(false), controller.value("/nav/open"))
        assertPage(controller, "inbox")
        assertEquals(listOf("inbox_tapped"), controller.actions.map { it.name })
        assertEquals(JsonPrimitive("inbox"), controller.actions.single().context["page"])
        assertEquals(JsonPrimitive(false), controller.actions.single().context["open"])
        onAllNodes(paneTitle).assertCountEquals(0)
        controller.close()
    }

    @Test
    fun anItemInALiteralModalWritesTheKeyRunsItsActionAndTheModalStaysOpen() = runComposeUiTest {
        val controller = controller()
        show(controller, modalParts("true"), OPEN_DATA)
        tap(onNodeWithText("Inbox"))
        assertPage(controller, "inbox")
        assertEquals(listOf("inbox_tapped"), controller.actions.map { it.name })
        onAllNodes(paneTitle).assertCountEquals(1)
        controller.close()
    }

    @Test
    fun anItemInTheContentOfAClosedModalWritesNothingToOpen() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                modal(""","open":$BOUND_OPEN"""),
                side("""["inbox"]""", id = "bar"),
                item("inbox", "inbox", "Inbox"),
                side("""["page"]""", id = "body"),
                item("page", "page", "InContent"),
            ),
            NAV_HOME,
        )
        tap(onNodeWithText("InContent"))
        assertPage(controller, "page")
        assertEquals(null, controller.value("/nav/open"))
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun aValueBoundToAnAbsentPathOrAnObjectSelectsNoneAndAnItemStillWritesIt() = runComposeUiTest {
        for ((path, data) in listOf("/none" to NAV_HOME, "/o" to """{"o":{"a":1}}""")) {
            val controller = controller()
            show(
                controller,
                listOf(side(idsOf(2), value = """{"@path":"$path"}"""), *items(2).toTypedArray()),
                data,
            )
            onNodeWithText("T1").assertIsNotSelected()
            onNodeWithText("T2").assertIsNotSelected()
            tap(onNodeWithText("T2"))
            assertEquals(JsonPrimitive("k2"), controller.value(path), "$path after a tap")
            onNodeWithText("T2").assertIsSelected()
            onNodeWithText("T1").assertIsNotSelected()
            controller.close()
        }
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
    fun anItemOutsideASidebarShowsAnErrorBoxNamingTheSidebar() = runComposeUiTest {
        val components = listOf(json(item("root", "k", "L")))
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
        val renderErrors = mutableListOf<String>()
        host.apply(
            CreateSurface(
                "test",
                ComposeCupertinoRenderer.catalogId,
                components = components,
                dataModel = json(NAV_HOME),
            )
        )
        setContent {
            SduiSurface(
                host = host,
                surfaceId = "test",
                renderer = ComposeCupertinoRenderer,
                errorComponent = { _, error -> renderErrors += error.message.orEmpty() },
            )
        }
        waitForIdle()
        assertEquals(
            listOf("CupertinoSidebarItem must be a child of a CupertinoSidebar"),
            renderErrors,
        )
        assertEquals(emptyList(), host.emittedErrors.toList())
        host.coroutineScope.cancel()
    }

    // --- T8: enabled -----------------------------------------------------------------------------

    @Test
    fun onlyTheItemTakesEnabledAndStateSupport() {
        val components =
            Json.parseToJsonElement(catalogText()).jsonObject["components"]!!.jsonObject
        val item = components["CupertinoSidebarItem"].toString()
        assertTrue("\"enabled\"" in item, "the item takes enabled")
        assertTrue("x-stateSupport" in item && "disabled" in item, "the item has disabled support")
        val sidebar = components["CupertinoSidebar"].toString()
        assertFalse("\"enabled\"" in sidebar, "the sidebar takes enabled")
        assertFalse("disabled" in sidebar, "the sidebar has disabled support")
        val modal = components["CupertinoModalSidebar"].toString()
        assertFalse("\"enabled\"" in modal, "the modal takes enabled")
        assertTrue("x-stateSupport" in modal, "the dismiss event gives the modal state support")
        assertFalse("\"disabled\"" in modal, "the modal has disabled support")
    }

    @Test
    fun aDisabledItemTakesNoInputAndItsSiblingStillWorks() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                side("""["off","on"]"""),
                item("off", "off", "Off", sent("off_tapped") + ""","enabled":false"""),
                item("on", "on", "On", sent("on_tapped")),
            ),
        )
        onNodeWithText("Off").assertIsNotEnabled()
        tap(onNodeWithText("Off"))
        invokeOnClick(onNodeWithText("Off"))
        assertEquals(emptyList(), controller.actions)
        assertPage(controller, "home")

        onNodeWithText("On").assertIsEnabled()
        tap(onNodeWithText("On"))
        assertEquals(listOf("on_tapped"), controller.actions.map { it.name })
        assertPage(controller, "on")
        controller.close()
    }

    @Test
    fun aDisabledItemInAnOpenModalLeavesItOpen() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                modal(""","open":$BOUND_OPEN"""),
                side("""["off","on"]""", id = "bar"),
                item("off", "off", "Off", sent("off_tapped") + ""","enabled":false"""),
                item("on", "on", "On", sent("on_tapped")),
                body,
            ),
            OPEN_DATA,
        )
        tap(onNodeWithText("Off"))
        invokeOnClick(onNodeWithText("Off"))
        assertEquals(emptyList(), controller.actions)
        assertEquals(JsonPrimitive(true), controller.value("/nav/open"))
        onAllNodes(paneTitle).assertCountEquals(1)

        tap(onNodeWithText("On"))
        assertEquals(listOf("on_tapped"), controller.actions.map { it.name })
        assertEquals(JsonPrimitive(false), controller.value("/nav/open"))
        controller.close()
    }

    @Test
    fun aBoundEnabledThatIsAbsentOrNotTrueDisables() = runComposeUiTest {
        val data = """{"nav":{"page":"home"},"f":"false","x":"x"}"""
        for ((path, enabled) in listOf("/none" to false, "/x" to false, "/f" to false)) {
            val controller = controller()
            show(
                controller,
                listOf(
                    side("""["t1"]"""),
                    item(
                        "t1",
                        "k1",
                        "T1",
                        sent("t1_tapped") + ""","enabled":{"@path":"$path"}""",
                    ),
                ),
                data,
            )
            if (enabled) onNodeWithText("T1").assertIsEnabled()
            else onNodeWithText("T1").assertIsNotEnabled()
            tap(onNodeWithText("T1"))
            invokeOnClick(onNodeWithText("T1"))
            assertEquals(if (enabled) 2 else 0, controller.actions.size, path)
            controller.close()
        }
    }

    @Test
    fun aBoundEnabledBlocksThenAllowsTheNextTapWithoutRecreation() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                side("""["t1"]"""),
                item("t1", "k1", "T1", sent("t1_tapped") + ""","enabled":{"@path":"/ui/ok"}"""),
            ),
            """{"nav":{"page":"home"},"ui":{"ok":false}}""",
        )
        val surface = controller.host.getSurface(controller.surfaceId)
        tap(onNodeWithText("T1"))
        assertEquals(emptyList(), controller.actions)
        onNodeWithText("T1").assertIsNotEnabled()

        controller.updateDataModel("/ui/ok", JsonPrimitive(true))
        waitForIdle()
        onNodeWithText("T1").assertIsEnabled()
        tap(onNodeWithText("T1"))
        assertEquals(listOf("t1_tapped"), controller.actions.map { it.name })
        assertPage(controller, "k1")
        assertSame(surface, controller.host.getSurface(controller.surfaceId))
        controller.close()
    }

    @Test
    fun aLiteralValueDisablesEveryItemWhateverEnabledSays() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                side("""["t1","t2"]""", value = "\"k1\""),
                item("t1", "k1", "T1", sent("t1_tapped") + ""","enabled":true"""),
                item("t2", "k2", "T2", sent("t2_tapped")),
            ),
        )
        onNodeWithText("T1").assertIsNotEnabled()
        onNodeWithText("T2").assertIsNotEnabled()
        tap(onNodeWithText("T2"))
        invokeOnClick(onNodeWithText("T2"))
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    private fun channels(color: Color) = listOf(color.red, color.green, color.blue)

    /** The colour [share] of the way from the sidebar background to the tint, in plain sRGB. */
    private fun mix(share: Float): List<Float> {
        val page = CupertinoColor.BarSurface.light
        val tint = CupertinoColor.Tint.light
        return channels(page).zip(channels(tint)) { a, b -> a + (b - a) * share }
    }

    private fun ComposeUiTest.pill(label: String): List<Float> {
        val image = onNodeWithText(label).captureToImage().toPixelMap()
        // Right of the label, inside the pill, which is 304 dp wide with 8 dp margins.
        return channels(image[250, 22])
    }

    @Test
    fun aSelectedDisabledItemsPillIsDrawnAtHalfOpacityAndAnEnabledOneIsNot() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                side("""["off","on"]"""),
                item("off", "k1", "Off", ""","enabled":false"""),
                item("on", "k1", "On"),
            ),
            """{"nav":{"page":"k1"}}""",
        )
        controller.host.getSurface(controller.surfaceId)!!.updateMode(ThemeMode.LIGHT)
        waitForIdle()
        val faded = pill("Off")
        val lower = mix(0.4f)
        val upper = mix(0.6f)
        for (channel in 0..2) {
            val low = minOf(lower[channel], upper[channel]) - 1f / 255
            val high = maxOf(lower[channel], upper[channel]) + 1f / 255
            assertTrue(faded[channel] in low..high, "channel $channel is ${faded[channel]}")
        }
        val full = pill("On")
        for (channel in 0..2) {
            assertEquals(mix(1f)[channel], full[channel], 1f / 255, "enabled channel $channel")
        }
        controller.close()
    }

    // --- T12: layout edges -----------------------------------------------------------------------

    private fun ComposeUiTest.group() = rect(onAllNodes(selectableGroup).onFirst())

    @Test
    fun theSidebarIsExactlyAsWideAsItsFormAndItsItemsFillItLessTheHairline() = runComposeUiTest {
        for ((compact, width) in listOf(false to 320f, true to 80f)) {
            val controller = controller()
            show(
                controller,
                listOf(side(idsOf(2), extra = ""","compact":$compact"""), *items(2).toTypedArray()),
            )
            val bar = group()
            same(0f, bar.left, "compact $compact left")
            same(width, bar.right, "compact $compact right")
            for (label in listOf("T1", "T2")) {
                val cell = rect(onNodeWithText(label))
                same(bar.left, cell.left, "$label left")
                same(bar.right - 1f, cell.right, "$label right")
                assertTrue(cell.height >= 44f, "compact $compact $label height ${cell.height}")
            }
            controller.close()
        }
    }

    @Test
    fun inAHundredDpParentTheSidebarTakesTheParentsWidth() = runComposeUiTest {
        val controller = controller()
        show(controller, listOf(side(idsOf(1)), *items(1).toTypedArray()), width = 100.dp)
        same(100f, group().width, "width")
        controller.close()
    }

    @Test
    fun theIconSitsBeforeTheLabelWhenRegularAndAboveItWhenCompact() = runComposeUiTest {
        for (compact in listOf(false, true)) {
            val controller = controller()
            controller.stubById("glyph") { Box(Modifier.size(24.dp).testTag("glyph")) }
            show(
                controller,
                listOf(
                    side(idsOf(1), extra = ""","compact":$compact"""),
                    item("t1", "k1", "T1", ""","icon":"glyph""""),
                    """{"id":"glyph","component":"CupertinoActivityIndicator"}""",
                ),
            )
            val icon = rect(onNodeWithTag("glyph", useUnmergedTree = true))
            val label = rect(onNodeWithText("T1", useUnmergedTree = true))
            if (compact) {
                assertTrue(icon.bottom <= label.top, "compact icon $icon over label $label")
            } else {
                assertTrue(icon.right <= label.left, "regular icon $icon before label $label")
            }
            controller.close()
        }
    }

    @Test
    fun fortyItemsInThreeHundredDpScrollAndEveryOneStaysInsideTheSidebar() = runComposeUiTest {
        val controller = controller()
        show(controller, listOf(side(idsOf(40)), *items(40).toTypedArray()), height = 300.dp)
        val bar = group()
        same(300f, bar.height, "sidebar height")
        onNodeWithText("T40").assertIsNotDisplayed()
        for (index in 1..40) {
            val node = onNodeWithText("T$index")
            // Unclipped bounds: the clipped ones would pass whatever the layout did.
            val at = node.fetchSemanticsNode()
            val left = at.positionInRoot.x / density.density
            val right = left + at.size.width / density.density
            same(bar.left, left, "T$index left")
            same(bar.right - 1f, right, "T$index right")
            node.performScrollTo().assertIsDisplayed()
        }
        controller.close()
    }

    @Test
    fun inAVerticalScrollParentTheItemsStackAndNothingThrows() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(side(idsOf(5)), *items(5).toTypedArray()),
            host = { content ->
                Box(Modifier.size(400.dp, 300.dp).verticalScroll(rememberScrollState())) {
                    content()
                }
            },
        )
        val cells = (1..5).map { rect(onNodeWithText("T$it")) }
        for ((above, below) in cells.zipWithNext()) {
            same(above.bottom, below.top, "a bottom meets the next top")
        }
        controller.close()
    }

    @Test
    fun aLongLabelStaysOnOneEllipsisedLineBesideItsIcon() = runComposeUiTest {
        val controller = controller()
        controller.stubById("glyph") { Box(Modifier.size(24.dp).testTag("glyph")) }
        show(
            controller,
            listOf(
                side(idsOf(1)),
                item("t1", "k1", "T1 " + "W".repeat(300), ""","icon":"glyph""""),
                """{"id":"glyph","component":"CupertinoActivityIndicator"}""",
            ),
        )
        val cell = rect(onNodeWithText("T1 ${"W".repeat(300)}"))
        val icon = rect(onNodeWithTag("glyph", useUnmergedTree = true))
        val label = rect(onNodeWithText("T1 ${"W".repeat(300)}", useUnmergedTree = true))
        assertTrue(icon.right <= label.left, "icon $icon over label $label")
        assertTrue(label.right <= cell.right, "label $label inside item $cell")
        val results = mutableListOf<TextLayoutResult>()
        onNodeWithText("T1 ${"W".repeat(300)}", useUnmergedTree = true)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsActions.GetTextLayoutResult)
            ?.action
            ?.invoke(results)
        val layout = results.single()
        assertEquals(1, layout.layoutInput.maxLines, "lines")
        assertEquals(TextOverflow.Ellipsis, layout.layoutInput.overflow, "overflow")
        assertTrue(layout.hasVisualOverflow, "the label is cut")
        controller.close()
    }

    private companion object {
        const val BOUND = """{"@path":"/nav/page"}"""
        const val BOUND_OPEN = """{"@path":"/nav/open"}"""
        const val NAV_HOME = """{"nav":{"page":"home"}}"""
        const val OPEN_DATA = """{"nav":{"open":true,"page":"home"}}"""
    }
}
