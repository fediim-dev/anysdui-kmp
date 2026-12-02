@file:OptIn(ExperimentalAtomicApi::class)

package dev.fediim.anysdui.validation

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * A token bucket of regex matching steps for one host: every `regex` check and `regex` call on its
 * surfaces spends the steps its run takes (plus the cost of building its program), the bucket
 * refills with time at [stepsPerSecond] up to [burst], and a run that would need more than what is
 * left is stopped and fails closed. It bounds many heavy checks on one host, which the per-call cap
 * ([SafeRegex.MAX_STEPS]) does not.
 *
 * The rate is the sustained CPU the host's regex work may take, well under one CPU-second per
 * second; the burst is what a form may spend at once. Nothing but time refills it: a data write
 * (which an agent controls) does not.
 *
 * [Invariant] [available] is between 0 and [burst]. Safe to use from several threads (a
 * `callRendererFunction` may be answered off the composition thread). [Invariant] The bound is per
 * `SurfaceHost`: all the surfaces a host holds, and those it deletes and creates, share one bucket.
 * A `SurfaceState` shown without a host has a bucket of its own, so n such states get n times the
 * rate. [Invariant] Leaf `pattern` tests at `SurfaceHost` ingress also spend from the bucket, at
 * most `MAX_LEAF_PATTERN_STEPS` per message.
 */
@AnysduiInternalApi
class RegexStepBudget(
    private val burst: Int = DEFAULT_BURST,
    stepsPerSecond: Int = DEFAULT_STEPS_PER_SECOND,
    private val clock: TimeSource = TimeSource.Monotonic,
    private val reportEvery: Duration = 1.seconds,
) {
    private val stepsPerSecond = maxOf(1, stepsPerSecond)

    // Beyond this the bucket is full whatever the rate; with the rate it keeps the product below
    // 2^63.
    private val fullNanos = burst.toLong() * NANOS_PER_SECOND / this.stepsPerSecond + 1

    private val lock = AtomicInt(0)
    private var tokens = burst
    private var refilledAt: TimeMark = clock.markNow()
    private var reportedAt: TimeMark? = null

    private inline fun <T> locked(block: () -> T): T {
        while (!lock.compareAndSet(0, 1)) {
            // Held for a few instructions only.
        }
        try {
            return block()
        } finally {
            lock.store(0)
        }
    }

    // Only called with the lock held.
    private fun refill() {
        val nanos = minOf(refilledAt.elapsedNow().inWholeNanoseconds, fullNanos)
        val added = nanos * stepsPerSecond / NANOS_PER_SECOND
        if (added > 0) {
            tokens = minOf(burst.toLong(), tokens + added).toInt()
            refilledAt = clock.markNow()
        }
    }

    /** The steps a run may take now. */
    fun available(): Int = locked {
        refill()
        tokens
    }

    /** Takes [steps] from the bucket, down to 0. */
    fun spend(steps: Int) {
        locked { tokens = if (steps >= tokens) 0 else tokens - steps }
    }

    /** Reports that the bucket is spent, at most once per [reportEvery]. */
    fun reportExhausted() {
        val due = locked {
            val last = reportedAt
            if (last == null || last.elapsedNow() >= reportEvery) {
                reportedAt = clock.markNow()
                true
            } else {
                false
            }
        }
        if (due) {
            SduiDiagnostics.report(
                "AnySDUI: the regex step budget of this host is spent; " +
                    "regex checks and calls fail closed until it refills."
            )
        }
    }

    companion object {
        /**
         * Steps per second the bucket refills with: 2^23. The slowest target (Kotlin/JS in Chrome)
         * takes about 26 ns a step (Kotlin/Wasm 21 ns, the JVM 13 ns), so this is about a fifth of
         * a CPU-second per second there and about a tenth on the JVM.
         */
        const val DEFAULT_STEPS_PER_SECOND: Int = 1 shl 23

        /**
         * The most the bucket holds: [SafeRegex.MAX_STEPS] (2^26), so any pattern under the weight
         * cap can run once on a full bucket. A full burst costs about 1.7 s on Kotlin/JS (26 ns a
         * step), the accepted ceiling; refilling it takes 8 s.
         */
        const val DEFAULT_BURST: Int = 1 shl 26

        private const val NANOS_PER_SECOND = 1_000_000_000L
    }
}
