package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.LocalUrlHandOffTimeSource
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.FunctionRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * #520: a real click on the generated basic `Button` whose action is `openUrl` shows the
 * destination host, and the link opens once, only when the user confirms.
 */
class OpenUrlClickTest {

    private fun ImageComposeScene.nodes(): List<SemanticsNode> = semanticsOwners.flatMap {
        it.getAllSemanticsNodes(mergingEnabled = false)
    }

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun SemanticsNode.click() {
        val onClick =
            assertNotNull(
                config.getOrNull(SemanticsActions.OnClick)?.action,
                "the node has no click action",
            )
        onClick()
    }

    @Test
    fun aClickOnAnOpenUrlButtonShowsTheHostAndOpensOnceOnConfirmation() {
        val opened = mutableListOf<String>()
        val host =
            SurfaceHost(functionRegistry = FunctionRegistry.default(urlOpener = { opened += it }))
        host.apply(
            CreateSurface(
                "s",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Button")
                            put("child", "label")
                            putJsonObject("action") {
                                putJsonObject("functionCall") {
                                    put("@call", "openUrl")
                                    putJsonObject("args") {
                                        put("url", "https://example.com/pricing")
                                    }
                                }
                            }
                        },
                        buildJsonObject {
                            put("id", "label")
                            put("component", "Text")
                            put("text", JsonPrimitive("Pricing"))
                        },
                    ),
            )
        )
        assertEquals(emptyList(), host.emittedErrors.toList())

        val clock = TestTimeSource()
        val scene =
            ImageComposeScene(400, 300, Density(1f), Dispatchers.Unconfined) {
                CompositionLocalProvider(LocalUrlHandOffTimeSource provides clock) {
                    MaterialTheme {
                        SduiSurface(
                            host = host,
                            surfaceId = "s",
                            renderer = ComposeFoundationRenderer,
                        )
                    }
                }
            }
        try {
            scene.render(0)
            assertTrue(
                scene.nodes().none { node -> node.texts().any { "example.com" in it } },
                "no prompt before the click",
            )

            scene.nodes().single { it.config.getOrNull(SemanticsActions.OnClick) != null }.click()
            scene.render(16_000_000)
            scene.render(32_000_000)

            assertTrue(opened.isEmpty(), "the click alone opens nothing")
            val prompt = scene.nodes()
            assertTrue(
                prompt.any { node -> node.texts().any { "example.com" in it } },
                "the prompt shows the host: ${prompt.flatMap { it.texts() }}",
            )
            assertTrue(
                prompt.none { node -> node.texts().any { "pricing" in it } },
                "the prompt shows only the host",
            )

            // The second click of a double click lands here: "Open" ignores it for the first half
            // second.
            clock += 499.milliseconds
            prompt.single { "Open" in it.texts() }.click()
            assertTrue(opened.isEmpty(), "Open is not armed at 499 ms")
            clock += 1.milliseconds
            scene.nodes().single { "Open" in it.texts() }.click()
            scene.render(48_000_000)

            assertEquals(listOf("https://example.com/pricing"), opened)
            assertTrue(
                scene.nodes().none { node -> node.texts().any { "example.com" in it } },
                "the prompt is gone",
            )
        } finally {
            scene.close()
            host.coroutineScope.cancel()
        }
    }
}
