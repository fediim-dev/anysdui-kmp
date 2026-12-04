package dev.fediim.anysdui.runtime.bench

import dev.fediim.anysdui.runtime.SurfaceState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pins the state benchmark's scenarios to the sizes #358 specifies; runs in test-ci, draws nothing.
 */
class StateBenchmarkScenariosTest {

    private fun leafBindingCounts(scenario: BenchScenario): List<Int> =
        scenario.surface.components
            .orEmpty()
            .filter { (it["component"] as JsonPrimitive).content == "BenchText" }
            .map { BenchScenarios.boundPropertyNames(it).size }

    private fun bindingPaths(scenario: BenchScenario): List<String> =
        scenario.surface.components.orEmpty().flatMap { component ->
            BenchScenarios.boundPropertyNames(component).map {
                ((component[it] as JsonObject)["@path"] as JsonPrimitive).content
            }
        }

    private fun loaded(scenario: BenchScenario): SurfaceState =
        SurfaceState(BenchScenarios.SURFACE_ID, BenchScenarios.CATALOG_ID).apply {
            apply(scenario.surface)
        }

    @Test
    fun bindings500Has200ComponentsAnd500DistinctBindings() {
        val scenario = BenchScenarios.bindings500()
        assertEquals(200, scenario.surface.components?.size)
        assertEquals("root", loaded(scenario).rootComponentId)
        val paths = bindingPaths(scenario)
        assertEquals(500, paths.size)
        assertEquals(500, paths.toSet().size)
        assertEquals(setOf(2, 3), leafBindingCounts(scenario).toSet())
    }

    @Test
    fun bindings1000Has200ComponentsAnd1000DistinctBindings() {
        val scenario = BenchScenarios.bindings1000()
        assertEquals(200, scenario.surface.components?.size)
        val paths = bindingPaths(scenario)
        assertEquals(1000, paths.size)
        assertEquals(1000, paths.toSet().size)
        assertEquals(setOf(5, 6), leafBindingCounts(scenario).toSet())
    }

    @Test
    fun template500Has500ItemsAndTwoRelativeBindings() {
        val scenario = BenchScenarios.template500()
        val state = loaded(scenario)
        assertEquals("root", state.rootComponentId)
        assertEquals(500, (state.dataModel["/items"] as JsonArray).size)
        val row = assertNotNull(state.components["row"])
        assertEquals(
            listOf("label", "value"),
            BenchScenarios.boundPropertyNames(row.props).map {
                ((row.props[it] as JsonObject)["@path"] as JsonPrimitive).content
            },
        )
        assertEquals(500, scenario.instanceKeys.count { it.startsWith("row#") })
        assertEquals(1000, scenario.boundPaths.size)
    }

    @Test
    fun everyBoundPathResolvesAndWritesOnlyTargetBoundPaths() {
        for (scenario in BenchScenarios.all()) {
            val state = loaded(scenario)
            for (path in scenario.boundPaths) {
                assertNotNull(state.dataModel[path], "${scenario.name}: $path has no initial value")
            }
            val writes = BenchScenarios.writes(scenario, 200)
            val bound = scenario.boundPaths.toSet()
            writes.messages.forEachIndexed { i, message ->
                assertTrue(
                    message.path in bound,
                    "${scenario.name}: write $i targets unbound ${message.path}",
                )
                assertEquals(message.path, scenario.boundPaths[writes.pathSlots[i]])
            }
        }
    }

    @Test
    fun percentileIsNearestRank() {
        val sorted = LongArray(100) { it + 1L }
        assertEquals(50L, Distribution.percentile(sorted, 50.0))
        assertEquals(95L, Distribution.percentile(sorted, 95.0))
        assertEquals(99L, Distribution.percentile(sorted, 99.0))
        assertEquals(7L, Distribution.percentile(longArrayOf(7), 99.0))
        val summary = Distribution.ofNanos(longArrayOf(3_000_000, 1_000_000, 2_000_000, 0), 3)
        assertEquals(2.0, summary.p50)
        assertEquals(3.0, summary.max)
    }
}
