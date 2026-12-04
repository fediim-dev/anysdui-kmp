package dev.fediim.anysdui.compose.xr

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.xr.compose.platform.LocalSession
import androidx.xr.compose.platform.LocalSpatialCapabilities
import androidx.xr.compose.spatial.ContentEdge
import androidx.xr.compose.spatial.Orbiter
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.movable
import androidx.xr.compose.subspace.layout.offset
import androidx.xr.compose.subspace.layout.resizable
import androidx.xr.compose.subspace.layout.width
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
    when (edge) {
        XrOrbiterEdge.Top,
        XrOrbiterEdge.Bottom -> {
            val horizontalEdge =
                if (edge == XrOrbiterEdge.Top) ContentEdge.Top else ContentEdge.Bottom
            val horizontalAlignment =
                when (alignment) {
                    XrOrbiterAlignment.Start -> Alignment.Start
                    XrOrbiterAlignment.Center -> Alignment.CenterHorizontally
                    XrOrbiterAlignment.End -> Alignment.End
                }
            Orbiter(
                position = horizontalEdge,
                offset = clampedOffsetDp.dp,
                alignment = horizontalAlignment,
            ) {
                Box(modifier = modifier) { child() }
            }
        }
        XrOrbiterEdge.Start,
        XrOrbiterEdge.End -> {
            val verticalEdge =
                if (edge == XrOrbiterEdge.Start) ContentEdge.Start else ContentEdge.End
            val verticalAlignment =
                when (alignment) {
                    XrOrbiterAlignment.Start -> Alignment.Top
                    XrOrbiterAlignment.Center -> Alignment.CenterVertically
                    XrOrbiterAlignment.End -> Alignment.Bottom
                }
            Orbiter(
                position = verticalEdge,
                offset = clampedOffsetDp.dp,
                alignment = verticalAlignment,
            ) {
                Box(modifier = modifier) { child() }
            }
        }
    }
}
