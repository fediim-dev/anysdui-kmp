package dev.fediim.anysdui.runtime

import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class SurfaceHostConcurrencyTest {
    private class RecordingTransport : SduiTransport {
        val sent = ConcurrentLinkedQueue<A2uiMessage>()
        var onSend: (A2uiMessage) -> Unit = {}

        override fun send(message: A2uiMessage) {
            sent.add(message)
            onSend(message)
        }

        override val incoming: Flow<A2uiMessage> = emptyFlow()
    }

    private val callers = 16

    /**
     * Runs [block] on [callers] threads of `Dispatchers.IO`, released together. Each caller blocks
     * until all have arrived, which `Dispatchers.Default` cannot serve with fewer threads than
     * [callers].
     */
    private fun concurrently(block: (caller: Int) -> Unit) = runBlocking {
        val barrier = CyclicBarrier(callers)
        (0 until callers)
            .map { caller ->
                launch(Dispatchers.IO) {
                    barrier.await()
                    block(caller)
                }
            }
            .joinAll()
    }

    private fun text(id: String) = buildJsonObject {
        put("id", id)
        put("component", "Text")
        put("text", id)
    }

    @Test
    fun concurrentCreatesOfOneSurfaceIdKeepOneAndRefuseTheRest() {
        repeat(50) {
            val transport = RecordingTransport()
            val host =
                SurfaceHost(
                    validationMode = ValidationMode.LENIENT,
                    limits = SurfaceHostLimits(),
                    transport = transport,
                )
            concurrently { host.apply(CreateSurface("s")) }
            assertEquals(1, host.surfaces.size)
            assertEquals(
                callers - 1,
                transport.sent.count { it is A2uiError && it.code == A2uiError.INTEGRITY_ERROR },
            )
        }
    }

    @Test
    fun concurrentCreatesNeverPassTheSurfaceLimit() {
        repeat(50) {
            val host = SurfaceHost(limits = SurfaceHostLimits(maxSurfaces = 2))
            concurrently { caller -> host.apply(CreateSurface("s$caller")) }
            assertEquals(2, host.surfaces.size)
        }
    }

    @Test
    fun concurrentUpdatesNeverPassTheComponentLimit() {
        repeat(50) {
            val host = SurfaceHost(limits = SurfaceHostLimits(maxComponentsPerSurface = 4))
            host.apply(CreateSurface("s", components = listOf(text("root"))))
            concurrently { caller -> host.apply(UpdateComponents("s", listOf(text("c$caller")))) }
            assertEquals(4, host.surfaces.getValue("s").components.size)
        }
    }

    @Test
    fun concurrentUpdatesOfOneSurfaceLoseNoComponent() {
        val host =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        host.apply(CreateSurface("s", components = listOf(text("root"))))
        concurrently { caller ->
            repeat(200) { n -> host.apply(UpdateComponents("s", listOf(text("c$caller-$n")))) }
        }
        assertEquals(1 + callers * 200, host.surfaces.getValue("s").components.size)
    }

    @Test
    fun eachCallersOrderHoldsOnItsOwnSurface() {
        val host =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        concurrently { caller ->
            host.apply(CreateSurface("s$caller"))
            repeat(500) { n -> host.apply(UpdateDataModel("s$caller", "/n", JsonPrimitive(n))) }
        }
        repeat(callers) { caller ->
            assertEquals(JsonPrimitive(499), host.surfaces.getValue("s$caller").dataModel["/n"])
        }
    }

    @Test
    fun concurrentErrorsStayWithinTheRetainedBoundAndAllReachTheTransport() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                transport = transport,
            )
        concurrently {
            repeat(200) { host.apply(UpdateDataModel("missing", "/n", JsonPrimitive(1))) }
        }
        assertEquals(callers * 200, transport.sent.size)
        assertEquals(256, host.emittedErrors.size)
    }

    @Test
    fun messagesAfterADeleteAreEachReportedWhileOtherSurfacesChange() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                transport = transport,
            )
        concurrently { caller ->
            repeat(50) { round ->
                host.apply(CreateSurface("s$caller"))
                host.apply(UpdateDataModel("s$caller", "/n", JsonPrimitive(round)))
                host.apply(DeleteSurface("s$caller"))
                host.apply(UpdateDataModel("s$caller", "/n", JsonPrimitive(round)))
            }
        }
        assertTrue(host.surfaces.isEmpty())
        assertEquals(callers * 50, transport.sent.size)
        assertTrue(
            transport.sent.all { it is A2uiError && it.code == SurfaceHost.SURFACE_NOT_FOUND }
        )
    }

    @Test
    fun aMessageAppliedFromInsideAnApplyWaitsForTheCurrentOne() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                transport = transport,
            )
        host.apply(CreateSurface("a"))
        var presentWhenTheInnerCallReturned: Boolean? = null
        transport.onSend = {
            transport.onSend = {}
            host.apply(CreateSurface("b"))
            presentWhenTheInnerCallReturned = host.surfaces.containsKey("b")
        }
        host.apply(
            CreateSurface("a")
        ) // refused as a duplicate; the error is sent from inside this call
        assertEquals(false, presentWhenTheInnerCallReturned)
        assertTrue(host.surfaces.containsKey("b"))
    }

    @Test
    fun aThrowingSinkReachesTheCallerAndLeavesTheHostUsable() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                transport = transport,
            )
        transport.onSend = {
            transport.onSend = {}
            throw IllegalStateException("sink failed")
        }
        assertFailsWith<IllegalStateException> {
            host.apply(UpdateDataModel("missing", "/n", JsonPrimitive(1)))
        }
        host.apply(CreateSurface("s"))
        assertTrue(host.surfaces.containsKey("s"))
        assertFalse(host.emittedErrors.isEmpty())
    }

    @Test
    fun aMessageQueuedBehindAThrowingOneIsStillAppliedAndALaterFailureIsSuppressed() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                transport = transport,
            )
        var sends = 0
        transport.onSend = {
            sends++
            if (sends == 1) {
                host.apply(UpdateDataModel("missing", "/n", JsonPrimitive(2)))
                host.apply(CreateSurface("b"))
            }
            if (sends <= 2) throw IllegalStateException("sink failed $sends")
        }
        val lines = ConcurrentLinkedQueue<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { lines.add(it) }
        try {
            val thrown =
                assertFailsWith<IllegalStateException> {
                    host.apply(UpdateDataModel("missing", "/n", JsonPrimitive(1)))
                }
            assertEquals("sink failed 1", thrown.message)
            assertEquals(listOf("sink failed 2"), thrown.suppressed.map { it.message })
            assertTrue(host.surfaces.containsKey("b"))
        } finally {
            SduiDiagnostics.handler = previous
        }
        val expectedLine = drainFailureLine(IllegalStateException())
        assertEquals(2, lines.count { it == expectedLine })
    }

    @Test
    fun theSameThrowableFromTwoMessagesIsThrownOnceAndTheHostStillApplies() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                transport = transport,
            )
        val failure = IllegalStateException("sink failed")
        var sends = 0
        transport.onSend = {
            sends++
            if (sends == 1) host.apply(UpdateDataModel("missing", "/n", JsonPrimitive(2)))
            if (sends <= 2) throw failure
        }
        val thrown =
            assertFailsWith<IllegalStateException> {
                host.apply(UpdateDataModel("missing", "/n", JsonPrimitive(1)))
            }
        assertSame(failure, thrown)
        assertTrue(thrown.suppressed.isEmpty())
        host.apply(CreateSurface("after"))
        assertTrue(host.surfaces.containsKey("after"))
    }

    @Test
    fun aCallDuringAnotherThreadsApplyReturnsAtOnceAndIsAppliedOnceBothReturn() {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                transport = transport,
            )
        val insideSend = CountDownLatch(1)
        val release = CountDownLatch(1)
        transport.onSend = {
            transport.onSend = {}
            insideSend.countDown()
            release.await()
        }
        val applying = thread { host.apply(UpdateDataModel("missing", "/n", JsonPrimitive(1))) }
        insideSend.await()
        try {
            host.apply(CreateSurface("s"))
            assertFalse(host.surfaces.containsKey("s"))
        } finally {
            release.countDown()
        }
        applying.join()
        assertTrue(host.surfaces.containsKey("s"))
    }

    /** Holds a thread inside an apply until [release]; its outcome lands in [outcome]. */
    private inner class HeldApply {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                transport = transport,
            )
        val release = CountDownLatch(1)
        val outcome = AtomicReference<Throwable?>(null)
        lateinit var applying: Thread

        fun start() {
            val insideSend = CountDownLatch(1)
            transport.onSend = {
                transport.onSend = {}
                insideSend.countDown()
                release.await()
            }
            applying = thread {
                try {
                    host.apply(UpdateDataModel("missing", "/n", JsonPrimitive(1)))
                } catch (e: Throwable) {
                    outcome.set(e)
                }
            }
            insideSend.await()
        }
    }

    @Test
    fun aCallPastTheBoundIsRefusedWhileAnotherThreadApplies() {
        val held = HeldApply()
        val host = held.host
        held.start()
        try {
            repeat(8192) { n -> host.apply(CreateSurface("q$n")) }
            assertTrue(host.surfaces.isEmpty())
            host.apply(CreateSurface("q8192"))
        } finally {
            held.release.countDown()
        }
        held.applying.join()
        assertEquals(null, held.outcome.get())
        assertEquals(listOf(1), refusedCounts(host))
        assertEquals((0 until 8192).map { "q$it" }.toSet(), host.surfaces.keys.toSet())
        host.apply(CreateSurface("after"))
        assertTrue(host.surfaces.containsKey("after"))
    }

    @Test
    fun manyCallersPastTheBoundAreEachRefusedExactlyOnce() {
        val held = HeldApply()
        val host = held.host
        held.start()
        try {
            concurrently { caller ->
                repeat(1024) { n ->
                    val id = "c$caller-$n"
                    host.apply(CreateSurface(id))
                }
            }
        } finally {
            held.release.countDown()
        }
        held.applying.join()
        assertEquals(null, held.outcome.get())
        val kept = host.surfaces.keys.toSet()
        assertEquals(8192, kept.size)
        val all = (0 until callers).flatMap { c -> (0 until 1024).map { n -> "c$c-$n" } }.toSet()
        assertTrue(all.containsAll(kept))
        // Every call past the bound is reported, once, summed across the reports.
        assertEquals(all.size - 8192, refusedCounts(host).sum())
    }

    @Test
    fun aSinkCallingApplyBackAtTheBoundIsRefusedWithoutRecursionOrThrow() {
        val held = HeldApply()
        val host = held.host
        held.start()
        val thrown = AtomicReference<Throwable?>(null)
        try {
            repeat(8192) { n -> host.apply(CreateSurface("q$n")) }
            host.apply(CreateSurface("over"))
            held.transport.onSend = {
                held.transport.onSend = {}
                try {
                    host.apply(CreateSurface("cb1"))
                    host.apply(CreateSurface("cb2"))
                } catch (e: Throwable) {
                    thrown.set(e)
                }
            }
        } finally {
            held.release.countDown()
        }
        held.applying.join()
        assertEquals(null, held.outcome.get())
        assertEquals(null, thrown.get())
        assertTrue(host.surfaces.containsKey("cb1"))
        assertFalse(host.surfaces.containsKey("cb2"))
        assertEquals(2, refusedCounts(host).sum())
    }

    @Test
    fun aRefusedBeginTurnAndEndTurnAreReportedWithoutThrowing() {
        val held = HeldApply()
        val host = held.host
        held.start()
        try {
            repeat(8192) { n -> host.apply(CreateSurface("q$n")) }
            host.beginTurn()
            host.endTurn()
        } finally {
            held.release.countDown()
        }
        held.applying.join()
        assertEquals(null, held.outcome.get())
        assertEquals(2, refusedCounts(host).sum())
    }

    @Test
    fun aMessageTakenFromTheInboxIsAppliedWhenTheRefusalReportThrows() {
        val held = HeldApply()
        val host = held.host
        held.start()
        try {
            repeat(8192) { n -> host.apply(CreateSurface("q$n")) }
            host.apply(CreateSurface("over"))
            held.transport.onSend = {
                if (it is A2uiError && it.code == SurfaceHost.MESSAGES_REFUSED) {
                    throw IllegalStateException("report failed")
                }
            }
        } finally {
            held.release.countDown()
        }
        held.applying.join()
        assertEquals("report failed", held.outcome.get()?.message)
        assertEquals((0 until 8192).map { "q$it" }.toSet(), host.surfaces.keys.toSet())
    }

    /** The counts of the `MESSAGES_REFUSED` errors [host] emitted, each checked for its shape. */
    private fun refusedCounts(host: SurfaceHost): List<Int> =
        host.emittedErrors
            .filter { it.code == SurfaceHost.MESSAGES_REFUSED }
            .map { error ->
                assertTrue(error is A2uiError.Surface)
                assertEquals("global", error.surfaceId)
                val count =
                    Regex("(\\d+) message\\(s\\)").find(error.message)!!.groupValues[1].toInt()
                assertEquals(waitingMessagesRefused(count), error.message)
                count
            }

    @Test
    fun aThrowableFromAnotherCallersMessageIsReportedToDiagnostics() {
        val held = HeldApply()
        val host = held.host
        val lines = ConcurrentLinkedQueue<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { lines.add(it) }
        try {
            held.start()
            try {
                // The sink of the queued message throws; thread A's drain catches it.
                held.transport.onSend = {
                    held.transport.onSend = {}
                    throw IllegalStateException("sink failed not-a-real-value-01")
                }
                host.apply(UpdateDataModel("other", "/n", JsonPrimitive(1)))
            } finally {
                held.release.countDown()
            }
            held.applying.join()
        } finally {
            SduiDiagnostics.handler = previous
        }
        val thrown = held.outcome.get()
        assertTrue(thrown is IllegalStateException)
        assertEquals("sink failed not-a-real-value-01", thrown.message)
        val expectedLine = drainFailureLine(IllegalStateException())
        assertTrue(expectedLine.contains("IllegalStateException"))
        assertEquals(1, lines.count { it == expectedLine })
        assertTrue(lines.none { it.contains("not-a-real-value-01") })
    }

    @Test
    fun sendsFromManyThreadsAreAllKeptByTheListBackedTransports() {
        val fixture = FixtureTransport(emptyList())
        // 16 x 16 = 256, exactly the bound: nothing may be lost or doubled under contention.
        concurrently { caller -> repeat(16) { n -> fixture.send(DeleteSurface("f$caller-$n")) } }
        val expected = (0 until callers).flatMap { c -> (0 until 16).map { n -> "f$c-$n" } }.toSet()
        val kept = fixture.sentMessages.map { (it as DeleteSurface).surfaceId }
        assertEquals(256, kept.size)
        assertEquals(expected, kept.toSet())
        // The WebSocketTransport half of this case is WebSocketTransportConcurrencyTest in
        // anysdui-transport-ktor.
    }

    @Test
    fun theFixtureTransportKeepsTheNewest256() {
        val sent = AtomicInteger(0)
        val fixture = FixtureTransport(emptyList(), onMessageSent = { sent.incrementAndGet() })
        repeat(300) { n -> fixture.send(DeleteSurface("f$n")) }
        assertEquals((44 until 300).map { DeleteSurface("f$it") }, fixture.sentMessages)
        assertEquals(300, sent.get())
    }

    /**
     * #705: a caller arriving while a repaint tick publishes keeps the apply invariants: its errors
     * leave on its own thread, in its call, and the tick's thread is not the one that runs them.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aCallerArrivingMidTickIsAppliedOnItsOwnThread() {
        val scheduler = TestCoroutineScheduler()
        val scope = CoroutineScope(StandardTestDispatcher(scheduler) + Job())
        val transport = RecordingTransport()
        val errorThreads = ConcurrentLinkedQueue<Thread>()
        transport.onSend = { if (it is A2uiError) errorThreads.add(Thread.currentThread()) }
        val host =
            SurfaceHost(
                transport = transport,
                coroutineScope = scope,
                limits = SurfaceHostLimits(maxRepaintsPerSecond = 10),
            )
        host.apply(CreateSurface("s", components = listOf(text("root"), text("c1"))))
        val changed = buildJsonObject {
            put("id", "c1")
            put("component", "Text")
            put("text", "changed")
        }
        host.apply(UpdateComponents("s", listOf(changed)))
        val surface = host.surfaces.getValue("s")
        assertEquals(JsonPrimitive("c1"), surface.components.getValue("c1").props["text"])

        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val tickThread = AtomicReference<Thread?>(null)
        val observer = Snapshot.registerGlobalWriteObserver {
            if (it === surface.components && Thread.currentThread() === tickThread.get()) {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }
        try {
            val ticking = thread {
                tickThread.set(Thread.currentThread())
                scheduler.advanceTimeBy(100)
                scheduler.runCurrent()
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS), "the tick reached its publication")
            val caller = Thread.currentThread()
            try {
                host.apply(UpdateDataModel("missing", "/n", JsonPrimitive(1)))
                val error = host.emittedErrors.single()
                assertEquals(SurfaceHost.SURFACE_NOT_FOUND, error.code)
                assertEquals(listOf(caller), errorThreads.toList(), "sent on the caller's thread")
            } finally {
                release.countDown()
            }
            ticking.join(5_000)
            assertFalse(ticking.isAlive)
            assertEquals(JsonPrimitive("changed"), surface.components.getValue("c1").props["text"])
        } finally {
            observer.dispose()
            scope.cancel()
        }
    }
}
