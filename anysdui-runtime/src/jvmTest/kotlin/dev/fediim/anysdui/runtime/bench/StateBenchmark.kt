package dev.fediim.anysdui.runtime.bench

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceState
import java.io.File
import java.util.concurrent.locks.LockSupport
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.AfterClass

/**
 * The DataModel binding and recomposition benchmark; method and results are in
 * `docs/eval/state-benchmark.md`.
 *
 * [Invariant] Excluded from `jvmTest` (so from `test-ci`); runs only through `make bench-state`.
 * Results go to `<bench.outDir>/state-benchmark.json` and stdout. [Invariant] A test fails only
 * when its numbers would be invalid (a stale frame, a write rate off schedule, a frame that applied
 * writes but recomposed nothing), never on speed.
 */
class StateBenchmark {

    @Test fun bindings500() = measure(BenchScenarios.bindings500())

    @Test fun bindings1000() = measure(BenchScenarios.bindings1000())

    @Test fun template500() = measure(BenchScenarios.template500())

    private fun measure(scenario: BenchScenario) {
        val state = SurfaceState(BenchScenarios.SURFACE_ID, BenchScenarios.CATALOG_ID)
        state.apply(scenario.surface)
        val recorder = BenchRecorder(scenario)
        val renderer = BenchRenderer(recorder)
        val scene =
            ImageComposeScene(SCENE_WIDTH, SCENE_HEIGHT, Density(1f), Dispatchers.Unconfined) {
                SduiSurface(state, renderer)
            }
        try {
            val control = runPhase("control", scene, state, recorder, writes = null)
            val writeCount = ((warmupNanos + measureNanos) / FRAME_PERIOD_NANOS + FRAME_HZ).toInt()
            val writes =
                runPhase(
                    "writes",
                    scene,
                    state,
                    recorder,
                    BenchScenarios.writes(scenario, writeCount),
                )
            results[scenario.name] = buildJsonObject {
                put("control", control.toJson())
                put("writes", writes.toJson())
            }
            println(markdownTable(scenario.name, control, writes))

            assertEquals(0, writes.staleFrames, "a frame did not show a write applied before it")
            val tolerance = max(1, writes.writesExpected / 100)
            assertTrue(
                abs(writes.writesApplied - writes.writesExpected) <= tolerance,
                "applied ${writes.writesApplied} writes, expected ${writes.writesExpected} ± $tolerance",
            )
            assertTrue(
                abs(writes.writesPerSecond - FRAME_HZ) <= FRAME_HZ * 0.01,
                "achieved ${writes.writesPerSecond} writes/s, expected $FRAME_HZ ± 1%",
            )
            // One composition per frame that applied writes, not per write: after #403 each write
            // recomposes
            // only its reader, and writes queued behind an overrunning frame can share one reader.
            assertTrue(
                writes.compositions.total >= writes.framesWithWrites,
                "a frame applied writes but recomposed nothing",
            )
        } finally {
            scene.close()
        }
    }

    /**
     * Runs one warm-up plus measured window. Frame `k` is due at `start + k × period`, and so is
     * write `k`. At each rendered tick every due write is applied first, then one frame is
     * rendered; ticks that pass while a frame overruns are skipped and counted, never caught up.
     */
    private fun runPhase(
        phase: String,
        scene: ImageComposeScene,
        state: SurfaceState,
        recorder: BenchRecorder,
        writes: BenchWrites?,
    ): PhaseResult {
        val start = System.nanoTime()
        val measureStart = start + warmupNanos
        val end = measureStart + measureNanos
        val frameNanos = LongArray(((warmupNanos + measureNanos) / FRAME_PERIOD_NANOS + 2).toInt())
        val writeCount = writes?.messages?.size ?: 0
        val writeCostNanos = LongArray(writeCount)
        val latencyNanos = LongArray(writeCount)

        var frames = 0
        var framesWithWrites = 0
        var missedTicks = 0
        var staleFrames = 0
        var measuring = false
        var firstMeasuredWrite = 0
        var windowStart = 0L
        var startCounters: JvmCounters? = null
        var nextWrite = 0
        var tick = 0L
        while (true) {
            val tickTime = start + tick * FRAME_PERIOD_NANOS
            if (tickTime >= end) break
            parkUntil(tickTime)
            if (!measuring && tickTime >= measureStart) {
                measuring = true
                recorder.resetCompositions()
                firstMeasuredWrite = nextWrite
                startCounters = JvmCounters.read()
                windowStart = System.nanoTime()
            }

            val batchStart = nextWrite
            if (writes != null) {
                val now = System.nanoTime()
                while (nextWrite < writeCount && start + nextWrite * FRAME_PERIOD_NANOS <= now) {
                    val t0 = System.nanoTime()
                    state.apply(writes.messages[nextWrite])
                    writeCostNanos[nextWrite] = System.nanoTime() - t0
                    nextWrite++
                }
            }
            val renderStart = System.nanoTime()
            scene.render(renderStart - start)
            val renderEnd = System.nanoTime()

            if (measuring) {
                frameNanos[frames++] = renderEnd - renderStart
                if (writes != null && batchStart < nextWrite) {
                    framesWithWrites++
                    for (w in batchStart until nextWrite) {
                        latencyNanos[w] = renderEnd - (start + w * FRAME_PERIOD_NANOS)
                    }
                    if (!frameShowsWrites(writes, recorder, batchStart, nextWrite)) staleFrames++
                }
            }

            val nextTick =
                max(
                    tick + 1,
                    (System.nanoTime() - start + FRAME_PERIOD_NANOS - 1) / FRAME_PERIOD_NANOS,
                )
            if (measuring) missedTicks += (nextTick - tick - 1).toInt()
            tick = nextTick
        }
        val windowEnd = System.nanoTime()
        val endCounters = JvmCounters.read()
        val begin = checkNotNull(startCounters) { "the measured window never started" }

        val seconds = (windowEnd - windowStart) / 1e9
        val measuredWrites = nextWrite - firstMeasuredWrite
        val scheduledBeforeEnd =
            ((end - start + FRAME_PERIOD_NANOS - 1) / FRAME_PERIOD_NANOS)
                .toInt()
                .coerceAtMost(writeCount)
        return PhaseResult(
            phase = phase,
            durationSeconds = seconds,
            framesRendered = frames,
            framesWithWrites = framesWithWrites,
            missedTicks = missedTicks,
            writesApplied = measuredWrites,
            writesExpected = if (writes == null) 0 else scheduledBeforeEnd - firstMeasuredWrite,
            staleFrames = staleFrames,
            frameTime = Distribution.ofNanos(frameNanos, frames),
            writeCost =
                Distribution.ofNanos(
                    writeCostNanos.copyOfRange(firstMeasuredWrite, nextWrite),
                    measuredWrites,
                ),
            writeToFrameLatency =
                Distribution.ofNanos(
                    latencyNanos.copyOfRange(firstMeasuredWrite, nextWrite),
                    measuredWrites,
                ),
            compositions = CompositionStats.of(recorder.compositions),
            threadAllocMbPerSecond = (endCounters.threadBytes - begin.threadBytes) / 1e6 / seconds,
            allThreadsAllocMbPerSecond =
                JvmCounters.allThreadDelta(begin, endCounters) / 1e6 / seconds,
            gcCount = endCounters.gcCount - begin.gcCount,
            gcMsPerSecond = (endCounters.gcTimeMs - begin.gcTimeMs) / seconds,
            loadAverageStart = begin.loadAverage,
            loadAverageEnd = endCounters.loadAverage,
        )
    }

