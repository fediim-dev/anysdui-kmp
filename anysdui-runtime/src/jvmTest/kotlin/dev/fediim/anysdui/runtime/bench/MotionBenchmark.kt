package dev.fediim.anysdui.runtime.bench

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceState
import java.io.File
import java.util.concurrent.locks.LockSupport
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.AfterClass

/**
 * The state-transition benchmark (RFC-0006 MOT-02); method and results are in
 * `docs/eval/motion-benchmark.md`.
 *
 * [Invariant] Excluded from `jvmTest`; runs only through `make bench-motion`. Results go to
 * `<bench.outDir>/motion-benchmark.json` and stdout. [Invariant] A test fails only when its numbers
 * would be invalid (no frames, flips off schedule), never on speed. [Invariant] Frame `k` is due at
 * `start + k × 16.667 ms`; a tick missed while a frame overruns is skipped and counted, never
 * caught up. Each variant runs in a fresh scene, back to back.
 */
class MotionBenchmark {

    @Test fun steady200() = measure(MotionBenchScenarios.steady200())

    @Test fun flip10hz() = measure(MotionBenchScenarios.flip10hz())

    private class Variant(val label: String, val motion: Boolean, val colour: ColourRead)

    private fun variants(): List<Variant> {
        val list =
            mutableListOf(
                Variant("no motion, resourceToken", false, plainColour),
                Variant("motion, resourceToken", true, plainColour),
            )
        accessorColour?.let {
            list += Variant("no motion, animatedColor", false, it)
            list += Variant("motion, animatedColor", true, it)
        }
        return list
    }

    private fun measure(scenario: MotionBenchScenarios.Scenario) {
        val perVariant = LinkedHashMap<String, PhaseResult>()
        for (variant in variants()) {
            val result = runVariant(scenario, variant)
            perVariant[variant.label] = result
            assertTrue(result.framesRendered > 0, "no frame was measured")
            scenario.flipPeriodMillis?.let {
                val tolerance = max(2, result.writesExpected / 20)
                assertTrue(
                    kotlin.math.abs(result.writesApplied - result.writesExpected) <= tolerance,
                    "applied ${result.writesApplied} flips, expected ${result.writesExpected} ± $tolerance",
                )
            }
        }
        results[scenario.name] = buildJsonObject {
            perVariant.forEach { (label, phase) -> put(label, phase.toJson()) }
        }
        println(table(scenario.name, perVariant))
    }

    private fun runVariant(
        scenario: MotionBenchScenarios.Scenario,
        variant: Variant,
    ): PhaseResult {
        val state = SurfaceState(MotionBenchScenarios.SURFACE_ID, MotionBenchScenarios.CATALOG_ID)
        state.apply(scenario.surface)
        state.updateTheme(MotionBenchScenarios.theme(variant.motion))
        val compositions = LongArray(1)
        val renderer = MotionBenchRenderer(compositions, variant.colour)
        val scene =
            ImageComposeScene(SCENE_WIDTH, SCENE_HEIGHT, Density(1f), Dispatchers.Unconfined) {
                SduiSurface(state, renderer)
            }
        try {
            return runPhase(scenario, state, scene, compositions)
        } finally {
            scene.close()
        }
    }

