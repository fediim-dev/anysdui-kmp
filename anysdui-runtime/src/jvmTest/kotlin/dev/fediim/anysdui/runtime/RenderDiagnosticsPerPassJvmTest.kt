package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * #512: the cycle and depth diagnostics are bounded per composition pass, so a later pass with a
 * new fault reports again.
 */
class RenderDiagnosticsPerPassJvmTest {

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

    private val boxes =
        object : CatalogRenderer {
            override val catalogId: String = "urn:test:catalog:1.0.0"
            override val supportedCatalogIds: List<String> = listOf(catalogId)
            override val supportedComponentNames: Set<String> = setOf("Box")

            override fun canRender(componentName: String): Boolean = true

            @Composable
            override fun Render(node: ComponentNode, scope: RenderScope) {
                scope.RenderChildren(node, "children")
            }
        }

    /**
     * Composes [content], runs [block] with a `settle` that applies pending writes and recomposes,
     * then disposes (as `ReadinessGateTest`).
     */
    private fun composed(
        content: @Composable () -> Unit,
        block: suspend (settle: suspend () -> Unit) -> Unit,
    ) = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(UnitApplier(), recomposer)
        composition.setContent(content)
        var frameTime = 0L
        val settle: suspend () -> Unit = {
            Snapshot.sendApplyNotifications()
            var frames = 0
            while (true) {
                yield()
                if (!recomposer.hasPendingWork) break
                clock.sendFrame(++frameTime)
                check(++frames < 100) { "recomposition did not settle" }
            }
        }
        settle()
        try {
            block(settle)
        } finally {
            composition.dispose()
            recomposer.close()
            runner.cancel()
        }
    }

    private fun box(id: String, vararg children: String): JsonObject = buildJsonObject {
        put("id", id)
        put("component", "Box")
        putJsonArray("children") { children.forEach { add(JsonPrimitive(it)) } }
    }

    /**
     * #1022: a pass that composes an offending placement and is never applied leaves no note for
     * the next pass.
     */
    @Test
    fun anAbandonedPassLeavesNoNoteForTheNextPass() {
        val diagnostics = mutableListOf<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            val state =
                SurfaceState("s1", null).apply {
                    apply(CreateSurface("s1", components = listOf(box("root", "a"), box("a", "a"))))
                }
            val scope = RenderScope(state, boxes, errorComponent = { _, _ -> })
            runBlocking {
                val recomposer = Recomposer(coroutineContext)
                val abandoned = Composition(UnitApplier(), recomposer)
                try {
                    assertFailsWith<IllegalStateException> {
                        abandoned.setContent {
                            scope.RenderChild("root")
                            error("this pass is never applied")
                        }
                    }
                } finally {
                    abandoned.dispose()
                    recomposer.cancel()
                }
            }
            assertEquals(emptyList(), diagnostics, "a pass that is not applied reports nothing")

            // The cycle moves from `a` to `b`: the pass that is applied must name its own fault.
            state.apply(UpdateComponents("s1", listOf(box("root", "b"), box("b", "b"))))
            composed({ scope.RenderChild("root") }) {
                val cycles = diagnostics.filter { "Reference cycle" in it }
                assertEquals(1, cycles.size, "$diagnostics")
                assertTrue(
                    "b → b" in cycles.single(),
                    "the abandoned pass must leave no note behind: $diagnostics",
                )
            }
        } finally {
            SduiDiagnostics.handler = previous
        }
    }

    @Test
    fun aLaterPassWithANewOffendingPlacementReportsAgain() {
        val diagnostics = mutableListOf<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            val state =
                SurfaceState("s1", null).apply {
                    apply(CreateSurface("s1", components = listOf(box("root", "a"), box("a", "a"))))
                }
            // The default error component draws text, which a bare composition cannot host.
            val scope = RenderScope(state, boxes, errorComponent = { _, _ -> })
            composed({ scope.RenderChild("root") }) { settle ->
                assertEquals(1, diagnostics.count { "Reference cycle" in it }, "$diagnostics")

                // Adds a second faulty component and removes nothing.
                state.apply(UpdateComponents("s1", listOf(box("root", "a", "b"), box("b", "b"))))
                settle()
                assertEquals(
                    2,
                    diagnostics.count { "Reference cycle" in it },
                    "the pass that adds a fault reports it: $diagnostics",
                )
                assertTrue("b → b" in diagnostics.last(), "$diagnostics")

                settle()
                assertEquals(
                    2,
                    diagnostics.count { "Reference cycle" in it },
                    "a pass with nothing new reports nothing",
                )
            }
        } finally {
            SduiDiagnostics.handler = previous
        }
    }
}
