package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.MotionComponentSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEasingToken
import dev.fediim.anysdui.validation.MotionSpringToken
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMotion
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MotionSpecsTest {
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

    private fun motion(
        defaultTransition: MotionTransition? = null,
        transition: MotionTransition? = null,
        states: Map<SduiState, MotionTransition> = emptyMap(),
        durations: Map<String, MotionDurationToken> = emptyMap(),
        springs: Map<String, MotionSpringToken> = emptyMap(),
    ) =
        ThemeMotion(
            durations = durations,
            springs = springs,
            defaultTransition = defaultTransition,
            components = mapOf("DsButton" to MotionComponentSpec(transition, states)),
        )

    private val tokens =
        mapOf(
            "short2" to MotionDurationToken(millis = 100),
            "long2" to MotionDurationToken(millis = 500),
            "zero" to MotionDurationToken(millis = 0),
        )

    @Test
    fun pressingAHoveredNodeUsesThePressedEntry() {
        val m =
            motion(
                transition = MotionTransition("short2", "linear"),
                states =
                    mapOf(
                        SduiState.PRESSED to
                            MotionTransition(duration = "long2", easing = "standard"),
                        SduiState.HOVERED to MotionTransition(duration = "short2"),
                    ),
                durations = tokens,
            )
        val step =
            m.stepFor(
                "DsButton",
                setOf(SduiState.HOVERED),
                setOf(SduiState.HOVERED, SduiState.PRESSED),
            )
        assertEquals(MotionStep.Timed(500, standard), step)
    }

    @Test
    fun theLatestChangedStateInPrecedenceDecidesWhenSeveralFlipTogether() {
        val m =
            motion(
                states =
                    mapOf(
                        SduiState.HOVERED to MotionTransition(duration = "short2"),
                        SduiState.PRESSED to MotionTransition(duration = "long2"),
                    ),
                durations = tokens,
            )
        val step = m.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED, SduiState.PRESSED))
        assertEquals(500, (step as MotionStep.Timed).millis)
    }

    @Test
    fun disablingUsesTheDisabledEntry() {
        val m =
            motion(
                transition = MotionTransition("long2"),
                states = mapOf(SduiState.DISABLED to MotionTransition("short2", "standard")),
                durations = tokens,
            )
        assertEquals(
            MotionStep.Timed(100, standard),
            m.stepFor("DsButton", emptySet(), setOf(SduiState.DISABLED)),
        )
    }

    @Test
    fun aChangeWithoutAStatesEntryUsesTheComponentTransitionThenTheDefaultThenNull() {
        val m =
            ThemeMotion(
                durations = tokens,
                defaultTransition = MotionTransition("long2"),
                components =
                    mapOf(
                        "DsButton" to MotionComponentSpec(transition = MotionTransition("short2"))
                    ),
            )
        val hover = setOf(SduiState.HOVERED)
        assertEquals(MotionStep.Timed(100, linear), m.stepFor("DsButton", emptySet(), hover))
        assertEquals(MotionStep.Timed(500, linear), m.stepFor("DsCard", emptySet(), hover))
        assertNull(ThemeMotion(durations = tokens).stepFor("DsCard", emptySet(), hover))
        assertNull(m.stepFor("DsButton", hover, hover))
    }

    @Test
    fun anUndefinedTokenTakesTheMaterialValueOfTheSameName() {
        val m = motion(transition = MotionTransition(duration = "short2", easing = "emphasized"))
        assertEquals(
            MotionStep.Timed(100, standard),
            m.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED)),
        )
        val spring = motion(transition = MotionTransition(spring = "fastEffects"))
        assertEquals(
            MotionStep.Spring(1.0f, 3800f),
            spring.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED)),
        )
        assertEquals(emptyList(), diagnostics)
    }

    @Test
    fun aThemeTokenWinsOverTheMaterialValue() {
        val m =
            motion(
                transition = MotionTransition(spring = "fastEffects"),
                springs = mapOf("fastEffects" to MotionSpringToken(0.75f, 400f)),
            )
        assertEquals(
            MotionStep.Spring(0.75f, 400f),
            m.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED)),
        )
    }

    @Test
    fun anUnknownNameTakesTheKindDefaultAndReportsOnce() {
        val spring = motion(transition = MotionTransition(spring = "madeUp"))
        repeat(3) {
            assertEquals(
                MotionStep.Spring(1.0f, 1500f),
                spring.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED)),
            )
        }
        assertEquals(1, diagnostics.size)
        assertEquals(false, diagnostics.single().contains("madeUp"))

        val duration = motion(transition = MotionTransition(duration = "madeUp2"))
        assertNull(duration.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED)))
        assertNull(duration.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED)))
        assertEquals(2, diagnostics.size)
    }

    @Test
    fun anUnknownEasingIsLinear() {
        val m = motion(transition = MotionTransition(duration = "long1", easing = "madeUp3"))
        assertEquals(
            MotionStep.Timed(450, linear),
            m.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED)),
        )
    }

    @Test
    fun intoAndOutOfDisabledErrorAndFocusedATweenIsAtMost200Ms() {
        val m =
            motion(
                transition = MotionTransition("long2", "emphasizedDecelerate"),
                durations = tokens,
            )
        for (state in listOf(SduiState.DISABLED, SduiState.ERROR, SduiState.FOCUSED)) {
            val into = m.stepFor("DsButton", emptySet(), setOf(state, SduiState.HOVERED))
            val out = m.stepFor("DsButton", setOf(state), emptySet())
            assertEquals(200, (into as MotionStep.Timed).millis, "into $state")
            assertEquals(200, (out as MotionStep.Timed).millis, "out of $state")
            assertEquals(listOf(0.05f, 0.7f, 0.1f, 1f), into.cubic)
        }
        val hover = m.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED))
        assertEquals(500, (hover as MotionStep.Timed).millis)
    }

    @Test
    fun aShortTweenIntoDisabledIsKept() {
        val m = motion(transition = MotionTransition("short2"), durations = tokens)
        assertEquals(
            100,
            (m.stepFor("DsButton", emptySet(), setOf(SduiState.DISABLED)) as MotionStep.Timed)
                .millis,
        )
    }

    @Test
    fun aSpringIntoOrOutOfDisabledErrorOrFocusedIsA200MsStandardTween() {
        val m = motion(transition = MotionTransition(spring = "slowSpatial"))
        for (state in listOf(SduiState.DISABLED, SduiState.ERROR, SduiState.FOCUSED)) {
            assertEquals(
                MotionStep.Timed(200, standard),
                m.stepFor("DsButton", emptySet(), setOf(state)),
            )
            assertEquals(
                MotionStep.Timed(200, standard),
                m.stepFor("DsButton", setOf(state), emptySet()),
            )
        }
        assertEquals(
            MotionStep.Spring(0.9f, 300f),
            m.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED)),
        )
    }

    @Test
    fun theStandardCurveOfTheClampIsNotTheThemesToken() {
        val m =
            ThemeMotion(
                easings =
                    mapOf("standard" to MotionEasingToken(cubic = listOf(0.9f, 0f, 0.9f, 1f))),
                springs = mapOf("s" to MotionSpringToken(0.5f, 200f)),
                defaultTransition = MotionTransition(spring = "s"),
            )
        assertEquals(
            MotionStep.Timed(200, standard),
            m.stepFor("DsButton", emptySet(), setOf(SduiState.FOCUSED)),
        )
    }

    @Test
    fun aZeroMillisecondChangeSnapsAlsoIntoDisabled() {
        val m = motion(transition = MotionTransition("zero"), durations = tokens)
        assertNull(m.stepFor("DsButton", emptySet(), setOf(SduiState.HOVERED)))
        assertNull(m.stepFor("DsButton", emptySet(), setOf(SduiState.DISABLED)))
    }
}
