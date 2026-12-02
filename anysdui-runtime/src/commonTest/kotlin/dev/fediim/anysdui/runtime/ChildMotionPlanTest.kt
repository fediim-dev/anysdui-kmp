package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.SduiState
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEnterExit
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.MotionSpringToken
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.SlideDirection
import dev.fediim.anysdui.validation.ThemeMotion
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The pure plan of enter and exit for children (RFC-0006 MOT-03). */
class ChildMotionPlanTest {
    private val diagnostics = mutableListOf<String>()
    private lateinit var previousHandler: (String) -> Unit

    @BeforeTest
    fun captureDiagnostics() {
        previousHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
    }

    @AfterTest
    fun restoreDiagnostics() {
        SduiDiagnostics.handler = previousHandler
    }

    private val standard = listOf(0.2f, 0f, 0f, 1f)
    private val linear = listOf(0f, 0f, 1f, 1f)

    private val tokens =
        mapOf(
            "short4" to MotionDurationToken(millis = 200),
            "extraLong4" to MotionDurationToken(millis = 1000),
            "zero" to MotionDurationToken(millis = 0),
        )

    private fun theme(springs: Map<String, MotionSpringToken> = emptyMap()): ThemeMotion =
        ThemeMotion(durations = tokens, springs = springs)

    private fun enter(duration: String? = null, spring: String? = null) =
        MotionEnterExit(
            listOf(MotionPreset.Fade),
            MotionTransition(
                duration = duration,
                easing = "linear".takeIf { duration != null },
                spring = spring,
            ),
        )

    @Test
    fun aDisabledOrErrorChildPlaysAtMostTwoHundredMilliseconds() {
        val spec = enter("extraLong4")
        for (state in listOf(SduiState.DISABLED, SduiState.ERROR)) {
            assertEquals(
                MotionStep.Timed(200, linear),
                theme().enterExitStep(spec, setOf(state)),
                "$state",
            )
        }
    }

    @Test
    fun aSpringForADisabledChildIsATwoHundredMillisecondTweenOnTheStandardCurve() {
        val m = theme(springs = mapOf("bouncy" to MotionSpringToken(0.5f, 300f)))
        assertEquals(
            MotionStep.Timed(200, standard),
            m.enterExitStep(enter(spring = "bouncy"), setOf(SduiState.DISABLED)),
        )
        assertEquals(
            MotionStep.Spring(0.5f, 300f),
            m.enterExitStep(enter(spring = "bouncy"), emptySet()),
        )
    }

    @Test
    fun aSelectedChildKeepsItsFullDuration() {
        assertEquals(
            MotionStep.Timed(1000, linear),
            theme().enterExitStep(enter("extraLong4"), setOf(SduiState.SELECTED)),
        )
    }

    @Test
    fun aZeroMillisecondEnterOrExitSnaps() {
        assertNull(theme().enterExitStep(enter("zero"), emptySet()))
        assertNull(theme().enterExitStep(enter("zero"), setOf(SduiState.DISABLED)))
    }

    @Test
    fun anUndefinedMaterialDurationTakesTheMaterialValue() {
        assertEquals(
            MotionStep.Timed(300, linear),
            theme().enterExitStep(enter("medium2"), emptySet()),
        )
    }

    private fun presets(vararg presets: MotionPreset) =
        MotionEnterExit(presets.toList(), MotionTransition(duration = "short4"))

    @Test
    fun aSlideDistanceThatIsNoNumberIsHalfAndOneAboveOneIsOne() {
        val safe =
            presets(
                    MotionPreset.Slide(SlideDirection.UP, Float.NaN),
                    MotionPreset.Slide(SlideDirection.DOWN, 1.7f),
                    MotionPreset.Slide(SlideDirection.START, -2f),
                )
                .safePresets()
        assertEquals(
            listOf(
                MotionPreset.Slide(SlideDirection.UP, 0.5f),
                MotionPreset.Slide(SlideDirection.DOWN, 1f),
                MotionPreset.Slide(SlideDirection.START, 0f),
            ),
            safe,
        )
    }

