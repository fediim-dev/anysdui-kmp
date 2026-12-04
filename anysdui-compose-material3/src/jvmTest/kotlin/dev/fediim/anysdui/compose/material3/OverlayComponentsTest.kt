package dev.fediim.anysdui.compose.material3

import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Renders the dialog, the sheet and the menu of the overlay tier (issue #1186): the vendored
 * examples, the three `open` modes, and what closes each of them.
 */
@OptIn(ExperimentalTestApi::class)
class OverlayComponentsTest {

    private val exampleNames =
        listOf(
            "m3-alert-dialog",
            "m3-modal-bottom-sheet",
            "m3-dropdown-menu",
            "m3-dropdown-menu-item",
            "m3-tooltip-box",
            "m3-plain-tooltip",
            "m3-rich-tooltip",
            "m3-snackbar",
            "m3-snackbar-host",
        )

    private val dismissed =
        """"onDismissRequest":{"event":{"name":"dismissed","context":{"open":{"@path":"/o/open"}}}}"""

    private fun openProp(open: String?) = open?.let { "\"open\":$it," } ?: ""

    private fun dialog(open: String?, trigger: Boolean = true): List<String> =
        listOf(
            """{"id":"root","component":"M3AlertDialog",${openProp(open)}${if (trigger) "\"trigger\":\"t\"," else ""}$dismissed,"confirmButton":"ok","dismissButton":"no","text":"body"}""",
            text("t", "Open it"),
            text("body", "Really?"),
            """{"id":"ok","component":"M3TextButton","onClick":{"event":{"name":"confirmed"}},"content":["okl"]}""",
            text("okl", "Confirm"),
            """{"id":"no","component":"M3TextButton","onClick":{"event":{"name":"declined"}},"content":["nol"]}""",
            text("nol", "Cancel"),
        )

    private fun sheet(open: String?, trigger: String = "t"): List<String> =
        listOf(
            """{"id":"root","component":"M3ModalBottomSheet",${openProp(open)}"trigger":"$trigger",$dismissed,"content":["body"]}""",
            text("t", "Open it"),
            """{"id":"tb","component":"M3IconButton","onClick":{"event":{"name":"icon_clicked"}},"content":["ti"]}""",
            """{"id":"ti","component":"M3Icon","image":{"type":"icon","value":"menu"}}""",
            text("body", "Sheet body"),
        )

    private fun menu(open: String?): List<String> =
        listOf(
            """{"id":"root","component":"M3DropdownMenu",${openProp(open)}"trigger":"t",$dismissed,"content":["i1","i2"]}""",
            text("t", "Open it"),
            """{"id":"i1","component":"M3DropdownMenuItem","text":"Share","onClick":{"event":{"name":"shared"}}}""",
            """{"id":"i2","component":"M3DropdownMenuItem","text":"Off","enabled":false,"onClick":{"event":{"name":"off"}}}""",
        )

    private val bound = """{"@path":"/o/open"}"""
    private val data = mapOf("/o" to """{"open":false}""")

    private fun ComposeUiTest.tapOutside() {
        onAllRoots().onLast().performTouchInput { click(Offset(2f, 2f)) }
        waitForIdle()
    }

    private fun ComposeUiTest.onAllRoots() = onAllNodes(isRoot())

    private fun ComposeUiTest.tapScrim() {
        onNodeWithContentDescription("Close sheet").performClick()
        waitForIdle()
    }

    private class BackInput : NavigationEventInput() {
        fun sendBack() = dispatchOnBackCompleted()
    }

    private val backInput = BackInput()

    /**
     * Sends the back event the desktop window gives Escape; `pressKey(Key.Escape)` never reaches a
     * dialog layer because the test scene has no `ComposeSceneMediator` to turn the key into back.
     */
    private fun ComposeUiTest.pressEscape() {
        runOnIdle { backInput.sendBack() }
        waitForIdle()
    }

    private fun ComposeUiTest.showWithBack(
        controller: SduiTestController,
        components: List<String>,
        data: Map<String, String> = emptyMap(),
    ) {
        controller.createSurface(components.map(::json))
        data.forEach { (path, value) ->
            controller.updateDataModel(path, Json.parseToJsonElement(value))
        }
        setContent {
            val dispatcher = LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            DisposableEffect(dispatcher) {
                dispatcher.addInput(backInput)
                onDispose { dispatcher.removeInput(backInput) }
            }
            SduiTestSurface(controller)
        }
        waitForIdle()
    }

    private fun ComposeUiTest.tap(label: String) {
        onNodeWithText(label).performClick()
        waitForIdle()
    }

    private fun exampleComponents(name: String): List<String> =
        Json.parseToJsonElement(contract("compose-material3/examples/$name.json").readText())
            .jsonArray
            .map { it.jsonObject }
            .first { "updateComponents" in it }
            .getValue("updateComponents")
            .jsonObject
            .getValue("components")
            .jsonArray
            .map { it.toString() }

    // --- examples ------------------------------------------------------------------------------

    @Test
    fun everyVendoredOverlayExampleRendersWithoutErrors() {
        exampleNames.forEach { name ->
            runComposeUiTest {
                val errors = mutableListOf<String>()
                val controller = controller()
                show(controller, exampleComponents(name), renderErrors = errors)
                assertEquals(emptyList(), controller.errors, name)
                assertEquals(emptyList(), errors, name)
                controller.close()
            }
        }
    }

    // --- local mode and the trigger ------------------------------------------------------------

    @Test
    fun anUnboundDialogIsClosedAtFirstAndATapOnItsTriggerOpensIt() = runComposeUiTest {
        val controller = controller()
        show(controller, dialog(null))
        onNodeWithText("Really?").assertDoesNotExist()
        tap("Open it")
        onNodeWithText("Really?").assertIsDisplayed()
        controller.close()
    }

    @Test
    fun anUnboundSheetAndMenuOpenOnATriggerTap() = runComposeUiTest {
        val controller = controller()
        show(controller, sheet(null))
        onNodeWithText("Sheet body").assertDoesNotExist()
        tap("Open it")
        onNodeWithText("Sheet body").assertIsDisplayed()
        controller.close()
        val menuController = controller()
        show(menuController, menu(null))
        onNodeWithText("Share").assertDoesNotExist()
        tap("Open it")
        onNodeWithText("Share").assertIsDisplayed()
        menuController.close()
    }

    @Test
    fun anIconButtonTriggerOpensTheOverlayAndStillSendsItsOwnClick() = runComposeUiTest {
        val controller = controller()
        show(controller, sheet(null, trigger = "tb"))
        onNode(hasClickAction()).performClick()
        waitForIdle()
        onNodeWithText("Sheet body").assertIsDisplayed()
        assertEquals(listOf("icon_clicked"), controller.actions.map { it.name })
        controller.close()
    }

    // --- bound mode ----------------------------------------------------------------------------

    @Test
    fun aBoundDialogFollowsThePathAndAScrimTapWritesFalseThenSendsTheEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, dialog(bound, trigger = false), data)
        onNodeWithText("Really?").assertDoesNotExist()
        controller.updateDataModel("/o/open", JsonPrimitive(true))
        waitForIdle()
        onNodeWithText("Really?").assertIsDisplayed()
        tapOutside()
        assertEquals(JsonPrimitive(false), controller.value("/o/open"))
        val event = controller.actions.single()
        assertEquals("dismissed", event.name)
        // The path was written before the event was sent.
        assertEquals(JsonPrimitive(false), event.context["open"])
        onNodeWithText("Really?").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aBoundSheetFollowsThePathAndAScrimTapWritesFalseThenSendsTheEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, sheet(bound), data)
        controller.updateDataModel("/o/open", JsonPrimitive(true))
        waitForIdle()
        onNodeWithText("Sheet body").assertIsDisplayed()
        tapScrim()
        assertEquals(JsonPrimitive(false), controller.value("/o/open"))
        val event = controller.actions.single()
        assertEquals("dismissed", event.name)
        assertEquals(JsonPrimitive(false), event.context["open"])
        onNodeWithText("Sheet body").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aBoundSheetClosesWhenTheDataSaysFalse() = runComposeUiTest {
        val controller = controller()
        show(controller, sheet(bound), mapOf("/o" to """{"open":true}"""))
        onNodeWithText("Sheet body").assertIsDisplayed()
        controller.updateDataModel("/o/open", JsonPrimitive(false))
        waitForIdle()
        onNodeWithText("Sheet body").assertDoesNotExist()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun escapeOnABoundSheetWritesFalseThenSendsExactlyOneEvent() = runComposeUiTest {
        val controller = controller()
        showWithBack(controller, sheet(bound), mapOf("/o" to """{"open":true}"""))
        pressEscape()
        assertEquals(JsonPrimitive(false), controller.value("/o/open"))
        val event = controller.actions.single()
        assertEquals(JsonPrimitive(false), event.context["open"])
        onNodeWithText("Sheet body").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aBoundMenuOpensOnTheDataAndAnOutsideTapWritesFalseThenSendsTheEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, menu(bound), data)
        controller.updateDataModel("/o/open", JsonPrimitive(true))
        waitForIdle()
        onNodeWithText("Share").assertIsDisplayed()
        tapOutside()
        assertEquals(JsonPrimitive(false), controller.value("/o/open"))
        val event = controller.actions.single()
        assertEquals("dismissed", event.name)
        assertEquals(JsonPrimitive(false), event.context["open"])
        controller.close()
    }

    // --- literal mode --------------------------------------------------------------------------

    @Test
    fun aLiteralDialogStaysShownAfterAScrimTapAndSendsTheEventOnce() = runComposeUiTest {
        val controller = controller()
        show(controller, dialog("true", trigger = false))
        onNodeWithText("Really?").assertIsDisplayed()
        tapOutside()
        onNodeWithText("Really?").assertIsDisplayed()
        assertEquals(listOf("dismissed"), controller.actions.map { it.name })
        controller.close()
    }

    @Test
    fun aLiteralSheetRefusesEveryCloseAndSendsOneEventPerAttempt() = runComposeUiTest {
        val controller = controller()
        showWithBack(controller, sheet("true"))
        onNodeWithText("Sheet body").assertIsDisplayed()
        pressEscape()
        assertEquals(listOf("dismissed"), controller.actions.map { it.name })
        onNodeWithText("Sheet body").assertIsDisplayed()
        tapScrim()
        assertEquals(listOf("dismissed", "dismissed"), controller.actions.map { it.name })
        onNodeWithText("Sheet body").assertIsDisplayed()
        controller.close()
    }

    @Test
    fun aLiteralSheetResentAsFalseHidesWithoutAnEvent() = runComposeUiTest {
        // The data closes it, so the sheet's own hide is not a user close (plan 1186 S2).
        val controller = controller()
        show(controller, sheet("true"))
        onNodeWithText("Sheet body").assertIsDisplayed()
        controller.updateComponents(sheet("false").take(1).map(::json))
        waitForIdle()
        onNodeWithText("Sheet body").assertDoesNotExist()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun aLiteralMenuStaysShownAfterAnOutsideTapAndSendsTheEventOnce() = runComposeUiTest {
        val controller = controller()
        show(controller, menu("true"))
        onNodeWithText("Share").assertIsDisplayed()
        tapOutside()
        onNodeWithText("Share").assertIsDisplayed()
        assertEquals(listOf("dismissed"), controller.actions.map { it.name })
        controller.close()
    }

    @Test
    fun openAsTheStringTrueFailsValidation() = runComposeUiTest {
        val controller = controller()
        show(controller, dialog("\"true\""))
        assertTrue(controller.errors.isNotEmpty())
        controller.close()
    }

    // --- closing -------------------------------------------------------------------------------

    @Test
    fun aDialogButtonTapClosesItWithoutADismissEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, dialog(bound), mapOf("/o" to """{"open":true}"""))
        tap("Confirm")
        assertEquals(JsonPrimitive(false), controller.value("/o/open"))
        assertEquals(listOf("confirmed"), controller.actions.map { it.name })
        onNodeWithText("Really?").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aDialogDismissButtonTapClosesAnUnboundDialogWithoutADismissEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, dialog(null))
        tap("Open it")
        tap("Cancel")
        assertEquals(listOf("declined"), controller.actions.map { it.name })
        onNodeWithText("Really?").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun escapeOnAShownDialogDismissesIt() = runComposeUiTest {
        val controller = controller()
        showWithBack(controller, dialog(null))
        tap("Open it")
        pressEscape()
        onNodeWithText("Really?").assertDoesNotExist()
        assertEquals(listOf("dismissed"), controller.actions.map { it.name })
        controller.close()
    }

    @Test
    fun aMenuItemClickClosesTheMenuThenSendsItsEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, menu(null))
        tap("Open it")
        tap("Share")
        onNodeWithText("Share").assertDoesNotExist()
        assertEquals(listOf("shared"), controller.actions.map { it.name })
        controller.close()
    }

    @Test
    fun aDisabledMenuItemDoesNothing() = runComposeUiTest {
        val controller = controller()
        show(controller, menu(null))
        tap("Open it")
        tap("Off")
        onNodeWithText("Off").assertIsDisplayed()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun aTapOnTheTriggerOfAnOpenMenuClosesItOnceAndDoesNotReopenIt() = runComposeUiTest {
        val controller = controller()
        show(controller, menu(null))
        tap("Open it")
        tap("Open it")
        onNodeWithText("Share").assertDoesNotExist()
        assertEquals(listOf("dismissed"), controller.actions.map { it.name })
        controller.close()
    }

    @Test
    fun aTapOnTheTriggerOfAnOpenBoundMenuClosesItOnceAndDoesNotReopenIt() = runComposeUiTest {
        val controller = controller()
        show(controller, menu(bound), data)
        tap("Open it")
        assertEquals(JsonPrimitive(true), controller.value("/o/open"))
        tap("Open it")
        assertEquals(JsonPrimitive(false), controller.value("/o/open"))
        onNodeWithText("Share").assertDoesNotExist()
        assertEquals(listOf("dismissed"), controller.actions.map { it.name })
        controller.close()
    }

    @Test
    fun aMenuItemOutsideAMenuRendersWithoutAnError() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"M3DropdownMenuItem","text":"Alone","onClick":{"event":{"name":"alone"}}}"""
            ),
        )
        assertEquals(emptyList(), controller.errors)
        tap("Alone")
        assertEquals(listOf("alone"), controller.actions.map { it.name })
        controller.close()
    }
}
