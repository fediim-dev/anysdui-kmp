package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.*

class SduiSurfaceTest {

    private fun createDummyRenderer(
        id: String,
        components: Set<String> = emptySet(),
    ): CatalogRenderer {
        return object : CatalogRenderer {
            override val catalogId: String = id
            override val supportedComponentNames: Set<String> = components

            @Composable
            override fun Render(node: ComponentNode, scope: RenderScope) {
                // No-op for unit testing
            }
        }
    }

    @Test
    fun testResolveRendererEmptyListThrowsIllegalArgumentException() {
        val ex =
            assertFailsWith<IllegalArgumentException> {
                resolveRenderer(emptyList())
            }
        assertEquals("renderers must not be empty", ex.message)
    }

    @Test
    fun testResolveRendererSingleElementCollapsesDirectlyWithoutCompositeWrapper() {
        val renderer = createDummyRenderer("urn:single")
        val resolved = resolveRenderer(listOf(renderer))

        assertSame(
            renderer,
            resolved,
            "Single renderer must collapse to the element itself without wrapping",
        )
        assertFalse(resolved is CompositeCatalogRenderer)
    }

    @Test
    fun testResolveRendererMultipleElementsWrapsInCompositeCatalogRenderer() {
        val r1 = createDummyRenderer("urn:cat1", setOf("Comp1"))
        val r2 = createDummyRenderer("urn:cat2", setOf("Comp2"))

        val resolved = resolveRenderer(listOf(r1, r2))
        assertTrue(
            resolved is CompositeCatalogRenderer,
            "Multiple renderers must wrap in CompositeCatalogRenderer",
        )
        assertEquals(listOf("urn:cat1", "urn:cat2"), resolved.supportedCatalogIds)
        assertEquals(setOf("Comp1", "Comp2"), resolved.supportedComponentNames)
    }

    /**
     * Verifies that all four SduiSurface overloads compile and resolve unambiguously as positional
     * calls.
     */
    @Composable
    private fun VerifyPositionalCallsCompile(
        host: SurfaceHost,
        state: SurfaceState,
        r1: CatalogRenderer,
        r2: CatalogRenderer,
    ) {
        val renderers = listOf(r1, r2)

        // 1. Host with multiple renderers (positional)
        SduiSurface(host, renderers)

        // 2. Host with multiple renderers and surfaceId (positional)
        SduiSurface(host, renderers, "surface_1")

        // 3. State with multiple renderers (positional)
        SduiSurface(state, renderers)

        // 4. Host with single renderer (positional)
        SduiSurface(host, "surface_1", r1)

        // 5. State with single renderer (positional)
        SduiSurface(state, r1)
    }

    @Test
    fun testOverloadsCoexistAndResolve() {
        // Assert that the Composable verification function exists and is callable
        val fn = ::VerifyPositionalCallsCompile
        assertNotNull(fn)
    }

    private class UnitApplier : androidx.compose.runtime.Applier<Unit> {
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

    private fun composeOnce(block: @Composable () -> Unit) {
        val recomposer =
            androidx.compose.runtime.Recomposer(kotlinx.coroutines.Dispatchers.Unconfined)
        val composition =
            androidx.compose.runtime.Composition(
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

    @Test
    fun testSurfaceWithNoRootReportsDiagnostic() {
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val state =
                SurfaceState(
                    surfaceId = "surf_empty_root",
                    catalogId = "urn:dummy",
                    allowFallbackToFirstComponentAsRoot = false,
                )
            assertNull(state.rootComponentId)
            val renderer = createDummyRenderer("urn:dummy")

            var capturedPlaceholder: String? = null

            composeOnce {
                SduiSurface(
                    state = state,
                    renderer = renderer,
                    placeholder = { capturedPlaceholder = it },
                )
            }

            assertEquals(
                "Surface 'surf_empty_root' has no root component defined.",
                capturedPlaceholder,
            )
            assertTrue(
                diagnostics.any {
                    it.contains("surf_empty_root") && it.contains("has no root component defined")
                },
                "Surface with no root component must report diagnostic: $diagnostics",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    /** #423 part 3: the placeholder and the diagnostic cut a long root id that has no component. */
    @Test
    fun testSurfaceWithAMissingRootComponentCutsALongRootId() {
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val rootId = "r\n" + "x".repeat(100_000)
            val state =
                SurfaceState("surf_1", "urn:dummy", allowFallbackToFirstComponentAsRoot = true)
            state.apply(
                UpdateComponents(
                    "surf_1",
                    components =
                        listOf(
                            kotlinx.serialization.json.buildJsonObject {
                                put("id", kotlinx.serialization.json.JsonPrimitive(rootId))
                                put("component", kotlinx.serialization.json.JsonPrimitive("DsRow"))
                            }
                        ),
                )
            )
            assertEquals(rootId, state.rootComponentId)
            state.mutableComponentsForTest().remove(rootId)
            var capturedPlaceholder = ""

            composeOnce {
                SduiSurface(
                    state = state,
                    renderer = createDummyRenderer("urn:dummy"),
                    placeholder = { capturedPlaceholder = it },
                )
            }

            assertTrue(capturedPlaceholder.startsWith("Root component id="), capturedPlaceholder)
            for (text in listOf(capturedPlaceholder, diagnostics.single())) {
                assertTrue(text.length in 1..199 && '\n' !in text, "${text.length} characters")
            }
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    /** #423 part 3: the placeholder and the diagnostic cut a long surface id. */
    @Test
    fun testSurfaceWithNoRootCutsALongSurfaceId() {
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val state =
                SurfaceState(
                    surfaceId = "s\n" + "x".repeat(100_000),
                    catalogId = "urn:dummy",
                    allowFallbackToFirstComponentAsRoot = false,
                )
            var capturedPlaceholder = ""

            composeOnce {
                SduiSurface(
                    state = state,
                    renderer = createDummyRenderer("urn:dummy"),
                    placeholder = { capturedPlaceholder = it },
                )
            }

            for (text in listOf(capturedPlaceholder, diagnostics.single())) {
                assertTrue(text.length in 1..199 && '\n' !in text, "${text.length} characters")
            }
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }
}
