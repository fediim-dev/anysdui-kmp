package dev.fediim.anysdui.runtime

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Applier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measured
import androidx.compose.ui.layout.VerticalAlignmentLine
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.MotionComponentSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEnterExit
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The leases and registrations of enter and exit for children (RFC-0006 MD-7) under a render
 * budget too small for the list, and when the list leaves the composition. Headless: no layout, so
 * a copy that is granted a place (it composes a Box) cannot be used; a refused placement composes
 * nothing.
 */
class ChildMotionLeaseTest {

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

    /** A column scope the list reads as its container's own; nothing measures with it. */
    private val columnScope =
        object : ColumnScope {
            override fun Modifier.align(alignment: Alignment.Horizontal): Modifier = this

            override fun Modifier.weight(weight: Float, fill: Boolean): Modifier = this

            override fun Modifier.alignBy(alignmentLine: VerticalAlignmentLine): Modifier = this

            override fun Modifier.alignBy(alignmentLineBlock: (Measured) -> Int): Modifier = this
        }

    /** `Col` lists its `children` as its own column; `Btn` draws nothing. */
    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = MOTION_CATALOG
            override val supportedComponentNames: Set<String> = setOf("Col", "Btn")

            override fun canRender(componentName: String): Boolean = true

            @Composable
            override fun Render(node: ComponentNode, scope: RenderScope) {
                if (node.component == "Col") {
                    CompositionLocalProvider(
                        LocalColumnScope provides columnScope,
                        LocalRowScope provides null,
                    ) {
                        scope.RenderChildren(node, "children")
                    }
                }
            }
        }

    private val fade =
        MotionEnterExit(listOf(MotionPreset.Fade), MotionTransition(duration = "d300"))

    private val theme =
        ThemeSpec(
            motion =
                ThemeMotion(
                    durations = mapOf("d300" to MotionDurationToken(millis = 300)),
                    components = mapOf("Btn" to MotionComponentSpec(enter = fade, exit = fade)),
                )
        )

    private fun col(id: String, vararg children: String) =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive(id),
                "component" to JsonPrimitive("Col"),
                "children" to JsonArray(children.map { JsonPrimitive(it) }),
            )
        )

    private fun surface(vararg nodes: JsonObject): SurfaceState {
        val state = SurfaceState(MOTION_SURFACE, MOTION_CATALOG)
        state.apply(CreateSurface(MOTION_SURFACE, MOTION_CATALOG, components = nodes.toList()))
        state.updateTheme(theme)
        return state
    }

    private fun SurfaceState.update(vararg nodes: JsonObject) =
        apply(UpdateComponents(MOTION_SURFACE, nodes.toList()))

    /** Composes [state] under a render budget of [budgetLimit] placements. */
    private fun hosted(
        state: SurfaceState,
        budgetLimit: Int,
        block: suspend MotionFrames.(dispose: () -> Unit) -> Unit,
    ) = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(UnitApplier(), recomposer)
        val scope =
            RenderScope(
                state,
                renderer,
                errorComponent = { _, _ -> },
                budget = RenderBudget(budgetLimit),
            )
        composition.setContent {
            val root = state.components.getValue("root")
            RenderRoot(scope, root)
        }
        var disposed = false
        try {
            MotionFrames(state, composition, clock, TestDurationScale(1f)).apply {
                settle()
                block {
                    disposed = true
                    composition.dispose()
                }
            }
        } finally {
            if (!disposed) composition.dispose()
            recomposer.close()
            runner.cancel()
        }
    }

    @Test
    fun anEnterTheRenderBudgetRefusedStillGivesItsSlotBack() {
        val state = surface(col("root", "a", "b"), btn("a"), btn("b"), btn("c"), btn("d"))
        // The root, a and b fill a budget of three: c and d are refused.
        hosted(state, budgetLimit = 3) {
            state.update(col("root", "a", "b", "c", "d"))
            begin()
            assertTrue(state.childMotionSlots.running > 0, "the enters of c and d hold slots")
            frame(400)
            frame(800)
            assertEquals(0, state.childMotionSlots.running, "and give them back when they end")
        }
    }

    @Test
    fun aLeavingCopyAfterARefusedPlacementIsGivenBack() {
        // A budget of three takes root, y and a. Then w (with its child v) comes before y: root, w
        // and v fill the budget, y is refused, and the copy of a, which comes after y, is never
        // composed.
        val state =
            surface(
                col("root", "y", "a"),
                btn("y"),
                btn("a"),
                col("w", "v"),
                btn("v"),
            )
        hosted(state, budgetLimit = 3) {
            state.update(col("root", "w", "y"))
            begin()
            assertTrue(state.leavingById.isEmpty(), "the copy of a is not registered")
            assertEquals(0, state.childMotionSlots.running, "and holds no slot")
            frame(400)
            assertEquals(0, state.childMotionSlots.running)
        }
    }

    @Test
    fun disposingTheListGivesEverySlotAndRegistrationBack() {
        val state = surface(col("root", "a", "b"), btn("a"), btn("b"), btn("c"))
        hosted(state, budgetLimit = 10) { dispose ->
            state.update(col("root", "a", "b", "c"))
            begin()
            assertTrue(state.childMotionSlots.running > 0, "mid-run")
            dispose()
            assertEquals(0, state.childMotionSlots.running)
            assertTrue(state.leavingById.isEmpty())
        }
    }

    @Test
    fun anIdPlacedElsewhereIsNotUndercountedAfterARefusedPlacement() {
        // A budget of five takes root, colB, B's p, colA and A's first p: A's second p is refused,
        // so it holds no live reference, and removing A's ps must still see B's.
        val state =
            surface(
                col("root", "colB", "colA"),
                col("colB", "p"),
                col("colA", "p", "p"),
                btn("p"),
            )
        hosted(state, budgetLimit = 5) {
            state.update(col("colA"))
            begin()
            assertTrue(state.leavingById.isEmpty(), "p is live in B: A keeps no copy of it")
            assertEquals(0, state.childMotionSlots.running)
        }
    }
}
