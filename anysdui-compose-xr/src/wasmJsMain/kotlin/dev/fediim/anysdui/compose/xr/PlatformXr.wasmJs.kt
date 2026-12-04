package dev.fediim.anysdui.compose.xr

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.validation.XrPanelSpec

@Composable
internal actual fun PlatformXrSpatialSurface(
    state: SurfaceState,
    renderer: CatalogRenderer,
    panelSpec: XrPanelSpec,
    modifier: Modifier,
) {
    Render2dSpatialSurfaceFallback(state = state, renderer = renderer, modifier = modifier)
}

@Composable
internal actual fun PlatformXrOrbiter(
    edge: XrOrbiterEdge,
    clampedOffsetDp: Float,
    alignment: XrOrbiterAlignment,
    fallback2d: XrOrbiterFallback2d,
    modifier: Modifier,
    child: @Composable () -> Unit,
) {
    Render2dOrbiterFallback(
        edge = edge,
        clampedOffsetDp = clampedOffsetDp,
        alignment = alignment,
        fallback2d = fallback2d,
        modifier = modifier,
        child = child,
    )
}
