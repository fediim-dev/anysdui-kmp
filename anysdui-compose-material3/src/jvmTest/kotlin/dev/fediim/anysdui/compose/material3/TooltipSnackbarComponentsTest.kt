package dev.fediim.anysdui.compose.material3

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.material3.anysdui.generated.ComposeMaterial3Renderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Renders the tooltips and the snackbars of the overlay tier (issue #1186): long press, the
 * persistent rich tooltip, the misplaced error, the stateless snackbar and the host that owns its
 * state.
 */
@OptIn(ExperimentalTestApi::class)
class TooltipSnackbarComponentsTest {

    private fun tooltipBox(tooltip: String): List<String> =
        listOf(
            """{"id":"root","component":"M3TooltipBox","tooltip":"tip","content":"save"}""",
            tooltip,
            text("save", "Save"),
            """{"id":"act","component":"M3TextButton","onClick":{"event":{"name":"learn"}},"content":["actl"]}""",
            text("actl", "Learn more"),
        )

    private val plain = """{"id":"tip","component":"M3PlainTooltip","text":"Save the file"}"""

    private val rich =
        """{"id":"tip","component":"M3RichTooltip","title":"Sync","text":"Keeps files the same.","action":"act"}"""

    private fun ComposeUiTest.longPressSave() {
        onNodeWithText("Save").performTouchInput { longClick() }
        waitForIdle()
    }

    // --- tooltips ------------------------------------------------------------------------------

    @Test
    fun aLongPressOnTheContentShowsThePlainTooltip() = runComposeUiTest {
        val controller = controller()
        show(controller, tooltipBox(plain))
        onNodeWithText("Save the file").assertDoesNotExist()
        longPressSave()
        onNodeWithText("Save the file").assertIsDisplayed()
        assertEquals(emptyList(), controller.errors)
        controller.close()
    }

    @Test
    fun aRichTooltipWithAnActionStaysUntilATapOutside() = runComposeUiTest {
        val controller = controller()
        show(controller, tooltipBox(rich))
        longPressSave()
        onNodeWithText("Keeps files the same.").assertIsDisplayed()
        onNodeWithText("Learn more").assertIsDisplayed()
        mainClock.advanceTimeBy(30_000)
        waitForIdle()
        onNodeWithText("Keeps files the same.").assertIsDisplayed()
        onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(2f, 2f)) }
        waitForIdle()
        onNodeWithText("Keeps files the same.").assertDoesNotExist()
        controller.close()
    }

    private fun unvalidatingValidator(catalogId: String): SduiValidator =
        object : SduiValidator {
            override val supportedCatalogIds: List<String> = listOf(catalogId)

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
    fun tooltipsOutsideABoxShowTheMisplacedError() = runComposeUiTest {
        val validator =
            CatalogValidator.fromJsonString(contract("compose-material3-catalog.json").readText())
        listOf(
                """{"id":"root","component":"M3PlainTooltip","text":"Alone"}""" to "M3PlainTooltip",
                """{"id":"root","component":"M3RichTooltip","text":"Alone"}""" to "M3RichTooltip",
            )
            .forEach { (node, name) ->
                val components = listOf(json(node))
                val strict = validator.validateTree(components, "test", ValidationMode.STRICT)
                assertFalse(strict.isValid, name)
                assertEquals(emptyList(), strict.validComponents, name)
                val parentError = strict.errors.single()
                assertEquals(A2uiError.UNALLOWED_PARENT, parentError.code, name)
                assertEquals("/components/0", parentError.path, name)

                val host =
                    SurfaceHost(
                        validator = unvalidatingValidator(ComposeMaterial3Renderer.catalogId),
                        validationMode = ValidationMode.LENIENT,
                    )
                val renderErrors = mutableListOf<String>()
                host.apply(
                    CreateSurface(
                        "test",
                        ComposeMaterial3Renderer.catalogId,
                        components = components,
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
                assertEquals(emptyList(), host.emittedErrors.toList(), name)
                assertTrue(
                    renderErrors.single().contains("$name must be the tooltip of an M3TooltipBox"),
                    renderErrors.toString(),
                )
                host.coroutineScope.cancel()
            }
    }

    // --- snackbar ------------------------------------------------------------------------------

    @Test
    fun aSnackbarDrawsItsMessageAndActionAndAnActionClickSendsOnAction() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"M3Snackbar","message":"Deleted","actionLabel":"Undo","onAction":{"event":{"name":"undo"}}}"""
            ),
        )
        onNodeWithText("Deleted").assertIsDisplayed()
        onNodeWithText("Undo").performClick()
        waitForIdle()
        assertEquals(listOf("undo"), controller.actions.map { it.name })
        controller.close()
    }

    // --- snackbar host -------------------------------------------------------------------------

    private fun host(extra: String = ""): List<String> =
        listOf(
            """{"id":"root","component":"M3SnackbarHost","message":{"@path":"/snack/message"},"onDismiss":{"event":{"name":"dismissed","context":{"message":{"@path":"/snack/message"}}}},"onAction":{"event":{"name":"acted","context":{"message":{"@path":"/snack/message"}}}}$extra}"""
        )

    private val empty = mapOf("/snack" to """{"message":""}""")

    private fun ComposeUiTest.write(controller: SduiTestController, message: String) {
        controller.updateDataModel("/snack/message", JsonPrimitive(message))
        waitForIdle()
    }

    @Test
    fun aMessageWrittenToThePathShowsAndAfterTheTimeoutThePathIsClearedThenOnDismissFires() =
        runComposeUiTest {
            val controller = controller()
            show(controller, host(), empty)
            onNodeWithText("Saved").assertDoesNotExist()
            write(controller, "Saved")
            onNodeWithText("Saved").assertIsDisplayed()
            mainClock.advanceTimeBy(10_000)
            waitForIdle()
            onNodeWithText("Saved").assertDoesNotExist()
            assertEquals(JsonPrimitive(""), controller.value("/snack/message"))
            val event = controller.actions.single()
            assertEquals("dismissed", event.name)
            // The path was cleared before the event was sent.
            assertEquals(JsonPrimitive(""), event.context["message"])
            controller.close()
        }

    @Test
    fun anActionClickClearsThePathThenSendsOnAction() = runComposeUiTest {
        val controller = controller()
        show(controller, host(""","actionLabel":"Undo""""), empty)
        write(controller, "Saved")
        onNodeWithText("Undo").performClick()
        waitForIdle()
        assertEquals(JsonPrimitive(""), controller.value("/snack/message"))
        val event = controller.actions.single()
        assertEquals("acted", event.name)
        assertEquals(JsonPrimitive(""), event.context["message"])
        onNodeWithText("Saved").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun anEmptyMessageShowsNothingAndSendsNothing() = runComposeUiTest {
        val controller = controller()
        show(controller, host(), empty)
        mainClock.advanceTimeBy(10_000)
        waitForIdle()
        assertEquals(emptyList(), controller.actions)
        assertEquals(emptyList(), controller.errors)
        controller.close()
    }

    @Test
    fun aSecondMessageReplacesTheFirstAndTheReplacedOneDoesNotClearThePath() = runComposeUiTest {
        val controller = controller()
        show(controller, host(), empty)
        write(controller, "First")
        onNodeWithText("First").assertIsDisplayed()
        write(controller, "Second")
        onNodeWithText("Second").assertIsDisplayed()
        onNodeWithText("First").assertDoesNotExist()
        assertEquals(JsonPrimitive("Second"), controller.value("/snack/message"))
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }
}
