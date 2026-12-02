package dev.fediim.anysdui.runtime

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext

// The clock of a state transition (RFC-0006 MD-2, MD-7): one normalised 0..1 progress per run,
// stepped by the frame clock, and the per-surface count of animating placements.

/** Nothing a theme starts runs longer than this, on the wall clock (RFC-0006 MD-7). */
private const val MAX_RUN_NANOS = 1_000_000_000L

/**
 * A spring counts as moved when the normalised value is within this of its target: small enough
 * that the softest allowed spring (0.5 / 200) is still moving after one second.
 */
private const val SPRING_THRESHOLD = 1e-4f

/**
 * A pool of at most [limit] placements that animate at once (RFC-0006 MD-7).
 *
 * [Invariant] A placement counts once however many clocks it runs, keyed by [acquire]'s key, the
 * placement's identity and never the node's id: one id placed many times takes one slot per
 * placement, so repeating an id cannot make the bound cheaper. Used on the composing thread only.
 */
internal class MotionSlots(val limit: Int) {
    /** The running clocks of each animating placement. */
    internal val clocks = mutableMapOf<Any, Int>()

    /** How many placements hold a slot now, at most [limit]. */
    var running: Int = 0
        internal set

    /**
     * A lease for the placement under [key], or null when it would need a slot and [limit]
     * placements already hold one. A placement that already runs a clock takes no further slot.
     */
    fun acquire(key: Any): ClockLease? {
        val held = clocks[key] ?: 0
        if (held == 0) {
            if (running >= limit) return null
            running++
        }
        clocks[key] = held + 1
        return ClockLease(this, key)
    }
}

/**
 * One placement's hold on a slot of a [MotionSlots] pool.
 *
 * [Invariant] [release] is idempotent. The slot is the placement's, not the clock's: it is freed
 * when the placement's last lease is released.
 */
internal class ClockLease(private val slots: MotionSlots, private val key: Any) {
    private var held = true

    /** Whether [release] has been called. */
    val released: Boolean
        get() = !held

    fun release() {
        if (!held) return
        held = false
        val left = (slots.clocks[key] ?: 1) - 1
        if (left > 0) {
            slots.clocks[key] = left
        } else {
            slots.clocks.remove(key)
            slots.running = (slots.running - 1).coerceAtLeast(0)
        }
    }
}

/**
 * Takes a lease for the placement under [key] from the state-transition pool, or returns null when
 * the placement would need a slot and [MAX_STATE_ANIMATIONS] placements already animate; the caller
 * then snaps.
 *
 * [Invariant] [key] is the placement's identity, not the node's id (see [MotionSlots]).
 */
internal fun SurfaceState.acquireClock(key: Any): ClockLease? = stateMotionSlots.acquire(key)

/**
 * One running transition: the progress of [step] on an effects clock and on a spatial clock, and
 * the lease that counts it.
 *
 * [Invariant] The spatial clock is stepped only when [spatialNeeded], so a run of colours alone
 * ends with its critically damped effects clock and not with the slower spring.
 *
 * [Invariant] A run is a `RememberObserver` when remembered by [PlayMotion]: its lease is released
 * when the run is forgotten or its composition is abandoned, so a pass that is discarded gives the
 * slot back. [released] tells the next pass not to use such a run.
 *
 * [Invariant] [effects] is always in 0..1 and its spring is critically damped. [spatial] is the
 * curve's raw output, which a spring or an easing carries past 0..1; whoever reads it applies the
 * field's domain clamp. [Invariant] [finished] turns true in the frame that writes the
 * final 1. [Invariant] With [snapSpatial] (reduced motion, RFC-0006 MD-6) [spatial] is 1 from the
 * first frame, so a spatial field shows its target at once while [effects] plays.
 */
