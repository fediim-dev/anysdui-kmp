package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.SduiState

// ThemeSpec.motion (RFC-0006 §6.1, §6.2, §6.5, §6.7, §6.8): the data model, the merge and the
// clamping resolvers. Decoding and encoding are in ThemeMotionCodec.kt. Nothing here animates.

/**
 * Motion tokens and per-component transitions of a theme; `ThemeSpec.motion` (RFC-0006 MD-1).
 *
 * [Invariant] Pure data; nothing here animates. [Invariant] Decoded values are clamped to the MD-7
 * bounds, and the token resolvers clamp Kotlin-built tokens too. Preset fields (`Slide.distance`,
 * `Scale.value`) of a Kotlin-built value are not clamped here: their consumer (MOT-03) must.
 * [Recipe] A 100 ms duration and a transition that uses it
 *
 * ```kotlin
 * val motion = ThemeMotion(
 *     durations = mapOf("short2" to MotionDurationToken(millis = 100)),
 *     defaultTransition = MotionTransition(duration = "short2"),
 * )
 * ```
 */
data class ThemeMotion(
    val durations: Map<String, MotionDurationToken> = emptyMap(),
    val easings: Map<String, MotionEasingToken> = emptyMap(),
    val springs: Map<String, MotionSpringToken> = emptyMap(),
    val defaultTransition: MotionTransition? = null,
    val components: Map<String, MotionComponentSpec> = emptyMap(),
) {
    /**
     * Combines this host motion with the overriding [other] agent motion (RFC-0006 §6.8).
     *
     * [Invariant] Tokens in [other] replace this instance's per name. [Invariant]
     * [defaultTransition] is [other]'s when it sets one. [Invariant] Per component, [other]'s
     * `transition`, `enter` and `exit` replace this instance's when set, and `states` merge per
     * state.
     */
    fun mergeWith(other: ThemeMotion?): ThemeMotion {
        if (other == null) return this
        val mergedComponents = components.toMutableMap()
        for ((name, theirs) in other.components) {
            val mine = mergedComponents[name]
            mergedComponents[name] =
                if (mine == null) theirs
                else
                    MotionComponentSpec(
                        transition = theirs.transition ?: mine.transition,
                        states = mine.states + theirs.states,
                        enter = theirs.enter ?: mine.enter,
                        exit = theirs.exit ?: mine.exit,
                    )
        }
        return ThemeMotion(
            durations = durations + other.durations,
            easings = easings + other.easings,
            springs = springs + other.springs,
            defaultTransition = other.defaultTransition ?: defaultTransition,
            components = mergedComponents,
        )
    }

    /**
     * The duration token the alias chain from [name] ends at, clamped to 0..1000 ms, or null for an
     * unknown name, a cycle or more than [ThemeSpec.MAX_ALIAS_HOPS] hops; start with `hops = 0` and
     * an empty [visited].
     */
    @AnysduiInternalApi
    fun resolveDurationToken(
        name: String,
        hops: Int,
        visited: MutableSet<String>,
    ): MotionDurationToken? {
        if (hops > ThemeSpec.MAX_ALIAS_HOPS || !visited.add(name)) return null
        val entry = durations[name] ?: return null
        if (entry.ref != null) return resolveDurationToken(entry.ref, hops + 1, visited)
        return MotionDurationToken(millis = clampDurationMillis(entry.millis))
    }

    /**
     * The easing token the alias chain from [name] ends at, with four control points clamped to the
     * MD-7 ranges (linear when it has none usable), or null for an unknown name, a cycle or more
     * than [ThemeSpec.MAX_ALIAS_HOPS] hops; start with `hops = 0` and an empty [visited].
     */
    @AnysduiInternalApi
    fun resolveEasingToken(
        name: String,
        hops: Int,
        visited: MutableSet<String>,
    ): MotionEasingToken? {
        if (hops > ThemeSpec.MAX_ALIAS_HOPS || !visited.add(name)) return null
        val entry = easings[name] ?: return null
        if (entry.ref != null) return resolveEasingToken(entry.ref, hops + 1, visited)
        return MotionEasingToken(cubic = clampCubic(entry.cubic))
    }

    /**
     * The spring token the alias chain from [name] ends at, with `dampingRatio` in 0.5..1.0 and
     * `stiffness` in 200..10000 (the kind defaults when unset), or null for an unknown name, a
     * cycle or more than [ThemeSpec.MAX_ALIAS_HOPS] hops; start with `hops = 0` and an empty
     * [visited].
     */
    @AnysduiInternalApi
    fun resolveSpringToken(
        name: String,
        hops: Int,
        visited: MutableSet<String>,
    ): MotionSpringToken? {
        if (hops > ThemeSpec.MAX_ALIAS_HOPS || !visited.add(name)) return null
        val entry = springs[name] ?: return null
        if (entry.ref != null) return resolveSpringToken(entry.ref, hops + 1, visited)
        return MotionSpringToken(
            dampingRatio = clampSpringDamping(entry.dampingRatio),
            stiffness = clampSpringStiffness(entry.stiffness),
        )
    }
}

