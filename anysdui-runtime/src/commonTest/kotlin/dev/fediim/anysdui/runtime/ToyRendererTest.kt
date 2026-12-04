package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDecodeException
import kotlin.test.*
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class ToyRendererTest {

    private class UnitApplier : Applier<Unit> {
        override val current: Unit = Unit

        override fun down(node: Unit) {}

        override fun up() {}

        override fun insertTopDown(index: Int, instance: Unit) {}

        override fun insertBottomUp(index: Int, instance: Unit) {}

        override fun remove(index: Int, count: Int) {}

        override fun move(from: Int, to: Int, count: Int) {}

        override fun clear() {}

        override fun onEndChanges() {}
    }

    /**
     * Runs initial composition synchronously against a headless [UnitApplier] and disposes it.
     *
     * [Invariant] Synchronous and coroutine-free; safe in commonTest across JVM, JS, and WasmJs.
     */
    private fun composeOnce(block: @Composable () -> Unit) {
        val recomposer = Recomposer(Dispatchers.Unconfined)
        val composition =
            Composition(
                applier = UnitApplier(),
                parent = recomposer,
            )
        try {
            composition.setContent(block)
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }

    /**
     * Hand-written toy renderer validating that CatalogRenderer SPI compiles, performs expected
     * property lookups, and degrades gracefully on decode failures.
     */
    class ToyRenderer : CatalogRenderer {
        override val catalogId = "urn:anysdui:compose-material3:1.12.0-alpha03"
        override val supportedComponentNames = setOf("DsText", "DsContainer")

        var lastRenderedComponent: String? = null
        val renderedTexts = mutableListOf<String>()
        val renderedErrors = mutableListOf<String>()

        private class DsTextDecoded(val text: String)

        private fun decodeDsText(node: ComponentNode, scope: RenderScope): Result<DsTextDecoded> =
            runCatching {
                DsTextDecoded(
                    text =
                        scope.string(node, "text")
                            ?: throw SduiDecodeException("String", "text is required for DsText")
                )
            }

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            lastRenderedComponent = node.component
            when (node.component) {
                "DsText" -> {
                    val decodeResult = decodeDsText(node, scope)
                    if (decodeResult.isFailure) {
                        scope.RenderErrorComponent(
                            node,
                            decodeResult.exceptionOrNull() ?: RuntimeException("Decode failed"),
                        )
                        return
                    }
                    val decoded = decodeResult.getOrThrow()
                    renderedTexts.add(decoded.text)
                }
                "DsContainer" -> {
                    scope.RenderChildren(node, "children")
                }
                else -> scope.UnknownComponent(node)
            }
        }
    }

    @Test
    fun testRendererSpiSetup() {
        val state = SurfaceState("surf_hello", "urn:anysdui:compose-material3:1.12.0-alpha03")

        // Parse a component JSON matching C1 hello.json
        val componentJson =
            Json.parseToJsonElement(
                """
                {
                  "id": "text_1",
                  "component": "DsText",
                  "text": "Hello World"
                }
                """
                    .trimIndent()
            ) as JsonObject

        state.apply(
            CreateSurface(
                "surf_hello",
                "urn:anysdui:compose-material3:1.12.0-alpha03",
                components = listOf(componentJson),
            )
        )

        val rootNode = state.components["text_1"]
        assertNotNull(rootNode)
        assertEquals("DsText", rootNode.component)

        val scope = RenderScope(state, ToyRenderer())
        assertEquals("Hello World", scope.string(rootNode, "text"))
    }

    @Test
    fun testMalformedNodeLeavesSiblingsRendered() {
        val state = SurfaceState("surf_siblings", "urn:anysdui:compose-material3:1.12.0-alpha03")

        val containerJson =
            Json.parseToJsonElement(
                """
                {
                  "id": "container_1",
                  "component": "DsContainer",
                  "children": ["child_1", "bad_child", "child_2"]
                }
                """
                    .trimIndent()
            ) as JsonObject

        val child1Json =
            Json.parseToJsonElement(
                """
                {
                  "id": "child_1",
                  "component": "DsText",
                  "text": "First"
                }
                """
                    .trimIndent()
            ) as JsonObject

        // Malformed node: missing required "text" property
        val badChildJson =
            Json.parseToJsonElement(
                """
                {
                  "id": "bad_child",
                  "component": "DsText"
                }
                """
                    .trimIndent()
            ) as JsonObject

        val child2Json =
            Json.parseToJsonElement(
                """
                {
                  "id": "child_2",
                  "component": "DsText",
                  "text": "Second"
                }
                """
                    .trimIndent()
            ) as JsonObject

        state.apply(
            CreateSurface(
                "surf_siblings",
                "urn:anysdui:compose-material3:1.12.0-alpha03",
                components = listOf(containerJson, child1Json, badChildJson, child2Json),
            )
        )

        val toyRenderer = ToyRenderer()
        val scope =
            RenderScope(
                state,
                toyRenderer,
                errorComponent = { node, _ ->
                    toyRenderer.renderedErrors.add(node.id)
                },
            )
        val containerNode = state.components["container_1"]
        assertNotNull(containerNode)

        composeOnce {
            toyRenderer.Render(containerNode, scope)
        }

        assertEquals(listOf("First", "Second"), toyRenderer.renderedTexts)
        assertEquals(listOf("bad_child"), toyRenderer.renderedErrors)
    }
}
