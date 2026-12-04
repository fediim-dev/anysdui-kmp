package dev.fediim.anysdui.runtime

import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEasingToken
import dev.fediim.anysdui.validation.MotionSpringToken
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The animated and resolved accessors of a component's parameters (RFC-0006 MD-4), read off the
 * values they return on each frame of a headless composition.
 */
class StateAccessorsTest {

    private class Seen {
        val colors = mutableListOf<Color>()
        val dps = mutableListOf<Dp>()
        val floats = mutableListOf<Float>()
        var resolvedColor: Color? = null
        var resolvedDp: Dp? = null
        var resolvedFloat: Float? = null
        var number: Double? = null
        var boolean: Boolean? = null
        var string: String? = null
    }

    private fun probe(seen: Seen, colors: Map<String, Color> = emptyMap()) =
        MotionProbe(colors) { node, scope -> read(seen, node, scope) }

    @Composable
    private fun read(seen: Seen, node: ComponentNode, scope: RenderScope) {
        seen.colors += scope.animatedColor(node, "containerColor", Color.Unspecified)
        seen.dps += scope.animatedDp(node, "side", 48.dp)
        seen.floats += scope.animatedFloat(node, "ratio", 1f)
        seen.resolvedColor = scope.resolvedColor(node, "containerColor", Color.Unspecified)
        seen.resolvedDp = scope.resolvedDp(node, "side", 48.dp)
        seen.resolvedFloat = scope.resolvedFloat(node, "ratio", 1f)
        seen.number = scope.number(node, "ratio")
        seen.boolean = scope.boolean(node, "flag")
        seen.string = scope.string(node, "label")
    }

    private fun props(vararg pairs: Pair<String, Any>) =
        JsonObject(
            pairs.associate { (key, value) ->
                key to
                    when (value) {
                        is Boolean -> JsonPrimitive(value)
                        is Number -> JsonPrimitive(value)
                        else -> JsonPrimitive(value.toString())
                    }
            }
        )

    private fun theme(
        motion: ThemeMotion?,
        defaults: JsonObject = JsonObject(emptyMap()),
        hovered: JsonObject,
        colors: Map<String, ColorToken> = emptyMap(),
    ) =
        ThemeSpec(
            mode = ThemeMode.LIGHT,
            colors = colors,
            components =
                mapOf(
                    "Btn" to
                        ComponentOverrideSpec(
                            defaults = ComponentStyleSpec(properties = defaults),
                            states = mapOf("hovered" to ComponentStyleSpec(properties = hovered)),
                        )
                ),
            motion = motion,
        )

    private val styled = props("containerColor" to "#FF102030", "side" to 48, "ratio" to 1.0)
    private val hoveredStyle = props("containerColor" to "#FF8090A0", "side" to 0, "ratio" to 0.05)

    private companion object {
        const val START_ARGB = 0xFF102030.toInt()
        const val TARGET_ARGB = 0xFF8090A0.toInt()
    }

    private val bouncy =
        ThemeMotion(
            durations = mapOf("d500" to MotionDurationToken(millis = 500)),
            easings = mapOf("bouncy" to MotionEasingToken(cubic = listOf(0.2f, 1.5f, 0.8f, 1.5f))),
            springs = mapOf("soft" to MotionSpringToken(0.5f, 200f)),
            defaultTransition = MotionTransition(duration = "d500", easing = "bouncy"),
        )

    private val bouncySpring = bouncy.copy(defaultTransition = MotionTransition(spring = "soft"))

