package dev.fediim.anysdui.compose.mcp

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.mcp.anysdui.generated.ComposeMcpRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import kotlin.test.Test
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/** #1209 T6: on Desktop the component draws a labelled placeholder; a refused one says why. */
@OptIn(ExperimentalTestApi::class)
class McpAppDesktopTest {

    private val catalog = CatalogValidator.fromJsonString(MCP_TEST_CATALOG)

    private fun controller() =
        SduiTestController(listOf(CatalogRegistration(ComposeMcpRenderer, catalog)))

    private fun app(vararg extra: Pair<String, kotlinx.serialization.json.JsonElement>) =
        kotlinx.serialization.json.JsonObject(
            mapOf(
                "id" to JsonPrimitive("root"),
                "component" to JsonPrimitive("McpApp"),
                "htmlContent" to JsonPrimitive("<p>hi</p>"),
            ) + extra
        )

    @Test
    fun desktopDrawsAPlaceholderNamingThePlatformAndTheReason() = runComposeUiTest {
        controller().use { controller ->
            controller.createSurface(listOf(app()))
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            onNodeWithContentDescription(
                    "MCP app unavailable on Desktop (JVM): no web view ships with this module"
                )
                .assertIsDisplayed()
        }
    }

    @Test
    fun anOverBoundListRefusesTheComponentAndNamesTheProperty() = runComposeUiTest {
        controller().use { controller ->
            val tools = JsonArray((0..MAX_ALLOWED_TOOLS).map { JsonPrimitive("t$it") })
            controller.createSurface(listOf(app("allowedTools" to tools)))
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            onNodeWithContentDescription(
                    "MCP app refused: allowedTools has more than $MAX_ALLOWED_TOOLS names"
                )
                .assertIsDisplayed()
        }
    }
}
