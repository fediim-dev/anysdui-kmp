---
description: Register the opt-in spatial computing and Android XR catalog in your client.
---

# XR catalog

## In depth

### The XR catalog

`anysdui-compose-xr` (`urn:anysdui:compose-xr:1.0.0`) is the opt-in spatial computing and Android XR catalog specified by [RFC-0013](../../rfc/0013-spatial-computing-and-xr.md). It is published as `dev.fediim:anysdui-compose-xr` ([Publishing & Consuming the Libraries](../release/publishing.md)); on Android it brings the beta `androidx.xr.compose`, so Android consumers inherit a pre-release dependency.

**Registration.** Register `ComposeXrRenderer` (package `dev.fediim.anysdui.compose.xr.anysdui.generated`) with a `CatalogValidator` built from `contract/catalogs/compose-xr-catalog.json`, and advertise `urn:anysdui:compose-xr:1.0.0` in `supportedCatalogIds`.

**`XrSpatialSurface`.** Hosts an AnySDUI `SurfaceState` in Android XR spatial mode (`androidx.xr.compose.spatial.Subspace` + `SpatialPanel`). When spatial UI is enabled (`LocalSpatialCapabilities.current.isSpatialUiEnabled`), it creates a 3D panel with dimensions, offset, movability, and passthrough decoded from the `createSurface.metadata.extensions.anysdui_xr_panel` surface extension (`XrPanelSpec`). On 2D Android, Desktop (JVM), iOS, JS, and WasmJs, it renders cleanly as a standard 2D `SduiSurface` with zero overhead.

The panel's `passthrough` setting is requested while the spatial panel is shown: `preferred` asks for passthrough, `disabled` asks for none, and `inherit` makes no request and leaves the app's and system's choice alone. The preference is app-wide, so with two surfaces on screen the last one to write wins. A `preferred` or `disabled` surface clears the whole preference when it leaves composition, including another surface's request or a preference the host set itself.

To refuse the agent's value, a host passes `ignoreAgentPassthrough = true` to `XrSpatialSurface`. The surface then behaves as `inherit`: it makes no request and clears nothing when it leaves composition, so a preference the host set itself survives, and the other panel settings still apply. By default the agent's value applies, including until the setting turns on, and turning it on while the surface's request is live clears the preference once, so set it from the first composition. It covers one surface, so set it on every surface. It governs only what `XrSpatialSurface` does: the agent's value stays readable in `state.extensions`, and the setting does not limit panel size, so a large non-movable panel can still cover the user's view.

!!! note "Home Space and Full Space"
    Apps open in Home Space, where a surface stays flat. Spatial UI needs Full Space, and a host gets there with `session.scene.requestFullSpace()` or the manifest property `android.window.PROPERTY_XR_ACTIVITY_START_MODE` set to `XR_ACTIVITY_START_MODE_FULL_SPACE_MANAGED`.

!!! note "Wired XR and display glasses"
    These displays are additive: black renders transparent and alpha is ignored, so a theme must not depend on either.

**`XrOrbiter`.** Floating spatial chrome container anchored to a panel edge:
*   `edge`: `"top"`, `"bottom"`, `"start"`, or `"end"` (default `"top"`).
*   `offsetDp`: Separation in dp from the panel edge (0..128, default `16f`).
*   `alignment`: `"start"`, `"center"`, or `"end"` (default `"center"`).
*   `fallback2d`: Policy on 2D non-spatial targets (default `"inline"`).
    *   `"inline"`: Renders `child` inline in an edge-aligned `Box` with padding equal to `offsetDp`.
    *   `"omit"`: Skips composition entirely on 2D targets, hiding XR-only chrome.
*   `child`: Slot holding the single toolbar, navigation bar, or control container component.

On Android XR when spatial UI is active, `XrOrbiter` renders as an `androidx.xr.compose.spatial.Orbiter`. On non-spatial devices, C1 deterministic 2D fallback ensures consistent behaviour across all platforms.

---

