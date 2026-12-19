package dev.fediim.anysdui.compose.foundation

import androidx.compose.runtime.RememberObserver
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Which rule decides whether an image URL may be fetched. The mode is part of [ImageKey], so an
 * entry is never shared between [PublicHttps] and an [Allowlist], or between two policies.
 */
internal sealed interface ImageSource {
    /** Only the origins [policy] allows, as for the `Image` component. */
    data class Allowlist(val policy: ImageSourcePolicy) : ImageSource

    /**
     * Any public https URL; only where the client refuses names that resolve to blocked addresses.
     */
    data object PublicHttps : ImageSource
}

/** What identifies an image: the source mode (with its whole policy) and the requested URL. */
internal typealias ImageKey = Pair<ImageSource, String>

/** The bytes [this] occupies decoded: width x height x 4, as measured from the bitmap itself. */
internal fun ImageBitmap.decodedBytes(): Long = width.toLong() * height * 4

/**
 * Bounds the image fetches in flight and the decoded bytes held by composed images (RFC-0004
 * A.7.4), for the keys [K] it is given.
 *
 * [Invariant] [load], [acquireHeld], [hold], [release] and every change to the in-flight map run on
 * the composition's thread, as for [ByteBoundedLru]. The job started in [scope] touches only the
 * semaphore and its own locals. [Invariant] At most [maxFetches] fetch lambdas run at once; the
 * rest wait in call order. [Invariant] [heldBytes] never exceeds [maxHeldBytes], and a decode
 * starts only with its bytes reserved within it.
 */
