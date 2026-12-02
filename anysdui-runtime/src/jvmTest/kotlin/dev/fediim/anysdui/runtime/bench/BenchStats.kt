package dev.fediim.anysdui.runtime.bench

import java.lang.management.ManagementFactory
import kotlin.math.ceil
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** p50, p95, p99 and max of a sample of nanosecond durations, in milliseconds. */
internal class Distribution(val p50: Double, val p95: Double, val p99: Double, val max: Double) {
    fun toJson(): JsonObject = buildJsonObject {
        put("p50Ms", p50)
        put("p95Ms", p95)
        put("p99Ms", p99)
        put("maxMs", max)
    }

    companion object {
        /** Summarises the first [count] entries of [nanos]; an empty sample is all zeros. */
        fun ofNanos(nanos: LongArray, count: Int): Distribution {
            if (count == 0) return Distribution(0.0, 0.0, 0.0, 0.0)
            val sorted = nanos.copyOf(count).also { it.sort() }
            return Distribution(
                p50 = percentile(sorted, 50.0) / 1e6,
                p95 = percentile(sorted, 95.0) / 1e6,
                p99 = percentile(sorted, 99.0) / 1e6,
                max = sorted.last() / 1e6,
            )
        }

        /**
         * Nearest-rank percentile of an ascending, non-empty [sorted] sample: the value at rank
         * ⌈p/100 · n⌉.
         */
        fun percentile(sorted: LongArray, p: Double): Long {
            val rank = ceil(p / 100.0 * sorted.size).toInt().coerceIn(1, sorted.size)
            return sorted[rank - 1]
        }
    }
}

/** Min, median and max of per-instance composition counts, plus the total. */
internal class CompositionStats(val total: Long, val min: Int, val median: Int, val max: Int) {
    fun toJson(): JsonObject = buildJsonObject {
        put("total", total)
        put("perInstanceMin", min)
        put("perInstanceMedian", median)
        put("perInstanceMax", max)
    }

    companion object {
        fun of(counts: IntArray): CompositionStats {
            val sorted = counts.sortedArray()
            return CompositionStats(
                total = counts.sumOf { it.toLong() },
                min = sorted.first(),
                median = sorted[(sorted.size - 1) / 2],
                max = sorted.last(),
            )
        }
    }
}

/**
 * JVM counters read at the start and end of a measured window: allocated bytes on the benchmark
 * thread and summed over all live threads, GC count and time, and the host's one-minute load
 * average (-1 when the platform does not report it).
 *
 * [Invariant] Thread totals are per thread id, so a thread started inside the window counts from
 * zero and one that ended inside it is dropped.
 */
internal class JvmCounters
private constructor(
    val threadBytes: Long,
    val allThreadBytes: Map<Long, Long>,
    val gcCount: Long,
    val gcTimeMs: Long,
    val loadAverage: Double,
) {
    companion object {
        private val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean

        fun read(): JvmCounters {
            val ids = threads.allThreadIds
            val bytes = threads.getThreadAllocatedBytes(ids)
            val gcs = ManagementFactory.getGarbageCollectorMXBeans()
            return JvmCounters(
                threadBytes = threads.currentThreadAllocatedBytes,
                allThreadBytes =
                    ids.indices.filter { bytes[it] >= 0 }.associate { ids[it] to bytes[it] },
                gcCount = gcs.sumOf { it.collectionCount.coerceAtLeast(0) },
                gcTimeMs = gcs.sumOf { it.collectionTime.coerceAtLeast(0) },
                loadAverage = ManagementFactory.getOperatingSystemMXBean().systemLoadAverage,
            )
        }

        /**
         * Bytes allocated by all threads alive at [end], counted from [start] (or zero for new
         * threads).
         */
        fun allThreadDelta(start: JvmCounters, end: JvmCounters): Long =
            end.allThreadBytes.entries.sumOf { (id, bytes) ->
                bytes - (start.allThreadBytes[id] ?: 0L)
            }
    }
}

