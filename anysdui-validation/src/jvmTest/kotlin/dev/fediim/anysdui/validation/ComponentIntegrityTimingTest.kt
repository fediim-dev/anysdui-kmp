package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * #375 DoD: the ingress integrity checks stay linear, so a 200-component surface (the C6 cap)
 * validates in under 50 ms. The 50 ms are the test thread's CPU time: on the wall clock the
 * bound also timed how long the thread waited for a core beside other test tasks, which is not
 * validation work. A check that grew slower still burns the CPU.
 */
class ComponentIntegrityTimingTest {

    private fun column(id: String, children: List<String>): JsonObject = buildJsonObject {
        put("id", id)
        put("component", "Column")
        putJsonArray("children") { children.forEach { add(it) } }
    }

    private val declared: (JsonObject) -> List<String>? = { node ->
        (node["children"] as JsonArray).map { (it as JsonPrimitive).content }
    }

    private fun validate(nodes: List<JsonObject>) {
        val candidate = nodes.associateBy { (it.getValue("id") as JsonPrimitive).content }
        ComponentIntegrity.messageErrors(
            nodes,
            "s1",
            MAX_COMPONENT_NESTING_DEPTH,
            checkIdentifiers = true,
        )
        ComponentIntegrity.depthError(candidate, "s1", MAX_COMPONENT_NESTING_DEPTH)
        ComponentIntegrity.graphErrors(candidate, candidate.keys, "c0", "s1", declared)
    }

    private val threads = java.lang.management.ManagementFactory.getThreadMXBean()

    private fun cpuTime(block: () -> Unit): kotlin.time.Duration {
        val before = threads.currentThreadCpuTime
        block()
        return (threads.currentThreadCpuTime - before).nanoseconds
    }

    @Test
    fun twoHundredComponentsValidateInUnderFiftyMilliseconds() {
        assertTrue(
            threads.isCurrentThreadCpuTimeSupported,
            "this JVM does not report a thread's CPU time",
        )
        val ids = (0 until 200).map { "c$it" }
        // A spine 50 deep, the remaining 150 components hanging off its last node.
        val deepTree = ids.mapIndexed { i, id ->
            column(
                id,
                when {
                    i < 48 -> listOf(ids[i + 1])
                    i == 48 -> ids.drop(49)
                    else -> emptyList()
                },
            )
        }
        // The edge-heaviest graph 200 components allow: every component lists the other 199.
        val dense = ids.map { id -> column(id, ids - id) }

        for ((shape, nodes) in
            listOf("a tree 50 deep" to deepTree, "200 nodes listing each other" to dense)) {
            repeat(5) { validate(nodes) }
            // The fastest of five: one cold run times the JIT, not the checks.
            val elapsed = (1..5).minOf { cpuTime { validate(nodes) } }
            assertTrue(elapsed < 50.milliseconds, "$shape took $elapsed of CPU time")
        }
    }
}
