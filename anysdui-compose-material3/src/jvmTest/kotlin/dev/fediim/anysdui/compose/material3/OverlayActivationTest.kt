package dev.fediim.anysdui.compose.material3

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * #1760: a button in an overlay's trigger or close slot runs the overlay observer once for a
 * pointer tap, Enter, Space and the accessibility click; a non-clickable trigger still opens on a
 * tap.
 */
@OptIn(ExperimentalTestApi::class)
class OverlayActivationTest {

    private var count = 0

    private fun dialog(trigger: String, enabled: Boolean = true): List<String> =
        listOf(
            """{"id":"root","component":"M3AlertDialog","trigger":"$trigger","onDismissRequest":{"event":{"name":"dismissed"}},"confirmButton":"ok","dismissButton":"no","text":"body"}""",
            text("t", "Open it"),
            """{"id":"bt","component":"M3FilledTonalButton","enabled":$enabled,"onClick":{"event":{"name":"opened"}},"content":["btl"]}""",
            text("btl", "Open btn"),
            text("body", "Really?"),
            """{"id":"ok","component":"M3TextButton","onClick":{"event":{"name":"confirmed"}},"content":["okl"]}""",
            text("okl", "Confirm"),
            """{"id":"no","component":"M3TextButton","onClick":{"event":{"name":"declined"}},"content":["nol"]}""",
            text("nol", "Cancel"),
        )

    private fun ComposeUiTest.showCounting(
        controller: SduiTestController,
        components: List<String>,
    ) {
        controller.createSurface(components.map(::json))
        setContent {
            CompositionLocalProvider(LocalActivationObserver provides { count++ }) {
                SduiTestSurface(controller)
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.press(label: String, key: Key) {
        onNodeWithText(label).requestFocus()
        onNodeWithText(label).performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.semanticsClick(label: String) {
        onNodeWithText(label).performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
    }

    private fun ComposeUiTest.tap(label: String) {
        onNodeWithText(label).performClick()
        waitForIdle()
    }

    @Test
    fun aTapOnAButtonTriggerAndOnConfirmEachRunTheObserverOnce() = runComposeUiTest {
        val controller = controller()
        showCounting(controller, dialog("bt"))
        tap("Open btn")
        assertEquals(1, count)
        onNodeWithText("Really?").assertIsDisplayed()
        tap("Confirm")
        assertEquals(2, count)
        onNodeWithText("Really?").assertDoesNotExist()
        assertEquals(1, controller.actions.count { it.name == "confirmed" })
        controller.close()
    }

    @Test
    fun enterOnAFocusedButtonTriggerOpensItAndALaterTapOnCancelCountsAgain() = runComposeUiTest {
        val controller = controller()
        showCounting(controller, dialog("bt"))
        press("Open btn", Key.Enter)
        assertEquals(1, count)
        onNodeWithText("Really?").assertIsDisplayed()
        tap("Cancel")
        assertEquals(2, count)
        onNodeWithText("Really?").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun spaceOnAFocusedButtonTriggerOpensIt() = runComposeUiTest {
        val controller = controller()
        showCounting(controller, dialog("bt"))
        press("Open btn", Key.Spacebar)
        assertEquals(1, count)
        onNodeWithText("Really?").assertIsDisplayed()
        controller.close()
    }

    @Test
    fun theAccessibilityClickOpensAndClosesTheDialog() = runComposeUiTest {
        val controller = controller()
        showCounting(controller, dialog("bt"))
        semanticsClick("Open btn")
        assertEquals(1, count)
        onNodeWithText("Really?").assertIsDisplayed()
        semanticsClick("Confirm")
        assertEquals(2, count)
        onNodeWithText("Really?").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun aTapOnANonClickableTriggerStillOpensTheDialogOnce() = runComposeUiTest {
        val controller = controller()
        showCounting(controller, dialog("t"))
        tap("Open it")
        assertEquals(1, count)
        onNodeWithText("Really?").assertIsDisplayed()
        controller.close()
    }

    @Test
    fun aDisabledButtonTriggerIgnoresTheKeyboardButStillOpensOnATap() = runComposeUiTest {
        val controller = controller()
        showCounting(controller, dialog("bt", enabled = false))
        onNodeWithText("Open btn").assertIsNotEnabled()
        onNodeWithText("Open btn").performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals(0, count)
        onNodeWithText("Really?").assertDoesNotExist()
        tap("Open btn")
        assertEquals(1, count)
        onNodeWithText("Really?").assertIsDisplayed()
        controller.close()
    }
}