    private fun clamped(motion: ThemeMotion) {
        val state =
            motionSurface(
                theme(motion, styled, hoveredStyle),
                listOf(btn("b", "onClick" to JsonPrimitive("x"))),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Enter())
            settle()
            begin()
            for (ms in 16L..1100L step 16L) frame(ms)
            assertTrue(seen.dps.size > 5, "frames ${seen.dps.size}")
            assertTrue(seen.dps.any { it.value > 0f && it.value < 48f }, "it did animate")
            assertTrue(seen.dps.all { it.value in 0f..48f }, "dp ${seen.dps.map { it.value }}")
            assertTrue(seen.floats.all { it in 0.05f..1f }, "float ${seen.floats}")
            // Every channel of every frame stays between the start and the target colour.
            for (shift in listOf(24, 16, 8, 0)) {
                val channels = seen.colors.map { (it.toArgb() ushr shift) and 0xFF }
                val low = minOf(START_ARGB ushr shift and 0xFF, TARGET_ARGB ushr shift and 0xFF)
                val high = maxOf(START_ARGB ushr shift and 0xFF, TARGET_ARGB ushr shift and 0xFF)
                assertTrue(channels.all { it in low..high }, "channel at $shift: $channels")
            }
            assertTrue(
                seen.colors.any { it != Color(START_ARGB) && it != Color(TARGET_ARGB) },
                "mixed",
            )
            assertEquals(Color(TARGET_ARGB), seen.colors.last())
            assertEquals(0.dp, seen.dps.last())
            assertEquals(0.05f, seen.floats.last())
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test fun underAnEasingWithYOverOneEveryFrameStaysBetweenStartAndTarget() = clamped(bouncy)

    @Test
    fun underASpringAtHalfDampingEveryFrameStaysBetweenStartAndTarget() = clamped(bouncySpring)

    @Test
    fun aNodeValueThatChangesWithTheStateSnapsInsteadOfAnimating() {
        val state =
            motionSurface(
                theme(bouncy, JsonObject(emptyMap()), props("ratio" to 0.9)),
                listOf(btn("b", "onClick" to JsonPrimitive("x"), "ratio" to pathOf("/r"))),
                data = JsonObject(mapOf("r" to JsonPrimitive(0.2))),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            frame(0)
            assertEquals(0.2f, seen.floats.last())
            // The state and the node's own value change in one frame: the new value shows at once.
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Enter())
            state.dataModel["/r"] = JsonPrimitive(0.8)
            settle()
            frame(16)
            assertEquals(0.8f, seen.floats.last())
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun aDataChangeSnaps() {
        val state =
            motionSurface(
                theme(bouncy, JsonObject(emptyMap()), hoveredStyle),
                listOf(btn("b", "onClick" to JsonPrimitive("x"), "containerColor" to pathOf("/c"))),
                data = JsonObject(mapOf("c" to JsonPrimitive("#FF112233"))),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            frame(0)
            assertEquals(Color(0xFF112233), seen.colors.last())
            state.dataModel["/c"] = JsonPrimitive("#FF445566")
            frame(16)
            assertEquals(Color(0xFF445566), seen.colors.last())
        }
    }

    @Test
    fun theFirstValueAnUnspecifiedStartAnUnspecifiedTargetAndNanSnap() {
        val state =
            motionSurface(
                theme(bouncy, JsonObject(emptyMap()), hoveredStyle),
                listOf(btn("b", "onClick" to JsonPrimitive("x"))),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            frame(0)
            // First value: the unstyled defaults.
            assertEquals(Color.Unspecified, seen.colors.last())
            val hover = HoverInteraction.Enter()
            state.interactionSourceFor("b").tryEmit(hover)
            settle()
            // Unstyled to hovered: the colour start is Unspecified, so it shows at once; the dp and
            // the float have a default start and animate.
            frame(16)
            assertEquals(Color(TARGET_ARGB), seen.colors.last())
            // Hovered to unstyled: the target is Unspecified.
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Exit(hover))
            settle()
            frame(32)
            frame(32)
            assertEquals(Color.Unspecified, seen.colors.last())
        }
    }

    @Test
    fun aNanStartOrTargetSnaps() {
        val state =
            motionSurface(
                theme(bouncy, JsonObject(emptyMap()), props("ratio" to 0.5)),
                listOf(btn("b", "onClick" to JsonPrimitive("x"))),
            )
        val seen = Seen()
        val nanProbe = MotionProbe { node, scope ->
            seen.floats += scope.animatedFloat(node, "ratio", Float.NaN)
        }
        motionTest(state, nanProbe) {
            frame(0)
            assertTrue(seen.floats.last().isNaN())
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Enter())
            settle()
            frame(16)
            assertEquals(0.5f, seen.floats.last())
            assertEquals(0, state.runningStateAnimations)
        }
    }

