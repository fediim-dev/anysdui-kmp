package dev.fediim.anysdui.runtime.conformance

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.RegisteredFunction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

private const val BASIC_CATALOG = "catalogs/basic/v1/catalog.json"

/**
 * The fixtures of a `render_surface` case: the `incrementCounter` function and its declaration in
 * the held basic catalog (ledger #1578/L8), and the renderers of the case's catalogs.
 */
internal object RenderSurfaceFixtures {
    val IncrementCounter =
        RegisteredFunction<SurfaceHost>(name = "incrementCounter") { args, host ->
            val path =
                (args["path"] as? JsonPrimitive)?.content
                    ?: throw IllegalArgumentException("incrementCounter needs a path")
            val step = (args["step"] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 1.0
            val state = host.surfaces.values.single()
            val current =
                (state.dataModel[path] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
            val next = current + step
            state.dataModel[path] = JsonPrimitive(if (next % 1.0 == 0.0) next.toLong() else next)
            JsonNull
        }

    private val INCREMENT_COUNTER_DECLARATION =
        Json.parseToJsonElement(
            """{"type":"object","returnType":"void","properties":{"@call":{"const":"incrementCounter"},"args":{"type":"object","properties":{"path":{"type":"string"},"step":{}},"required":["path"]}},"required":["@call","args"]}"""
        )

    /** The case with its basic catalog replaced by a copy that declares `incrementCounter` (L8). */
    fun withIncrementCounter(raw: JsonObject): JsonObject {
        val paths =
            listOfNotNull((raw["catalogPath"] as? JsonPrimitive)?.content) +
                (raw["catalogPaths"] as? JsonArray).orEmpty().map { (it as JsonPrimitive).content }
        val documents = paths.map { path ->
            val document = ConformanceSuite.readUpstreamJson(path).jsonObject
            if (path != BASIC_CATALOG) document
            else {
                val functions = document["functions"] as? JsonObject ?: JsonObject(emptyMap())
                JsonObject(
                    document +
                        ("functions" to
                            JsonObject(
                                functions + ("incrementCounter" to INCREMENT_COUNTER_DECLARATION)
                            ))
                )
            }
        }
        val inline = (raw["catalogs"] as? JsonArray).orEmpty()
        return JsonObject(
            raw - "catalogPath" - "catalogPaths" + ("catalogs" to JsonArray(documents + inline))
        )
    }

    /** The basic renderer, and a harness renderer for each inline catalog. */
    fun renderers(raw: JsonObject): List<CatalogRenderer> =
        listOf<CatalogRenderer>(ComposeFoundationRenderer) +
            (raw["catalogs"] as? JsonArray).orEmpty().map { entry ->
                val doc = entry.jsonObject
                HarnessRenderer(
                    (doc["catalogId"] as JsonPrimitive).content,
                    (doc["components"] as? JsonObject)?.keys.orEmpty(),
                )
            }
}

/**
 * Draws an inline catalog of a `render_surface` case: `StatusBadge` draws its `badgeText`, and a
 * catalog without components draws nothing.
 */
private class HarnessRenderer(
    override val catalogId: String,
    override val supportedComponentNames: Set<String>,
) : CatalogRenderer {
    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        if (node.component == "StatusBadge") {
            BasicText((scope.resolveValue(node["badgeText"]) as? JsonPrimitive)?.content.orEmpty())
        } else scope.UnknownComponent(node)
    }
}
