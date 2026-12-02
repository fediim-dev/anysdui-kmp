package dev.fediim.anysdui.compose.markdown

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.compose.markdown.anysdui.generated.ComposeMarkdownRenderer
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.LocalUrlHandOffTimeSource
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * #1640: the Markdown component validates under STRICT, renders its example, and hands a link off
 * through `openUrl`: the prompt names only the host and the link opens once, after confirmation.
 */
class MarkdownComponentTest {

    private fun contract(path: String): File =
        listOf(File("../contract/catalogs/$path"), File("contract/catalogs/$path")).first {
            it.exists()
        }

    private fun strictHost(urlOpener: (String) -> Unit = {}): SurfaceHost =
        SurfaceHost(
            registrations =
                listOf(
                    CatalogRegistration(
                        ComposeMarkdownRenderer,
                        CatalogValidator.fromJsonString(
                            contract("compose-markdown-catalog.json").readText()
                        ),
                    )
                ),
            validationMode = ValidationMode.STRICT,
            functionRegistry = FunctionRegistry.default(urlOpener = urlOpener),
        )

    private fun markdown(text: String): CreateSurface =
        CreateSurface(
            "s",
            ComposeMarkdownRenderer.catalogId,
            components =
                listOf(
                    buildJsonObject {
                        put("id", "root")
                        put("component", "Markdown")
                        put("text", text)
                    }
                ),
        )

    private fun ImageComposeScene.nodes(): List<SemanticsNode> = semanticsOwners.flatMap {
        it.getAllSemanticsNodes(mergingEnabled = false)
    }

    private fun SemanticsNode.annotated(): List<AnnotatedString> =
        config.getOrNull(SemanticsProperties.Text).orEmpty()

    private fun SemanticsNode.texts(): List<String> = annotated().map { it.text }

    private fun SemanticsNode.click() {
        val onClick =
            assertNotNull(
                config.getOrNull(SemanticsActions.OnClick)?.action,
                "the node has no click action",
            )
        onClick()
    }

    private fun List<SemanticsNode>.clickable() = filter {
        it.config.getOrNull(SemanticsActions.OnClick) != null
    }

    private fun show(host: SurfaceHost, clock: TestTimeSource = TestTimeSource()) =
        ImageComposeScene(400, 400, Density(1f), Dispatchers.Unconfined) {
            CompositionLocalProvider(LocalUrlHandOffTimeSource provides clock) {
                MaterialTheme {
                    SduiSurface(host = host, surfaceId = "s", renderer = ComposeMarkdownRenderer)
                }
            }
        }

    @Test
    fun theExampleRendersWithNoErrors() {
        val host = strictHost()
        val example =
            Json.parseToJsonElement(
                contract("compose-markdown/examples/markdown-release-notes.json").readText()
            )
        example.jsonArray.forEach {
            host.apply(A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, it))
        }
        assertEquals(emptyList(), host.emittedErrors.toList())
        val scene =
            ImageComposeScene(400, 600, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme {
                    SduiSurface(
                        host = host,
                        surfaceId = "notes",
                        renderer = ComposeMarkdownRenderer,
                    )
                }
            }
        try {
            scene.render(0)
            assertTrue(scene.nodes().any { "Release 2.1" in it.texts() }, "the heading is drawn")
        } finally {
            scene.close()
            host.coroutineScope.cancel()
        }
    }

    @Test
    fun aMarkdownWithoutTextNamesTheMissingProperty() {
        val host = strictHost()
        host.apply(
            CreateSurface(
                "s",
                ComposeMarkdownRenderer.catalogId,
                components =
                    listOf(
                        Json.parseToJsonElement("""{"id":"root","component":"Markdown"}""")
                            .jsonObject
                    ),
            )
        )
        val errors = host.emittedErrors.toList()
        assertTrue(errors.any { "text" in it.toString() }, "no error names text: $errors")
        host.coroutineScope.cancel()
    }

    @Test
    fun aClickShowsTheHostAndOpensOnceOnConfirmation() {
        val opened = mutableListOf<String>()
        val host = strictHost { opened += it }
        host.apply(markdown("See [our prices](https://example.com/pricing) today"))
        assertEquals(emptyList(), host.emittedErrors.toList())
        val clock = TestTimeSource()
        val scene = show(host, clock)
        try {
            scene.render(0)
            assertTrue(scene.nodes().none { n -> n.texts().any { "example.com" in it } })

            scene.nodes().clickable().single().click()
            scene.render(16_000_000)
            scene.render(32_000_000)

            assertTrue(opened.isEmpty(), "the click alone opens nothing")
            val prompt = scene.nodes()
            assertTrue(prompt.any { n -> n.texts().any { "example.com" in it } }, "host shown")
            assertTrue(
                prompt.none { n -> n.texts().any { "pricing" in it && "See" !in it } },
                "the prompt shows only the host",
            )

            clock += 600.milliseconds
            scene.nodes().single { "Open" in it.texts() }.click()
            scene.render(48_000_000)

            assertEquals(listOf("https://example.com/pricing"), opened)
        } finally {
            scene.close()
            host.coroutineScope.cancel()
        }
    }

    @Test
    fun aRefusedDestinationIsNotClickable() {
        for (destination in listOf("javascript:alert", "/relative", "http://2130706433/")) {
            val opened = mutableListOf<String>()
            val host = strictHost { opened += it }
            host.apply(markdown("See [the label]($destination) today"))
            val scene = show(host)
            try {
                scene.render(0)
                assertTrue(scene.nodes().clickable().isEmpty(), "$destination: nothing to click")
                assertTrue(opened.isEmpty(), destination)
            } finally {
                scene.close()
                host.coroutineScope.cancel()
            }
        }
    }

    @Test
    fun aLinkOnASurfaceWithoutAHostOpensNothingAndReportsOnce() {
        val state =
            SurfaceState("s", ComposeMarkdownRenderer.catalogId).apply {
                apply(markdown("[a link](https://example.com/)"))
            }
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { synchronized(diagnostics) { diagnostics += it } }
        val scene =
            ImageComposeScene(400, 300, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme { SduiSurface(state, ComposeMarkdownRenderer) }
            }
        try {
            scene.render(0)
            scene.nodes().clickable().single().click()
            scene.render(16_000_000)
            assertTrue(scene.nodes().none { n -> n.texts().any { "example.com" in it } })
            assertEquals(1, synchronized(diagnostics) { diagnostics.size }, "got $diagnostics")
        } finally {
            scene.close()
            SduiDiagnostics.handler = original
        }
    }
}
