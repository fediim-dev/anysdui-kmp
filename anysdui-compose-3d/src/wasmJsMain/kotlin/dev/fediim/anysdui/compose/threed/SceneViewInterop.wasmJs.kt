@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package dev.fediim.anysdui.compose.threed

import kotlin.js.JsAny
import kotlin.js.JsArray
import kotlin.js.Promise

/**
 * Verifies whether `window.sceneview` is available in the global browser environment.
 *
 * [Invariant] Evaluates dynamically at runtime so test environments or offline browser sessions
 * lacking `sceneview-web` script tags degrade to placeholders rather than crashing.
 */
@JsFun("() => typeof window !== 'undefined' && typeof window.sceneview !== 'undefined'")
internal external fun isSceneviewAvailable(): Boolean

/**
 * Creates a `SceneViewer` instance attached to the DOM canvas element identified by [canvasId].
 *
 * [Invariant] Returns a [Promise] resolving with the viewer instance once Filament and the canvas
 * context initialize. Automatically polyfills `Filament.LightManager.prototype.destroy` to prevent
 * teardown crashes in `sceneview-web`.
 */
@JsFun(
    """(canvasId) => {
    function polyfillLightManager() {
        try {
            if (typeof Filament !== 'undefined' && Filament.LightManager && !Filament.LightManager.prototype.destroy) {
                Filament.LightManager.prototype.destroy = function() {};
            }
        } catch (_) {}
    }
    polyfillLightManager();
    return window.sceneview.createViewer(canvasId).then((viewer) => {
        polyfillLightManager();
        try {
            const origDispose = viewer.dispose;
            if (typeof origDispose === 'function') {
                viewer.dispose = function() {
                    polyfillLightManager();
                    try {
                        origDispose.call(viewer);
                    } catch (e) {
                        console.warn('SceneViewer dispose warning:', e);
                    }
                };
            }
        } catch (_) {}
        return viewer;
    });
}"""
)
internal external fun jsCreateViewer(canvasId: String): Promise<SceneViewer>

/**
 * External JS interface defining the required subset of the `sceneview-web` [SceneViewer] API.
 *
 * [Invariant] Inherits from [JsAny] as required for Kotlin/Wasm external interfaces.
 */
internal external interface SceneViewer : JsAny {
    fun loadModel(url: String): Promise<JsAny?>

    fun setCameraOrbit(theta: Double, phi: Double, distance: Double)

    fun setCameraTarget(x: Double, y: Double, z: Double)

    fun setAutoRotate(enabled: Boolean)

    fun setAutoRotateSpeed(speed: Double)

    fun resize(width: Int, height: Int)

    fun hitTest(x: Double, y: Double): JsArray<JsAny?>

    fun dispose()
}