/** A duration in whole milliseconds, or an alias to another duration token via [ref]. */
data class MotionDurationToken(val millis: Int? = null, val ref: String? = null)

/** A cubic-Bezier easing as `[x1, y1, x2, y2]`, or an alias to another easing token via [ref]. */
data class MotionEasingToken(val cubic: List<Float>? = null, val ref: String? = null)

/** A spring (Compose `spring()` parameters), or an alias to another spring token via [ref]. */
data class MotionSpringToken(
    val dampingRatio: Float? = null,
    val stiffness: Float? = null,
    val ref: String? = null,
)

/**
 * A transition spec that names tokens: [duration] with an optional [easing], or [spring] alone.
 * Token names that are not defined are not an error (RFC-0006 §6.1 Defaults).
 */
data class MotionTransition(
    val duration: String? = null,
    val easing: String? = null,
    val spring: String? = null,
)

/**
 * The motion of one component type: [transition] for a state change, [states] per state that
 * overrides it, and [enter] and [exit] for children.
 */
data class MotionComponentSpec(
    val transition: MotionTransition? = null,
    val states: Map<SduiState, MotionTransition> = emptyMap(),
    val enter: MotionEnterExit? = null,
    val exit: MotionEnterExit? = null,
)

/**
 * The enter or exit of a child: 1 to 3 distinct [presets] played with [transition].
 *
 * [Invariant] In decoded values `Expand` appears only in an enter, `Shrink` only in an exit; a
 * Kotlin-built value is not checked.
 */
data class MotionEnterExit(val presets: List<MotionPreset>, val transition: MotionTransition)

/** A closed set of enter and exit presets (RFC-0006 §6.5). */
sealed interface MotionPreset {
    data object Fade : MotionPreset

    data object Expand : MotionPreset

    data object Shrink : MotionPreset

    /** [distance] is a fraction, 0..1, of the child's size. */
    data class Slide(val direction: SlideDirection, val distance: Float) : MotionPreset

    /** [value] is `from` in an enter and `to` in an exit, 0.5..1.0. */
    data class Scale(val value: Float) : MotionPreset
}

/** Where a `slide` preset moves from (enter) or to (exit). */
enum class SlideDirection(val wireName: String) {
    UP("up"),
    DOWN("down"),
    START("start"),
    END("end");

    companion object {
        fun fromWireName(name: String?): SlideDirection? = entries.firstOrNull {
            it.wireName == name
        }
    }
}

internal const val MAX_MOTION_TOKENS_PER_KIND = 64
internal const val MAX_MOTION_COMPONENTS = 64
internal const val MAX_MOTION_PRESETS = 3
internal const val MOTION_DURATION_MAX_MS = 1000.0
internal val LINEAR_CUBIC: List<Float> = listOf(0f, 0f, 1f, 1f)
internal const val DEFAULT_SPRING_DAMPING = 1.0f
internal const val DEFAULT_SPRING_STIFFNESS = 1500f

internal fun clampDurationMillis(millis: Int?): Int = (millis ?: 0).coerceIn(0, 1000)

internal fun clampCubic(cubic: List<Float>?): List<Float> {
    if (cubic == null || cubic.size != 4 || cubic.any { !it.isFinite() }) return LINEAR_CUBIC
    return listOf(
        cubic[0].coerceIn(0f, 1f),
        cubic[1].coerceIn(-0.5f, 1.5f),
        cubic[2].coerceIn(0f, 1f),
        cubic[3].coerceIn(-0.5f, 1.5f),
    )
}

internal fun clampSpringDamping(value: Float?): Float =
    (value?.takeIf { it.isFinite() } ?: DEFAULT_SPRING_DAMPING).coerceIn(0.5f, 1.0f)

internal fun clampSpringStiffness(value: Float?): Float =
    (value?.takeIf { it.isFinite() } ?: DEFAULT_SPRING_STIFFNESS).coerceIn(200f, 10000f)