internal class ImageLoader<K : Any>(
    val maxFetches: Int,
    val maxHeldBytes: Long,
    private val scope: CoroutineScope,
    val maxLimitedFetches: Int = maxFetches,
) {
    /** One load. It owns its [reserved] bytes; a waiter leaving never ends them. */
    private class Flight {
        lateinit var job: Deferred<ImageLoad>
        var waiters = 0
        var reserved = 0L

        /** Set on the composition's thread when the job's last step there has run. */
        var jobDone = false
    }

    private class Held(val bitmap: ImageBitmap, val cost: Long) {
        var references = 1
    }

    private val permits = Semaphore(maxFetches)
    private val limitedPermits = Semaphore(maxLimitedFetches)
    private val inFlight = HashMap<K, Flight>()
    private val held = HashMap<K, Held>()

    /** Fetches running or holding a slot; a cancelled fetch that has not unwound still counts. */
    val fetchesInFlight: Int
        get() = maxFetches - permits.availablePermits

    var heldBytes: Long = 0
        private set

    /** Bytes reserved by decodes under way, or decoded and not yet held; see [loadAndHold]. */
    var reservedBytes: Long = 0
        private set

    // Every change of the ledger below runs on the composition's thread.
    private fun reserveFor(flight: Flight, bytes: Long): Boolean {
        if (heldBytes + reservedBytes + bytes > maxHeldBytes) return false
        flight.reserved += bytes
        reservedBytes += bytes
        return true
    }

    private fun settleFlight(flight: Flight) {
        reservedBytes -= flight.reserved
        flight.reserved = 0
    }

    /**
     * Returns the result of [fetch] for [key], joining the load of [key] already in flight instead
     * of starting a second. [fetch] asks for no reservation.
     */
    suspend fun load(key: K, fetch: suspend () -> ImageLoad): ImageLoad =
        loadAndHold(key, false, { it }) { fetch() }

    /**
     * As [load], and a [ImageLoad.Ready] result is passed to [hold] on the composition's thread
     * before this returns: the bitmap [hold] returns is the result, and null makes it
     * [IMAGE_MEMORY_LIMIT]. [fetch] gets a function that reserves a decode's bytes against
     * [maxHeldBytes], and must decode only when it returns true.
     *
     * [SideEffects] A new load waits for a fetch slot, in call order. A waiter that leaves does not
     * cancel the load while another waiter remains; the last waiter to leave cancels it, though a
     * [fetch] that ignores cancellation keeps its slot until it unwinds. Once a load has finished
     * or been cancelled a later call starts a new one. A [limited] load also waits for one of
     * [maxLimitedFetches] slots, taken before the shared one, so loads that are not [limited]
     * always find [maxFetches] - [maxLimitedFetches] slots free.
     *
     * [Invariant] The load, not a waiter, owns its reservation. It ends only when [fetch] has
     * returned without a [ImageLoad.Ready] (also after a cancellation, once the decode has
     * returned), after a waiter has tried to hold the decoded bitmap, or when [fetch] returned
     * Ready with no waiter left to hold it (decided on the composition's thread by the job's last
     * step or, if that already ran, by the last waiter leaving). A stale load never ends a newer
     * load's reservation.
     */
    suspend fun loadAndHold(
        key: K,
        limited: Boolean,
        hold: (ImageBitmap) -> ImageBitmap?,
        fetch: suspend (reserve: suspend (Long) -> Boolean) -> ImageLoad,
    ): ImageLoad {
        val composition =
            currentCoroutineContext()[ContinuationInterceptor]
                ?: error("ImageLoader.loadAndHold needs a dispatcher")
        val flight =
            inFlight[key]?.also { it.waiters++ }
                ?: Flight().also { flight ->
                    flight.waiters = 1
                    inFlight[key] = flight
                    flight.job =
                        scope.async(start = CoroutineStart.UNDISPATCHED) {
                            var result: ImageLoad? = null
                            try {
                                val reserve: suspend (Long) -> Boolean = { bytes ->
                                    withContext(composition) { reserveFor(flight, bytes) }
                                }
                                result =
                                    if (limited) {
                                        limitedPermits.withPermit {
                                            permits.withPermit { fetch(reserve) }
                                        }
                                    } else {
                                        permits.withPermit { fetch(reserve) }
                                    }
                                result
                            } finally {
                                withContext(NonCancellable + composition) {
                                    // Before the check, so that a waiter that leaves later (also on
                                    // this thread) sees it and settles when the job handed over.
                                    flight.jobDone = true
                                    val waiting = flight.waiters > 0
                                    if (!(result is ImageLoad.Ready && waiting))
                                        settleFlight(flight)
                                }
                            }
                        }
                }
        try {
            val result = flight.job.await()
            if (result !is ImageLoad.Ready) return result
            try {
                return hold(result.bitmap)?.let(ImageLoad::Ready)
                    ?: ImageLoad.Unavailable(IMAGE_MEMORY_LIMIT)
            } finally {
                settleFlight(flight)
            }
        } finally {
            flight.waiters--
            if (flight.waiters == 0) {
                // The entry may already belong to a newer load.
                if (inFlight[key] === flight) inFlight.remove(key)
                flight.job.cancel()
                // A load whose job has not reached its last step settles itself there. Both checks
                // run on the composition's thread, so exactly one side settles.
                if (flight.jobDone) settleFlight(flight)
            }
        }
    }

    /** Takes one reference to the bitmap held for [key], or returns null when none is held. */
    fun acquireHeld(key: K): ImageBitmap? {
        val entry = held[key] ?: return null
        entry.references++
        return entry.bitmap
    }

    /**
     * Takes one reference for [key]: the bitmap already held (no new bytes counted), else [bitmap]
     * when it fits within [maxHeldBytes], else null with nothing counted.
     */
    fun hold(key: K, bitmap: ImageBitmap): ImageBitmap? {
        acquireHeld(key)?.let {
            return it
        }
        val cost = bitmap.decodedBytes()
        val own = inFlight[key]?.reserved ?: 0
        if (heldBytes + reservedBytes - own + cost > maxHeldBytes) return null
        held[key] = Held(bitmap, cost)
        heldBytes += cost
        return bitmap
    }

    /** Drops one reference to [key]; the bytes are freed at zero. Does nothing if not held. */
    fun release(key: K) {
        val entry = held[key] ?: return
        if (--entry.references == 0) {
            held.remove(key)
            heldBytes -= entry.cost
        }
    }
}

/**
 * Holds at most one [ImageLoader] reference for [key] for as long as it is remembered.
 *
 * [Invariant] [onForgotten] and [onAbandoned] clear the reference before releasing it, so a second
 * call releases nothing. [SideEffects] A [hold] after either returns null and holds nothing.
 */
internal class HeldImage(
    private val loader: ImageLoader<ImageKey>,
    private val key: ImageKey,
) : RememberObserver {
    private var bitmap: ImageBitmap? = null
    private var ended = false

    fun acquireHeld(): ImageBitmap? {
        bitmap?.let {
            return it
        }
        if (ended) return null
        return loader.acquireHeld(key)?.also { bitmap = it }
    }

    fun hold(bitmap: ImageBitmap): ImageBitmap? {
        this.bitmap?.let {
            return it
        }
        if (ended) return null
        return loader.hold(key, bitmap)?.also { this.bitmap = it }
    }

    override fun onRemembered() {}

    override fun onForgotten() = giveBack()

    override fun onAbandoned() = giveBack()

    private fun giveBack() {
        ended = true
        if (bitmap != null) {
            bitmap = null
            loader.release(key)
        }
    }
}
