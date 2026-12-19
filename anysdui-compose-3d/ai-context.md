# Module Context: anysdui-compose-3d
Opt-in 3D model catalog.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
object dev.fediim.anysdui.compose.threed.Compose3dCatalog — Catalog metadata for the opt-in 3D model catalog. (anysdui-compose-3d/src/commonMain/kotlin/dev/fediim/anysdui/compose/threed/Model3D.kt:60)
object dev.fediim.anysdui.compose.threed.DefaultModelAssetLoader — Shared singleton instance of [ModelAssetLoader] across the application lifecycle. (anysdui-compose-3d/src/commonMain/kotlin/dev/fediim/anysdui/compose/threed/ModelAssetLoader.kt:242-252)
object dev.fediim.anysdui.compose.threed.LocalModelAssetLoader — Asset loader used to resolve remote 3D models and enforce redirect allowlists and byte ceilings. (anysdui-compose-3d/src/commonMain/kotlin/dev/fediim/anysdui/compose/threed/Model3D.kt:45)
object dev.fediim.anysdui.compose.threed.LocalModelSourcePolicy — Model-source policy enforced at render time. (anysdui-compose-3d/src/commonMain/kotlin/dev/fediim/anysdui/compose/threed/Model3D.kt:36)
fun dev.fediim.anysdui.compose.threed.Model3D — Renders one remote 3D model inside a bounded viewport, orbitable by the user. (anysdui-compose-3d/src/commonMain/kotlin/dev/fediim/anysdui/compose/threed/Model3D.kt:118)
class dev.fediim.anysdui.compose.threed.ModelAssetLoader — Client-side loader for remote 3D model assets enforcing redirect allowlist pinning and streaming byte ceilings. (anysdui-compose-3d/src/commonMain/kotlin/dev/fediim/anysdui/compose/threed/ModelAssetLoader.kt:69-234)
interface dev.fediim.anysdui.compose.threed.ModelAssetResult — Terminal outcome of resolving, downloading, and validating a 3D model asset. (anysdui-compose-3d/src/commonMain/kotlin/dev/fediim/anysdui/compose/threed/ModelAssetLoader.kt:20-50)
fun dev.fediim.anysdui.compose.threed.isValidModelUrl — Validates that [src] is an absolute HTTP or HTTPS URL suitable for model loading. (anysdui-compose-3d/src/commonMain/kotlin/dev/fediim/anysdui/compose/threed/ModelUrlValidator.kt:9-12)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.threed

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.validation.ModelSourcePolicy
import io.ktor.client.HttpClient

/**
 * cross-renderer behavioural contract from RFC-0001 §4.7: agents read it from the generated
 *  catalog, so every divergence between Filament and RealityKit that a surface could depend on must
 *  be stated there, not only in the RFC.
 */
// [Invariant] The `instructions` text, in this module's `catalog-instructions.md`, is the
object Compose3dCatalog {
    // [Invariant] The `instructions` text, in this module's `catalog-instructions.md`, is the
    constructor()
}

// [Invariant] Configured with disabled redirect auto-follow and standard network timeouts.
object DefaultModelAssetLoader : ModelAssetLoader {
    // [Invariant] Configured with disabled redirect auto-follow and standard network timeouts.
    constructor()
}

/**
 * hermetic testing. [Anti-Pattern] Do not allocate new [ModelAssetLoader] instances within
 *  composable functions; reuse a persistent host-level loader.
 */
// [Invariant] Defaults to [DefaultModelAssetLoader]. Surfaces may provide a custom loader for
val LocalModelAssetLoader: ProvidableCompositionLocal<ModelAssetLoader>

/**
 * is refused. A host opts in with `allowedOrigins`, and with `allowedSchemes` for http.
 *  after any `{@path}` binding has resolved; it is the last control, not the first.
 */
// [Invariant] Defaults to a deny-all [ModelSourcePolicy]: where no policy is installed every model
val LocalModelSourcePolicy: ProvidableCompositionLocal<ModelSourcePolicy>

