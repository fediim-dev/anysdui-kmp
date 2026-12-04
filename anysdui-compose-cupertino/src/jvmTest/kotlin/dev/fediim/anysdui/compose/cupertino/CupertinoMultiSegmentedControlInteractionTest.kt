package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.SduiDiagnostics
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1479: a tap on a multi-select segment adds or removes its key at the bound path and then sends
 * the control's event; a literal or disabled control writes and sends nothing; segments are
 * checkboxes with an on or off state.
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoMultiSegmentedControlInteractionTest {

    private fun controller(): SduiTestController {
        val catalog =
            listOf(
                    File("../contract/catalogs/compose-cupertino-catalog.json"),
                    File("contract/catalogs/compose-cupertino-catalog.json"),
                )
                .first { it.exists() }
                .readText()
        return SduiTestController(
            listOf(
                CatalogRegistration(
                    ComposeCupertinoRenderer,
                    CatalogValidator.fromJsonString(catalog),
                )
            )
        )
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun ComposeUiTest.show(
        controller: SduiTestController,
        component: String,
        data: String = toppings("[\"cheese\"]"),
        width: Dp = 304.dp,
    ) {
        controller.createSurface(listOf(json(component)), json(data))
        setContent {
            Box(Modifier.size(width, 200.dp).testTag("host")) { SduiTestSurface(controller) }
        }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)
    }

    private fun toppings(list: String) = """{"pizza":{"toppings":$list},"f":false,"n":5}"""

    private val three =
        """[{"label":"Cheese","value":"cheese"},{"label":"Ham","value":"ham"},{"label":"Olives","value":"olives"}]"""

    private val bound = """{"@path":"/pizza/toppings"}"""

    private fun multi(
        value: String = bound,
        options: String = three,
        extra: String = "",
        onClick: Boolean = true,
    ) =
        """{"id":"root","component":"CupertinoMultiSegmentedControl","options":$options,"value":$value${if (onClick) ""","onClick":{"event":{"name":"changed","context":{"now":$bound}}}""" else ""}$extra}"""

    private fun SduiTestController.toppings(): JsonElement? = value("/pizza/toppings")

    private fun list(vararg keys: String): JsonElement = JsonArray(keys.map { JsonPrimitive(it) })

    private fun ComposeUiTest.tap(node: SemanticsNodeInteraction) {
        node.performTouchInput { click() }
        waitForIdle()
    }

    private fun ComposeUiTest.tap(text: String) = tap(onNodeWithText(text))

    private fun ComposeUiTest.invokeOnClick(node: SemanticsNodeInteraction) {
        val action =
            node.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.action ?: return
        runOnUiThread { action() }
        waitForIdle()
    }

    private fun ComposeUiTest.swipeAcross(node: SemanticsNodeInteraction) {
        node.performTouchInput { swipe(Offset(left + 4f, centerY), Offset(right - 4f, centerY)) }
        waitForIdle()
    }

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private fun same(want: Float, got: Dp, what: String) = assertEquals(want, got.value, what)

    // --- the write -------------------------------------------------------------------------------

    @Test
    fun aTapAddsOrRemovesItsKeyKeepingTheOrderAndTheLastRemovalWritesAnEmptyArray() =
        runComposeUiTest {
            val controller = controller()
            show(controller, multi())
            tap("Ham")
            assertEquals(list("cheese", "ham"), controller.toppings())
            tap("Cheese")
            assertEquals(list("ham"), controller.toppings())
            tap("Ham")
            assertEquals(list(), controller.toppings())
            tap("Ham")
            assertEquals(list("ham"), controller.toppings())
            controller.close()
        }

    // --- the event -------------------------------------------------------------------------------

    @Test
    fun aTapSendsTheEventOnceAfterTheWriteWithTheNewListInItsContext() = runComposeUiTest {
        val controller = controller()
        show(controller, multi())
        tap("Ham")
        assertEquals(listOf("changed"), controller.actions.map { it.name })
        assertEquals(list("cheese", "ham"), controller.actions.last().context["now"])
        tap("Olives")
        assertEquals(listOf("changed", "changed"), controller.actions.map { it.name })
        assertEquals(list("cheese", "ham", "olives"), controller.actions.last().context["now"])
        assertEquals("root", controller.actions.last().sourceComponentId)
        controller.close()
    }

    @Test
    fun withoutAnEventATapWritesAndSendsNothing() = runComposeUiTest {
        val controller = controller()
        show(controller, multi(onClick = false))
        tap("Ham")
        assertEquals(list("cheese", "ham"), controller.toppings())
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun aDataModelUpdateMovesTheSelectionAndSendsNoEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, multi())
        onNodeWithText("Ham").assertIsOff()
        controller.updateDataModel("/pizza/toppings", list("ham"))
        waitForIdle()
        onNodeWithText("Ham").assertIsOn()
        onNodeWithText("Cheese").assertIsOff()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    // --- bound data ------------------------------------------------------------------------------

    @Test
    fun aKeyWithNoSegmentStaysInTheListOnAWrite() = runComposeUiTest {
        val controller = controller()
        show(controller, multi(), toppings("""["zzz","cheese"]"""))
        tap("Ham")
        assertEquals(list("zzz", "cheese", "ham"), controller.toppings())
        controller.close()
    }

    @Test
    fun aDuplicateKeyShowsOnceAndAWriteDropsTheDuplicate() = runComposeUiTest {
        val controller = controller()
        val options = """[{"label":"A","value":"a"},{"label":"B","value":"b"}]"""
        show(controller, multi(options = options), toppings("""["a","a"]"""))
        onNodeWithText("A").assertIsOn()
        tap("B")
        assertEquals(list("a", "b"), controller.toppings())
        controller.close()
    }

    @Test
    fun aSingleStringReadsAsOneItemAndTheNextWriteIsAnArray() = runComposeUiTest {
        val controller = controller()
        show(controller, multi(), toppings("\"cheese\""))
        onNodeWithText("Cheese").assertIsOn()
        onNodeWithText("Ham").assertIsOff()
        tap("Ham")
        assertEquals(list("cheese", "ham"), controller.toppings())
        controller.close()
    }

    @Test
    fun aNumberAnObjectJsonNullOrNothingReadsAsNoneAndAWriteReplacesIt() = runComposeUiTest {
        for (case in listOf("5", """{"a":1}""", "null", null)) {
            val controller = controller()
            show(controller, multi(), if (case == null) "{}" else toppings(case))
            for (text in listOf("Cheese", "Ham", "Olives")) onNodeWithText(text).assertIsOff()
            tap("Cheese")
            assertEquals(list("cheese"), controller.toppings(), "case $case")
            controller.close()
        }
    }

    @Test
    fun aNonStringItemIsDroppedOnAWrite() = runComposeUiTest {
        val controller = controller()
        val options = """[{"label":"A","value":"a"},{"label":"B","value":"b"}]"""
        show(controller, multi(options = options), toppings("""["a",5]"""))
        tap("B")
        assertEquals(list("a", "b"), controller.toppings())
        controller.close()
    }

    @Test
    fun twoOptionsWithOneValueShowTogetherAndToggleTogether() = runComposeUiTest {
        val controller = controller()
        val options = """[{"label":"X","value":"v"},{"label":"Y","value":"v"}]"""
        show(controller, multi(options = options), toppings("""["v"]"""))
        onNodeWithText("X").assertIsOn()
        onNodeWithText("Y").assertIsOn()
        tap("X")
        assertEquals(list(), controller.toppings())
        onNodeWithText("X").assertIsOff()
        onNodeWithText("Y").assertIsOff()
        controller.close()
    }

    // --- a literal value
    // ---------------------------------------------------------------------------

    @Test
    fun aLiteralValueIsShownDisabledWhateverEnabledSaysAndWritesAndSendsNothing() =
        runComposeUiTest {
            for (enabled in listOf("", ""","enabled":true""")) {
                val controller = controller()
                show(
                    controller,
                    multi(value = """["cheese"]""", extra = enabled),
                    toppings("""["ham"]"""),
                )
                onNodeWithText("Cheese").assertIsOn()
                for (text in listOf("Cheese", "Ham", "Olives")) {
                    onNodeWithText(text).assertIsNotEnabled()
                    tap(text)
                    invokeOnClick(onNodeWithText(text))
                }
                assertEquals(list("ham"), controller.toppings(), "stored $enabled")
                assertEquals(emptyList(), controller.actions, "sent $enabled")
                onNodeWithText("Cheese").assertIsOn()
                controller.close()
            }
        }

    // --- enabled
    // -----------------------------------------------------------------------------------

    @Test
    fun aLiteralEnabledFalseTakesNoTapSwipeOrScreenReaderClick() = runComposeUiTest {
        val controller = controller()
        show(controller, multi(extra = ""","enabled":false"""))
        for (text in listOf("Cheese", "Ham", "Olives")) {
            onNodeWithText(text).assertIsNotEnabled()
            tap(text)
            swipeAcross(onNodeWithText(text))
            invokeOnClick(onNodeWithText(text))
        }
        assertEquals(list("cheese"), controller.toppings())
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun aBoundEnabledThatIsAbsentDisablesAndANumberAndStringFalseFollowTheTable() =
        runComposeUiTest {
            for ((path, enabled) in listOf("/none" to false, "/n" to true, "/s" to false)) {
                val controller = controller()
                show(
                    controller,
                    multi(extra = ""","enabled":{"@path":"$path"}"""),
                    """{"pizza":{"toppings":["cheese"]},"n":5,"s":"false"}""",
                )
                if (enabled) onNodeWithText("Ham").assertIsEnabled()
                else onNodeWithText("Ham").assertIsNotEnabled()
                tap("Ham")
                if (!enabled) invokeOnClick(onNodeWithText("Ham"))
                val want = if (enabled) list("cheese", "ham") else list("cheese")
                assertEquals(want, controller.toppings(), path)
                assertEquals(if (enabled) 1 else 0, controller.actions.size, path)
                controller.close()
            }
        }

    @Test
    fun aBoundEnabledFalseBlocksAndTrueAllowsTheNextTap() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            multi(extra = ""","enabled":{"@path":"/f"}"""),
            toppings("""["cheese"]"""),
        )
        onNodeWithText("Ham").assertIsNotEnabled()
        tap("Ham")
        invokeOnClick(onNodeWithText("Ham"))
        assertEquals(list("cheese"), controller.toppings())
        assertEquals(emptyList(), controller.actions)

        controller.updateDataModel("/f", JsonPrimitive(true))
        waitForIdle()
        onNodeWithText("Ham").assertIsEnabled()
        tap("Ham")
        assertEquals(list("cheese", "ham"), controller.toppings())
        assertEquals(listOf("changed"), controller.actions.map { it.name })
        controller.close()
    }

    // --- the limit
    // ---------------------------------------------------------------------------------

    @Test
    fun sevenOptionsDrawSixCheckboxesAndReportTheCutOnceByName() = runComposeUiTest {
        val reports = mutableListOf<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { reports += it }
        try {
            val options =
                (1..7).joinToString(",", "[", "]") { """{"label":"L$it","value":"v$it"}""" }
            val controller = controller()
            show(controller, multi(options = options))
            onAllNodes(hasRole(Role.Checkbox)).assertCountEquals(6)
            onNodeWithText("L6").assertExists()
            onNodeWithText("L7").assertDoesNotExist()
            assertEquals(
                listOf("AnySDUI: CupertinoMultiSegmentedControl draws the first 6 of 7 options."),
                reports,
            )
            controller.close()
        } finally {
            SduiDiagnostics.handler = previous
        }
    }

    @Test
    fun aLabelOver64CharactersIsCutToItsFirst64() = runComposeUiTest {
        val controller = controller()
        val options = """[{"label":"${"x".repeat(100)}","value":"a"},{"label":"B","value":"b"}]"""
        show(controller, multi(options = options))
        onNodeWithText("x".repeat(64)).assertExists()
        onNodeWithText("x".repeat(65)).assertDoesNotExist()
        controller.close()
    }

    // --- semantics
    // ---------------------------------------------------------------------------------

    @Test
    fun eachSegmentIsACheckboxWithItsTextAndOnOrOffThatFlipsAfterATap() = runComposeUiTest {
        val controller = controller()
        show(controller, multi())
        onAllNodes(hasRole(Role.Checkbox)).assertCountEquals(3)
        for (text in listOf("Cheese", "Ham", "Olives")) {
            onNodeWithText(text)
                .assert(hasRole(Role.Checkbox))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        }
        onNodeWithText("Cheese").assertIsOn()
        onNodeWithText("Ham").assertIsOff()
        tap("Ham")
        onNodeWithText("Ham").assertIsOn()
        tap("Cheese")
        onNodeWithText("Cheese").assertIsOff()
        controller.close()
    }

    @Test
    fun theMultiSelectCapsuleIsNotASelectableGroup() = runComposeUiTest {
        val group = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)
        val multiController = controller()
        show(multiController, multi())
        onAllNodes(group).assertCountEquals(0)
        multiController.close()
    }

    @Test
    fun theSingleSelectCapsuleIsASelectableGroupAsTheControlForTheCheckAbove() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            """{"id":"root","component":"CupertinoSegmentedControl","options":$three,"value":"cheese"}""",
        )
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
            .assertCountEquals(1)
        controller.close()
    }

    // --- geometry
    // ----------------------------------------------------------------------------------

    @Test
    fun theCellsAreOfEqualWidthAndAsTallAsTheSingleSelectControlsCells() = runComposeUiTest {
        val controller = controller()
        show(controller, multi())
        val cells = listOf("Cheese", "Ham", "Olives").map { onNodeWithText(it).getBoundsInRoot() }
        for (cell in cells) same(100f, cell.width, "cell width")
        val multiHeight = cells[0].height
        val multiTop = cells[0].top
        controller.close()

        val single = controller()
        show(
            single,
            """{"id":"root","component":"CupertinoSegmentedControl","options":$three,"value":{"@path":"/pizza/one"}}""",
            """{"pizza":{"one":"cheese"}}""",
        )
        val cell = onNodeWithText("Cheese").getBoundsInRoot()
        same(cell.height.value, multiHeight, "cell height")
        same(cell.top.value, multiTop, "cell top")
        single.close()
    }
}
