package dev.fediim.anysdui.runtime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel

/** #1959: SduiPreviewSurface renders raw JSON messages and refuses what a STRICT host refuses. */
@OptIn(ExperimentalTestApi::class)
class PreviewSurfaceTest {

    private fun contract(path: String): File =
        listOf(File("../contract/$path"), File("contract/$path")).first { it.exists() }

    private val registrations: List<CatalogRegistration<CatalogRenderer>> =
        listOf(
            CatalogRegistration(
                ComposeFoundationRenderer,
                CatalogValidator.fromJsonString(
                    contract("catalogs/compose-foundation-catalog.json").readText()
                ),
            )
        )

    private val catalogId = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"

    private val create =
        """{"version":"1.0","createSurface":{"surfaceId":"s","catalogId":"$catalogId"}}"""

    private fun components(component: String, text: String) =
        """{"version":"1.0","updateComponents":{"surfaceId":"s","components":[""" +
            """{"id":"root","component":"$component","text":$text}]}}"""

    private val bound = components("Text", """{"@path":"/greeting"}""")

    private fun data(value: String) =
        """{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"/greeting","value":"$value"}}"""

    @Test
    fun rendersTheDataModelText() = runComposeUiTest {
        setContent { SduiPreviewSurface(registrations, listOf(create, bound, data("Hello"))) }
        onNodeWithText("Hello").assertExists()
    }

    @Test
    fun withoutCreateSurfaceThrows() {
        val e =
            assertFailsWith<IllegalArgumentException> {
                runComposeUiTest { setContent { SduiPreviewSurface(registrations, listOf(bound)) } }
            }
        assertTrue("createSurface message is required" in e.message.orEmpty(), e.message)
    }

    @Test
    fun refusalNamesTheCodeStrictApplyEmits() {
        val unknown = components("NoSuchComponent", "\"x\"")
        val reference = SurfaceHost(registrations)
        try {
            reference.apply(A2uiJson.decodeFromString(A2uiMessageSerializer, create))
            reference.apply(A2uiJson.decodeFromString(A2uiMessageSerializer, unknown))
            val code = reference.emittedErrors.first().code
            val e =
                assertFailsWith<IllegalArgumentException> {
                    previewSurfaceHost(registrations, listOf(create, unknown))
                }
            assertTrue(code in e.message.orEmpty(), e.message)
        } finally {
            reference.coroutineScope.cancel()
        }
    }

    @Test
    fun changedMessagesReplaceTheText() = runComposeUiTest {
        var messages by mutableStateOf(listOf(create, bound, data("Old")))
        setContent { SduiPreviewSurface(registrations, messages) }
        onNodeWithText("Old").assertExists()
        messages = listOf(create, bound, data("New"))
        waitForIdle()
        onNodeWithText("New").assertExists()
        onNodeWithText("Old").assertDoesNotExist()
    }

    @Test
    fun malformedMessageNamesItsIndex() {
        val e =
            assertFailsWith<IllegalArgumentException> {
                previewSurfaceHost(registrations, listOf(create, "{not json"))
            }
        assertTrue("Message 1" in e.message.orEmpty(), e.message)
        assertTrue("does not decode" in e.message.orEmpty(), e.message)
    }
}
