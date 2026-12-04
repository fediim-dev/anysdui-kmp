package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotApplyConflictException
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AgentFunctionResponse
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * A data-model write recomposes only the components whose bound value changed (CONSTRAINTS.md
 * C4).
 *
 * Hosts the real [SduiSurface] in a composition with a no-op applier and counts, per node id, how
 * often each component's function body runs.
 */
class BindingIsolationTest {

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
        val bound = mutableMapOf<String, ValueBinding<*>>()
        override val catalogId: String = CATALOG_ID
        override val supportedComponentNames: Set<String> =
            setOf(
                "IsoColumn",
                "IsoText",
                "IsoBound",
                "IsoFlag",
                "IsoNumber",
                "IsoList",
                "IsoEffect",
                "IsoGated",
                "IsoIntercept",
                "IsoAction",
            )
        val actions = mutableMapOf<String, () -> Unit>()
        private val passThrough = ActionInterceptor { it }

        /** `IsoGated` is ready once its `gate` binding has a value. */
        override fun isReady(node: ComponentNode, scope: RenderScope): Boolean =
            node.component != "IsoGated" || scope.isResolved(node, "gate")

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            when (node.component) {
                "IsoColumn" -> RenderIsoColumn(node, scope)
                "IsoText" -> RenderIsoText(node, scope)
                "IsoBound" -> RenderBound(node, scope, TwoWayCodec.Text)
                "IsoFlag" -> RenderBound(node, scope, TwoWayCodec.Bool)
                "IsoNumber" -> RenderBound(node, scope, TwoWayCodec.Number)
                "IsoList" -> RenderBound(node, scope, TwoWayCodec.StringList)
                "IsoEffect" -> RenderIsoEffect(node, scope)
                "IsoGated" -> RenderIsoText(node, scope)
                "IsoIntercept" -> RenderIsoIntercept(node, scope)
                "IsoAction" -> RenderIsoAction(node, scope)
            }
        }

        @Composable
        private fun RenderIsoColumn(node: ComponentNode, scope: RenderScope) {
            count(node.id)
            scope.RenderChildren(node, "children")
        }

        @Composable
        private fun RenderIsoText(node: ComponentNode, scope: RenderScope) {
            count(node.id)
            composed[node.id] = scope.string(node, "text")
            if (node["@checks"] != null) scope.evaluateChecks(node)
        }

        /**
         * Keyed by node id, and inside a template row by `id@path`, so each row's binding is kept.
         */
        @Composable
        private fun <T> RenderBound(
            node: ComponentNode,
            scope: RenderScope,
            codec: TwoWayCodec<T>,
        ) {
            count(node.id)
            val binding = scope.bindValue(node, "value", codec)
            bound[scope.pathPrefix?.let { "${node.id}@$it" } ?: node.id] = binding
        }

        /**
         * Fires its `onLoadError` action from an effect, as `Model3D` does when a model fails to
         * load.
         */
        @Composable
        private fun RenderIsoEffect(node: ComponentNode, scope: RenderScope) {
            count(node.id)
            val onLoadError = scope.action(node, "onLoadError")
            LaunchedEffect(Unit) { onLoadError() }
        }

        /**
         * Reads its `text` and `label` through the scope [RenderScope.WithActionInterceptor] hands
         * its content.
         */
        @Composable
        private fun RenderIsoIntercept(node: ComponentNode, scope: RenderScope) {
            scope.WithActionInterceptor(passThrough) { intercepted ->
                count(node.id)
                composed[node.id] = intercepted.string(node, "text")
                intercepted.string(node, "label")
            }
        }

        /**
         * Keeps a handler for the test to invoke, as a click would, that reads the value of the
         * `onTap` event's `k` context entry through the placement's scope, after the pass; inside a
         * template row under `id@path`. It reads and does not run the action: an action never
         * shares a call or reads the cache, so it claims no binding.
         */
        @Composable
        private fun RenderIsoAction(node: ComponentNode, scope: RenderScope) {
            count(node.id)
            val tapped =
                ((node["onTap"] as? JsonObject)?.get("event") as? JsonObject)?.get("context")?.let {
                    (it as? JsonObject)?.get("k")
                }
            actions[scope.pathPrefix?.let { "${node.id}@$it" } ?: node.id] = {
                scope.resolveValue(tapped)
                Unit
            }
        }

        private fun count(id: String) {
            counts[id] = (counts[id] ?: 0) + 1
        }
    }

    private class Hosted(
        val state: SurfaceState,
        val renderer: CountingRenderer,
        val settle: suspend () -> Unit,
        /**
         * Applies pending writes and sends one frame, with no settling bound (for concurrent
         * writers).
         */
        val pump: suspend () -> Unit,
    )

    /**
     * Composes [surface] once, on a state [host] creates when given, runs [block], then disposes;
     * `settle` applies pending writes and recomposes.
     */
    private fun hosted(
        surface: CreateSurface,
        host: SurfaceHost? = null,
        block: suspend Hosted.() -> Unit,
    ) = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val state =
            if (host == null) {
                SurfaceState(SURFACE_ID, CATALOG_ID).apply { apply(surface) }
            } else {
                host.apply(surface)
                checkNotNull(host.surfaces[SURFACE_ID]) {
                    "the host refused the surface: ${host.emittedErrors}"
                }
            }
        val renderer = CountingRenderer()
        val composition = Composition(UnitApplier(), recomposer)
        composition.setContent { SduiSurface(state, renderer) }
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
        val pump: suspend () -> Unit = {
            Snapshot.sendApplyNotifications()
            clock.sendFrame(++frameTime)
            yield()
        }
        settle()
        try {
            Hosted(state, renderer, settle, pump).block()
        } finally {
            composition.dispose()
            recomposer.close()
            runner.cancel()
        }
    }

    /**
     * Counts the entries read from it, so a test sees how often a component's id array was walked.
     */
    private class CountingList(private val entries: List<JsonElement>) :
        AbstractList<JsonElement>() {
        var reads = 0
        override val size: Int
            get() = entries.size

        override fun get(index: Int): JsonElement {
            reads++
            return entries[index]
        }
    }

    /**
     * #511: a component sent again is compared with the one the surface holds once, at ingress, and
     * not once per placement: a placement and a template row tell a changed node by identity.
     */
    @Test
    fun aReSentComponentIsNotComparedOncePerPlacement() {
        val entries = 85_000
        val placed = 50
        val rows = 50
        fun junk(last: JsonElement = JsonObject(emptyMap())) =
            CountingList(List(entries - 1) { JsonObject(emptyMap()) } + last)
        fun shared(children: List<JsonElement>) = buildJsonObject {
            put("id", "n1")
            put("component", "IsoColumn")
            put("children", JsonArray(children))
        }
        val first = junk()
        val same = junk()
        val changed = junk(last = JsonPrimitive("late"))
        val list = buildJsonObject {
            put("id", "list")
            put("component", "IsoColumn")
            put(
                "children",
                buildJsonObject {
                    put("componentId", "n1")
                    put("path", "/rows")
                },
            )
        }
        val data = buildJsonObject {
            put("rows", buildJsonArray { repeat(rows) { add(JsonPrimitive(it)) } })
        }
        val scannedPerPlacement = SurfaceHost.MAX_RENDERED_COMPONENTS + 1
        hosted(surface(data, column(*Array(placed) { "n1" }, "list"), list, shared(first))) {
            assertEquals(placed + rows, renderer.counts["n1"])
            first.reads = 0

            state.apply(UpdateComponents(SURFACE_ID, listOf(shared(same))))
            settle()
            assertEquals(
                entries to entries,
                first.reads to same.reads,
                "one comparison of the two arrays",
            )
            assertEquals(
                placed + rows,
                renderer.counts["n1"],
                "an unchanged component is not composed again",
            )
            first.reads = 0

            state.apply(UpdateComponents(SURFACE_ID, listOf(shared(changed))))
            settle()
            assertEquals(2 * (placed + rows), renderer.counts["n1"], "a changed one is")
            assertEquals(
                entries,
                first.reads,
                "the held array is walked by the one comparison only",
            )
            assertEquals(
                entries + (placed + rows) * scannedPerPlacement,
                changed.reads,
                "one comparison, and each placement's bounded scan",
            )
        }
    }

    private fun column(vararg children: String) = buildJsonObject {
        put("id", "root")
        put("component", "IsoColumn")
        put("children", buildJsonArray { children.forEach { add(JsonPrimitive(it)) } })
    }

    private fun leaf(id: String, component: String, vararg bindings: Pair<String, String>) =
        buildJsonObject {
            put("id", id)
            put("component", component)
            bindings.forEach { (prop, path) -> putJsonObject(prop) { put("@path", path) } }
        }

    private fun surface(data: JsonObject, vararg components: JsonObject) =
        CreateSurface(SURFACE_ID, CATALOG_ID, components = components.toList(), dataModel = data)

    private fun data(vararg entries: Pair<String, JsonElement>) = JsonObject(entries.toMap())

    private suspend fun Hosted.write(path: String, value: JsonElement): Map<String, Int> {
        val before = renderer.counts.toMap()
        state.apply(UpdateDataModel(SURFACE_ID, path, value))
        settle()
        return renderer.counts
            .mapValues { (id, n) -> n - (before[id] ?: 0) }
            .filterValues { it != 0 }
    }

    /**
     * A host that routes `lookup` and `outer` to the agent (RFC-0004 A.5), with what it sent.
     */
    private class RoutingHost {
        private val sent = mutableListOf<CallAgentFunction>()
        private val answered = mutableSetOf<String>()
        lateinit var host: SurfaceHost

        init {
            val dynamicString =
                "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicString"
            fun function(name: String, arg: String) =
                """"$name": { "returnType": "string", "properties": { "@call": { "const": "$name" }, "args": { "type": "object", "properties": { "$arg": { "${'$'}ref": "$dynamicString" } }, "required": ["$arg"] } } }"""
            host =
                SurfaceHost(
                    validationMode = ValidationMode.LENIENT,
                    limits = SurfaceHostLimits(),
                    transport =
                        object : SduiTransport {
                            override val incoming: Flow<A2uiMessage> = emptyFlow()

                            override fun send(message: A2uiMessage) {
                                // As the A2A transport does: reads the data model while sending,
                                // here inside the composition.
                                host.surfaces[SURFACE_ID]?.dataModel?.root
                                if (message is CallAgentFunction)
                                    synchronized(sent) { sent.add(message) }
                            }
                        },
                    validator =
                        CatalogValidator.fromJsonString(
                            """
                    {
                      "catalogId": "$CATALOG_ID",
                      "components": {
                        "IsoColumn": { "type": "object", "properties": { "children": {} }, "required": [] },
                        "IsoText": { "type": "object", "properties": { "text": { "${'$'}ref": "$dynamicString" }, "@checks": {} }, "required": [] },
                        "IsoGated": { "type": "object", "properties": { "text": { "${'$'}ref": "$dynamicString" }, "gate": { "${'$'}ref": "$dynamicString" } }, "required": [] },
                        "IsoIntercept": { "type": "object", "properties": { "text": { "${'$'}ref": "$dynamicString" }, "label": { "${'$'}ref": "$dynamicString" }, "v": {} }, "required": [] },
                        "IsoAction": { "type": "object", "properties": { "onTap": {}, "note": {} }, "required": [] }
                      },
                      "functions": { ${function("lookup", "q")}, ${function("outer", "x")} }
                    }
                    """
                                .trimIndent()
                        ),
                )
        }

        fun calls(): List<CallAgentFunction> = synchronized(sent) { sent.toList() }

        /** Answers, from another thread, every call not answered yet that [which] accepts. */
        fun answer(text: String = "A", which: (CallAgentFunction) -> Boolean = { true }) {
            val open = calls().filter { which(it) && answered.add(it.functionCallId) }
            thread {
                open.forEach {
                    host.apply(
                        AgentFunctionResponse(
                            it.functionCallId,
                            FunctionResult.Value(JsonPrimitive(text)),
                        )
                    )
                }
            }
                .join()
        }

        /**
         * Fails the calls [which] selects with the agent's error: a failure is not cached, so a
         * binding given back is called again.
         */
        fun fail(which: (CallAgentFunction) -> Boolean = { true }) {
            val open = calls().filter { which(it) && answered.add(it.functionCallId) }
            thread {
                open.forEach {
                    host.apply(
                        AgentFunctionResponse(
                            it.functionCallId,
                            FunctionResult.Failure("EXECUTION_ERROR", "unavailable"),
                        )
                    )
                }
            }
                .join()
        }

        fun <T> use(block: RoutingHost.() -> T): T =
            try {
                block()
            } finally {
                host.coroutineScope.cancel()
            }
    }

    private fun call(name: String, arg: String, value: JsonElement) = buildJsonObject {
        put("@call", name)
        putJsonObject("args") { put(arg, value) }
    }

    private fun path(path: String) = buildJsonObject { put("@path", path) }

    private fun text(id: String, text: JsonElement, vararg more: Pair<String, JsonElement>) =
        buildJsonObject {
            put("id", id)
            put("component", "IsoText")
            put("text", text)
            more.forEach { (key, value) -> put(key, value) }
        }

    /**
     * #520: an action fired from an effect is not the user's gesture, so `openUrl` shows and opens
     * nothing.
     */
    @Test
    fun anOpenUrlActionFiredFromAnEffectOpensNothingAndReportsOnce() {
        val opened = mutableListOf<String>()
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                functionRegistry = FunctionRegistry.default(urlOpener = { opened += it }),
            )
        SduiDiagnostics.handler = { synchronized(diagnostics) { diagnostics += it } }
        try {
            val effect = buildJsonObject {
                put("id", "fx")
                put("component", "IsoEffect")
                putJsonObject("onLoadError") {
                    putJsonObject("functionCall") {
                        put("@call", "openUrl")
                        putJsonObject("args") { put("url", "https://example.com/x") }
                    }
                }
            }
            hosted(surface(data(), column("fx"), effect), host) {
                settle()
                assertTrue((renderer.counts["fx"] ?: 0) > 0, "the effect's component was composed")
                assertNull(state.pendingUrlHandOff)
                assertTrue(opened.isEmpty())
                assertEquals(
                    1,
                    synchronized(diagnostics) { diagnostics.count { "openUrl" in it } },
                    "got $diagnostics",
                )
                assertTrue(
                    synchronized(diagnostics) { diagnostics.single { "openUrl" in it } }
                        .contains("user activation")
                )
            }
        } finally {
            SduiDiagnostics.handler = original
            host.coroutineScope.cancel()
        }
    }

    /** An agent answer arriving on another thread recomposes the calling component, and only it. */
    @Test
    fun anAgentAnswerFromAnotherThreadRecomposesOnlyTheCallingComponent() =
        RoutingHost().use {
            hosted(
                surface(
                    data("q" to JsonPrimitive("a"), "b" to JsonPrimitive("B")),
                    column("ta", "tb"),
                    text("ta", call("lookup", "q", path("/q"))),
                    leaf("tb", "IsoText", "text" to "/b"),
                ),
                host,
            ) {
                assertEquals(null, renderer.composed["ta"], "errors: ${host.emittedErrors}")
                val before = renderer.counts.toMap()

                answer()
                settle()

                assertEquals("A", renderer.composed["ta"])
                assertEquals(
                    mapOf("ta" to 1),
                    renderer.counts
                        .mapValues { (id, n) -> n - (before[id] ?: 0) }
                        .filterValues { it != 0 },
                )
                assertEquals(1, calls().size, "the answered call is not repeated")
                // The new call is sent from a recomposition; the transport's read of the model
                // there must not stick.
                assertEquals(mapOf("ta" to 1), write("/q", JsonPrimitive("b")))
                assertEquals(2, calls().size)
                assertEquals(
                    mapOf("tb" to 1),
                    write("/b", JsonPrimitive("B2")),
                    "sending a call does not make its component a reader of the whole model",
                )
            }
        }

    /**
     * PR #523 review 1: more routed bindings than a surface keeps must settle, and must not call
     * the agent again.
     */
    @Test
    fun moreRoutedBindingsThanASurfaceKeepsSettleAndAreNotCalledAgain() =
        RoutingHost().use {
            val rows = 300
            val list = buildJsonObject {
                put("id", "root")
                put("component", "IsoColumn")
                putJsonObject("children") {
                    put("componentId", "row")
                    put("path", "/items")
                }
            }
            hosted(
                surface(
                    data(
                        "items" to
                            buildJsonArray {
                                repeat(rows) { add(buildJsonObject { put("name", "n$it") }) }
                            }
                    ),
                    list,
                    text("row", call("lookup", "q", path("name"))),
                ),
                host,
            ) {
                assertEquals(16, calls().size, "errors: ${host.emittedErrors}")
                val before = renderer.counts["row"] ?: 0

                repeat(3) {
                    answer()
                    settle()
                }

                assertEquals(16, calls().size, "an answer starts no further call")
                assertEquals(
                    16,
                    (renderer.counts["row"] ?: 0) - before,
                    "only the answered rows recompose",
                )
            }
        }

    private fun routedRows(prefix: String, count: Int) =
        (0 until count).map { text("$prefix$it", call("lookup", "q", JsonPrimitive("$prefix$it"))) }

    private fun rowIds(prefix: String, count: Int) = Array(count) { "$prefix$it" }

    private fun CallAgentFunction.asked() = (callFunction.args["q"] as JsonPrimitive).content

    /**
     * #524: a routed row that leaves the composition gives its binding back, so the rows that
     * replace it are served.
     */
    @Test
    fun routedRowsThatLeaveTheCompositionGiveTheirBindingsBack() =
        RoutingHost().use {
            val rows = 200
            hosted(
                surface(data(), column(*rowIds("a", rows)), *routedRows("a", rows).toTypedArray()),
                host,
            ) {
                assertEquals(16, calls().size, "errors: ${host.emittedErrors}")
                answer()
                settle()

                for (next in listOf("b", "c")) {
                    val before = calls().size
                    host.apply(
                        UpdateComponents(
                            SURFACE_ID,
                            listOf(column(*rowIds(next, rows))) + routedRows(next, rows),
                        )
                    )
                    settle()

                    val sent = calls().drop(before).map { it.asked() }
                    assertEquals(16, sent.size, "the rows of '$next' call, 16 at a time: $sent")
                    assertTrue(
                        sent.all { it.startsWith(next) },
                        "no call for a row that is gone: $sent",
                    )

                    answer("A$next")
                    settle()

                    assertEquals(
                        sent.sorted(),
                        rowIds(next, rows).filter { renderer.composed[it] == "A$next" }.sorted(),
                        "the rows that called show their answers",
                    )
                    assertEquals(before + 16, calls().size, "an answer starts no further call")
                }
            }
        }

    /**
     * #524: a row refused while the surface was full asks again once the rows before it have given
     * their bindings back.
     */
    @Test
    fun aRowRefusedWhileTheSurfaceWasFullAsksAgainOnceBindingsAreFreed() =
        RoutingHost().use {
            val rows = 250
            hosted(
                surface(data(), column(*rowIds("a", rows)), *routedRows("a", rows).toTypedArray()),
                host,
            ) {
                answer()
                settle()
                val before = calls().size

                // While the new rows compose the old ones still hold 250 of the 256 bindings, so
                // only 6 new rows get one at first.
                host.apply(
                    UpdateComponents(
                        SURFACE_ID,
                        listOf(column(*rowIds("b", rows))) + routedRows("b", rows),
                    )
                )
                settle()

                val sent = calls().drop(before).map { it.asked() }
                assertEquals(
                    16,
                    sent.size,
                    "rows past the sixth were refused and asked again: $sent",
                )
                assertTrue(sent.all { it.startsWith("b") }, "got $sent")
            }
        }

    /**
     * #524: the answer to a call whose component has left reaches nothing, and the component that
     * replaced it is served.
     */
    @Test
    fun anAnswerForAComponentThatLeftIsDropped() =
        RoutingHost().use {
            hosted(
                surface(data(), column("x"), text("x", call("lookup", "q", JsonPrimitive("x")))),
                host,
            ) {
                host.apply(
                    UpdateComponents(
                        SURFACE_ID,
                        listOf(column("y"), text("y", call("lookup", "q", JsonPrimitive("y")))),
                    )
                )
                settle()
                val before = renderer.counts.toMap()

                answer()
                settle()

                assertEquals(listOf("x", "y"), calls().map { it.asked() })
                assertEquals("A", renderer.composed["y"])
                assertEquals(
                    mapOf("y" to 1),
                    renderer.counts
                        .mapValues { (id, n) -> n - (before[id] ?: 0) }
                        .filterValues { it != 0 },
                )
            }
        }

    /** #524: a template row that leaves while its list stays gives its binding back. */
    @Test
    fun templateRowsThatLeaveWhileTheirListStaysGiveTheirBindingsBack() =
        RoutingHost().use {
            val rows = 200
            fun list(name: String) = buildJsonObject {
                put("id", "list$name")
                put("component", "IsoColumn")
                putJsonObject("children") {
                    put("componentId", "row$name")
                    put("path", "/$name")
                }
            }
            fun items(name: String) = buildJsonArray {
                repeat(rows) { add(buildJsonObject { put("name", "$name$it") }) }
            }
            val lists = listOf("a", "b", "c")
            val components =
                lists.map(::list) + lists.map { text("row$it", call("lookup", "q", path("name"))) }
            hosted(
                surface(
                    data("a" to items("a")),
                    column("lista", "listb", "listc"),
                    *components.toTypedArray(),
                ),
                host,
            ) {
                assertEquals(16, calls().size, "errors: ${host.emittedErrors}")
                answer()
                settle()

                for ((gone, next) in listOf("a" to "b", "b" to "c")) {
                    val before = calls().size
                    write("/$gone", JsonArray(emptyList()))
                    write("/$next", items(next))

                    val sent = calls().drop(before).map { it.asked() }
                    assertEquals(16, sent.size, "the rows of '$next' call: $sent")
                    assertTrue(sent.all { it.startsWith(next) }, "got $sent")
                    answer()
                    settle()
                }
            }
        }

    /**
     * Removes [id] from the root column and puts it back, so its placement leaves the composition
     * and a new one is made.
     */
    private suspend fun Hosted.leaveAndReturn(host: SurfaceHost, id: String) {
        host.apply(UpdateComponents(SURFACE_ID, listOf(column())))
        settle()
        host.apply(UpdateComponents(SURFACE_ID, listOf(column(id))))
        settle()
    }

    /**
     * #524: a component that becomes ready after its first pass still owns the bindings its first
     * `Render` reads.
     */
    @Test
    fun aBindingOfAComponentThatBecameReadyLaterIsGivenBackWhenItLeaves() =
        RoutingHost().use {
            val gated = buildJsonObject {
                put("id", "g")
                put("component", "IsoGated")
                put("gate", path("/gate"))
                put("text", call("lookup", "q", JsonPrimitive("g")))
            }
            hosted(surface(data(), column("g"), gated), host) {
                assertEquals(0, calls().size, "not ready, so not rendered: ${host.emittedErrors}")
                write("/gate", JsonPrimitive("open"))
                assertEquals(listOf("g"), calls().map { it.asked() })
                fail()
                settle()

                leaveAndReturn(host, "g")

                assertEquals(
                    listOf("g", "g"),
                    calls().map { it.asked() },
                    "the binding was given back, so the new placement calls again",
                )
            }
        }

    /**
     * #524: a binding read when an action is invoked belongs to the placement that made the action.
     */
    @Test
    fun aBindingReadByAnActionIsGivenBackWhenItsComponentLeaves() =
        RoutingHost().use {
            val tappable = buildJsonObject {
                put("id", "t")
                put("component", "IsoAction")
                putJsonObject("onTap") {
                    putJsonObject("event") {
                        put("name", "tap")
                        putJsonObject("context") {
                            put("k", call("lookup", "q", JsonPrimitive("t")))
                        }
                    }
                }
            }
            hosted(surface(data(), column("t"), tappable), host) {
                renderer.actions.getValue("t")()
                renderer.actions.getValue("t")()
                assertEquals(
                    listOf("t"),
                    calls().map { it.asked() },
                    "the second invocation reads the same binding: ${host.emittedErrors}",
                )
                fail()
                settle()

                leaveAndReturn(host, "t")
                renderer.actions.getValue("t")()

                assertEquals(listOf("t", "t"), calls().map { it.asked() })
            }
        }

    private fun tappable(id: String, q: JsonElement) = buildJsonObject {
        put("id", id)
        put("component", "IsoAction")
        putJsonObject("onTap") {
            putJsonObject("event") {
                put("name", "tap")
                putJsonObject("context") { put("k", call("lookup", "q", q)) }
            }
        }
    }

    /**
     * #524: a binding first read after the pass, here at action time, is its own component's: it
     * stays while that one stays, and goes with it.
     */
    @Test
    fun aBindingReadAfterThePassBelongsToItsOwnPlacement() =
        RoutingHost().use {
            hosted(
                surface(
                    data(),
                    column("t1", "t2"),
                    tappable("t1", JsonPrimitive("one")),
                    tappable("t2", JsonPrimitive("two")),
                ),
                host,
            ) {
                renderer.actions.getValue("t1")()
                renderer.actions.getValue("t2")()
                assertEquals(
                    listOf("one", "two"),
                    calls().map { it.asked() },
                    "errors: ${host.emittedErrors}",
                )
                // Answered first: a call still in flight is shared, so a second binding for it
                // would send nothing.
                fail()
                settle()

                host.apply(UpdateComponents(SURFACE_ID, listOf(column("t1"))))
                settle()
                renderer.actions.getValue("t1")()
                assertEquals(
                    listOf("one", "two"),
                    calls().map { it.asked() },
                    "the other component leaving does not free it",
                )

                host.apply(UpdateComponents(SURFACE_ID, listOf(column("t1", "t2"))))
                settle()
                renderer.actions.getValue("t2")()
                assertEquals(
                    listOf("one", "two", "two"),
                    calls().map { it.asked() },
                    "the component that left gave its own back",
                )
            }
        }

    /**
     * #524: a component sent again unchanged keeps a binding it reads only at action time; one sent
     * changed gives it back.
     */
    @Test
    fun aComponentSentAgainUnchangedKeepsABindingItReadsOnlyLater() =
        RoutingHost().use {
            hosted(surface(data(), column("t"), tappable("t", JsonPrimitive("t"))), host) {
                renderer.actions.getValue("t")()
                fail()
                settle()

                host.apply(UpdateComponents(SURFACE_ID, listOf(tappable("t", JsonPrimitive("t")))))
                settle()
                renderer.actions.getValue("t")()
                assertEquals(
                    listOf("t"),
                    calls().map { it.asked() },
                    "the same content sent again: ${host.emittedErrors}",
                )

                host.apply(
                    UpdateComponents(
                        SURFACE_ID,
                        listOf(
                            JsonObject(
                                tappable("t", JsonPrimitive("t")) +
                                    ("note" to JsonPrimitive("changed"))
                            )
                        ),
                    )
                )
                settle()
                renderer.actions.getValue("t")()
                assertEquals(
                    listOf("t", "t"),
                    calls().map { it.asked() },
                    "a changed component gives back what it does not read in that pass",
                )
            }
        }

    /** #524: the same in a template list: a row's late read is that row's. */
    @Test
    fun aRowsBindingReadAfterThePassBelongsToThatRow() =
        RoutingHost().use {
            hosted(
                surface(
                    data("items" to names("a", "b")),
                    templateList("row"),
                    tappable("row", path("name")),
                ),
                host,
            ) {
                renderer.actions.getValue("row@/items/0")()
                renderer.actions.getValue("row@/items/1")()
                assertEquals(
                    listOf("a", "b"),
                    calls().map { it.asked() },
                    "errors: ${host.emittedErrors}",
                )
                // Answered first: a call still in flight is shared, so a second binding for it
                // would send nothing.
                fail()
                settle()

                write("/items", names("a"))
                renderer.actions.getValue("row@/items/0")()
                assertEquals(
                    listOf("a", "b"),
                    calls().map { it.asked() },
                    "the other row leaving does not free it",
                )

                write("/items", names("a", "b"))
                renderer.actions.getValue("row@/items/1")()
                assertEquals(
                    listOf("a", "b", "b"),
                    calls().map { it.asked() },
                    "the row that left gave its own back",
                )
            }
        }

    /**
     * #524: a scope made by `WithActionInterceptor` reads for the placement that is composed now,
     * also after its node was replaced.
     */
    @Test
    fun anInterceptedScopeReadsForThePlacementAfterItsNodeIsReplaced() =
        RoutingHost().use {
            fun intercept(version: Int) = buildJsonObject {
                put("id", "i")
                put("component", "IsoIntercept")
                put("text", call("lookup", "q", JsonPrimitive("i")))
                put("label", path("/label"))
                put("v", version)
            }
            hosted(surface(data(), column("i"), intercept(1)), host) {
                answer()
                settle()

                host.apply(UpdateComponents(SURFACE_ID, listOf(intercept(2))))
                settle()
                write("/label", JsonPrimitive("again"))

                assertEquals(
                    listOf("i"),
                    calls().map { it.asked() },
                    "the binding is still claimed, so recomposing does not call again",
                )
                assertEquals("A", renderer.composed["i"])

                leaveAndReturn(host, "i")
                assertEquals(
                    listOf("i"),
                    calls().map { it.asked() },
                    "read through the derived scope, the binding was the placement's and was given back; " +
                        "the placement that returns reads the settled answer from the cache",
                )
                assertEquals("A", renderer.composed["i"])
            }
        }

    /**
     * #524: rows that stay in place while their list is pointed at another path give back the
     * bindings of the old item paths.
     */
    @Test
    fun rowsWhoseItemPathChangesGiveTheirBindingsBack() =
        RoutingHost().use {
            val rows = 200
            fun list(path: String) = buildJsonObject {
                put("id", "root")
                put("component", "IsoColumn")
                putJsonObject("children") {
                    put("componentId", "row")
                    put("path", path)
                }
            }
            fun items(name: String) = buildJsonArray {
                repeat(rows) { add(buildJsonObject { put("name", "$name$it") }) }
            }
            hosted(
                surface(
                    data("a" to items("a"), "b" to items("b"), "c" to items("c")),
                    list("/a"),
                    text("row", call("lookup", "q", path("name"))),
                ),
                host,
            ) {
                assertEquals(16, calls().size, "errors: ${host.emittedErrors}")
                answer()
                settle()

                for (next in listOf("b", "c")) {
                    val before = calls().size
                    host.apply(UpdateComponents(SURFACE_ID, listOf(list("/$next"))))
                    settle()

                    val sent = calls().drop(before).map { it.asked() }
                    assertEquals(16, sent.size, "the rows over '/$next' call: $sent")
                    assertTrue(sent.all { it.startsWith(next) }, "got $sent")
                    answer()
                    settle()
                }
            }
        }

    /**
     * #524: a component that leaves the composition and is composed again is a new binding: it has
     * no value and calls again.
     */
    @Test
    fun aComponentThatLeavesAndIsComposedAgainCallsAgain() =
        RoutingHost().use {
            hosted(
                surface(data(), column("x"), text("x", call("lookup", "q", JsonPrimitive("x")))),
                host,
            ) {
                answer(UNCACHED)
                settle()
                assertEquals(UNCACHED, renderer.composed["x"])

                leaveAndReturn(host, "x")

                assertEquals(listOf("x", "x"), calls().map { it.asked() })
                assertNull(renderer.composed["x"], "the answer given before it left is not shown")
                answer("B")
                settle()
                assertEquals("B", renderer.composed["x"])
            }
        }

    /**
     * #1582: a success is cached on the surface, so a component that leaves and is composed again
     * shows the answer it had, at once, and calls no more.
     */
    @Test
    fun aComponentThatLeavesAndReturnsShowsItsCachedAnswerAndCallsNoMore() =
        RoutingHost().use {
            hosted(
                surface(data(), column("x"), text("x", call("lookup", "q", JsonPrimitive("x")))),
                host,
            ) {
                answer()
                settle()
                assertEquals("A", renderer.composed["x"])

                leaveAndReturn(host, "x")

                assertEquals(listOf("x"), calls().map { it.asked() })
                assertEquals(
                    "A",
                    renderer.composed["x"],
                    "the settled answer is read from the cache",
                )
            }
        }

    private fun templateList(rowId: String) = buildJsonObject {
        put("id", "root")
        put("component", "IsoColumn")
        putJsonObject("children") {
            put("componentId", rowId)
            put("path", "/items")
        }
    }

    /**
     * #525: a template row's checks are evaluated in the row's scope only, so the list sends no
     * call of its own.
     */
    @Test
    fun aRoutedCheckOnATemplateRowIsCalledOncePerRow() =
        RoutingHost().use {
            val checks = buildJsonArray {
                add(
                    buildJsonObject {
                        put("condition", call("lookup", "q", path("name")))
                        put("message", "m")
                    }
                )
            }
            hosted(
                surface(
                    data("items" to names("a", "b", "c")),
                    templateList("row"),
                    text("row", JsonPrimitive("x"), "@checks" to checks),
                ),
                host,
            ) {
                repeat(3) {
                    answer()
                    settle()
                }

                val sent = calls().map { it.callFunction.args }
                assertEquals(
                    listOf("a", "b", "c").map { JsonObject(mapOf("q" to JsonPrimitive(it))) },
                    sent.sortedBy { it.toString() },
                    "errors: ${host.emittedErrors}",
                )
            }
        }

    /**
     * #525: a row's state binding is read by the row, with the row's item prefix, not by the list.
     */
    @Test
    fun aRowsStateBindingIsReadInTheRowsScope() =
        hosted(
            surface(
                data(
                    "items" to
                        buildJsonArray {
                            repeat(3) {
                                add(
                                    buildJsonObject {
                                        put("name", "n$it")
                                        put("on", true)
                                    }
                                )
                            }
                        }
                ),
                templateList("row"),
                leaf("row", "IsoText", "text" to "name", "enabled" to "on"),
            )
        ) {
            assertEquals(mapOf("row" to 1), write("/items/1/on", JsonPrimitive(false)))
            // The list's own scope has no `on`: a write there reaches no row.
            assertEquals(emptyMap(), write("/on", JsonPrimitive(false)))
        }

    /**
     * PR #523 review 1: a property and a check with the same nested routed call must not restart
     * each other's call.
     */
    @Test
    fun aNestedRoutedCallInAPropertyAndACheckOfOneNodeIsNotCalledInALoop() =
        RoutingHost().use {
            val nested = call("outer", "x", call("lookup", "q", path("/q")))
            val checks = buildJsonArray {
                add(
                    buildJsonObject {
                        put("condition", nested)
                        put("message", "m")
                    }
                )
            }
            hosted(
                surface(
                    data("q" to JsonPrimitive("a")),
                    column("t"),
                    text("t", nested, "@checks" to checks),
                ),
                host,
            ) {
                repeat(4) {
                    answer()
                    settle()
                }
                val quiet = calls().size

                state.apply(UpdateDataModel(SURFACE_ID, "/q", JsonPrimitive("b")))
                settle()
                // The agent answers every `outer` call at once and leaves the new `lookup` pending.
                val rounds =
                    (1..8).map {
                        answer { it.callFunction.call == "outer" }
                        settle()
                        calls().size
                    }

                assertEquals(
                    rounds[0],
                    rounds.last(),
                    "calls after /q changed, from $quiet: $rounds",
                )
            }
        }

    @Test
    fun aWriteRecomposesOnlyItsReaderIncludingTwoWayFields() =
        hosted(
            surface(
                data(
                    "a" to JsonPrimitive("A"),
                    "b" to JsonPrimitive("B"),
                    "c" to JsonPrimitive("C"),
                    "field" to JsonPrimitive("F"),
                ),
                column("ta", "tb", "tc", "field"),
                leaf("ta", "IsoText", "text" to "/a"),
                leaf("tb", "IsoText", "text" to "/b"),
                leaf("tc", "IsoText", "text" to "/c"),
                leaf("field", "IsoBound", "value" to "/field"),
            )
        ) {
            assertEquals(mapOf("tb" to 1), write("/b", JsonPrimitive("B2")))
            assertEquals("B2", renderer.composed["tb"])
            assertEquals(
                mapOf("ta" to 1),
                write("/a", JsonPrimitive("A2")),
                "a two-way field is not a reader of /a",
            )
        }

    @Test
    fun aWriteToAnUnboundPathRecomposesNothing() =
        hosted(
            surface(
                data("a" to JsonPrimitive("A")),
                column("ta"),
                leaf("ta", "IsoText", "text" to "/a"),
            )
        ) {
            assertEquals(emptyMap(), write("/z", JsonPrimitive("Z")))
        }

    @Test
    fun structuralSharingKeepsSiblingPathsIsolated() =
        hosted(
            surface(
                data("obj" to data("x" to JsonPrimitive("X"), "y" to JsonPrimitive("Y"))),
                column("tx"),
                leaf("tx", "IsoText", "text" to "/obj/x"),
            )
        ) {
            assertEquals(emptyMap(), write("/obj/y", JsonPrimitive("Y2")))
            assertEquals(mapOf("tx" to 1), write("/obj/x", JsonPrimitive("X2")))
            assertEquals("X2", renderer.composed["tx"])
        }

    @Test
    fun readsOutsideCompositionSeeTheCurrentValue() =
        hosted(
            surface(
                data("a" to JsonPrimitive("A")),
                column("ta"),
                leaf("ta", "IsoText", "text" to "/a"),
            )
        ) {
            state.apply(UpdateDataModel(SURFACE_ID, "/a", JsonPrimitive("A2")))
            // Cached and observed in composition, written, then read before any frame.
            assertEquals(JsonPrimitive("A2"), state.resolvePointer("/a"))
            settle()
            assertEquals("A2", renderer.composed["ta"])
        }

    @Test
    fun trackedPathsLastUntilResetAndShareCanonicalKeys() =
        hosted(
            surface(
                data("a" to JsonPrimitive("A"), "b" to JsonPrimitive("B")),
                column("ta", "tb"),
                leaf("ta", "IsoText", "text" to "/a"),
                leaf("tb", "IsoText", "text" to "/b"),
            )
        ) {
            assertEquals(2, state.dataModel.trackedPathCount)
            assertEquals(JsonPrimitive("A"), state.observePointer("a"))
            assertEquals(2, state.dataModel.trackedPathCount, "'a' and '/a' share one entry")

            state.apply(
                surface(
                    data("a" to JsonPrimitive("A9"), "b" to JsonPrimitive("B9")),
                    column("ta", "tb"),
                    leaf("ta", "IsoText", "text" to "/a"),
                    leaf("tb", "IsoText", "text" to "/b"),
                )
            )
            assertEquals(0, state.dataModel.trackedPathCount, "reset drops the tracked paths")
            settle()
            assertEquals("A9", renderer.composed["ta"])
            assertEquals("B9", renderer.composed["tb"])
            assertEquals(2, state.dataModel.trackedPathCount)
        }

    @Test
    fun aStateBearingBindingIsReadInTheParentScope() =
        hosted(
            surface(
                data(
                    "flag" to JsonPrimitive(true),
                    "a" to JsonPrimitive("A"),
                    "b" to JsonPrimitive("B"),
                ),
                column("gated", "ta", "tb"),
                leaf("gated", "IsoText", "text" to "/a", "enabled" to "/flag"),
                leaf("ta", "IsoText", "text" to "/a"),
                leaf("tb", "IsoText", "text" to "/b"),
            )
        ) {
            // `enabled` is read by the parent's RenderChildren pass (resolveEffectiveNode), so that
            // pass re-runs.
            // Siblings resolve to the identical node and scope, so strong skipping skips them: only
            // the child
            // whose state changed recomposes. Observed on Kotlin 2.4.0 / Compose 1.12.0 (#399 plan
            // test g).
            assertEquals(mapOf("gated" to 1), write("/flag", JsonPrimitive(false)))
        }

    @Test
    fun replacingAnAncestorRecomposesItsDescendantReaders() =
        hosted(
            surface(
                data("obj" to data("x" to JsonPrimitive("X"))),
                column("tx"),
                leaf("tx", "IsoText", "text" to "/obj/x"),
            )
        ) {
            assertEquals(mapOf("tx" to 1), write("/obj", data("x" to JsonPrimitive("X2"))))
            assertEquals("X2", renderer.composed["tx"])
        }

    @Test
    fun writingBelowAReadPathRecomposesItsReaderOnly() =
        hosted(
            surface(
                data(
                    "obj" to data("x" to data("y" to JsonPrimitive("Y")), "z" to JsonPrimitive("Z"))
                ),
                column("tx", "tz"),
                leaf("tx", "IsoText", "text" to "/obj/x"),
                leaf("tz", "IsoText", "text" to "/obj/z"),
            )
        ) {
            assertEquals(mapOf("tx" to 1), write("/obj/x/y", JsonPrimitive("Y2")))
        }

    @Test
    fun deletingAPathRecomposesItsReaderOnly() =
        hosted(
            surface(
                data("obj" to data("x" to JsonPrimitive("X"), "z" to JsonPrimitive("Z"))),
                column("tx", "tz"),
                leaf("tx", "IsoText", "text" to "/obj/x"),
                leaf("tz", "IsoText", "text" to "/obj/z"),
            )
        ) {
            assertEquals(mapOf("tx" to 1), write("/obj/x", JsonNull))
            assertEquals(null, renderer.composed["tx"])
        }

    @Test
    fun replacingOrDeletingTheRootRecomposesEveryReader() =
        hosted(
            surface(
                data("a" to JsonPrimitive("A"), "b" to JsonPrimitive("B")),
                column("ta", "tb"),
                leaf("ta", "IsoText", "text" to "/a"),
                leaf("tb", "IsoText", "text" to "/b"),
            )
        ) {
            assertEquals(
                mapOf("ta" to 1, "tb" to 1),
                write("", data("a" to JsonPrimitive("A2"), "b" to JsonPrimitive("B2"))),
            )
            assertEquals("B2", renderer.composed["tb"])
            assertEquals(mapOf("ta" to 1, "tb" to 1), write("", JsonNull))
            assertEquals(null, renderer.composed["ta"])
        }

    private fun names(vararg n: String) = buildJsonArray {
        n.forEach { add(data("name" to JsonPrimitive(it))) }
    }

    /**
     * #374: a null written at a list index keeps the slot, so only that index's readers recompose
     * (C4).
     */
    @Test
    fun nullingAnArrayElementRecomposesOnlyItsReaders() =
        hosted(
            surface(
                data("list" to names("A", "B", "C")),
                column("n0", "n1", "n2"),
                leaf("n0", "IsoText", "text" to "/list/0/name"),
                leaf("n1", "IsoText", "text" to "/list/1/name"),
                leaf("n2", "IsoText", "text" to "/list/2/name"),
            )
        ) {
            assertEquals(mapOf("n0" to 1), write("/list/0", JsonNull))
            assertEquals(
                listOf(null, "B", "C"),
                listOf(renderer.composed["n0"], renderer.composed["n1"], renderer.composed["n2"]),
            )
        }

    @Test
    fun deletingAnArrayElementRecomposesReadersOfShiftedIndices() =
        hosted(
            surface(
                data("list" to names("A", "B", "C")),
                column("n0", "n1", "n2"),
                leaf("n0", "IsoText", "text" to "/list/0/name"),
                leaf("n1", "IsoText", "text" to "/list/1/name"),
                leaf("n2", "IsoText", "text" to "/list/2/name"),
            )
        ) {
            val before = renderer.counts.toMap()
            state.dataModel.delete("/list/0")
            settle()
            assertEquals(
                mapOf("n0" to 1, "n1" to 1, "n2" to 1),
                renderer.counts
                    .mapValues { (id, n) -> n - (before[id] ?: 0) }
                    .filterValues { it != 0 },
            )
            assertEquals(
                listOf("B", "C", null),
                listOf(renderer.composed["n0"], renderer.composed["n1"], renderer.composed["n2"]),
            )
        }

    @Test
    fun paddingAnArrayRecomposesReadersOfPaddedIndices() =
        hosted(
            surface(
                data(
                    "list" to
                        buildJsonArray {
                            add(JsonPrimitive("A"))
                            add(JsonPrimitive("B"))
                        }
                ),
                column("l3", "l0"),
                leaf("l3", "IsoText", "text" to "/list/3"),
                leaf("l0", "IsoText", "text" to "/list/0"),
            )
        ) {
            assertEquals(
                mapOf("l3" to 1),
                write("/list/5", JsonPrimitive("F")).filterKeys { it == "l3" },
            )
            assertEquals(JsonNull, state.resolvePointer("/list/3"), "padding is JSON null")
        }

    @Test
    fun creatingAContainerRecomposesReadersOfItsOtherIndices() =
        hosted(
            surface(
                data("a" to JsonPrimitive("A")),
                column("x1"),
                leaf("x1", "IsoText", "text" to "/x/1"),
            )
        ) {
            assertEquals(mapOf("x1" to 1), write("/x/0", JsonPrimitive("X0")))
        }

    @Test
    fun appendingRecomposesOnlyTheNewIndexReader() =
        hosted(
            surface(
                data(
                    "list" to
                        buildJsonArray {
                            add(JsonPrimitive("A"))
                            add(JsonPrimitive("B"))
                        }
                ),
                column("l0", "l2"),
                leaf("l0", "IsoText", "text" to "/list/0"),
                leaf("l2", "IsoText", "text" to "/list/2"),
            )
        ) {
            assertEquals(mapOf("l2" to 1), write("/list/2", JsonPrimitive("C")))
            assertEquals("C", renderer.composed["l2"])
        }

    /**
     * A zero-led segment is no list index: its reader reads nothing, a write through it is refused
     * and a delete through it changes nothing, while the reader of the canonical index follows
     * writes to the item.
     */
    @Test
    fun aZeroLedSegmentIsNoIndex() =
        hosted(
            surface(
                data(
                    "list" to
                        buildJsonArray {
                            add(JsonPrimitive("A"))
                            add(JsonPrimitive("B"))
                        }
                ),
                column("zeroLed", "canon"),
                leaf("zeroLed", "IsoText", "text" to "/list/01"),
                leaf("canon", "IsoText", "text" to "/list/1"),
            )
        ) {
            assertEquals(null, renderer.composed["zeroLed"])
            // #1722: the aliased reader depends on its own value, not the whole tree.
            assertEquals(mapOf("canon" to 1), write("/list/1", JsonPrimitive("B2")))
            assertEquals("B2", renderer.composed["canon"])
            assertEquals(null, renderer.composed["zeroLed"])
            // #374: a write to the zero-led spelling is refused, so nothing changes and nothing
            // recomposes.
            assertEquals(emptyMap(), write("/list/01", JsonPrimitive("B3")))
            assertEquals(JsonPrimitive("B2"), state.dataModel["/list/1"])

            val before = renderer.counts.toMap()
            state.dataModel.delete("/list/01")
            settle()
            assertEquals(before, renderer.counts.toMap())
            assertEquals(JsonPrimitive("B2"), state.dataModel["/list/1"])
        }

    /**
     * #374: a two-way field bound through a primitive keeps the user's text and writes nothing; it
     * never throws.
     */
    @Test
    fun aTwoWayWriteTheDataModelRefusesIsDropped() =
        hosted(
            surface(
                data("name" to JsonPrimitive("Ada")),
                column("field"),
                leaf("field", "IsoBound", "value" to "/name/first"),
            )
        ) {
            val before = state.dataModel.root
            binding<String>("field").update!!("typed")
            settle()
            assertSame(before, state.dataModel.root)
            assertEquals(
                "typed",
                binding<String>("field").value,
                "the field keeps what the user typed",
            )
        }

    @Test
    fun escapedKeysMatchBetweenReaderAndWriter() =
        hosted(
            surface(
                data("a/b" to JsonPrimitive("AB"), "c" to JsonPrimitive("C")),
                column("ab", "tc"),
                leaf("ab", "IsoText", "text" to "/a~1b"),
                leaf("tc", "IsoText", "text" to "/c"),
            )
        ) {
            assertEquals(mapOf("ab" to 1), write("/a~1b", JsonPrimitive("AB2")))
            assertEquals("AB2", renderer.composed["ab"])
        }

    @Test
    fun aStructurallyEqualWriteRecomposesNothing() =
        hosted(
            surface(
                data("a" to JsonPrimitive("A")),
                column("ta"),
                leaf("ta", "IsoText", "text" to "/a"),
            )
        ) {
            assertEquals(emptyMap(), write("/a", JsonPrimitive("A")))
        }

    @Test
    fun aWriteInsideAnExplicitSnapshotOnAnotherThreadReachesItsReader() =
        hosted(
            surface(
                data("a" to JsonPrimitive("A"), "b" to JsonPrimitive("B")),
                column("ta", "tb"),
                leaf("ta", "IsoText", "text" to "/a"),
                leaf("tb", "IsoText", "text" to "/b"),
            )
        ) {
            thread { Snapshot.withMutableSnapshot { state.dataModel["/a"] = JsonPrimitive("A2") } }
                .join()
            settle()
            assertEquals("A2", renderer.composed["ta"])
        }

    @Test
    fun aGlobalWriteOnAnotherThreadRecomposesOnlyItsReader() =
        hosted(
            surface(
                data("a" to JsonPrimitive("A"), "b" to JsonPrimitive("B")),
                column("ta", "tb"),
                leaf("ta", "IsoText", "text" to "/a"),
                leaf("tb", "IsoText", "text" to "/b"),
            )
        ) {
            val before = renderer.counts.toMap()
            thread { state.dataModel["/a"] = JsonPrimitive("A2") }.join()
            settle()
            assertEquals("A2", renderer.composed["ta"])
            assertEquals(before["tb"], renderer.counts["tb"])
        }

    @Test
    fun concurrentGlobalWritersLoseNoWriteAndReadersMatchTheModel() =
        hosted(
            surface(
                data("a" to JsonPrimitive(-1), "b" to JsonPrimitive(-1)),
                column("ta", "tb"),
                leaf("ta", "IsoText", "text" to "/a"),
                leaf("tb", "IsoText", "text" to "/b"),
            )
        ) {
            repeat(200) { round ->
                val writers =
                    listOf("/a", "/b").map { path ->
                        thread {
                            repeat(50) { i ->
                                state.dataModel[path] = JsonPrimitive(round * 100 + i)
                            }
                        }
                    }
                writers.forEach { it.join() }
                settle()
                val last = (round * 100 + 49).toString()
                assertEquals(
                    JsonPrimitive(round * 100 + 49),
                    state.dataModel["/a"],
                    "round $round lost a write to /a",
                )
                assertEquals(
                    JsonPrimitive(round * 100 + 49),
                    state.dataModel["/b"],
                    "round $round lost a write to /b",
                )
                assertEquals(last, renderer.composed["ta"])
                assertEquals(last, renderer.composed["tb"])
            }
        }

    @Test
    fun aResetInsideASnapshotThatNeverAppliesLeavesNoReaderStale() =
        hosted(
            surface(
                data("a" to JsonPrimitive("A"), "b" to JsonPrimitive("B")),
                column("ta", "tb"),
                leaf("ta", "IsoText", "text" to "/a"),
                leaf("tb", "IsoText", "text" to "/b"),
            )
        ) {
            // Discarded without apply.
            val discarded = Snapshot.takeMutableSnapshot()
            discarded.enter {
                state.dataModel.reset(data("a" to JsonPrimitive("A9"), "b" to JsonPrimitive("B9")))
            }
            discarded.dispose()
            settle()
            write("/a", JsonPrimitive("A2"))
            write("/b", JsonPrimitive("B2"))
            assertEquals(
                listOf("A2", "B2"),
                listOf(renderer.composed["ta"], renderer.composed["tb"]),
            )

            // Fails to apply: a global write to root lands first.
            val conflicting = Snapshot.takeMutableSnapshot()
            conflicting.enter {
                state.dataModel.reset(data("a" to JsonPrimitive("A8"), "b" to JsonPrimitive("B8")))
            }
            state.dataModel["/c"] = JsonPrimitive("C")
            assertEquals(false, conflicting.apply().succeeded)
            conflicting.dispose()
            settle()
            write("/a", JsonPrimitive("A3"))
            write("/b", JsonPrimitive("B3"))
            assertEquals(
                listOf("A3", "B3"),
                listOf(renderer.composed["ta"], renderer.composed["tb"]),
            )
        }

    /**
     * Smoke test only: it cannot prove the absence of races (the argument in `DataModel.read`'s
     * KDoc does). A writer thread writes while frames are pumped, new paths register mid-run, and
     * some rounds reset.
     */
    @Test
    fun concurrentWritesRegistrationAndResetLeaveNoReaderStale() {
        val baseLeaves = (0 until 20).map { leaf("v$it", "IsoText", "text" to "/v/$it") }
        fun baseData(seed: Int) =
            data(
                "v" to data(*(0 until 20).map { "$it" to JsonPrimitive("s$seed") }.toTypedArray()),
                "w" to data(*(0 until 20).map { "$it" to JsonPrimitive("s$seed") }.toTypedArray()),
            )
        repeat(50) { round ->
            hosted(
                surface(
                    baseData(round),
                    column(*(0 until 20).map { "v$it" }.toTypedArray()),
                    *baseLeaves.toTypedArray(),
                )
            ) {
                val stop = java.util.concurrent.atomic.AtomicBoolean(false)
                val dropped = java.util.concurrent.atomic.AtomicInteger()
                val writer = thread {
                    val random = kotlin.random.Random(round)
                    var i = 0
                    while (!stop.get()) {
                        val path =
                            if (random.nextBoolean()) "/v/${random.nextInt(20)}"
                            else "/w/${random.nextInt(20)}"
                        val value = JsonPrimitive("r$round-${i++}")
                        if (random.nextBoolean()) {
                            state.dataModel[path] = value
                        } else {
                            try {
                                Snapshot.withMutableSnapshot { state.dataModel[path] = value }
                            } catch (e: SnapshotApplyConflictException) {
                                dropped.incrementAndGet()
                            }
                        }
                    }
                }
                val deadline = System.nanoTime() + 300_000_000L
                var registered = false
                var reset = false
                while (System.nanoTime() < deadline) {
                    pump()
                    if (!registered && System.nanoTime() > deadline - 200_000_000L) {
                        registered = true
                        val all = (0 until 20).map { "v$it" } + (0 until 20).map { "w$it" }
                        state.apply(
                            UpdateComponents(
                                SURFACE_ID,
                                listOf(column(*all.toTypedArray())) +
                                    (0 until 20).map {
                                        leaf("w$it", "IsoText", "text" to "/w/$it")
                                    },
                            )
                        )
                    }
                    if (round % 10 == 0 && !reset && System.nanoTime() > deadline - 100_000_000L) {
                        reset = true
                        state.apply(
                            surface(
                                baseData(round + 1000),
                                column(*(0 until 20).map { "v$it" }.toTypedArray()),
                                *baseLeaves.toTypedArray(),
                            )
                        )
                    }
                }
                stop.set(true)
                writer.join()
                settle()
                for ((id, path) in
                    state.components.values
                        .filter { it.component == "IsoText" }
                        .map {
                            it.id to
                                ((it.props["text"] as JsonObject)["@path"] as JsonPrimitive).content
                        }) {
                    assertEquals(
                        (state.dataModel[path] as? JsonPrimitive)?.content,
                        renderer.composed[id],
                        "round $round: $id reads $path",
                    )
                }
            }
        }
    }

    // --- #405: the bounded path registry ---

    /** Keyed readers that call [DataModel.read] directly, counting compositions per path. */
    private class PathReaders(private val model: DataModel) {
        val counts = HashMap<String, Int>()
        val seen = HashMap<String, JsonElement?>()

        @Composable
        fun Reader(path: String) {
            counts[path] = (counts[path] ?: 0) + 1
            seen[path] = model.read(path)
        }
    }

    /**
     * Composes a path of [readers] once [step] reaches 1, and again at 2, where it also runs
     * [atTwo]: a composable ahead of the readers below it, which a frame composes first.
     */
    @Composable
    private fun Gate(step: IntState, readers: PathReaders, atTwo: () -> Unit) {
        when (step.intValue) {
            1 -> {
                readers.Reader("/n1")
                readers.Reader("/n2")
            }
            2 -> {
                readers.Reader("/m1")
                atTwo()
            }
        }
    }

    private class ReaderHost(
        val model: DataModel,
        private val recomposer: Recomposer,
        private val clock: BroadcastFrameClock,
    ) {
        val readers = PathReaders(model)
        val compositions = mutableListOf<Composition>()
        var nowMs = 0L
        private var frameTime = 0L
        private var writes = 0

        fun compose(content: @Composable () -> Unit): Composition =
            Composition(UnitApplier(), recomposer).also {
                compositions += it
                it.setContent(content)
            }

        /** Steps the registry clock past the grace period. */
        fun advancePastGrace() {
            nowMs += PathRegistry.REAP_GRACE_MS + 1
        }

        /** A global write to a path nobody reads; it changes the root and nothing else. */
        fun touch() {
            model["/w"] = JsonPrimitive(++writes)
        }

        /** One frame, after delivering pending global writes. */
        suspend fun frame() {
            Snapshot.sendApplyNotifications()
            yield()
            clock.sendFrame(++frameTime)
            yield()
        }

        /** Frames until no work is pending, delivering global writes (a probe's) between them. */
        suspend fun settle() {
            var frames = 0
            while (true) {
                Snapshot.sendApplyNotifications()
                yield()
                if (!recomposer.hasPendingWork) break
                clock.sendFrame(++frameTime)
                check(++frames < 100) { "recomposition did not settle" }
            }
        }

        /** Three writes: a newly tracked path is published and steady after them. */
        suspend fun warm() {
            repeat(3) {
                touch()
                settle()
            }
        }

        /** Compositions per path that [write], and the settling after it, caused. */
        suspend fun recomposed(write: () -> Unit): Map<String, Int> {
            val before = readers.counts.toMap()
            write()
            settle()
            return readers.counts
                .mapValues { (path, n) -> n - (before[path] ?: 0) }
                .filterValues { it != 0 }
        }

        /**
         * Rounds of "step the clock past the grace period, write, settle" until [target] paths are
         * tracked; fails after [maxRounds]. Returns the rounds it took.
         */
        suspend fun roundsUntilTracked(target: Int, maxRounds: Int): Int {
            var rounds = 0
            while (model.trackedPathCount < target) {
                check(rounds < maxRounds) { "tracked ${model.trackedPathCount} of $target" }
                rounds++
                advancePastGrace()
                touch()
                settle()
            }
            return rounds
        }
    }

    /**
     * Runs [block] with a [Recomposer] on the test thread; any number of compositions can share it.
     * The registry clock is the host's counter, installed before the first composition.
     */
    private fun withReaders(
        model: DataModel = DataModel(),
        block: suspend ReaderHost.() -> Unit,
    ) = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val host = ReaderHost(model, recomposer, clock)
        model.registryClock = { host.nowMs }
        try {
            host.block()
        } finally {
            host.compositions.forEach { it.dispose() }
            recomposer.close()
            runner.cancel()
        }
    }

    /**
     * #405, AC1: 10,000 distinct paths, each read by a reader that then leaves, keep the registry
     * within its bound, and a reader of a long-reaped path is still isolated.
     */
    @Test
    fun tenThousandPathsReadOnceEachStayWithinTheBound() = withReaders {
        var window by mutableStateOf(emptyList<String>())
        compose { for (p in window) key(p) { readers.Reader(p) } }
        for (step in 0 until 100) {
            advancePastGrace()
            window = List(100) { "/p/${step * 100 + it}" }
            settle()
            warm()
            assertTrue(model.trackedPathCount <= PathRegistry.TRACKED_PATH_BOUND)
            val path = "/p/${step * 100 + 7}"
            model[path] = JsonPrimitive("v$step")
            settle()
            assertEquals(JsonPrimitive("v$step"), readers.seen[path])
        }
        assertTrue(model.registryProbeCount > 0)

        advancePastGrace()
        window = listOf("/p/0")
        settle()
        warm()
        assertEquals(mapOf("/p/0" to 1), recomposed { model["/p/0"] = JsonPrimitive("back") })
        assertEquals(JsonPrimitive("back"), readers.seen["/p/0"])
    }

    /** #405, task 4: a reader whose entry was reaped recomposes on a write to its path. */
    @Test
    fun aReaderOfAnEvictedPathRecomposesOnAWriteToIt() = withReaders {
        var window by mutableStateOf(emptyList<String>())
        compose { for (p in window) key(p) { readers.Reader(p) } }
        window = listOf("/x")
        settle()
        warm()
        window = List(3000) { "/f/$it" }
        settle()
        warm()
        advancePastGrace()
        window = List(3000) { "/g/$it" }
        settle()
        advancePastGrace()
        touch()
        settle()
        assertTrue(model.trackedPathCount < 4000, "the dead /x and /f entries are reaped")

        window = listOf("/x")
        settle()
        model["/x"] = JsonPrimitive("one")
        settle()
        assertEquals(JsonPrimitive("one"), readers.seen["/x"])
        warm()
        assertEquals(mapOf("/x" to 1), recomposed { model["/x"] = JsonPrimitive("two") })
        assertEquals(JsonPrimitive("two"), readers.seen["/x"])
    }

    /**
     * #405, plan review 1: the frame that reaps a steady reader's entry also holds a write to its
     * path, from another thread, before the reader reads again.
     */
    @Test
    fun aWriteBetweenAReapAndTheReadersNextReadStillReachesIt() = withReaders {
        val step = mutableIntStateOf(0)
        var window by mutableStateOf(emptyList<String>())
        compose {
            Gate(step, readers) { thread { model["/x"] = JsonPrimitive("new") }.join() }
            readers.Reader("/x")
            for (p in window) key(p) { readers.Reader(p) }
        }
        window = List(2046) { "/a/$it" }
        settle()
        warm()
        assertEquals(2047, model.trackedPathCount)
        window = window + List(2047) { "/b/$it" }
        settle()
        warm()
        assertEquals(1, model.registryProbeCount)
        assertEquals(4094, model.trackedPathCount)

        // F1: the second new path is the 2,048th since the probe: a probe, with no reap.
        step.intValue = 1
        frame()
        assertEquals(2, model.registryProbeCount)
        assertEquals(PathRegistry.TRACKED_PATH_BOUND, model.trackedPathCount)

        // F2: the registry is full and the probe is old: a new path ahead of /x reaps its entry
        // before it reads again, and the write lands before it does.
        advancePastGrace()
        step.intValue = 2
        settle()
        assertTrue(model.registryProbeCount >= 3)
        assertTrue(model.trackedPathCount <= PathRegistry.TRACKED_PATH_BOUND)
        assertEquals(JsonPrimitive("new"), readers.seen["/x"])
        warm()
        assertEquals(mapOf("/x" to 1), recomposed { model["/x"] = JsonPrimitive("newer") })
        assertEquals(JsonPrimitive("newer"), readers.seen["/x"])
    }

    /** The reads [body] makes of the model, in a read-only snapshot of its own. */
    private fun <T> observedReads(body: () -> T): Pair<T, Set<Any>> {
        val reads = HashSet<Any>()
        val snapshot = Snapshot.takeSnapshot { reads += it }
        try {
            return snapshot.enter(body) to reads
        } finally {
            snapshot.dispose()
        }
    }

    /** #405: the same interleaving outside composition: reads in snapshots on the test thread. */
    @Test
    fun aWriteBetweenAReapAndAReadOutsideCompositionStillInvalidatesTheReader() {
        val model = DataModel()
        var nowMs = 0L
        model.registryClock = { nowMs }
        model.read("/x")
        repeat(PathRegistry.TRACKED_PATH_BOUND - 1) { model.read("/f/$it") }
        assertEquals(PathRegistry.TRACKED_PATH_BOUND, model.trackedPathCount)
        assertEquals(2, model.registryProbeCount)
        Snapshot.sendApplyNotifications()
        nowMs += PathRegistry.REAP_GRACE_MS + 1

        // The reap: a new path on the full registry; /x has not been read since the last probe.
        observedReads { model.read("/n") }
        assertEquals(3, model.registryProbeCount)
        assertTrue(model.trackedPathCount < PathRegistry.TRACKED_PATH_BOUND)

        // /y is read (its entry pending), /x is read in a snapshot taken before the write.
        val changed = HashSet<Any>()
        val handle = Snapshot.registerApplyObserver { set, _ -> changed.addAll(set) }
        val (_, yReads) = observedReads { model.read("/y") }
        val xReads = HashSet<Any>()
        val reading = Snapshot.takeSnapshot { xReads += it }
        model["/x"] = JsonPrimitive("X")
        model["/y"] = JsonPrimitive("Y")
        val x = reading.enter { model.read("/x") }
        reading.dispose()
        Snapshot.sendApplyNotifications()
        handle.dispose()

        assertNull(x, "the snapshot predates the write")
        assertTrue(yReads.any { it in changed }, "a pending entry depends on the root")
        assertTrue(xReads.any { it in changed }, "a re-registered entry depends on the root")
    }

    /**
     * #405, plan review 2: more live readers than the bound settle, are not reaped by each other,
     * and are all tracked after a few rounds.
     */
    @Test
    fun moreLiveReadersThanTheBoundSettleAndStayIsolated() = withReaders {
        val readersOf = List(10_000) { "/p/$it" }
        compose { for (p in readersOf) key(p) { readers.Reader(p) } }
        settle()
        assertEquals(PathRegistry.TRACKED_PATH_BOUND, model.trackedPathCount)

        assertTrue(roundsUntilTracked(10_000, maxRounds = 2) <= 2)
        assertTrue(model.registryProbeCount < 10, "probes: ${model.registryProbeCount}")
        model["/p/0"] = JsonPrimitive("init")
        settle()
        warm()
        assertEquals(mapOf("/p/0" to 1), recomposed { model["/p/0"] = JsonPrimitive("a") })
        assertEquals(JsonPrimitive("a"), readers.seen["/p/0"])
    }

    /**
     * New readers composed ahead of the tracked ones do not cost the tracked ones their entries.
     */
    @Test
    fun readersComposedAheadOfTrackedOnesLeaveThemTracked() = withReaders {
        var ahead by mutableStateOf(emptyList<String>())
        val old = List(PathRegistry.TRACKED_PATH_BOUND) { "/o/$it" }
        compose {
            for (p in ahead) key(p) { readers.Reader(p) }
            for (p in old) key(p) { readers.Reader(p) }
        }
        settle()
        assertEquals(PathRegistry.TRACKED_PATH_BOUND, model.trackedPathCount)
        val composedOnce = old.associateWith { readers.counts[it]!! }

        ahead = List(2000) { "/n/$it" }
        advancePastGrace()
        settle()
        var tracked = model.trackedPathCount
        assertTrue(tracked >= PathRegistry.TRACKED_PATH_BOUND)
        var rounds = 0
        while (tracked < 6096) {
            check(++rounds <= 1) { "tracked $tracked of 6096" }
            advancePastGrace()
            touch()
            settle()
            assertTrue(model.trackedPathCount >= tracked, "no entry was lost")
            tracked = model.trackedPathCount
        }
        assertEquals(6096, tracked)
        assertTrue(model.registryProbeCount < 10, "probes: ${model.registryProbeCount}")
        assertTrue(
            old.all {
                readers.counts[it]!! - composedOnce.getValue(it) <= model.registryProbeCount
            },
            "an old reader composes at most once per probe",
        )
        model["/o/0"] = JsonPrimitive("init")
        settle()
        warm()
        assertEquals(mapOf("/o/0" to 1), recomposed { model["/o/0"] = JsonPrimitive("a") })
    }

    /**
     * Plan review 2, item 1: two compositions on one recomposer, each with more live readers than
     * half the bound, do not reap each other's entries.
     */
    @Test
    fun twoCompositionsOfLiveReadersDoNotReapEachOthersEntries() = withReaders {
        val first = List(5000) { "/c1/$it" }
        val second = List(5000) { "/c2/$it" }
        compose { for (p in first) key(p) { readers.Reader(p) } }
        settle()
        compose { for (p in second) key(p) { readers.Reader(p) } }
        settle()
        assertEquals(PathRegistry.TRACKED_PATH_BOUND, model.trackedPathCount, "C2 is refused")

        var tracked = model.trackedPathCount
        var rounds = 0
        while (tracked < 10_000) {
            check(++rounds <= 2) { "tracked $tracked of 10000" }
            advancePastGrace()
            touch()
            settle()
            assertTrue(model.trackedPathCount >= tracked, "no composition reaps the other's")
            tracked = model.trackedPathCount
        }
        assertTrue(model.registryProbeCount < 10, "probes: ${model.registryProbeCount}")
        model["/c2/0"] = JsonPrimitive("init")
        settle()
        warm()
        assertEquals(mapOf("/c2/0" to 1), recomposed { model["/c2/0"] = JsonPrimitive("a") })
    }

    /**
     * #405, PR review 1: an explicit snapshot that wrote a steady path before a probe still
     * recomposes its reader when it applies after the probe.
     */
    @Test
    fun aProbeDoesNotHideAnExplicitSnapshotWrite() = withReaders {
        var window by mutableStateOf(listOf("/a"))
        compose { for (p in window) key(p) { readers.Reader(p) } }
        model["/a"] = JsonPrimitive("old")
        settle()
        warm()
        assertEquals(JsonPrimitive("old"), readers.seen["/a"])
        val t = Snapshot.takeMutableSnapshot()
        t.enter { model["/a"] = JsonPrimitive("new") }
        val probesBefore = model.registryProbeCount
        window = listOf("/a") + List(2047) { "/f/$it" }
        settle()
        assertTrue(model.registryProbeCount > probesBefore, "a probe ran")
        t.apply().check()
        t.dispose()
        settle()
        assertEquals(JsonPrimitive("new"), model["/a"])
        assertEquals(JsonPrimitive("new"), readers.seen["/a"], "the steady reader shows the write")
    }

    companion object {
        private const val SURFACE_ID = "iso"
        private const val CATALOG_ID = "urn:test:isolation:1.0.0"
    }

    // --- #477: typed bindings and the read-only state ---

    private fun literal(id: String, component: String, value: JsonElement) = buildJsonObject {
        put("id", id)
        put("component", component)
        put("value", value)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> Hosted.binding(id: String) = renderer.bound.getValue(id) as ValueBinding<T>

    @Test
    fun aValueThatIsNotAPathIsReadOnlyAndShown() =
        hosted(
            surface(
                data("name" to JsonPrimitive("Grace")),
                column("text", "flag", "@call", "none"),
                literal("text", "IsoBound", JsonPrimitive("Ada")),
                literal("flag", "IsoFlag", JsonPrimitive(true)),
                literal(
                    "@call",
                    "IsoBound",
                    buildJsonObject {
                        put("@call", "nope")
                        putJsonObject("args") {}
                    },
                ),
                buildJsonObject {
                    put("id", "none")
                    put("component", "IsoBound")
                },
            )
        ) {
            val before = state.dataModel.root
            assertEquals("Ada" to null, binding<String>("text").let { it.value to it.update })
            assertEquals(true to null, binding<Boolean>("flag").let { it.value to it.update })
            assertEquals(null, binding<String>("@call").update)
            assertEquals("" to null, binding<String>("none").let { it.value to it.update })

            assertSame(before, state.dataModel.root)

            // The same node switched to a path binding becomes writable, and read-only again when
            // switched back.
            state.apply(
                UpdateComponents(SURFACE_ID, listOf(leaf("text", "IsoBound", "value" to "/name")))
            )
            settle()
            assertEquals("Grace", binding<String>("text").value)
            binding<String>("text").update!!("Hopper")
            settle()
            assertEquals(JsonPrimitive("Hopper"), state.dataModel["/name"])
            state.apply(
                UpdateComponents(
                    SURFACE_ID,
                    listOf(literal("text", "IsoBound", JsonPrimitive("Ada"))),
                )
            )
            settle()
            assertEquals("Ada" to null, binding<String>("text").let { it.value to it.update })

            // A path that is not a string is no binding, as resolveValue reads it.
            state.apply(
                UpdateComponents(
                    SURFACE_ID,
                    listOf(literal("text", "IsoBound", buildJsonObject { put("@path", 5) })),
                )
            )
            settle()
            assertEquals(null, binding<String>("text").update)
        }

    @Test
    fun aBooleanBoundToAPathWritesAJsonBooleanAndFollowsTheAgent() =
        hosted(
            surface(
                data("on" to JsonPrimitive(false)),
                column("flag"),
                leaf("flag", "IsoFlag", "value" to "/on"),
            )
        ) {
            assertEquals(false, binding<Boolean>("flag").value)
            binding<Boolean>("flag").update!!(true)
            settle()
            val stored = state.dataModel["/on"] as JsonPrimitive
            assertEquals(JsonPrimitive(true), stored)
            assertEquals(false, stored.isString)
            assertEquals(true, binding<Boolean>("flag").value)

            write("/on", JsonPrimitive(false))
            assertEquals(false, binding<Boolean>("flag").value)
            write("/on", JsonPrimitive("true"))
            assertEquals(true, binding<Boolean>("flag").value, "the string \"true\" reads true")
            write("/on", JsonPrimitive("hello"))
            assertEquals(false, binding<Boolean>("flag").value)
        }

    @Test
    fun aNumberBoundToAPathWritesAJsonNumberAndFollowsTheAgent() =
        hosted(
            surface(
                data("n" to JsonPrimitive(3)),
                column("num"),
                leaf("num", "IsoNumber", "value" to "/n"),
            )
        ) {
            assertEquals(3.0, binding<Double?>("num").value)
            binding<Double?>("num").update!!(4.5)
            settle()
            val stored = state.dataModel["/n"] as JsonPrimitive
            assertEquals(false, stored.isString)
            assertEquals(4.5, stored.content.toDouble())
            assertEquals(4.5, binding<Double?>("num").value)

            write("/n", JsonPrimitive(7))
            assertEquals(7.0, binding<Double?>("num").value)
            write("/n", JsonPrimitive("abc"))
            assertEquals(null, binding<Double?>("num").value)

            binding<Double?>("num").update!!(Double.NaN)
            settle()
            assertEquals(null, state.dataModel["/n"], "a non-finite number is never stored")
            // The path is now absent, so this write changes nothing in the store; the value shown
            // is still what reads back.
            binding<Double?>("num").update!!(Double.NaN)
            settle()
            assertEquals(null, binding<Double?>("num").value)
        }

    @Test
    fun aRowBindsItsOwnItem() =
        hosted(
            surface(
                data(
                    "rows" to
                        buildJsonArray {
                            add(buildJsonObject { put("name", "a") })
                            add(buildJsonObject { put("name", "b") })
                        }
                ),
                buildJsonObject {
                    put("id", "root")
                    put("component", "IsoColumn")
                    putJsonObject("children") {
                        put("componentId", "row")
                        put("path", "/rows")
                    }
                },
                leaf("row", "IsoBound", "value" to "name"),
            )
        ) {
            assertEquals(setOf("row@/rows/0", "row@/rows/1"), renderer.bound.keys)
            binding<String>("row@/rows/1").update!!("x")
            settle()
            assertEquals(JsonPrimitive("x"), state.dataModel["/rows/1/name"])
            assertEquals(JsonPrimitive("a"), state.dataModel["/rows/0/name"])
            write("/rows/0/name", JsonPrimitive("agent"))
            assertEquals("agent", binding<String>("row@/rows/0").value)
            assertEquals("x", binding<String>("row@/rows/1").value)
        }

    /** Runs [block] and returns the diagnostics reported while it ran. */
    private fun diagnosticsOf(block: () -> Unit): List<String> {
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { synchronized(diagnostics) { diagnostics += it } }
        try {
            block()
        } finally {
            SduiDiagnostics.handler = original
        }
        return synchronized(diagnostics) { diagnostics.toList() }
    }

    /**
     * #550: a two-way field bound to the whole data model or to `@index` keeps the user's text and
     * stores nothing.
     */
    @Test
    fun aTwoWayUpdateOnTheRootOrIndexStoresNothing() {
        val paths = listOf("", "/", "@index", "/@index")
        val ids = paths.indices.flatMap { listOf("bound$it", "field$it") }
        val reported = diagnosticsOf {
            hosted(
                surface(
                    data("name" to JsonPrimitive("Ada")),
                    column(*ids.toTypedArray()),
                    *paths
                        .flatMapIndexed { i, path ->
                            listOf(
                                leaf("bound$i", "IsoBound", "value" to path),
                                leaf("field$i", "IsoBound", "value" to path),
                            )
                        }
                        .toTypedArray(),
                )
            ) {
                val before = state.dataModel.root
                for (i in paths.indices) {
                    binding<String>("bound$i").update!!("typed")
                    binding<String>("field$i").update!!("typed")
                    settle()
                    assertSame(before, state.dataModel.root, "path='${paths[i]}'")
                    assertEquals("typed", binding<String>("bound$i").value, "path='${paths[i]}'")
                    assertEquals(
                        "typed",
                        binding<String>("field$i").value,
                        "path='${paths[i]}'",
                    )
                }
            }
        }
        assertEquals(emptyList(), reported.filter { "write refused" in it })
    }

    /**
     * #550: inside a template row the same paths name the row's whole item or its index, and store
     * nothing.
     */
    @Test
    fun aTwoWayUpdateOnARowsItemOrIndexStoresNothing() {
        val paths = listOf("", "/", "@index")
        hosted(
            surface(
                data("rows" to names("a", "b")),
                buildJsonObject {
                    put("id", "root")
                    put("component", "IsoColumn")
                    putJsonObject("children") {
                        put("componentId", "row")
                        put("path", "/rows")
                    }
                },
                column(*paths.indices.map { "cell$it" }.toTypedArray()).let {
                    JsonObject(it + ("id" to JsonPrimitive("row")))
                },
                *paths
                    .mapIndexed { i, path -> leaf("cell$i", "IsoBound", "value" to path) }
                    .toTypedArray(),
            )
        ) {
            val before = state.dataModel.root
            for (i in paths.indices) {
                binding<String>("cell$i@/rows/0").update!!("typed")
                settle()
                assertSame(before, state.dataModel.root, "path='${paths[i]}'")
                assertEquals("typed", binding<String>("cell$i@/rows/0").value, "path='${paths[i]}'")
            }
        }
    }

    /** #550: the guard leaves a normal path alone; the row half is [aRowBindsItsOwnItem]. */
    @Test
    fun aTwoWayUpdateOnANormalPathStillWrites() =
        hosted(
            surface(
                data(),
                column("bound", "field"),
                leaf("bound", "IsoBound", "value" to "/form/name"),
                leaf("field", "IsoBound", "value" to "/form/nick"),
            )
        ) {
            binding<String>("bound").update!!("Ada")
            binding<String>("field").update!!("A")
            settle()
            assertEquals(JsonPrimitive("Ada"), state.dataModel["/form/name"])
            assertEquals(JsonPrimitive("A"), state.dataModel["/form/nick"])
        }

    /**
     * #705, C4: on a throttled host a window's agent writes recompose a reader once, when they are
     * published, and only the readers of the paths written; a field's own write shows at once.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aThrottledHostPublishesAWindowsWritesOnceAndOnlyToTheirReaders() {
        val scheduler = TestCoroutineScheduler()
        val scope = CoroutineScope(StandardTestDispatcher(scheduler) + Job())
        val host =
            SurfaceHost(
                coroutineScope = scope,
                limits = SurfaceHostLimits(maxRepaintsPerSecond = 10),
            )
        try {
            hosted(
                surface(
                    data("a" to JsonPrimitive("a0"), "b" to JsonPrimitive("b0")),
                    column("a", "b", "bound", "name"),
                    leaf("a", "IsoText", "text" to "/a"),
                    leaf("b", "IsoText", "text" to "/b"),
                    leaf("bound", "IsoBound", "value" to "/form/name"),
                    leaf("name", "IsoText", "text" to "/form/name"),
                ),
                host,
            ) {
                val before = renderer.counts.toMap()
                repeat(5) { n ->
                    host.apply(UpdateDataModel(SURFACE_ID, "/a", JsonPrimitive("a${n + 1}")))
                }
                settle()
                assertEquals(
                    before["a"],
                    renderer.counts["a"],
                    "nothing is published in the window",
                )
                assertEquals("a0", renderer.composed["a"])

                scheduler.advanceTimeBy(100)
                scheduler.runCurrent()
                settle()
                assertEquals(before.getValue("a") + 1, renderer.counts["a"], "one recomposition")
                assertEquals("a5", renderer.composed["a"])
                assertEquals(before["b"], renderer.counts["b"], "the /b reader is left alone")

                // The window the tick kept open: a field's own write is at once.
                host.apply(UpdateDataModel(SURFACE_ID, "/a", JsonPrimitive("a6")))
                binding<String>("bound").update!!("Ada")
                settle()
                assertEquals("Ada", renderer.composed["name"])
            }
        } finally {
            scope.cancel()
        }
    }

    private fun throttledHost(scope: CoroutineScope) =
        SurfaceHost(coroutineScope = scope, limits = SurfaceHostLimits(maxRepaintsPerSecond = 10))

    /**
     * #705, C4: an explicit snapshot that wrote and applied `/b` inside a staging span is reverted
     * by the publication (it built on the older root), and the `/b` reader must show what the model
     * holds.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aPublicationThatRevertsASnapshotWriteLeavesNoReaderStale() {
        val scheduler = TestCoroutineScheduler()
        val scope = CoroutineScope(StandardTestDispatcher(scheduler) + Job())
        val host = throttledHost(scope)
        try {
            hosted(
                surface(
                    data("a" to JsonPrimitive("a0"), "b" to JsonPrimitive("b0")),
                    column("a", "b"),
                    leaf("a", "IsoText", "text" to "/a"),
                    leaf("b", "IsoText", "text" to "/b"),
                ),
                host,
            ) {
                host.apply(UpdateDataModel(SURFACE_ID, "/a", JsonPrimitive("a1")))
                Snapshot.withMutableSnapshot { state.dataModel["/b"] = JsonPrimitive("snap") }
                settle()
                scheduler.advanceTimeBy(100)
                scheduler.runCurrent()
                settle()
                val held = (state.dataModel["/b"] as JsonPrimitive).content
                assertEquals(held, renderer.composed["b"], "the reader shows the model's value")
            }
        } finally {
            scope.cancel()
        }
    }

    /** #705: a window that staged 64 distinct paths invalidates only them; a 65th, every reader. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun manyStagedPathsInvalidateEveryReaderAndNotBefore() {
        val scheduler = TestCoroutineScheduler()
        val scope = CoroutineScope(StandardTestDispatcher(scheduler) + Job())
        val host = throttledHost(scope)
        try {
            hosted(
                surface(
                    data("b" to JsonPrimitive("b0")),
                    column("b"),
                    leaf("b", "IsoText", "text" to "/b"),
                ),
                host,
            ) {
                val before = renderer.counts.getValue("b")
                repeat(DataModel.MAX_STAGED_KEYS) { n ->
                    host.apply(UpdateDataModel(SURFACE_ID, "/k$n", JsonPrimitive(n)))
                }
                scheduler.advanceTimeBy(100)
                scheduler.runCurrent()
                settle()
                assertEquals(before, renderer.counts["b"], "64 paths leave the /b reader alone")
                repeat(DataModel.MAX_STAGED_KEYS + 1) { n ->
                    host.apply(UpdateDataModel(SURFACE_ID, "/j$n", JsonPrimitive(n)))
                }
                scheduler.advanceTimeBy(100)
                scheduler.runCurrent()
                settle()
                assertEquals(before + 1, renderer.counts["b"], "a 65th path invalidates it")
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aStringListBoundToAPathWritesAnArrayAndFollowsTheAgent() =
        hosted(
            surface(
                data("tags" to buildJsonArray {}),
                column("list"),
                leaf("list", "IsoList", "value" to "/tags"),
            )
        ) {
            binding<List<String>>("list").update!!(listOf("a", "b"))
            settle()
            assertEquals(
                buildJsonArray {
                    add(JsonPrimitive("a"))
                    add(JsonPrimitive("b"))
                },
                state.dataModel["/tags"],
            )
            write("/tags", buildJsonArray { add(JsonPrimitive("c")) })
            assertEquals(listOf("c"), binding<List<String>>("list").value)
        }

    @Test
    fun aStringListCodecReadsAndWritesAnArrayOfStrings() {
        val codec = TwoWayCodec.StringList
        assertEquals(
            buildJsonArray {
                add(JsonPrimitive("a"))
                add(JsonPrimitive("b"))
            },
            codec.encode(listOf("a", "b")),
        )
        assertEquals(
            listOf("a"),
            codec.decode(
                buildJsonArray {
                    add(JsonPrimitive("a"))
                    add(JsonPrimitive(1))
                }
            ),
        )
        assertEquals(listOf("one"), codec.decode(JsonPrimitive("one")))
        assertEquals(emptyList(), codec.decode(null))
    }
}

/**
 * An answer too large for the surface's cache (more than 64 KiB encoded, under the 64,000
 * characters a surface shows): the binding that read it is called again once given back.
 */
private val UNCACHED = "\u00e9".repeat(40_000)
