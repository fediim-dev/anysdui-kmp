package dev.fediim.anysdui.runtime.codefirst

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText as Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.runtime.bindValue
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** #1447: a code-first catalog drawn through the real renderer from the value that built it. */
class CodeFirstRenderTest {

    private var ready = true

    private val catalog =
        CodeFirstCatalog(
            "urn:test:cf-render",
            listOf(
                CodeFirstComponent(
                    "Card",
                    "A card.",
                    listOf(
                        ComponentProperty.string("title", "Title.", required = true),
                        ComponentProperty.dynamicString("value", "Two-way value."),
                        ComponentProperty.childList(description = "Content."),
                    ),
                    isReady = { _, _ -> ready },
                ) { node, scope ->
                    val binding = scope.bindValue(node, "value", TwoWayCodec.Text)
                    Column {
                        Text(scope.string(node, "title").orEmpty())
                        Text(
                            "value=" + binding.value,
                            Modifier.clickable { binding.update?.invoke("typed") },
                        )
                        scope.RenderChildren(node, "children")
                    }
                },
                CodeFirstComponent(
                    "Label",
                    "A label.",
                    listOf(ComponentProperty.string("text", "Text.", required = true)),
                ) { node, scope ->
                    Text(scope.string(node, "text").orEmpty())
                },
            ),
        )

    private fun host(): SurfaceHost {
        val host =
            SurfaceHost(listOf(catalog.registration()), validationMode = ValidationMode.STRICT)
        host.apply(
            CreateSurface(
                "s",
                catalog.catalogId,
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Card")
                            put("title", "Hello")
                            putJsonObject("value") { put("@path", "/name") }
                            put("children", buildJsonArray { add(JsonPrimitive("label")) })
                        },
                        buildJsonObject {
                            put("id", "label")
                            put("component", "Label")
                            put("text", "Child text")
                        },
                    ),
            )
        )
        return host
    }

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            children.flatMap { it.texts() }

    @Test
    fun drawsValuesChildrenAndWritesTheInputBack() {
        val host = host()
        val scene =
            ImageComposeScene(400, 400, Density(1f), Dispatchers.Unconfined) {
                SduiSurface(host, "s", catalog)
            }
        try {
            scene.render(0)
            scene.render(16_000_000)
            val nodes = scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(false) }
            val texts = nodes.flatMap { it.texts() }
            assertTrue("Hello" in texts && "Child text" in texts, texts.toString())
            nodes
                .single { node ->
                    SemanticsActions.OnClick in node.config &&
                        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any {
                            it.text.startsWith("value=")
                        }
                }
                .config[SemanticsActions.OnClick]
                .action
                ?.invoke()
            scene.render(32_000_000)
            assertEquals(
                JsonPrimitive("typed"),
                host.surfaces.getValue("s").dataModel["/name"],
            )
        } finally {
            scene.close()
        }
    }

    @Test
    fun aNotReadyComponentDrawsNoContent() {
        ready = false
        val host = host()
        val scene =
            ImageComposeScene(400, 400, Density(1f), Dispatchers.Unconfined) {
                SduiSurface(host, "s", catalog)
            }
        try {
            scene.render(0)
            scene.render(16_000_000)
            val texts =
                scene.semanticsOwners
                    .flatMap { it.getAllSemanticsNodes(false) }
                    .flatMap { it.texts() }
            assertFalse("Hello" in texts, texts.toString())
        } finally {
            scene.close()
        }
    }
}
