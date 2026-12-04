package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.MotionEnterExit
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMotion

// Choosing and resolving the motion spec of one state change (RFC-0006 §6.2, §6.1 Defaults, §6.7).
// Pure: nothing here animates or composes.

/**
 * How one state change plays: a timed curve or a spring (RFC-0006 MD-2).
 *
 * [Invariant] Built only by [stepFor], with values inside the MD-7 bounds: a [Timed] is 1..1000 ms
 * with a four-number curve, a [Spring] has `dampingRatio` 0.5..1.0 and `stiffness` 200..10000.
 */
internal sealed interface MotionStep {
    /** A tween of [millis] along the cubic-Bezier [cubic] (`x1, y1, x2, y2`). */
    data class Timed(val millis: Int, val cubic: List<Float>) : MotionStep

    /** A spring with Compose `spring()` parameters. */
    data class Spring(val dampingRatio: Float, val stiffness: Float) : MotionStep
}

/**
 * The step MD-2 picks for [component] when its active states go from [before] to [after], or null
 * when the change snaps.
 *
 * [Invariant] One step per change: the latest changed state in [SDUI_STATE_PRECEDENCE] decides, its
 * `states` entry first, else the component's `transition`, else [ThemeMotion.defaultTransition].
 * [Invariant] A change with no changed state, no declared transition, or a resolved duration of 0
 * ms is null. [Invariant] When the changed states hold `disabled`, `error` or `focused` (RFC-0006
 * MD-7): a tween is clamped to 200 ms, and a spring becomes a 200 ms tween on the Material 3
 * `standard` curve, never the theme's own `standard` token. [Invariant] Never throws: a token name
 * the theme does not define takes the Material 3 value of that name, else the kind default, with
 * one diagnostic that names the kind and no value.
 */
internal fun ThemeMotion.stepFor(
    component: String,
    before: Set<SduiState>,
    after: Set<SduiState>,
): MotionStep? {
    val changed = (before - after) + (after - before)
    val latest = changed.maxByOrNull { SDUI_STATE_PRECEDENCE.indexOf(it) } ?: return null
    val spec = components[component]
    val transition =
        spec?.states?.get(latest) ?: spec?.transition ?: defaultTransition ?: return null
    val step = resolveTransition(transition)
    if (changed.none { it in FAST_STATES }) return step.snapIfInstant()
    return step.clampedToFastState().snapIfInstant()
}

/**
 * The step an enter or exit of a child with [states] plays for [spec], or null when it snaps.
 *
 * [Invariant] [spec]'s transition resolves as in [stepFor] (a token the theme does not define takes
 * the Material 3 value, else the kind default). [Invariant] A child whose [states] hold `disabled`
 * or `error` plays at most 200 ms, and a spring there is a 200 ms tween on the Material 3
 * `standard` curve (RFC-0006 MD-7); any other state keeps the resolved duration. A resolved
 * duration of 0 ms is null. Never throws.
 */
internal fun ThemeMotion.enterExitStep(spec: MotionEnterExit, states: Set<SduiState>): MotionStep? {
    val step = resolveTransition(spec.transition)
    return (if (states.any { it in FAST_STATES }) step.clampedToFastState() else step)
        .snapIfInstant()
}

/**
 * The presets of this enter or exit as a child list may play them: distinct, at most 3, a slide
 * distance in 0..1 and a scale in 0.5..1 with a value that is no number taking 0.5.
 *
 * [Invariant] Decoding clamps these already; this repeats the bounds for a Kotlin-built theme
 * (RFC-0006 MD-7). `Expand` and `Shrink` are kept as written: both mean the size preset, in an
 * enter and in an exit. [Invariant] With [reduced] (RFC-0006 MD-6) a non-empty list is `[Fade]`,
 * whatever it held, so a child never moves; an empty list stays empty, so no fade is added that the
 * theme never declared.
 */
internal fun MotionEnterExit.safePresets(reduced: Boolean = false): List<MotionPreset> =
    if (reduced) {
        if (presets.isEmpty()) emptyList() else listOf(MotionPreset.Fade)
    } else {
        presets
            .map {
                when (it) {
                    is MotionPreset.Slide ->
                        it.copy(
                            distance =
                                if (it.distance.isNaN()) 0.5f else it.distance.coerceIn(0f, 1f)
                        )
                    is MotionPreset.Scale ->
                        MotionPreset.Scale(
                            if (it.value.isNaN()) 0.5f else it.value.coerceIn(0.5f, 1f)
                        )
                    else -> it
                }
            }
            .distinct()
            .take(MAX_ENTER_EXIT_PRESETS)
    }

private const val MAX_ENTER_EXIT_PRESETS = 3

