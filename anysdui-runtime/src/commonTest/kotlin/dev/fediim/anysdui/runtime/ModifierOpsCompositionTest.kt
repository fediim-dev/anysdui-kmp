package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.SduiDecodeException
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Proves that a malformed modifier op renders an in-place error box instead of taking down the
 * composition (issue #200).
 *
 * Scope of this evidence: it exercises the runtime primitives — [decodeModifierOps], the
 * `RenderScope.modifier(node, ops)` overload, and the decode-then-route pattern — against a
 * hand-written renderer that mirrors what the KSP processor emits. It does **not** prove the
 * generated wiring; that is covered by the processor's source-shape assertions and the Playground
 * check on the issue.
 */
class ModifierOpsCompositionTest {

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
     * [Invariant] Synchronous and coroutine-free, so it is safe in commonTest across JVM, JS and
     * WasmJs — `runBlocking` exists on neither web target.
     */
    private fun composeOnce(block: @Composable () -> Unit) {
        val recomposer = Recomposer(Dispatchers.Unconfined)
        val composition = Composition(applier = UnitApplier(), parent = recomposer)
        try {
            composition.setContent(block)
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }

    /** Mirrors the generated renderer's decode-then-route shape for a component with a modifier. */
    private class ModifierToyRenderer : CatalogRenderer {
        override val catalogId = "urn:anysdui:compose-material3:1.12.0-alpha03"
        override val supportedComponentNames = setOf("DsText", "DsContainer")

        val renderedTexts = mutableListOf<String>()
        val renderedErrors = mutableListOf<String>()
        val appliedOpCounts = mutableListOf<Int>()

        private class DsTextDecoded(val text: String, val modifier: List<ModifierOp>)

        private fun decodeDsText(node: ComponentNode, scope: RenderScope): Result<DsTextDecoded> =
            runCatching {
                DsTextDecoded(
                    text =
                        scope.string(node, "text")
                            ?: throw SduiDecodeException("String", "text is required"),
                    modifier = decodeModifierOps(node, "modifier").getOrThrow(),
                )
            }

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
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
                    scope.modifier(node, decoded.modifier)
                    appliedOpCounts.add(decoded.modifier.size)
                    renderedTexts.add(decoded.text)
                }
                "DsContainer" -> scope.RenderChildren(node, "children")
                else -> scope.UnknownComponent(node)
            }
        }
    }

    private fun node(json: String): JsonObject =
        Json.parseToJsonElement(json.trimIndent()) as JsonObject

    @Test
    fun testMalformedModifierOpRendersErrorAndLeavesSiblingsIntact() {
        val state = SurfaceState("surf_mod", "urn:anysdui:compose-material3:1.12.0-alpha03")

        val container =
            node(
                """
            { "id": "container_1", "component": "DsContainer",
              "children": ["styled_child", "bad_child", "plain_child"] }
        """
            )

        val styledChild =
            node(
                """
            { "id": "styled_child", "component": "DsText", "text": "Styled",
              "modifier": [
                { "type": "padding", "all": 16 },
                { "type": "background", "color": { "type": "color", "value": "#FF6750A4" } }
              ] }
        """
            )

        // The crash case: a hex literal that is neither 6 nor 8 digits.
        val badChild =
            node(
                """
            { "id": "bad_child", "component": "DsText", "text": "Bad",
              "modifier": [ { "type": "background", "color": { "type": "color", "value": "#12" } } ] }
        """
            )

        val plainChild =
            node(
                """
            { "id": "plain_child", "component": "DsText", "text": "Plain" }
        """
            )

        state.apply(
            CreateSurface(
                "surf_mod",
                "urn:anysdui:compose-material3:1.12.0-alpha03",
                components = listOf(container, styledChild, badChild, plainChild),
            )
        )

        val renderer = ModifierToyRenderer()
        val scope =
            RenderScope(
                state,
                renderer,
                errorComponent = { errored, _ ->
                    renderer.renderedErrors.add(errored.id)
                },
            )
        val containerNode = state.components["container_1"]
        assertNotNull(containerNode)

        composeOnce { renderer.Render(containerNode, scope) }

        assertEquals(
            listOf("Styled", "Plain"),
            renderer.renderedTexts,
            "valid siblings must still render",
        )
        assertEquals(
            listOf("bad_child"),
            renderer.renderedErrors,
            "the malformed node must render the error component",
        )
        assertEquals(
            listOf(2, 0),
            renderer.appliedOpCounts,
            "the styled sibling's two ops must survive decoding",
        )
    }
}
