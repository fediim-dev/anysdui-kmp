package dev.fediim.anysdui.runtime

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Measured
import androidx.compose.ui.layout.VerticalAlignmentLine
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class BasicCatalogConformanceTest {

    private class RecordingRenderer : CatalogRenderer {
        override val catalogId = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"
        override val supportedComponentNames: Set<String> = emptySet()
        val renderedItems = mutableListOf<Pair<String, RenderScope>>()

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            renderedItems.add(node.id to scope)
        }
    }

    @Test
    fun testFormatStringAcceptsValueArgument() {
        val state =
            SurfaceState(
                "surf_main",
                "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json",
            )
        state.dataModel["/user/name"] = JsonPrimitive("Alice")
        val scope = RenderScope(state, RecordingRenderer())

        val specFormatString =
            Json.parseToJsonElement(
                """
            {
                "@call": "formatString",
                "args": {
                    "value": "Hi ${'$'}{/user/name}"
                }
            }
        """
            )

        val resolved = scope.resolveValue(specFormatString)
        assertNotNull(resolved)
        assertEquals("Hi Alice", (resolved as? JsonPrimitive)?.content)
    }

    @Test
    fun testFormatStringWithIndexSystemVariable() {
        val state =
            SurfaceState(
                "surf_main",
                "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json",
            )
        val scope = RenderScope(state, RecordingRenderer(), index = 3)

        val specFormatString =
            Json.parseToJsonElement(
                """
            {
                "@call": "formatString",
                "args": {
                    "value": "Item #${'$'}{@index()}"
                }
            }
        """
            )

        val resolved = scope.resolveValue(specFormatString)
        assertNotNull(resolved)
        assertEquals("Item #3", (resolved as? JsonPrimitive)?.content)
    }

    @Test
    fun testDirectIndexPointerResolution() {
        val state =
            SurfaceState(
                "surf_main",
                "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json",
            )
        val scope = RenderScope(state, RecordingRenderer(), index = 42)

        val directIndex = Json.parseToJsonElement("""{"@path": "@index"}""")
        val resolved = scope.resolveValue(directIndex)
        assertNotNull(resolved)
        assertEquals("42", (resolved as? JsonPrimitive)?.content)
    }

    @Test
    fun testDynamicListTemplateResolution() {
        val state =
            SurfaceState(
                "surf_main",
                "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json",
            )
        val itemsArray =
            Json.parseToJsonElement(
                """
            [
                {"name": "Alpha"},
                {"name": "Beta"},
                {"name": "Gamma"}
            ]
        """
            )
        state.dataModel["/items"] = itemsArray

        val templateNode =
            ComponentNode(
                id = "tpl",
                component = "Text",
                props =
                    JsonObject(
                        buildMap {
                            put("text", Json.parseToJsonElement("""{"@path": "name"}"""))
                        }
                    ),
            )
        state.mutableComponentsForTest()[templateNode.id] = templateNode

        val listNode =
            ComponentNode(
                id = "list1",
                component = "List",
                props =
                    JsonObject(
                        buildMap {
                            put(
                                "children",
                                Json.parseToJsonElement(
                                    """
                    {
                        "componentId": "tpl",
                        "path": "/items"
                    }
                """
                                ),
                            )
                        }
                    ),
            )
        state.mutableComponentsForTest()[listNode.id] = listNode

        val renderer = RecordingRenderer()
        val scope = RenderScope(state, renderer)

        // Verify withPrefix and withIndex scoping for dynamic lists
        val itemScope0 = scope.withIndex(0, "/items/0")
        assertEquals(0, itemScope0.index)
        assertEquals(
            "Alpha",
            (itemScope0.resolveValue(Json.parseToJsonElement("""{"@path": "name"}"""))
                    as? JsonPrimitive)
                ?.content,
        )
        assertEquals(
            "0",
            (itemScope0.resolveValue(Json.parseToJsonElement("""{"@path": "@index"}"""))
                    as? JsonPrimitive)
                ?.content,
        )

        val itemScope1 = scope.withIndex(1, "/items/1")
        assertEquals(1, itemScope1.index)
        assertEquals(
            "Beta",
            (itemScope1.resolveValue(Json.parseToJsonElement("""{"@path": "name"}"""))
                    as? JsonPrimitive)
                ?.content,
        )
        assertEquals(
            "1",
            (itemScope1.resolveValue(Json.parseToJsonElement("""{"@path": "@index"}"""))
                    as? JsonPrimitive)
                ?.content,
        )

        val itemScope2 = scope.withIndex(2, "/items/2")
        assertEquals(2, itemScope2.index)
        assertEquals(
            "Gamma",
            (itemScope2.resolveValue(Json.parseToJsonElement("""{"@path": "name"}"""))
                    as? JsonPrimitive)
                ?.content,
        )
        assertEquals(
            "2",
            (itemScope2.resolveValue(Json.parseToJsonElement("""{"@path": "@index"}"""))
                    as? JsonPrimitive)
                ?.content,
        )
    }

    // FN-01 #337: the spec form of @index, `{call: "@index", args: {offset}}`, inside a template
    // scope.
    @Test
    fun testIndexCallWithOffsetInTemplateScope() {
        val state =
            SurfaceState(
                "surf_main",
                "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json",
            )
        state.dataModel["/players"] = Json.parseToJsonElement("""["Ann", "Bob", "Cid"]""")
        val itemScope = RenderScope(state, RecordingRenderer()).withIndex(2, "/players/2")

        val resolved =
            itemScope.resolveValue(
                Json.parseToJsonElement("""{"@call": "@index", "args": {"offset": 1}}""")
            )

        assertEquals("3", (resolved as? JsonPrimitive)?.content)
    }

    // FN-01 #337: an empty relative path inside a template scope is the current item itself.
    @Test
    fun testEmptyPathResolvesToTemplateItem() {
        val state =
            SurfaceState(
                "surf_main",
                "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json",
            )
        state.dataModel["/tasks"] = Json.parseToJsonElement("""["Buy Milk", "Walk Dog"]""")
        val itemScope = RenderScope(state, RecordingRenderer()).withIndex(1, "/tasks/1")

        val resolved = itemScope.resolveValue(Json.parseToJsonElement("""{"@path": ""}"""))

        assertEquals("Walk Dog", (resolved as? JsonPrimitive)?.content)
    }

    // --- #339: `weight` applies in Row and Column scopes and is reported elsewhere ---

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
     * [Invariant] Synchronous and coroutine-free, so it runs in commonTest on JVM, JS and WasmJs.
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

    private class RecordingRowScope(val weights: MutableList<Float>) : RowScope {
        override fun Modifier.weight(weight: Float, fill: Boolean): Modifier = also {
            weights += weight
        }

        override fun Modifier.align(alignment: Alignment.Vertical): Modifier = this

        override fun Modifier.alignBy(alignmentLine: HorizontalAlignmentLine): Modifier = this

        override fun Modifier.alignBy(alignmentLineBlock: (Measured) -> Int): Modifier = this

        override fun Modifier.alignByBaseline(): Modifier = this
    }

    private class RecordingColumnScope(val weights: MutableList<Float>) : ColumnScope {
        override fun Modifier.weight(weight: Float, fill: Boolean): Modifier = also {
            weights += weight
        }

        override fun Modifier.align(alignment: Alignment.Horizontal): Modifier = this

        override fun Modifier.alignBy(alignmentLine: VerticalAlignmentLine): Modifier = this

        override fun Modifier.alignBy(alignmentLineBlock: (Measured) -> Int): Modifier = this
    }

    private val weightedNode = ComponentNode("w", "Text", buildJsonObject { put("weight", 2) })

    /** Resolves [weightedNode]'s modifier under [provide] and returns the diagnostics reported. */
    private fun modifierDiagnostics(
        provide: @Composable (@Composable () -> Unit) -> Unit
    ): List<String> {
        val scope = RenderScope(SurfaceState("s1", "urn:test"), RecordingRenderer())
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            composeOnce { provide { scope.modifier(weightedNode, emptyList()) } }
        } finally {
            SduiDiagnostics.handler = original
        }
        return diagnostics
    }

    @Test
    fun weightAppliesInRowScope() {
        val weights = mutableListOf<Float>()
        val diagnostics = modifierDiagnostics { content ->
            CompositionLocalProvider(LocalRowScope provides RecordingRowScope(weights)) {
                content()
            }
        }
        assertEquals(listOf(2f), weights)
        assertTrue(
            diagnostics.none { "weight" in it },
            "no weight diagnostic expected: $diagnostics",
        )
    }

    @Test
    fun weightAppliesInColumnScope() {
        val weights = mutableListOf<Float>()
        val diagnostics = modifierDiagnostics { content ->
            CompositionLocalProvider(LocalColumnScope provides RecordingColumnScope(weights)) {
                content()
            }
        }
        assertEquals(listOf(2f), weights)
        assertTrue(
            diagnostics.none { "weight" in it },
            "no weight diagnostic expected: $diagnostics",
        )
    }

    /**
     * #546: a top-level weight that is a zero 32-bit float is no weight, applied nowhere and
     * unreported.
     */
    @Test
    fun aZeroWeightPropertyIsNotAppliedAndNotReported() {
        for (text in listOf("0", "-0", "1e-50")) {
            val node =
                ComponentNode(
                    "w",
                    "Text",
                    buildJsonObject { put("weight", Json.parseToJsonElement(text)) },
                )
            // 0: no scope, 1: a row, 2: a column.
            for (index in 0..2) {
                val weights = mutableListOf<Float>()
                val scope = RenderScope(SurfaceState("s1", "urn:test"), RecordingRenderer())
                val diagnostics = mutableListOf<String>()
                val original = SduiDiagnostics.handler
                SduiDiagnostics.handler = { diagnostics += it }
                try {
                    composeOnce {
                        CompositionLocalProvider(
                            LocalRowScope provides
                                (if (index == 1) RecordingRowScope(weights) else null),
                            LocalColumnScope provides
                                (if (index == 2) RecordingColumnScope(weights) else null),
                        ) {
                            scope.modifier(node, emptyList())
                        }
                    }
                } finally {
                    SduiDiagnostics.handler = original
                }
                assertTrue(weights.isEmpty(), "weight() was called for $text in scope $index")
                assertTrue(
                    diagnostics.none { "weight" in it },
                    "no weight diagnostic expected for $text in scope $index: $diagnostics",
                )
            }
        }
    }

    /** #542: Compose's weight() throws on these, so neither route may reach it. */
    @Test
    fun anUnusableWeightIsNeverAppliedAndIsReportedOnce() {
        val properties =
            listOf(JsonPrimitive(-0.5), JsonPrimitive(-1), JsonPrimitive("NaN")).map { weight ->
                ComponentNode("w", "Text", buildJsonObject { put("weight", weight) }) to
                    emptyList<ModifierOp>()
            }
        val ops =
            listOf(0f, -1f, Float.NaN).map { weight ->
                ComponentNode("w", "Text", buildJsonObject {}) to
                    listOf<ModifierOp>(ModifierOp.Weight(weight, fill = true))
            }
        for ((node, nodeOps) in properties + ops) {
            val weights = mutableListOf<Float>()
            val scope = RenderScope(SurfaceState("s1", "urn:test"), RecordingRenderer())
            val diagnostics = mutableListOf<String>()
            val original = SduiDiagnostics.handler
            SduiDiagnostics.handler = { diagnostics += it }
            try {
                composeOnce {
                    CompositionLocalProvider(LocalRowScope provides RecordingRowScope(weights)) {
                        scope.modifier(node, nodeOps)
                    }
                }
            } finally {
                SduiDiagnostics.handler = original
            }
            assertTrue(weights.isEmpty(), "weight() was called for ${node.props} $nodeOps")
            // #1083: one fixed line that names the surface and no component.
            assertEquals(
                listOf(
                    "AnySDUI: surface 's1': a 'weight' that is not a finite number above zero is ignored"
                ),
                diagnostics.filter { "weight" in it },
                "diagnostics for ${node.props} $nodeOps",
            )
        }
    }

    @Test
    fun weightOutsideRowAndColumnIsReported() {
        val diagnostics = modifierDiagnostics { content -> content() }
        assertEquals(
            listOf(
                "AnySDUI: surface 's1': a 'weight' outside a ColumnScope or RowScope is ignored"
            ),
            diagnostics.filter { "weight" in it },
        )
    }
}
