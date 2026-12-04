package dev.fediim.anysdui.compose.material

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.material.anysdui.generated.ComposeMaterialRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * #1757: the catalog's two examples together render every registered Material 2 component with no
 * render or ingress error; a component added to the catalog without an example fails the coverage
 * test.
 */
@OptIn(ExperimentalTestApi::class)
class ComponentsRenderTest {

    // Gradle runs this module's tests from its directory; an IDE may run them from the root.
    private fun contract(path: String): File =
        listOf(File("../contract/$path"), File("contract/$path")).first { it.exists() }

    private val catalogText = contract("catalogs/compose-material-catalog.json").readText()

    private fun registration() =
        CatalogRegistration(ComposeMaterialRenderer, CatalogValidator.fromJsonString(catalogText))

    private class Example(val components: List<JsonObject>, val dataModel: JsonObject)

    /** The components and the data model of the example's messages, as one surface. */
    private fun example(name: String): Example {
        val messages =
            Json.parseToJsonElement(
                    contract("catalogs/compose-material/examples/$name.json").readText()
                )
                .jsonArray
                .map { it.jsonObject }
        val components =
            messages
                .mapNotNull { it["updateComponents"]?.jsonObject?.get("components") }
                .flatMap {
                    (it as JsonArray).map { c -> c.jsonObject }
                }
        val data = messages.mapNotNull { it["updateDataModel"]?.jsonObject }.single()
        val key = data.getValue("path").jsonPrimitive.content.removePrefix("/")
        return Example(components, JsonObject(mapOf(key to data.getValue("value"))))
    }

    private val examples = listOf("m2-task-card", "m2-signup-form")

    @Test
    fun theExamplesUseEveryRegisteredComponent() {
        val registered =
            Json.parseToJsonElement(catalogText).jsonObject.getValue("components").jsonObject.keys
        val used =
            examples
                .flatMap { example(it).components }
                .map { it.getValue("component").jsonPrimitive.content }
                .toSet()
        assertEquals(registered, used)
    }

    @Test
    fun everyExampleRendersWithoutErrors() {
        for (name in examples) {
            runComposeUiTest {
                val controller = SduiTestController(listOf(registration()))
                val example = example(name)
                controller.createSurface(example.components, example.dataModel)
                setContent { SduiTestSurface(controller) }
                waitForIdle()
                assertEquals(emptyList(), controller.errors, name)
                controller.close()
            }
        }
    }

    @Test
    fun signupButtonsSendTheirEventsAndTheCheckboxWritesItsPath() = runComposeUiTest {
        val controller = SduiTestController(listOf(registration()))
        val example = example("m2-signup-form")
        controller.createSurface(example.components, example.dataModel)
        setContent { SduiTestSurface(controller) }
        waitForIdle()

        onNodeWithText("Save draft").performClick()
        onNodeWithText("Cancel").performClick()
        onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)).performClick()
        waitForIdle()

        assertEquals(listOf("save_draft", "cancel_signup"), controller.actions.map { it.name })
        assertEquals(JsonPrimitive(true), controller.value("/signup/accepted"))
        assertEquals(emptyList(), controller.errors)
        controller.close()
    }
}
