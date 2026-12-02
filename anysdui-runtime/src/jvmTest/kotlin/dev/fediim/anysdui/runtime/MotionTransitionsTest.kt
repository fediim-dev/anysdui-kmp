package dev.fediim.anysdui.runtime

import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.EffectiveComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.ModifierOrder
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionSpringToken
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The op chain across a change of the active states (RFC-0006 MD-3, MD-7), read off the ops
 * `transitionOps` returns on each frame of a headless composition. Time 0 of a test is the first
 * frame of the run (`begin`).
 */
class MotionTransitionsTest {

    /** What each `Btn` got: its last ops and states, and every ops list in order. */
    private class Seen {
        val ops = mutableMapOf<String, List<ModifierOp>>()
        val states = mutableMapOf<String, Set<SduiState>>()
        val history = mutableMapOf<String, MutableList<List<ModifierOp>>>()
    }

    /** A probe that asks for the chain as a generated renderer's `modifier` call does. */
    private fun probe(seen: Seen) =
        MotionProbe(emptyMap()) { node, scope -> record(seen, node, scope) }

    @Composable
    private fun record(seen: Seen, node: ComponentNode, scope: RenderScope) {
        val states = scope.currentActiveStates(node)
        val given =
            decodeModifierOps(
                    scope.resolveEffectiveNode(node, scope.evaluateModelStates(node))["modifier"]
                )
                .getOrThrow()
        val base = if (node is EffectiveComponentNode) node.rawNode else node
        val ops = scope.transitionOps(base, states, given)
        seen.states[node.id] = states
        seen.ops[node.id] = ops
        seen.history.getOrPut(node.id) { mutableListOf() }.add(ops)
    }

    private val linear100 =
        ThemeMotion(
            durations = mapOf("d100" to MotionDurationToken(millis = 100)),
            defaultTransition = MotionTransition(duration = "d100", easing = "linear"),
        )

    private fun style(vararg ops: JsonObject) = ComponentStyleSpec(modifier = ops.toList())

    private fun padding(all: Int) = jsonOp("padding", "all" to JsonPrimitive(all))

    private fun background(hex: String) = jsonOp("background", "color" to JsonPrimitive(hex))

    private fun theme(
        motion: ThemeMotion? = linear100,
        defaults: ComponentStyleSpec? = null,
        states: Map<String, ComponentStyleSpec>,
    ) =
        ThemeSpec(
            components =
                mapOf("Btn" to ComponentOverrideSpec(defaults = defaults, states = states)),
            motion = motion,
        )

    /** The four sides of the one padding op in [ops], top, bottom, start, end. */
    private fun sides(ops: List<ModifierOp>): List<Float> {
        val padding = ops.filterIsInstance<ModifierOp.Padding>().single()
        padding.all?.let {
            return listOf(it, it, it, it)
        }
        return listOf(padding.top!!, padding.bottom!!, padding.start!!, padding.end!!)
    }

    private fun assertSides(expected: Float, ops: List<ModifierOp>, message: String = "") {
        val actual = sides(ops)
        assertTrue(
            actual.all { abs(it - expected) < 1e-3f },
            "$message expected $expected: $actual",
        )
    }

    private fun alphas(ops: List<ModifierOp>): List<Int> =
        ops.filterIsInstance<ModifierOp.Background>().map {
            (it.color as ColorSpec.Literal).argb ushr 24
        }

    private fun press(state: SurfaceState, id: String): PressInteraction.Press {
        val press = PressInteraction.Press(Offset.Zero)
        state.interactionSourceFor(id).tryEmit(press)
        return press
    }

    private val clickable = "onClick" to JsonPrimitive("x")

