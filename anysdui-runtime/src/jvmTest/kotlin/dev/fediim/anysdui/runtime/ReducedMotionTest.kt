package dev.fediim.anysdui.runtime

import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Measured
import androidx.compose.ui.layout.VerticalAlignmentLine
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.EffectiveComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.MotionComponentSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEnterExit
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.SlideDirection
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reduced motion (RFC-0006 MD-6, MOT-04), read off the ops, parameters and enter presets a
 * headless composition hands its probes. Time 0 of a test is the first frame of the run (`begin`).
 */
class ReducedMotionTest {

    private class Seen {
        val ops = mutableMapOf<String, List<ModifierOp>>()
        val colors = mutableListOf<Color>()
        val dps = mutableListOf<Dp>()
        val floats = mutableListOf<Float>()
        val enters = mutableListOf<EnterMotion?>()
        var platform: Boolean? = null
    }

    /** Asks for the chain as a generated renderer's `modifier` call does. */
    private fun opsProbe(seen: Seen) =
        MotionProbe(emptyMap()) { node, scope ->
            val states = scope.currentActiveStates(node)
            val given =
                decodeModifierOps(
                        scope
                            .resolveEffectiveNode(node, scope.evaluateModelStates(node))["modifier"]
                    )
                    .getOrThrow()
            val base = if (node is EffectiveComponentNode) node.rawNode else node
            seen.ops[node.id] = scope.transitionOps(base, states, given)
        }

    private fun paramsProbe(seen: Seen) =
        MotionProbe(emptyMap()) { node, scope ->
            seen.colors += scope.animatedColor(node, "containerColor", Color.Unspecified)
            seen.dps += scope.animatedDp(node, "side", 48.dp)
            seen.floats += scope.animatedFloat(node, "ratio", 1f)
        }

    private val linear100 =
        ThemeMotion(
            durations = mapOf("d100" to MotionDurationToken(millis = 100)),
            defaultTransition = MotionTransition(duration = "d100", easing = "linear"),
        )

    private fun style(vararg ops: JsonObject) = ComponentStyleSpec(modifier = ops.toList())

    private fun padding(all: Int) = jsonOp("padding", "all" to JsonPrimitive(all))

    private fun background(hex: String) = jsonOp("background", "color" to JsonPrimitive(hex))

    private fun alpha(value: Double) = jsonOp("alpha", "alpha" to JsonPrimitive(value))

    private fun theme(
        motion: ThemeMotion? = linear100,
        defaults: ComponentStyleSpec? = null,
        pressed: ComponentStyleSpec,
    ) =
        ThemeSpec(
            components =
                mapOf(
                    "Btn" to
                        ComponentOverrideSpec(
                            defaults = defaults,
                            states = mapOf("pressed" to pressed),
                        )
                ),
            motion = motion,
        )

    private val grown = theme(pressed = style(padding(24), background("#FF0000FF")))

    private val clickable = "onClick" to JsonPrimitive("x")

    private fun reduced() = SurfaceHost(motionPolicy = MotionPolicy.REDUCED)

    private fun press(state: SurfaceState): PressInteraction.Press {
        val press = PressInteraction.Press(Offset.Zero)
        state.interactionSourceFor("b").tryEmit(press)
        return press
    }

    private fun paddingOf(ops: List<ModifierOp>): Float {
        val padding = ops.filterIsInstance<ModifierOp.Padding>().single()
        return padding.all ?: padding.top!!
    }

    private fun backgroundAlpha(ops: List<ModifierOp>): Int =
        (ops.filterIsInstance<ModifierOp.Background>().single().color as ColorSpec.Literal)
            .argb ushr 24

    private fun assertNear(expected: Float, actual: Float, message: String) =
        assertTrue(abs(expected - actual) < 1e-3f, "$message: expected $expected, was $actual")

