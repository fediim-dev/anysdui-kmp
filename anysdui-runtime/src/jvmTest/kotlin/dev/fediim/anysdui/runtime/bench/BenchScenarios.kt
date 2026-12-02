package dev.fediim.anysdui.runtime.bench

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.random.Random
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * One generated surface for the state benchmark.
 *
 * [Invariant] [boundPaths] lists every absolute data-model path some component instance reads, with
 * no duplicates; [writeTargets] is the subset writes go to. [instanceKeys] lists every rendered
 * component instance: a node id, or `<id>#<index>` for a template instance.
 */
internal class BenchScenario(
    val name: String,
    val surface: CreateSurface,
    val boundPaths: List<String>,
    val writeTargets: List<String>,
    val instanceKeys: List<String>,
)

/**
 * A write schedule generated before a run, so the measured loop does no random-number or string
 * work.
 *
 * [Invariant] `pathSlots[k]` is the index of write `k`'s path in [BenchScenario.boundPaths];
 * [values] are unique (`w<k>`), so a composed value identifies the write that produced it.
 */
internal class BenchWrites(
    val messages: Array<UpdateDataModel>,
    val values: Array<String>,
    val pathSlots: IntArray,
)

internal object BenchScenarios {
    const val SURFACE_ID = "bench"
    const val CATALOG_ID = "urn:anysdui:bench:1.0.0"
    const val SEED = 358

    fun all(): List<BenchScenario> = listOf(bindings500(), bindings1000(), template500())

    fun bindings500(): BenchScenario =
        bindings("bindings-500", componentCount = 200, bindingCount = 500)

    fun bindings1000(): BenchScenario =
        bindings("bindings-1000", componentCount = 200, bindingCount = 1000)

    fun template500(): BenchScenario = template("template-500", itemCount = 500)

    /**
     * A `BenchColumn` root with `componentCount - 1` `BenchText` leaves. Binding `n` reads `/v/<n>`
     * and is assigned round-robin, so leaf `i` gets bindings `i`, `i + leaves`, ….
     */
    fun bindings(name: String, componentCount: Int, bindingCount: Int): BenchScenario {
        val leafCount = componentCount - 1
        val leaves =
            (0 until leafCount).map { leaf ->
                buildJsonObject {
                    put("id", "t$leaf")
                    put("component", "BenchText")
                    var slot = 0
                    for (binding in leaf until bindingCount step leafCount) {
                        putJsonObject("b${slot++}") { put("@path", "/v/$binding") }
                    }
                }
            }
        val root = buildJsonObject {
            put("id", "root")
            put("component", "BenchColumn")
            put("children", buildJsonArray { repeat(leafCount) { add(JsonPrimitive("t$it")) } })
        }
        val dataModel = buildJsonObject {
            putJsonObject("v") { repeat(bindingCount) { put("$it", "i$it") } }
        }
        val paths = (0 until bindingCount).map { "/v/$it" }
        return BenchScenario(
            name = name,
            surface =
                CreateSurface(
                    SURFACE_ID,
                    CATALOG_ID,
                    components = listOf(root) + leaves,
                    dataModel = dataModel,
                ),
            boundPaths = paths,
            writeTargets = paths,
            instanceKeys = listOf("root") + (0 until leafCount).map { "t$it" },
        )
    }

    /**
     * A `BenchColumn` root whose children are the template `{"componentId": "row", "path":
     * "/items"}` over [itemCount] items; `row` is a `BenchText` bound to the relative paths `label`
     * and `value`. Writes go to `/items/<i>/value`.
     */
    fun template(name: String, itemCount: Int): BenchScenario {
        val root = buildJsonObject {
            put("id", "root")
            put("component", "BenchColumn")
            putJsonObject("children") {
                put("componentId", "row")
                put("path", "/items")
            }
        }
        val row = buildJsonObject {
            put("id", "row")
            put("component", "BenchText")
            putJsonObject("b0") { put("@path", "label") }
            putJsonObject("b1") { put("@path", "value") }
        }
        val dataModel = buildJsonObject {
            put(
                "items",
                buildJsonArray {
                    repeat(itemCount) { i ->
                        add(
                            buildJsonObject {
                                put("label", "L$i")
                                put("value", "V$i")
                            }
                        )
                    }
                },
            )
        }
        return BenchScenario(
            name = name,
            surface =
                CreateSurface(
                    SURFACE_ID,
                    CATALOG_ID,
                    components = listOf(root, row),
                    dataModel = dataModel,
                ),
            boundPaths =
                (0 until itemCount).flatMap { listOf("/items/$it/label", "/items/$it/value") },
            writeTargets = (0 until itemCount).map { "/items/$it/value" },
            instanceKeys = listOf("root") + (0 until itemCount).map { "row#$it" },
        )
    }

