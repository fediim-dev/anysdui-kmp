package dev.fediim.anysdui.runtime

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.SduiState
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.EffectiveComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.StateLayers
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class StateMachineryTest {

    private val testRenderer =
        object : CatalogRenderer {
            override val catalogId: String = "urn:test:catalog:1.0.0"
            override val supportedCatalogIds: List<String> = listOf("urn:test:catalog:1.0.0")
            override val supportedComponentNames: Set<String> =
                setOf("DsButton", "DsCard", "DsText", "Container")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    @Test
    fun testConditionalInteractionSourceAllocationAndScoping() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        // Case 1: No theme state overrides, non-interactive component -> null
        val staticNode = ComponentNode("btn1", "DsButton", buildJsonObject {})
        assertNull(
            scope.interactionSource(staticNode),
            "Should not allocate MutableInteractionSource when no states and not interactive",
        )

        // Case 2: Interactive component (onClick present) -> allocates and caches
        val clickNode =
            ComponentNode(
                "btn2",
                "DsButton",
                buildJsonObject {
                    putJsonObject("onClick") {
                        put("action", "test")
                    }
                },
            )
        val source1 = scope.interactionSource(clickNode)
        assertNotNull(source1)
        val source2 = scope.interactionSource(clickNode)
        assertSame(
            source1,
            source2,
            "Must return the same memoized MutableInteractionSource instance for the same node id",
        )

        // Case 3: Theme with state styling -> allocates even if no explicit onClick
        val themeWithStates =
            ThemeSpec(
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                states =
                                    mapOf(
                                        "pressed" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "alpha")
                                                            put("alpha", 0.8)
                                                        }
                                                    )
                                            )
                                    )
                            )
                    )
            )
        state.updateTheme(themeWithStates)
        val sourceStaticNode = scope.interactionSource(staticNode)
        assertNotNull(
            sourceStaticNode,
            "Should allocate MutableInteractionSource when theme declares state styles",
        )

        // Case 4: Derived RenderScope scoping (withPrefix, withIndex)
        val derivedScope = scope.withPrefix("/container/0").withIndex(0)
        val derivedSource = derivedScope.interactionSource(staticNode)
        assertSame(
            sourceStaticNode,
            derivedSource,
            "Derived RenderScope must share the same surface-scoped interactionSource",
        )

        // Case 5: Clearing on surface reset/delete
        state.apply(DeleteSurface("surf_1"))
        assertTrue(
            state.interactionSources.isEmpty(),
            "DeleteSurface must clear all cached interaction sources",
        )
    }

    @Test
    fun testPlatformHoverDesktopWebVsTouch() {
        // On JVM platform, hover is supported
        assertTrue(isPlatformHoverSupported(), "JVM target must report hover supported")
    }

    @Test
    fun testInteractionEventsMappingToSduiState() {
        // Active interactions
        val press = PressInteraction.Press(Offset.Zero)
        val hover = HoverInteraction.Enter()
        val focus = FocusInteraction.Focus()
        val drag = DragInteraction.Start()

        assertEquals(SduiState.PRESSED, mapInteractionToSduiState(press))
        assertEquals(SduiState.HOVERED, mapInteractionToSduiState(hover))
        assertEquals(SduiState.FOCUSED, mapInteractionToSduiState(focus))
        assertEquals(SduiState.DRAGGED, mapInteractionToSduiState(drag))

        // Inactive/clearing interactions
        assertNull(mapInteractionToSduiState(PressInteraction.Release(press)))
        assertNull(mapInteractionToSduiState(PressInteraction.Cancel(press)))
        assertNull(mapInteractionToSduiState(HoverInteraction.Exit(hover)))
        assertNull(mapInteractionToSduiState(FocusInteraction.Unfocus(focus)))
        assertNull(mapInteractionToSduiState(DragInteraction.Stop(drag)))
        assertNull(mapInteractionToSduiState(DragInteraction.Cancel(drag)))

        // Transient state check
        assertTrue(isTransientState(SduiState.PRESSED))
        assertTrue(isTransientState(SduiState.HOVERED))
        assertTrue(isTransientState(SduiState.FOCUSED))
        assertTrue(isTransientState(SduiState.DRAGGED))
        assertFalse(isTransientState(SduiState.DISABLED))
        assertFalse(isTransientState(SduiState.SELECTED))
        assertFalse(isTransientState(SduiState.CHECKED))
        assertFalse(isTransientState(SduiState.EXPANDED))
        assertFalse(isTransientState(SduiState.READ_ONLY))
        assertFalse(isTransientState(SduiState.LOADING))
        assertFalse(isTransientState(SduiState.ERROR))
    }

    @Test
    fun testFullStatePrecedenceOrderResolutionDeterministic() {
        val expectedPrecedence =
            listOf(
                SduiState.SELECTED,
                SduiState.CHECKED,
                SduiState.EXPANDED,
                SduiState.READ_ONLY,
                SduiState.LOADING,
                SduiState.HOVERED,
                SduiState.FOCUSED,
                SduiState.DRAGGED,
                SduiState.PRESSED,
                SduiState.ERROR,
                SduiState.DISABLED,
            )
        assertEquals(expectedPrecedence, SDUI_STATE_PRECEDENCE)

        // Comparator sort verification
        val unsorted =
            listOf(
                SduiState.DISABLED,
                SduiState.PRESSED,
                SduiState.SELECTED,
                SduiState.HOVERED,
                SduiState.ERROR,
                SduiState.FOCUSED,
            )
        val sorted = unsorted.sortedWith(SDUI_STATE_PRECEDENCE_COMPARATOR)
        val expectedSorted =
            listOf(
                SduiState.SELECTED,
                SduiState.HOVERED,
                SduiState.FOCUSED,
                SduiState.PRESSED,
                SduiState.ERROR,
                SduiState.DISABLED,
            )
        assertEquals(expectedSorted, sorted)

        // Multi-state conflict resolution across layers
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
                                            ),
                                        properties =
                                            buildJsonObject {
                                                put("text", "Default")
                                                put("color", "defaultColor")
                                            },
                                    ),
                                variants =
                                    mapOf(
                                        "primary" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "padding")
                                                            put("all", 8.0)
                                                        }
                                                    ),
                                                properties =
                                                    buildJsonObject { put("text", "VariantText") },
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
                                                    ),
                                                properties =
                                                    buildJsonObject {
                                                        put("color", "hoveredColor")
                                                    },
                                            ),
                                        "pressed" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "alpha")
                                                            put("alpha", 0.7)
                                                        }
                                                    ),
                                                properties =
                                                    buildJsonObject {
                                                        put("color", "pressedColor")
                                                    },
                                            ),
                                        "disabled" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "alpha")
                                                            put("alpha", 0.3)
                                                        }
                                                    ),
                                                properties =
                                                    buildJsonObject {
                                                        put("color", "disabledColor")
                                                    },
                                            ),
                                    ),
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        // Raw node with variant="primary" and explicit node modifier
        val rawNode =
            ComponentNode(
                "btn1",
                "DsButton",
                buildJsonObject {
                    put("variant", "primary")
                    put(
                        "modifier",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "zIndex")
                                    put("z", 10.0)
                                }
                            )
                        },
                    )
                },
            )

        // Concurrently active: hovered, pressed, disabled
        // Precedence: hovered (earlier) -> pressed -> disabled (latest, wins)
        val effective =
            scope.resolveEffectiveNode(
                rawNode,
                setOf(SduiState.HOVERED, SduiState.PRESSED, SduiState.DISABLED),
            )

        assertIs<EffectiveComponentNode>(effective)
        // Disabled properties should win over pressed and hovered
        assertEquals("disabledColor", scope.string(effective, "color"))
        // Variant text was not overridden by any state, so it remains
        assertEquals("VariantText", scope.string(effective, "text"))

        // Check modifier chain order: defaults -> variant -> hovered -> pressed -> disabled -> node
        val ops = decodeModifierOps(effective["modifier"]).getOrThrow()
        assertEquals(6, ops.size)
        // 0: defaults padding (4)
        val pad1 = assertIs<ModifierOp.Padding>(ops[0])
        assertEquals(4f, pad1.all)
        // 1: variant padding (8)
        val pad2 = assertIs<ModifierOp.Padding>(ops[1])
        assertEquals(8f, pad2.all)
        // 2: hovered alpha (0.9)
        val alpha1 = assertIs<ModifierOp.Alpha>(ops[2])
        assertEquals(0.9f, alpha1.alpha)
        // 3: pressed alpha (0.7)
        val alpha2 = assertIs<ModifierOp.Alpha>(ops[3])
        assertEquals(0.7f, alpha2.alpha)
        // 4: disabled alpha (0.3)
        val alpha3 = assertIs<ModifierOp.Alpha>(ops[4])
        assertEquals(0.3f, alpha3.alpha)
        // 5: node zIndex (10)
        val zIndex = assertIs<ModifierOp.ZIndex>(ops[5])
        assertEquals(10f, zIndex.z)
    }

    @Test
    fun testPreCompositionModelStatePropertyResolution() {
        val theme =
            ThemeSpec(
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                states =
                                    mapOf(
                                        "disabled" to
                                            ComponentStyleSpec(
                                                properties =
                                                    buildJsonObject {
                                                        put("label", "Disabled Action")
                                                        put("alpha", 0.4)
                                                    }
                                            ),
                                        "selected" to
                                            ComponentStyleSpec(
                                                properties =
                                                    buildJsonObject {
                                                        put("selectedColor", "#FF0000")
                                                    }
                                            ),
                                    )
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        val nodeDisabled =
            ComponentNode(
                "btn1",
                "DsButton",
                buildJsonObject {
                    put("enabled", false)
                    put("selected", true)
                },
            )

        // resolveEffectiveNode without explicit activeStates defaults to evaluateModelStates
        val effective = scope.resolveEffectiveNode(nodeDisabled)
        assertIs<EffectiveComponentNode>(effective)
        assertTrue(effective.activeStates.contains(SduiState.DISABLED))
        assertTrue(effective.activeStates.contains(SduiState.SELECTED))

        assertEquals("Disabled Action", scope.string(effective, "label"))
        assertEquals(0.4, scope.number(effective, "alpha"))
        assertEquals("#FF0000", scope.string(effective, "selectedColor"))
    }

    @Test
    fun testDynamicDataBindingModelStateEvaluation() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        // Seed data model
        state.apply(
            UpdateDataModel(
                surfaceId = "surf_1",
                path = "/",
                value =
                    buildJsonObject {
                        putJsonObject("user") {
                            put("canSubmit", false)
                        }
                        putJsonObject("form") {
                            put("isChecked", true)
                            put("isExpanded", true)
                            put("isReadOnly", true)
                            put("isLoading", true)
                            put("hasError", true)
                        }
                    },
            )
        )

        val node =
            ComponentNode(
                "form_field",
                "DsInput",
                buildJsonObject {
                    putJsonObject("enabled") { put("@path", "/user/canSubmit") }
                    putJsonObject("checked") { put("@path", "/form/isChecked") }
                    putJsonObject("expanded") { put("@path", "/form/isExpanded") }
                    putJsonObject("readOnly") { put("@path", "/form/isReadOnly") }
                    putJsonObject("loading") { put("@path", "/form/isLoading") }
                    putJsonObject("isError") { put("@path", "/form/hasError") }
                },
            )

        val states = scope.evaluateModelStates(node)
        assertTrue(
            states.contains(SduiState.DISABLED),
            "enabled=false pointer must trigger DISABLED",
        )
        assertTrue(states.contains(SduiState.CHECKED), "checked=true pointer must trigger CHECKED")
        assertTrue(
            states.contains(SduiState.EXPANDED),
            "expanded=true pointer must trigger EXPANDED",
        )
        assertTrue(
            states.contains(SduiState.READ_ONLY),
            "readOnly=true pointer must trigger READ_ONLY",
        )
        assertTrue(states.contains(SduiState.LOADING), "loading=true pointer must trigger LOADING")
        assertTrue(states.contains(SduiState.ERROR), "isError=true pointer must trigger ERROR")

        // Update data model to clear states
        state.apply(
            UpdateDataModel(
                surfaceId = "surf_1",
                path = "/",
                value =
                    buildJsonObject {
                        putJsonObject("user") {
                            put("canSubmit", true)
                        }
                        putJsonObject("form") {
                            put("isChecked", false)
                            put("isExpanded", false)
                            put("isReadOnly", false)
                            put("isLoading", false)
                            put("hasError", false)
                        }
                    },
            )
        )

        val statesAfter = scope.evaluateModelStates(node)
        assertFalse(statesAfter.contains(SduiState.DISABLED))
        assertFalse(statesAfter.contains(SduiState.CHECKED))
        assertFalse(statesAfter.contains(SduiState.EXPANDED))
        assertFalse(statesAfter.contains(SduiState.READ_ONLY))
        assertFalse(statesAfter.contains(SduiState.LOADING))
        assertFalse(statesAfter.contains(SduiState.ERROR))
    }

    @Test
    fun testEffectiveNodeCacheInvalidationOnActiveStatesChange() {
        val theme =
            ThemeSpec(
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                states =
                                    mapOf(
                                        "hovered" to
                                            ComponentStyleSpec(
                                                properties =
                                                    buildJsonObject { put("color", "hoveredColor") }
                                            ),
                                        "pressed" to
                                            ComponentStyleSpec(
                                                properties =
                                                    buildJsonObject { put("color", "pressedColor") }
                                            ),
                                    )
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        val rawNode = ComponentNode("btn1", "DsButton", buildJsonObject {})

        val eff1 = scope.resolveEffectiveNode(rawNode, setOf(SduiState.HOVERED))
        assertIs<EffectiveComponentNode>(eff1)
        assertEquals("hoveredColor", scope.string(eff1, "color"))

        // Calling again with matching active states must return same instance
        val eff2 = scope.resolveEffectiveNode(eff1, setOf(SduiState.HOVERED))
        assertSame(eff1, eff2)

        // Calling with changed active states must invalidate and re-resolve from rawNode
        val eff3 = scope.resolveEffectiveNode(eff1, setOf(SduiState.PRESSED))
        assertNotSame(eff1, eff3)
        assertIs<EffectiveComponentNode>(eff3)
        assertSame(rawNode, eff3.rawNode)
        assertEquals(setOf(SduiState.PRESSED), eff3.activeStates)
        assertEquals("pressedColor", scope.string(eff3, "color"))
    }

    @Test
    fun testStateLayerSugarExpansion() {
        val theme =
            ThemeSpec(
                stateLayers =
                    StateLayers(
                        hovered = 0.08f,
                        pressed = 0.12f,
                    ),
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                states =
                                    mapOf(
                                        "hovered" to
                                            ComponentStyleSpec(
                                                stateLayer =
                                                    buildJsonObject {
                                                        put("color", "#FF0000FF")
                                                    }
                                            ),
                                        "pressed" to
                                            ComponentStyleSpec(
                                                stateLayer =
                                                    buildJsonObject {
                                                        put("color", "#FF00FF00")
                                                        put("opacity", 0.35)
                                                    }
                                            ),
                                    )
                            )
                    ),
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        val rawNode = ComponentNode("btn1", "DsButton", buildJsonObject {})

        // Hovered stateLayer with default opacity (0.08)
        val effHovered = scope.resolveEffectiveNode(rawNode, setOf(SduiState.HOVERED))
        val opsHovered = decodeModifierOps(effHovered["modifier"]).getOrThrow()
        assertEquals(1, opsHovered.size)
        val bgHovered = assertIs<ModifierOp.Background>(opsHovered[0])
        val colorHovered = assertIs<ColorSpec.Literal>(bgHovered.color)
        // #FF0000FF with 0.08 alpha -> #140000FF (approx alpha ~20)
        assertEquals(0.08f, colorHovered.color.alpha, 0.01f)

        // Pressed stateLayer with explicit opacity (0.35)
        val effPressed = scope.resolveEffectiveNode(rawNode, setOf(SduiState.PRESSED))
        val opsPressed = decodeModifierOps(effPressed["modifier"]).getOrThrow()
        assertEquals(1, opsPressed.size)
        val bgPressed = assertIs<ModifierOp.Background>(opsPressed[0])
        val colorPressed = assertIs<ColorSpec.Literal>(bgPressed.color)
        assertEquals(0.35f, colorPressed.color.alpha, 0.01f)
    }
}
