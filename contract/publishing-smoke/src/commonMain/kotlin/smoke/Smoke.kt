package smoke

import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import kotlinx.serialization.json.JsonElement
import smoke.anysdui.generated.PublishingSmokeRenderer

// Compiles only if anysdui-runtime reaches this build transitively through the foundation catalog's
// api dependency, and if the published processor generated PublishingSmokeRenderer from SmokeLabel.
internal val publishedRenderers: List<CatalogRenderer> =
    listOf(ComposeFoundationRenderer, PublishingSmokeRenderer)

// Compiles only if kotlinx-serialization-json reaches this build through the published modules' api
// dependencies: this build declares no serialization dependency of its own (#430, C7).
internal fun resolvedThroughPublishedApi(scope: RenderScope, element: JsonElement?): JsonElement? =
    scope.resolveValue(element)