/** Whether a state change of [component] can pick a step at all: it has a declared transition. */
internal fun ThemeMotion.hasTransitionFor(component: String): Boolean {
    if (defaultTransition != null) return true
    val spec = components[component] ?: return false
    return spec.transition != null || spec.states.isNotEmpty()
}

private fun MotionStep.clampedToFastState(): MotionStep =
    when (this) {
        is MotionStep.Timed -> copy(millis = minOf(millis, FAST_STATE_MILLIS))
        is MotionStep.Spring -> MotionStep.Timed(FAST_STATE_MILLIS, M3_STANDARD_CUBIC)
    }

private fun MotionStep.snapIfInstant(): MotionStep? =
    if (this is MotionStep.Timed && millis <= 0) null else this

private val FAST_STATES = setOf(SduiState.DISABLED, SduiState.ERROR, SduiState.FOCUSED)
private const val FAST_STATE_MILLIS = 200

private fun ThemeMotion.resolveTransition(transition: MotionTransition): MotionStep {
    val springName = transition.spring
    if (springName != null) {
        val token = resolveSpringToken(springName, 0, mutableSetOf())
        val damping = token?.dampingRatio
        val stiffness = token?.stiffness
        if (damping != null && stiffness != null) return MotionStep.Spring(damping, stiffness)
        M3_SPRINGS[springName]?.let {
            return it
        }
        reportMotionDefault("spring")
        return MotionStep.Spring(KIND_DEFAULT_DAMPING, KIND_DEFAULT_STIFFNESS)
    }
    val durationName = transition.duration
    var millis = durationName?.let { resolveDurationToken(it, 0, mutableSetOf())?.millis }
    if (millis == null) millis = durationName?.let { M3_DURATIONS[it] }
    if (millis == null) {
        reportMotionDefault("duration")
        millis = 0
    }
    val easingName = transition.easing
    var cubic = easingName?.let { resolveEasingToken(it, 0, mutableSetOf())?.cubic }
    if (cubic == null) cubic = easingName?.let { M3_EASINGS[it] }
    if (cubic == null) {
        if (easingName != null) reportMotionDefault("easing")
        cubic = LINEAR
    }
    return MotionStep.Timed(millis, cubic)
}

private fun reportMotionDefault(kind: String) =
    SduiDiagnostics.reportOnce(
        "AnySDUI: a theme motion $kind token is not defined; the default $kind is used"
    )

// The runtime's own kind defaults (RFC-0006 §6.1 Defaults). anysdui-validation holds the same
// numbers, but internally, so they are repeated here.
private val LINEAR = listOf(0f, 0f, 1f, 1f)
private const val KIND_DEFAULT_DAMPING = 1.0f
private const val KIND_DEFAULT_STIFFNESS = 1500f

/** The Material 3 `standard` easing, `[0.2, 0, 0, 1]` (RFC-0006 §4.2). */
internal val M3_STANDARD_CUBIC = listOf(0.2f, 0f, 0f, 1f)

private val M3_DURATIONS: Map<String, Int> =
    mapOf(
        "short1" to 50,
        "short2" to 100,
        "short3" to 150,
        "short4" to 200,
        "medium1" to 250,
        "medium2" to 300,
        "medium3" to 350,
        "medium4" to 400,
        "long1" to 450,
        "long2" to 500,
        "long3" to 550,
        "long4" to 600,
        "extraLong1" to 700,
        "extraLong2" to 800,
        "extraLong3" to 900,
        "extraLong4" to 1000,
    )

private val M3_EASINGS: Map<String, List<Float>> =
    mapOf(
        "emphasized" to listOf(0.2f, 0f, 0f, 1f),
        "emphasizedAccelerate" to listOf(0.3f, 0f, 0.8f, 0.15f),
        "emphasizedDecelerate" to listOf(0.05f, 0.7f, 0.1f, 1f),
        "standard" to M3_STANDARD_CUBIC,
        "standardAccelerate" to listOf(0.3f, 0f, 1f, 1f),
        "standardDecelerate" to listOf(0f, 0f, 0f, 1f),
        "legacy" to listOf(0.4f, 0f, 0.2f, 1f),
        "legacyAccelerate" to listOf(0.4f, 0f, 1f, 1f),
        "legacyDecelerate" to listOf(0f, 0f, 0.2f, 1f),
        "linear" to LINEAR,
    )

private val M3_SPRINGS: Map<String, MotionStep.Spring> =
    mapOf(
        "defaultSpatial" to MotionStep.Spring(0.9f, 700f),
        "fastSpatial" to MotionStep.Spring(0.9f, 1400f),
        "slowSpatial" to MotionStep.Spring(0.9f, 300f),
        "defaultEffects" to MotionStep.Spring(1.0f, 1600f),
        "fastEffects" to MotionStep.Spring(1.0f, 3800f),
        "slowEffects" to MotionStep.Spring(1.0f, 800f),
    )
