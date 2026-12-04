package dev.fediim.anysdui.compose.xr

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.validation.XrPanelSpec
import dev.fediim.anysdui.validation.XrPassthroughPolicy
import dev.fediim.anysdui.validation.decodeXrPanelSpec

/**
 * Decodes the validated [XrPanelSpec] from [state]'s retained `anysdui_xr_panel` surface extension
 * (`RFC-0013` §3–§4), or returns the default [XrPanelSpec] when absent. With
 * [ignoreAgentPassthrough], the result's passthrough is [XrPassthroughPolicy.INHERIT] and its other
 * settings are the agent's.
 */
internal fun resolveXrPanelSpec(
    state: SurfaceState,
    ignoreAgentPassthrough: Boolean = false,
): XrPanelSpec {
    val spec =
        state.extensions[CreateSurface.ANYSDUI_XR_PANEL]?.let { decodeXrPanelSpec(it).getOrNull() }
            ?: XrPanelSpec()
    return if (ignoreAgentPassthrough) spec.copy(passthrough = XrPassthroughPolicy.INHERIT)
    else spec
}

/**
 * Maps [policy] to the passthrough opacity a spatial panel asks for: `1f` for
 * [XrPassthroughPolicy.PREFERRED], `0f` for [XrPassthroughPolicy.DISABLED], and `null` (no request)
 * for [XrPassthroughPolicy.INHERIT].
 */
internal fun passthroughOpacityRequest(policy: XrPassthroughPolicy): Float? =
    when (policy) {
        XrPassthroughPolicy.PREFERRED -> 1f
        XrPassthroughPolicy.DISABLED -> 0f
        XrPassthroughPolicy.INHERIT -> null
    }

/**
 * Hosts an AnySDUI [SurfaceState] inside an Android XR `Subspace` + `SpatialPanel` when spatial UI
 * is active (`LocalSpatialCapabilities.current.isSpatialUiEnabled`), or delegates directly to the
 * standard 2D `SduiSurface` on 2D Android and non-Android targets (`RFC-0013` §6.3, §7).
 *
 * While the spatial panel is shown it asks for the panel's passthrough policy. A `preferred` or
 * `disabled` panel clears the app-wide passthrough preference on leaving composition.
 *
 * @param state Observable surface state holding the component tree, data model, and extensions.
 * @param renderer Catalog renderer (or composite renderer) for the surface's components.
 * @param modifier Layout modifier applied to the 2D surface container.
 * @param ignoreAgentPassthrough When true, the surface behaves as `inherit` whatever the agent
 *   sent: it makes no request and clears nothing on leaving composition, so a preference the host
 *   set itself survives. Turning it on while this surface's request is live clears the preference
 *   once, so set it from the first composition to keep the host's own. It covers this surface only.
 *   When false, the default, the agent's value applies.
 */
@Composable
fun XrSpatialSurface(
    state: SurfaceState,
    renderer: CatalogRenderer,
    modifier: Modifier = Modifier,
    ignoreAgentPassthrough: Boolean = false,
) {
    val panelSpec =
        remember(state.extensions, ignoreAgentPassthrough) {
            resolveXrPanelSpec(state, ignoreAgentPassthrough)
        }
    PlatformXrSpatialSurface(
        state = state,
        renderer = renderer,
        panelSpec = panelSpec,
        modifier = modifier,
    )
}

/** Renders [SduiSurface] wrapped in a [Box] carrying [modifier]. */
@Composable
internal fun Render2dSpatialSurfaceFallback(
    state: SurfaceState,
    renderer: CatalogRenderer,
    modifier: Modifier,
) {
    Box(modifier = modifier) { SduiSurface(state = state, renderer = renderer) }
}

/** Platform seam for [XrSpatialSurface] (`RFC-0013` §6.3). */
@Composable
internal expect fun PlatformXrSpatialSurface(
    state: SurfaceState,
    renderer: CatalogRenderer,
    panelSpec: XrPanelSpec,
    modifier: Modifier,
)