/** The measured window of one phase (control or writes) of one scenario. */
internal class PhaseResult(
    val phase: String,
    val durationSeconds: Double,
    val framesRendered: Int,
    val framesWithWrites: Int,
    val missedTicks: Int,
    val writesApplied: Int,
    val writesExpected: Int,
    val staleFrames: Int,
    val frameTime: Distribution,
    val writeCost: Distribution,
    val writeToFrameLatency: Distribution,
    val compositions: CompositionStats,
    val threadAllocMbPerSecond: Double,
    val allThreadsAllocMbPerSecond: Double,
    val gcCount: Long,
    val gcMsPerSecond: Double,
    val loadAverageStart: Double,
    val loadAverageEnd: Double,
) {
    val writesPerSecond: Double
        get() = writesApplied / durationSeconds

    val compositionsPerWrite: Double
        get() = if (writesApplied == 0) 0.0 else compositions.total.toDouble() / writesApplied

    fun toJson(): JsonObject = buildJsonObject {
        put("durationSeconds", durationSeconds)
        put("framesRendered", framesRendered)
        put("framesWithWrites", framesWithWrites)
        put("missedTicks", missedTicks)
        put("writesApplied", writesApplied)
        put("writesExpected", writesExpected)
        put("writesPerSecond", writesPerSecond)
        put("staleFrames", staleFrames)
        put("frameTime", frameTime.toJson())
        put("writeCost", writeCost.toJson())
        put("writeToFrameLatency", writeToFrameLatency.toJson())
        put("compositions", compositions.toJson())
        put("compositionsPerWrite", compositionsPerWrite)
        put("threadAllocMbPerSecond", threadAllocMbPerSecond)
        put("allThreadsAllocMbPerSecond", allThreadsAllocMbPerSecond)
        put("gcCount", gcCount)
        put("gcMsPerSecond", gcMsPerSecond)
        put("loadAverageStart", loadAverageStart)
        put("loadAverageEnd", loadAverageEnd)
    }
}

/** Renders one scenario's control and write phases as a markdown table. */
internal fun markdownTable(scenario: String, control: PhaseResult, writes: PhaseResult): String {
    fun d(value: Double) = "%.2f".format(value)
    fun dist(x: Distribution) = "${d(x.p50)} / ${d(x.p95)} / ${d(x.p99)} / ${d(x.max)}"
    val rows =
        listOf(
            "Measured duration (s)" to (d(control.durationSeconds) to d(writes.durationSeconds)),
            "Frames rendered / missed ticks" to
                ("${control.framesRendered} / ${control.missedTicks}" to
                    "${writes.framesRendered} / ${writes.missedTicks}"),
            "Writes applied (per s)" to
                ("0" to "${writes.writesApplied} (${d(writes.writesPerSecond)})"),
            "Frames that applied writes" to ("0" to "${writes.framesWithWrites}"),
            "Frame time p50 / p95 / p99 / max (ms)" to
                (dist(control.frameTime) to dist(writes.frameTime)),
            "Write cost p50 / p95 / p99 / max (ms)" to ("—" to dist(writes.writeCost)),
            "Write-to-frame latency p50 / p95 / p99 / max (ms)" to
                ("—" to dist(writes.writeToFrameLatency)),
            "Compositions total" to
                ("${control.compositions.total}" to "${writes.compositions.total}"),
            "Compositions per write" to ("—" to d(writes.compositionsPerWrite)),
            "Compositions per instance min / median / max" to
                ("${control.compositions.min} / ${control.compositions.median} / ${control.compositions.max}" to
                    "${writes.compositions.min} / ${writes.compositions.median} / ${writes.compositions.max}"),
            "Allocation, benchmark thread (MB/s)" to
                (d(control.threadAllocMbPerSecond) to d(writes.threadAllocMbPerSecond)),
            "Allocation, all threads (MB/s)" to
                (d(control.allThreadsAllocMbPerSecond) to d(writes.allThreadsAllocMbPerSecond)),
            "GC collections / time (ms/s)" to
                ("${control.gcCount} / ${d(control.gcMsPerSecond)}" to
                    "${writes.gcCount} / ${d(writes.gcMsPerSecond)}"),
            "Stale frames" to ("—" to "${writes.staleFrames}"),
            "System load average (1 min), start / end" to
                ("${d(control.loadAverageStart)} / ${d(control.loadAverageEnd)}" to
                    "${d(writes.loadAverageStart)} / ${d(writes.loadAverageEnd)}"),
        )
    return buildString {
        appendLine("#### $scenario")
        appendLine()
        appendLine("| Metric | Control (no writes) | 60 writes/s |")
        appendLine("|---|---|---|")
        rows.forEach { (metric, values) ->
            appendLine("| $metric | ${values.first} | ${values.second} |")
        }
    }
}
