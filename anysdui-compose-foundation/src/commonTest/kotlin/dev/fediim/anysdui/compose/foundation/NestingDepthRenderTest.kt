package dev.fediim.anysdui.compose.foundation

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.MAX_COMPONENT_NESTING_DEPTH
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * #508: a surface as deep as the render depth limit composes, measures and lays out its leaf, on
 * each target this module tests, not only on the JVM where the headless id-only tests run. Skipped
 * on Kotlin/JS ([IgnoreOnJs]); which targets it has run on is in
 * docs/reference/protocol/messages.md.
 */
@OptIn(ExperimentalTestApi::class)
class NestingDepthRenderTest {

    // The three components the chain uses, with the properties it sets; the vendored catalog file
    // cannot be read on the browser and iOS targets.
    private val catalog =
        """{"catalogId":"${ComposeFoundationRenderer.catalogId}","components":{
        "Column":{"type":"object","properties":{"component":{"const":"Column"},"children":{"type":"array","items":{"type":"string"}}},"required":["component","children"]},
        "Card":{"type":"object","properties":{"component":{"const":"Card"},"child":{"type":"string"}},"required":["component","child"]},
        "Text":{"type":"object","properties":{"component":{"const":"Text"},"text":{"type":"string"}},"required":["component","text"]}}}"""

    /**
     * A chain of [MAX_COMPONENT_NESTING_DEPTH] + 1 components (that many levels below the root):
     * Column and Card alternating from `root`, then a `Text` leaf at the limit.
     */
    private fun chainAtTheLimit(): List<JsonObject> {
        val containers = MAX_COMPONENT_NESTING_DEPTH
        val ids = List(containers) { if (it == 0) "root" else "c$it" } + "leaf"
        return List(containers) { i ->
            val child = ids[i + 1]
            val json =
                if (i % 2 == 0) """{"id":"${ids[i]}","component":"Column","children":["$child"]}"""
                else """{"id":"${ids[i]}","component":"Card","child":"$child"}"""
            Json.parseToJsonElement(json) as JsonObject
        } +
            (Json.parseToJsonElement("""{"id":"leaf","component":"Text","text":"deepest"}""")
                as JsonObject)
    }

    @Test
    @IgnoreOnJs
    fun aChainAtTheDepthLimitDrawsItsLeaf() = runComposeUiTest {
        val controller =
            SduiTestController(
                listOf(
                    CatalogRegistration(
                        ComposeFoundationRenderer,
                        CatalogValidator.fromJsonString(catalog),
                    )
                )
            )
        controller.createSurface(chainAtTheLimit())
        setContent { SduiTestSurface(controller) }
        waitForIdle()

        assertEquals(emptyList(), controller.errors)
        onNodeWithText("deepest").assertExists()
    }
}
