package dev.fediim.anysdui.compose.threed

import kotlin.js.Promise

/**
 * Verifies whether `window.sceneview` is available in the global browser environment.
 *
 * [Invariant] Evaluates dynamically at runtime so test environments or offline browser sessions
 * lacking `sceneview-web` script tags degrade to placeholders rather than crashing.
 */
internal fun isSceneviewAvailable(): Boolean {
    return js("typeof window !== 'undefined' && typeof window.sceneview !== 'undefined'") as Boolean
}

/**
 * Creates a `SceneViewer` instance attached to the DOM canvas element identified by [canvasId].
 *
 * [Invariant] Returns a [Promise] resolving with the viewer instance once Filament and the canvas
 * context initialize. Automatically polyfills `Filament.LightManager.prototype.destroy` to prevent
 * teardown crashes in `sceneview-web`.
 */
internal fun jsCreateViewer(canvasId: String): Promise<SceneViewer> {
    return js(
        """
        (function() {
            function polyfillLightManager() {
                try {
                    if (typeof Filament !== 'undefined' && Filament.LightManager && !Filament.LightManager.prototype.destroy) {
                        Filament.LightManager.prototype.destroy = function() {};
                    }
                } catch (_) {}
            }
            polyfillLightManager();
            return window.sceneview.createViewer(canvasId).then(function(viewer) {
                polyfillLightManager();
                try {
                    var origDispose = viewer.dispose;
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
        })()
    """
    )
        as Promise<SceneViewer>
}

/** External JS interface defining the required subset of the `sceneview-web` [SceneViewer] API. */
internal external interface SceneViewer {
    fun loadModel(url: String): Promise<Any?>

    fun setCameraOrbit(theta: Double, phi: Double, distance: Double)

    fun setCameraTarget(x: Double, y: Double, z: Double)

    fun setAutoRotate(enabled: Boolean)

    fun setAutoRotateSpeed(speed: Double)

    fun resize(width: Int, height: Int)

    fun hitTest(x: Double, y: Double): Array<Any?>

    fun dispose()
}
