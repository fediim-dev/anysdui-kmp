package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #705: a throttled host ([SurfaceHostLimits.maxRepaintsPerSecond]) applies every message at once
 * and publishes what Compose reads at most n times a second per surface, on a virtual clock.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SurfaceHostRepaintThrottleTest {

    private val tenAtMost = SurfaceHostLimits(maxRepaintsPerSecond = 10)

    private fun TestScope.throttled(
        limits: SurfaceHostLimits = tenAtMost,
        transport: SduiTransport? = null,
    ) = SurfaceHost(transport = transport, coroutineScope = backgroundScope, limits = limits)

    private fun node(id: String, label: Int? = null) = buildJsonObject {
        put("id", id)
        put("component", "Leaf")
        if (label != null) put("label", label)
    }

    private fun update(vararg nodes: JsonObject) = UpdateComponents("s", nodes.toList())

    private fun data(path: String, value: JsonElement) = UpdateDataModel("s", path, value)

    private fun SurfaceState.label(id: String): String? =
        (components[id]?.props?.get("label") as? JsonPrimitive)?.content

    /** `{"<key>": "<x * length>"}` as a model holds it; its encoded size is [length] + 8. */
    private fun text(length: Int) = JsonPrimitive("x".repeat(length))

    private class Writes(state: SurfaceState) {
        var count = 0
        private val handle = Snapshot.registerGlobalWriteObserver {
            if (it === state.components) count++
        }

        fun stop() = handle.dispose()
    }

    private class StubRenderer : CatalogRenderer {
        override val catalogId: String = "urn:test:repaint"
        override val supportedComponentNames: Set<String> = setOf("Leaf")

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) = Unit
    }

    @Test
    fun theRateIsOptInAndTheA2aPresetTakesTen() {
        assertNull(SurfaceHostLimits().maxRepaintsPerSecond)
        assertEquals(10, SurfaceHostLimits.A2A.maxRepaintsPerSecond)
        assertFailsWith<IllegalArgumentException> { SurfaceHostLimits(maxRepaintsPerSecond = 0) }
    }

    @Test
    fun aWindowHasALeadingEdgeAndATrailingEdge() = runTest {
        val host = throttled()
        host.apply(CreateSurface("s", components = listOf(node("root"), node("c1", 0))))
        val surface = host.surfaces.getValue("s")
        assertEquals("0", surface.label("c1"), "createSurface is visible at once")

        host.apply(update(node("c1", 1)))
        host.apply(update(node("c1", 2)))
        host.apply(update(node("c2")))
        assertEquals("0", surface.label("c1"))
        assertNull(surface.components["c2"])
        advanceTimeBy(99)
        runCurrent()
        assertEquals("0", surface.label("c1"), "nothing at 99 ms")
        assertNull(surface.components["c2"])
        advanceTimeBy(1)
        runCurrent()
        assertEquals("2", surface.label("c1"), "the last change of the window, with no message")
        assertTrue("c2" in surface.components)
        assertEquals(emptyList(), host.emittedErrors.toList())

        advanceTimeBy(200)
        runCurrent()
        host.apply(update(node("c1", 3)))
        assertEquals("3", surface.label("c1"), "after a quiet window the first update is at once")

        // c1 changed and reverted inside one window: the tick has nothing to write.
        val writes = Writes(surface)
        try {
            host.apply(update(node("c1", 4)))
            host.apply(update(node("c1", 3)))
            assertEquals("3", surface.label("c1"))
            advanceTimeBy(100)
            runCurrent()
            assertEquals(0, writes.count, "a reverted change writes nothing")
        } finally {
            writes.stop()
        }
        assertEquals("3", surface.label("c1"))
    }

    @Test
    fun aBurstIsAppliedInFullWhileTheTreeChangesTenTimesASecond() = runTest {
        val host = throttled()
        host.apply(CreateSurface("s", components = listOf(node("root"), node("c1", 0))))
        advanceTimeBy(200)
        runCurrent()
        val surface = host.surfaces.getValue("s")
        val writes = Writes(surface)
        try {
            var writesBeforeASecond = -1
            repeat(100) { step ->
                host.apply(update(node("c1", step + 1)))
                advanceTimeBy(10)
                runCurrent()
                if (step == 98) writesBeforeASecond = writes.count
            }
            assertEquals(10, writesBeforeASecond, "the leading write, and ticks at 100 to 900 ms")
            assertEquals("100", surface.label("c1"), "the last message shows after the last tick")
            assertEquals(emptyList(), host.emittedErrors.toList())
        } finally {
            writes.stop()
        }
    }

    @Test
    fun ingressJudgesTheAppliedStateNotTheShownOne() = runTest {
        val host =
            throttled(SurfaceHostLimits(maxComponentsPerSurface = 3, maxRepaintsPerSecond = 10))
        host.apply(CreateSurface("s", components = listOf(node("root"))))
        val surface = host.surfaces.getValue("s")
        host.apply(update(node("c1")))
        host.apply(update(node("c2")))
        assertEquals(emptyList(), host.emittedErrors.toList())
        host.apply(update(node("c3")))
        val error = assertIs<A2uiError.Validation>(host.emittedErrors.single())
        assertEquals("/components", error.path)
        assertEquals(1, surface.components.size, "c1 and c2 are applied and not yet shown")
    }

    @Test
    fun aStagedRootIsTheRootTheNextUpdateSees() = runTest {
        val host = throttled()
        host.apply(CreateSurface("s"))
        val surface = host.surfaces.getValue("s")
        assertNull(surface.rootComponentId)
        host.apply(update(node("root")))
        host.apply(update(node("c1")))
        assertEquals(emptyList(), host.emittedErrors.toList(), "the second update sees the root")
        assertNull(surface.rootComponentId)
        assertTrue(surface.components.isEmpty())
        advanceTimeBy(100)
        runCurrent()
        assertEquals("root", surface.rootComponentId)
        assertEquals(setOf("root", "c1"), surface.components.keys.toSet())
    }

    @Test
    fun theByteLimitJudgesTheAppliedModelAndTheShownOneTrails() = runTest {
        val host = throttled(SurfaceHostLimits(maxDataModelBytes = 64, maxRepaintsPerSecond = 10))
        host.apply(CreateSurface("s"))
        val model = host.surfaces.getValue("s").dataModel
        host.apply(data("/a", text(22)))
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertEquals(JsonObject(emptyMap()), model.root, "the model shown is unchanged")
        assertNull(model["/a"])

        // Alone it fits; with /a applied it does not.
        host.apply(data("/b", text(36)))
        val error = assertIs<A2uiError.Validation>(host.emittedErrors.single())
        assertEquals("data_write_rejected", error.detailCode)
        advanceTimeBy(100)
        runCurrent()
        assertEquals(setOf("a"), model.root.keys)
        assertEquals(text(22), model["/a"])
    }

    @Test
    fun aLocalWriteIsShownAtOnceWithTheStagedAgentWrites() = runTest {
        val host = throttled()
        host.apply(CreateSurface("s", dataModel = JsonObject(emptyMap())))
        val surface = host.surfaces.getValue("s")
        val model = surface.dataModel
        host.apply(data("/x", JsonPrimitive(1)))
        host.apply(data("/y", JsonPrimitive(1)))
        assertEquals(JsonObject(emptyMap()), model.root)

        assertNull(model.trySet("/x", JsonPrimitive(2)))
        assertEquals(
            buildJsonObject {
                put("x", 2)
                put("y", 1)
            },
            model.root,
        )

        host.apply(data("/x", JsonPrimitive(3)))
        assertEquals(JsonPrimitive(2), model["/x"], "the agent's next write waits for the tick")
        advanceTimeBy(100)
        runCurrent()
        assertEquals(JsonPrimitive(3), model["/x"])

        host.apply(data("/w", JsonPrimitive(4)))
        val scope = RenderScope(surface, StubRenderer())
        assertTrue(scope.writeScoped("/z", JsonPrimitive(5)))
        assertEquals(JsonPrimitive(5), model["/z"], "a scoped write is shown at once")
    }

    @Test
    fun deletingASurfaceInsideAWindowLeavesNothingStaged() = runTest {
        val host = throttled()
        host.apply(CreateSurface("s", components = listOf(node("root"))))
        val old = host.surfaces.getValue("s")
        host.apply(update(node("c1")))
        host.apply(data("/a", JsonPrimitive(1)))

        host.apply(DeleteSurface("s"))
        assertFalse("s" in host.surfaces)
        assertTrue(old.components.isEmpty())
        assertNull(old.rootComponentId)
        assertEquals(JsonObject(emptyMap()), old.dataModel.root)

        advanceTimeBy(100)
        runCurrent()
        assertTrue(old.components.isEmpty(), "the tick publishes nothing into a deleted surface")
        assertEquals(JsonObject(emptyMap()), old.dataModel.root)

        host.apply(CreateSurface("s", components = listOf(node("root"))))
        val fresh = host.surfaces.getValue("s")
        assertNotSame(old, fresh)
        assertEquals(
            setOf("root"),
            fresh.components.keys.toSet(),
            "the new surface is visible at once",
        )
    }

    @Test
    fun aCancelledScopePublishesAtOnce() = runTest {
        val scope = CoroutineScope(Job()).also { it.cancel() }
        val host = SurfaceHost(coroutineScope = scope, limits = tenAtMost)
        host.apply(CreateSurface("s", components = listOf(node("root"), node("c1", 0))))
        val surface = host.surfaces.getValue("s")
        host.apply(update(node("c1", 1)))
        assertEquals("1", surface.label("c1"))
        host.apply(update(node("c1", 2)))
        assertEquals("2", surface.label("c1"))
    }

    @Test
    fun aDeadScopeIsReportedOncePerSurfaceOutsideTheLock() = runTest {
        val scope = CoroutineScope(Job()).also { it.cancel() }
        val recorder = LockRecorder()
        val host = SurfaceHost(transport = recorder, coroutineScope = scope, limits = tenAtMost)
        recorder.host = host
        val lines = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = {
            lines += it
            recorder.record()
        }
        try {
            host.apply(CreateSurface("s", components = listOf(node("root"), node("c1", 0))))
            repeat(3) { host.apply(update(node("c1", it + 1))) }
        } finally {
            SduiDiagnostics.handler = original
        }
        assertEquals(1, lines.count { "cancelled" in it }, "$lines")
        assertTrue(recorder.held.isNotEmpty() && recorder.held.none { it }, "${recorder.held}")
    }

    @Test
    fun aScopeCancelledMidWindowPublishesWhatIsStaged() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val host = SurfaceHost(coroutineScope = scope, limits = tenAtMost)
        host.apply(CreateSurface("s", components = listOf(node("root"), node("c1", 0))))
        val surface = host.surfaces.getValue("s")
        runCurrent()
        host.apply(update(node("c1", 1)))
        advanceTimeBy(50)
        runCurrent()
        assertEquals("0", surface.label("c1"))
        scope.cancel()
        runCurrent()
        assertEquals("1", surface.label("c1"))
    }

    @Test
    fun aScopeCancelledBeforeTheTickRunsStillPublishes() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val host = SurfaceHost(coroutineScope = scope, limits = tenAtMost)
        host.apply(CreateSurface("s", components = listOf(node("root"), node("c1", 0))))
        val surface = host.surfaces.getValue("s")
        host.apply(update(node("c1", 1)))
        assertEquals("0", surface.label("c1"))
        scope.cancel()
        runCurrent()
        assertEquals("1", surface.label("c1"), "the tick's finally ran although it never resumed")
        host.apply(update(node("c1", 2)))
        assertEquals("2", surface.label("c1"), "later updates are at once")
    }

    @Test
    fun oneSurfacesWindowDoesNotDelayAnother() = runTest {
        val host = throttled()
        host.apply(CreateSurface("s", components = listOf(node("root"), node("c1", 0))))
        host.apply(CreateSurface("t", components = listOf(node("root"), node("c1", 0))))
        advanceTimeBy(200)
        runCurrent()
        val s = host.surfaces.getValue("s")
        val t = host.surfaces.getValue("t")

        host.apply(update(node("c1", 1)))
        host.apply(update(node("c1", 2)))
        assertEquals("1", s.label("c1"), "s opened a window and holds the second update")
        host.apply(UpdateComponents("t", listOf(node("c1", 7))))
        assertEquals("7", t.label("c1"), "t's first update is at once")
    }

    @Test
    fun aHostWithoutTheLimitPublishesOnEveryMessage() = runTest {
        val host =
            SurfaceHost(
                coroutineScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
            )
        host.apply(CreateSurface("s", components = listOf(node("root"), node("c1", 0))))
        val surface = host.surfaces.getValue("s")
        repeat(5) { n ->
            host.apply(update(node("c1", n + 1)))
            assertEquals("${n + 1}", surface.label("c1"))
            host.apply(data("/n", JsonPrimitive(n)))
            assertEquals(JsonPrimitive(n), surface.dataModel["/n"])
        }
    }

    private class LockRecorder : SduiTransport {
        lateinit var host: SurfaceHost
        val held = mutableListOf<Boolean>()
        var surfaceId = "s"

        /** The surface as created, for a callout after it left the host. */
        var captured: SurfaceState? = null

        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) = record()

        fun record() {
            held += (host.surfaces[surfaceId] ?: captured)?.stageLockHeld ?: false
        }
    }

    /** Runs [block] with a diagnostics sink that records the lock state of surface "s" too. */
    private fun withRecordedLock(recorder: LockRecorder, block: () -> Unit) {
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { recorder.record() }
        try {
            block()
        } finally {
            SduiDiagnostics.handler = original
        }
    }

    @Test
    fun aRefusedStagedDataWriteIsReportedOutsideTheLock() = runTest {
        val recorder = LockRecorder()
        val host =
            throttled(
                SurfaceHostLimits(maxDataModelBytes = 64, maxRepaintsPerSecond = 10),
                recorder,
            )
        recorder.host = host
        withRecordedLock(recorder) {
            host.apply(CreateSurface("s"))
            host.apply(data("/a", text(22)))
            host.apply(data("/b", text(36)))
        }
        assertTrue(recorder.held.isNotEmpty(), "the refusal was sent")
        assertTrue(recorder.held.none { it }, "${recorder.held}")
    }

    @Test
    fun deletingInsideAWindowCallsOutOutsideTheLock() = runTest {
        val recorder = LockRecorder()
        val host = throttled(transport = recorder)
        recorder.host = host
        withRecordedLock(recorder) {
            host.apply(CreateSurface("s", components = listOf(node("root"))))
            recorder.captured = host.surfaces.getValue("s")
            host.apply(update(node("c1")))
            host.apply(DeleteSurface("s"))
            host.apply(data("/a", JsonPrimitive(1)))
        }
        assertTrue(recorder.held.isNotEmpty())
        assertTrue(recorder.held.none { it }, "${recorder.held}")
    }

    @Test
    fun aComponentLimitRefusalIsReportedOutsideTheLock() = runTest {
        val recorder = LockRecorder()
        val host =
            throttled(
                SurfaceHostLimits(maxComponentsPerSurface = 2, maxRepaintsPerSecond = 10),
                recorder,
            )
        recorder.host = host
        withRecordedLock(recorder) {
            host.apply(CreateSurface("s", components = listOf(node("root"))))
            host.apply(update(node("c1")))
            host.apply(update(node("c2")))
        }
        assertTrue(recorder.held.isNotEmpty(), "the refusal was sent")
        assertTrue(recorder.held.none { it }, "${recorder.held}")
    }

    @Test
    fun aRefusedLeadingEdgeDataWriteIsReportedOutsideTheLock() = runTest {
        val recorder = LockRecorder()
        val host =
            throttled(
                SurfaceHostLimits(maxDataModelBytes = 64, maxRepaintsPerSecond = 10),
                recorder,
            )
        recorder.host = host
        withRecordedLock(recorder) {
            host.apply(CreateSurface("s"))
            advanceTimeBy(200)
            runCurrent()
            host.apply(data("/a", text(80)))
        }
        assertEquals(1, host.emittedErrors.size, "the leading write is refused")
        assertTrue(recorder.held.isNotEmpty())
        assertTrue(recorder.held.none { it }, "${recorder.held}")
    }
}
