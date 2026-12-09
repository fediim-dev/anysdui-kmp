package dev.fediim.anysdui.compose.xr

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.xr.compose.platform.LocalSession
import androidx.xr.compose.platform.LocalSpatialCapabilities
import androidx.xr.compose.spatial.Orbiter
import androidx.xr.compose.spatial.OrbiterDefaults
import androidx.xr.compose.spatial.OrbiterPosition
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.movable
import androidx.xr.compose.subspace.layout.offset
import androidx.xr.compose.subspace.layout.resizable
import androidx.xr.compose.subspace.layout.width
import androidx.xr.compose.unit.DpVolumeOffset
import androidx.xr.scenecore.SpatialEnvironment
import androidx.xr.scenecore.scene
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
    if (LocalSpatialCapabilities.current.isSpatialUiEnabled) {
        val session = LocalSession.current
        val opacity = passthroughOpacityRequest(panelSpec.passthrough)
        // ponytail: the preference is app-wide, so with two surfaces the last writer wins and a
        // non-inherit surface leaving composition clears it; reference-count for multi-panel.
        DisposableEffect(session, opacity) {
            if (session == null || opacity == null) {
                onDispose {}
            } else {
                val environment = session.scene.spatialEnvironment
                environment.preferredPassthroughOpacity = opacity
                onDispose {
                    environment.preferredPassthroughOpacity =
                        SpatialEnvironment.NO_PASSTHROUGH_OPACITY_PREFERENCE
                }
            }
        }
        Subspace {
            var subspaceModifier =
                SubspaceModifier.width(panelSpec.widthDp.dp)
                    .height(panelSpec.heightDp.dp)
                    .offset(
                        x = panelSpec.offsetDp.x.dp,
                        y = panelSpec.offsetDp.y.dp,
                        z = panelSpec.offsetDp.z.dp,
                    )
            if (panelSpec.movable) {
                subspaceModifier = subspaceModifier.movable()
            }
            if (panelSpec.resizable) {
                subspaceModifier = subspaceModifier.resizable()
            }
            SpatialPanel(modifier = subspaceModifier) {
                Render2dSpatialSurfaceFallback(
                    state = state,
                    renderer = renderer,
                    modifier = modifier,
                )
            }
        }
    } else {
        Render2dSpatialSurfaceFallback(state = state, renderer = renderer, modifier = modifier)
    }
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
    if (!LocalSpatialCapabilities.current.isSpatialUiEnabled) {
        Render2dOrbiterFallback(
            edge = edge,
            clampedOffsetDp = clampedOffsetDp,
            alignment = alignment,
            fallback2d = fallback2d,
            modifier = modifier,
            child = child,
        )
        return
    }
    Orbiter(position = orbiterPosition(edge, clampedOffsetDp, alignment)) {
        Box(modifier = modifier) { child() }
    }
}

/**
 * Maps an edge, an outward gap and an alignment along that edge onto an rc01 [OrbiterPosition].
 *
 * [Invariant] The orbiter sits outside [edge] and `clampedOffsetDp` further out; along the edge,
 * Start and End keep it inside the panel's corresponding corner. The rc01 offset is in world space:
 * y grows upward and x grows toward the layout's End, so Top is `+y` and Start is `-x`; z keeps the
 * default orbiter elevation.
 */
private fun orbiterPosition(
    edge: XrOrbiterEdge,
    clampedOffsetDp: Float,
    alignment: XrOrbiterAlignment,
): OrbiterPosition {
    val gap = clampedOffsetDp.dp
    val zero = 0.dp
    val elevation = OrbiterDefaults.Elevation
    val outside = OrbiterPosition.EdgeAlignment.Outside
    val inside = OrbiterPosition.EdgeAlignment.Inside
    return when (edge) {
        XrOrbiterEdge.Top -> {
            val offset = DpVolumeOffset(x = zero, y = gap, z = elevation)
            when (alignment) {
                XrOrbiterAlignment.Start ->
                    OrbiterPosition.TopStart(
                        horizontalEdgeAlignment = inside,
                        verticalEdgeAlignment = outside,
                        offset = offset,
                    )
                XrOrbiterAlignment.Center ->
                    OrbiterPosition.TopCenter(verticalEdgeAlignment = outside, offset = offset)
                XrOrbiterAlignment.End ->
                    OrbiterPosition.TopEnd(
                        horizontalEdgeAlignment = inside,
                        verticalEdgeAlignment = outside,
                        offset = offset,
                    )
            }
        }
        XrOrbiterEdge.Bottom -> {
            val offset = DpVolumeOffset(x = zero, y = -gap, z = elevation)
            when (alignment) {
                XrOrbiterAlignment.Start ->
                    OrbiterPosition.BottomStart(
                        horizontalEdgeAlignment = inside,
                        verticalEdgeAlignment = outside,
                        offset = offset,
                    )
                XrOrbiterAlignment.Center ->
                    OrbiterPosition.BottomCenter(verticalEdgeAlignment = outside, offset = offset)
                XrOrbiterAlignment.End ->
                    OrbiterPosition.BottomEnd(
                        horizontalEdgeAlignment = inside,
                        verticalEdgeAlignment = outside,
                        offset = offset,
                    )
            }
        }
        XrOrbiterEdge.Start -> {
            val offset = DpVolumeOffset(x = -gap, y = zero, z = elevation)
            when (alignment) {
                XrOrbiterAlignment.Start ->
                    OrbiterPosition.TopStart(
                        horizontalEdgeAlignment = outside,
                        verticalEdgeAlignment = inside,
                        offset = offset,
                    )
                XrOrbiterAlignment.Center ->
                    OrbiterPosition.CenterStart(horizontalEdgeAlignment = outside, offset = offset)
                XrOrbiterAlignment.End ->
                    OrbiterPosition.BottomStart(
                        horizontalEdgeAlignment = outside,
                        verticalEdgeAlignment = inside,
                        offset = offset,
                    )
            }
        }
        XrOrbiterEdge.End -> {
            val offset = DpVolumeOffset(x = gap, y = zero, z = elevation)
            when (alignment) {
                XrOrbiterAlignment.Start ->
                    OrbiterPosition.TopEnd(
                        horizontalEdgeAlignment = outside,
                        verticalEdgeAlignment = inside,
                        offset = offset,
                    )
                XrOrbiterAlignment.Center ->
                    OrbiterPosition.CenterEnd(horizontalEdgeAlignment = outside, offset = offset)
                XrOrbiterAlignment.End ->
                    OrbiterPosition.BottomEnd(
                        horizontalEdgeAlignment = outside,
                        verticalEdgeAlignment = inside,
                        offset = offset,
                    )
            }
        }
    }
}
