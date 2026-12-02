@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package dev.fediim.anysdui.compose.threed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.PI
import org.w3c.dom.events.Event
import org.w3c.dom.events.MouseEvent

private var nextCanvasIndex = 0

/**
 * Web (Kotlin/Wasm) implementation of [PlatformModelViewport] hosting `sceneview-web` via
 * [WebElementView].
 *
 * [Invariant] Renders an absolute DOM canvas overlay over the Skiko canvas. Releases all GPU and
 * Filament resources upon composition exit or surface deletion.
 */
@Composable
internal actual fun PlatformModelViewport(spec: ModelViewportSpec, modifier: Modifier) {
    val currentOnTap by rememberUpdatedState(spec.onTap)
    val currentOnLoadError by rememberUpdatedState(spec.onLoadError)

    if (!isValidModelUrl(spec.src)) {
        LaunchedEffect(spec.src) { currentOnLoadError() }
        ModelViewportPlaceholder(
            platform = "Web (Wasm)",
            reason = "model URL must be an absolute http or https address",
            alt = spec.alt,
            modifier = modifier,
        )
        return
    }

    if (!isSceneviewAvailable()) {
        ModelViewportPlaceholder(
            platform = "Web (Wasm)",
            reason = "sceneview-web is not loaded",
            alt = spec.alt,
            modifier = modifier,
        )
        return
    }

    var loadFailed by remember(spec.src) { mutableStateOf(false) }
    if (loadFailed) {
        ModelViewportPlaceholder(
            platform = "Web (Wasm)",
            reason = "the model could not be loaded",
            alt = spec.alt,
            modifier = modifier,
        )
        return
    }

    val canvasId = remember { "model3d-wasm-${++nextCanvasIndex}" }
    var viewerInstance by remember { mutableStateOf<SceneViewer?>(null) }
    var isDisposed by remember { mutableStateOf(false) }

    LaunchedEffect(viewerInstance, spec.src) {
        val viewer = viewerInstance ?: return@LaunchedEffect
        viewer
            .loadModel(spec.src)
            .then(
                onFulfilled = {
                    if (!isDisposed) {
                        loadFailed = false
                    }
                    null
                },
                onRejected = {
                    if (!isDisposed) {
                        loadFailed = true
                        currentOnLoadError()
                    }
                    null
                },
            )
    }

    LaunchedEffect(viewerInstance, spec.cameraDistance, spec.cameraAzimuth, spec.cameraElevation) {
        val viewer = viewerInstance ?: return@LaunchedEffect
        val theta = spec.cameraAzimuth.toDouble() * (PI / 180.0)
        val phi = spec.cameraElevation.toDouble() * (PI / 180.0)
        viewer.setCameraOrbit(theta, phi, spec.cameraDistance.toDouble())
    }

    LaunchedEffect(viewerInstance, spec.autoRotate) {
        val viewer = viewerInstance ?: return@LaunchedEffect
        viewer.setAutoRotate(spec.autoRotate)
    }

    LaunchedEffect(viewerInstance, spec.frameTrigger) {
        if (spec.frameTrigger > 0) {
            val viewer = viewerInstance ?: return@LaunchedEffect
            val theta = spec.cameraAzimuth.toDouble() * (PI / 180.0)
            val phi = spec.cameraElevation.toDouble() * (PI / 180.0)
            viewer.setCameraOrbit(theta, phi, spec.cameraDistance.toDouble())
        }
    }

    val baseModifier =
        if (spec.alt.isEmpty()) modifier else modifier.semantics { contentDescription = spec.alt }

    WebElementView(
        canvasId = canvasId,
        modifier = baseModifier,
        onCanvasReady = { canvas ->
            jsCreateViewer(canvasId)
                .then(
                    onFulfilled = { viewer ->
                        if (isDisposed) {
                            runCatching { viewer.dispose() }
                        } else {
                            viewerInstance = viewer
                            viewer.resize(canvas.width, canvas.height)
                            val theta = spec.cameraAzimuth.toDouble() * (PI / 180.0)
                            val phi = spec.cameraElevation.toDouble() * (PI / 180.0)
                            viewer.setCameraOrbit(theta, phi, spec.cameraDistance.toDouble())
                            viewer.setAutoRotate(spec.autoRotate)
                        }
                        null
                    },
                    onRejected = {
                        if (!isDisposed) {
                            loadFailed = true
                            currentOnLoadError()
                        }
                        null
                    },
                )

            val clickListener: (Event) -> Unit = { event ->
                val mouseEvent = event as? MouseEvent
                val viewer = viewerInstance
                if (mouseEvent != null && viewer != null) {
                    val hits = viewer.hitTest(mouseEvent.offsetX, mouseEvent.offsetY)
                    if (hits.length > 0) {
                        currentOnTap()
                    }
                }
            }
            canvas.addEventListener("click", clickListener)

            val gestureEndListener: (Event) -> Unit = {
                spec.onCameraGestureEnd?.invoke(
                    spec.cameraDistance,
                    spec.cameraAzimuth,
                    spec.cameraElevation,
                )
            }
            canvas.addEventListener("pointerup", gestureEndListener)
            canvas.addEventListener("pointercancel", gestureEndListener)
            canvas.addEventListener("mouseup", gestureEndListener)
        },
        onResize = { width, height ->
            viewerInstance?.resize(width, height)
        },
        onTeardown = {
            isDisposed = true
            runCatching { viewerInstance?.dispose() }
            viewerInstance = null
        },
    )
}
