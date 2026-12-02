@file:OptIn(ExperimentalComposeRuntimeApi::class)

package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.ExperimentalComposeRuntimeApi
import androidx.compose.runtime.RecomposeScope
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.tooling.CompositionObserver
import androidx.compose.runtime.tooling.ObservableComposition
import androidx.compose.runtime.tooling.setObserver
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.EffectiveComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * A write to one item of a template list recomposes only that item's row (CONSTRAINTS.md C4).
 *
 * Hosts the real [SduiSurface] in a composition with a no-op applier and counts, per component
 * instance (`<id>#<index>` for a template row), how often each component's function body runs.
 *
 * Also the render budget across recompositions: units are returned, refused placements
 * retry, and the budget survives a renderer swap.
 */
class TemplateListIsolationTest {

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
     * Dispatches to one private composable per component, like a generated renderer; emits no
     * layout nodes.
     */
    private class CountingRenderer : CatalogRenderer {
        val counts = mutableMapOf<String, Int>()
        val composed = mutableMapOf<String, String?>()
        val errorMessages = mutableMapOf<String, String?>()
        val nodes = mutableMapOf<String, ComponentNode>()

        /** Ids of the components the surface drew its error placeholder for, in order. */
        val errors = mutableListOf<String>()

        /** The budget of the scope this renderer last rendered with. */
        var budget: RenderBudget? = null
        override val catalogId: String = CATALOG_ID
        override val supportedComponentNames: Set<String> = setOf("IsoColumn", "IsoText")

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            budget = scope.budget
            when (node.component) {
                "IsoColumn" -> RenderIsoColumn(node, scope)
                "IsoText" -> RenderIsoText(node, scope)
            }
        }

        @Composable
        private fun RenderIsoColumn(node: ComponentNode, scope: RenderScope) {
            count(key(node, scope))
            scope.RenderChildren(node, "children")
        }

        @Composable
        private fun RenderIsoText(node: ComponentNode, scope: RenderScope) {
            val key = key(node, scope)
            count(key)
            nodes[key] = node
            composed[key] = scope.string(node, "value")
            errorMessages[key] = scope.string(node, "errorMessage")
        }

        private fun key(node: ComponentNode, scope: RenderScope): String =
            scope.index?.let { "${node.id}#$it" } ?: node.id