    private fun runPhase(
        scenario: MotionBenchScenarios.Scenario,
        state: SurfaceState,
        scene: ImageComposeScene,
        compositions: LongArray,
    ): PhaseResult {
        val flipNanos = scenario.flipPeriodMillis?.let { it * 1_000_000L }
        val start = System.nanoTime()
        val measureStart = start + warmupNanos
        val end = measureStart + measureNanos
        val frameNanos = LongArray(((warmupNanos + measureNanos) / FRAME_PERIOD_NANOS + 2).toInt())
        val flipCount = flipNanos?.let { ((warmupNanos + measureNanos) / it + 2).toInt() } ?: 0
        val flipCostNanos = LongArray(flipCount)

        var frames = 0
        var missedTicks = 0
        var measuring = false
        var firstMeasuredFlip = 0
        var compositionsAtStart = 0L
        var windowStart = 0L
        var startCounters: JvmCounters? = null
        var nextFlip = 0
        var tick = 0L
        while (true) {
            val tickTime = start + tick * FRAME_PERIOD_NANOS
            if (tickTime >= end) break
            parkUntil(tickTime)
            if (!measuring && tickTime >= measureStart) {
                measuring = true
                firstMeasuredFlip = nextFlip
                compositionsAtStart = compositions[0]
                startCounters = JvmCounters.read()
                windowStart = System.nanoTime()
            }
            if (flipNanos != null) {
                val now = System.nanoTime()
                // Every flip that fell due is applied before the frame; a flip is the whole write.
                while (nextFlip < flipCount && start + nextFlip * flipNanos <= now) {
                    val t0 = System.nanoTime()
                    state.apply(
                        UpdateDataModel(
                            MotionBenchScenarios.SURFACE_ID,
                            "/flag",
                            JsonPrimitive(nextFlip % 2 == 0),
                        )
                    )
                    flipCostNanos[nextFlip] = System.nanoTime() - t0
                    nextFlip++
                }
            }
            val renderStart = System.nanoTime()
            scene.render(renderStart - start)
            val renderEnd = System.nanoTime()
            if (measuring) frameNanos[frames++] = renderEnd - renderStart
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
        val measuredFlips = nextFlip - firstMeasuredFlip
        val scheduled =
            if (flipNanos == null) 0
            else
                ((end - start + flipNanos - 1) / flipNanos).toInt().coerceAtMost(flipCount) -
                    firstMeasuredFlip
        val none = Distribution.ofNanos(LongArray(0), 0)
        return PhaseResult(
            phase = "measured",
            durationSeconds = seconds,
            framesRendered = frames,
            framesWithWrites = 0,
            missedTicks = missedTicks,
            writesApplied = measuredFlips,
            writesExpected = scheduled,
            staleFrames = 0,
            frameTime = Distribution.ofNanos(frameNanos, frames),
            writeCost =
                if (flipNanos == null) none
                else
                    Distribution.ofNanos(
                        flipCostNanos.copyOfRange(firstMeasuredFlip, nextFlip),
                        measuredFlips,
                    ),
            writeToFrameLatency = none,
            compositions = CompositionStats(compositions[0] - compositionsAtStart, 0, 0, 0),
            threadAllocMbPerSecond = (endCounters.threadBytes - begin.threadBytes) / 1e6 / seconds,
            allThreadsAllocMbPerSecond =
                JvmCounters.allThreadDelta(begin, endCounters) / 1e6 / seconds,
            gcCount = endCounters.gcCount - begin.gcCount,
            gcMsPerSecond = (endCounters.gcTimeMs - begin.gcTimeMs) / seconds,
            loadAverageStart = begin.loadAverage,
            loadAverageEnd = endCounters.loadAverage,
        )
    }

    private fun table(scenario: String, phases: Map<String, PhaseResult>): String {
        fun d(value: Double) = "%.2f".format(value)
        val labels = phases.keys.toList()
        val rows =
            listOf<Pair<String, (PhaseResult) -> String>>(
                "Frames rendered / missed ticks" to { "${it.framesRendered} / ${it.missedTicks}" },
                "Frame time p50 (ms)" to { d(it.frameTime.p50) },
                "Frame time p95 (ms)" to { d(it.frameTime.p95) },
                "Frame time p99 (ms)" to { d(it.frameTime.p99) },
                "Frame time max (ms)" to { d(it.frameTime.max) },
                "Flips applied" to { "${it.writesApplied}" },
                "Compositions of leaves" to { "${it.compositions.total}" },
                "Allocation, benchmark thread (MB/s)" to { d(it.threadAllocMbPerSecond) },
                "Allocation, all threads (MB/s)" to { d(it.allThreadsAllocMbPerSecond) },
                "GC collections / time (ms/s)" to { "${it.gcCount} / ${d(it.gcMsPerSecond)}" },
                "System load average (1 min), start / end" to
                    {
                        "${d(it.loadAverageStart)} / ${d(it.loadAverageEnd)}"
                    },
            )
        return buildString {
            appendLine("#### $scenario")
            appendLine()
            appendLine("| Metric | ${labels.joinToString(" | ")} |")
            appendLine("|---|${labels.joinToString("") { "---|" }}")
            rows.forEach { (metric, value) ->
                appendLine(
                    "| $metric | ${labels.joinToString(" | ") { value(phases.getValue(it)) }} |"
                )
            }
        }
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
                    put("maxHeapMb", runtime.maxMemory() / (1024 * 1024))
                }
                putJsonObject("settings") {
                    put("warmupSeconds", warmupSeconds)
                    put("measureSeconds", measureSeconds)
                    put("frameHz", FRAME_HZ)
                    put(
                        "scene",
                        "ImageComposeScene ${SCENE_WIDTH}x$SCENE_HEIGHT, density 1, headless CPU raster",
                    )
                }
                putJsonObject("scenarios") {
                    results.forEach { (name, result) -> put(name, result) }
                }
            }
            val outDir = File(System.getProperty("bench.outDir", "build/bench")).apply { mkdirs() }
            val file = File(outDir, "motion-benchmark.json")
            file.writeText(
                Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), report)
            )
            println("Motion benchmark results: ${file.absolutePath}")
        }
    }
}
