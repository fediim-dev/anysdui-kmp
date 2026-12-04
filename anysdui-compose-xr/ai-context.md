# Module Context: anysdui-compose-xr
Opt-in Android XR catalog.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
object dev.fediim.anysdui.compose.xr.ComposeXrCatalog — Catalog metadata for the opt-in spatial computing and Android XR catalog (`RFC-0013` §5–§6). (anysdui-compose-xr/src/commonMain/kotlin/dev/fediim/anysdui/compose/xr/XrOrbiter.kt:23)
fun dev.fediim.anysdui.compose.xr.XrOrbiter — Floating spatial chrome container attached to an edge of the enclosing panel (`RFC-0013` §5). (anysdui-compose-xr/src/commonMain/kotlin/dev/fediim/anysdui/compose/xr/XrOrbiter.kt:80)
enum dev.fediim.anysdui.compose.xr.XrOrbiterAlignment — Alignment of an [XrOrbiter] along its attached [XrOrbiterEdge] (`RFC-0013` §5.2). (anysdui-compose-xr/src/commonMain/kotlin/dev/fediim/anysdui/compose/xr/XrOrbiter.kt:38-45)
enum dev.fediim.anysdui.compose.xr.XrOrbiterEdge — Panel edge to which an [XrOrbiter] attaches in spatial UI mode (`RFC-0013` §5.2). (anysdui-compose-xr/src/commonMain/kotlin/dev/fediim/anysdui/compose/xr/XrOrbiter.kt:26-35)
enum dev.fediim.anysdui.compose.xr.XrOrbiterFallback2d — Rendering behavior of an [XrOrbiter] on 2D non-spatial targets (`RFC-0013` §5.3). (anysdui-compose-xr/src/commonMain/kotlin/dev/fediim/anysdui/compose/xr/XrOrbiter.kt:48-53)
fun dev.fediim.anysdui.compose.xr.XrSpatialSurface — Hosts an AnySDUI [SurfaceState] inside an Android XR `Subspace` + `SpatialPanel` when spatial UI is active (`LocalSpatialCapabilities.current.isSpatialUiEnabled`), or delegates directly to the standard 2D `SduiSurface` on 2D Android and non-Android targets (`RFC-0013` §6.3, §7). (anysdui-compose-xr/src/commonMain/kotlin/dev/fediim/anysdui/compose/xr/XrSpatialSurface.kt:62-78)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.xr

import androidx.compose.ui.Modifier
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.SurfaceState
import kotlin.enums.EnumEntries

object ComposeXrCatalog {
    constructor()
}

/**
 * @param edge Panel edge to attach the orbiter to (`top`, `bottom`, `start`, or `end`).
 *  @param offsetDp Distance in dp separating the orbiter from the panel edge (clamped to `0..128`).
 *  @param alignment Alignment of the orbiter along the attached edge (`start`, `center`, or `end`).
 *  @param fallback2d Fallback policy when spatial UI is not active (`inline` or `omit`).
 *  @param modifier Layout and styling modifiers applied to the orbiter container.
 *  @param child Single child component slot rendered inside the orbiter.
 */
fun XrOrbiter(edge: XrOrbiterEdge, offsetDp: Float, alignment: XrOrbiterAlignment, fallback2d: XrOrbiterFallback2d, modifier: Modifier, child: @Composable Function0<Unit>): Unit

enum XrOrbiterAlignment : Enum<XrOrbiterAlignment> {
    val entries: EnumEntries<XrOrbiterAlignment>
}

enum XrOrbiterEdge : Enum<XrOrbiterEdge> {
    val entries: EnumEntries<XrOrbiterEdge>
}

enum XrOrbiterFallback2d : Enum<XrOrbiterFallback2d> {
    val entries: EnumEntries<XrOrbiterFallback2d>
}

/**
 * While the spatial panel is shown it asks for the panel's passthrough policy. A `preferred` or
 *  `disabled` panel clears the app-wide passthrough preference on leaving composition.
 * 
 *  @param state Observable surface state holding the component tree, data model, and extensions.
 *  @param renderer Catalog renderer (or composite renderer) for the surface's components.
 *  @param modifier Layout modifier applied to the 2D surface container.
 *  @param ignoreAgentPassthrough When true, the surface behaves as `inherit` whatever the agent
 *    sent: it makes no request and clears nothing on leaving composition, so a preference the host
 *    set itself survives. Turning it on while this surface's request is live clears the preference
 *    once, so set it from the first composition to keep the host's own. It covers this surface only.
 *    When false, the default, the agent's value applies.
 */
fun XrSpatialSurface(state: SurfaceState, renderer: CatalogRenderer, modifier: Modifier, ignoreAgentPassthrough: Boolean): Unit

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
