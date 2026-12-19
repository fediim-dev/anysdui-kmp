package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.compose.material3.anysdui.generated.ComposeMaterial3Renderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #479: the test kit drives the foundation catalog. These are the sample tests of the issue's
 * definition of done; they also pin that the kit leaves catalog routing and resource resolution as
 * production has them.
 */
@OptIn(ExperimentalTestApi::class)
class KitFoundationTest {

    // Gradle runs this module's tests from its directory; an IDE may run them from the root.
    private fun catalog(name: String): String =
        listOf(File("../contract/catalogs/$name"), File("contract/catalogs/$name"))
            .first { it.exists() }
            .readText()

    private fun foundation() =
        CatalogRegistration(
            ComposeFoundationRenderer,
            CatalogValidator.fromJsonString(catalog("compose-foundation-catalog.json")),
        )

    private fun material3() =
        CatalogRegistration(
            ComposeMaterial3Renderer,
            CatalogValidator.fromJsonString(catalog("compose-material3-catalog.json")),
        )

    private fun json(vararg components: String): List<JsonObject> = components.map {
        Json.parseToJsonElement(it) as JsonObject
    }

    private val redBackgroundAndPadding =
        """[{"type":"background","color":{"type":"color","value":"#FF0000"}},{"type":"padding","all":16}"""

    @Test
    fun containerWithStubbedChildClickSendsTheExactAction() = runComposeUiTest {
        val controller = SduiTestController(listOf(foundation()))
        controller.stubById("card") { BasicText("stubbed card") }
        controller.createSurface(
            json(
                """{"id":"root","component":"Box","modifier":$redBackgroundAndPadding,{"type":"clickable","action":{"event":{"name":"open","context":{"room":{"@path":"/room"}}}}}],"children":["card"]}""",
                """{"id":"card","component":"Text","text":"real card"}""",
            ),
            dataModel = buildJsonObject { put("room", "A1") },
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()

        onNodeWithText("stubbed card").assertExists()
        onNodeWithText("real card").assertDoesNotExist()
        assertEquals(emptyList(), controller.errors)
        assertEquals(Color.Red, onRoot().captureToImage().toPixelMap()[1, 1])

        onNodeWithText("stubbed card").performClick()
        waitForIdle()

        val sent = controller.actions.single()
        assertEquals(
            Action(
                name = "open",
                surfaceId = "test",
                sourceComponentId = "root",
                timestamp = sent.timestamp,
                context = buildJsonObject { put("room", "A1") },
            ),
            sent,
        )
        assertTrue(
            Regex("""^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(\.\d+)?Z$""").matches(sent.timestamp),
            sent.timestamp,
        )
        controller.close()
    }

    @Test
    fun dataModelUpdateChangesRenderedText() = runComposeUiTest {
        val controller = SduiTestController(listOf(foundation()))
        controller.createSurface(
            json("""{"id":"root","component":"Text","text":{"@path":"/greeting"}}"""),
            dataModel = buildJsonObject { put("greeting", "Hello") },
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        onNodeWithText("Hello").assertExists()

        controller.updateDataModel("/greeting", JsonPrimitive("Bye"))
        waitForIdle()

        onNodeWithText("Bye").assertExists()
        onNodeWithText("Hello").assertDoesNotExist()
        assertEquals(JsonPrimitive("Bye"), controller.value("/greeting"))
        assertNull(controller.value("/missing"))
        controller.close()
    }

    @Test
    fun renderErrorFailsTheTestWithTheComponentIdAndTheMessage() {
        val cycle =
            json(
                """{"id":"root","component":"Box","children":["loop"]}""",
                """{"id":"loop","component":"Box","children":["root"]}""",
            )
        val failure =
            assertFailsWith<AssertionError> {
                runComposeUiTest {
                    val controller = SduiTestController(listOf(foundation()))
                    controller.createSurface(cycle)
                    setContent { SduiTestSurface(controller) }
                    waitForIdle()
                }
            }
        val message = failure.message.orEmpty()
        assertTrue("component 'root'" in message, message)
        assertTrue("Reference cycle" in message, message)
    }

    @Test
    fun renderErrorHandlerReplacesTheFailure() = runComposeUiTest {
        val seen = mutableListOf<String>()
        val controller = SduiTestController(listOf(foundation()))
        controller.createSurface(
            json(
                """{"id":"root","component":"Box","children":["loop"]}""",
                """{"id":"loop","component":"Box","children":["root"]}""",
            )
        )
        setContent { SduiTestSurface(controller, onRenderError = { id, _ -> seen += id }) }
        waitForIdle()

        assertTrue("root" in seen, seen.toString())
        controller.close()
    }

    @Test
    fun invalidComponentIsReplacedAtIngressAndDoesNotFailTheSurface() = runComposeUiTest {
        val controller = SduiTestController(listOf(foundation()))
        controller.createSurface(
            json(
                """{"id":"root","component":"Box","children":["bad"]}""",
                """{"id":"bad","component":"Text"}""",
            )
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()

        onNodeWithText("[Error: Invalid component bad]").assertExists()
        // The path indexes the message's components: `bad` is the second.
        val error = controller.errors.single() as A2uiError.Validation
        assertEquals("/components/1/text", error.path)
        assertEquals("missing_field", error.detailCode)
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun stubForAnotherCatalogAndTheRedBackgroundHoldWithSeveralRegistrations() = runComposeUiTest {
        val registrations: List<CatalogRegistration<CatalogRenderer>> =
            listOf(foundation(), material3())
        val controller = SduiTestController(registrations)
        controller.stubByComponent("M3Snackbar") { node ->
            BasicText("stub:${node.id}")
        }
        controller.createSurface(
            json(
                """{"id":"root","component":"Box","modifier":$redBackgroundAndPadding],"children":["m3"]}""",
                """{"id":"m3","component":"M3Snackbar","message":"real","catalogId":"${ComposeMaterial3Renderer.catalogId}"}""",
            )
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()

        onNodeWithText("stub:m3").assertExists()
        onNodeWithText("real").assertDoesNotExist()
        assertEquals(Color.Red, onRoot().captureToImage().toPixelMap()[1, 1])
        controller.close()
    }
}