    /** The padding and the blue's alpha of `b` at 0, 50 and 100 ms of the run its press starts. */
    private fun pressedRun(
        host: SurfaceHost?,
        reader: State<Boolean>? = null,
        theme: ThemeSpec = grown,
    ): Map<Long, Pair<Float, Int>> {
        val state = motionSurface(theme, listOf(btn("b", clickable)))
        state.host = host
        val seen = Seen()
        val out = mutableMapOf<Long, Pair<Float, Int>>()
        motionTest(state, opsProbe(seen), platformReduced = reader) {
            press(state)
            settle()
            begin()
            for (ms in listOf(0L, 50L, 100L)) {
                if (ms != 0L) frame(ms)
                val ops = seen.ops.getValue("b")
                out[ms] = paddingOf(ops) to backgroundAlpha(ops)
            }
        }
        return out
    }

    @Test
    fun underAHostPolicyOfReducedPaddingSnapsAndTheColourPlays() {
        val run = pressedRun(reduced())
        assertEquals(24f to 0, run.getValue(0L), "padding snaps, the blue starts clear")
        assertEquals(24f to 128, run.getValue(50L))
        assertEquals(24f to 255, run.getValue(100L))
        // The control: the same press under SYSTEM moves the padding.
        val control = pressedRun(null)
        assertNear(12f, control.getValue(50L).first, "SYSTEM padding mid-way")
        assertEquals(128, control.getValue(50L).second)
    }

    @Test
    fun aPaddingOnlyChangeTakesNoSlotUnderReducedMotion() {
        val padded = theme(pressed = style(padding(24)))
        for ((host, slots, expected) in listOf(Triple(reduced(), 0, 24f), Triple(null, 1, 0f))) {
            val state = motionSurface(padded, listOf(btn("b", clickable)))
            state.host = host
            val seen = Seen()
            motionTest(state, opsProbe(seen)) {
                press(state)
                settle()
                frame(0)
                assertNear(expected, paddingOf(seen.ops.getValue("b")), "first frame")
                assertEquals(slots, state.runningStateAnimations, "slots under $host")
            }
        }
    }

    @Test
    fun theFrameThatStartsAReducedRunAlreadyShowsThePaddingAtItsTarget() {
        // transitionOps reads the run's spatial progress in the composition that creates it, one
        // frame before the run is stepped, so only a single frame after the press sees its start.
        val state = motionSurface(grown, listOf(btn("b", clickable)))
        state.host = reduced()
        val seen = Seen()
        motionTest(state, opsProbe(seen)) {
            press(state)
            settle()
            frame(0)
            val ops = seen.ops.getValue("b")
            assertEquals(24f, paddingOf(ops), "padding at its target on the first frame")
            assertEquals(0, backgroundAlpha(ops), "and the blue starts clear")
        }
    }

    @Test
    fun anOpacityChangeStillPlaysUnderReducedMotion() {
        val faded = theme(pressed = style(alpha(0.4)))
        val state = motionSurface(faded, listOf(btn("b", clickable)))
        state.host = reduced()
        val seen = Seen()
        motionTest(state, opsProbe(seen)) {
            press(state)
            settle()
            begin()
            fun now() = seen.ops.getValue("b").filterIsInstance<ModifierOp.Alpha>().single().alpha
            assertNear(1f, now(), "at 0 ms")
            frame(50)
            assertNear(0.7f, now(), "at 50 ms")
            frame(100)
            assertNear(0.4f, now(), "at 100 ms")
        }
    }

    private val paramsTheme =
        theme(
            defaults = ComponentStyleSpec(properties = props("#FF102030", 48, 1.0)),
            pressed = ComponentStyleSpec(properties = props("#FF8090A0", 0, 0.05)),
        )

    private fun props(color: String, side: Int, ratio: Double) =
        JsonObject(
            mapOf(
                "containerColor" to JsonPrimitive(color),
                "side" to JsonPrimitive(side),
                "ratio" to JsonPrimitive(ratio),
            )
        )