/**
 * model through `{@path}` pointers; this is why the camera is three floats rather than one object.
 * 
 *  a renderer SDK type never appears in common code and a backend swap touches one file per
 *  platform.
 * 
 *  every recomposition and a rejected source draws the placeholder — the only control covering a
 *  `src` that an `updateDataModel` write changed after ingress.
 * 
 *  model write recomposes the whole surface. Use the agent-called `model3d_setCamera` catalog
 *  function instead.
 * 
 * 
 *  @param src Absolute URL to the remote 3D model asset.
 *  @param alt Descriptive fallback text for accessibility.
 *  @param autoRotate Whether the model continuously auto-rotates around its vertical axis.
 *  @param cameraDistance Radial distance of the camera from the orbit target point.
 *  @param cameraAzimuth Horizontal orbit angle in degrees.
 *  @param cameraElevation Vertical elevation angle in degrees above the horizon.
 *  @param gesturesEnabled Whether user touch gestures interactively control the camera.
 *  @param environment Lighting and background environment map preset name.
 *  @param lightIntensity Overall illumination intensity of the scene.
 *  @param castShadows Whether the model casts real-time surface shadows.
 *  @param onTap Action handler executed when the 3D model is tapped.
 *  @param onLoadError Action handler executed when the model fails validation, download, or parsing.
 *  @param modifier Layout and styling modifiers to apply to the viewport.
 */
// [Invariant] Every parameter is a catalog-representable primitive, so each is bindable to the data
// [Invariant] The body only delegates: platform rendering lives behind [PlatformModelViewport], so
// [Invariant] When [LocalModelSourcePolicy] provides a policy, the resolved `src` is re-checked on
fun Model3D(src: String, alt: String, autoRotate: Boolean, cameraDistance: Float, cameraAzimuth: Float, cameraElevation: Float, gesturesEnabled: Boolean, environment: String, lightIntensity: Float, castShadows: Boolean, onTap: Function0<Unit>, onLoadError: Function0<Unit>, modifier: Modifier): Unit

/**
 * [ModelSourcePolicy.allowedOrigins]. [Invariant] Aborts streaming downloads immediately when
 *  accumulated bytes exceed [ModelSourcePolicy.maxBytes]. [Anti-Pattern] Do not create new
 *  [HttpClient] instances per model load; use [DefaultModelAssetLoader]. [Recipe] Loading a remote
 *  3D model under policy
 * 
 *  ```
 *  val result = loader.loadModelAsset("https://models.example.com/chair.glb", policy)
 *  if (result is ModelAssetResult.Success) {
 *      useBytes(result.bytes)
 *  }
 *  ```
 */
// [Invariant] Never delegates to platform renderers if any hop leaves
open class ModelAssetLoader : AutoCloseable {
    val client: HttpClient
    suspend fun loadModelAsset(url: String, policy: ModelSourcePolicy, maxHops: Int): ModelAssetResult
    override fun close(): Unit
    constructor(client: HttpClient?)
}

/**
 * [Failure]. [Anti-Pattern] Do not retry [Rejected] outcomes; rejection represents an explicit
 *  policy violation, not a transient network condition.
 */
// [Invariant] Sealed hierarchy: callers exhaustively branch on [Success], [Rejected], and
sealed interface ModelAssetResult {
}

/**
 * paths, data URIs, javascript schemes, and local file schemes to prevent injection.
 */
// [Invariant] Returns true only for schemes starting with "http://" or "https://". Rejects relative
fun isValidModelUrl(src: String): Boolean

```

## L3 — Guardrails
- [Anti-Pattern]: Do not drive a continuous camera animation through `updateDataModel`; every data
model write recomposes the whole surface. Use the agent-called `model3d_setCamera` catalog
function instead.
- [Anti-Pattern]: Do not treat a provided policy as covering ingress. This runs during composition,
after any `{@path}` binding has resolved; it is the last control, not the first.
- [Anti-Pattern]: Never invoke [close] on this shared instance during application lifetime.

## L3 — Design Tokens
None.

## L3 — Recipes
### Rendering a remote model at a fixed height
```kotlin
Model3D(
src = "https://example.com/models/chair.glb",
cameraDistance = 6f,
modifier = Modifier.fillMaxWidth().height(280.dp)
)
```

