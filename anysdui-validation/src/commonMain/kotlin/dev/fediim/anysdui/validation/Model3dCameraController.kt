package dev.fediim.anysdui.validation

/**
 * Imperative camera controller for a mounted 3D model viewport.
 *
 * [Invariant] Exposed via `SurfaceHost.registerModel3dController` and addressed by component ID
 * from agent `callRendererFunction` messages (`model3d_resetCamera`, `model3d_frameContent`,
 * `model3d_setCamera`). [Invariant] Camera angles are expressed in degrees; distance is in scene
 * units. [Anti-Pattern] Do not drive continuous camera animations through data model updates; use
 * imperative commands instead to prevent whole-surface recompositions.
 */
interface Model3dCameraController {
    /** Resets the camera pose to default values (distance = 4f, azimuth = 0f, elevation = 15f). */
    fun resetCamera()

    /**
     * Frames the model content centrally within the viewport by restoring default framing distance
     * and orientation.
     */
    fun frameContent()

    /**
     * Sets the camera pose explicitly with optional distance, azimuth, and elevation.
     *
     * @param distance Distance from target in scene units, or null to leave unchanged.
     * @param azimuth Horizontal orbit angle in degrees, or null to leave unchanged.
     * @param elevation Vertical orbit angle in degrees, or null to leave unchanged.
     */
    fun setCamera(distance: Float?, azimuth: Float?, elevation: Float?)
}
