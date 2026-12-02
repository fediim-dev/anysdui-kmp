Use the `urn:anysdui:compose-xr:1.0.0` catalog when adding spatial chrome (`XrOrbiter`) around an AnySDUI surface on Android XR, with deterministic 2D fallback on phones, tablets, Desktop, iOS, and Web.
- Place `XrOrbiter` near the root of a surface to attach a toolbar, navigation bar, or status pill to a panel edge (`edge`: `top`, `bottom`, `start`, or `end`) separated by `offsetDp` (0 to 128 dp, default 16) and aligned with `alignment` (`start`, `center`, or `end`).
- Always supply `child` with the id of the single toolbar or control container component to render inside the orbiter.
- Set `fallback2d` to `inline` (default) when the orbiter's controls must remain reachable inline on 2D screens, or `omit` when the orbiter holds XR-only affordances that should be hidden on 2D targets.
- Configure initial 3D panel dimensions, offset, and movability in `createSurface.metadata.extensions.anysdui_xr_panel`, never on individual components.
- On wired XR and display glasses, black renders transparent and alpha is ignored, so a theme must not depend on either.
