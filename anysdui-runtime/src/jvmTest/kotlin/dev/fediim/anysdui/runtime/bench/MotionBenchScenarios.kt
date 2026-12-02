package dev.fediim.anysdui.runtime.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.parseHexColorOrNull
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * The surfaces of the state-transition benchmark (RFC-0006 MOT-02,
 * `docs/eval/motion-benchmark.md`).
 *
 * [Invariant] Uses only API that exists before MOT-02 (`RenderScope.modifier`, `resourceToken`, the
 * theme types), so the same file runs at the merge base: a theme with `motion` is read and ignored
 * there. What exists only after MOT-02 is in `MotionBenchAccessor.kt`.
 */
internal object MotionBenchScenarios {
    const val SURFACE_ID = "motion-bench"
    const val CATALOG_ID = "urn:anysdui:motion-bench:1.0.0"

    /** One surface and how often its `/flag` flips; null never. */
    class Scenario(val name: String, val surface: CreateSurface, val flipPeriodMillis: Long?)

    /** A `BenchColumn` of 199 `BenchBtn` leaves, each with `selected` bound to `/flag`. */
    private fun surface(): CreateSurface {
        val leaves =
            (0 until LEAVES).map { leaf ->
                buildJsonObject {
                    put("id", "b$leaf")
                    put("component", "BenchBtn")
                    putJsonObject("selected") { put("@path", "/flag") }
                }
            }
        val root = buildJsonObject {
            put("id", "root")
            put("component", "BenchColumn")
            put("children", buildJsonArray { repeat(LEAVES) { add(JsonPrimitive("b$it")) } })
        }
        return CreateSurface(
            SURFACE_ID,
            CATALOG_ID,
            components = listOf(root) + leaves,
            dataModel = buildJsonObject { put("flag", false) },
        )
    }

    /** 200 components, nothing changes: the cost of having motion and state styles at rest. */
    fun steady200() = Scenario("steady-200", surface(), flipPeriodMillis = null)

    /** The same surface; `/flag` toggles every 100 ms, the wire rate limit (C6). */
    fun flip10hz() = Scenario("flip-10hz", surface(), flipPeriodMillis = 100)

    const val LEAVES = 199

    private fun op(type: String, vararg fields: Pair<String, JsonPrimitive>): JsonObject =
        JsonObject(mapOf("type" to JsonPrimitive(type)) + fields)

    /**
     * A theme with a `selected` and a `disabled` background, a `hovered` state layer, a `pressed`
     * padding and a colour parameter for each state; with [motion], a 100 ms transition on the
     * Material 3 standard curve (`short2` / `standard`) for every component.
     */
    fun theme(motion: Boolean): ThemeSpec {
        fun props(color: String) = JsonObject(mapOf("containerColor" to JsonPrimitive(color)))
        return ThemeSpec(
            mode = ThemeMode.LIGHT,
            motion =
                if (motion) ThemeMotion(defaultTransition = MotionTransition("short2", "standard"))
                else null,
            components =
                mapOf(
                    "BenchBtn" to
                        ComponentOverrideSpec(
                            defaults =
                                ComponentStyleSpec(
                                    modifier =
                                        listOf(
                                            op("padding", "all" to JsonPrimitive(8)),
                                            op("background", "color" to JsonPrimitive("#FF336699")),
                                        ),
                                    properties = props("#FF112233"),
                                ),
                            states =
                                mapOf(
                                    "selected" to
                                        ComponentStyleSpec(
                                            modifier =
                                                listOf(
                                                    op(
                                                        "background",
                                                        "color" to JsonPrimitive("#FF0000FF"),
                                                    )
                                                ),
                                            properties = props("#FF00FF00"),
                                        ),
                                    "disabled" to
                                        ComponentStyleSpec(
                                            modifier =
                                                listOf(
                                                    op(
                                                        "background",
                                                        "color" to JsonPrimitive("#FF888888"),
                                                    )
                                                )
                                        ),
                                    "hovered" to
                                        ComponentStyleSpec(
                                            stateLayer =
                                                JsonObject(
                                                    mapOf(
                                                        "color" to JsonPrimitive("#FF000000"),
                                                        "opacity" to JsonPrimitive(0.08),
                                                    )
                                                )
                                        ),
                                    "pressed" to
                                        ComponentStyleSpec(
                                            modifier =
                                                listOf(op("padding", "all" to JsonPrimitive(12)))
                                        ),
                                ),
                        )
                ),
        )
    }
}

/** How a leaf reads its colour parameter; null leaves it out. */
internal typealias ColourRead = @Composable (RenderScope, ComponentNode) -> Color?

/** The colour parameter as a generated renderer read it before MOT-02. */
internal val plainColour: ColourRead = { scope, node ->
    scope.resourceToken(node, "containerColor")?.let { parseHexColorOrNull(it) }
}

/**
 * Renders the benchmark catalog the way a KSP-generated renderer does: one composable per
 * component; a leaf decodes its ops, reads its colour parameter through [colour] and applies the
 * chain with `RenderScope.modifier`. [compositions] counts the leaf bodies that ran.
 */
internal class MotionBenchRenderer(
    private val compositions: LongArray,
    private val colour: ColourRead,
) : CatalogRenderer {
    override val catalogId: String = MotionBenchScenarios.CATALOG_ID
    override val supportedComponentNames: Set<String> = setOf("BenchColumn", "BenchBtn")

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        when (node.component) {
            "BenchColumn" -> Column { scope.RenderChildren(node, "children") }
            "BenchBtn" -> {
                compositions[0]++
                val ops = decodeModifierOps(node["modifier"]).getOrThrow()
                val tint = colour(scope, node)
                val painted =
                    if (tint != null && tint.isSpecified) Modifier.background(tint) else Modifier
                Box(scope.modifier(node, ops)) { BasicText("b", painted) }
            }
            else -> scope.UnknownComponent(node)
        }
    }
}
