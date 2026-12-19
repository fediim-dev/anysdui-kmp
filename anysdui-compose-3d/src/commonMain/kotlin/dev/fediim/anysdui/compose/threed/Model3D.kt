package dev.fediim.anysdui.compose.threed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.annotations.SduiCatalog
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.LocalComponentId
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.Model3dCameraController
import dev.fediim.anysdui.validation.ModelSourcePolicy
import dev.fediim.anysdui.validation.ModelSourceVerdict
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Model-source policy enforced at render time.
 *
 * [Invariant] Defaults to a deny-all [ModelSourcePolicy]: where no policy is installed every model
 * is refused. A host opts in with `allowedOrigins`, and with `allowedSchemes` for http.
 * [Anti-Pattern] Do not treat a provided policy as covering ingress. This runs during composition,
 * after any `{@path}` binding has resolved; it is the last control, not the first.
 */
val LocalModelSourcePolicy = staticCompositionLocalOf<ModelSourcePolicy> { ModelSourcePolicy() }

/**
 * Asset loader used to resolve remote 3D models and enforce redirect allowlists and byte ceilings.
 *
 * [Invariant] Defaults to [DefaultModelAssetLoader]. Surfaces may provide a custom loader for
 * hermetic testing. [Anti-Pattern] Do not allocate new [ModelAssetLoader] instances within
 * composable functions; reuse a persistent host-level loader.
 */
val LocalModelAssetLoader = staticCompositionLocalOf<ModelAssetLoader> { DefaultModelAssetLoader }

/**
 * Catalog metadata for the opt-in 3D model catalog.
 *
 * [Invariant] The `instructions` text, in this module's `catalog-instructions.md`, is the
 * cross-renderer behavioural contract from RFC-0001 §4.7: agents read it from the generated
 * catalog, so every divergence between Filament and RealityKit that a surface could depend on must
 * be stated there, not only in the RFC.
 */
@SduiCatalog(
    catalogId = "urn:anysdui:compose-3d:1.0.0",
    title = "3D Models",
    description = "An opt-in catalog rendering a single remote 3D model per viewport.",
)
object Compose3dCatalog

/**
 * Renders one remote 3D model inside a bounded viewport, orbitable by the user.
 *
 * [Invariant] Every parameter is a catalog-representable primitive, so each is bindable to the data
 * model through `{@path}` pointers; this is why the camera is three floats rather than one object.
 *
 * [Invariant] The body only delegates: platform rendering lives behind [PlatformModelViewport], so
 * a renderer SDK type never appears in common code and a backend swap touches one file per
 * platform.
 *
 * [Invariant] When [LocalModelSourcePolicy] provides a policy, the resolved `src` is re-checked on
 * every recomposition and a rejected source draws the placeholder — the only control covering a
 * `src` that an `updateDataModel` write changed after ingress.
 *
 * [Anti-Pattern] Do not drive a continuous camera animation through `updateDataModel`; every data
 * model write recomposes the whole surface. Use the agent-called `model3d_setCamera` catalog
 * function instead.
 *
 * [Recipe] Rendering a remote model at a fixed height
 *
 * ```kotlin
 * Model3D(
 *     src = "https://example.com/models/chair.glb",
 *     cameraDistance = 6f,
 *     modifier = Modifier.fillMaxWidth().height(280.dp)
 * )
 * ```
 *
 * @param src Absolute URL to the remote 3D model asset.
 * @param alt Descriptive fallback text for accessibility.
 * @param autoRotate Whether the model continuously auto-rotates around its vertical axis.
 * @param cameraDistance Radial distance of the camera from the orbit target point.
 * @param cameraAzimuth Horizontal orbit angle in degrees.
 * @param cameraElevation Vertical elevation angle in degrees above the horizon.
 * @param gesturesEnabled Whether user touch gestures interactively control the camera.
 * @param environment Lighting and background environment map preset name.
 * @param lightIntensity Overall illumination intensity of the scene.
 * @param castShadows Whether the model casts real-time surface shadows.
 * @param onTap Action handler executed when the 3D model is tapped.
 * @param onLoadError Action handler executed when the model fails validation, download, or parsing.
 * @param modifier Layout and styling modifiers to apply to the viewport.
 */