    @Test
    fun aScaleBelowHalfIsHalfAndOneThatIsNoNumberIsHalf() {
        assertEquals(
            listOf(MotionPreset.Scale(0.5f)),
            presets(MotionPreset.Scale(0.2f)).safePresets(),
        )
        assertEquals(
            listOf(MotionPreset.Scale(0.5f)),
            presets(MotionPreset.Scale(Float.NaN)).safePresets(),
        )
        assertEquals(
            listOf(MotionPreset.Scale(1f)),
            presets(MotionPreset.Scale(3f)).safePresets(),
        )
    }

    @Test
    fun duplicatePresetsAreRemovedAndOnlyTheFirstThreeAreKept() {
        assertEquals(
            listOf(MotionPreset.Fade),
            presets(MotionPreset.Fade, MotionPreset.Fade).safePresets(),
        )
        // Two slides that clamp to the same value are one preset.
        assertEquals(
            listOf(MotionPreset.Slide(SlideDirection.UP, 1f)),
            presets(
                    MotionPreset.Slide(SlideDirection.UP, 1.5f),
                    MotionPreset.Slide(SlideDirection.UP, 4f),
                )
                .safePresets(),
        )
        assertEquals(
            listOf(MotionPreset.Fade, MotionPreset.Expand, MotionPreset.Scale(0.8f)),
            presets(
                    MotionPreset.Fade,
                    MotionPreset.Expand,
                    MotionPreset.Scale(0.8f),
                    MotionPreset.Slide(SlideDirection.UP, 0.5f),
                )
                .safePresets(),
        )
    }

    @Test
    fun underReducedMotionAnyPresetsAreFadeAloneAndNoPresetsStayNone() {
        val fade = listOf(MotionPreset.Fade)
        assertEquals(
            fade,
            presets(
                    MotionPreset.Slide(SlideDirection.START, 1f),
                    MotionPreset.Scale(0.5f),
                    MotionPreset.Expand,
                )
                .safePresets(reduced = true),
        )
        assertEquals(
            fade,
            presets(MotionPreset.Fade, MotionPreset.Slide(SlideDirection.UP, 0.5f))
                .safePresets(reduced = true),
        )
        assertEquals(fade, presets(MotionPreset.Fade).safePresets(reduced = true))
        // The theme declared no preset: no fade is added to it.
        assertEquals(emptyList(), presets().safePresets(reduced = true))
        // Not reduced: unchanged.
        assertEquals(
            listOf(MotionPreset.Slide(SlideDirection.UP, 0.5f)),
            presets(MotionPreset.Slide(SlideDirection.UP, 0.5f)).safePresets(reduced = false),
        )
    }

    @Test
    fun anExpandInAnExitIsTheSizePresetAndIsKept() {
        val exit = presets(MotionPreset.Expand)
        assertEquals(listOf(MotionPreset.Expand), exit.safePresets())
        assertEquals(0.5f, presetFrame(exit.safePresets(), 0.5f).sizeFraction)
        assertEquals(0.5f, presetFrame(listOf(MotionPreset.Shrink), 0.5f).sizeFraction)
    }

