package dev.fediim.anysdui.runtime

import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlin.test.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class ModifierDecoderTest {

    // Simple Unit Applier for Compose composition runner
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
        // The `size` and `sizeIn` ops read the density; a bare composition has none.
        composition.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), content = block)
        }
        recomposer.close()
        recomposer.join()
        job.cancel()
    }

    @Test
    fun testModifierOrdering() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:1"
                override val supportedComponentNames: Set<String> = emptySet()

                @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val resolver =
            object : ResourceResolver {
                @Composable
                override fun resolveColor(token: String) = androidx.compose.ui.graphics.Color.Blue

                @Composable
                override fun resolveTypography(token: String) = androidx.compose.ui.text.TextStyle()

                @Composable
                override fun resolveIcon(token: String) =
                    androidx.compose.ui.graphics.vector.ImageVector.Builder(
                            name = "dummy",
                            defaultWidth = 24.dp,
                            defaultHeight = 24.dp,
                            viewportWidth = 24f,
                            viewportHeight = 24f,
                        )
                        .build()
            }
        val scope = RenderScope(state, renderer, resolver)

        val modifierJson = buildJsonArray {
            add(
                buildJsonObject {
                    put("type", "padding")
                    put("all", 8)
                }
            )
            add(
                buildJsonObject {
                    put("type", "background")
                    put("color", "primary")
                }
            )
            add(
                buildJsonObject {
                    put("type", "fillMaxWidth")
                }
            )
            add(
                buildJsonObject {
                    put("type", "unknownModifierOp")
                }
            )
        }
        val node = ComponentNode("root", "DsRow", buildJsonObject { put("modifier", modifierJson) })

        var resolvedModifier: Modifier = Modifier
        runComposeTest {
            resolvedModifier = scope.modifier(node, "modifier")
        }

        val elements = mutableListOf<String>()
        resolvedModifier.foldIn(Unit) { _, element ->
            elements.add(element::class.simpleName ?: "")
        }

        // Verify that elements are present
        assertTrue(elements.any { it.contains("Padding") }, "Should contain Padding element")
        assertTrue(elements.any { it.contains("Background") }, "Should contain Background element")
        assertTrue(
            elements.any { it.contains("Size") || it.contains("Fill") },
            "Should contain Fill element",
        )

        // Assert ordering is respected
        val paddingIndex = elements.indexOfFirst { it.contains("Padding") }
        val backgroundIndex = elements.indexOfFirst { it.contains("Background") }
        val fillIndex = elements.indexOfFirst { it.contains("Size") || it.contains("Fill") }

        assertTrue(paddingIndex < backgroundIndex, "Padding must be before Background")
        assertTrue(backgroundIndex < fillIndex, "Background must be before Fill")
    }

    @Test
    fun testScopedAndStandardModifiers() {
        val state = SurfaceState("surf_2", "urn:catalog:1")
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:1"
                override val supportedComponentNames: Set<String> = emptySet()

                @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val scope = RenderScope(state, renderer)

        val modifierJson = buildJsonArray {
            add(
                buildJsonObject {
                    put("type", "fillMaxHeight")
                }
            )
            add(
                buildJsonObject {
                    put("type", "fillMaxSize")
                }
            )
            add(
                buildJsonObject {
                    put("type", "weight")
                    put("weight", 2.5)
                    put("fill", false)
                }
            )
            add(
                buildJsonObject {
                    put("type", "alignHorizontally")
                    put("alignment", "CenterHorizontally")
                }
            )
            add(
                buildJsonObject {
                    put("type", "alignVertically")
                    put("alignment", "CenterVertically")
                }
            )
            add(
                buildJsonObject {
                    put("type", "align")
                    put("alignment", "BottomEnd")
                }
            )
        }
        val node =
            ComponentNode("child", "DsText", buildJsonObject { put("modifier", modifierJson) })

        var resolvedModifier: Modifier = Modifier

        val mockColumnScope =
            object : androidx.compose.foundation.layout.ColumnScope {
                override fun Modifier.align(
                    alignment: androidx.compose.ui.Alignment.Horizontal
                ): Modifier = this.then(object : Modifier.Element {})

                override fun Modifier.weight(weight: Float, fill: Boolean): Modifier =
                    this.then(object : Modifier.Element {})

                override fun Modifier.alignBy(
                    alignmentLine: androidx.compose.ui.layout.VerticalAlignmentLine
                ): Modifier = this

                override fun Modifier.alignBy(
                    alignmentLineBlock: (androidx.compose.ui.layout.Measured) -> Int
                ): Modifier = this
            }
        val mockRowScope =
            object : androidx.compose.foundation.layout.RowScope {
                override fun Modifier.align(
                    alignment: androidx.compose.ui.Alignment.Vertical
                ): Modifier = this.then(object : Modifier.Element {})

                override fun Modifier.weight(weight: Float, fill: Boolean): Modifier =
                    this.then(object : Modifier.Element {})

                override fun Modifier.alignBy(
                    alignmentLine: androidx.compose.ui.layout.HorizontalAlignmentLine
                ): Modifier = this

                override fun Modifier.alignBy(
                    alignmentLineBlock: (androidx.compose.ui.layout.Measured) -> Int
                ): Modifier = this

                override fun Modifier.alignByBaseline(): Modifier = this
            }
        val mockBoxScope =
            object : androidx.compose.foundation.layout.BoxScope {
                override fun Modifier.align(alignment: androidx.compose.ui.Alignment): Modifier =
                    this.then(object : Modifier.Element {})

                override fun Modifier.matchParentSize(): Modifier = this
            }

        runComposeTest {
            CompositionLocalProvider(
                LocalColumnScope provides mockColumnScope,
                LocalRowScope provides mockRowScope,
                LocalBoxScope provides mockBoxScope,
            ) {
                resolvedModifier = scope.modifier(node, "modifier")
            }
        }

        val elements = mutableListOf<String>()
        resolvedModifier.foldIn(Unit) { _, element ->
            elements.add(element::class.simpleName ?: "")
        }

        assertTrue(
            elements.any { it.contains("Size") || it.contains("Fill") },
            "Should contain standard sizing elements",
        )
        assertEquals(
            6,
            elements.size,
            "Modifier chain should contain exactly 6 elements. Found elements: $elements",
        )
    }

    @Test
    fun testBackgroundModifierColorRefResolution() {
        val state = SurfaceState("surf_bg_1", "urn:catalog:1")
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:1"
                override val supportedComponentNames: Set<String> = emptySet()

                @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        var resolvedToken: String? = null
        val resolver =
            object : ResourceResolver {
                @Composable
                override fun resolveColor(token: String): androidx.compose.ui.graphics.Color {
                    resolvedToken = token
                    return androidx.compose.ui.graphics.Color(0xFF112233)
                }

                @Composable
                override fun resolveTypography(token: String) = androidx.compose.ui.text.TextStyle()

                @Composable
                override fun resolveIcon(token: String) =
                    androidx.compose.ui.graphics.vector.ImageVector.Builder(
                            name = "dummy",
                            defaultWidth = 24.dp,
                            defaultHeight = 24.dp,
                            viewportWidth = 24f,
                            viewportHeight = 24f,
                        )
                        .build()
            }
        val scope = RenderScope(state, renderer, resolver)

        // 1. Theme token object resolution
        val tokenNode =
            ComponentNode(
                "node_token",
                "DsCard",
                buildJsonObject {
                    put(
                        "modifier",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "background")
                                    put(
                                        "color",
                                        buildJsonObject {
                                            put("type", "color")
                                            put("value", "primary")
                                        },
                                    )
                                }
                            )
                        },
                    )
                },
            )

        var tokenModifier: Modifier = Modifier
        runComposeTest {
            tokenModifier = scope.modifier(tokenNode, "modifier")
        }
        assertEquals("primary", resolvedToken)
        val tokenElements = mutableListOf<String>()
        tokenModifier.foldIn(Unit) { _, element ->
            tokenElements.add(element::class.simpleName ?: "")
        }
        assertTrue(tokenElements.any { it.contains("Background") })

        // 2. ARGB Hex object resolution (#FF6750A4)
        val hexNode =
            ComponentNode(
                "node_hex",
                "DsCard",
                buildJsonObject {
                    put(
                        "modifier",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "background")
                                    put(
                                        "color",
                                        buildJsonObject {
                                            put("type", "color")
                                            put("value", "#FF6750A4")
                                        },
                                    )
                                }
                            )
                        },
                    )
                },
            )

        var hexModifier: Modifier = Modifier
        runComposeTest {
            hexModifier = scope.modifier(hexNode, "modifier")
        }
        val hexElements = mutableListOf<String>()
        hexModifier.foldIn(Unit) { _, element -> hexElements.add(element::class.simpleName ?: "") }
        assertTrue(hexElements.any { it.contains("Background") })

        // 3. Backward compatible string primitive resolution
        val compatNode =
            ComponentNode(
                "node_compat",
                "DsCard",
                buildJsonObject {
                    put(
                        "modifier",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "background")
                                    put("color", "primary")
                                }
                            )
                        },
                    )
                },
            )

        var compatModifier: Modifier = Modifier
        runComposeTest {
            compatModifier = scope.modifier(compatNode, "modifier")
        }
        val compatElements = mutableListOf<String>()
        compatModifier.foldIn(Unit) { _, element ->
            compatElements.add(element::class.simpleName ?: "")
        }
        assertTrue(compatElements.any { it.contains("Background") })
    }

    /**
     * Before #200 every case here threw `IllegalArgumentException` out of composition. The
     * assertions changed because the specified behaviour changed: a structural defect is now a
     * decode failure the renderer routes to an error component, and an unresolvable token degrades
     * with a diagnostic. The inputs are unchanged.
     */
    @Test
    fun testBackgroundModifierMalformedColorDegradesWithoutThrowing() {
        val state = SurfaceState("surf_bg_err", "urn:catalog:1")
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:1"
                override val supportedComponentNames: Set<String> = emptySet()

                @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        // Mirrors every generated resolver (`resolveDsColor`'s else branch): report and fall back,
        // never throw. This fake threw before #200, which is the only reason the old test could
        // assert a throw from a composable at all.
        val resolver =
            object : ResourceResolver {
                @Composable
                override fun resolveColor(token: String): androidx.compose.ui.graphics.Color =
                    if (token == "knownToken") androidx.compose.ui.graphics.Color.Red
                    else androidx.compose.ui.graphics.Color.Unspecified

                @Composable
                override fun resolveTypography(token: String) = androidx.compose.ui.text.TextStyle()

                @Composable
                override fun resolveIcon(token: String) =
                    androidx.compose.ui.graphics.vector.ImageVector.Builder(
                            name = "dummy",
                            defaultWidth = 24.dp,
                            defaultHeight = 24.dp,
                            viewportWidth = 24f,
                            viewportHeight = 24f,
                        )
                        .build()
            }
        val scope = RenderScope(state, renderer, resolver)
        val scopeNoResolver = RenderScope(state, renderer, null)

        fun backgroundNode(id: String, value: String?) =
            ComponentNode(
                id,
                "DsCard",
                buildJsonObject {
                    put(
                        "modifier",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "background")
                                    if (value != null) {
                                        put(
                                            "color",
                                            buildJsonObject {
                                                put("type", "color")
                                                put("value", value)
                                            },
                                        )
                                    }
                                }
                            )
                        },
                    )
                },
            )

        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { message -> diagnostics.add(message) }
        try {
            // 1. Malformed hex is a structural defect: the decode fails, so a generated renderer
            //    routes it to RenderErrorComponent instead of styling the node.
            val invalidHexNode = backgroundNode("err_1", "#invalidHex")
            assertTrue(
                decodeModifierOps(invalidHexNode, "modifier").isFailure,
                "a malformed hex colour must fail decoding",
            )

            // 2. An unknown token decodes fine — resolution is deferred to composition, where it
            //    degrades rather than throwing.
            val unknownTokenNode = backgroundNode("err_2", "nonExistentToken")
            assertTrue(decodeModifierOps(unknownTokenNode, "modifier").isSuccess)
            diagnostics.clear()
            runComposeTest { scope.modifier(unknownTokenNode, "modifier") }
            assertTrue(
                diagnostics.any { it.contains("nonExistentToken") },
                "an unresolvable token must be reported; got $diagnostics",
            )

            // 3. No resolver installed at all — the production configuration today. Same
            // degradation.
            val noResolverNode = backgroundNode("err_no_res", "primary")
            diagnostics.clear()
            runComposeTest { scopeNoResolver.modifier(noResolverNode, "modifier") }
            assertTrue(
                diagnostics.any { it.contains("primary") },
                "an absent resolver must be reported; got $diagnostics",
            )

            // 4. A background op with no colour at all is structurally invalid.
            val missingColorNode = backgroundNode("err_3", null)
            assertTrue(
                decodeModifierOps(missingColorNode, "modifier").isFailure,
                "a background op without a colour must fail decoding",
            )

            // 5. The valid sibling case still resolves, so the degradation above is not blanket.
            val validNode = backgroundNode("ok_1", "knownToken")
            runComposeTest { scope.modifier(validNode, "modifier") }
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    @Test
    fun testParseHexColorOrNullRejectsMalformedLiterals() {
        assertNotNull(parseHexColorOrNull("#FF6750A4"))
        assertNotNull(parseHexColorOrNull("#6750A4"))
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF112233.toInt()),
            parseHexColorOrNull("#112233"),
        )
        assertNull(parseHexColorOrNull("#12"), "too short")
        // Correct length but not hex. The arithmetic parse would raise NumberFormatException here,
        // which is the uncaught path #200 removes.
        assertNull(parseHexColorOrNull("#GGGGGG"), "correct length, non-hex characters")
        assertNull(parseHexColorOrNull(""), "empty")
        assertNull(parseHexColorOrNull("6750A4"), "missing leading #")
    }

    @Test
    fun testProtocolDocSection4ExampleMatchesCode() {
        val state = SurfaceState("surf_doc", "urn:catalog:1")
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:1"
                override val supportedComponentNames: Set<String> = emptySet()

                @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val resolver =
            object : ResourceResolver {
                @Composable
                override fun resolveColor(token: String) = androidx.compose.ui.graphics.Color.Gray

                @Composable
                override fun resolveTypography(token: String) = androidx.compose.ui.text.TextStyle()

                @Composable
                override fun resolveIcon(token: String) =
                    androidx.compose.ui.graphics.vector.ImageVector.Builder(
                            name = "dummy",
                            defaultWidth = 24.dp,
                            defaultHeight = 24.dp,
                            viewportWidth = 24f,
                            viewportHeight = 24f,
                        )
                        .build()
            }
        val scope = RenderScope(state, renderer, resolver)

        // Exact JSON snippet from docs/reference/protocol/modifiers.md §4
        val docJsonSnippet =
            """
            [
              { "type": "padding", "all": 16 },
              { "type": "fillMaxWidth" },
              { "type": "background", "color": { "type": "color", "value": "surfaceVariant" } },
              { "type": "clickable", "action": { "name": "cardTapped" } }
            ]
            """
                .trimIndent()

        val jsonArray =
            kotlinx.serialization.json.Json.parseToJsonElement(docJsonSnippet)
                as kotlinx.serialization.json.JsonArray
        val node =
            ComponentNode("card_doc", "DsCard", buildJsonObject { put("modifier", jsonArray) })

        var resolvedModifier: Modifier = Modifier
        runComposeTest {
            resolvedModifier = scope.modifier(node, "modifier")
        }

        val elements = mutableListOf<String>()
        resolvedModifier.foldIn(Unit) { _, element ->
            elements.add(element::class.simpleName ?: "")
        }

        assertTrue(elements.any { it.contains("Padding") }, "Should contain Padding")
        assertTrue(
            elements.any { it.contains("Fill") || it.contains("Size") },
            "Should contain FillMaxWidth",
        )
        assertTrue(elements.any { it.contains("Background") }, "Should contain Background")
        assertTrue(
            elements.any { it.contains("Clickable") || it.contains("CombinedClickable") },
            "Should contain Clickable",
        )
        assertEquals(4, elements.size, "Should contain exactly 4 modifier elements in order")
    }

    @Test
    fun testExtendedModifierOperationsAppliedToComposeModifier() {
        val state = SurfaceState("surf_ext", "urn:catalog:1")
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:1"
                override val supportedComponentNames: Set<String> = emptySet()

                @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val resolver =
            object : ResourceResolver {
                @Composable
                override fun resolveColor(token: String) = androidx.compose.ui.graphics.Color.Red

                @Composable
                override fun resolveTypography(token: String) = androidx.compose.ui.text.TextStyle()

                @Composable
                override fun resolveIcon(token: String) =
                    androidx.compose.ui.graphics.vector.ImageVector.Builder(
                            name = "dummy",
                            defaultWidth = 24.dp,
                            defaultHeight = 24.dp,
                            viewportWidth = 24f,
                            viewportHeight = 24f,
                        )
                        .build()
            }
        val scope = RenderScope(state, renderer, resolver)

        val modifierJson = buildJsonArray {
            add(
                buildJsonObject {
                    put("type", "border")
                    put("width", 2)
                    put("color", "#FF0000")
                }
            )
            add(
                buildJsonObject {
                    put("type", "clip")
                    putJsonObject("shape") { put("type", "circle") }
                }
            )
            add(
                buildJsonObject {
                    put("type", "shadow")
                    put("elevation", 4)
                }
            )
            add(
                buildJsonObject {
                    put("type", "alpha")
                    put("alpha", 0.5)
                }
            )
            add(
                buildJsonObject {
                    put("type", "sizeIn")
                    put("minWidth", 50)
                    put("maxWidth", 200)
                }
            )
            add(
                buildJsonObject {
                    put("type", "aspectRatio")
                    put("ratio", 1.5)
                }
            )
            add(
                buildJsonObject {
                    put("type", "offset")
                    put("x", 10)
                    put("y", 20)
                }
            )
            add(
                buildJsonObject {
                    put("type", "rotate")
                    put("degrees", 45)
                }
            )
            add(
                buildJsonObject {
                    put("type", "scale")
                    put("scaleX", 1.2)
                    put("scaleY", 1.2)
                }
            )
            add(
                buildJsonObject {
                    put("type", "zIndex")
                    put("z", 2)
                }
            )
            add(
                buildJsonObject {
                    put("type", "testTag")
                    put("tag", "custom_tag")
                }
            )
            add(
                buildJsonObject {
                    put("type", "wrapContentWidth")
                    put("align", "CenterHorizontally")
                }
            )
            add(
                buildJsonObject {
                    put("type", "background")
                    putJsonObject("brush") {
                        put("type", "solid")
                        putJsonObject("color") {
                            put("type", "color")
                            put("value", "#00FF00")
                        }
                    }
                }
            )
            add(
                buildJsonObject {
                    put("type", "fillMaxWidth")
                    put("fraction", 0.8)
                }
            )
            add(
                buildJsonObject {
                    put("type", "clickable")
                    putJsonObject("action") { put("name", "tap") }
                    put("role", "button")
                    put("indication", "none")
                }
            )
        }
        val node =
            ComponentNode("node_ext", "DsBox", buildJsonObject { put("modifier", modifierJson) })

        var resolvedModifier: Modifier = Modifier
        runComposeTest {
            resolvedModifier = scope.modifier(node, "modifier")
        }

        val elements = mutableListOf<String>()
        resolvedModifier.foldIn(Unit) { _, element ->
            elements.add(element::class.simpleName ?: "")
        }

        // Verify key modifier elements are present in resolved chain
        assertTrue(
            elements.any { it.contains("Border") },
            "Should contain Border element: $elements",
        )
        assertTrue(
            elements.any { it.contains("Clip") || it.contains("GraphicsLayer") },
            "Should contain Clip element: $elements",
        )
        assertTrue(
            elements.any { it.contains("Shadow") || it.contains("GraphicsLayer") },
            "Should contain Shadow element: $elements",
        )
        assertTrue(
            elements.any { it.contains("Alpha") || it.contains("GraphicsLayer") },
            "Should contain Alpha element: $elements",
        )
        assertTrue(elements.any { it.contains("Size") }, "Should contain Size element: $elements")
        assertTrue(
            elements.any { it.contains("AspectRatio") },
            "Should contain AspectRatio element: $elements",
        )
        assertTrue(
            elements.any { it.contains("Offset") },
            "Should contain Offset element: $elements",
        )
        assertTrue(
            elements.any { it.contains("ZIndex") || it.contains("Layout") },
            "Should contain ZIndex element: $elements",
        )
        assertTrue(
            elements.any { it.contains("TestTag") },
            "Should contain TestTag element: $elements",
        )
        assertTrue(
            elements.any { it.contains("WrapContent") },
            "Should contain WrapContent element: $elements",
        )
        assertTrue(
            elements.any { it.contains("Background") },
            "Should contain Background element: $elements",
        )
        assertTrue(
            elements.any { it.contains("Fill") || it.contains("Size") },
            "Should contain FillMaxWidth element: $elements",
        )
        assertTrue(
            elements.any {
                it.contains("Clickable") ||
                    it.contains("CombinedClickable") ||
                    it.contains("Semantics")
            },
            "Should contain Clickable element: $elements",
        )
    }

    @Test
    fun testComplexChainOrderPreservedEndToEnd() {
        val state = SurfaceState("surf_chain", "urn:catalog:1")
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:1"
                override val supportedComponentNames: Set<String> = emptySet()

                @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val resolver =
            object : ResourceResolver {
                @Composable
                override fun resolveColor(token: String) = androidx.compose.ui.graphics.Color.Blue

                @Composable
                override fun resolveTypography(token: String) = androidx.compose.ui.text.TextStyle()

                @Composable
                override fun resolveIcon(token: String) =
                    androidx.compose.ui.graphics.vector.ImageVector.Builder(
                            name = "dummy",
                            defaultWidth = 24.dp,
                            defaultHeight = 24.dp,
                            viewportWidth = 24f,
                            viewportHeight = 24f,
                        )
                        .build()
            }
        val scope = RenderScope(state, renderer, resolver)

        // Chain: padding (inner) -> background -> padding (outer) -> border
        val modifierJson = buildJsonArray {
            add(
                buildJsonObject {
                    put("type", "padding")
                    put("all", 4)
                }
            )
            add(
                buildJsonObject {
                    put("type", "background")
                    put("color", "#FF0000")
                }
            )
            add(
                buildJsonObject {
                    put("type", "padding")
                    put("all", 8)
                }
            )
            add(
                buildJsonObject {
                    put("type", "border")
                    put("width", 1)
                    put("color", "#00FF00")
                }
            )
        }
        val node =
            ComponentNode("node_chain", "DsBox", buildJsonObject { put("modifier", modifierJson) })

        var resolvedModifier: Modifier = Modifier
        runComposeTest {
            resolvedModifier = scope.modifier(node, "modifier")
        }

        val elements = mutableListOf<String>()
        resolvedModifier.foldIn(Unit) { _, element ->
            elements.add(element::class.simpleName ?: "")
        }

        val paddingIndices = elements.mapIndexedNotNull { idx, name ->
            if (name.contains("Padding")) idx else null
        }
        val backgroundIdx = elements.indexOfFirst { it.contains("Background") }
        val borderIdx = elements.indexOfFirst { it.contains("Border") }

        assertEquals(2, paddingIndices.size, "Should have 2 padding elements")
        assertTrue(paddingIndices[0] < backgroundIdx, "Inner padding must precede background")
        assertTrue(backgroundIdx < paddingIndices[1], "Background must precede outer padding")
        assertTrue(paddingIndices[1] < borderIdx, "Outer padding must precede border")
    }

    /**
     * #423 part 3: the three modifier diagnostics cut the ids and names they repeat. A decode
     * failure that repeats a long type is bounded by `diagnosticText` at 512 characters.
     */
    @Test
    fun testModifierDiagnosticsCutTheIdsAndNamesTheyRepeat() {
        val long = "x".repeat(100_000)
        val scope =
            RenderScope(
                SurfaceState("surf_long", "urn:catalog:1"),
                object : CatalogRenderer {
                    override val catalogId = "urn:catalog:1"
                    override val supportedComponentNames: Set<String> = emptySet()

                    @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
                },
            )
        val boxScope =
            object : androidx.compose.foundation.layout.BoxScope {
                override fun Modifier.align(alignment: androidx.compose.ui.Alignment): Modifier =
                    this

                override fun Modifier.matchParentSize(): Modifier = this
            }

        fun lineOf(id: String, ops: kotlinx.serialization.json.JsonElement): String {
            val lines = mutableListOf<String>()
            val original = SduiDiagnostics.handler
            SduiDiagnostics.handler = { lines += it }
            try {
                val node = ComponentNode(id, "DsText", buildJsonObject { put("modifier", ops) })
                runComposeTest {
                    CompositionLocalProvider(LocalBoxScope provides boxScope) {
                        scope.modifier(node, "modifier")
                    }
                }
            } finally {
                SduiDiagnostics.handler = original
            }
            return lines.single()
        }
        fun op(vararg fields: Pair<String, String>) = buildJsonObject {
            fields.forEach { (key, value) -> put(key, value) }
        }

        val lines =
            listOf(
                lineOf(long, buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("x")) }),
                lineOf(long, buildJsonArray { add(op("type" to long)) }),
                lineOf(long, buildJsonArray { add(op("type" to "align", "alignment" to long)) }),
            )
        for (line in lines) {
            assertTrue(
                line.length < 300 && '\n' !in line,
                "${line.length} characters: ${line.take(80)}",
            )
        }
        val shape = buildJsonObject {
            put("type", "clip")
            put("shape", buildJsonObject { put("type", long) })
        }
        val failure = lineOf("n", buildJsonArray { add(shape) })
        assertTrue(failure.length < 700 && '\n' !in failure, "${failure.length} characters")
    }

    @Test
    fun aMalformedModifierValueIsReportedOncePerValueAcrossRecompositions() {
        val lines = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { lines.add(it) }
        try {
            val id = "memo-ops-1746"
            val bad = buildJsonArray { add(JsonPrimitive("not-ops-1")) }
            val bad2 = buildJsonArray { add(JsonPrimitive("not-ops-2")) }
            fun reports() = lines.count { it.contains("'$id'") }
            val renderer =
                object : CatalogRenderer {
                    override val catalogId = "urn:catalog:1"
                    override val supportedComponentNames: Set<String> = emptySet()

                    @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
                }
            val scope = RenderScope(SurfaceState("surf_memo", "urn:catalog:1"), renderer)
            runBlocking {
                val ticks = mutableStateOf(0)
                val value = mutableStateOf<JsonElement?>(bad)
                val clock = BroadcastFrameClock()
                val recomposer = Recomposer(coroutineContext + clock)
                val composition = Composition(applier = UnitApplier(), parent = recomposer)
                val job = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
                var frame = 0L
                suspend fun settle() {
                    Snapshot.sendApplyNotifications()
                    kotlinx.coroutines.yield()
                    clock.sendFrame(++frame)
                    kotlinx.coroutines.yield()
                }
                composition.setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f)) {
                        ticks.value
                        val props = buildJsonObject { value.value?.let { put("modifier", it) } }
                        scope.modifier(ComponentNode(id, "DsRow", props), "modifier")
                    }
                }
                settle()
                repeat(2) {
                    ticks.value += 1
                    settle()
                }
                assertEquals(1, reports())
                value.value = bad2
                settle()
                assertEquals(2, reports())
                value.value = null
                settle()
                assertEquals(2, reports())
                recomposer.close()
                recomposer.join()
                job.cancel()
            }
        } finally {
            SduiDiagnostics.handler = original
        }
    }
}