internal class MotionRun(
    val step: MotionStep,
    private val lease: ClockLease,
    private val spatialNeeded: Boolean,
    snapSpatial: Boolean = false,
) : RememberObserver {
    val effects = mutableFloatStateOf(0f)
    val spatial = mutableFloatStateOf(if (snapSpatial) 1f else 0f)
    var finished by mutableStateOf(false)
        private set

    /** Whether the lease was given back: the run was forgotten, abandoned or has ended. */
    val released: Boolean
        get() = lease.released

    fun release() = lease.release()

    override fun onRemembered() = Unit

    override fun onForgotten() = release()

    override fun onAbandoned() = release()

    /**
     * Steps this run with the frame clock until it ends, then releases its lease.
     *
     * [Invariant] Play time is wall time divided by the [MotionDurationScale] (0 ends it at once);
     * the run is forced to 1 once one second of wall time has passed since its first frame.
     * [Invariant] Never throws but a cancellation: a failure of the animation ends the run at 1.
     */
    suspend fun play() {
        try {
            val effectsAnimation = animation(effects = true)
            val spatialAnimation = animation(effects = false)
            val scale = currentCoroutineContext()[MotionDurationScale]
            var startNanos = Long.MIN_VALUE
            var lastNanos = 0L
            var playNanos = 0L
            var done = false
            while (!done) {
                done = withFrameNanos { now ->
                    if (startNanos == Long.MIN_VALUE) {
                        startNanos = now
                        lastNanos = now
                    }
                    val factor = scale?.scaleFactor ?: 1f
                    // A scale that is not a finite number above 0 ends the run, as 0 does.
                    if (!factor.isFinite() || factor <= 0f || now - startNanos >= MAX_RUN_NANOS) {
                        finish()
                        return@withFrameNanos true
                    }
                    // Saturating: a tiny scale divides a frame into more than a Long holds.
                    val step = maxOf(0.0, (now - lastNanos) / factor.toDouble())
                    playNanos =
                        if (step >= (Long.MAX_VALUE - playNanos).toDouble()) Long.MAX_VALUE
                        else playNanos + step.toLong()
                    lastNanos = now
                    val atEnd = effectsAnimation.isFinishedFromNanos(playNanos)
                    val spatialAtEnd =
                        !spatialNeeded || spatialAnimation.isFinishedFromNanos(playNanos)
                    val effectsValue =
                        if (atEnd) 1f else effectsAnimation.getValueFromNanos(playNanos)
                    val spatialValue =
                        if (spatialAtEnd) 1f else spatialAnimation.getValueFromNanos(playNanos)
                    // A value that is not a number is the end value, never a NaN a reader mixes.
                    effects.floatValue =
                        if (effectsValue.isFinite()) effectsValue.coerceIn(0f, 1f) else 1f
                    spatial.floatValue = if (spatialValue.isFinite()) spatialValue else 1f
                    if (atEnd && spatialAtEnd) finish()
                    atEnd && spatialAtEnd
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            finish()
        } finally {
            release()
        }
    }

    private fun finish() {
        effects.floatValue = 1f
        spatial.floatValue = 1f
        finished = true
    }

    private fun animation(effects: Boolean): TargetBasedAnimation<Float, *> {
        val spec =
            when (step) {
                is MotionStep.Timed -> {
                    val c = step.cubic
                    tween<Float>(step.millis, easing = CubicBezierEasing(c[0], c[1], c[2], c[3]))
                }
                is MotionStep.Spring ->
                    spring<Float>(
                        dampingRatio = if (effects) 1f else step.dampingRatio,
                        stiffness = step.stiffness,
                        visibilityThreshold = SPRING_THRESHOLD,
                    )
            }
        return TargetBasedAnimation(spec, Float.VectorConverter, 0f, 1f)
    }
}

/**
 * Plays [motion] while this call is in the composition. The run is remembered, so its lease is
 * released when it leaves, another run replaces it, or the pass that made it is abandoned.
 */
@Composable
internal fun PlayMotion(motion: MotionRun?) {
    if (motion != null) remember(motion) { motion }
    LaunchedEffect(motion) { motion?.play() }
}