    @Test
    fun aPresetFrameStaysInItsRangesWhateverTheProgress() {
        val all =
            listOf(
                MotionPreset.Fade,
                MotionPreset.Expand,
                MotionPreset.Slide(SlideDirection.END, 0.4f),
                MotionPreset.Scale(0.6f),
            )
        for (visible in listOf(0f, 0.5f, 1f, -0.3f, 1.3f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val frame = presetFrame(all, visible)
            assertTrue(frame.alpha in 0f..1f, "alpha at $visible")
            assertTrue(frame.scale in 0.6f..1f, "scale at $visible")
            assertTrue(frame.offsetFraction in 0f..0.4f, "offset at $visible")
            assertTrue(frame.sizeFraction in 0f..1f, "size at $visible")
        }
    }

    @Test
    fun aPresetFrameRunsFromOutToShown() {
        val all =
            listOf(
                MotionPreset.Fade,
                MotionPreset.Expand,
                MotionPreset.Slide(SlideDirection.END, 0.4f),
                MotionPreset.Scale(0.6f),
            )
        val out = presetFrame(all, 0f)
        assertEquals(0f, out.alpha)
        assertEquals(0f, out.sizeFraction)
        assertEquals(0.4f, out.offsetFraction)
        assertEquals(0.6f, out.scale)
        val shown = presetFrame(all, 1f)
        assertEquals(1f, shown.alpha)
        assertEquals(1f, shown.sizeFraction)
        assertEquals(0f, shown.offsetFraction)
        assertEquals(1f, shown.scale)
        assertEquals(0.5f, presetFrame(all, 0.5f).alpha)
        // No preset, no change.
        val none = presetFrame(emptyList(), 0f)
        assertEquals(1f, none.alpha)
        assertEquals(1f, none.scale)
        assertEquals(0f, none.offsetFraction)
        assertEquals(1f, none.sizeFraction)
    }

    @Test
    fun aRepeatedIdGetsOneKeyPerPlacement() {
        assertEquals(
            listOf(ChildKey("a", 0), ChildKey("a", 1), ChildKey("b", 0)),
            childKeys(listOf("a", "a", "b")),
        )
    }

    private fun keys(vararg ids: String) = childKeys(ids.toList())

    @Test
    fun aMiddleLeaverKeepsItsIndex() {
        val before = keys("a", "b", "c")
        val live = keys("a", "c")
        assertEquals(before, displayOrder(before, live, setOf(ChildKey("b", 0))))
    }

    @Test
    fun anEnteringKeyIsPlacedWhereTheListPutsIt() {
        val before = keys("a", "c")
        val live = keys("a", "b", "c")
        assertEquals(live, displayOrder(before, live, emptySet()))
        assertEquals(keys("x", "a", "c"), displayOrder(before, keys("x", "a", "c"), emptySet()))
    }

    @Test
    fun aLeaverAmongEntersKeepsItsPlace() {
        val before = keys("a", "b", "c")
        val live = keys("a", "n", "c")
        assertEquals(
            keys("a", "b", "n", "c"),
            displayOrder(before, live, setOf(ChildKey("b", 0))),
        )
    }

    @Test
    fun aKeyThatIsLiveAndLeavingIsLive() {
        val before = keys("a", "b")
        val live = keys("a", "b")
        assertEquals(live, displayOrder(before, live, setOf(ChildKey("b", 0))))
    }

    @Test
    fun aLeavingKeyThatIsNotInThePreviousListIsNotShown() {
        assertEquals(
            keys("a"),
            displayOrder(keys("a"), keys("a"), setOf(ChildKey("z", 0))),
        )
    }

    @Test
    fun aReorderedLiveListShowsEachKeyOnce() {
        val before = keys("a", "b", "c")
        val live = keys("c", "a", "b")
        assertEquals(live, displayOrder(before, live, emptySet()))
    }

    @Test
    fun fiveThousandKeysAreOrderedInLinearTime() {
        val n = 5_000
        val before = childKeys(List(n) { "id${it % 1000}" })
        // Every second key leaves, and as many new ones enter.
        val live = before.filterIndexed { i, _ -> i % 2 == 0 } + childKeys(List(n / 2) { "new$it" })
        val leaving = before.filterIndexed { i, _ -> i % 2 == 1 }.toSet()
        var steps = 0
        val shown = displayOrder(before, live, leaving) { steps++ }
        assertEquals(live.size + leaving.size, shown.size)
        assertEquals(shown.size, shown.toSet().size)
        assertTrue(steps < 4 * n, "$steps steps for $n keys")
    }

    @Test
    fun theThirtyThirdKeyOfASlotPoolOfThirtyTwoGetsNoLease() {
        val slots = MotionSlots(MAX_CHILD_MOTIONS)
        val leases = (1..MAX_CHILD_MOTIONS).map { assertNotNull(slots.acquire(Any())) }
        assertEquals(MAX_CHILD_MOTIONS, slots.running)
        assertNull(slots.acquire(Any()))
        leases.first().release()
        assertNotNull(slots.acquire(Any()))
    }

    @Test
    fun oneKeyAcquiredTwiceTakesOneSlot() {
        val slots = MotionSlots(2)
        val key = Any()
        val first = assertNotNull(slots.acquire(key))
        val second = assertNotNull(slots.acquire(key))
        assertEquals(1, slots.running)
        first.release()
        assertEquals(1, slots.running)
        second.release()
        assertEquals(0, slots.running)
        assertTrue(slots.clocks.isEmpty())
    }

    @Test
    fun aLeaseReleasedTwiceFreesItsSlotOnce() {
        val slots = MotionSlots(2)
        val key = Any()
        val lease = assertNotNull(slots.acquire(key))
        val other = assertNotNull(slots.acquire(key))
        lease.release()
        lease.release()
        assertEquals(1, slots.running, "the other lease still holds the slot")
        other.release()
        assertEquals(0, slots.running)
    }

    @Test
    fun theStatePoolAndTheChildPoolAreIndependent() {
        val state = SurfaceState("s", null)
        val key = Any()
        assertNotNull(state.stateMotionSlots.acquire(key))
        assertEquals(1, state.stateMotionSlots.running)
        assertEquals(0, state.childMotionSlots.running)
        assertEquals(MAX_STATE_ANIMATIONS, state.stateMotionSlots.limit)
        assertEquals(MAX_CHILD_MOTIONS, state.childMotionSlots.limit)
        assertNotNull(state.childMotionSlots.acquire(key))
        assertEquals(1, state.childMotionSlots.running)
        assertEquals(1, state.runningStateAnimations)
    }

    private val tree =
        JsonObject(
            mapOf(
                "user" to JsonObject(mapOf("name" to JsonPrimitive("Ada"))),
                "items" to JsonArray(listOf(JsonPrimitive("x"), JsonPrimitive("y"))),
            )
        )

    @Test
    fun readFrozenWalksNestedArrayAndMissingPointers() {
        assertEquals(JsonPrimitive("Ada"), DataModel.readFrozen(tree, "/user/name"))
        assertEquals(JsonPrimitive("y"), DataModel.readFrozen(tree, "/items/1"))
        assertNull(DataModel.readFrozen(tree, "/items/2"))
        assertNull(DataModel.readFrozen(tree, "/user/age"))
        assertNull(DataModel.readFrozen(tree, "/user/name/first"))
        assertSame(tree, DataModel.readFrozen(tree, ""))
        assertSame(tree, DataModel.readFrozen(tree, "/"))
    }

    private fun invocation(name: String = "lookup") =
        FunctionInvocation(name, null, JsonObject(emptyMap()))

    @Test
    fun peekReturnsASitesAnswerAndCreatesNoSiteAndStartsNoCall() {
        val values = AgentCallValues()
        var started = 0
        val answer = JsonPrimitive("A")
        assertEquals(
            answer,
            values.read("site", invocation(), Any()) {
                started++
                CompletableDeferred(FunctionResult.Value(answer))
            },
        )
        assertEquals(1, started)

        assertEquals(answer, values.peek("site"))
        assertNull(values.peek("never-read"))
        // No site was created by the peek: a first read of that key still starts its call (of an
        // invocation the surface's cache does not hold).
        assertEquals(
            answer,
            values.read("never-read", invocation("other"), Any()) {
                started++
                CompletableDeferred(FunctionResult.Value(answer))
            },
        )
        assertEquals(2, started, "only the two reads started a call, the peeks started none")
    }
}
