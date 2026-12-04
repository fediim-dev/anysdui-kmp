package dev.fediim.anysdui.runtime

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Applier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * #1075: the renderer applies at most 64 modifier ops along one path from the root. Before, every
 * component was given its whole list (at most 32 since #1072), and ten nested components with 32
 * `alpha` ops each overflowed the stack while the frame was drawn; STRICT accepts 50 nested.
 */
class PathModifierBudgetTest {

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
     * `Box` builds one chain from its `modifier` ops; `Twin` builds two chains from the same list,
     * as a renderer with two styled parts does. Both record every chain they are given, per id, and
     * render the `content` slot.
     */
    private class ChainRenderer : CatalogRenderer {
        override val catalogId = CATALOG
        override val supportedComponentNames = setOf("Box", "Twin", "Card", "Pair")
        val chains = mutableMapOf<String, MutableList<List<Modifier>>>()

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            val ops = decodeModifierOps(node, "modifier").getOrThrow()
            val built = chains.getOrPut(node.id) { mutableListOf() }
            when (node.component) {
                // A group of its own, as every component of a generated renderer has: a `Box` that
                // becomes a `Card`
                // has its `modifier` call replaced, not composed again.
                "Card" -> built += elements(scope.modifier(node, ops))
                // A first chain that is built only with `lead`, and a second one from the list at
                // `second`.
                "Pair" -> {
                    if (scope.boolean(node, "lead") == true)
                        built += elements(scope.modifier(node, ops))
                    built +=
                        elements(
                            scope.modifier(node, decodeModifierOps(node, "second").getOrThrow())
                        )
                }
                else -> {
                    built += elements(scope.modifier(node, ops))
                    if (node.component == "Twin") built += elements(scope.modifier(node, ops))
                }
            }
            scope.RenderChildren(node, "content")
        }
    }

    /**
     * A chain of [count] of the one op the tests use; as a list, so that a failure names the two
     * lengths.
     */
    private fun paddings(count: Int): List<Modifier> = List(count) { Modifier.padding(1.dp) }

    private fun component(
        id: String,
        ops: Int,
        content: String? = null,
        component: String = "Box",
        extra: String = "",
    ): JsonObject {
        val list = List(ops) { """{"type":"padding","all":1}""" }.joinToString(",")
        val slot =
            content
                ?.let {
                    if (it.startsWith("{") || it.startsWith("[")) ""","content":$it"""
                    else ""","content":"$it""""
                }
                .orEmpty()
        return Json.parseToJsonElement(
            """{"id":"$id","component":"$component","modifier":[$list]$slot$extra}"""
        ) as JsonObject
    }

    private class Rendered(val renderer: ChainRenderer, val reported: List<String>) {
        /** The chains [id] was given, in the order it built them. */
        fun chains(id: String): List<List<Modifier>> = renderer.chains[id].orEmpty()
    }

    /**
     * Creates the surface through [SurfaceHost] and composes it from its root as `SduiSurface`
     * does; [block] runs while it is composed, and `settle` applies what [block] wrote and
     * recomposes. No coroutine is waited for (the recomposer runs unconfined on a frame clock the
     * test drives), so it runs on JVM, JS and WasmJs.
     */
    private fun rendered(
        vararg components: JsonObject,
        dataModel: String? = null,
        block: (host: SurfaceHost, renderer: ChainRenderer, settle: () -> Unit) -> Unit =
            { _, _, _ ->
            },
    ): Rendered {
        val host = SurfaceHost()
        host.apply(
            CreateSurface(
                "s1",
                CATALOG,
                components = components.toList(),
                dataModel = dataModel?.let { Json.parseToJsonElement(it) as JsonObject },
            )
        )
        val state =
            assertNotNull(host.getSurface("s1"), "surface must be created: ${host.emittedErrors}")
        val renderer = ChainRenderer()
        val reported = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { reported += it }
        val clock = BroadcastFrameClock()
        val running = CoroutineScope(Dispatchers.Unconfined + clock)
        val recomposer = Recomposer(running.coroutineContext)
        running.launch { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(applier = UnitApplier(), parent = recomposer)
        try {
            val scope =
                RenderScope(
                    state,
                    renderer,
                    errorComponent = { node, error -> error("placeholder for ${node.id}: $error") },
                )
            composition.setContent { RenderRoot(scope, state.components.getValue("root")) }
            var frame = 0L
            block(host, renderer) {
                Snapshot.sendApplyNotifications()
                var frames = 0
                while (recomposer.hasPendingWork) {
                    clock.sendFrame(++frame)
                    check(++frames < 100) { "recomposition did not settle" }
                }
            }
        } finally {
            composition.dispose()
            recomposer.cancel()
            running.cancel()
            SduiDiagnostics.handler = original
        }
        return Rendered(renderer, reported.filter { "modifier ops" in it })
    }

    @Test
    fun fiveNestedComponentsOfTwentyOpsAreGivenSixtyFourInAll() {
        val drawn =
            rendered(
                component("root", 20, "a"),
                component("a", 20, "b"),
                component("b", 20, "c"),
                component("c", 20, "d"),
                component("d", 20),
            )
        assertEquals(
            listOf(20, 20, 20, 4, 0).map { listOf(paddings(it)) },
            listOf("root", "a", "b", "c", "d").map(drawn::chains),
        )
    }

    @Test
    fun theBudgetIsOfOnePathAndNotOfTheSurface() {
        val drawn =
            rendered(
                component("root", 32, """["a","b"]"""),
                component("a", 32, "deep"),
                component("b", 32),
                component("deep", 5),
            )
        assertEquals(listOf(paddings(32)), drawn.chains("root"))
        assertEquals(listOf(paddings(32)), drawn.chains("a"))
        assertEquals(
            listOf(paddings(32)),
            drawn.chains("b"),
            "a sibling's ops are not on this path",
        )
        assertEquals(listOf(paddings(0)), drawn.chains("deep"))
    }

    @Test
    fun exactlyTheBudgetReportsNothingAndOneOpMoreReportsOnce() {
        assertEquals(emptyList(), rendered(component("root", 32, "a"), component("a", 32)).reported)
        val over =
            rendered(
                component("root", 32, "a"),
                component("a", 32, """["b","c"]"""),
                component("b", 1),
                component("c", 1),
            ) { host, _, settle ->
                // A second composition of a component that is past the budget: still one line.
                host.apply(UpdateComponents("s1", listOf(component("b", 2))))
                settle()
            }
        assertEquals(
            listOf(
                "AnySDUI: a component is past 64 modifier ops along one path from the root; the renderer applies the ops up to that total"
            ),
            over.reported,
        )
        assertEquals(
            listOf(paddings(0), paddings(0)),
            over.chains("b"),
            "the component is rendered, with no op, both times",
        )
    }

    @Test
    fun aComponentThatBuildsTwoChainsIsCountedForBoth() {
        val drawn =
            rendered(
                component("root", 10, "a", component = "Twin"),
                component("a", 32, "b"),
                component("b", 32),
            )
        assertEquals(listOf(paddings(10), paddings(10)), drawn.chains("root"))
        assertEquals(listOf(paddings(32)), drawn.chains("a"))
        assertEquals(listOf(paddings(12)), drawn.chains("b"))
    }

    @Test
    fun theSecondChainOfAComponentIsGivenWhatTheFirstLeft() {
        val drawn = rendered(component("root", 16, "a"), component("a", 32, component = "Twin"))
        assertEquals(listOf(paddings(32), paddings(16)), drawn.chains("a"))
    }

    @Test
    fun aChainThatLeavesTheCompositionGivesItsOpsBack() {
        rendered(
            component("root", 10, "a", component = "Twin"),
            component("a", 32, "b"),
            component("b", 32),
        ) { host, renderer, settle ->
            assertEquals(paddings(12), renderer.chains.getValue("b").last())
            // As a `Box` the root builds one chain; its second one leaves the composition.
            host.apply(UpdateComponents("s1", listOf(component("root", 10, "a"))))
            settle()
            assertEquals(paddings(22), renderer.chains.getValue("b").last())
        }
    }

    // ---- #1083: ops that are given back reach a call the budget cut, without waiting for its next
    // composition ----

    private fun paddingOps(count: Int): String =
        List(count) { """{"type":"padding","all":1}""" }.joinToString(",", "[", "]")

    /**
     * The same id with another component: the new renderer group is composed before the old one
     * gives its ops back.
     */
    @Test
    fun aComponentThatBecomesAnotherComponentIsGivenTheRoomItsOldRendererHeld() {
        rendered(component("root", 20, "a"), component("a", 32, "b"), component("b", 32)) {
            host,
            renderer,
            settle ->
            assertEquals(
                listOf(32, 12).map(::paddings),
                listOf("a", "b").map { renderer.chains.getValue(it).last() },
            )
            host.apply(UpdateComponents("s1", listOf(component("a", 32, "b", component = "Card"))))
            settle()
            assertEquals(
                paddings(32),
                renderer.chains.getValue("a").last(),
                "the Card has the room the Box held",
            )
            assertEquals(
                paddings(12),
                renderer.chains.getValue("b").last(),
                "64 along the path, never more",
            )
            assertEquals(
                3,
                renderer.chains.getValue("a").size,
                "composed as a Box, as a cut Card, and once more with the room",
            )
        }
    }

    @Test
    fun theSecondChainIsGivenTheRoomOfAFirstChainThatLeaves() {
        val second = ""","second":${paddingOps(20)}"""
        rendered(
            component("root", 32, "a"),
            component("a", 20, component = "Pair", extra = """$second,"lead":true"""),
        ) { host, renderer, settle ->
            assertEquals(listOf(paddings(20), paddings(12)), renderer.chains.getValue("a"))
            host.apply(
                UpdateComponents(
                    "s1",
                    listOf(
                        component("a", 20, component = "Pair", extra = """$second,"lead":false""")
                    ),
                )
            )
            settle()
            assertEquals(paddings(20), renderer.chains.getValue("a").last())
        }
    }

    @Test
    fun aChainThatWasCutIsGivenTheRoomOfALaterChainThatGetsShorter() {
        fun pair(first: Int, second: Int) =
            component(
                "a",
                first,
                "b",
                component = "Pair",
                extra = ""","second":${paddingOps(second)},"lead":true""",
            )
        rendered(component("root", 30, "a"), pair(4, 30), component("b", 8)) {
            host,
            renderer,
            settle ->
            assertEquals(listOf(paddings(4), paddings(30)), renderer.chains.getValue("a"))
            assertEquals(paddings(0), renderer.chains.getValue("b").last())
            // The first chain grows where the second holds the room: it is cut.
            host.apply(UpdateComponents("s1", listOf(pair(32, 30))))
            settle()
            assertEquals(
                listOf(paddings(4), paddings(30)),
                renderer.chains.getValue("a").takeLast(2),
            )
            // The second chain gets shorter: the first has its 32, and the component below what is
            // left of 64.
            host.apply(UpdateComponents("s1", listOf(pair(32, 1))))
            settle()
            assertEquals(
                listOf(paddings(32), paddings(1)),
                renderer.chains.getValue("a").takeLast(2),
            )
            assertEquals(paddings(1), renderer.chains.getValue("b").last())
        }
    }

    @Test
    fun everyRowOfATemplateHasThePathOfItsOwn() {
        val drawn =
            rendered(
                component("root", 8, """{"componentId":"row","path":"/items"}"""),
                component("row", 32, "cell"),
                component("cell", 32),
                dataModel = """{"items":[1,2,3]}""",
            )
        assertEquals(List(3) { paddings(32) }, drawn.chains("row"))
        assertEquals(List(3) { paddings(24) }, drawn.chains("cell"))
    }

    @Test
    fun aParentsShorterListGivesTheOpsBackToTheComponentsBelow() {
        rendered(component("root", 32, "a"), component("a", 32, "b"), component("b", 32)) {
            host,
            renderer,
            settle ->
            assertEquals(paddings(0), renderer.chains.getValue("b").last())
            host.apply(UpdateComponents("s1", listOf(component("root", 2, "a"))))
            settle()
            assertEquals(paddings(2), renderer.chains.getValue("root").last())
            assertEquals(paddings(32), renderer.chains.getValue("a").last())
            assertEquals(paddings(30), renderer.chains.getValue("b").last())
        }
    }

    @Test
    fun aRecompositionThatChangesNoListCountsNothingTwice() {
        rendered(
            component("root", 20, "a"),
            component("a", 20, "b"),
            component("b", 20, "c"),
            component("c", 20),
        ) { host, renderer, settle ->
            val composedOnce = renderer.chains.getValue("root").size
            // The root, and the component the budget cuts: composed again, it is given the same
            // four.
            host.apply(
                UpdateComponents(
                    "s1",
                    listOf(
                        component("root", 20, "a", extra = ""","label":"again""""),
                        component("c", 20, extra = ""","label":"again""""),
                    ),
                )
            )
            settle()
            assertEquals(
                composedOnce + 1,
                renderer.chains.getValue("root").size,
                "the root is composed again",
            )
            assertEquals(
                2,
                renderer.chains.getValue("c").size,
                "the component at the edge is composed again",
            )
            assertEquals(
                listOf(20, 20, 20, 4).map(::paddings),
                listOf("root", "a", "b", "c").map { renderer.chains.getValue(it).last() },
            )
        }
    }

    private companion object {
        const val CATALOG = "urn:anysdui:test:path-budget"
    }
}

private fun elements(chain: Modifier): List<Modifier> =
    chain.foldIn(emptyList()) { elements, element -> elements + element }
