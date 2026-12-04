package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class StateMachineryInteractiveTest {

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

    private val testRenderer =
        object : CatalogRenderer {
            override val catalogId: String = "urn:test:catalog:1.0.0"
            override val supportedCatalogIds: List<String> = listOf("urn:test:catalog:1.0.0")
            override val supportedComponentNames: Set<String> = setOf("DsButton")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private fun runComposeTest(block: @Composable () -> Unit) = runBlocking {
        val recomposer = Recomposer(coroutineContext)
        val composition =
            Composition(
                applier = UnitApplier(),
                parent = recomposer,
            )
        val job = launch {
            recomposer.runRecomposeAndApplyChanges()
        }
        composition.setContent(block)
        recomposer.close()
        recomposer.join()
        job.cancel()
    }

    @Test
    fun testInteractiveStateApplication() {
        val theme =
            ThemeSpec(
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        modifier =
                                            listOf(
                                                buildJsonObject {
                                                    put("type", "padding")
                                                    put("all", 4.0)
                                                }
                                            )
                                    ),
                                states =
                                    mapOf(
                                        "hovered" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "alpha")
                                                            put("alpha", 0.9)
                                                        }
                                                    )
                                            ),
                                        "pressed" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "alpha")
                                                            put("alpha", 0.6)
                                                        }
                                                    )
                                            ),
                                    ),
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        val node =
            ComponentNode(
                "btn_interactive",
                "DsButton",
                buildJsonObject {
                    put(
                        "modifier",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "zIndex")
                                    put("z", 1.0)
                                }
                            )
                        },
                    )
                },
            )

        // Verify that resolveEffectiveNode with active states correctly applies Layer 4 modifier
        // ops
        val hoveredNode = scope.resolveEffectiveNode(node, setOf(SduiState.HOVERED))
        val hoveredOps = decodeModifierOps(hoveredNode["modifier"]).getOrThrow()
        assertEquals(
            3,
            hoveredOps.size,
            "Hovered node must contain defaults, state alpha, and node zIndex",
        )
        assertTrue(hoveredOps.any { it is ModifierOp.Alpha && it.alpha == 0.9f })

        // Concurrently active: Hovered and Pressed
        val multiStateNode =
            scope.resolveEffectiveNode(node, setOf(SduiState.HOVERED, SduiState.PRESSED))
        val multiStateOps = decodeModifierOps(multiStateNode["modifier"]).getOrThrow()
        assertEquals(
            4,
            multiStateOps.size,
            "Multi-state node must contain defaults, hovered alpha, pressed alpha, and node zIndex",
        )
        assertEquals(2, multiStateOps.count { it is ModifierOp.Alpha })
    }

    @Test
    fun testComposeModifierResolution() {
        val theme =
            ThemeSpec(
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        modifier =
                                            listOf(
                                                buildJsonObject {
                                                    put("type", "padding")
                                                    put("all", 4.0)
                                                }
                                            )
                                    )
                            )
                    )
            )
        val state = SurfaceState("surf_1", "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)
        val node =
            ComponentNode(
                "btn1",
                "DsButton",
                buildJsonObject {
                    put(
                        "modifier",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "zIndex")
                                    put("z", 2.0)
                                }
                            )
                        },
                    )
                },
            )

        var resolvedModifier: Modifier = Modifier
        runComposeTest {
            resolvedModifier = scope.modifier(node, "modifier")
        }

        val elements = mutableListOf<String>()
        resolvedModifier.foldIn(Unit) { _, el -> elements.add(el::class.simpleName ?: "") }
        assertTrue(
            elements.any { it.contains("Padding") },
            "Should contain Padding element: $elements",
        )
        assertTrue(
            elements.any { it.contains("ZIndex") || it.contains("Layout") },
            "Should contain ZIndex element: $elements",
        )
    }
}
