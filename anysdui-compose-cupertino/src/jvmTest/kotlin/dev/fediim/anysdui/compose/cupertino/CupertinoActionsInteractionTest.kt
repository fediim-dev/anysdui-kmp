package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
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
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1479: the floating button and the three chip styles run their one action, expose one button to
 * screen readers, keep their form in a parent, and take no input while `enabled` is false.
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoActionsInteractionTest {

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

    /** Shows [components] in a [width] x [height] dp parent that the test owns. */
    private fun ComposeUiTest.show(
        controller: SduiTestController,
        vararg components: String,
        data: String = DATA,
        width: Dp = 300.dp,
        height: Dp = 200.dp,
    ) {
        controller.createSurface(components.map(::json), json(data))
        setContent {
            Box(Modifier.size(width, height).testTag("host")) { SduiTestSurface(controller) }
        }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)
    }

    private fun same(want: Float, got: Dp, what: String) = assertEquals(want, got.value, what)

    private fun enabledPart(enabled: String?) =
        if (enabled == null) "" else ""","enabled":$enabled"""

    private fun fab(label: String = "\"Add\"", extra: String = "") =
        """{"id":"root","component":"CupertinoFloatingButton","label":$label,"onClick":{"event":{"name":"go"}}$extra}"""

    private fun chip(style: String, label: String = "\"Reply\"", extra: String = "") =
        """{"id":"root","component":"CupertinoChip","style":"$style","label":$label,"onClick":{"event":{"name":"go"}}$extra}"""

    private val styles = listOf("assist", "input", "suggestion")

    /** Every form that takes a tap: its component JSON for an `enabled` part, and its text. */
    private val forms: List<Triple<String, (String?) -> String, String>> =
        listOf(Triple("floating button", { e: String? -> fab(extra = enabledPart(e)) }, "Add")) +
            styles.map { style ->
                Triple(
                    "$style chip",
                    { e: String? -> chip(style, extra = enabledPart(e)) },
                    "Reply",
                )
            }

    private val hasButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
    private val hasOnClick = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)

    private fun ComposeUiTest.tap(node: SemanticsNodeInteraction) {
        node.performTouchInput { click() }
        waitForIdle()
    }

    /** Runs the node's accessibility click, when the node defines one. */
    private fun ComposeUiTest.invokeOnClick(node: SemanticsNodeInteraction) {
        val action =
            node.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.action ?: return
        runOnUiThread { action() }
        waitForIdle()
    }

    private fun SduiTestController.sent() = actions.map { it.name }

    // --- the action ------------------------------------------------------------------------------

    @Test
    fun aMouseClickOneDpFromAChipsCornerSendsNothingAndOneAtTheCentreSendsOnce() =
        runComposeUiTest {
            for (style in styles) {
                val controller = controller()
                show(controller, chip(style))
                onNodeWithText("Reply").performMouseInput {
                    click(Offset(1.dp.toPx(), 1.dp.toPx()))
                }
                waitForIdle()
                assertEquals(emptyList(), controller.sent(), "$style corner")
                onNodeWithText("Reply").performMouseInput { click(center) }
                waitForIdle()
                assertEquals(listOf("go"), controller.sent(), "$style centre")
                controller.close()
            }
        }

    @Test
    fun aFloatingButtonCalledFromKotlinOutsideASurfaceDrawsTheIconSlotAndDescribesItByTheLabel() =
        runComposeUiTest {
            setContent {
                CupertinoFloatingButton("Add", {})
                CupertinoFloatingButton("Star", {}, icon = { BasicText("glyph") })
            }
            waitForIdle()
            onNodeWithText("Add").assertDoesNotExist()
            onNodeWithContentDescription("Add").assertExists()
            onNodeWithText("Star").assertDoesNotExist()
            onNodeWithText("glyph").assertExists()
        }

    @Test
    fun aChipWithoutStyleSendsItsEventOnce() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            """{"id":"root","component":"CupertinoChip","label":"Reply","onClick":{"event":{"name":"go"}}}""",
        )
        tap(onNodeWithText("Reply"))
        assertEquals(listOf("go"), controller.sent())
        controller.close()
    }

    @Test
    fun aTapOneDpFromTheFloatingButtonsCornerSendsNothingAndATapAtTheCentreSendsOnce() =
        runComposeUiTest {
            val controller = controller()
            show(controller, fab())
            onNodeWithText("Add").performTouchInput { click(Offset(1.dp.toPx(), 1.dp.toPx())) }
            waitForIdle()
            assertEquals(emptyList(), controller.sent(), "corner")
            tap(onNodeWithText("Add"))
            assertEquals(listOf("go"), controller.sent(), "centre")
            controller.close()
        }

    @Test
    fun aTapAndAScreenReaderClickEachSendTheNamedEventOnceFromTheRoot() = runComposeUiTest {
        for ((name, component, text) in forms) {
            val controller = controller()
            show(controller, component(null))
            tap(onNodeWithText(text))
            assertEquals(listOf("go"), controller.sent(), "$name tap")
            assertEquals("root", controller.actions.single().sourceComponentId, "$name source")
            invokeOnClick(onNodeWithText(text))
            assertEquals(listOf("go", "go"), controller.sent(), "$name semantics click")
            controller.close()
        }
    }

    // --- the floating button's form --------------------------------------------------------------

    @Test
    fun theFloatingButtonIs56DpSquareAtTheTopLeftOfItsParentWithAnyLabel() = runComposeUiTest {
        for (label in listOf("\"Add\"", "\"${"w".repeat(100)}\"")) {
            val controller = controller()
            show(controller, fab(label))
            val host = onNodeWithTag("host").getBoundsInRoot()
            val button = onAllNodes(hasButton)
            button.assertCountEquals(1)
            val bounds = button[0].getBoundsInRoot()
            same(host.left.value, bounds.left, "left $label")
            same(host.top.value, bounds.top, "top $label")
            same(56f, bounds.width, "width $label")
            same(56f, bounds.height, "height $label")
            controller.close()
        }
    }

    @Test
    fun aFloatingButtonWithoutAnIconIsAButtonNamedByItsLabel() = runComposeUiTest {
        val controller = controller()
        show(controller, fab())
        onNodeWithText("Add").assert(hasButton).assert(hasOnClick)
        onAllNodes(hasButton).assertCountEquals(1)
        controller.close()
    }

    @Test
    fun aFloatingButtonWithAnIconDrawsNoLabelAndIsDescribedByIt() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            fab(extra = ""","icon":"b""""),
            """{"id":"b","component":"CupertinoBadge"}""",
        )
        onNodeWithText("Add").assertDoesNotExist()
        onNodeWithContentDescription("Add").assert(hasButton).assert(hasOnClick)
        onAllNodes(hasButton).assertCountEquals(1)
        tap(onNodeWithContentDescription("Add"))
        assertEquals(listOf("go"), controller.sent())
        controller.close()
    }

    // --- the chip's form -------------------------------------------------------------------------

    @Test
    fun aChipIs32DpTallAndNarrowerThanItsParentWithAShortLabel() = runComposeUiTest {
        for (style in styles) {
            val controller = controller()
            show(controller, chip(style))
            val bounds = onNodeWithText("Reply").getBoundsInRoot()
            same(32f, bounds.height, "$style height")
            assertTrue(bounds.width.value < 300f - 40f, "$style filled its parent: ${bounds.width}")
            controller.close()
        }
    }

    @Test
    fun aChipWithALongLabelStaysInsideAnEightyDpParent() = runComposeUiTest {
        for (style in styles) {
            val controller = controller()
            show(controller, chip(style, "\"${"w".repeat(100)}\""), width = 80.dp)
            val bounds = onAllNodes(hasButton)[0].getBoundsInRoot()
            assertTrue(bounds.right.value <= 80f, "$style right edge ${bounds.right}")
            same(32f, bounds.height, "$style height")
            controller.close()
        }
    }

    @Test
    fun eachChipStyleIsOneButtonWithOneClickActionAndItsLabelAsText() = runComposeUiTest {
        for (style in styles) {
            val controller = controller()
            show(controller, chip(style))
            onAllNodes(hasButton).assertCountEquals(1)
            onAllNodes(hasOnClick).assertCountEquals(1)
            onNodeWithText("Reply").assert(hasButton).assert(hasOnClick)
            controller.close()
        }
    }

    @Test
    fun aTapOnTheInputChipsMarkSendsTheOneEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, chip("input"))
        // The mark is 16 dp wide and ends 8 dp before the chip's right edge.
        onNodeWithText("Reply").performTouchInput {
            click(Offset(right - 16.dp.toPx(), centerY))
        }
        waitForIdle()
        assertEquals(listOf("go"), controller.sent())
        controller.close()
    }

    // --- enabled ---------------------------------------------------------------------------------

    @Test
    fun withoutEnabledAndWithEnabledTrueEachFormIsEnabledAndSends() = runComposeUiTest {
        for ((name, component, text) in forms) {
            for (enabled in listOf(null, "true")) {
                val controller = controller()
                show(controller, component(enabled))
                onNodeWithText(text).assertIsEnabled()
                tap(onNodeWithText(text))
                assertEquals(listOf("go"), controller.sent(), "$name enabled=$enabled")
                controller.close()
            }
        }
    }

    @Test
    fun aLiteralEnabledFalseTakesNoTapAndNoScreenReaderClickOnEachForm() = runComposeUiTest {
        for ((name, component, text) in forms) {
            val controller = controller()
            show(controller, component("false"))
            onNodeWithText(text).assertIsNotEnabled()
            tap(onNodeWithText(text))
            invokeOnClick(onNodeWithText(text))
            assertEquals(emptyList(), controller.sent(), name)
            controller.close()
        }
    }

    @Test
    fun aBoundEnabledFalseBlocksAndTrueAllowsTheNextTapWithoutRecreation() = runComposeUiTest {
        for ((name, component, text) in forms) {
            val controller = controller()
            show(
                controller,
                component("""{"@path":"/form/ok"}"""),
                data = """{"form":{"ok":false}}""",
            )
            onNodeWithText(text).assertIsNotEnabled()
            tap(onNodeWithText(text))
            invokeOnClick(onNodeWithText(text))
            assertEquals(emptyList(), controller.sent(), "$name blocked")

            controller.updateDataModel("/form/ok", JsonPrimitive(true))
            waitForIdle()
            onNodeWithText(text).assertIsEnabled()
            tap(onNodeWithText(text))
            assertEquals(listOf("go"), controller.sent(), "$name allowed")
            controller.close()
        }
    }

    @Test
    fun anAbsentOrNotTrueBoundEnabledDisablesAndSendsNothing() = runComposeUiTest {
        for ((name, component, text) in forms) {
            for (path in listOf("/none", "/x")) {
                val controller = controller()
                show(controller, component("""{"@path":"$path"}"""))
                onNodeWithText(text).assertIsNotEnabled()
                tap(onNodeWithText(text))
                assertEquals(emptyList(), controller.sent(), "$name $path")
                controller.close()
            }
        }
    }

    @Test
    fun aBoundEnabledStringFalseDisablesEachForm() = runComposeUiTest {
        for ((name, component, text) in forms) {
            val controller = controller()
            show(controller, component("""{"@path":"/f"}"""), data = """{"f":"false"}""")
            onNodeWithText(text).assertIsNotEnabled()
            tap(onNodeWithText(text))
            assertEquals(emptyList(), controller.sent(), name)
            controller.close()
        }
    }

    // --- a label bound to JSON null
    // ----------------------------------------------------------------

    @Test
    fun aLabelBoundToJsonNullDrawsTheWordNullWithoutAnEmittedError() = runComposeUiTest {
        val nullLabel = """{"@path":"/z"}"""
        for (component in listOf(fab(nullLabel)) + styles.map { chip(it, nullLabel) }) {
            val controller = controller()
            show(controller, component)
            onNodeWithText("null").assertExists()
            controller.close()
        }
    }

    private companion object {
        const val DATA = """{"z":null,"x":"x"}"""
    }
}
