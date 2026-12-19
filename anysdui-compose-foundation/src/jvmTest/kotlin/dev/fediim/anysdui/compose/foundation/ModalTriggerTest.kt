package dev.fediim.anysdui.compose.foundation

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.FixtureTransport
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** #1578: a Modal opens from a tap on its trigger, whether the trigger is a Button or a Text. */
@OptIn(ExperimentalTestApi::class)
class ModalTriggerTest {

    private fun component(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    private val body = component("""{"id": "body", "component": "Text", "text": "Dialog body"}""")

    private fun surface(trigger: List<JsonObject>): Pair<SurfaceHost, FixtureTransport> {
        val transport = FixtureTransport(emptyList())
        val host = SurfaceHost(transport = transport)
        host.apply(
            CreateSurface(
                "s",
                components =
                    listOf(
                        component(
                            """{"id": "root", "component": "Modal", "trigger": "trigger", "content": "body"}"""
                        ),
                        body,
                    ) + trigger,
            )
        )
        return host to transport
    }

    private val buttonTrigger =
        listOf(
            component(
                """{"id": "trigger", "component": "Button", "child": "label", "action": {"event": {"name": "open_it"}}}"""
            ),
            component("""{"id": "label", "component": "Text", "text": "Open"}"""),
        )

    @Test
    fun aClickOnAButtonTriggerSendsItsActionOnceAndOpensTheContent() = runComposeUiTest {
        val (host, transport) = surface(buttonTrigger)
        setContent {
            SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
        }
        onNodeWithText("Dialog body").assertDoesNotExist()

        onNodeWithText("Open").performClick()
        waitForIdle()

        assertEquals(
            listOf("open_it"),
            transport.sentMessages.filterIsInstance<Action>().map { it.name },
        )
        onNodeWithText("Dialog body").assertExists()
    }

    @Test
    fun aClickOnATextTriggerStillOpensTheContent() = runComposeUiTest {
        val (host, _) =
            surface(listOf(component("""{"id": "trigger", "component": "Text", "text": "Show"}""")))
        setContent {
            SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
        }

        onNodeWithText("Show").performClick()
        waitForIdle()

        onNodeWithText("Dialog body").assertExists()
    }

    @Test
    fun closeDismissesTheContent() = runComposeUiTest {
        val (host, _) =
            surface(listOf(component("""{"id": "trigger", "component": "Text", "text": "Show"}""")))
        setContent {
            SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
        }
        onNodeWithText("Show").performClick()
        waitForIdle()

        onNodeWithText("Close").performClick()
        waitForIdle()

        onNodeWithText("Dialog body").assertDoesNotExist()
    }
}