@SduiExample(
    name = "model-viewer",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "product_model"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "product_model", "components": [
    {"id": "root", "component": "Model3D", "src": {"@path": "/product/modelUrl"}, "alt": {"@path": "/product/name"}, "autoRotate": true, "cameraDistance": 6, "cameraElevation": 20, "modifier": [{"type": "fillMaxWidth"}, {"type": "size", "height": 280}], "onTap": {"event": {"name": "model_tapped", "context": {"productId": {"@path": "/product/id"}}}}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "product_model", "path": "/product", "value": {"id": "chair_12", "name": "Oak dining chair", "modelUrl": "https://example.com/models/chair.glb"}}}
]""",
)
@OptIn(AnysduiInternalApi::class)
@SduiComponent
@SduiRole(SduiSemanticRole.EMBED, "model3d")
@Composable
fun Model3D(
    src: String,
    @SduiDefault("\"\"") alt: String = "",
    @SduiDefault("false") autoRotate: Boolean = false,
    @SduiDefault("4f") cameraDistance: Float = 4f,
    @SduiDefault("0f") cameraAzimuth: Float = 0f,
    @SduiDefault("15f") cameraElevation: Float = 15f,
    @SduiDefault("true") gesturesEnabled: Boolean = true,
    @SduiDefault("\"default\"") environment: String = "default",
    @SduiDefault("80000f") lightIntensity: Float = 80_000f,
    @SduiDefault("true") castShadows: Boolean = true,
    @SduiDefault("{}") @SduiUserGesture onTap: () -> Unit = {},
    @SduiDefault("{}") onLoadError: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val policy = LocalModelSourcePolicy.current
    val loader = LocalModelAssetLoader.current

    var loadState by
        remember(src, policy) {
            val initialVerdict = policy.validateModelSource(src)
            mutableStateOf<ModelLoadState>(
                if (initialVerdict is ModelSourceVerdict.Rejected) {
                    ModelLoadState.Rejected(initialVerdict.reason)
                } else {
                    ModelLoadState.Loading
                }
            )
        }

    LaunchedEffect(src, policy, loader) {
        if (loadState is ModelLoadState.Loading) {
            val result = loader.loadModelAsset(src, policy)
            loadState =
                when (result) {
                    is ModelAssetResult.Success ->
                        ModelLoadState.Ready(result.finalUrl, result.bytes)
                    is ModelAssetResult.Rejected -> ModelLoadState.Rejected(result.reason)
                    is ModelAssetResult.Failure -> ModelLoadState.Failed(result.message)
                }
        }
    }

    when (val state = loadState) {
        is ModelLoadState.Loading -> {
            ModelViewportPlaceholder(
                platform = "this client",
                reason = "loading 3D model...",
                alt = alt,
                modifier = modifier,
            )
            return
        }
        is ModelLoadState.Rejected -> {
            LaunchedEffect(state) { onLoadError() }
            ModelViewportPlaceholder(
                platform = "this client",
                reason = state.reason,
                alt = alt,
                modifier = modifier,
            )
            return
        }
        is ModelLoadState.Failed -> {
            LaunchedEffect(state) { onLoadError() }
            ModelViewportPlaceholder(
                platform = "this client",
                reason = state.reason,
                alt = alt,
                modifier = modifier,
            )
            return
        }
        is ModelLoadState.Ready -> {
            // State is ready; proceed to viewport composition.
        }
    }

    val readyState = loadState as? ModelLoadState.Ready ?: return

    val renderScope = LocalRenderScope.current
    val host = renderScope?.state?.host
    val componentId = LocalComponentId.current

    var currentDistance by remember(cameraDistance) { mutableStateOf(cameraDistance) }
    var currentAzimuth by remember(cameraAzimuth) { mutableStateOf(cameraAzimuth) }
    var currentElevation by remember(cameraElevation) { mutableStateOf(cameraElevation) }
    var frameTrigger by remember { mutableStateOf(0L) }

    // A copy of a leaving child shares the id of its live placement: it must not take the id's
    // camera controller, nor give it up when it ends.
    val isLeavingCopy = renderScope?.isLeaving == true
    DisposableEffect(host, componentId, isLeavingCopy) {
        if (host != null && componentId != null && !isLeavingCopy) {
            val controller =
                object : Model3dCameraController {
                    override fun resetCamera() {
                        currentDistance = 4f
                        currentAzimuth = 0f
                        currentElevation = 15f
                    }

                    override fun frameContent() {
                        currentDistance = 4f
                        currentAzimuth = 0f
                        currentElevation = 15f
                        frameTrigger++
                    }

                    override fun setCamera(distance: Float?, azimuth: Float?, elevation: Float?) {
                        if (distance != null) currentDistance = distance
                        if (azimuth != null) currentAzimuth = azimuth
                        if (elevation != null) currentElevation = elevation
                    }
                }
            val unregister = host.registerModel3dController(componentId, controller)
            onDispose { unregister() }
        } else {
            onDispose {}
        }
    }

    val onGestureEnd: (Float, Float, Float) -> Unit =
        remember(renderScope, componentId) {
            { newDistance, newAzimuth, newElevation ->
                currentDistance = newDistance
                currentAzimuth = newAzimuth
                currentElevation = newElevation

                if (renderScope != null)
                    writeCameraBack(renderScope, componentId, newDistance, newAzimuth, newElevation)
            }
        }

    PlatformModelViewport(
        spec =
            ModelViewportSpec(
                src = readyState.finalUrl,
                resolvedBytes = readyState.bytes,
                alt = alt,
                autoRotate = autoRotate,
                cameraDistance = currentDistance,
                cameraAzimuth = currentAzimuth,
                cameraElevation = currentElevation,
                gesturesEnabled = gesturesEnabled,
                environment = environment,
                lightIntensity = lightIntensity,
                castShadows = castShadows,
                onTap = onTap,
                onLoadError = onLoadError,
                frameTrigger = frameTrigger,
                onCameraGestureEnd = onGestureEnd,
            ),
        modifier = modifier,
    )
}

/** Internal lifecycle state for resolving, fetching, and validating remote 3D model assets. */
internal sealed interface ModelLoadState {
    /** Asset resolution and download in progress. */
    data object Loading : ModelLoadState

    /** Verified, allowlisted model ready for platform rendering. */
    data class Ready(val finalUrl: String, val bytes: ByteArray?) : ModelLoadState {
        override fun equals(other: Any?): Boolean =
            this === other ||
                (other is Ready &&
                    finalUrl == other.finalUrl &&
                    ((bytes == null && other.bytes == null) ||
                        (bytes != null && other.bytes != null && bytes.contentEquals(other.bytes))))

        override fun hashCode(): Int = 31 * finalUrl.hashCode() + (bytes?.contentHashCode() ?: 0)
    }

    /**
     * Rejected by security policy (disallowed origin, redirect leaving allowlist, or byte ceiling
     * exceeded).
     */
    data class Rejected(val reason: String) : ModelLoadState

    /** Transport or protocol failure. */
    data class Failed(val reason: String) : ModelLoadState
}

/**
 * Everything a platform viewport needs to render one [Model3D] node.
 *
 * [Invariant] Keeps the `expect` signature stable: adding a field here never changes the five
 * `actual` declarations' parameter lists.
 */
internal data class ModelViewportSpec(
    val src: String,
    val alt: String,
    val autoRotate: Boolean,
    val cameraDistance: Float,
    val cameraAzimuth: Float,
    val cameraElevation: Float,
    val gesturesEnabled: Boolean,
    val environment: String,
    val lightIntensity: Float,
    val castShadows: Boolean,
    val onTap: () -> Unit,
    val onLoadError: () -> Unit,
    val frameTrigger: Long = 0L,
    val onCameraGestureEnd: ((distance: Float, azimuth: Float, elevation: Float) -> Unit)? = null,
    val resolvedBytes: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ModelViewportSpec) return false

        if (src != other.src) return false
        if (alt != other.alt) return false
        if (autoRotate != other.autoRotate) return false
        if (cameraDistance != other.cameraDistance) return false
        if (cameraAzimuth != other.cameraAzimuth) return false
        if (cameraElevation != other.cameraElevation) return false
        if (gesturesEnabled != other.gesturesEnabled) return false
        if (environment != other.environment) return false
        if (lightIntensity != other.lightIntensity) return false
        if (castShadows != other.castShadows) return false
        if (onTap != other.onTap) return false
        if (onLoadError != other.onLoadError) return false
        if (frameTrigger != other.frameTrigger) return false
        if (onCameraGestureEnd != other.onCameraGestureEnd) return false
        if (resolvedBytes != null) {
            if (other.resolvedBytes == null) return false
            if (!resolvedBytes.contentEquals(other.resolvedBytes)) return false
        } else if (other.resolvedBytes != null) return false

        return true
    }

    override fun hashCode(): Int {
        var result = src.hashCode()
        result = 31 * result + alt.hashCode()
        result = 31 * result + autoRotate.hashCode()
        result = 31 * result + cameraDistance.hashCode()
        result = 31 * result + cameraAzimuth.hashCode()
        result = 31 * result + cameraElevation.hashCode()
        result = 31 * result + gesturesEnabled.hashCode()
        result = 31 * result + environment.hashCode()
        result = 31 * result + lightIntensity.hashCode()
        result = 31 * result + castShadows.hashCode()
        result = 31 * result + onTap.hashCode()
        result = 31 * result + onLoadError.hashCode()
        result = 31 * result + frameTrigger.hashCode()
        result = 31 * result + (onCameraGestureEnd?.hashCode() ?: 0)
        result = 31 * result + (resolvedBytes?.contentHashCode() ?: 0)
        return result
    }
}

/**
 * Platform rendering seam for [Model3D].
 *
 * [Invariant] A platform without a real renderer must draw [ModelViewportPlaceholder] rather than
 * nothing — CONSTRAINTS.md C1 requires the placeholder to name the platform and the reason.
 */
@Composable internal expect fun PlatformModelViewport(spec: ModelViewportSpec, modifier: Modifier)

/**
 * The canonical JSON Pointer for [path], a path [RenderScope.writeScoped] accepted: a leading slash
 * is added when it is missing, and one trailing slash is dropped unless the character before it is
 * a slash too.
 *
 * [Invariant] The result decodes ([dev.fediim.anysdui.runtime.DataModel.decodePointer]) to the same
 * segments as [path], so it names where the value was stored. A path that ends in an empty key
 * (`//`, `/a//`) keeps its slashes.
 */
internal fun canonicalPointer(path: String): String {
    val rooted = if (path.startsWith("/")) path else "/$path"
    return if (rooted.length > 1 && rooted.endsWith("/") && !rooted.endsWith("//"))
        rooted.dropLast(1)
    else rooted
}

/**
 * Stores the camera a gesture ended on and reports it to the agent: for each of `cameraDistance`,
 * `cameraAzimuth` and `cameraElevation` of the component [componentId], writes the value at the
 * path the property is bound to, else at `/camera/distance`, `/camera/azimuth` or
 * `/camera/elevation`, and sends one `UpdateDataModel` per value written.
 *
 * [Invariant] Each path is written where [scope] reads it ([RenderScope.writeScoped]): a relative
 * bound path is under the row's item inside a template row, while an absolute path is the root, so
 * the unbound fallback paths (`/camera/distance` and the other two) write the root there too. The
 * message carries that resolved path as a canonical JSON Pointer ([canonicalPointer]). [Invariant]
 * A value whose path is not writable (the empty path, `/`, `@index`, or one the data model refuses)
 * is neither stored nor sent; the other values still are. A data-model refusal reports one
 * diagnostic. The agent chose the paths. [Invariant] A `@path` that is not a JSON string is no
 * binding, as for a read: the fallback path is used.
 */
internal fun writeCameraBack(
    scope: RenderScope,
    componentId: String?,
    distance: Float,
    azimuth: Float,
    elevation: Float,
) {
    val state = scope.state
    val node = componentId?.let { state.components[it] }
    val values =
        listOf(
            Triple("cameraDistance", "/camera/distance", distance),
            Triple("cameraAzimuth", "/camera/azimuth", azimuth),
            Triple("cameraElevation", "/camera/elevation", elevation),
        )
    for ((prop, fallback, value) in values) {
        val bound =
            ((node?.props?.get(prop) as? JsonObject)?.get("@path") as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
        val path = bound ?: fallback
        if (!scope.writeScoped(path, JsonPrimitive(value))) continue
        state.transport?.send(
            UpdateDataModel(
                surfaceId = state.surfaceId,
                path = canonicalPointer(scope.resolveScopedPath(path)),
                value = JsonPrimitive(value),
            )
        )
    }
}
