package dev.fediim.anysdui.compose.material3

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive

/** Renders the modal drawer of the navigation tier (issue #1185): its three `open` modes. */
@OptIn(ExperimentalTestApi::class)
class DrawerComponentsTest {

    private fun drawer(open: String?, content: String = "body"): List<String> =
        listOf(
            """{"id":"root","component":"M3ModalNavigationDrawer",${open?.let { "\"open\":$it," } ?: ""}"onDismissRequest":{"event":{"name":"dismissed","context":{"open":{"@path":"/nav/open"}}}},"drawerContent":"sheet","content":"$content"}""",
            """{"id":"sheet","component":"M3ModalDrawerSheet","value":{"@path":"/nav/page"},"content":["item"]}""",
            """{"id":"item","component":"M3NavigationDrawerItem","key":"inbox","label":"Inbox"}""",
            text("body", "Page"),
            """{"id":"bar","component":"M3TopAppBar","title":"t","navigationIcon":"n"}""",
            text("t", "Heading"),
            """{"id":"n","component":"M3Icon","image":{"type":"icon","value":"menu"}}""",
        )

    private fun ComposeUiTest.tapScrim() {
        onNodeWithContentDescription("Close navigation menu").performClick()
        waitForIdle()
    }

    @Test
    fun unboundDrawerStartsClosedOpensOnTheNavigationIconAndClosesOnAnItem() = runComposeUiTest {
        val controller = controller()
        show(controller, drawer(null, content = "bar"), mapOf("/nav" to """{"page":"x"}"""))
        onNodeWithText("Inbox").assertIsNotDisplayed()
        onRoot().performTouchInput { click(Offset(16f, 32f)) }
        waitForIdle()
        onNodeWithText("Inbox").assertIsDisplayed()
        onNodeWithText("Inbox").performClick()
        waitForIdle()
        onNodeWithText("Inbox").assertIsNotDisplayed()
        assertEquals(JsonPrimitive("inbox"), controller.value("/nav/page"))
        controller.close()
    }

    @Test
    fun boundDrawerFollowsThePathAndAScrimTapWritesFalseThenSendsTheDismissEvent() =
        runComposeUiTest {
            val controller = controller()
            show(
                controller,
                drawer("""{"@path":"/nav/open"}"""),
                mapOf("/nav" to """{"open":false,"page":"x"}"""),
            )
            onNodeWithText("Inbox").assertIsNotDisplayed()
            controller.updateDataModel("/nav/open", JsonPrimitive(true))
            waitForIdle()
            onNodeWithText("Inbox").assertIsDisplayed()
            tapScrim()
            assertEquals(JsonPrimitive(false), controller.value("/nav/open"))
            val dismissed = controller.actions.single()
            assertEquals("dismissed", dismissed.name)
            // The path was written before the event was sent.
            assertEquals(JsonPrimitive(false), dismissed.context["open"])
            onNodeWithText("Inbox").assertIsNotDisplayed()
            controller.close()
        }

    @Test
    fun literalOpenStaysOpenAfterAScrimTapAndOnlySendsTheDismissEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, drawer("true"))
        onNodeWithText("Inbox").assertIsDisplayed()
        tapScrim()
        onNodeWithText("Inbox").assertIsDisplayed()
        assertEquals("dismissed", controller.actions.single().name)
        controller.close()
    }

    @Test
    fun anItemClickOnAnUnboundDrawerSendsNoDismissEvent() = runComposeUiTest {
        val controller = controller()
        show(controller, drawer(null, content = "bar"), mapOf("/nav" to """{"page":"x"}"""))
        onRoot().performTouchInput { click(Offset(16f, 32f)) }
        waitForIdle()
        onNodeWithText("Inbox").performClick()
        waitForIdle()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun openAsTheStringTrueFailsValidation() = runComposeUiTest {
        val controller = controller()
        show(controller, drawer("\"true\""))
        assertTrue(controller.errors.isNotEmpty())
        controller.close()
    }
}
