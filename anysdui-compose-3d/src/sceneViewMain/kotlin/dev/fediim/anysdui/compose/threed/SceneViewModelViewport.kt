package dev.fediim.anysdui.compose.threed

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.sceneview.compose.EnvironmentSource
import io.github.sceneview.compose.Lighting
import io.github.sceneview.compose.ModelSource
import io.github.sceneview.compose.SceneViewer
import io.github.sceneview.compose.rememberCameraState

/** Degrees of azimuth added per second while `autoRotate` is on. */
private const val AUTO_ROTATE_DEGREES_PER_SECOND = 20f

/**
 * Renders [spec] through sceneview's `SceneViewer`; shared by Android, iOS and Desktop. [platform]
 * names the host in the placeholder shown for an unusable model. A missed tap is `null` on Android
 * and Desktop and not reported on iOS; either way [ModelViewportSpec.onTap] fires only on a hit.
 */
@Composable
internal fun SceneViewModelViewport(spec: ModelViewportSpec, modifier: Modifier, platform: String) {
    val currentOnTap by rememberUpdatedState(spec.onTap)
    val currentOnLoadError by rememberUpdatedState(spec.onLoadError)

    // ModelSource.Url's init throws on anything but an absolute http(s) URL. When resolvedBytes are
    // present from the security-vetted asset loader, ModelSource.Bytes is used directly, performing
    // zero network I/O and zero redirect followings in the renderer.
    val model =
        remember(spec.src, spec.resolvedBytes) {
            if (spec.resolvedBytes != null) {
                runCatching { ModelSource.Bytes(spec.resolvedBytes) }.getOrNull()
            } else {
                runCatching { ModelSource.Url(spec.src) }.getOrNull()
            }
        }
    if (model == null) {
        LaunchedEffect(spec.src) { currentOnLoadError() }
        ModelViewportPlaceholder(
            platform = platform,
            reason = "model URL must be an absolute http or https address",
            alt = spec.alt,
            modifier = modifier,
        )
        return
    }

    // A syntactically valid URL can still fail to load, and SceneView then keeps showing the bare
    // environment — indistinguishable from a load in progress. Keyed on src and bytes so a new
    // model clears it.
    var loadFailed by remember(spec.src, spec.resolvedBytes) { mutableStateOf(false) }
    if (loadFailed) {
        ModelViewportPlaceholder(
            platform = platform,
            reason = "the model could not be loaded",
            alt = spec.alt,
            modifier = modifier,
        )
        return
    }

    // rememberCameraState is rememberSaveable with no keys: it only seeds the initial pose, so
    // later
    // data-bound camera values are written into the state explicitly.
    val camera =
        rememberCameraState(
            distance = spec.cameraDistance,
            azimuth = spec.cameraAzimuth,
            elevation = spec.cameraElevation,
        )
    LaunchedEffect(spec.cameraDistance, spec.cameraAzimuth, spec.cameraElevation) {
        camera.distance = spec.cameraDistance
        camera.azimuth = spec.cameraAzimuth
        camera.elevation = spec.cameraElevation
    }
    LaunchedEffect(spec.gesturesEnabled) {
        camera.gesturesEnabled = spec.gesturesEnabled
    }
    LaunchedEffect(spec.frameTrigger) {
        if (spec.frameTrigger > 0) {
            camera.distance = spec.cameraDistance
            camera.azimuth = spec.cameraAzimuth
            camera.elevation = spec.cameraElevation
        }
    }
    LaunchedEffect(spec.autoRotate) {
        if (!spec.autoRotate) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            camera.azimuth =
                (camera.azimuth + AUTO_ROTATE_DEGREES_PER_SECOND * (now - previous) / 1e9f) % 360f
            previous = now
        }
    }

    val currentOnCameraGestureEnd by rememberUpdatedState(spec.onCameraGestureEnd)
    val gestureModifier =
        if (spec.gesturesEnabled && currentOnCameraGestureEnd != null) {
            Modifier.pointerInput(currentOnCameraGestureEnd) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                    currentOnCameraGestureEnd?.invoke(
                        camera.distance,
                        camera.azimuth,
                        camera.elevation,
                    )
                }
            }
        } else {
            Modifier
        }

    val baseModifier =
        if (spec.alt.isEmpty()) modifier else modifier.semantics { contentDescription = spec.alt }

    SceneViewer(
        model = model,
        modifier = baseModifier.then(gestureModifier),
        camera = camera,
        lighting = Lighting(intensity = spec.lightIntensity, castShadows = spec.castShadows),
        // Only "default" is specified today; any other token falls back rather than failing.
        environment = EnvironmentSource.Default,
        // Android and Desktop report a tap that misses the model as null; iOS reports nothing.
        // Ignoring null keeps them inside the cross-renderer contract the catalog instructions
        // promise.
        onTap = { hit -> if (hit != null) currentOnTap() },
        onError = {
            loadFailed = true
            currentOnLoadError()
        },
    )
}
