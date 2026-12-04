# Themes and states

## Interactive Component State Consistency ([RFC-0002 §4.3, §8](../../rfc/0002-theming-styling-and-states.md#43-adopted-state-vocabulary))

All interactive components across all four standard catalogs (`sample-designsystem`, `compose-foundation`, `compose-material`, `compose-material3`) expose a unified, consistent state property vocabulary:

1. **`enabled` (`DynamicBoolean = true`)**:
   - Exposed on all interactive components (buttons, input fields, pickers, tabs, modals, audio player).
   - Informs `disabled` state tracking and emits `"disabled"` into schema `x-stateSupport`.
2. **`selected` (`DynamicBoolean = false`)**:
   - Exposed on selectable components (`M2RadioButton`, `M3RadioButton`, `M3InputChip`).
   - Informs selection state tracking and emits `"selected"` into schema `x-stateSupport`.
3. **`readOnly` (`DynamicBoolean = false`)**:
   - Exposed on input components (`DsTextField`, `BasicTextField`, `DateTimeInput`, `M2TextField`, `M2OutlinedTextField`, `M3TextField`, `M3OutlinedTextField`).
   - Prevents editing while preserving focus and selection, and emits `"readOnly"` into schema `x-stateSupport`.
   - A two-way `value` that is not a `{"@path": ...}` binding cannot be stored, so the generated renderer draws the component read-only, or disabled when it has no `readOnly` parameter ([Two-way binding](../../guides/catalog/annotate-components.md#two-way-binding)). This comes from the binding, not from the node's `readOnly` or `enabled` property, so theme state styling does not see it. The basic catalog's inputs do the same for a literal, function-call or missing `value`. The Material 3 content tier adds three two-way components: `M3FilterChip` (a boolean `value`, disabled without a binding, as above) and `M3SingleChoiceSegmentedButtonRow` and `M3MultiChoiceSegmentedButtonRow` (a string and a list-of-strings `value`). The navigation tier adds five selection containers with a string `value`, each holding the `key` of the selected child (`M3PrimaryTabRow`, `M3SecondaryTabRow`, `M3NavigationBar`, `M3NavigationRail` and `M3ModalDrawerSheet`), and `M3ModalNavigationDrawer.open`, an optional boolean that is two-way when it is a `{"@path"}` binding (the string `"true"` fails STRICT validation). The overlay tier adds the same optional `open` to `M3AlertDialog`, `M3ModalBottomSheet` and `M3DropdownMenu`, and a required string `message` on `M3SnackbarHost`, two-way when it is a `{"@path"}` binding: the host writes `""` to it when the snackbar ends, before it sends `onAction` or `onDismiss`. A row has no `enabled`, so it checks its own `value` and disables its `M3SegmentedButton` children when it is not a `{"@path"}` binding.
4. **`loading` (`DynamicBoolean = false`)**:
   - Exposed on button and action components (`Button`, `OutlinedButton`, `TextButton`, `IconButton`, `FAB`).
   - Suppresses click interactions (`enabled && !loading`) and emits `"loading"` into schema `x-stateSupport`.
5. **Container Isolation**:
   - Structural and layout containers (`Card`, `Column`, `Row`, `Box`) do not claim interactive action states (`pressed`, `hovered`, `focused`), ensuring state styling in `ThemeSpec` only targets genuine interactive elements.

## Material 3 Token Set: Shapes & Disabled Containers ([RFC-0002 §9 Seq 10](../../rfc/0002-theming-styling-and-states.md#9-rollout))

The `compose-material3` catalog provides full coverage for Material 3 shape scale and per-component disabled styling tokens:

1. **Shape Scale Tokens**:
   - Declared via `@SduiTheme(ResType.SHAPE)` on `Material3Shapes`: `extraSmall`, `small`, `medium`, `large`, `extraLarge`.
   - Dynamically resolves at render time against the enclosing `MaterialTheme.shapes`, reflecting host shape customizations.
2. **Disabled Container & Content Tokens**:
   - `Material3Colors` exposes semantic disabled tokens:
     - `buttonDisabledContainer` (`onSurface` with alpha 0.12)
     - `cardDisabledContainer` (`surfaceVariant` with alpha 0.38)
     - `textFieldDisabledContainer` (`onSurface` with alpha 0.04)
     - `disabledContent` (`onSurface` with alpha 0.38)
3. **Per-Component Styling**:
   - `M3Button`, `M3ElevatedButton`, `M3FilledTonalButton`, `M3OutlinedButton`, `M3TextButton`, and `M3IconButton` support `disabledContainerColor` and `disabledContentColor`.
   - `M3Card`, `M3ElevatedCard`, and `M3OutlinedCard` support `enabled`, `disabledContainerColor`, and `disabledContentColor`, automatically switching to disabled tokens when `enabled = false`.
   - `M3TextField` and `M3OutlinedTextField` support `containerColor` and `disabledContainerColor`.

## Playground Theme Creator, State Matrix & Contrast Warnings ([RFC-0002 §9 Seq 12](../../rfc/0002-theming-styling-and-states.md#9-rollout))

The AnySDUI Playground incorporates a visual Theme Creator, synchronized side-by-side light and dark preview, component state matrix, and automated WCAG contrast validation:

1. **Visual Token Editing (`PlaygroundThemePanel`)**:
   - Integrated as the "Theme" tab in the Playground data panel.
   - Allows live interactive configuration of `ThemeSpec` tokens:
     - Color tokens (`light` and `dark` hex definitions, visual color swatches).
     - Typography tokens (font family, font size in sp, font weight in range 100..900, line height in sp).
     - Shape scale tokens (`extraSmall`, `small`, `medium`, `large`, `extraLarge` corner radius in dp).
     - Spacing tokens (`xs`, `sm`, `md`, `lg`, `xl` in dp).
     - Motion (the "Motion" sub-tab): duration, easing and spring tokens, the default transition, and per-component `transition`, `states`, `enter` and `exit`. Every edit is encoded and checked with the server's `motion` checks (the same `validateThemeSpec` scope an agent's theme passes); a refused edit shows its first error as `path: message` and is not applied.
   - Provides preset actions including one-click Material 3 baseline token injection and theme reset.
2. **`ThemeSpec` JSON Roundtrip Serialization**:
   - `encodeThemeSpec(ThemeSpec): JsonObject` in `anysdui-validation` provides lossless roundtripping with `decodeThemeSpec(JsonElement): Result<ThemeSpec>`, supporting theme export and synchronization over the network.
3. **Side-by-Side Light and Dark Canvas Preview**:
   - The Playground preview toolbar includes a `Split` button alongside `Light` and `Dark`.
   - In split mode, the canvas displays simultaneous, synchronized light and dark viewports, with corresponding theme modes injected via `LocalThemeMode` and `LocalThemeSpec`.
   - The canvas `MaterialTheme` and `DsTheme` colours, and the colour-token props of the components, follow the theme's colour tokens in each pane's mode. A surface whose own mode is `SYSTEM` takes the mode its host provides around it, so each pane draws in its own mode; an explicit `LIGHT` or `DARK` on the surface wins.
4. **Component State Preview Matrix**:
   - Generates specimen nodes and synthetic themes for the 6 core interactive states: `default`, `hovered`, `pressed`, `focused`, `disabled`, and `error`.
   - Renders live isolated preview cards demonstrating how state styling rules and state layers reflect across component variations.
5. **Automated WCAG AA Contrast Validation**:
   - Evaluates sRGB relative luminance and contrast ratios between foreground and background color token pairs (e.g. `onPrimary` on `primary`, `onSurface` on `surface`).
   - Surfaces non-blocking warnings distinguishing normal text failures (< 4.5:1) from severe large text / graphical component failures (< 3.0:1).
6. **Reduce-motion preview**:
   - The Motion sub-tab has a "Reduce motion preview" toggle that sets `MotionPolicy.REDUCED` on the preview canvas only, so a padding or slide change snaps while colour and opacity still fade. Off follows the device setting (`MotionPolicy.SYSTEM`); the toggle never turns reduced motion off against it. It is not part of the theme, the undo history or the editor sync, and does not affect the Server Client pane.

## Server ThemeSpec Validation, Broadcast & ThemePolicy Enforcement ([RFC-0002 §9 Seq 13](../../rfc/0002-theming-styling-and-states.md#9-rollout), [RFC-0002 §5.6](../../rfc/0002-theming-styling-and-states.md#56-delivery-and-precedence-of-themes))

The server enforces strict `ThemeSpec` validation, room-level broadcast, and host/agent conflict resolution across all connected clients and editors:

1. **Initial Connection (`createSurface.metadata.extensions.anysdui_theme`)**:
   - On initial client handshake over `/a2ui`, `PlaygroundScenarioHandler.onConnect` attaches the active room theme under `metadata.extensions.anysdui_theme`.
   - `SduiMessageBuilder` validates the `theme(…)` it attaches strictly as a `ThemeSpec` (`CatalogValidator.validateThemeSpec`: token count caps <= 256, alias hop limit <= 8, no circular cycles, valid hex colors, font family allowlist, shape/dimen bounds).
2. **Editor Theme Updates (`updateTheme` & `updateLayout`)**:
   - The Playground editor channel (`/playground/ws`) accepts dedicated `updateTheme` messages (`{"type": "updateTheme", "theme": { ... }, "baseRevision": N}`) as well as `updateLayout` messages carrying an optional `theme` property.
   - Incoming theme objects are validated strictly using `checkThemeSpec(theme, surfaceId)` (the `validateThemeSpec` checks in two scopes). An invalid `motion` section alone is dropped (the server logs a count, the editor sees `themeSynced` without it and no error frame); malformed structures, invalid hex strings, or cap violations elsewhere trigger immediate `error` response frames (`{"type": "error", "message": "Theme validation failed: ..."}`).
   - Optimistic concurrency is enforced via `baseRevision` checks against `room.revision`, rejecting stale edits with `staleRevision` error codes.
3. **Theme Broadcasts**:
   - **A2UI Clients (`/a2ui`)**: Because A2UI v1.0 standard permits no custom or unstandardized wire messages on `/a2ui`, runtime theme updates are broadcast to connected client applications via standard `callRendererFunction` envelopes (`Catalog.callRendererFunction`), whose `rendererFunctionResponse` the server logs and drops:
     ```json
     {
       "version": "1.0",
       "callRendererFunction": {
         "functionCallId": "0b7e6f0e-3c2a-4a55-9d61-1f2a8f5c9e10",
         "callFunction": {
           "@call": "setTheme",
           "catalogId": "urn:anysdui:sample-designsystem:1.0.0",
           "args": {
             "surfaceId": "surf_playground",
             "theme": { ... }
           }
         }
       }
     }
     ```
   - **Peer Web Editors (`/playground/ws`)**: Collaborative editors in the same room receive synchronized `themeSynced` (for `updateTheme`) or `layoutSynced` (for `updateLayout`) WebSocket frames containing the effective theme and incremented `revision`; `layoutSynced` also carries `previewHeld` while paired clients are not being sent the components and `from`, the sender's editor id.
4. **`ThemePolicy` Enforcement**:
   - Handlers enforce the configured `ThemePolicy` ([RFC-0002 §5.6](../../rfc/0002-theming-styling-and-states.md#56-delivery-and-precedence-of-themes)), defaulting to `ThemePolicy.MERGE` per operator decision:
     - `ThemePolicy.HOST_ONLY`: Host theme is immutable. Agent/editor theme updates are ignored and overridden with the host theme.
     - `ThemePolicy.MERGE` (Default): Overrides and additions in the agent/editor theme are deep-merged on top of the host baseline tokens and component overrides.
     - `ThemePolicy.AGENT_WINS`: The agent/editor theme completely replaces any host theme.
5. **Persistence**:
   - Room theme state is persisted atomically alongside components, data model, and revision in `playground_<pairingCode>.json`, preserving theme customizations across cache evictions and server restarts.

## Renderer themePolicy for agent theme calls

A renderer's `SurfaceHost.themePolicy` governs every agent theme path: the `createSurface` theme and the agent-callable `setTheme` and `setThemeMode` functions. For `setTheme` and `setThemeMode` the policy and the host theme are those of the `SurfaceHost` that received the call, whatever host the surface state itself names. (The server section above describes the Playground editor paths, which keep their own resolution; the server's `setTheme` broadcast to `/a2ui` clients is an agent call and follows each renderer's policy.)

- `HOST_ONLY`: `setTheme` and `setThemeMode` change nothing and are answered with a `rendererFunctionResponse` `error` of `EXECUTION_ERROR` ("An error occurred during function execution. Theme changes are disabled by the host's themePolicy (HOST_ONLY)"). The surface keeps the host theme, or a theme or mode the host set itself. The policy is checked before the handler reads any argument, so the answer is the same whatever the call carries, except that on a host holding the catalog an argument of a kind its schema refuses (for example `mode: {}`) is answered first with the host's fixed type text, which repeats no agent value: through these two calls a locked host tells its agent neither whether a surface id exists nor whether a theme or mode is valid.
- `MERGE` (default): each `setTheme` theme is merged over the configured host theme (`SurfaceHost.hostTheme`), not over the current theme, so a previous agent theme or a theme the host applied with `updateTheme` is discarded; with no host theme the agent theme applies. `setThemeMode` sets the mode override, and a non-`system` `mode` inside a `setTheme` theme also takes effect through the merge. Three fields are not merged per key: `stateLayers` stay the host's unless the agent theme's differ from the default opacities, and layers that differ replace the host's whole (an opacity left out of a supplied block is its default, not the host's; a block written at the default values counts as left out); `schemaVersion` is the agent theme's, `"1.0.0"` when it has none; a component's `defaults.modifier` is the host's operations followed by the agent's. The same merge applies to a `createSurface` theme.
- `AGENT_WINS`: `setTheme` replaces the theme and `setThemeMode` sets the mode override.

Host code calling `SurfaceState.updateTheme` or `updateMode` (for example the Playground editor) is not subject to the policy.