        private fun count(key: String) {
            counts[key] = (counts[key] ?: 0) + 1
        }
    }

    /**
     * Counts every recompose scope composition enters, including scopes that then skip their body.
     */
    private class ScopeCounter : CompositionObserver {
        var entered = 0

        override fun onBeginComposition(composition: ObservableComposition) {}

        override fun onScopeEnter(scope: RecomposeScope) {
            entered++
        }

        override fun onReadInScope(scope: RecomposeScope, value: Any) {}

        override fun onScopeExit(scope: RecomposeScope) {}

        override fun onEndComposition(composition: ObservableComposition) {}

        override fun onScopeInvalidated(scope: RecomposeScope, value: Any?) {}

        override fun onScopeDisposed(scope: RecomposeScope) {}
    }

    private class Hosted(
        val state: SurfaceState,
        val renderer: CountingRenderer,
        val scopes: ScopeCounter,
        val settle: suspend () -> Unit,
    )

    /**
     * Composes [surface] once, runs [block], then disposes; `settle` applies pending writes and
     * recomposes.
     *
     * [content] replaces the default content, the real surface with an error placeholder that
     * records the node id and emits no layout node (the built-in placeholder needs a layout
     * applier). Unless [placeholders] is set, a recorded placeholder fails the test.
     */
    private fun hosted(
        surface: CreateSurface,
        theme: ThemeSpec? = null,
        content: (@Composable (SurfaceState, CountingRenderer) -> Unit)? = null,
        placeholders: Boolean = false,
        block: suspend Hosted.() -> Unit,
    ) = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val state = SurfaceState(SURFACE_ID, CATALOG_ID).apply { apply(surface) }
        if (theme != null) state.updateTheme(theme)
        val renderer = CountingRenderer()
        val composition = Composition(UnitApplier(), recomposer)
        val scopes = ScopeCounter()
        composition.setObserver(scopes)
        val recordError: @Composable (ComponentNode, Throwable) -> Unit = { node, _ ->
            renderer.errors += node.id
        }
        composition.setContent {
            if (content != null) content(state, renderer)
            else SduiSurface(state, renderer, null, recordError)
        }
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
            Hosted(state, renderer, scopes, settle).block()
            if (!placeholders)
                assertEquals(emptyList(), renderer.errors, "no error placeholder is expected")
        } finally {
            composition.dispose()
            recomposer.close()
            runner.cancel()
        }
    }

    private fun item(i: Int) = buildJsonObject {
        put("label", "L$i")
        put("value", "V$i")
    }

    /**
     * An `IsoColumn` root whose children are the template `row` over `/items`, with [items] items.
     */
    private fun listSurface(
        vararg rowBindings: Pair<String, String>,
        extraData: Map<String, JsonElement> = emptyMap(),
        items: Int = ITEMS,
    ): CreateSurface {
        val root = buildJsonObject {
            put("id", "root")
            put("component", "IsoColumn")
            putJsonObject("children") {
                put("componentId", "row")
                put("path", "/items")
            }
        }
        val row = buildJsonObject {
            put("id", "row")
            put("component", "IsoText")
            putJsonObject("value") { put("@path", "value") }
            rowBindings.forEach { (prop, path) -> putJsonObject(prop) { put("@path", path) } }
        }
        val data = JsonObject(mapOf("items" to items(items)) + extraData)
        return CreateSurface(
            SURFACE_ID,
            CATALOG_ID,
            components = listOf(root, row),
            dataModel = data,
        )
    }

    private fun items(count: Int) = buildJsonArray { repeat(count) { add(item(it)) } }

    private fun column(id: String, children: JsonElement) = buildJsonObject {
        put("id", id)
        put("component", "IsoColumn")
        put("children", children)
    }

    private fun text(id: String) = buildJsonObject {
        put("id", id)
        put("component", "IsoText")
    }

    private fun template(componentId: String, path: String) = buildJsonObject {
        put("componentId", componentId)
        put("path", path)
    }

    /**
     * `root → [la, lb]`: two lists, `rowA` over `/a` with [a] items and `rowB` over `/b` with [b]
     * items.
     */
    private fun twoListSurface(a: Int, b: Int) =
        CreateSurface(
            SURFACE_ID,
            CATALOG_ID,
            components =
                listOf(
                    column(
                        "root",
                        buildJsonArray {
                            add(JsonPrimitive("la"))
                            add(JsonPrimitive("lb"))
                        },
                    ),
                    column("la", template("rowA", "/a")),
                    column("lb", template("rowB", "/b")),
                    text("rowA"),
                    text("rowB"),
                ),
            dataModel =
                buildJsonObject {
                    put("a", items(a))
                    put("b", items(b))
                },
        )

    private val Hosted.live: Int
        get() = assertNotNull(renderer.budget).live

    private suspend fun Hosted.write(path: String, value: JsonElement): Map<String, Int> {
        val before = renderer.counts.toMap()
        state.apply(UpdateDataModel(SURFACE_ID, path, value))
        settle()
        return renderer.counts
            .mapValues { (id, n) -> n - (before[id] ?: 0) }
            .filterValues { it != 0 }
    }

    /**
     * Removes the list item at [path], later items shifting down. Since #374 a null in
     * `updateDataModel` keeps the slot, so removal goes through [DataModel.delete], as a host
     * application does it.
     */
    private suspend fun Hosted.remove(path: String): Map<String, Int> {
        val before = renderer.counts.toMap()
        state.dataModel.delete(path)
        settle()
        return renderer.counts
            .mapValues { (id, n) -> n - (before[id] ?: 0) }
            .filterValues { it != 0 }
    }

    /**
     * Asserts that every recomposition in [delta] is one pass of a row in [rows], and that `row#i`
     * shows `V<i + shift>`.
     */
    private fun Hosted.assertRowsAfterRemoval(delta: Map<String, Int>, rows: IntRange, shift: Int) {
        val allowed = rows.map { "row#$it" }.toSet()
        assertTrue(delta.keys.all { it in allowed }, "unexpected recompositions: $delta")
        assertTrue(delta.values.all { it == 1 }, "a row recomposed more than once: $delta")
        for (i in rows) assertEquals("V${i + shift}", renderer.composed["row#$i"], "row#$i")
    }

    @Test
    fun aWriteToOneItemRecomposesOnlyThatRow() =
        hosted(listSurface()) {
            assertEquals(mapOf("row#7" to 1), write("/items/7/value", JsonPrimitive("W")))
            assertEquals("W", renderer.composed["row#7"])
            assertEquals("V8", renderer.composed["row#8"])
        }

    @Test
    fun anItemWriteDoesNotReRunTheList() =
        hosted(listSurface()) {
            // Row counts cannot show a re-run list, because its rows then skip; count every scope
            // entered instead.
            // Only row 7's own scopes run (4 on Compose 1.12.0, the row's own resolution of its
            // node among them since
            // #525); a re-run list enters one scope per row (52 here).
            val before = scopes.entered
            write("/items/7/value", JsonPrimitive("W"))
            val entered = scopes.entered - before
            assertTrue(
                entered <= 4,
                "an item write entered $entered recompose scopes; the list re-ran",
            )
        }

    @Test
    fun aWriteToAnUnboundPathRecomposesNoRow() =
        hosted(listSurface()) {
            assertEquals(emptyMap(), write("/other", JsonPrimitive("x")))
        }

    @Test
    fun appendingAnItemComposesOnlyTheNewRow() =
        hosted(listSurface()) {
            assertEquals(mapOf("row#$ITEMS" to 1), write("/items/$ITEMS", item(ITEMS)))
            assertEquals("V$ITEMS", renderer.composed["row#$ITEMS"])
        }

    @Test
    fun removingTheLastItemKeepsTheRemainingRows() =
        hosted(listSurface()) {
            // #403 invalidates readers of the whole array on an element delete, so each surviving
            // row may re-run once.
            val delta = remove("/items/${ITEMS - 1}")
            assertRowsAfterRemoval(delta, 0 until ITEMS - 1, shift = 0)
        }

    @Test
    fun removingAnItemKeepsTheRightRowsWithBoundedRecompositions() =
        hosted(listSurface()) {
            val delta = remove("/items/0")
            assertRowsAfterRemoval(delta, 0 until ITEMS - 1, shift = 1)
        }

    /**
     * #374: a null from the agent keeps the item's slot, so the list keeps its length and only that
     * row re-runs.
     */
    @Test
    fun nullingAnItemKeepsEveryRowInPlace() =
        hosted(listSurface()) {
            val delta = write("/items/0", JsonNull)
            assertEquals(setOf("row#0"), delta.keys)
            assertEquals(
                ITEMS,
                (state.dataModel["/items"] as kotlinx.serialization.json.JsonArray).size,
            )
            for (i in 1 until ITEMS) assertEquals("V$i", renderer.composed["row#$i"], "row#$i")
        }

    @Test
    fun aModelStateOnTheTemplateNodeStillReachesEveryRow() =
        hosted(
            // A relative path is under the row's item; an absolute path, `/global/` included, is
            // the root, so state all rows share is bound absolutely.
            listSurface(
                "enabled" to "/global/flag",
                extraData = mapOf("global" to JsonObject(mapOf("flag" to JsonPrimitive(true)))),
            )
        ) {
            val delta = write("/global/flag", JsonPrimitive(false))
            assertEquals((0 until ITEMS).associate { "row#$it" to 1 }, delta)
            for (i in 0 until ITEMS) {
                val node = renderer.nodes.getValue("row#$i")
                assertTrue(
                    node is EffectiveComponentNode && SduiState.DISABLED in node.activeStates,
                    "row#$i",
                )
            }
        }

    @Test
    fun anAbsoluteRowBindingIsSharedByEveryRow() =
        hosted(
            listSurface(
                "enabled" to "/flag",
                extraData = mapOf("flag" to JsonPrimitive(true)),
            )
        ) {
            val delta = write("/flag", JsonPrimitive(false))
            assertEquals((0 until ITEMS).associate { "row#$it" to 1 }, delta)
            for (i in 0 until ITEMS) {
                val node = renderer.nodes.getValue("row#$i")
                assertTrue(
                    node is EffectiveComponentNode && SduiState.DISABLED in node.activeStates,
                    "row#$i",
                )
            }
        }

    @Test
    fun aRelativeRowBindingStaysIsolatedPerRow() =
        hosted(listSurface("enabled" to "flag")) {
            assertEquals(mapOf("row#3" to 1), write("/items/3/flag", JsonPrimitive(false)))
            val node = renderer.nodes.getValue("row#3")
            assertTrue(
                node is EffectiveComponentNode && SduiState.DISABLED in node.activeStates,
                "row#3",
            )
            assertEquals(emptyMap(), write("/flag", JsonPrimitive(false)))
        }

    @Test
    fun aThemedTemplateKeepsRowsSkippable() =
        hosted(listSurface(), theme = themeFor("IsoText")) {
            assertEquals(mapOf("row#$ITEMS" to 1), write("/items/$ITEMS", item(ITEMS)))
            for (i in 0..ITEMS) assertTrue(
                renderer.nodes.getValue("row#$i") is EffectiveComponentNode,
                "row#$i",
            )
        }

    @Test
    fun aChangedErrorMessageUnderAThemeReachesEveryRow() =
        hosted(
            listSurface(
                "error" to "/global/err",
                extraData = mapOf("global" to JsonObject(mapOf("err" to JsonPrimitive("A")))),
            ),
            theme = themeFor("IsoText"),
        ) {
            assertEquals("A", renderer.errorMessages["row#0"])
            // ERROR stays active; only the message merged into the effective node's props changes.
            write("/global/err", JsonPrimitive("B"))
            for (i in 0 until ITEMS) assertEquals("B", renderer.errorMessages["row#$i"], "row#$i")
        }

    // --- Render budget across recompositions ---

    /** Runs [block] and returns how many render-budget diagnostics it reported. */
    private fun budgetReports(block: () -> Unit): Int {
        val reports = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { reports += it }
        try {
            block()
        } finally {
            SduiDiagnostics.handler = original
        }
        return reports.count { "Render budget" in it }
    }

    @Test
    fun aListGrownPastTheBudgetStopsAndShrinkingReturnsItsUnits() {
        val reports = budgetReports {
            hosted(listSurface(items = 10), placeholders = true) {
                write("/items", items(MAX + 50))
                assertEquals(MAX, live)
                assertTrue(
                    "row#${MAX - 2}" in renderer.counts && "row#${MAX - 1}" !in renderer.counts,
                    "the root and MAX - 1 rows fit",
                )
                assertEquals(listOf("row"), renderer.errors)

                write("/items", items(10))
                assertEquals(11, live)
                val regrown = write("/items", items(20))
                // Replacing the whole array also re-runs the rows that read it; only the new rows
                // matter here.
                for (i in 10 until 20) assertEquals(1, regrown["row#$i"], "row#$i")
                assertEquals(21, live)

                write("/items", items(MAX + 50))
                assertEquals(MAX, live)
            }
        }
        assertEquals(2, reports, "one report per exhaustion: the release in between re-arms it")
    }

    @Test
    fun aRefusedRowComposesOnceAnotherListReleasesUnits() {
        val budgetReports = budgetReports {
            hosted(twoListSurface(a = 10, b = 10), placeholders = true) {
                assertEquals(23, live)
                write("/a", items(MAX))
                assertEquals(MAX, live)

                write("/b/10", item(10))
                assertTrue("rowB#10" !in renderer.counts, "the budget is full")
                assertEquals(listOf("rowA", "rowB"), renderer.errors)

                write("/a", items(10))
                assertEquals(
                    1,
                    renderer.counts["rowB#10"],
                    "the refused row asks again when units are released",
                )
                assertEquals(24, live)
            }
        }
        assertTrue(
            budgetReports in 1..2,
            "at most one report per pass that refused a placement, got $budgetReports",
        )
    }

    @Test
    fun aRefusedChildAndARefusedArrayEntryComposeAfterARelease() {
        val surface =
            CreateSurface(
                SURFACE_ID,
                CATALOG_ID,
                components =
                    listOf(
                        column(
                            "root",
                            buildJsonArray {
                                listOf("la", "p1", "p2").forEach { add(JsonPrimitive(it)) }
                            },
                        ),
                        column("la", template("rowA", "/a")),
                        text("rowA"),
                        text("p1"),
                        text("p2"),
                    ),
                dataModel = buildJsonObject { put("a", items(10)) },
            )
        val reports = budgetReports {
            hosted(surface, placeholders = true) {
                write("/a", items(MAX - 4))
                assertEquals(MAX, live)
                assertEquals(emptyList(), renderer.errors, "the surface is exactly at its budget")

                // `p1` renders `x` through the single-child form (`RenderChild`), `p2` renders `y`
                // from an id array.
                state.apply(
                    UpdateComponents(
                        SURFACE_ID,
                        listOf(
                            column("p1", JsonPrimitive("x")),
                            column("p2", buildJsonArray { add(JsonPrimitive("y")) }),
                            text("x"),
                            text("y"),
                        ),
                    )
                )
                settle()
                assertEquals(listOf("x", "y"), renderer.errors)
                assertTrue("x" !in renderer.counts && "y" !in renderer.counts)

                write("/a", items(MAX - 6))
                assertEquals(1, renderer.counts["x"])
                assertEquals(1, renderer.counts["y"])
                assertEquals(MAX, live)
            }
        }
        assertEquals(1, reports, "two refusals in one pass are one report")
    }

    @Test
    fun aStateWriteOnOneStaticChildDoesNotReRunItsSiblings() {
        val ids = (0 until 30).map { "t$it" }
        val bound = buildJsonObject {
            put("id", "t5")
            put("component", "IsoText")
            putJsonObject("enabled") { put("@path", "/flag") }
        }
        val surface =
            CreateSurface(
                SURFACE_ID,
                CATALOG_ID,
                components =
                    listOf(
                        column("root", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
                    ) + ids.map { if (it == "t5") bound else text(it) },
                dataModel = buildJsonObject { put("flag", true) },
            )
        hosted(surface) {
            val before = scopes.entered
            assertEquals(mapOf("t5" to 1), write("/flag", JsonPrimitive(false)))
            val entered = scopes.entered - before
            // The granted child is its own restart scope (5 scopes on Compose 1.12.0); without one
            // the parent's
            // id list re-runs and enters scopes for every sibling (92 here).
            assertTrue(
                entered <= 10,
                "a state write on one child entered $entered recompose scopes",
            )
        }
    }

    /** #1742: one component update on a 200-component themed surface re-renders only that one. */
    @Test
    fun oneComponentUpdateOnAThemedSurfaceReRendersOnlyThatComponent() {
        val ids = (0 until 199).map { "t$it" }
        val surface =
            CreateSurface(
                SURFACE_ID,
                CATALOG_ID,
                components =
                    listOf(
                        column("root", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
                    ) + ids.map(::text),
            )
        hosted(surface, theme = themeFor("IsoText")) {
            val before = renderer.counts.toMap()
            val changed = buildJsonObject {
                put("id", "t5")
                put("component", "IsoText")
                put("value", "W")
            }
            state.apply(UpdateComponents(SURFACE_ID, listOf(changed)))
            settle()
            val delta =
                renderer.counts
                    .mapValues { (id, n) -> n - (before[id] ?: 0) }
                    .filterValues { it != 0 }
            assertEquals(mapOf("t5" to 1), delta)
            assertEquals("W", renderer.composed["t5"])
        }
    }

    @Test
    fun replacingALargeSubtreeComposesAllOfTheNewOne() {
        val leaves = (0 until 3_000).map { "l$it" }
        val static =
            CreateSurface(
                SURFACE_ID,
                CATALOG_ID,
                components =
                    listOf(
                        column("root", buildJsonArray { leaves.forEach { add(JsonPrimitive(it)) } })
                    ) + leaves.map(::text),
                dataModel = buildJsonObject { put("items", items(3_000)) },
            )
        hosted(static, placeholders = true) {
            assertEquals(3_001, live)
            // Old and new placements are counted together until the old ones are disposed, so this
            // needs the retry.
            state.apply(
                UpdateComponents(
                    SURFACE_ID,
                    listOf(column("root", template("row", "/items")), text("row")),
                )
            )
            settle()
            assertTrue("row#2999" in renderer.counts, "every row of the new list is composed")
            assertEquals(3_001, live)
        }
    }

    @Test
    fun aNewRendererInstanceKeepsTheBudget() {
        val other =
            object : CatalogRenderer {
                override val catalogId = "urn:test:template-isolation-other:1.0.0"
                override val supportedComponentNames = emptySet<String>()

                @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val tick = mutableIntStateOf(0)
        val recordError: @Composable (ComponentNode, Throwable) -> Unit = { _, _ -> }
        hosted(
            listSurface(items = MAX - 100),
            content = { state, renderer ->
                tick.intValue
                // As the public list overloads do: a new composite on every recomposition.
                SduiSurface(state, resolveRenderer(listOf(renderer, other)), null, recordError)
            },
        ) {
            val budget = assertNotNull(renderer.budget)
            repeat(3) {
                tick.intValue++
                settle()
                assertSame(budget, renderer.budget, "a renderer swap must not start a new budget")
                assertEquals(MAX - 99, live)
            }
            write("/items", items(MAX + 50))
            assertEquals(MAX, live)
            assertTrue("row#${MAX - 1}" !in renderer.counts)
        }
    }

    @Test
    fun aCallSiteHandedAnotherBudgetReturnsItsUnit() {
        val first = RenderBudget(1)
        val second = RenderBudget(1)
        val useSecond = mutableStateOf(false)
        var granted = false
        hosted(
            listSurface(),
            content = { _, _ ->
                granted = (if (useSecond.value) second else first).placementGranted()
            },
        ) {
            assertTrue(granted)
            assertEquals(1 to 0, first.live to second.live)
            useSecond.value = true
            settle()
            assertTrue(granted)
            assertEquals(0 to 1, first.live to second.live)
        }
        assertEquals(0 to 0, first.live to second.live)
    }

    @Composable
    private fun MetadataReader(
        state: SurfaceState,
        id: String,
        reads: MutableList<A2uiMetadata?>,
    ) {
        val metadata = state.componentMetadata(id)
        SideEffect { reads.add(metadata) }
    }

    /**
     * #1579: a metadata-only update keeps the node, so no placement recomposes; only a reader of
     * the metadata does, once.
     */
    @Test
    fun aMetadataOnlyUpdateRecomposesOnlyTheMetadataReader() {
        val reads = mutableListOf<A2uiMetadata?>()
        val recordError: @Composable (ComponentNode, Throwable) -> Unit = { _, _ -> }
        val row = buildJsonObject {
            put("id", "row")
            put("component", "IsoText")
            putJsonObject("value") { put("@path", "value") }
        }
        val withMetadata =
            JsonObject(
                row +
                    ("@metadata" to
                        buildJsonObject { putJsonObject("extensions") { put("com_x", 1) } })
            )
        hosted(
            listSurface(),
            content = { state, renderer ->
                SduiSurface(state, renderer, null, recordError)
                MetadataReader(state, "row", reads)
            },
        ) {
            val before = renderer.counts.toMap()
            val nodeBefore = state.components.getValue("row")
            val readsBefore = reads.size

            state.apply(UpdateComponents(SURFACE_ID, listOf(withMetadata)))
            settle()

            assertEquals(before, renderer.counts.toMap())
            assertSame(nodeBefore, state.components.getValue("row"))
            assertEquals(readsBefore + 1, reads.size)
            assertEquals(1, state.componentMetadata("row")?.extensions?.size)
            assertEquals(state.componentMetadata("row"), reads.last())
        }
    }

    /**
     * A theme with a default for [component]. It must not define `errorMessage`, or
     * `resolveEffectiveNode` would not merge the node's error message into its props.
     */
    private fun themeFor(component: String) =
        ThemeSpec(
            components =
                mapOf(
                    component to
                        ComponentOverrideSpec(
                            defaults =
                                ComponentStyleSpec(
                                    properties = JsonObject(mapOf("tone" to JsonPrimitive("quiet")))
                                )
                        )
                )
        )

    companion object {
        private const val SURFACE_ID = "tpl"
        private const val CATALOG_ID = "urn:test:template-isolation:1.0.0"
        private const val ITEMS = 50
        private const val MAX = SurfaceHost.MAX_RENDERED_COMPONENTS
    }
}
