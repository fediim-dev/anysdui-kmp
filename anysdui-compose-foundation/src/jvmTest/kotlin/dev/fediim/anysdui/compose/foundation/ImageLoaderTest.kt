package dev.fediim.anysdui.compose.foundation

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Density
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield

/**
 * [ImageLoader] and [HeldImage] (RFC-0004 A.7.4). Everything runs on runBlocking's one
 * thread; no assertion reads the clock, `withTimeout` only stops a hang.
 */
class ImageLoaderTest {

    private fun reason(name: String) = ImageLoad.Unavailable(name)

    /** Lets every coroutine that can run on the single thread run. */
    private suspend fun settle() = repeat(30) { yield() }

    private fun test(body: suspend CoroutineScope.(scope: CoroutineScope) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            withTimeout(30_000) { body(this, scope) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun fetchesAreCappedAndStartInCallOrder() = test { scope ->
        val loader = ImageLoader<Int>(MAX_IMAGE_FETCHES, 1024, scope)
        val gates = List(8) { CompletableDeferred<Unit>() }
        val started = mutableListOf<Int>()
        var running = 0
        var mostRunning = 0
        val results = arrayOfNulls<ImageLoad>(9)
        try {
            val waiters =
                (1..8).map { key ->
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        results[key] =
                            loader.load(key) {
                                started += key
                                running++
                                mostRunning = maxOf(mostRunning, running)
                                try {
                                    gates[key - 1].await()
                                } finally {
                                    running--
                                }
                                reason("r$key")
                            }
                    }
                }
            assertEquals(MAX_IMAGE_FETCHES, loader.fetchesInFlight)
            assertEquals(listOf(1, 2, 3, 4, 5, 6), started)

            gates[0].complete(Unit)
            settle()
            assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), started, "key 7 was next in line")
            assertEquals(MAX_IMAGE_FETCHES, loader.fetchesInFlight)

            waiters[7].cancel()
            settle()
            assertEquals(MAX_IMAGE_FETCHES, loader.fetchesInFlight)
            gates.forEach { it.complete(Unit) }
            waiters.forEach { it.join() }

            assertFalse(8 in started, "a queued waiter that left never started its fetch")
            for (key in 1..7) assertEquals(reason("r$key"), results[key])
            assertNull(results[8])
            assertTrue(mostRunning <= MAX_IMAGE_FETCHES, "$mostRunning fetches ran at once")
            assertEquals(0, loader.fetchesInFlight)
        } finally {
            gates.forEach { it.complete(Unit) }
        }
    }

    @Test
    fun oneKeyInFlightIsFetchedOnce() = test { scope ->
        val loader = ImageLoader<String>(MAX_IMAGE_FETCHES, 1024, scope)
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        try {
            val first =
                async(start = CoroutineStart.UNDISPATCHED) {
                    loader.load("k") {
                        calls++
                        gate.await()
                        reason("shared")
                    }
                }
            val second =
                async(start = CoroutineStart.UNDISPATCHED) {
                    loader.load("k") {
                        calls++
                        gate.await()
                        reason("second")
                    }
                }
            settle()
            assertEquals(1, calls)
            gate.complete(Unit)
            val a = first.await()
            assertSame(a, second.await())
            assertEquals(1, calls)

            loader.load("k") {
                calls++
                reason("again")
            }
            assertEquals(2, calls, "repeats are served by the cache and the ledger, not in flight")
        } finally {
            gate.complete(Unit)
        }
    }

    @Test
    fun aSharedLoadEndsOnlyWithItsLastWaiter() = test { scope ->
        // A waiter leaves while another remains.
        run {
            val loader = ImageLoader<String>(MAX_IMAGE_FETCHES, 1024, scope)
            val gate = CompletableDeferred<Unit>()
            var cancelled = false
            try {
                val lambda: suspend () -> ImageLoad = {
                    try {
                        gate.await()
                    } catch (e: CancellationException) {
                        cancelled = true
                        throw e
                    }
                    reason("kept")
                }
                val a = launch(start = CoroutineStart.UNDISPATCHED) { loader.load("k", lambda) }
                val b = async(start = CoroutineStart.UNDISPATCHED) { loader.load("k", lambda) }
                a.cancel()
                settle()
                assertFalse(cancelled, "the fetch kept running for the waiter that remained")
                gate.complete(Unit)
                assertEquals(reason("kept"), b.await())
            } finally {
                gate.complete(Unit)
            }
        }

        // The last waiter leaves: the fetch is cancelled and its slot goes to the next key.
        run {
            val loader = ImageLoader<String>(1, 1024, scope)
            val gate = CompletableDeferred<Unit>()
            var cancelled = false
            var firstCalls = 0
            var nextStarted = false
            try {
                val lambda: suspend () -> ImageLoad = {
                    firstCalls++
                    try {
                        gate.await()
                    } catch (e: CancellationException) {
                        cancelled = true
                        throw e
                    }
                    reason("never")
                }
                val a = launch(start = CoroutineStart.UNDISPATCHED) { loader.load("a", lambda) }
                val b = launch(start = CoroutineStart.UNDISPATCHED) { loader.load("a", lambda) }
                val next =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        loader.load("b") {
                            nextStarted = true
                            reason("b")
                        }
                    }
                assertFalse(nextStarted, "the only slot is taken")
                a.cancel()
                b.cancel()
                settle()
                assertTrue(cancelled)
                assertTrue(nextStarted, "the cancelled fetch freed its slot")
                assertEquals(reason("b"), next.await())
                assertEquals(0, loader.fetchesInFlight)
                loader.load("a") {
                    firstCalls++
                    reason("a again")
                }
                assertEquals(2, firstCalls, "a new load of the same key runs a new fetch")
            } finally {
                gate.complete(Unit)
            }
        }

        // A fetch that ignores cancellation keeps its slot, but not its place in the map.
        run {
            val loader = ImageLoader<String>(1, 1024, scope)
            val gate = CompletableDeferred<Unit>()
            val started = mutableListOf<String>()
            try {
                val stubborn =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        loader.load("a") {
                            started += "a1"
                            withContext(NonCancellable) { gate.await() }
                            reason("a1")
                        }
                    }
                stubborn.cancel()
                settle()
                val other =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        loader.load("b") {
                            started += "b"
                            reason("b")
                        }
                    }
                val again =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        loader.load("a") {
                            started += "a2"
                            reason("a2")
                        }
                    }
                settle()
                assertEquals(listOf("a1"), started, "the permit is held until the fetch unwinds")
                assertEquals(1, loader.fetchesInFlight)
                gate.complete(Unit)
                assertEquals(reason("b"), other.await())
                assertEquals(reason("a2"), again.await(), "the new load did not join the old one")
                assertEquals(listOf("a1", "b", "a2"), started)
                assertEquals(0, loader.fetchesInFlight)
            } finally {
                gate.complete(Unit)
            }
        }
    }

    private fun bitmap16(): ImageBitmap = ImageBitmap(16, 16)

    @Test
    fun heldBytesNeverPassTheCap() {
        val loader = ImageLoader<String>(1, 3 * 1024, CoroutineScope(SupervisorJob()))
        val first = bitmap16()
        assertSame(first, loader.hold("a", first))
        assertTrue(loader.hold("b", bitmap16()) != null)
        assertTrue(loader.hold("c", bitmap16()) != null)
        assertEquals(3 * 1024, loader.heldBytes, "three holds reach exactly the cap")
        assertNull(loader.hold("d", bitmap16()))
        assertEquals(3 * 1024, loader.heldBytes)

        assertSame(first, loader.hold("a", bitmap16()), "a held key returns the held instance")
        assertEquals(3 * 1024, loader.heldBytes)
        loader.release("a")
        assertEquals(3 * 1024, loader.heldBytes, "one reference is left")
        assertSame(first, loader.acquireHeld("a"))
        loader.release("a")
        loader.release("a")
        assertEquals(2 * 1024, loader.heldBytes, "the last release frees the bytes")
        assertNull(loader.acquireHeld("a"))

        assertNull(loader.acquireHeld("absent"))
        loader.release("absent")
        loader.release("a")
        assertEquals(2 * 1024, loader.heldBytes)
    }

    @Test
    fun theProcessLoaderHasTheDocumentedLimitsAndIsTheDefault() {
        assertEquals(256L * 1024 * 1024, imageLoader.maxHeldBytes)
        assertEquals(6, imageLoader.maxFetches)
        var seen: Any? = null
        val scene =
            ImageComposeScene(8, 8, Density(1f), Dispatchers.Unconfined) {
                seen = LocalImageLoader.current
            }
        try {
            scene.render()
        } finally {
            scene.close()
        }
        assertSame(imageLoader, seen)
    }

    @Test
    fun aHeldImageReleasesItsReferenceOnce() {
        val key = ImageSource.Allowlist(ImageSourcePolicy(setOf("https://img.example.com"))) to "u"
        val loader = ImageLoader<ImageKey>(1, 1024, CoroutineScope(SupervisorJob()))
        val bitmap = ImageBitmap(8, 8)

        val first = HeldImage(loader, key)
        assertSame(bitmap, first.hold(bitmap))
        assertEquals(256, loader.heldBytes)
        first.onForgotten()
        assertEquals(0, loader.heldBytes)

        val owner = HeldImage(loader, key)
        val other = HeldImage(loader, key)
        owner.hold(bitmap)
        assertSame(bitmap, other.acquireHeld())
        owner.onForgotten()
        owner.onForgotten()
        owner.onAbandoned()
        assertEquals(256, loader.heldBytes, "the other reference is still there")
        other.onForgotten()
        assertEquals(0, loader.heldBytes)

        val abandoned = HeldImage(loader, key)
        abandoned.hold(bitmap)
        abandoned.onAbandoned()
        assertEquals(0, loader.heldBytes)

        assertNull(abandoned.hold(bitmap), "a hold after the end holds nothing")
        assertNull(abandoned.acquireHeld())
        assertEquals(0, loader.heldBytes)
    }

    @Test
    fun limitedLoadsLeaveSlotsForTheOthers() = test { scope ->
        val loader = ImageLoader<Int>(MAX_IMAGE_FETCHES, 1024, scope, MAX_PUBLIC_HTTPS_FETCHES)
        val gate = CompletableDeferred<Unit>()
        var started = 0
        val limited =
            (1..MAX_PUBLIC_HTTPS_FETCHES + 2).map { key ->
                launch(start = CoroutineStart.UNDISPATCHED) {
                    loader.loadAndHold(key, limited = true, hold = { it }) {
                        started++
                        gate.await()
                        reason("done")
                    }
                }
            }
        settle()
        assertEquals(MAX_PUBLIC_HTTPS_FETCHES, started, "limited loads are capped")
        assertEquals(MAX_PUBLIC_HTTPS_FETCHES, loader.fetchesInFlight)
        var other = false
        val unlimited =
            launch(start = CoroutineStart.UNDISPATCHED) {
                loader.load(100) {
                    other = true
                    reason("other")
                }
            }
        settle()
        assertTrue(other, "an unlimited load still has a slot")
        gate.complete(Unit)
        (limited + unlimited).forEach { it.join() }
        assertEquals(MAX_PUBLIC_HTTPS_FETCHES + 2, started)
    }

    private fun bitmap() = ImageBitmap(8, 8)

    @Test
    fun aReservationOutlivesAWaiterThatLeavesAndEndsAfterTheHold() = test { scope ->
        val loader = ImageLoader<String>(MAX_IMAGE_FETCHES, 1000, scope)
        val decoded = CompletableDeferred<Unit>()
        val ready = ImageLoad.Ready(bitmap())
        var holds = 0
        val first =
            launch(start = CoroutineStart.UNDISPATCHED) {
                loader.loadAndHold(
                    "k",
                    false,
                    {
                        holds++
                        it
                    },
                ) { reserve ->
                    assertTrue(reserve(600))
                    decoded.await()
                    ready
                }
            }
        var heldBySecond: ImageLoad? = null
        val second =
            launch(start = CoroutineStart.UNDISPATCHED) {
                heldBySecond =
                    loader.loadAndHold(
                        "k",
                        false,
                        {
                            holds++
                            it
                        },
                    ) {
                        reason("unused")
                    }
            }
        settle()
        assertEquals(600, loader.reservedBytes)
        first.cancelAndJoin()
        settle()
        assertEquals(600, loader.reservedBytes, "a waiter leaving does not end the reservation")
        decoded.complete(Unit)
        second.join()
        assertTrue(heldBySecond is ImageLoad.Ready)
        assertEquals(1, holds)
        assertEquals(0, loader.reservedBytes, "ended after the hold")
    }

    @Test
    fun theLastWaiterCancelledMidDecodeLeavesTheReservationUntilTheDecodeReturns() = test { scope ->
        val loader = ImageLoader<String>(MAX_IMAGE_FETCHES, 1000, scope)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val waiter =
            launch(start = CoroutineStart.UNDISPATCHED) {
                loader.loadAndHold("k", false, { it }) { reserve ->
                    assertTrue(reserve(600))
                    started.complete(Unit)
                    // An uninterruptible decode: ignores the cancellation until released.
                    withContext(NonCancellable) { release.await() }
                    ImageLoad.Ready(bitmap())
                }
            }
        started.await()
        waiter.cancelAndJoin()
        settle()
        assertEquals(600, loader.reservedBytes, "the decode has not returned")
        release.complete(Unit)
        settle()
        assertEquals(0, loader.reservedBytes, "no waiter is left to hold the decoded image")
    }

    @Test
    fun aStaleFlightNeverEndsANewerFlightsReservation() = test { scope ->
        val loader = ImageLoader<String>(MAX_IMAGE_FETCHES, 1000, scope)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val old =
            launch(start = CoroutineStart.UNDISPATCHED) {
                loader.loadAndHold("k", false, { it }) { reserve ->
                    assertTrue(reserve(300))
                    started.complete(Unit)
                    withContext(NonCancellable) { release.await() }
                    ImageLoad.Ready(bitmap())
                }
            }
        started.await()
        old.cancelAndJoin() // the old flight is cancelled but still decoding
        val newStarted = CompletableDeferred<Unit>()
        val newRelease = CompletableDeferred<Unit>()
        val fresh =
            launch(start = CoroutineStart.UNDISPATCHED) {
                loader.loadAndHold("k", false, { it }) { reserve ->
                    assertTrue(reserve(400))
                    newStarted.complete(Unit)
                    newRelease.await()
                    reason("done")
                }
            }
        newStarted.await()
        assertEquals(700, loader.reservedBytes)
        release.complete(Unit) // the old decode returns and settles only its own 300
        settle()
        assertEquals(400, loader.reservedBytes)
        newRelease.complete(Unit)
        fresh.join()
        assertEquals(0, loader.reservedBytes)
    }

    /** A dispatcher that runs nothing until [pump] is called. */
    private class ManualDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()

        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
            queue.addLast(block)
        }

        fun pump() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    @Test
    fun aWaiterLeavingAfterTheJobHandedOverButBeforeItCompletedStillSettles() = runBlocking {
        val manual = ManualDispatcher()
        val loaderScope = CoroutineScope(manual + SupervisorJob())
        try {
            val loader = ImageLoader<String>(MAX_IMAGE_FETCHES, 1000, loaderScope)
            val waiter =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    loader.loadAndHold("k", false, { it }) { reserve ->
                        assertTrue(reserve(300))
                        ImageLoad.Ready(bitmap())
                    }
                }
            settle() // the reserve is answered on the composition's thread
            manual.pump() // the job goes on to its last step there
            settle()
            // The job's last step ran with the waiter present and handed the bitmap over; its
            // completion is still queued on the loader's own dispatcher.
            assertEquals(300, loader.reservedBytes)
            waiter.cancelAndJoin()
            manual.pump()
            settle()
            assertEquals(0, loader.reservedBytes, "nobody left to hold it, and nobody settled")
        } finally {
            loaderScope.cancel()
        }
    }
}