    /**
     * True when, for each path written in `[from, until)`, the renderer composed that path's last
     * write.
     */
    private fun frameShowsWrites(
        writes: BenchWrites,
        recorder: BenchRecorder,
        from: Int,
        until: Int,
    ): Boolean {
        for (w in from until until) {
            val slot = writes.pathSlots[w]
            val overwrittenLater = (w + 1 until until).any { writes.pathSlots[it] == slot }
            if (!overwrittenLater && recorder.composedValues[slot] != writes.values[w]) return false
        }
        return true
    }

    private fun parkUntil(deadline: Long) {
        while (true) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) return
            LockSupport.parkNanos(remaining)
        }
    }

    companion object {
        private const val FRAME_HZ = 60L
        private const val FRAME_PERIOD_NANOS = 1_000_000_000L / FRAME_HZ
        private const val SCENE_WIDTH = 1280
        private const val SCENE_HEIGHT = 800

        private val warmupSeconds = System.getProperty("bench.warmupSeconds", "5").toLong()
        private val measureSeconds = System.getProperty("bench.measureSeconds", "30").toLong()
        private val warmupNanos = warmupSeconds * 1_000_000_000L
        private val measureNanos = measureSeconds * 1_000_000_000L
        private val results = LinkedHashMap<String, JsonObject>()

        /** The CPU brand string on macOS (`sysctl`), or `unknown` elsewhere or on failure. */
        private fun cpuName(): String =
            runCatching {
                val process = ProcessBuilder("sysctl", "-n", "machdep.cpu.brand_string").start()
                val output = process.inputStream.bufferedReader().readText().trim()
                output.takeIf { process.waitFor() == 0 && it.isNotEmpty() }
            }
                .getOrNull() ?: "unknown"

        @JvmStatic
        @AfterClass
        fun writeReport() {
            if (results.isEmpty()) return
            val runtime = Runtime.getRuntime()
            val report = buildJsonObject {
                putJsonObject("machine") {
                    put("osName", System.getProperty("os.name"))
                    put("osVersion", System.getProperty("os.version"))
                    put("osArch", System.getProperty("os.arch"))
                    put("availableProcessors", runtime.availableProcessors())
                    put("cpu", cpuName())
                    put("javaVersion", System.getProperty("java.version"))
                    put("javaVmName", System.getProperty("java.vm.name"))
                    put("maxHeapMb", runtime.maxMemory() / (1024 * 1024))
                }
                putJsonObject("settings") {
                    put("warmupSeconds", warmupSeconds)
                    put("measureSeconds", measureSeconds)
                    put("frameHz", FRAME_HZ)
                    put("writesPerSecond", FRAME_HZ)
                    put(
                        "scene",
                        "ImageComposeScene ${SCENE_WIDTH}x$SCENE_HEIGHT, density 1, headless CPU raster",
                    )
                    put("seed", BenchScenarios.SEED)
                }
                putJsonObject("scenarios") {
                    results.forEach { (name, result) -> put(name, result) }
                }
            }
            val outDir = File(System.getProperty("bench.outDir", "build/bench")).apply { mkdirs() }
            val file = File(outDir, "state-benchmark.json")
            file.writeText(
                Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), report)
            )
            println("State benchmark results: ${file.absolutePath}")
        }
    }
}