    @Test
    fun aModelFlipAndATransientFlipPlayTheSameFrames() {
        val blue = style(background("#FF0000FF"))
        val state =
            motionSurface(
                theme(
                    defaults = style(background("#FFFF0000")),
                    states = mapOf("selected" to blue, "hovered" to blue),
                ),
                listOf(btn("model", "selected" to pathOf("/flag")), btn("hover", clickable)),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            state.dataModel["/flag"] = JsonPrimitive(true)
            state.interactionSourceFor("hover").tryEmit(HoverInteraction.Enter())
            settle()
            begin()
            val model = mutableListOf<List<ModifierOp>>()
            val hover = mutableListOf<List<ModifierOp>>()
            for (ms in listOf(0L, 25L, 50L, 75L, 100L, 125L)) {
                if (ms != 0L) frame(ms)
                model += seen.ops.getValue("model")
                hover += seen.ops.getValue("hover")
            }
            assertEquals(model, hover)
            // The defaults' red stays; the state's blue comes in from alpha 0 and stays.
            assertEquals(listOf(255, 0), alphas(model[0]))
            assertEquals(listOf(255, 128), alphas(model[2]))
            assertEquals(listOf(255, 255), alphas(model.last()))
        }
    }

    @Test
    fun aStateBlocksOwnPaddingAnimatesInAndOutToItsIdentityWithoutGoingBelowZero() {
        val bouncy =
            ThemeMotion(
                springs = mapOf("bounce" to MotionSpringToken(0.5f, 1500f)),
                defaultTransition = MotionTransition(spring = "bounce"),
            )
        val state =
            motionSurface(
                theme(motion = bouncy, states = mapOf("pressed" to style(padding(24)))),
                listOf(btn("b", clickable)),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            val press = press(state, "b")
            settle()
            begin()
            val grown = mutableListOf(sides(seen.ops.getValue("b")))
            for (ms in 8L..800L step 8L) {
                frame(ms)
                grown += sides(seen.ops.getValue("b"))
            }
            assertEquals(listOf(0f, 0f, 0f, 0f), grown.first())
            assertEquals(listOf(24f, 24f, 24f, 24f), grown.last())
            assertEquals(0, state.runningStateAnimations)

            state.interactionSourceFor("b").tryEmit(PressInteraction.Release(press))
            settle()
            begin()
            val shrunk = mutableListOf(sides(seen.ops.getValue("b")))
            for (ms in 8L..800L step 8L) {
                frame(ms)
                val ops = seen.ops.getValue("b")
                if (ops.isEmpty()) break
                shrunk += sides(ops)
            }
            assertEquals(listOf(24f, 24f, 24f, 24f), shrunk.first())
            assertTrue(shrunk.all { side -> side.all { it >= 0f } }, "no side below 0: $shrunk")
            // The spring overshoots the identity, which the domain clamp holds at 0 while it runs.
            assertTrue(shrunk.any { side -> side.all { it == 0f } }, "held at 0: $shrunk")
            // Then the block is dropped.
            assertEquals(emptyList<ModifierOp>(), seen.ops.getValue("b"))
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun aStateLayerFadesInAndFadesOutBeforeItIsDropped() {
        val layer =
            ComponentStyleSpec(
                stateLayer =
                    JsonObject(
                        mapOf(
                            "color" to JsonPrimitive("#FF000000"),
                            "opacity" to JsonPrimitive(0.4),
                        )
                    )
            )
        val state =
            motionSurface(theme(states = mapOf("hovered" to layer)), listOf(btn("b", clickable)))
        val seen = Seen()
        motionTest(state, probe(seen)) {
            val hover = HoverInteraction.Enter()
            state.interactionSourceFor("b").tryEmit(hover)
            settle()
            begin()
            val fadeIn = mutableListOf(alphas(seen.ops.getValue("b")))
            for (ms in listOf(50L, 100L, 150L)) {
                frame(ms)
                fadeIn += listOf(alphas(seen.ops.getValue("b")).single())
            }
            assertEquals(listOf(listOf(0), listOf(51), listOf(102), listOf(102)), fadeIn)

            state.interactionSourceFor("b").tryEmit(HoverInteraction.Exit(hover))
            settle()
            begin()
            assertEquals(listOf(102), alphas(seen.ops.getValue("b")))
            frame(50)
            assertEquals(listOf(51), alphas(seen.ops.getValue("b")))
            frame(99)
            assertEquals(listOf(1), alphas(seen.ops.getValue("b")))
            // Gone once it has faded out.
            frame(100)
            assertEquals(emptyList<ModifierOp>(), seen.ops.getValue("b"))
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun outerBeforePaddingKeepsABackgroundBeforeThePaddingMidRunAndAtTheEnd() {
        val state =
            motionSurface(
                theme(
                    defaults =
                        style(padding(16)).copy(modifierOrder = ModifierOrder.OUTER_BEFORE_PADDING),
                    states = mapOf("hovered" to style(background("#FF0000FF"))),
                ),
                listOf(btn("b", clickable)),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Enter())
            settle()
            begin()
            for (ms in listOf(0L, 50L, 100L, 150L)) {
                if (ms != 0L) frame(ms)
                val ops = seen.ops.getValue("b")
                assertEquals(
                    listOf("Background", "Padding"),
                    ops.map { it::class.simpleName },
                    "at $ms ms",
                )
            }
        }
    }

    @Test
    fun aThemeWithoutMotionGivesTodaysOpsAtOnce() {
        val state =
            motionSurface(
                theme(motion = null, states = mapOf("hovered" to style(padding(24)))),
                listOf(btn("b", clickable)),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Enter())
            settle()
            frame(0)
            assertEquals(listOf(ModifierOp.Padding(all = 24f)), seen.ops.getValue("b"))
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun theFirstRenderShowsTheStatesStyleAtOnce() {
        val state =
            motionSurface(
                theme(states = mapOf("selected" to style(padding(24)))),
                listOf(btn("b", "selected" to JsonPrimitive(true))),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            frame(0)
            assertEquals(listOf(ModifierOp.Padding(all = 24f)), seen.history.getValue("b").first())
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun anUpdateOfTheNodeSnapsWhileARunIsPlayingButAnUnrelatedWriteDoesNot() {
        val state =
            motionSurface(
                theme(states = mapOf("hovered" to style(padding(24)))),
                listOf(btn("b", clickable)),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Enter())
            settle()
            begin()
            frame(50)
            assertSides(12f, seen.ops.getValue("b"))
            assertEquals(1, state.runningStateAnimations)

            state.dataModel["/other"] = JsonPrimitive(1)
            frame(60)
            assertSides(14.4f, seen.ops.getValue("b"))

            // The agent updates the node's own ops: the new chain shows at once.
            state.apply(
                UpdateComponents(
                    MOTION_SURFACE,
                    listOf(btn("b", clickable, "modifier" to JsonArray(listOf(padding(5))))),
                )
            )
            frame(70)
            assertEquals(
                listOf(ModifierOp.Padding(all = 24f), ModifierOp.Padding(all = 5f)),
                seen.ops.getValue("b"),
            )
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun aThemeSwapSnapsWhileARunIsPlaying() {
        val state =
            motionSurface(
                theme(states = mapOf("hovered" to style(padding(24)))),
                listOf(btn("b", clickable)),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Enter())
            settle()
            begin()
            frame(50)
            assertSides(12f, seen.ops.getValue("b"))
            state.updateTheme(theme(states = mapOf("hovered" to style(padding(48)))))
            frame(60)
            assertEquals(listOf(ModifierOp.Padding(all = 48f)), seen.ops.getValue("b"))
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun theNodesOwnOpsAreNeverInterpolatedAndKeepTheirPlace() {
        val state =
            motionSurface(
                theme(states = mapOf("hovered" to style(padding(24)))),
                listOf(btn("b", clickable, "modifier" to JsonArray(listOf(padding(8))))),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Enter())
            settle()
            begin()
            for (ms in listOf(0L, 20L, 40L, 60L, 80L, 100L)) {
                if (ms != 0L) frame(ms)
                val ops = seen.ops.getValue("b")
                assertEquals(ModifierOp.Padding(all = 8f), ops.last(), "at $ms")
                assertEquals(2, ops.size, "at $ms")
            }
        }
    }

    @Test
    fun semanticsAndClickableTakeTheNewStateInItsFrame() {
        val state =
            motionSurface(
                theme(
                    defaults = style(background("#FFFF0000")),
                    states =
                        mapOf(
                            "disabled" to
                                style(
                                    background("#FF888888"),
                                    jsonOp("clickable", "enabled" to JsonPrimitive(false)),
                                )
                        ),
                ),
                listOf(btn("b", "enabled" to pathOf("/on"))),
                data = JsonObject(mapOf("on" to JsonPrimitive(true))),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            state.dataModel["/on"] = JsonPrimitive(false)
            settle()
            begin()
            assertTrue(SduiState.DISABLED in seen.states.getValue("b"))
            val ops = seen.ops.getValue("b")
            // The clickable op is the disabled one in the first frame while the colour still moves.
            assertTrue(ops.any { it is ModifierOp.Clickable && !it.enabled }, "$ops")
            assertEquals(listOf(255, 0), alphas(ops))
            frame(50)
            assertEquals(listOf(255, 128), alphas(seen.ops.getValue("b")))
            frame(100)
            assertEquals(listOf(255, 255), alphas(seen.ops.getValue("b")))
        }
    }

    @Test
    fun anInterruptionStartsFromTheDisplayedValue() {
        val state =
            motionSurface(
                theme(states = mapOf("pressed" to style(padding(24)))),
                listOf(btn("b", clickable)),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            val press = press(state, "b")
            settle()
            begin()
            frame(50)
            assertSides(12f, seen.ops.getValue("b"))
            state.interactionSourceFor("b").tryEmit(PressInteraction.Release(press))
            settle()
            // The frame that notices the release, then the new run's first frame.
            frame(50)
            assertSides(12f, seen.ops.getValue("b"), "the displayed value")
            frame(50)
            assertSides(12f, seen.ops.getValue("b"), "first frame of the new run")
            frame(100)
            assertSides(6f, seen.ops.getValue("b"))
            assertEquals(1, state.runningStateAnimations)
        }
    }

    @Test
    fun theSoftestSpringOnTheSpatialClockIsStillMovingAt984MsAndReadsOneAtASecond() {
        val soft =
            ThemeMotion(
                springs = mapOf("soft" to MotionSpringToken(0.5f, 200f)),
                defaultTransition = MotionTransition(spring = "soft"),
            )
        val state =
            motionSurface(
                theme(motion = soft, states = mapOf("pressed" to style(padding(24)))),
                listOf(btn("b", clickable)),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            press(state, "b")
            settle()
            begin()
            frame(984)
            val near = sides(seen.ops.getValue("b"))
            assertNotEquals(listOf(24f, 24f, 24f, 24f), near)
            assertTrue(near.all { it in 23f..25f }, "$near")
            assertEquals(1, state.runningStateAnimations)
            frame(1000)
            assertEquals(listOf(ModifierOp.Padding(all = 24f)), seen.ops.getValue("b"))
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun aDurationScaleOfZeroSnaps() {
        val state =
            motionSurface(
                theme(states = mapOf("pressed" to style(padding(24)))),
                listOf(btn("b", clickable)),
            )
        val seen = Seen()
        motionTest(state, probe(seen), scale = 0f) {
            press(state, "b")
            settle()
            begin()
            assertEquals(listOf(ModifierOp.Padding(all = 24f)), seen.ops.getValue("b"))
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun underADurationScaleOfTwoA600MsTweenIsHalfWayAt600MsAndForcedToOneAtASecond() {
        val slow =
            ThemeMotion(
                durations = mapOf("d600" to MotionDurationToken(millis = 600)),
                defaultTransition = MotionTransition(duration = "d600", easing = "linear"),
            )
        val state =
            motionSurface(
                theme(motion = slow, states = mapOf("pressed" to style(padding(24)))),
                listOf(btn("b", clickable)),
            )
        val seen = Seen()
        motionTest(state, probe(seen), scale = 2f) {
            press(state, "b")
            settle()
            begin()
            frame(600)
            assertSides(12f, seen.ops.getValue("b"))
            frame(900)
            assertSides(18f, seen.ops.getValue("b"))
            assertEquals(1, state.runningStateAnimations)
            frame(1000)
            assertEquals(listOf(ModifierOp.Padding(all = 24f)), seen.ops.getValue("b"))
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun aTransitionWhoseUnionChainExceedsTheCapSnapsAndKeepsEveryNodeOp() {
        val cap = CatalogValidator.MAX_MODIFIER_OPS
        val own =
            JsonArray(List(cap - 1) { jsonOp("alpha", "alpha" to JsonPrimitive(0.5 + it / 100.0)) })
        val state =
            motionSurface(
                theme(
                    states =
                        mapOf(
                            "hovered" to style(padding(8)),
                            "pressed" to style(jsonOp("offset", "x" to JsonPrimitive(4))),
                        )
                ),
                listOf(btn("b", clickable, "modifier" to own)),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            // Hovering makes a chain of exactly the cap, which animates.
            val hover = HoverInteraction.Enter()
            state.interactionSourceFor("b").tryEmit(hover)
            settle()
            begin()
            assertEquals(1, state.runningStateAnimations)
            frame(150)
            assertEquals(0, state.runningStateAnimations)
            assertEquals(cap, seen.ops.getValue("b").size)

            // Hovered to pressed: the two state blocks and the node's ops are cap + 1 together.
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Exit(hover))
            press(state, "b")
            settle()
            begin()
            val ops = seen.ops.getValue("b")
            assertEquals(0, state.runningStateAnimations)
            assertEquals(cap, ops.size)
            assertEquals(cap - 1, ops.filterIsInstance<ModifierOp.Alpha>().size)
            assertEquals(ModifierOp.Offset(4f, 0f), ops.first())
        }
    }

    @Test
    fun manyFlippingNodesAnimateUpToTheCapAndTheRestSnap() {
        val count = 300
        val state =
            motionSurface(
                theme(
                    defaults = style(background("#FFFF0000")),
                    states = mapOf("selected" to style(background("#FF0000FF"))),
                ),
                (0 until count).map { btn("n$it", "selected" to pathOf("/flag")) },
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            state.dataModel["/flag"] = JsonPrimitive(true)
            settle()
            begin()
            assertEquals(MAX_STATE_ANIMATIONS, state.runningStateAnimations)
            // Those that animate show the state's blue at alpha 0; the others show it at once.
            val shown = (0 until count).map { alphas(seen.ops.getValue("n$it")) }
            assertEquals(MAX_STATE_ANIMATIONS, shown.count { it == listOf(255, 0) })
            assertEquals(count - MAX_STATE_ANIMATIONS, shown.count { it == listOf(255, 255) })
            frame(100)
            frame(200)
            assertEquals(0, state.runningStateAnimations)

            // Disposal while they run frees every slot.
            state.dataModel["/flag"] = JsonPrimitive(false)
            settle()
            begin()
            assertEquals(MAX_STATE_ANIMATIONS, state.runningStateAnimations)
            composition.dispose()
            settle()
            assertEquals(0, state.runningStateAnimations)
            assertTrue(state.nodeClocks.isEmpty())
        }
    }

    /** What each placement of a node got: its chain and its two parameters. */
    private class Placements {
        val chain = LinkedHashMap<RenderScope, List<ModifierOp>>()
        val ratio = LinkedHashMap<RenderScope, Float>()
        val side = LinkedHashMap<RenderScope, Dp>()
    }

    /** A probe that reads the chain and two parameters, as a component with all three does. */
    @Composable
    private fun recordPlacement(placements: Placements, node: ComponentNode, scope: RenderScope) {
        val states = scope.currentActiveStates(node)
        val given =
            decodeModifierOps(
                    scope.resolveEffectiveNode(node, scope.evaluateModelStates(node))["modifier"]
                )
                .getOrThrow()
        val base = if (node is EffectiveComponentNode) node.rawNode else node
        placements.chain[scope] = scope.transitionOps(base, states, given)
        placements.ratio[scope] = scope.animatedFloat(node, "ratio", 1f)
        placements.side[scope] = scope.animatedDp(node, "side", 48.dp)
    }

    private fun placementTheme() =
        theme(
            defaults =
                ComponentStyleSpec(
                    modifier = listOf(background("#FFFF0000")),
                    properties =
                        JsonObject(
                            mapOf("ratio" to JsonPrimitive(1.0), "side" to JsonPrimitive(48))
                        ),
                ),
            states =
                mapOf(
                    "selected" to
                        ComponentStyleSpec(
                            modifier = listOf(background("#FF0000FF")),
                            properties =
                                JsonObject(
                                    mapOf(
                                        "ratio" to JsonPrimitive(0.05),
                                        "side" to JsonPrimitive(0),
                                    )
                                ),
                        )
                ),
        )

    private fun placementProbe(placements: Placements) =
        MotionProbe(emptyMap()) { node, scope -> recordPlacement(placements, node, scope) }

    @Test
    fun aPlacementTakesOneSlotForItsChainAndAllItsParameters() {
        val state = motionSurface(placementTheme(), listOf(btn("n", "selected" to pathOf("/flag"))))
        val placements = Placements()
        motionTest(state, placementProbe(placements)) {
            state.dataModel["/flag"] = JsonPrimitive(true)
            settle()
            begin()
            frame(50)
            // The chain and both parameters are mid-run on one slot.
            val scope = placements.chain.keys.single()
            assertEquals(listOf(255, 128), alphas(placements.chain.getValue(scope)))
            assertTrue(placements.ratio.getValue(scope) in 0.3f..0.7f, "${placements.ratio}")
            assertTrue(placements.side.getValue(scope).value in 10f..40f, "${placements.side}")
            assertEquals(1, state.runningStateAnimations)
            assertEquals(1, state.nodeClocks.size)
            frame(100)
            frame(200)
            assertEquals(0, state.runningStateAnimations)
            assertTrue(state.nodeClocks.isEmpty())
        }
    }

    @Test
    fun oneIdPlacedManyTimesTakesOneSlotPerPlacementAndTheRestSnapChainAndParametersTogether() {
        val count = 300
        val state =
            motionSurface(
                placementTheme(),
                List(count) { btn("n", "selected" to pathOf("/flag")) },
            )
        val placements = Placements()
        motionTest(state, placementProbe(placements)) {
            assertEquals(count, placements.chain.size)
            state.dataModel["/flag"] = JsonPrimitive(true)
            settle()
            begin()
            assertEquals(MAX_STATE_ANIMATIONS, state.runningStateAnimations)
            // A placement that animates shows the start of its chain and of both parameters; one
            // over the cap shows the end of all three.
            val animating =
                placements.chain.keys.filter {
                    alphas(placements.chain.getValue(it)) == listOf(255, 0)
                }
            val snapped =
                placements.chain.keys.filter {
                    alphas(placements.chain.getValue(it)) == listOf(255, 255)
                }
            assertEquals(MAX_STATE_ANIMATIONS, animating.size)
            assertEquals(count - MAX_STATE_ANIMATIONS, snapped.size)
            assertTrue(
                animating.all {
                    placements.ratio.getValue(it) == 1f && placements.side.getValue(it) == 48.dp
                }
            )
            assertTrue(
                snapped.all {
                    placements.ratio.getValue(it) == 0.05f && placements.side.getValue(it) == 0.dp
                }
            )
            frame(100)
            frame(200)
            assertEquals(0, state.runningStateAnimations)

            // Disposal while they run frees every slot.
            state.dataModel["/flag"] = JsonPrimitive(false)
            settle()
            begin()
            assertEquals(MAX_STATE_ANIMATIONS, state.runningStateAnimations)
            composition.dispose()
            settle()
            assertEquals(0, state.runningStateAnimations)
            assertTrue(state.nodeClocks.isEmpty())
        }
    }

    @Test
    fun aScaleThatFallsToAnInfinitesimalOrToNanMidRunEndsTheRunAtOnce() {
        for (broken in listOf(1e-30f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val state =
                motionSurface(
                    theme(states = mapOf("pressed" to style(padding(24)))),
                    listOf(btn("b", clickable)),
                )
            val seen = Seen()
            motionTest(state, probe(seen)) {
                press(state, "b")
                settle()
                begin()
                frame(30)
                assertEquals(1, state.runningStateAnimations)
                durationScale.factor = broken
                frame(40)
                assertEquals(
                    listOf(ModifierOp.Padding(all = 24f)),
                    seen.ops.getValue("b"),
                    "scale $broken",
                )
                assertEquals(0, state.runningStateAnimations, "scale $broken")
            }
        }
    }

    @Test
    fun aUnionThatFitsTheCapButNotThePathRoomSnapsAndKeepsEveryNodeOp() {
        val own = JsonArray(List(3) { jsonOp("alpha", "alpha" to JsonPrimitive(0.5 + it / 100.0)) })
        val state =
            motionSurface(
                theme(
                    states =
                        mapOf(
                            "hovered" to style(padding(8)),
                            "pressed" to style(jsonOp("offset", "x" to JsonPrimitive(4))),
                        )
                ),
                listOf(btn("b", clickable, "modifier" to own)),
            )
        // Room for 4 ops on this path: 64 less 60 above.
        val path = PathModifierOps(above = MAX_PATH_MODIFIER_OPS - 4)
        val renderer =
            MotionProbe(emptyMap()) { node, scope ->
                val given =
                    decodeModifierOps(
                            scope
                                .resolveEffectiveNode(node, scope.evaluateModelStates(node))[
                                    "modifier"]
                        )
                        .getOrThrow()
                CompositionLocalProvider(LocalPathModifierOps provides path) {
                    scope.modifier(node, given)
                }
            }
        motionTest(state, renderer) {
            // Hovering makes a chain of 4: it fits the room and animates.
            val hover = HoverInteraction.Enter()
            state.interactionSourceFor("b").tryEmit(hover)
            settle()
            begin()
            assertEquals(1, state.runningStateAnimations)
            frame(150)
            assertEquals(0, state.runningStateAnimations)
            assertEquals(4, path.count)

            // Hovered to pressed: the two state blocks and the three node ops are 5, past the room
            // (and well within the cap of 32), so it snaps and the node's ops are all applied.
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Exit(hover))
            press(state, "b")
            settle()
            begin()
            assertEquals(0, state.runningStateAnimations)
            assertEquals(4, path.count)
        }
    }

    @Test
    fun aRunOfAnAbandonedPassGivesItsSlotBack() {
        val state = SurfaceState(MOTION_SURFACE, MOTION_CATALOG)
        val key = Any()
        val run =
            MotionRun(
                MotionStep.Timed(100, listOf(0f, 0f, 1f, 1f)),
                state.acquireClock(key)!!,
                true,
            )
        assertEquals(1, state.runningStateAnimations)
        run.onAbandoned()
        assertEquals(0, state.runningStateAnimations)
        assertTrue(run.released)
        assertTrue(state.nodeClocks.isEmpty())
        // Forgotten after being abandoned is no second release.
        run.onForgotten()
        assertEquals(0, state.runningStateAnimations)
    }
}
