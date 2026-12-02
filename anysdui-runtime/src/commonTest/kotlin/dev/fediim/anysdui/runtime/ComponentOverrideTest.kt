package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.EffectiveComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.ModifierOrder
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class ComponentOverrideTest {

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
    fun testThemeDefaultsAppliedWhenNodeHasNoExplicitProperties() {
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
                                                    put("all", 8.0)
                                                }
                                            ),
                                        properties =
                                            buildJsonObject {
                                                put("text", "Default Text")
                                                put("enabled", false)
                                            },
                                    )
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        val rawNode = ComponentNode("btn1", "DsButton", buildJsonObject {})
        val effective = scope.resolveEffectiveNode(rawNode)

        assertIs<EffectiveComponentNode>(effective)
        assertEquals("Default Text", scope.string(rawNode, "text"))
        assertEquals(false, scope.boolean(rawNode, "enabled"))
        assertFalse(scope.isNodeEnabled(effective), "a themed literal `enabled` is read by rule 3")

        val opsResult = decodeModifierOps(effective["modifier"])
        assertTrue(opsResult.isSuccess)
        val ops = opsResult.getOrThrow()
        assertEquals(1, ops.size)
        val pad = assertIs<ModifierOp.Padding>(ops[0])
        assertEquals(8f, pad.all)
    }

    @Test
    fun testActiveVariantSelectedByExplicitNodeVariantProperty() {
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
                                                    put("all", 8.0)
                                                }
                                            ),
                                        properties =
                                            buildJsonObject {
                                                put("variant", "primary")
                                                put("size", "medium")
                                                put("enabled", true)
                                            },
                                    ),
                                variants =
                                    mapOf(
                                        "primary" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "background")
                                                            put("color", "#FF0000FF")
                                                        }
                                                    ),
                                                properties =
                                                    buildJsonObject {
                                                        put("size", "large")
                                                    },
                                            ),
                                        "outline" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "border")
                                                            put("width", 1.0)
                                                            put("color", "#FF000000")
                                                        }
                                                    ),
                                                properties =
                                                    buildJsonObject {
                                                        put("size", "small")
                                                        put("borderWidth", 1.0)
                                                    },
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
                id = "btn1",
                component = "DsButton",
                props =
                    buildJsonObject {
                        put("variant", "outline")
                    },
            )
        val effective = scope.resolveEffectiveNode(node)

        // "outline" variant properties win over defaults
        assertEquals("small", scope.string(node, "size"))
        assertEquals(1.0, scope.number(node, "borderWidth"))
        assertEquals(true, scope.boolean(node, "enabled")) // preserved from defaults

        // Modifiers: defaults modifier then outline variant modifier in order
        val ops = decodeModifierOps(effective["modifier"]).getOrThrow()
        assertEquals(2, ops.size)
        val pad = assertIs<ModifierOp.Padding>(ops[0])
        assertEquals(8f, pad.all)
        val border = assertIs<ModifierOp.Border>(ops[1])
        assertEquals(1f, border.width)
    }

    @Test
    fun testActiveVariantDefaultsFromThemeDefaultsWhenOmittedOnNode() {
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
                                                put("variant", "primary")
                                                put("elevation", 0.0)
                                            },
                                    ),
                                variants =
                                    mapOf(
                                        "primary" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "background")
                                                            put("color", "#FF0000FF")
                                                        }
                                                    ),
                                                properties =
                                                    buildJsonObject {
                                                        put("color", "blue")
                                                    },
                                            )
                                    ),
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        val node = ComponentNode("btn1", "DsButton", buildJsonObject {})
        val effective = scope.resolveEffectiveNode(node)

        assertEquals("primary", scope.string(node, "variant"))
        assertEquals("blue", scope.string(node, "color"))
        assertEquals(0.0, scope.number(node, "elevation"))

        val ops = decodeModifierOps(effective["modifier"]).getOrThrow()
        assertEquals(2, ops.size)
        assertIs<ModifierOp.Padding>(ops[0])
        assertIs<ModifierOp.Background>(ops[1])
    }

    @Test
    fun testExplicitNodePropertiesOverrideVariantAndThemeDefaults() {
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
                                                    put("all", 8.0)
                                                }
                                            ),
                                        properties =
                                            buildJsonObject {
                                                put("text", "Base")
                                                put("enabled", false)
                                                put("variant", "filled")
                                            },
                                    ),
                                variants =
                                    mapOf(
                                        "filled" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "clip")
                                                            put(
                                                                "shape",
                                                                buildJsonObject {
                                                                    put("type", "circle")
                                                                },
                                                            )
                                                        }
                                                    ),
                                                properties =
                                                    buildJsonObject {
                                                        put("text", "Filled")
                                                        put("color", "red")
                                                    },
                                            )
                                    ),
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        val node =
            ComponentNode(
                id = "btn1",
                component = "DsButton",
                props =
                    buildJsonObject {
                        put("text", "Explicit Title")
                        put("enabled", true)
                        put(
                            "modifier",
                            JsonArray(
                                listOf(
                                    buildJsonObject {
                                        put("type", "offset")
                                        put("x", 10.0)
                                        put("y", 20.0)
                                    }
                                )
                            ),
                        )
                    },
            )

        val effective = scope.resolveEffectiveNode(node)

        // Explicit node property overrides both variant and defaults
        assertEquals("Explicit Title", scope.string(node, "text"))
        assertEquals(true, scope.boolean(node, "enabled"))
        assertEquals("red", scope.string(node, "color")) // inherited from active variant

        // Modifiers: defaults [padding] + variant [clip] + node [offset]
        val ops = decodeModifierOps(effective["modifier"]).getOrThrow()
        assertEquals(3, ops.size)
        val pad = assertIs<ModifierOp.Padding>(ops[0])
        assertEquals(8f, pad.all)
        assertIs<ModifierOp.Clip>(ops[1])
        val offset = assertIs<ModifierOp.Offset>(ops[2])
        assertEquals(10f, offset.x)
        assertEquals(20f, offset.y)
    }

    @Test
    fun testSingleObjectModifierFormatSupportedAcrossAllLayers() {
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
                                variants =
                                    mapOf(
                                        "v1" to
                                            ComponentStyleSpec(
                                                modifier =
                                                    listOf(
                                                        buildJsonObject {
                                                            put("type", "alpha")
                                                            put("alpha", 0.5)
                                                        }
                                                    )
                                            )
                                    ),
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        // Node modifier is a single JsonObject (not JsonArray)
        val node =
            ComponentNode(
                id = "btn1",
                component = "DsButton",
                props =
                    buildJsonObject {
                        put("variant", "v1")
                        put(
                            "modifier",
                            buildJsonObject {
                                put("type", "rotate")
                                put("degrees", 45.0)
                            },
                        )
                    },
            )

        val effective = scope.resolveEffectiveNode(node)
        val ops = decodeModifierOps(effective["modifier"]).getOrThrow()
        assertEquals(3, ops.size)
        assertIs<ModifierOp.Padding>(ops[0])
        assertIs<ModifierOp.Alpha>(ops[1])
        val rotate = assertIs<ModifierOp.Rotate>(ops[2])
        assertEquals(45f, rotate.degrees)
    }

    @Test
    fun testComponentIsolationOverridesDoNotLeakAcrossComponentTypes() {
        val theme =
            ThemeSpec(
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        properties =
                                            buildJsonObject {
                                                put("elevation", 4.0)
                                            }
                                    )
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        val cardNode = ComponentNode("card1", "DsCard", buildJsonObject {})
        val effective = scope.resolveEffectiveNode(cardNode)

        // Should return the exact same node unmodified
        assertSame(cardNode, effective)
        assertEquals(null, scope.number(cardNode, "elevation"))
    }

    @Test
    fun testDynamicThemeUpdatesViaUpdateTheme() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        val scope = RenderScope(state, testRenderer)

        val theme1 =
            ThemeSpec(
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        properties =
                                            buildJsonObject {
                                                put("text", "Theme 1")
                                            }
                                    )
                            )
                    )
            )
        state.updateTheme(theme1)

        val node = ComponentNode("btn1", "DsButton", buildJsonObject {})
        assertEquals("Theme 1", scope.string(node, "text"))

        val theme2 =
            ThemeSpec(
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        properties =
                                            buildJsonObject {
                                                put("text", "Theme 2 Updated")
                                            }
                                    )
                            )
                    )
            )
        state.updateTheme(theme2)

        assertEquals("Theme 2 Updated", scope.string(node, "text"))
    }

    @Test
    fun testIdempotentResolutionReturnsSameNodeWhenAlreadyEffective() {
        val theme =
            ThemeSpec(
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        properties =
                                            buildJsonObject {
                                                put("text", "Default")
                                            }
                                    )
                            )
                    )
            )

        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)

        val rawNode = ComponentNode("btn1", "DsButton", buildJsonObject {})
        val effective1 = scope.resolveEffectiveNode(rawNode)
        val effective2 = scope.resolveEffectiveNode(effective1)

        assertSame(effective1, effective2)
    }

    @Test
    fun testThemeMergeWithDeepMergesComponentOverrides() {
        val hostTheme =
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
                                                put("size", "md")
                                                put("variant", "primary")
                                            },
                                    ),
                                variants =
                                    mapOf(
                                        "primary" to
                                            ComponentStyleSpec(
                                                properties =
                                                    buildJsonObject { put("color", "blue") }
                                            )
                                    ),
                            )
                    )
            )

        val agentTheme =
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
                                                    put("type", "clip")
                                                    put(
                                                        "shape",
                                                        buildJsonObject { put("type", "circle") },
                                                    )
                                                }
                                            ),
                                        properties =
                                            buildJsonObject {
                                                put("size", "lg")
                                            },
                                    ),
                                variants =
                                    mapOf(
                                        "outline" to
                                            ComponentStyleSpec(
                                                properties =
                                                    buildJsonObject { put("borderWidth", 1.0) }
                                            )
                                    ),
                            ),
                        "DsCard" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        properties = buildJsonObject { put("elevation", 2.0) }
                                    )
                            ),
                    )
            )

        val merged = hostTheme.mergeWith(agentTheme)

        val btnOverride = merged.components["DsButton"]
        assertNotNull(btnOverride)

        // defaults properties: agent's size "lg" overrides host's "md"; host's variant "primary"
        // preserved
        val defaults = btnOverride.defaults
        assertNotNull(defaults)
        val defProps = defaults.properties
        assertEquals("lg", (defProps["size"] as? JsonPrimitive)?.content)
        assertEquals("primary", (defProps["variant"] as? JsonPrimitive)?.content)

        // defaults modifiers: concatenated host then agent
        assertEquals(2, defaults.modifier.size)

        // variants: union of host and agent
        assertEquals(setOf("primary", "outline"), btnOverride.variants.keys)

        // new component DsCard from agent is present
        assertNotNull(merged.components["DsCard"])
    }

    private fun op(type: String, vararg fields: Pair<String, Number>) = buildJsonObject {
        put("type", type)
        fields.forEach { (k, v) -> put(k, v) }
    }

    private fun orderedTypes(
        defaults: ComponentStyleSpec,
        node: JsonArray? = null,
        variants: Map<String, ComponentStyleSpec> = emptyMap(),
        states: Map<String, ComponentStyleSpec> = emptyMap(),
        active: Set<SduiState> = emptySet(),
        variant: String? = null,
        withPaddingAll: Boolean = false,
    ): List<String> {
        val theme =
            ThemeSpec(
                components =
                    mapOf(
                        "DsButton" to
                            ComponentOverrideSpec(
                                defaults = defaults,
                                variants = variants,
                                states = states,
                            )
                    )
            )
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(theme)
        val scope = RenderScope(state, testRenderer)
        val rawNode =
            ComponentNode(
                "btn1",
                "DsButton",
                buildJsonObject {
                    if (node != null) put("modifier", node)
                    if (variant != null) put("variant", variant)
                },
            )
        val effective = scope.resolveEffectiveNode(rawNode, active)
        return (effective["modifier"] as JsonArray).map {
            val obj = it as kotlinx.serialization.json.JsonObject
            val type = obj["type"]!!.toString().trim('"')
            if (withPaddingAll && type == "padding") "$type:${obj["all"]}" else type
        }
    }

    private val outer =
        ComponentStyleSpec(
            modifier = listOf(op("padding", "all" to 16)),
            modifierOrder = ModifierOrder.OUTER_BEFORE_PADDING,
        )

    @Test
    fun noModifierOrderKeepsTheNodeAfterTheDefaults() {
        val defaults = ComponentStyleSpec(modifier = listOf(op("padding", "all" to 16)))
        assertEquals(
            listOf("padding", "background"),
            orderedTypes(defaults, JsonArray(listOf(op("background")))),
        )
    }

    @Test
    fun outerBeforePaddingPutsTheNodeAndVariantDecorationBeforeThePadding() {
        assertEquals(
            listOf("background", "padding"),
            orderedTypes(outer, JsonArray(listOf(op("background")))),
        )
        assertEquals(
            listOf("border", "padding"),
            orderedTypes(
                outer,
                variants = mapOf("outline" to ComponentStyleSpec(modifier = listOf(op("border")))),
                variant = "outline",
            ),
        )
    }

    @Test
    fun aVariantsPrependBeatsTheDefaultsOuterBeforePadding() {
        assertEquals(
            listOf("background", "border", "padding"),
            orderedTypes(
                outer,
                node = JsonArray(listOf(op("background"))),
                variants =
                    mapOf(
                        "outline" to
                            ComponentStyleSpec(
                                modifier = listOf(op("border")),
                                modifierOrder = ModifierOrder.PREPEND,
                            )
                    ),
                variant = "outline",
            ),
        )
    }

    @Test
    fun aPressedStateLayerBackgroundLandsBeforeThePadding() {
        val layer =
            ComponentStyleSpec(
                stateLayer =
                    buildJsonObject {
                        put("color", "#FF000000")
                        put("opacity", 0.4)
                    }
            )
        assertEquals(
            listOf("background", "padding"),
            orderedTypes(
                outer,
                states = mapOf("pressed" to layer),
                active = setOf(SduiState.PRESSED),
            ),
        )
    }

    @Test
    fun theNodesOwnArrayKeepsItsOrderUnderOuterBeforePadding() {
        assertEquals(
            listOf("padding:16", "padding:8", "background"),
            orderedTypes(
                outer,
                JsonArray(listOf(op("padding", "all" to 8), op("background"))),
                withPaddingAll = true,
            ),
        )
    }

    @Test
    fun aDefaultsArrayWithPaddingFirstIsNeverRewritten() {
        val ops = listOf(op("padding", "all" to 16), op("background"))
        for (order in ModifierOrder.entries) {
            assertEquals(
                listOf("padding", "background"),
                orderedTypes(ComponentStyleSpec(modifier = ops, modifierOrder = order)),
                "under $order",
            )
        }
    }

    @Test
    fun withoutAThemeOverrideTheNodeArrayIsUntouched() {
        val state = SurfaceState(surfaceId = "surf_1", catalogId = "urn:test:catalog:1.0.0")
        state.updateTheme(ThemeSpec())
        val scope = RenderScope(state, testRenderer)
        val array = JsonArray(listOf(op("padding", "all" to 8), op("background")))
        val node = ComponentNode("btn1", "DsButton", buildJsonObject { put("modifier", array) })
        assertSame(node, scope.resolveEffectiveNode(node))
    }
}
