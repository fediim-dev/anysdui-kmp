package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * #480: a component that is not ready, or a child that has not arrived, draws the surface's loading
 * slot and is not rendered with a missing value.
 */
class ReadinessGateTest {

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
     * Ready when `text` is resolved; records each render as `id=text`, renders `children` for a
     * `Box` or `List`, and records what a `Box` sees of the child `kid`.
     */
    private class GateRenderer(
        override val catalogId: String = CATALOG,
        override val supportedComponentNames: Set<String> = setOf("Text", "Box", "List"),
        val gate: (ComponentNode, RenderScope) -> Boolean = { node, scope ->
            scope.isResolved(node, "text")
        },
    ) : CatalogRenderer {
        val rendered = mutableListOf<String>()
        val kidStates = mutableListOf<ChildRenderState>()

        override fun isReady(node: ComponentNode, scope: RenderScope): Boolean = gate(node, scope)

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            rendered += "${node.id}=${scope.string(node, "text")}"
            if (node.component == "Box") kidStates += scope.childState("kid")
            if (node.component != "Text") scope.RenderChildren(node, "children")
        }
    }

    // The first passes can compose a node more than once (a newly tracked path), so the lists are
    // compared distinct.
    /**
     * Composes [content], runs [block] with a `settle` that applies pending writes and recomposes,
     * then disposes.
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

    private fun path(path: String) = buildJsonObject { put("@path", path) }

    private fun component(id: String, name: String, vararg props: Pair<String, JsonElement>) =
        buildJsonObject {
            put("id", id)
            put("component", name)
            props.forEach { (key, value) -> put(key, value) }
        }

    private fun ids(vararg ids: String) = buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }

    private fun surface(vararg components: JsonObject, data: JsonObject? = null): SurfaceState =
        SurfaceState(SURFACE, CATALOG).apply {
            apply(
                CreateSurface(SURFACE, CATALOG, components = components.toList(), dataModel = data)
            )
        }

    private fun node(vararg props: Pair<String, JsonElement>) =
        ComponentNode("n", "Text", JsonObject(props.toMap()))

    @Test
    fun aComponentWaitsForItsRequiredBinding() {
        val state = surface(component("root", "Text", "text" to path("/title")))
        val renderer = GateRenderer()
        val loading = mutableListOf<String>()
        val slot: @Composable (String) -> Unit = { loading += it }

        composed({ SduiSurface(state, renderer, loadingComponent = slot) }) { settle ->
            assertEquals(listOf("root"), loading.distinct())
            assertEquals(emptyList(), renderer.rendered, "rendered before its value arrived")

            state.apply(UpdateDataModel(SURFACE, "/title", JsonPrimitive("Hi")))
            settle()
            assertEquals(listOf("root=Hi"), renderer.rendered.distinct())
            val shownBefore = loading.size
            val rendersBefore = renderer.rendered.size

            state.apply(UpdateDataModel(SURFACE, "/title", JsonNull))
            settle()
            assertTrue(
                loading.size > shownBefore,
                "the value was removed, so the slot is drawn again",
            )
            assertEquals(rendersBefore, renderer.rendered.size, "rendered without its value")
        }
    }

    @Test
    fun withoutALoadingSlotAComponentThatIsNotReadyDrawsNothing() {
        val state = surface(component("root", "Text", "text" to path("/title")))
        val renderer = GateRenderer()

        composed({ SduiSurface(state, renderer) }) { settle ->
            assertEquals(emptyList(), renderer.rendered)
            state.apply(UpdateDataModel(SURFACE, "/title", JsonPrimitive("Hi")))
            settle()
            assertEquals(listOf("root=Hi"), renderer.rendered.distinct())
        }
    }

    @Test
    fun aChildOrARowThatIsNotReadyShowsLoadingInItsPlaceOnly() {
        val state =
            surface(
                component("root", "Box", "children" to ids("kid", "rows")),
                component("kid", "Text", "text" to path("/title")),
                component(
                    "rows",
                    "List",
                    "children" to
                        buildJsonObject {
                            put("componentId", "row")
                            put("path", "/items")
                        },
                ),
                component("row", "Text", "text" to path("label")),
                data =
                    buildJsonObject {
                        putJsonArray("items") {
                            add(buildJsonObject { put("label", "A") })
                            add(buildJsonObject {})
                        }
                    },
            )
        val renderer = GateRenderer()
        val loading = mutableListOf<String>()
        val slot: @Composable (String) -> Unit = { loading += it }

        composed({ SduiSurface(state, renderer, loadingComponent = slot) }) { settle ->
            assertEquals(listOf("kid", "row"), loading.distinct())
            assertEquals(listOf("root=null", "rows=null", "row=A"), renderer.rendered.distinct())

            state.apply(UpdateDataModel(SURFACE, "/items/1/label", JsonPrimitive("B")))
            settle()
            assertEquals("row=B", renderer.rendered.last())
            assertFalse("row=null" in renderer.rendered)
        }
    }

    @Test
    fun aChildThatArrivesLaterShowsLoadingThenTheChild() {
        val host = SurfaceHost()
        host.apply(CreateSurface(SURFACE, CATALOG))
        host.apply(
            UpdateComponents(
                SURFACE,
                listOf(
                    component("root", "Box", "children" to ids("late", "rows")),
                    component(
                        "rows",
                        "List",
                        "children" to
                            buildJsonObject {
                                put("componentId", "tpl")
                                put("path", "/items")
                            },
                    ),
                ),
            )
        )
        host.apply(UpdateDataModel(SURFACE, "/items", buildJsonArray { add(JsonPrimitive("x")) }))
        val state =
            checkNotNull(host.surfaces[SURFACE]) {
                "the host refused the surface: ${host.emittedErrors}"
            }
        val renderer = GateRenderer(gate = { _, _ -> true })
        val loading = mutableListOf<String>()
        val missing = mutableListOf<String>()
        val scope =
            RenderScope(
                state,
                renderer,
                missingComponent = { id, _ -> missing += id },
                loadingComponent = { loading += it },
            )

        composed({
            CompositionLocalProvider(LocalRenderScope provides scope) {
                RenderRoot(scope, state.components.getValue("root"))
            }
        }) { settle ->
            assertEquals(listOf("late", "tpl"), loading.distinct())
            assertEquals(emptyList(), missing)

            host.apply(
                UpdateComponents(
                    SURFACE,
                    listOf(component("late", "Text", "text" to JsonPrimitive("here"))),
                )
            )
            host.apply(
                UpdateComponents(
                    SURFACE,
                    listOf(component("tpl", "Text", "text" to JsonPrimitive("row"))),
                )
            )
            settle()
            assertTrue("late=here" in renderer.rendered, renderer.rendered.toString())
            assertTrue("tpl=row" in renderer.rendered, renderer.rendered.toString())
            assertEquals(
                emptyList(),
                missing,
                "the Missing placeholder was drawn in the pending window",
            )
            assertEquals(emptyList(), host.emittedErrors.toList())
        }
    }

    @Test
    fun withoutALoadingSlotAMissingChildDrawsTheMissingPlaceholderAsBefore() {
        val state = surface(component("root", "Box", "children" to ids("late")))
        val missing = mutableListOf<String>()
        val scope =
            RenderScope(
                state,
                GateRenderer(gate = { _, _ -> true }),
                missingComponent = { id, _ -> missing += id },
            )

        composed({
            CompositionLocalProvider(LocalRenderScope provides scope) {
                RenderRoot(scope, state.components.getValue("root"))
            }
        }) {
            assertEquals(listOf("late"), missing.distinct())
        }
    }

    @Test
    fun aParentObservesItsChildsState() {
        val state = surface(component("root", "Box", "text" to JsonPrimitive("parent")))
        val renderer = GateRenderer()

        composed({ SduiSurface(state, renderer) }) { settle ->
            assertEquals(
                listOf(ChildRenderState.LOADING),
                renderer.kidStates.distinct(),
                "a child that has not arrived",
            )

            state.apply(
                UpdateComponents(
                    SURFACE,
                    listOf(component("kid", "Text", "text" to path("/title"))),
                )
            )
            settle()
            assertEquals(
                ChildRenderState.LOADING,
                renderer.kidStates.last(),
                "a child that is not ready",
            )

            state.apply(UpdateDataModel(SURFACE, "/title", JsonPrimitive("Hi")))
            settle()
            assertEquals(ChildRenderState.READY, renderer.kidStates.last())

            state.apply(UpdateComponents(SURFACE, listOf(component("kid", "Video"))))
            settle()
            assertEquals(ChildRenderState.FAILED, renderer.kidStates.last())
        }
    }

    @Test
    fun underSeveralCatalogsAChildsStateFollowsTheCatalogThatDrawsIt() {
        val other = "urn:test:ready-other:1.0.0"
        val first = GateRenderer(supportedComponentNames = setOf("Text"), gate = { _, _ -> true })
        val second =
            GateRenderer(
                catalogId = other,
                supportedComponentNames = setOf("Chart"),
                gate = { _, _ -> false },
            )
        val composite = CompositeCatalogRenderer.of(first, second)
        val state =
            surface(
                component("inFirst", "Chart"),
                component("inSecond", "Chart", "@catalogId" to JsonPrimitive(other)),
                component("nowhere", "Gauge"),
            )
        val scope = RenderScope(state, composite)

        assertTrue(composite.canRender("Chart"))
        assertEquals(
            ChildRenderState.FAILED,
            scope.childState("inFirst"),
            "the surface's catalog has no Chart",
        )
        assertEquals(
            ChildRenderState.LOADING,
            scope.childState("inSecond"),
            "the second catalog's gate",
        )
        assertEquals(ChildRenderState.FAILED, scope.childState("nowhere"))

        assertFalse(composite.isReady(state.components.getValue("inSecond"), scope))
        assertTrue(
            composite.isReady(state.components.getValue("inFirst"), scope),
            "a node no catalog draws is ready",
        )
    }

    @Test
    fun theHostOverloadPassesTheLoadingSlotOn() {
        val host = SurfaceHost()
        host.apply(
            CreateSurface(
                SURFACE,
                CATALOG,
                components = listOf(component("root", "Text", "text" to path("/title"))),
            )
        )
        val loading = mutableListOf<String>()
        val slot: @Composable (String) -> Unit = { loading += it }

        composed({
            SduiSurface(
                host = host,
                surfaceId = SURFACE,
                renderer = GateRenderer(),
                loadingComponent = slot,
            )
        }) {
            assertEquals(listOf("root"), loading.distinct())
        }
    }

    @Test
    fun aNewLoadingSlotReplacesTheOldOne() {
        val state = surface(component("root", "Text", "text" to path("/title")))
        val renderer = GateRenderer()
        val first = mutableListOf<String>()
        val second = mutableListOf<String>()
        val firstSlot: @Composable (String) -> Unit = { first += it }
        val secondSlot: @Composable (String) -> Unit = { second += it }
        var slot by mutableStateOf(firstSlot)

        composed({ SduiSurface(state, renderer, loadingComponent = slot) }) { settle ->
            assertEquals(listOf("root"), first.distinct())
            slot = secondSlot
            settle()
            assertEquals(listOf("root"), second.distinct())
        }
    }

    @Test
    fun scopeCopiesKeepTheLoadingSlot() {
        val slot: @Composable (String) -> Unit = {}
        val scope = RenderScope(surface(), GateRenderer(), loadingComponent = slot)

        assertSame(slot, scope.withPrefix("/items").loadingComponent)
        assertSame(slot, scope.withIndex(1).loadingComponent)
        assertSame(slot, scope.withItem(0, "/items/0").loadingComponent)
        assertSame(slot, scope.withActionInterceptor { it }.loadingComponent)
    }

    @Test
    fun isResolvedTable() {
        val state =
            surface(
                data =
                    buildJsonObject {
                        put("title", "Hi")
                        putJsonArray("list") { add(JsonNull) }
                    }
            )
        val scope = RenderScope(state, GateRenderer())
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = {} // the failing call reports one; not this test's subject
        try {
            assertTrue(
                scope.isResolved(node("text" to JsonPrimitive("literal")), "text"),
                "a literal",
            )
            assertTrue(scope.isResolved(node(), "text"), "an absent property")
            assertFalse(scope.isResolved(node("text" to JsonNull), "text"), "a literal null")
            assertTrue(
                scope.isResolved(node("text" to path("/title")), "text"),
                "a path with a value",
            )
            assertFalse(
                scope.isResolved(node("text" to path("/nope")), "text"),
                "a path with no value",
            )
            assertFalse(scope.isResolved(node("text" to path("/list/0")), "text"), "a stored null")
            assertFalse(
                scope.isResolved(node("text" to path("@index")), "text"),
                "@index outside a row",
            )
            assertFalse(
                scope.isResolved(
                    node(
                        "text" to
                            buildJsonObject {
                                put("@call", "noSuchFunction")
                                putJsonObject("args") {}
                            }
                    ),
                    "text",
                ),
                "a call that fails",
            )
            assertTrue(
                scope.withIndex(2).isResolved(node("text" to path("@index")), "text"),
                "@index in a row",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
        }
    }

    private val turnValidator =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "$CATALOG", "components": {
            "Box": { "type": "object", "properties": { "children": { "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ChildList" } } },
            "Text": { "type": "object", "properties": { "text": { "type": "string" } } },
            "Tabs": { "type": "object", "properties": { "tabs": { "type": "array" } } }
        } }"""
        )

    /** Renders a `Tabs` as the child `nested`, which no ingress rule reads from `tabs[]`. */
    private class NestedRenderer(
        override val catalogId: String = CATALOG,
        override val supportedComponentNames: Set<String> = setOf("Tabs", "Box", "Text"),
    ) : CatalogRenderer {
        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            if (node.component == "Tabs") scope.RenderChild("nested")
            if (node.component == "Box") scope.RenderChildren(node, "children")
        }
    }

    private fun strictTurnHost() =
        SurfaceHost(validator = turnValidator, validationMode = ValidationMode.STRICT)

    @Test
    fun aMissingChildIsPendingInAnOpenTurnAndMissingAfterItEnds() {
        val host = strictTurnHost()
        host.beginTurn()
        host.apply(
            CreateSurface(
                SURFACE,
                CATALOG,
                components = listOf(component("root", "Box", "children" to ids("late"))),
            )
        )
        val state = checkNotNull(host.surfaces[SURFACE]) { "${host.emittedErrors}" }
        val renderer = GateRenderer(gate = { _, _ -> true })
        val loading = mutableListOf<String>()
        val missing = mutableListOf<String>()
        val scope =
            RenderScope(
                state,
                renderer,
                missingComponent = { id, _ -> missing += id },
                loadingComponent = { loading += it },
            )
        val seen = mutableListOf<ChildRenderState>()
        composed({
            CompositionLocalProvider(LocalRenderScope provides scope) {
                seen += scope.childState("late")
                RenderRoot(scope, state.components.getValue("root"))
            }
        }) { settle ->
            assertEquals(listOf("late"), loading.distinct())
            assertEquals(emptyList(), missing)
            assertEquals(ChildRenderState.LOADING, seen.last())

            host.endTurn()
            settle()
            assertEquals(listOf("late"), missing.distinct())
            assertEquals(ChildRenderState.FAILED, scope.childState("late"))
            loading.clear()
            host.beginTurn()
            settle()
            assertEquals(ChildRenderState.LOADING, scope.childState("late"))
        }
    }

    @Test
    fun aMissingChildInANestedSlotAlsoDrawsMissingAfterTheTurnEnds() {
        val host = strictTurnHost()
        host.beginTurn()
        host.apply(CreateSurface(SURFACE, CATALOG, components = listOf(component("root", "Tabs"))))
        val state = checkNotNull(host.surfaces[SURFACE]) { "${host.emittedErrors}" }
        val missing = mutableListOf<String>()
        val loading = mutableListOf<String>()
        val scope =
            RenderScope(
                state,
                NestedRenderer(),
                missingComponent = { id, _ -> missing += id },
                loadingComponent = { loading += it },
            )
        composed({
            CompositionLocalProvider(LocalRenderScope provides scope) {
                RenderRoot(scope, state.components.getValue("root"))
            }
        }) { settle ->
            assertEquals(listOf("nested"), loading.distinct())
            assertEquals(emptyList(), missing)
            host.endTurn()
            settle()
            assertEquals(listOf("nested"), missing.distinct())
            assertEquals(emptyList(), host.emittedErrors.toList())
        }
    }

    private companion object {
        const val SURFACE = "s"
        const val CATALOG = "urn:test:ready:1.0.0"
    }
}
