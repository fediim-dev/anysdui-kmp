package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import java.io.File
import kotlin.math.abs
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
 * #1475: a tab item's tap stores its key and runs its action once, the selected item and its role
 * reach screen readers, a badge sits on its child's top-end corner, only the item takes `enabled`,
 * and several items take equal cells without overlap.
 *
 * [Invariant] The test density is 1, so a pixel is a dp. JVM insets are zero (L9).
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoTabBarInteractionTest {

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

    private fun same(want: Float, got: Float, what: String) = assertEquals(want, got, what)

    private fun near(want: Float, got: Float, what: String) =
        assertTrue(abs(want - got) <= 1f, "$what: wanted $want, got $got")

    // --- components ------------------------------------------------------------------------------

    private fun tabs(content: String, value: String = BOUND, id: String = "root") =
        """{"id":"$id","component":"CupertinoTabBar","value":$value,"content":$content}"""

    private fun tab(id: String, key: String, label: String, extra: String = "") =
        """{"id":"$id","component":"CupertinoTabBarItem","key":"$key","label":"$label"$extra}"""

    private fun sent(name: String, context: String = "") =
        ""","onClick":{"event":{"name":"$name"$context}}"""

    private val pageContext = ""","context":{"page":{"@path":"/nav/page"}}"""

    private fun items(count: Int, extra: (Int) -> String = { "" }) =
        (1..count).map { tab("t$it", "k$it", "T$it", extra(it)) }

    private fun idsOf(count: Int) = (1..count).joinToString(",", "[", "]") { "\"t$it\"" }

    private fun ComposeUiTest.assertPage(controller: SduiTestController, want: String) =
        assertEquals(JsonPrimitive(want), controller.value("/nav/page"))

    private val selectableGroup = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

    // --- T5: a tap runs the action ---------------------------------------------------------------

    @Test
    fun aTapStoresTheKeyThenSendsOneEventPerTapAndPerClick() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                tabs("""["home","inbox"]"""),
                tab("home", "home", "Home", sent("home_tapped", pageContext)),
                tab("inbox", "inbox", "Inbox", sent("inbox_tapped", pageContext)),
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
                tabs("""["home","inbox"]"""),
                tab("home", "home", "Home"),
                tab("inbox", "inbox", "Inbox"),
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
                tabs("""["home","inbox"]"""),
                tab("home", "home", "Home"),
                tab("inbox", "inbox", "Inbox"),
            ),
        )
        onNodeWithText("Home").assertIsSelected()
        controller.updateDataModel("/nav/page", JsonPrimitive("inbox"))
        waitForIdle()
        onNodeWithText("Inbox").assertIsSelected()
        onNodeWithText("Home").assertIsNotSelected()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun aValueBoundToAnAbsentPathOrAnObjectSelectsNoneAndAnItemStillWritesIt() = runComposeUiTest {
        for ((path, data) in listOf("/none" to NAV_HOME, "/o" to """{"o":{"a":1}}""")) {
            val controller = controller()
            show(
                controller,
                listOf(tabs(idsOf(2), value = """{"@path":"$path"}"""), *items(2).toTypedArray()),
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
    fun anItemOutsideATabBarShowsAnErrorBoxNamingTheBar() = runComposeUiTest {
        val components = listOf(json(tab("root", "k", "L")))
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
            listOf("CupertinoTabBarItem must be a child of a CupertinoTabBar"),
            renderErrors,
        )
        assertEquals(emptyList(), host.emittedErrors.toList())
        host.coroutineScope.cancel()
    }

    // --- T6: semantics ---------------------------------------------------------------------------

    @Test
    fun everyItemIsATabWithItsLabelAndAClickActionAndTheSelectedOneIsExposed() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(tabs(idsOf(3)), *items(3).toTypedArray()),
            """{"nav":{"page":"k2"}}""",
        )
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
        val controller = controller()
        show(
            controller,
            listOf(tabs(idsOf(2)), *items(2).toTypedArray()),
            """{"nav":{"page":"none"}}""",
        )
        onNodeWithText("T1").assertIsNotSelected()
        onNodeWithText("T2").assertIsNotSelected()
        controller.close()

        val twins = controller()
        show(
            twins,
            listOf(
                tabs("""["a","b","c"]"""),
                tab("a", "same", "A"),
                tab("b", "same", "B"),
                tab("c", "other", "C"),
            ),
            """{"nav":{"page":"same"}}""",
        )
        onNodeWithText("A").assertIsSelected()
        onNodeWithText("B").assertIsSelected()
        onNodeWithText("C").assertIsNotSelected()
        twins.close()
    }

    private fun SemanticsNodeInteraction.texts(): List<String> =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    @Test
    fun aBadgesTextIsReadableFollowsTheDataModelAndIsExposedInsideAnItemsIcon() = runComposeUiTest {
        val controller = controller()
        show(controller, listOf("""{"id":"root","component":"CupertinoBadge","text":"3"}"""))
        assertEquals(listOf("3"), onNodeWithText("3").texts())
        controller.close()

        val bound = controller()
        show(
            bound,
            listOf("""{"id":"root","component":"CupertinoBadge","text":{"@path":"/n"}}"""),
            """{"n":"3"}""",
        )
        assertEquals(listOf("3"), onNodeWithText("3").texts())
        bound.updateDataModel("/n", JsonPrimitive("12"))
        waitForIdle()
        assertEquals(listOf("12"), onNodeWithText("12").texts())
        onAllNodesWithText("3").assertCountEquals(0)
        bound.close()

        val inItem = controller()
        show(
            inItem,
            listOf(
                tabs("""["inbox"]"""),
                tab("inbox", "inbox", "Inbox", ""","icon":"unread""""),
                """{"id":"unread","component":"CupertinoBadgedBox","badge":"count","content":"btn"}""",
                """{"id":"count","component":"CupertinoBadge","text":"3"}""",
                """{"id":"btn","component":"CupertinoActivityIndicator"}""",
            ),
        )
        assertEquals(listOf("3", "Inbox"), onNodeWithText("Inbox").texts().sorted())
        inItem.close()
    }

    @Test
    fun aNumberOrBooleanBadgeTextIsRefusedAndAnAbsentPathHasNoText() = runComposeUiTest {
        // A DynamicString literal is a string: the host refuses a number or a boolean.
        for (literal in listOf("5", "true")) {
            val controller = controller()
            controller.createSurface(
                listOf(json("""{"id":"root","component":"CupertinoBadge","text":$literal}""")),
                json(NAV_HOME),
            )
            val error =
                controller.errors.single() as dev.fediim.anysdui.protocol.A2uiError.Validation
            assertEquals("/components/0/text", error.path)
            assertEquals(dev.fediim.anysdui.protocol.A2uiError.TYPE_MISMATCH, error.detailCode)
            controller.close()
        }
        val absent = controller()
        show(
            absent,
            listOf("""{"id":"root","component":"CupertinoBadge","text":{"@path":"/none"}}"""),
        )
        onAllNodes(SemanticsMatcher("has text") { it.config.contains(SemanticsProperties.Text) })
            .assertCountEquals(0)
        absent.close()
    }

    @Test
    fun aLongBadgeTextIsCutToEightCharactersAndABlankOneHasNoText() = runComposeUiTest {
        val long = controller()
        show(long, listOf(badgeJson("W".repeat(100))))
        assertEquals(listOf("W".repeat(8)), onNodeWithText("W".repeat(8)).texts())
        long.close()

        val blank = controller()
        show(blank, listOf(badgeJson("   ")))
        onAllNodes(SemanticsMatcher("has text") { it.config.contains(SemanticsProperties.Text) })
            .assertCountEquals(0)
        blank.close()
    }

    private fun badgeJson(text: String) =
        """{"id":"root","component":"CupertinoBadge","text":"$text"}"""

    // --- T7: a badge on its child ----------------------------------------------------------------

    private fun SduiTestController.stubs() {
        stubById("badge") { Box(Modifier.size(20.dp, 10.dp).testTag("badge")) }
        stubById("child") { Box(Modifier.size(60.dp, 40.dp).testTag("child")) }
    }

    private val badgedStubs =
        listOf(
            """{"id":"root","component":"CupertinoBadgedBox","badge":"badge","content":"child"}""",
            """{"id":"badge","component":"CupertinoBadge"}""",
            """{"id":"child","component":"CupertinoActivityIndicator"}""",
        )

    @Test
    fun theBadgeSitsOnTheChildsTopEndCornerInsideTheBox() = runComposeUiTest {
        val controller = controller()
        controller.stubs()
        show(
            controller,
            badgedStubs,
            host = { content -> Box(Modifier.testTag("box")) { content() } },
        )
        val box = rect(onNodeWithTag("box"))
        val badge = rect(onNodeWithTag("badge"))
        val child = rect(onNodeWithTag("child"))
        same(box.right, badge.right, "badge right at the box right")
        same(box.top, badge.top, "badge top at the box top")
        same(box.left, child.left, "child left at the box left")
        same(box.bottom, child.bottom, "child bottom at the box bottom")
        same(box.top + badge.height / 2, child.top, "child top half a badge below the box top")
        same(box.right - badge.width / 2, child.right, "child right half a badge inside the box")
        same(child.right, badge.left + badge.width / 2, "badge centre on the child's end edge")
        same(child.top, badge.top + badge.height / 2, "badge centre on the child's top edge")
        controller.close()
    }

    @Test
    fun aButtonUnderARealBadgeStillSendsOneEventWhenTappedAtItsCentre() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"CupertinoBadgedBox","badge":"count","content":"btn"}""",
                """{"id":"count","component":"CupertinoBadge","text":"3"}""",
                """{"id":"btn","component":"CupertinoButton","label":"Inbox","onClick":{"event":{"name":"inbox_tapped"}}}""",
            ),
        )
        tap(onNodeWithText("Inbox"))
        assertEquals(listOf("inbox_tapped"), controller.actions.map { it.name })
        controller.close()
    }

    @Test
    fun aBadgedBoxInAnItemsIconStaysInItsCellAndATapOnItSelectsTheItem() = runComposeUiTest {
        val controller = controller()
        controller.stubById("glyph") { Box(Modifier.size(24.dp).testTag("glyph")) }
        controller.stubById("dot") { Box(Modifier.size(10.dp).testTag("dot")) }
        show(
            controller,
            listOf(
                tabs("""["home","inbox","more"]"""),
                tab("home", "home", "Home"),
                tab("inbox", "inbox", "Inbox", ""","icon":"unread""""),
                tab("more", "more", "More"),
                """{"id":"unread","component":"CupertinoBadgedBox","badge":"dot","content":"glyph"}""",
                """{"id":"dot","component":"CupertinoBadge"}""",
                """{"id":"glyph","component":"CupertinoActivityIndicator"}""",
            ),
        )
        val cell = rect(onNodeWithText("Inbox"))
        val glyph = rect(onNodeWithTag("glyph", useUnmergedTree = true))
        assertTrue(
            glyph.left >= cell.left && glyph.right <= cell.right,
            "glyph $glyph in cell $cell",
        )
        assertTrue(
            glyph.top >= cell.top && glyph.bottom <= cell.bottom,
            "glyph $glyph in cell $cell",
        )
        val dot = rect(onNodeWithTag("dot", useUnmergedTree = true))
        assertTrue(dot.right <= cell.right && dot.top >= cell.top, "badge $dot in cell $cell")
        same(glyph.right + 5f, dot.right, "badge end edge half a badge past the glyph")
        same(glyph.top - 5f, dot.top, "badge top edge half a badge above the glyph")
        tap(onNodeWithTag("glyph", useUnmergedTree = true))
        assertPage(controller, "inbox")
        onNodeWithText("Inbox").assertIsSelected()
        controller.close()
    }

    // --- T8: enabled -----------------------------------------------------------------------------

    @Test
    fun onlyTheItemTakesEnabledAndStateSupport() {
        val components =
            Json.parseToJsonElement(catalogText()).jsonObject["components"]!!.jsonObject
        val item = components["CupertinoTabBarItem"].toString()
        assertTrue("\"enabled\"" in item, "the item takes enabled")
        assertTrue("x-stateSupport" in item && "disabled" in item, "the item has disabled support")
        for (name in listOf("CupertinoTabBar", "CupertinoBadge", "CupertinoBadgedBox")) {
            val text = components[name].toString()
            assertFalse("\"enabled\"" in text, "$name takes enabled")
            assertFalse("x-stateSupport" in text, "$name has state support")
        }
    }

    @Test
    fun aDisabledItemTakesNoInputAndItsSiblingStillWorks() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                tabs("""["off","on"]"""),
                tab("off", "off", "Off", sent("off_tapped") + ""","enabled":false"""),
                tab("on", "on", "On", sent("on_tapped")),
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
    fun aBoundEnabledThatIsAbsentOrNotTrueDisables() = runComposeUiTest {
        val data = """{"nav":{"page":"home"},"f":"false","x":"x"}"""
        for ((path, enabled) in listOf("/none" to false, "/x" to false, "/f" to false)) {
            val controller = controller()
            show(
                controller,
                listOf(
                    tabs("""["t1"]"""),
                    tab(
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
            assertEquals(if (enabled) 2 else 0, controller.actions.size, "$path")
            controller.close()
        }
    }

    @Test
    fun aBoundEnabledBlocksThenAllowsTheNextTapWithoutRecreation() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                tabs("""["t1"]"""),
                tab("t1", "k1", "T1", sent("t1_tapped") + ""","enabled":{"@path":"/ui/ok"}"""),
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
    fun aLiteralBarValueDisablesEveryItemWhateverEnabledSays() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                tabs("""["t1","t2"]""", value = "\"k1\""),
                tab("t1", "k1", "T1", sent("t1_tapped") + ""","enabled":true"""),
                tab("t2", "k2", "T2", sent("t2_tapped")),
            ),
        )
        onNodeWithText("T1").assertIsNotEnabled()
        onNodeWithText("T2").assertIsNotEnabled()
        onNodeWithText("T1").assertIsSelected()
        tap(onNodeWithText("T2"))
        invokeOnClick(onNodeWithText("T2"))
        assertEquals(emptyList(), controller.actions)
        onNodeWithText("T1").assertIsSelected()
        controller.close()
    }

    // --- T12: layout edges -----------------------------------------------------------------------

    private fun ComposeUiTest.cells(count: Int): List<Rect> =
        (1..count).map { rect(onNodeWithText("T$it")) }

    private fun assertEqualCellsAcross(cells: List<Rect>, bar: Rect) {
        same(bar.left, cells.first().left, "first left")
        same(bar.right, cells.last().right, "last right")
        for ((left, right) in cells.zipWithNext()) {
            same(left.right, right.left, "a right meets the next left")
        }
        val widths = cells.map { it.width }
        assertTrue(widths.max() - widths.min() <= 1f, "widths differ by more than 1: $widths")
        for (cell in cells) assertTrue(cell.height >= 49f, "cell height ${cell.height}")
    }

    @Test
    fun threeAndFiveItemsTakeEqualCellsFromEdgeToEdge() = runComposeUiTest {
        for ((count, width) in listOf(3 to 400, 5 to 400, 3 to 401)) {
            val controller = controller()
            show(
                controller,
                listOf(tabs(idsOf(count)), *items(count).toTypedArray()),
                width = width.dp,
            )
            val bar = rect(onAllNodes(selectableGroup).onFirst())
            same(0f, bar.left, "bar left")
            same(width.toFloat(), bar.right, "bar right")
            assertEqualCellsAcross(cells(count), bar)
            controller.close()
        }
    }

    @Test
    fun aTallIconGrowsTheBarAndCentresTheOtherItems() = runComposeUiTest {
        val controller = controller()
        controller.stubById("tall") { Box(Modifier.size(30.dp, 80.dp).testTag("tall")) }
        show(
            controller,
            listOf(
                tabs(idsOf(3)),
                tab("t1", "k1", "T1"),
                tab("t2", "k2", "T2", ""","icon":"tall""""),
                tab("t3", "k3", "T3"),
                """{"id":"tall","component":"CupertinoActivityIndicator"}""",
            ),
        )
        val bar = rect(onAllNodes(selectableGroup).onFirst())
        val tall = rect(onNodeWithText("T2"))
        val other = rect(onNodeWithText("T1"))
        val icon = rect(onNodeWithTag("tall", useUnmergedTree = true))
        val label = rect(onNodeWithText("T2", useUnmergedTree = true))
        assertTrue(tall.height > 80f, "tall item height ${tall.height}")
        same(tall.height, bar.height, "bar as tall as its tallest item")
        near(bar.top + bar.height / 2, other.top + other.height / 2, "other item centred")
        assertTrue(other.height >= 49f, "other item height ${other.height}")
        assertTrue(
            icon.bottom <= label.top,
            "icon bottom ${icon.bottom} over label top ${label.top}",
        )
        controller.close()
    }

    @Test
    fun aNonItemChildGetsItsOwnCell() = runComposeUiTest {
        val components =
            listOf(
                    tabs("""["t1","btn","t2"]"""),
                    tab("t1", "k1", "T1"),
                    tab("t2", "k2", "T2"),
                    """{"id":"btn","component":"CupertinoButton","label":"Btn","onClick":{"event":{"name":"b"}}}""",
                )
                .map(::json)
        val validator = CatalogValidator.fromJsonString(catalogText())
        val strict = validator.validateTree(components, "test", ValidationMode.STRICT)
        assertFalse(strict.isValid)
        assertEquals(emptyList(), strict.validComponents)
        val childError = strict.errors.single()
        assertEquals(A2uiError.UNALLOWED_CHILD, childError.code)
        assertEquals("/components/0/content/1", childError.path)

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
            Box(Modifier.size(400.dp, 700.dp)) {
                SduiSurface(
                    host = host,
                    surfaceId = "test",
                    renderer = ComposeCupertinoRenderer,
                    errorComponent = { _, error -> renderErrors += error.message.orEmpty() },
                )
            }
        }
        waitForIdle()
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertEquals(emptyList(), renderErrors)
        val first = rect(onNodeWithText("T1"))
        val button = rect(onNodeWithText("Btn"))
        val last = rect(onNodeWithText("T2"))
        same(first.right, button.left, "button cell starts where the first ends")
        same(last.left, button.right, "button cell ends where the last starts")
        host.coroutineScope.cancel()
    }

    @Test
    fun inAHorizontalScrollItemsSitSideBySideAtTheirNaturalWidths() = runComposeUiTest {
        val labels = listOf("A", "Wide label", "A longer label here")
        val controller = controller()
        show(
            controller,
            listOf(
                tabs(idsOf(3)),
                *labels
                    .mapIndexed { i, label -> tab("t${i + 1}", "k${i + 1}", label) }
                    .toTypedArray(),
            ),
            host = { content ->
                Box(Modifier.size(400.dp, 700.dp).horizontalScroll(rememberScrollState())) {
                    content()
                }
            },
        )
        val cells = labels.map { rect(onNodeWithText(it)) }
        for ((label, cell) in labels.zip(cells)) {
            val text = rect(onNodeWithText(label, useUnmergedTree = true))
            same(text.width + 4f, cell.width, "$label is its label plus 2 dp padding each side")
        }
        for ((left, right) in cells.zipWithNext()) {
            same(left.right, right.left, "a right meets the next left")
        }
        same(0f, cells.first().left, "first left")
        same(rect(onAllNodes(selectableGroup).onFirst()).right, cells.last().right, "last right")
        controller.close()
    }

    @Test
    fun manyItemsGetNarrowCellsInsideTheBarWithEllipsisedLabels() = runComposeUiTest {
        val controller = controller()
        val labels = (1..6).map { "Label $it" }
        show(
            controller,
            listOf(
                tabs(idsOf(6)),
                *labels
                    .mapIndexed { i, label -> tab("t${i + 1}", "k${i + 1}", label) }
                    .toTypedArray(),
            ),
            width = 100.dp,
        )
        val bar = rect(onAllNodes(selectableGroup).onFirst())
        same(100f, bar.width, "bar width")
        val cells = labels.map { rect(onNodeWithText(it)) }
        same(bar.right, cells.last().right, "last right")
        for (cell in cells) assertTrue(cell.width <= 17f, "cell ${cell.width} dp is narrow")
        for (label in labels) {
            val results = mutableListOf<TextLayoutResult>()
            onNodeWithText(label, useUnmergedTree = true)
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsActions.GetTextLayoutResult)
                ?.action
                ?.invoke(results)
            val layout = results.single()
            assertEquals(1, layout.layoutInput.maxLines, "$label lines")
            assertEquals(TextOverflow.Ellipsis, layout.layoutInput.overflow, "$label overflow")
            // Its own 7 characters would be about 35 px wide; the cell leaves 12 px.
            assertTrue(layout.size.width <= 13, "$label is ${layout.size.width} px wide")
        }
        controller.close()
    }

    @Test
    fun manyItemsInASurfaceShorterThanTheBarThrowNothing() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(tabs(idsOf(40)), *items(40).toTypedArray()),
            width = 100.dp,
            height = 20.dp,
        )
        controller.close()
    }

    @Test
    fun inAScaffoldTheContentEndsAtTheBarAndAnItemStillRunsOverOversizedContent() =
        runComposeUiTest {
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
                    """{"id":"root","component":"CupertinoScaffold","bottomBar":"tabs","content":"body"}""",
                    tabs("""["t1","t2"]""", id = "tabs"),
                    tab("t1", "k1", "T1", sent("t1_tapped")),
                    tab("t2", "k2", "T2"),
                    """{"id":"body","component":"CupertinoActivityIndicator"}""",
                ),
            )
            val body = rect(onNodeWithTag("body"))
            val bar = rect(onAllNodes(selectableGroup).onFirst())
            // The 1 dp hairline sits between the content and the bar's row.
            same(bar.top - 1f, body.bottom, "content ends at the bar's hairline")
            tap(onNodeWithText("T1"))
            assertEquals(listOf("t1_tapped"), controller.actions.map { it.name })
            assertEquals(0, contentTaps)
            controller.close()
        }

    private companion object {
        const val BOUND = """{"@path":"/nav/page"}"""
        const val NAV_HOME = """{"nav":{"page":"home"}}"""
    }
}