    @Test
    fun underReducedMotionADpAndAFloatSnapAndAColourPlays() {
        val state = motionSurface(paramsTheme, listOf(btn("b", clickable)))
        state.host = reduced()
        val seen = Seen()
        motionTest(state, paramsProbe(seen)) {
            press(state)
            settle()
            begin()
            assertEquals(0.dp, seen.dps.last(), "dp at the target on the first frame")
            assertEquals(0.05f, seen.floats.last(), "float at the target on the first frame")
            assertEquals(Color(0xFF102030.toInt()), seen.colors.last(), "colour starts")
            frame(50)
            assertEquals(0.dp, seen.dps.last())
            assertEquals(0.05f, seen.floats.last())
            val mid = seen.colors.last()
            assertNotEquals(Color(0xFF102030.toInt()), mid, "colour left its start")
            assertNotEquals(Color(0xFF8090A0.toInt()), mid, "and has not reached its target")
            frame(100)
            assertEquals(Color(0xFF8090A0.toInt()), seen.colors.last())
        }
    }

    @Test
    fun theControlUnderSystemAnimatesTheDpAndTheFloat() {
        val state = motionSurface(paramsTheme, listOf(btn("b", clickable)))
        val seen = Seen()
        motionTest(state, paramsProbe(seen)) {
            press(state)
            settle()
            begin()
            assertEquals(48.dp, seen.dps.last())
            frame(50)
            assertNear(24f, seen.dps.last().value, "dp mid-way")
            assertNear(0.525f, seen.floats.last(), "float mid-way")
        }
    }

    @Test
    fun anInjectedReaderTurnsReducedMotionOnAndOffForTheNextChange() {
        val reader = mutableStateOf(false)
        val state = motionSurface(grown, listOf(btn("b", clickable)))
        val seen = Seen()
        motionTest(state, opsProbe(seen), platformReduced = reader) {
            val first = press(state)
            settle()
            begin()
            frame(50)
            assertNear(12f, paddingOf(seen.ops.getValue("b")), "padding animates while off")
            frame(200)

            reader.value = true
            settle()
            frame(300)
            state.interactionSourceFor("b").tryEmit(PressInteraction.Release(first))
            settle()
            begin()
            assertNear(0f, paddingOf(seen.ops.getValue("b")), "padding snaps while on")
            assertEquals(255, backgroundAlpha(seen.ops.getValue("b")))
            frame(50)
            assertNear(0f, paddingOf(seen.ops.getValue("b")), "still snapped")
            assertEquals(128, backgroundAlpha(seen.ops.getValue("b")), "the colour plays")
            frame(200)

            reader.value = false
            settle()
            frame(400)
            press(state)
            settle()
            begin()
            frame(50)
            assertNear(12f, paddingOf(seen.ops.getValue("b")), "padding animates again")
        }
    }

    @Test
    fun eitherSourceReducesAndAThemeWithoutMotionIsUntouched() {
        val expected = mapOf(0L to (24f to 0), 50L to (24f to 128), 100L to (24f to 255))
        assertEquals(expected, pressedRun(reduced(), mutableStateOf(false)), "host only")
        assertEquals(expected, pressedRun(SurfaceHost(), mutableStateOf(true)), "platform only")

        val plain = theme(motion = null, pressed = style(padding(24), background("#FF0000FF")))
        val state = motionSurface(plain, listOf(btn("b", clickable)))
        state.host = reduced()
        val seen = Seen()
        motionTest(state, opsProbe(seen)) {
            press(state)
            settle()
            frame(0)
            val ops = seen.ops.getValue("b")
            assertEquals(24f to 255, paddingOf(ops) to backgroundAlpha(ops), "today's ops at once")
            assertEquals(0, state.runningStateAnimations)
        }
    }

    /** `Col` lists its `children` as its own column; `Btn` records the enter it is given. */
    private fun childRenderer(seen: Seen) =
        object : CatalogRenderer {
            override val catalogId: String = MOTION_CATALOG
            override val supportedComponentNames: Set<String> = setOf("Col", "Btn")

            private val columnScope =
                object : ColumnScope {
                    override fun Modifier.align(alignment: Alignment.Horizontal): Modifier = this

                    override fun Modifier.weight(weight: Float, fill: Boolean): Modifier = this

                    override fun Modifier.alignBy(alignmentLine: VerticalAlignmentLine): Modifier =
                        this