    /**
     * [count] writes to uniformly random [BenchScenario.writeTargets], from a [SEED]-seeded
     * generator.
     */
    fun writes(scenario: BenchScenario, count: Int): BenchWrites {
        val random = Random(SEED)
        val slotOf = scenario.boundPaths.withIndex().associate { it.value to it.index }
        val targets = IntArray(count) { random.nextInt(scenario.writeTargets.size) }
        val values = Array(count) { "w$it" }
        return BenchWrites(
            messages =
                Array(count) {
                    UpdateDataModel(
                        SURFACE_ID,
                        scenario.writeTargets[targets[it]],
                        JsonPrimitive(values[it]),
                    )
                },
            values = values,
            pathSlots = IntArray(count) { slotOf.getValue(scenario.writeTargets[targets[it]]) },
        )
    }

    /**
     * Names of the properties on a component's JSON whose value is a `{"@path": …}` binding.
     *
     * [Anti-Pattern] Also matches a template `children` object (`{"componentId", "path"}`); call it
     * only on `BenchText` nodes.
     */
    fun boundPropertyNames(node: JsonObject): List<String> =
        node.keys.filter { key -> (node[key] as? JsonObject)?.get("@path") != null }
}

/**
 * Plain (non-snapshot) counters written by [BenchRenderer], so recording never causes a
 * recomposition.
 *
 * [Invariant] [compositions] counts composition and recomposition passes per instance slot;
 * [composedValues] holds the last string each bound path was composed with.
 */
internal class BenchRecorder(scenario: BenchScenario) {
    private val instanceSlot: Map<String, Int> =
        scenario.instanceKeys.withIndex().associate { it.value to it.index }
    private val pathSlot: Map<String, Int> =
        scenario.boundPaths.withIndex().associate { it.value to it.index }
    val compositions = IntArray(scenario.instanceKeys.size)
    val composedValues = arrayOfNulls<String>(scenario.boundPaths.size)

    fun onCompose(instanceKey: String) {
        compositions[instanceSlot.getValue(instanceKey)]++
    }

    fun onComposedValue(absolutePath: String, value: String?) {
        composedValues[pathSlot.getValue(absolutePath)] = value
    }

    fun resetCompositions() {
        compositions.fill(0)
    }
}

/**
 * Renders the benchmark catalog the way a KSP-generated renderer does: [Render] dispatches to one
 * private composable per component, and every bound property goes through [RenderScope.string].
 */
internal class BenchRenderer(private val recorder: BenchRecorder) : CatalogRenderer {
    override val catalogId: String = BenchScenarios.CATALOG_ID
    override val supportedComponentNames: Set<String> = setOf("BenchColumn", "BenchText")

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        when (node.component) {
            "BenchColumn" -> RenderBenchColumn(node, scope)
            "BenchText" -> RenderBenchText(node, scope)
            else -> scope.UnknownComponent(node)
        }
    }

    @Composable
    private fun RenderBenchColumn(node: ComponentNode, scope: RenderScope) {
        recorder.onCompose(instanceKey(node, scope))
        Column {
            scope.RenderChildren(node, "children")
        }
    }

    @Composable
    private fun RenderBenchText(node: ComponentNode, scope: RenderScope) {
        recorder.onCompose(instanceKey(node, scope))
        val text = StringBuilder()
        for (prop in BenchScenarios.boundPropertyNames(node.props)) {
            val value = scope.string(node, prop)
            val relative = ((node.props[prop] as JsonObject)["@path"] as JsonPrimitive).content
            recorder.onComposedValue(scope.resolveScopedPath(relative), value)
            text.append(value).append(' ')
        }
        BasicText(text.toString())
    }

    private fun instanceKey(node: ComponentNode, scope: RenderScope): String =
        scope.index?.let { "${node.id}#$it" } ?: node.id
}
