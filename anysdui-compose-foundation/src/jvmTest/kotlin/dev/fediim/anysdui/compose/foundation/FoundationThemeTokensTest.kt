package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * #2013, #2014: a foundation surface draws with the host's Material 3 theme. The A2UI components
 * declare no colour or typography token properties, so the token-resolution cases moved to the
 * validation module's token-set tests.
 */
@OptIn(ExperimentalTestApi::class)
class FoundationThemeTokensTest {

    /** The built-in token sets of the catalog id, not the committed types file. */
    private fun foundation() =
        CatalogRegistration(
            ComposeFoundationRenderer,
            CatalogValidator.fromJsonString(vendoredCatalog("compose-foundation-catalog.json")),
        )

    private fun json(vararg components: String): List<JsonObject> = components.map {
        Json.parseToJsonElement(it) as JsonObject
    }

    @Test
    fun aTextDrawsWithTheHostMaterialThemeTypography() = runComposeUiTest {
        val controller = SduiTestController(listOf(foundation()))
        controller.createSurface(json("""{"id":"root","component":"Text","text":"Themed"}"""))
        setContent {
            MaterialTheme(typography = Typography(bodyMedium = TextStyle(fontSize = 33.sp))) {
                SduiTestSurface(controller)
            }
        }
        waitForIdle()

        assertEquals(emptyList(), controller.errors)
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText("Themed")
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action!!
            .invoke(layouts)
        assertEquals(33.sp, layouts.single().layoutInput.style.fontSize)
        controller.close()
    }

    @Test
    fun theGeneratedResolverReadsTheHostMaterialTheme() = runComposeUiTest {
        val primary = Color(0xFF123456)
        val title = TextStyle(fontSize = 33.sp)
        var color: Color? = null
        var typography: TextStyle? = null
        var unknown: Color? = null
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(primary = primary),
                typography = Typography(titleMedium = title),
            ) {
                color = ComposeFoundationRenderer.resolveColor("primary")
                typography = ComposeFoundationRenderer.resolveTypography("titleMedium")
                // Not a token: the resolver reports it and falls back to Unspecified.
                unknown = ComposeFoundationRenderer.resolveColor("darkGray")
            }
        }
        waitForIdle()
        assertEquals(primary, color)
        assertEquals(title, typography)
        assertEquals(Color.Unspecified, unknown)
    }
}