    @Test
    fun hoveredPropertiesReachTheAnimatedAndResolvedAccessorsButNotTheModelOnesWithoutMotion() {
        val hovered =
            props(
                "containerColor" to "#FF00FF00",
                "side" to 5,
                "ratio" to 0.5,
                "flag" to true,
                "label" to "themed",
            )
        val state =
            motionSurface(
                theme(null, JsonObject(emptyMap()), hovered),
                listOf(btn("b", "onClick" to JsonPrimitive("x"))),
            )
        val seen = Seen()
        motionTest(state, probe(seen)) {
            state.interactionSourceFor("b").tryEmit(HoverInteraction.Enter())
            settle()
            frame(0)
            assertEquals(Color(0xFF00FF00), seen.colors.last())
            assertEquals(5.dp, seen.dps.last())
            assertEquals(0.5f, seen.floats.last())
            assertEquals(Color(0xFF00FF00), seen.resolvedColor)
            assertEquals(5.dp, seen.resolvedDp)
            assertEquals(0.5f, seen.resolvedFloat)
            assertNull(seen.number)
            assertNull(seen.boolean)
            assertNull(seen.string)
        }
    }

    @Test
    fun aThemeColourWinsOverTheCatalogsToken() {
        val state =
            motionSurface(
                theme(
                    null,
                    props("containerColor" to "primary"),
                    JsonObject(emptyMap()),
                    colors =
                        mapOf("primary" to ColorToken(light = "#FF112233", dark = "#FF112233")),
                ),
                listOf(btn("b")),
            )
        val seen = Seen()
        motionTest(state, probe(seen, colors = mapOf("primary" to Color.Red))) {
            frame(0)
            assertEquals(Color(0xFF112233), seen.resolvedColor)
        }
    }

    @Test
    fun aCatalogTokenResolvesWhenTheThemeHasNoColour() {
        val state =
            motionSurface(
                theme(null, props("containerColor" to "primary"), JsonObject(emptyMap())),
                listOf(btn("b")),
            )
        val seen = Seen()
        motionTest(state, probe(seen, colors = mapOf("primary" to Color.Red))) {
            frame(0)
            assertEquals(Color.Red, seen.resolvedColor)
        }
    }

    @Test
    fun aTokenTwoCatalogsDeclareResolvesThroughTheCatalogThatDrawsTheNode() {
        val first = "urn:test:motion:first"
        val second = "urn:test:motion:second"
        val diagnostics = mutableListOf<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            val seen = Seen()
            val firstCatalog =
                MotionProbe(mapOf("primary" to Color.Red), first) { n, s -> read(seen, n, s) }
            val secondCatalog =
                MotionProbe(mapOf("primary" to Color.Blue), second) { n, s -> read(seen, n, s) }
            val state =
                motionSurface(
                    theme(null, props("containerColor" to "primary"), JsonObject(emptyMap())),
                    listOf(btn("b", "@catalogId" to JsonPrimitive(second))),
                    catalogId = first,
                )
            motionTest(state, CompositeCatalogRenderer.of(firstCatalog, secondCatalog)) {
                frame(0)
                assertEquals(Color.Blue, seen.resolvedColor)
            }
            assertEquals(emptyList(), diagnostics)
        } finally {
            SduiDiagnostics.handler = previous
        }
    }
}
