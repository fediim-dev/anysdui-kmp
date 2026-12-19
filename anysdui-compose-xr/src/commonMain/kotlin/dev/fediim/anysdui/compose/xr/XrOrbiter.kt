package dev.fediim.anysdui.compose.xr

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiCatalog
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole

/** Catalog metadata for the opt-in spatial computing and Android XR catalog (`RFC-0013` §5–§6). */
@SduiCatalog(
    catalogId = "urn:anysdui:compose-xr:1.0.0",
    title = "Spatial Computing & XR",
    description = "An opt-in catalog for spatial chrome (XrOrbiter) and Android XR panel hosting.",
)
object ComposeXrCatalog

/** Panel edge to which an [XrOrbiter] attaches in spatial UI mode (`RFC-0013` §5.2). */
enum class XrOrbiterEdge {
    /** Top horizontal edge of the panel. */
    Top,
    /** Bottom horizontal edge of the panel. */
    Bottom,
    /** Start vertical edge of the panel. */
    Start,
    /** End vertical edge of the panel. */
    End,
}

/** Alignment of an [XrOrbiter] along its attached [XrOrbiterEdge] (`RFC-0013` §5.2). */
enum class XrOrbiterAlignment {
    /** Align toward the start of the edge. */
    Start,
    /** Center along the edge. */
    Center,
    /** Align toward the end of the edge. */
    End,
}

/** Rendering behavior of an [XrOrbiter] on 2D non-spatial targets (`RFC-0013` §5.3). */
enum class XrOrbiterFallback2d {
    /** Render the orbiter child inline in a box aligned to the corresponding edge. */
    Inline,
    /** Omit the orbiter and its child when spatial UI is inactive. */
    Omit,
}

/**
 * Floating spatial chrome container attached to an edge of the enclosing panel (`RFC-0013` §5).
 *
 * @param edge Panel edge to attach the orbiter to (`top`, `bottom`, `start`, or `end`).
 * @param offsetDp Distance in dp separating the orbiter from the panel edge (clamped to `0..128`).
 * @param alignment Alignment of the orbiter along the attached edge (`start`, `center`, or `end`).
 * @param fallback2d Fallback policy when spatial UI is not active (`inline` or `omit`).
 * @param modifier Layout and styling modifiers applied to the orbiter container.
 * @param child Single child component slot rendered inside the orbiter.
 */
@SduiExample(
    name = "xr-orbiter-toolbar",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "xr_workspace"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "xr_workspace", "components": [
    {"id": "root", "component": "XrOrbiter", "edge": "top", "offsetDp": 16, "alignment": "center", "fallback2d": "inline", "child": "toolbar_content"},
    {"id": "toolbar_content", "@catalogId": "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json", "component": "Row", "children": ["toolbar_open"]},
    {"id": "toolbar_open", "@catalogId": "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json", "component": "Button", "child": "toolbar_open_label", "action": {"event": {"name": "open_panel"}}},
    {"id": "toolbar_open_label", "@catalogId": "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json", "component": "Text", "text": "Open"}
  ]}}
]""",
)
@SduiComponent("XrOrbiter")
@SduiRole(SduiSemanticRole.CONTAINER, "xr_orbiter")
@Composable
fun XrOrbiter(
    @SduiDefault("XrOrbiterEdge.Top") edge: XrOrbiterEdge = XrOrbiterEdge.Top,
    @SduiSchema(
        """{"type":"number","minimum":0,"maximum":128,"default":16,"description":"Distance in dp from the panel edge."}"""
    )
    @SduiDefault("16f")
    offsetDp: Float = 16f,
    @SduiDefault("XrOrbiterAlignment.Center")
    alignment: XrOrbiterAlignment = XrOrbiterAlignment.Center,
    @SduiDefault("XrOrbiterFallback2d.Inline")
    fallback2d: XrOrbiterFallback2d = XrOrbiterFallback2d.Inline,
    modifier: Modifier = Modifier,
    @SduiChild child: @Composable () -> Unit,
) {
    val clampedOffsetDp = if (offsetDp.isFinite()) offsetDp.coerceIn(0f, 128f) else 16f
    PlatformXrOrbiter(
        edge = edge,
        clampedOffsetDp = clampedOffsetDp,
        alignment = alignment,
        fallback2d = fallback2d,
        modifier = modifier,
        child = child,
    )
}

/**
 * Renders the C1 2D fallback for [XrOrbiter] (`RFC-0013` §5.3): omits composition when [fallback2d]
 * is [XrOrbiterFallback2d.Omit], or lays out [child] inline with edge-aligned padding when
 * [fallback2d] is [XrOrbiterFallback2d.Inline].
 */
@Composable
internal fun Render2dOrbiterFallback(
    edge: XrOrbiterEdge,
    clampedOffsetDp: Float,
    alignment: XrOrbiterAlignment,
    fallback2d: XrOrbiterFallback2d,
    modifier: Modifier,
    child: @Composable () -> Unit,
) {
    if (fallback2d == XrOrbiterFallback2d.Omit) return
    val boxAlignment =
        when (edge) {
            XrOrbiterEdge.Top,
            XrOrbiterEdge.Bottom ->
                when (alignment) {
                    XrOrbiterAlignment.Start -> Alignment.CenterStart
                    XrOrbiterAlignment.Center -> Alignment.Center
                    XrOrbiterAlignment.End -> Alignment.CenterEnd
                }
            XrOrbiterEdge.Start,
            XrOrbiterEdge.End ->
                when (alignment) {
                    XrOrbiterAlignment.Start -> Alignment.TopStart
                    XrOrbiterAlignment.Center -> Alignment.CenterStart
                    XrOrbiterAlignment.End -> Alignment.BottomStart
                }
        }
    val edgeModifier =
        when (edge) {
            XrOrbiterEdge.Top -> Modifier.fillMaxWidth().padding(bottom = clampedOffsetDp.dp)
            XrOrbiterEdge.Bottom -> Modifier.fillMaxWidth().padding(top = clampedOffsetDp.dp)
            XrOrbiterEdge.Start -> Modifier.padding(end = clampedOffsetDp.dp)
            XrOrbiterEdge.End -> Modifier.padding(start = clampedOffsetDp.dp)
        }
    Box(modifier = modifier.then(edgeModifier), contentAlignment = boxAlignment) { child() }
}

/** Platform seam for [XrOrbiter] (`RFC-0013` §5.3). */
@Composable
internal expect fun PlatformXrOrbiter(
    edge: XrOrbiterEdge,
    clampedOffsetDp: Float,
    alignment: XrOrbiterAlignment,
    fallback2d: XrOrbiterFallback2d,
    modifier: Modifier,
    child: @Composable () -> Unit,
)
