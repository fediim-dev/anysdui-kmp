package dev.fediim.anysdui.runtime

/**
 * What [RenderScope.childState] reports for a child component before it is composed.
 *
 * [Invariant] Not the theme state `SduiState.LOADING`, which a component's own `loading` property
 * drives.
 */
public enum class ChildRenderState {
    /**
     * The child is not on the surface yet (while a signalled turn is open, or on a host with no
     * turn signal), or its renderer's [CatalogRenderer.isReady] is false.
     */
    LOADING,

    /** The child is on the surface, a renderer can draw its component and reports it ready. */
    READY,

    /**
     * The child is not on the surface after a signalled turn ended (STRICT host with a validator),
     * or the renderer that would draw the child cannot draw its component. Under several catalogs
     * that is the catalog the child resolves to, whatever the others hold.
     */
    FAILED,
}
