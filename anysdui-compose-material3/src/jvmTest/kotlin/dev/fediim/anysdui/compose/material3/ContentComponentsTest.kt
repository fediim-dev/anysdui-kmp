package dev.fediim.anysdui.compose.material3

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.fediim.anysdui.compose.material3.anysdui.generated.ComposeMaterial3Renderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Renders the content-tier components (issue #1184): the vendored examples, the two-way chips, the
 * list item's click, the badge sizes and the segmented rows.
 */
@OptIn(ExperimentalTestApi::class)
class ContentComponentsTest {

    // Gradle runs this module's tests from its directory; an IDE may run them from the root.
    private fun contract(path: String): File =
        listOf(File("../contract/catalogs/$path"), File("contract/catalogs/$path")).first {
            it.exists()
        }

    private fun controller() =
        SduiTestController(
            listOf(
                CatalogRegistration(
                    ComposeMaterial3Renderer,
                    CatalogValidator.fromJsonString(
                        contract("compose-material3-catalog.json").readText()
                    ),
                )
            )
        )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun ComposeUiTest.show(
        controller: SduiTestController,
        components: List<String>,
        data: Map<String, String> = emptyMap(),
        renderErrors: MutableList<String>? = null,
    ) {
        controller.createSurface(components.map(::json))
        data.forEach { (path, value) ->
            controller.updateDataModel(path, Json.parseToJsonElement(value))
        }
        setContent {
            if (renderErrors == null) SduiTestSurface(controller)
            else SduiTestSurface(controller) { _, error -> renderErrors += error.message.orEmpty() }
        }
        waitForIdle()
    }

    private val label = """{"id":"l","component":"Text","text":"Label"}"""

    private val exampleNames =
        listOf(
            "m3-list-item",
            "m3-assist-chip",
            "m3-filter-chip",
            "m3-input-chip",
            "m3-suggestion-chip",
            "m3-badge",
            "m3-badged-box",
            "m3-vertical-divider",
            "m3-single-choice-segmented-row",
            "m3-multi-choice-segmented-row",
            "m3-segmented-button",
        )

    @Test
    fun everyVendoredExampleRendersWithoutErrors() {
        for (name in exampleNames) {
            runComposeUiTest {
                val messages =
                    Json.parseToJsonElement(
                            contract("compose-material3/examples/$name.json").readText()
                        )
                        .jsonArray
                        .map { it.jsonObject }
                val components =
                    messages
                        .first { "updateComponents" in it }
                        .getValue("updateComponents")
                        .jsonObject
                        .getValue("components")
                        .jsonArray
                        .map { it.jsonObject }
                val controller = controller()
                controller.createSurface(components)
                messages
                    .filter { "updateDataModel" in it }
                    .map { it.getValue("updateDataModel").jsonObject }
                    .forEach {
                        controller.updateDataModel(
                            (it.getValue("path") as JsonPrimitive).content,
                            it.getValue("value"),
                        )
                    }
                setContent { SduiTestSurface(controller) }
                waitForIdle()
                assertEquals(emptyList(), controller.errors, name)
                onNodeWithText("Error rendering component", substring = true).assertDoesNotExist()
                controller.close()
            }
        }
    }

    @Test
    fun filterChipClickWritesTheOppositeBoolean() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"M3FilterChip","value":{"@path":"/filters/unread"},"label":"l"}""",
                label,
            ),
            mapOf("/filters" to """{"unread":false}"""),
        )
        onNodeWithText("Label").performClick()
        waitForIdle()
        assertEquals(JsonPrimitive(true), controller.value("/filters/unread"))
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun filterChipOnClickEventFollowsTheWrite() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"M3FilterChip","value":{"@path":"/filters/unread"},"onClick":{"event":{"name":"filter_changed"}},"label":"l"}""",
                label,
            ),
            mapOf("/filters" to """{"unread":false}"""),
        )
        onNodeWithText("Label").performClick()
        waitForIdle()
        assertEquals(JsonPrimitive(true), controller.value("/filters/unread"))
        assertEquals("filter_changed", controller.actions.single().name)
        controller.close()
    }

    @Test
    fun filterChipWithALiteralValueChangesNothingAndSendsNoAction() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"M3FilterChip","value":false,"onClick":{"event":{"name":"filter_changed"}},"label":"l"}""",
                label,
            ),
        )
        onNodeWithText("Label").performClick()
        waitForIdle()
        assertEquals(emptyList(), controller.actions)
        assertEquals(emptyList(), controller.errors)
        controller.close()
    }

    private fun chipSendsItsEvent(type: String) = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"$type","onClick":{"event":{"name":"chip_clicked"}},"label":"l"}""",
                label,
            ),
        )
        onNodeWithText("Label").performClick()
        waitForIdle()
        val action = controller.actions.single()
        assertEquals("chip_clicked", action.name)
        assertEquals("root", action.sourceComponentId)
        controller.close()
    }

    @Test fun assistChipClickSendsItsEvent() = chipSendsItsEvent("M3AssistChip")

    @Test fun suggestionChipClickSendsItsEvent() = chipSendsItsEvent("M3SuggestionChip")

    @Test fun inputChipClickSendsItsEvent() = chipSendsItsEvent("M3InputChip")

    @Test
    fun listItemWithAClickableOpSendsItsEvent() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"M3ListItem","headlineContent":"l","modifier":[{"type":"clickable","action":{"event":{"name":"open_item"}}}]}""",
                label,
            ),
        )
        onNodeWithText("Label").performClick()
        waitForIdle()
        assertEquals("open_item", controller.actions.single().name)
        controller.close()
    }

    @Test
    fun badgeWithoutContentIsTheSmallDotAndWithContentIsLarger() {
        var dot = 0f
        runComposeUiTest {
            val controller = controller()
            show(controller, listOf("""{"id":"root","component":"M3Badge"}"""))
            // BadgeTokens.Size, material3 1.12.0-alpha03
            onRoot().assertWidthIsEqualTo(6.dp).assertHeightIsEqualTo(6.dp)
            dot = onRoot().getBoundsInRoot().height.value
            controller.close()
        }
        runComposeUiTest {
            val controller = controller()
            show(
                controller,
                listOf(
                    """{"id":"root","component":"M3Badge","content":"l"}""",
                    """{"id":"l","component":"Text","text":"3"}""",
                ),
            )
            // BadgeTokens.LargeSize is 16 dp
            assertTrue(onRoot().getBoundsInRoot().height.value >= 16f)
            assertTrue(onRoot().getBoundsInRoot().height.value > dot)
            controller.close()
        }
    }

    // --- segmented rows ------------------------------------------------------------------------

    private fun rowComponents(row: String, value: String) =
        listOf(
            """{"id":"root","component":"$row","value":$value,"content":["day","week"]}""",
            """{"id":"day","component":"M3SegmentedButton","key":"day","label":"day_l"}""",
            """{"id":"day_l","component":"Text","text":"Day"}""",
            """{"id":"week","component":"M3SegmentedButton","key":"week","onClick":{"event":{"name":"week_picked"}},"label":"week_l"}""",
            """{"id":"week_l","component":"Text","text":"Week"}""",
        )

    @Test
    fun singleRowClickWritesTheKeyThenSendsTheButtonEvent() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            rowComponents("M3SingleChoiceSegmentedButtonRow", """{"@path":"/view/mode"}"""),
            mapOf("/view" to """{"mode":"day"}"""),
        )
        onNodeWithText("Week").performClick()
        waitForIdle()
        assertEquals(JsonPrimitive("week"), controller.value("/view/mode"))
        assertEquals("week_picked", controller.actions.single().name)
        controller.close()
    }

    @Test
    fun multiRowClickTogglesTheKeyInTheList() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"M3MultiChoiceSegmentedButtonRow","value":{"@path":"/pizza/toppings"},"content":["cheese","ham"]}""",
                """{"id":"cheese","component":"M3SegmentedButton","key":"cheese","label":"cheese_l"}""",
                """{"id":"cheese_l","component":"Text","text":"Cheese"}""",
                """{"id":"ham","component":"M3SegmentedButton","key":"ham","label":"ham_l"}""",
                """{"id":"ham_l","component":"Text","text":"Ham"}""",
            ),
            mapOf("/pizza" to """{"toppings":["cheese"]}"""),
        )
        onNodeWithText("Ham").performClick()
        waitForIdle()
        assertEquals(
            JsonArray(listOf(JsonPrimitive("cheese"), JsonPrimitive("ham"))),
            controller.value("/pizza/toppings"),
        )
        onNodeWithText("Cheese").performClick()
        waitForIdle()
        assertEquals(JsonArray(listOf(JsonPrimitive("ham"))), controller.value("/pizza/toppings"))
        controller.close()
    }

    @Test
    fun rowWithALiteralValueDisablesItsButtons() = runComposeUiTest {
        val controller = controller()
        show(controller, rowComponents("M3SingleChoiceSegmentedButtonRow", "\"day\""))
        onNodeWithText("Week").performClick()
        waitForIdle()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    private fun unvalidatingValidator(): SduiValidator =
        object : SduiValidator {
            override val supportedCatalogIds: List<String> =
                listOf(ComposeMaterial3Renderer.catalogId)

            override fun validateComponent(
                componentJson: JsonObject,
                surfaceId: String,
                componentIndex: Int?,
                defaultCatalogId: String?,
            ): List<A2uiError.Validation> = emptyList()

            override fun validateTree(
                components: List<JsonObject>,
                surfaceId: String,
                mode: ValidationMode,
                defaultCatalogId: String?,
            ): ValidationResult =
                ValidationResult(isValid = true, validComponents = components, errors = emptyList())
        }

    @Test
    fun buttonOutsideARowShowsTheErrorNamingTheRows() = runComposeUiTest {
        val components =
            listOf(
                json("""{"id":"root","component":"M3SegmentedButton","key":"day","label":"l"}"""),
                json(label),
            )
        val validator =
            CatalogValidator.fromJsonString(contract("compose-material3-catalog.json").readText())
        val strict = validator.validateTree(components, "test", ValidationMode.STRICT)
        assertFalse(strict.isValid)
        assertEquals(emptyList(), strict.validComponents)
        val parentError = strict.errors.single()
        assertEquals(A2uiError.UNALLOWED_PARENT, parentError.code)
        assertEquals("/components/0", parentError.path)

        val host =
            SurfaceHost(
                validator = unvalidatingValidator(),
                validationMode = ValidationMode.LENIENT,
            )
        val renderErrors = mutableListOf<String>()
        host.apply(
            CreateSurface("test", ComposeMaterial3Renderer.catalogId, components = components)
        )
        setContent {
            SduiSurface(
                host = host,
                surfaceId = "test",
                renderer = ComposeMaterial3Renderer,
                errorComponent = { _, error -> renderErrors += error.message.orEmpty() },
            )
        }
        waitForIdle()
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertTrue(renderErrors.single().contains("M3SingleChoiceSegmentedButtonRow"))
        assertTrue(renderErrors.single().contains("M3MultiChoiceSegmentedButtonRow"))
        host.coroutineScope.cancel()
    }

    @Test
    fun buttonNotListedByItsRowShowsTheError() = runComposeUiTest {
        val components =
            listOf(
                json(
                    """{"id":"root","component":"M3SingleChoiceSegmentedButtonRow","value":{"@path":"/view/mode"},"content":["wrap"]}"""
                ),
                json("""{"id":"wrap","component":"Row","children":["day"]}"""),
                json("""{"id":"day","component":"M3SegmentedButton","key":"day","label":"l"}"""),
                json(label),
            )
        val validator =
            CatalogValidator.fromJsonString(contract("compose-material3-catalog.json").readText())
        val strict = validator.validateTree(components, "test", ValidationMode.STRICT)
        assertFalse(strict.isValid)
        assertEquals(emptyList(), strict.validComponents)
        assertEquals(2, strict.errors.size)
        val childError = strict.errors.single { it.code == A2uiError.UNALLOWED_CHILD }
        assertEquals("/components/0/content/0", childError.path)
        val parentError = strict.errors.single { it.code == A2uiError.UNALLOWED_PARENT }
        assertEquals("/components/2", parentError.path)

        val host =
            SurfaceHost(
                validator = unvalidatingValidator(),
                validationMode = ValidationMode.LENIENT,
            )
        val renderErrors = mutableListOf<String>()
        host.apply(
            CreateSurface(
                "test",
                ComposeMaterial3Renderer.catalogId,
                components = components,
                dataModel = json("""{"view":{"mode":"day"}}"""),
            )
        )
        setContent {
            SduiSurface(
                host = host,
                surfaceId = "test",
                renderer = ComposeMaterial3Renderer,
                errorComponent = { _, error -> renderErrors += error.message.orEmpty() },
            )
        }
        waitForIdle()
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertTrue(renderErrors.single().contains("M3SingleChoiceSegmentedButtonRow"))
        host.coroutineScope.cancel()
    }
}