                    override fun Modifier.alignBy(alignmentLineBlock: (Measured) -> Int): Modifier =
                        this
                }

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
                } else {
                    seen.enters += LocalEnterMotion.current
                }
            }
        }

    private val slideAndScale =
        MotionEnterExit(
            listOf(MotionPreset.Slide(SlideDirection.START, 1f), MotionPreset.Scale(0.5f)),
            MotionTransition(duration = "d300", easing = "linear"),
        )

    private val enterTheme =
        ThemeSpec(
            motion =
                ThemeMotion(
                    durations = mapOf("d300" to MotionDurationToken(millis = 300)),
                    components = mapOf("Btn" to MotionComponentSpec(enter = slideAndScale)),
                )
        )

    private fun col(vararg children: String) =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive("root"),
                "component" to JsonPrimitive("Col"),
                "children" to JsonArray(children.map { JsonPrimitive(it) }),
            )
        )

    private fun presetsOfTheAddedChild(host: SurfaceHost?): List<MotionPreset> {
        val state = motionSurface(enterTheme, listOf(btn("a")))
        state.host = host
        val seen = Seen()
        var step: MotionStep? = null
        motionTest(state, childRenderer(seen)) {
            seen.enters.clear()
            state.apply(UpdateComponents(MOTION_SURFACE, listOf(col("a", "b"), btn("b"))))
            settle()
            begin()
            step = seen.enters.filterNotNull().last().run.step
        }
        assertEquals(300, (step as MotionStep.Timed).millis, "the theme's duration is kept")
        return seen.enters.filterNotNull().last().presets
    }

    @Test
    fun anEnteringChildFadesWithTheThemesDurationUnderReducedMotion() {
        assertEquals(listOf(MotionPreset.Fade), presetsOfTheAddedChild(reduced()))
        assertEquals(
            listOf(MotionPreset.Slide(SlideDirection.START, 1f), MotionPreset.Scale(0.5f)),
            presetsOfTheAddedChild(null),
        )
    }

    @Test
    fun anEnteringTemplateRowFadesUnderReducedMotion() {
        val items = { count: Int -> JsonArray(List(count) { JsonObject(emptyMap()) }) }
        val root =
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive("root"),
                    "component" to JsonPrimitive("Col"),
                    "children" to
                        JsonObject(
                            mapOf(
                                "componentId" to JsonPrimitive("item"),
                                "path" to JsonPrimitive("/items"),
                            )
                        ),
                )
            )
        for ((host, expected) in
            listOf(
                reduced() to listOf(MotionPreset.Fade),
                null to slideAndScale.presets,
            )) {
            val state = SurfaceState(MOTION_SURFACE, MOTION_CATALOG)
            state.apply(
                CreateSurface(
                    MOTION_SURFACE,
                    MOTION_CATALOG,
                    components = listOf(root, btn("item")),
                    dataModel = JsonObject(mapOf("items" to items(1))),
                )
            )
            state.updateTheme(enterTheme)
            state.host = host
            val seen = Seen()
            motionTest(state, childRenderer(seen)) {
                seen.enters.clear()
                state.dataModel["/items"] = items(2)
                settle()
                begin()
                assertEquals(expected, seen.enters.filterNotNull().last().presets, "under $host")
            }
        }
    }

    @Test
    fun theJvmReaderComposesToFalse() {
        val state = motionSurface(grown, listOf(btn("b")))
        val seen = Seen()
        val probe =
            MotionProbe(emptyMap()) { _, _ -> seen.platform = platformReducedMotion().value }
        motionTest(state, probe) { assertFalse(seen.platform!!, "Desktop reads no setting") }
    }

    @Test
    fun reducedMotionRequestedFollowsHostAndPlatformWithoutAMotionTheme() {
        for ((host, platform, expected) in
            listOf(
                Triple(SurfaceHost(), true, true),
                Triple(reduced(), false, true),
                Triple(SurfaceHost(), false, false),
            )) {
            val state = motionSurface(null, listOf(btn("b")))
            state.host = host
            var seen: Boolean? = null
            val probe = MotionProbe(emptyMap()) { _, _ -> seen = isReducedMotionRequested() }
            motionTest(state, probe, platformReduced = mutableStateOf(platform)) {
                assertEquals(expected, seen, "host ${host.motionPolicy}, platform $platform")
            }
        }
    }
}
