package dev.fediim.anysdui.runtime

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@OptIn(ExperimentalTestApi::class)
class LazyTemplateRowsTest {

    private fun state(
        surfaceId: String,
        items: JsonArray,
        extra: List<JsonObject> = emptyList(),
        root: JsonObject = comp("root", "Lazy", "children" to template("/items")),
    ): SurfaceState {
        val state = SurfaceState(surfaceId, "urn:test:rows")
        state.apply(
            CreateSurface(
                surfaceId,
                "urn:test:rows",
                components = listOf(root, comp("cell", "Cell")) + extra,
                dataModel =
                    buildJsonObject {
                        put("items", items)
                        put("notarray", "x")
                    },
            )
        )
        return state
    }

    private fun names(n: Int) = JsonArray(List(n) { item("item $it") })

    private fun androidx.compose.ui.test.ComposeUiTest.show(
        state: SurfaceState,
        probe: CatalogRenderer,
        budget: RenderBudget = RenderBudget(SurfaceHost.MAX_RENDERED_COMPONENTS),
        scopeOf: (SurfaceState, CatalogRenderer, RenderBudget) -> RenderScope = { s, r, b ->
            RenderScope(s, r, errorComponent = { n, _ -> BasicText("err:${n.id}") }, budget = b)
        },
    ) {
        setContent {
            val scope = remember { scopeOf(state, probe, budget) }
            RenderRoot(scope, state.components.getValue("root"))
        }
        waitForIdle()
    }

    @Test
    fun onlyTheRowsInViewAreComposed() = runComposeUiTest {
        val probe = RowProbe()
        show(state("lazy-count", names(1000)), probe)
        assertTrue(probe.active.size in 10..11, "active ${probe.active.size}")
        assertFalse("item 999" in probe.active)
        runOnIdle { kotlinx.coroutines.runBlocking { probe.listState.scrollToItem(990) } }
        waitForIdle()
        assertTrue("item 999" in probe.active)
        assertFalse("item 0" in probe.active)
    }

    @Test
    fun aRefusedVisibleRowDrawsThePlaceholderAndIsGrantedAfterAScroll() = runComposeUiTest {
        val probe = RowProbe()
        // 12 of 20 units are held elsewhere and the root takes one: 7 rows are granted, the other
        // visible rows are refused. A lazy list lists at most `limit` rows.
        val budget = RenderBudget(20)
        repeat(12) { assertTrue(budget.tryAcquire()) }
        show(state("lazy-budget", names(30)), probe, budget)
        assertEquals(7, probe.active.size)
        assertTrue(
            onAllNodesWithText("err:cell", useUnmergedTree = true).fetchSemanticsNodes().size >= 3
        )
        runOnIdle { kotlinx.coroutines.runBlocking { probe.listState.scrollToItem(15) } }
        waitForIdle()
        assertEquals(20, probe.listState.layoutInfo.totalItemsCount)
        assertEquals(12 + 1 + probe.active.size, budget.live)
        assertEquals(7, probe.active.size, "the rows now visible are granted")
        assertFalse("item 0" in probe.active)
    }

    private class NullProbe(val seen: MutableMap<String, Boolean>) : CatalogRenderer {
        override val catalogId = "urn:test:rows"
        override val supportedComponentNames = setOf("Box", "Probe", "Cell")

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            when (node.component) {
                "Box" -> scope.RenderChildren(node, "children")
                "Probe" -> {
                    val deep = (node["deep"] as? JsonPrimitive)?.content == "true"
                    val ancestors =
                        if (deep) (0..SurfaceHost.MAX_NESTING_DEPTH + 1).map { "x$it" }.toSet()
                        else LocalRenderAncestors.current
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalRenderAncestors provides ancestors
                    ) {
                        seen[node.id] = scope.rememberTemplateRows(node, "children") != null
                        scope.RenderChildren(node, "children")
                    }
                }
            }
        }
    }

    @Test
    fun rowsAreNullWhereRenderChildrenDrawsAPlaceholder() = runComposeUiTest {
        val seen = mutableMapOf<String, Boolean>()
        fun probe(id: String, children: Any, vararg more: Pair<String, Any>) =
            comp(id, "Probe", "children" to children, *more)
        val probes =
            listOf(
                probe("ids", listOf("cell")),
                probe("cycle", template("/items", "root")),
                probe("deep", template("/items"), "deep" to "true"),
                probe("missing", template("/items", "nope")),
                probe("scalar", template("/notarray")),
                probe("ok", template("/items")),
            )
        val root =
            comp(
                "root",
                "Box",
                "children" to
                    probes.map { it.getValue("id").let { v -> (v as JsonPrimitive).content } },
            )
        val state = state("lazy-null", names(2), probes, root)
        show(state, NullProbe(seen))
        assertEquals(
            mapOf(
                "ids" to false,
                "cycle" to false,
                "deep" to false,
                "missing" to false,
                "scalar" to false,
                "ok" to true,
            ),
            seen,
        )
        // the eager fallback of the cycle case draws the placeholder RenderChildren draws
        onNodeWithText("err:root", useUnmergedTree = true).assertExists()
    }

    @Test
    fun aLeavingScopeIsNull() = runComposeUiTest {
        val seen = mutableMapOf<String, Boolean>()
        val probes = listOf(comp("p", "Probe", "children" to template("/items")))
        val root = comp("root", "Box", "children" to listOf("p"))
        val state = state("lazy-leaving", names(2), probes, root)
        show(state, NullProbe(seen)) { s, r, b ->
            RenderScope(
                s,
                r,
                errorComponent = { _, _ -> },
                budget = b,
                leaving = LeavingFrame(JsonObject(emptyMap())),
            )
        }
        assertNull(seen["p"]?.takeIf { it })
        assertEquals(false, seen["p"])
    }
}
