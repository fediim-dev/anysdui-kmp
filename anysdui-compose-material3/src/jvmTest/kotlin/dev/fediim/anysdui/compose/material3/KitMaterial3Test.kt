package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.material3.anysdui.generated.ComposeMaterial3Renderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** #479: the test kit stubs material3 components by name and by id. */
@OptIn(ExperimentalTestApi::class)
class KitMaterial3Test {

    // Gradle runs this module's tests from its directory; an IDE may run them from the root.
    private fun registration() =
        CatalogRegistration(
            ComposeMaterial3Renderer,
            CatalogValidator.fromJsonString(
                listOf(
                        File("../contract/catalogs/compose-material3-catalog.json"),
                        File("contract/catalogs/compose-material3-catalog.json"),
                    )
                    .first { it.exists() }
                    .readText()
            ),
        )

    private fun json(vararg components: String): List<JsonObject> = components.map {
        Json.parseToJsonElement(it) as JsonObject
    }

    @Test
    fun idStubWinsOverNameStubAndClickSendsTheAction() = runComposeUiTest {
        val controller = SduiTestController(listOf(registration()))
        controller.stubByComponent("Text") { node -> BasicText("name:${node.id}") }
        controller.stubById("l2") { BasicText("by-id") }
        controller.createSurface(
            json(
                """{"id":"root","component":"Button","action":{"event":{"name":"message_contact"}},"child":"col"}""",
                """{"id":"col","component":"Column","children":["l1","l2"]}""",
                """{"id":"l1","component":"Text","text":"one"}""",
                """{"id":"l2","component":"Text","text":"two"}""",
            )
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()

        onNodeWithText("name:l1").assertExists()
        onNodeWithText("by-id").assertExists()
        onNodeWithText("name:l2").assertDoesNotExist()
        assertEquals(emptyList(), controller.errors)

        onNodeWithText("by-id").performClick()
        waitForIdle()

        val action = controller.actions.single()
        assertEquals("message_contact", action.name)
        assertEquals("root", action.sourceComponentId)

        controller.close()
        assertFalse(controller.host.coroutineScope.isActive)
    }

    @Test
    fun aSwitchWithALabelAndADescriptionKeepsItsToggleState() = runComposeUiTest {
        // #1179: the description joins the label instead of replacing the On/Off state.
        val controller = SduiTestController(listOf(registration()))
        controller.createSurface(
            json(
                """{"id":"root","component":"M3Switch","value":{"@path":"/settings/darkMode"},"accessibility":{"label":"Dark mode","description":"Turns on the dark theme"}}"""
            ),
            Json.parseToJsonElement("""{"settings":{"darkMode":false}}""") as JsonObject,
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)

        val node = onNodeWithContentDescription("Dark mode, Turns on the dark theme")
        node.assertIsOff()
        node.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        node.performClick()
        waitForIdle()
        assertEquals(JsonPrimitive(true), controller.value("/settings/darkMode"))
        node.assertIsOn()
        controller.close()
    }
}
