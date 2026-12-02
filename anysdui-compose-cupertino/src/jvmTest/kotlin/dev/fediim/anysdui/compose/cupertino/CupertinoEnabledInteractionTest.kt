package dev.fediim.anysdui.compose.cupertino

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1471: `enabled: false` stops every input path of the four controls that take it (tap, drag and
 * accessibility action); no `enabled` is today's behaviour; a literal `value` stays disabled
 * whatever `enabled` says.
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoEnabledInteractionTest {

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
        vararg components: String,
        data: String = "{}",
    ) {
        controller.createSurface(components.map(::json), json(data))
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)
    }

    private fun enabledPart(enabled: String?) =
        if (enabled == null) "" else ""","enabled":$enabled"""

    private fun switch(enabled: String? = null, value: String = """{"@path":"/s/on"}""") =
        """{"id":"root","component":"CupertinoSwitch","label":"Wi-Fi","value":$value${enabledPart(enabled)}}"""

    private fun segments(enabled: String? = null, value: String = """{"@path":"/s/range"}""") =
        """{"id":"root","component":"CupertinoSegmentedControl","options":[{"label":"Day","value":"day"},{"label":"Week","value":"week"},{"label":"Month","value":"month"}],"value":$value${enabledPart(enabled)}}"""

    private fun slider(enabled: String? = null, value: String = """{"@path":"/s/volume"}""") =
        """{"id":"root","component":"CupertinoSlider","value":$value,"min":0,"max":100${enabledPart(enabled)}}"""

    private fun button(enabled: String? = null) =
        """{"id":"root","component":"CupertinoButton","label":"Go","onClick":{"event":{"name":"go"}}${enabledPart(enabled)}}"""

    private val data = """{"s":{"on":true,"range":"day","volume":40},"form":{"ok":false}}"""

    private val hasRange = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    /** Runs the node's accessibility click, when the node defines one. */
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

    private fun ComposeUiTest.tap(node: SemanticsNodeInteraction) {
        node.performTouchInput { click() }
        waitForIdle()
    }

    private fun SduiTestController.assertUnchanged() {
        assertEquals(JsonPrimitive(true), value("/s/on"))
        assertEquals(JsonPrimitive("day"), value("/s/range"))
        assertEquals(JsonPrimitive(40), value("/s/volume"))
    }

    // --- T7: enabled false blocks every path ---------------------------------------------------

    @Test
    fun aDisabledSwitchTakesNoTapDragOrAccessibilityAction() = runComposeUiTest {
        val controller = controller()
        show(controller, switch(enabled = "false"), data = data)
        val node = onNodeWithText("Wi-Fi")
        node.assertIsNotEnabled()
        tap(node)
        swipeAcross(node)
        invokeOnClick(node)
        controller.assertUnchanged()
        controller.close()
    }

    @Test
    fun aDisabledSegmentedControlTakesNoTapDragOrAccessibilityAction() = runComposeUiTest {
        val controller = controller()
        show(controller, segments(enabled = "false"), data = data)
        val node = onNodeWithText("Month")
        node.assertIsNotEnabled()
        tap(node)
        swipeAcross(node)
        invokeOnClick(node)
        controller.assertUnchanged()
        controller.close()
    }

    @Test
    fun aDisabledSliderTakesNoTapDragOrAccessibilityAction() = runComposeUiTest {
        val controller = controller()
        show(controller, slider(enabled = "false"), data = data)
        val node = onNode(hasRange)
        node.assertIsNotEnabled()
        node.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetProgress))
        tap(node)
        swipeAcross(node)
        invokeOnClick(node)
        controller.assertUnchanged()
        controller.close()
    }

    @Test
    fun aDisabledButtonSendsNothingOnTapOrAccessibilityAction() = runComposeUiTest {
        val controller = controller()
        show(controller, button(enabled = "false"))
        val node = onNodeWithText("Go")
        node.assertIsNotEnabled()
        tap(node)
        invokeOnClick(node)
        assertEquals(emptyList(), controller.actions.map { it.name })
        controller.close()
    }

    // --- T8: no enabled is today's behaviour ---------------------------------------------------

    private fun ComposeUiTest.assertEnabledAndWrites(enabled: String?) {
        val controller = controller()
        show(controller, switch(enabled), data = data)
        onNodeWithText("Wi-Fi").assertIsEnabled()
        tap(onNodeWithText("Wi-Fi"))
        assertEquals(JsonPrimitive(false), controller.value("/s/on"))
        controller.close()

        val segmentController = controller()
        show(segmentController, segments(enabled), data = data)
        onNodeWithText("Month").assertIsEnabled()
        tap(onNodeWithText("Month"))
        assertEquals(JsonPrimitive("month"), segmentController.value("/s/range"))
        segmentController.close()

        val sliderController = controller()
        show(sliderController, slider(enabled), data = data)
        onNode(hasRange).assertIsEnabled()
        swipeAcross(onNode(hasRange))
        assertEquals(JsonPrimitive(100.0), sliderController.value("/s/volume"))
        sliderController.close()

        val buttonController = controller()
        show(buttonController, button(enabled))
        onNodeWithText("Go").assertIsEnabled()
        tap(onNodeWithText("Go"))
        assertEquals(listOf("go"), buttonController.actions.map { it.name })
        buttonController.close()
    }

    @Test
    fun withoutEnabledEachControlIsEnabledAndWrites() = runComposeUiTest {
        assertEnabledAndWrites(null)
    }

    @Test
    fun enabledTrueIsTheSameAsNoEnabled() = runComposeUiTest { assertEnabledAndWrites("true") }

    @Test
    fun aLiteralValueWithEnabledTrueIsNotEnabledAndWritesNothing() = runComposeUiTest {
        val controller = controller()
        show(controller, switch("true", value = "true"), data = data)
        onNodeWithText("Wi-Fi").assertIsNotEnabled()
        tap(onNodeWithText("Wi-Fi"))
        controller.assertUnchanged()
        controller.close()

        val segmentController = controller()
        show(segmentController, segments("true", value = "\"week\""), data = data)
        onNodeWithText("Month").assertIsNotEnabled()
        tap(onNodeWithText("Month"))
        segmentController.assertUnchanged()
        segmentController.close()

        val sliderController = controller()
        show(sliderController, slider("true", value = "40"), data = data)
        onNode(hasRange).assertIsNotEnabled()
        swipeAcross(onNode(hasRange))
        sliderController.assertUnchanged()
        sliderController.close()
    }

    // --- T9: a bound enabled -------------------------------------------------------------------

    private fun ComposeUiTest.switchWithBoundEnabled(ok: JsonElement?): SduiTestController {
        val controller = controller()
        val form = if (ok == null) "{}" else """{"ok":$ok}"""
        show(
            controller,
            switch(enabled = """{"@path":"/form/ok"}"""),
            data = """{"s":{"on":true},"form":$form}""",
        )
        return controller
    }

    @Test
    fun aBoundEnabledFalseBlocksAndTrueAllowsTheNextTapWithoutRecreation() = runComposeUiTest {
        val controller = switchWithBoundEnabled(JsonPrimitive(false))
        tap(onNodeWithText("Wi-Fi"))
        assertEquals(JsonPrimitive(true), controller.value("/s/on"))

        controller.updateDataModel("/form/ok", JsonPrimitive(true))
        waitForIdle()
        onNodeWithText("Wi-Fi").assertIsEnabled()
        tap(onNodeWithText("Wi-Fi"))
        assertEquals(JsonPrimitive(false), controller.value("/s/on"))
        controller.close()
    }

    @Test
    fun anAbsentOrNotTrueBoundEnabledDisables() = runComposeUiTest {
        for (case in listOf(null, JsonPrimitive("x"))) {
            val controller = switchWithBoundEnabled(case)
            onNodeWithText("Wi-Fi").assertIsNotEnabled()
            tap(onNodeWithText("Wi-Fi"))
            assertEquals(JsonPrimitive(true), controller.value("/s/on"), "case $case")
            controller.close()
        }
    }

    @Test
    fun aBoundEnabledStringFalseDisables() = runComposeUiTest {
        val controller = switchWithBoundEnabled(JsonPrimitive("false"))
        onNodeWithText("Wi-Fi").assertIsNotEnabled()
        tap(onNodeWithText("Wi-Fi"))
        assertEquals(JsonPrimitive(true), controller.value("/s/on"))
        controller.close()
    }

    @Test
    fun aDisabledButtonAsAlertTriggerSendsNothingYetTheAlertStillOpens() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            """{"id":"root","component":"CupertinoAlertDialog","trigger":"delete_button","title":"Delete note?","message":"This cannot be undone.","confirmLabel":"Sure","onConfirm":{"event":{"name":"delete_confirmed"}}}""",
            """{"id":"delete_button","component":"CupertinoButton","label":"Delete","enabled":false,"onClick":{"event":{"name":"delete_tapped"}}}""",
        )
        tap(onNodeWithText("Delete"))
        assertEquals(emptyList(), controller.actions.map { it.name })
        onNodeWithText("Delete note?").assertExists()
        controller.close()
    }
}
