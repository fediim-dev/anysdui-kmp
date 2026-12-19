package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #806: what `checks` cost one placement. A component of 32 `length` rules, each with a value, a
 * `min` and a `max` of 998 reads, is evaluated 96 times by one `checkResults` call (each evaluation
 * within its own 1,000 steps), and a placement calls it five times (measured). While `/l/0` is
 * unpublished, its reads share one navigation, so the pass's first calls navigate once.
 */
class ChecksCostTest {

    /** Counts the entries read from it. */
    private class CountingList(private val entries: List<JsonElement>) :
        AbstractList<JsonElement>() {
        var reads = 0
        override val size: Int
            get() = entries.size

        override fun get(index: Int): JsonElement {
            reads++
            return entries[index]
        }
    }

    /** An `and` of 998 reads of `/l/0`: 1,000 evaluation steps, the most one evaluation has. */
    private fun maximalAnd() = buildJsonObject {
        put("@call", "and")
        put(
            "args",
            buildJsonObject {
                put(
                    "values",
                    buildJsonArray {
                        repeat(998) { add(buildJsonObject { put("@path", "/l/0") }) }
                    },
                )
            },
        )
    }

    private fun maximalRule() = buildJsonObject {
        put(
            "condition",
            buildJsonObject {
                put("@call", "length")
                put(
                    "args",
                    buildJsonObject {
                        put("value", maximalAnd())
                        put("min", maximalAnd())
                        put("max", maximalAnd())
                    },
                )
                put("message", "m")
            },
        )
    }

    @Test
    fun thirtyTwoMaximalRulesReadOnEveryPlacementOnceThePathSettles() {
        val list = CountingList(listOf(JsonPrimitive(true)))
        val field = buildJsonObject {
            put("id", "field")
            put("component", "TextField")
            put("label", "L")
            put("checks", JsonArray(List(32) { maximalRule() }))
        }
        val root = buildJsonObject {
            put("id", "root")
            put("component", "Column")
            put("align", "start")
            put("children", JsonArray(List(PLACEMENTS) { JsonPrimitive("field") }))
        }
        val host = SurfaceHost()
        host.apply(
            CreateSurface(
                "s",
                components = listOf(root, field),
                dataModel = buildJsonObject { put("l", JsonArray(list)) },
            )
        )
        assertEquals(emptyList(), host.emittedErrors.toList())
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { synchronized(diagnostics) { diagnostics += it } }
        // The scene composes the surface when it is made.
        list.reads = 0
        val scene =
            ImageComposeScene(400, 600, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme {
                    SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
                }
            }
        try {
            assertEquals(
                emptyList(),
                synchronized(diagnostics) { diagnostics.toList() }.filter { "stopped" in it },
                "every evaluation ends within its steps",
            )
            assertEquals(
                (PLACEMENTS * CHECK_CALLS_PER_PLACEMENT - UNSETTLED_CALLS) * READS_PER_CALL + 1,
                list.reads,
                "reads of /l/0 in one pass: ${list.reads} / ($PLACEMENTS * $READS_PER_CALL) = " +
                    "${list.reads.toDouble() / (PLACEMENTS * READS_PER_CALL)} calls per placement",
            )
        } finally {
            scene.close()
            SduiDiagnostics.handler = original
        }
    }

    private companion object {
        const val PLACEMENTS = 50

        /** 32 rules, each evaluating a value, a `min` and a `max` of 998 reads. */
        const val READS_PER_CALL = 32 * 3 * 998

        /** How often one placement of a checked input calls `checkResults`, as measured. */
        const val CHECK_CALLS_PER_PLACEMENT = 5

        /** Calls made before `/l/0` is published, as measured: they navigate once in all. */
        const val UNSETTLED_CALLS = 4
    }
}
