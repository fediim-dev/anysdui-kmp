# RFC-0006 — Motion tokens and state transitions

| | |
|---|---|
| **Status** | **Accepted — MD-1 to MD-8 are binding**, with the proposed answers to the §12.2 open questions (operator, 2026-09-29 comment). The decision record is in §13. Implementation follows the §11 rollout. |
| **Date** | 2026-09-29 |
| **Affects** | `ThemeSpec` and its validation (`anysdui-runtime`) · the `$defs.ThemeSpec` schema in every `anysdui_types.<catalog-slug>.json` (`anysdui-processor`) · `RenderScope` · generated catalog renderers · the Playground · the DTCG importer (`anysdui-theme-import`) |
| **Supersedes** | — |
| **Related** | [RFC-0002](0002-theming-styling-and-states.md) §2 (motion deferred), §5.2–§5.6, §14 · [RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) A.3, the theme carrier · [Roadmap](../roadmap.md) Pillar 6 |
| **Tracking issues** | The RFC-0006 issue (this RFC). Implementation issues MOT-01 onwards are filed from §11; the `setTheme` `themePolicy` defect is a prerequisite of MOT-01. |

---

> Source paths are as of the tree this RFC read; a path under `org/example/anysdui` has since moved or been split.

## 1. Summary

RFC-0002 gave AnySDUI a runtime theme and a state model, and deferred motion: a state change today swaps one resolved style for another in a single frame. This RFC proposes how a theme describes motion, and how renderers apply it:

1. **Motion tokens** in one new top-level `ThemeSpec` section, `motion`: durations, easing curves and springs, with Material 3 defaults (MD-1).
2. **Transitions declared centrally** in the theme, per component and per state, never on nodes (MD-2).
3. **What animates**: scalar values in the resolved modifier chain, and typed component properties through runtime-owned animated accessors that generated and hand-written renderers call (MD-3, MD-4).
4. **Enter and exit** for children that appear in or leave a parent's child list, from a closed set of presets (MD-5).
5. **Reduce motion**: where the platform exposes the user's setting, it always wins; hosts may reduce motion further, never re-enable it (MD-6).
6. **Bounds under C6**: capped durations, bounded springs and curves, animated values clamped to their valid range on every frame, no repetition, capped concurrency. The runtime enforces them in every validation mode, and an invalid `motion` section drops only itself (MD-7).
7. **Compatibility**: `ThemeSpec.schemaVersion` becomes `1.1.0`, and every motion key is placed where today's runtime ignores it rather than rejecting the theme (MD-8).

No new A2UI message, no new wire field and no new dependency is introduced (§8, §9).

### 1.1 Decisions at a glance

| ID | Decision | Section | Tag | Status |
|---|---|---|---|---|
| MD-1 | Motion tokens in a top-level `ThemeSpec.motion` section | §6.1 | irreversible once published | **accepted** |
| MD-2 | Transitions declared per component and per state in `motion.components` | §6.2 | irreversible once published | **accepted** |
| MD-3 | Modifier-chain transitions: ops matched by source; ops that appear or leave animate from or to their identity; the rest snaps | §6.3 | reversible | **accepted** |
| MD-4 | Animated `RenderScope` accessors for typed properties; the processor emits calls to them | §6.4 | irreversible once published (public API, generated code) | **accepted** |
| MD-5 | Enter and exit presets for children of a child list | §6.5 | irreversible once published | **accepted** |
| MD-6 | Reduce motion: the platform's setting wins; hosts may only reduce further | §6.6 | reversible (behaviour); `MotionPolicy` irreversible once published | **accepted** |
| MD-7 | C6 bounds on motion input, enforced at validation and again at decode; an invalid `motion` drops only itself | §6.7 | reversible when loosened; tightening is a breaking change for agents | **accepted** |
| MD-8 | Schema versions, profile marker and compatibility | §6.8 | irreversible once published | **accepted** |

"Irreversible once published" follows RFC-0004's use: the decision changes the extension-profile schema or a public API that agents and consumers build against, so changing it after a release breaks them.

## 2. Motivation

- **State changes are abrupt.** `RenderScope.modifier` re-resolves the style for the active states and applies it in the same frame (§3.1). A button's pressed background, a field's error border and a selected chip's container all jump.
- **Design systems specify motion.** A brand's duration and easing scale is as much part of its identity as its colour roles. Material 3 publishes one (§4.2). A `ThemeSpec` that carries colour, type and shape but no motion cannot express a design system completely, which is what RFC-0002 set out to do.
- **Appearing and disappearing content jumps.** When an agent adds a child to a list or removes one, the layout snaps to its new shape.
- **Accessibility needs a single switch.** Once there is motion, users who turn on their platform's reduce-motion setting must get less of it, on every target. That rule has to exist before the first animation ships, not after.

### Non-goals

- **Keyframes, paths or arbitrary animations from agents.** Motion is a design-system concern, chosen from tokens and presets.
- **Repeating or infinite animations** (spinners, pulses, shimmer). Components that need them, such as a progress indicator, own them in Kotlin; a theme cannot start one.
- **Shared-element and navigation transitions.** Moving between screens is the host's business.
- **Per-node motion.** A node cannot carry its own transition, for the reasons RFC-0002 §8.3 gives for per-node state styling.
- **Gesture-driven motion** (drag physics, fling). Out of scope; a component owns its gestures.
- **Sending motion state to the agent.** As with transient states (RFC-0002 §5.5), nothing about an animation in progress travels on the wire.

## 3. Background

> Line references in this section are measured at `a6ee0d2`.

### 3.1 What exists in this repository

> **Superseded in part by MIG-06.** The "Effect of a theme validation error" and "Validation mode" rows describe `createSurface` before MIG-06. Since MIG-06 an agent theme on `createSurface` that fails validation is dropped with an error in every mode and the surface still renders with the host theme ([protocol](../reference/protocol/messages.md#createsurface-server-client), [RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) A.3); `setTheme` still throws. The same applies wherever this RFC says a STRICT `createSurface` drops the surface.

| Concern | Today | Reference |
|---|---|---|
| `ThemeSpec` sections | `schemaVersion` (default `"1.0.0"`), `mode`, `colors`, `typography`, `fontFamilies`, `shapes`, `spacing`, `elevation`, `stateLayers`, `components`. No motion. | `anysdui-runtime/src/commonMain/kotlin/org/example/anysdui/runtime/ThemeSpec.kt:216-226` |
| `ThemeSpec.schemaVersion` | Decoded, merged and encoded, never read to change behaviour | `ThemeSpec.kt:403`, `:444`, `:540` |
| Published `ThemeSpec` schema | `$defs.ThemeSpec` in each extension file, `additionalProperties: false`, emitted by the processor. The file itself carries `schemaVersion: "1.0.0"` and `x-profile: "anysdui-ext-2"` | `anysdui-processor/src/main/kotlin/dev/fediim/anysdui/processor/emit/ThemeSpecDefs.kt`; `contract/catalogs/anysdui_types.compose-material3.json` |
| Unknown top-level theme keys | Ignored by validation and by decoding | `anysdui-runtime/src/commonMain/kotlin/org/example/anysdui/runtime/validation/ThemeSpecValidation.kt:33-74`; `ThemeSpec.kt:437` |
| Unknown keys inside `components[type]` | **Rejected**: only `defaults`, `variants` and `states` are allowed | `validation/ThemeSpecComponentValidation.kt:110-133` |
| Unknown keys inside a style block (including each `states` entry) | **Rejected**: only `modifier`, `properties`, `stateLayer` and (on `defaults` and variants only) `modifierOrder` are allowed | `validation/ThemeSpecComponentValidation.kt:48-59` |
| Effect of a theme validation error | `setTheme` throws on the first error; in STRICT mode `createSurface` returns without creating the surface (amended by MIG-06: an invalid `createSurface` theme is now dropped in every validation mode and the surface is still created, see [`createSurface`](../reference/protocol/messages.md#createsurface-server-client).) | `anysdui-runtime/src/commonMain/kotlin/org/example/anysdui/runtime/FunctionRegistry.kt:171-174`; `SurfaceHost.kt:269-273` |
| Existing theme bounds | 256 entries per token kind, 64 `components` entries, 32 ops per block, token names of at most 64 characters, 8 alias hops | `ThemeSpecValidation.kt:85`, `:112`, `:157`; `ThemeSpecScaleValidation.kt:27`; `ThemeSpecComponentValidation.kt:27`, `:64` |
| Theme merge (`themePolicy = merge`, the default) | Agent token entries override host entries per key; component overrides deep-merge `defaults`, while `variants` and `states` entries are replaced per name | `ThemeSpec.kt:366-411`; `SurfaceHost.kt:43`; `SurfaceState.kt:100-107` |
| `themePolicy` on `setTheme` | **Not applied.** The agent-callable `setTheme` validates, decodes and replaces the surface theme wholesale, so `hostOnly` does not stop it and `merge` discards the host theme. Only `createSurface` resolves the policy. Filed as the `setTheme` `themePolicy` defect (amended by THM-15: the defect is fixed; `setTheme` and `setThemeMode` follow `themePolicy`, see [Renderer themePolicy for agent theme calls](../reference/protocol/themes-and-states.md#renderer-themepolicy-for-agent-theme-calls).) | `FunctionRegistry.kt:162-181`; `SurfaceState.kt:97-111`, `:168-170` |
| Validation mode | `SurfaceHost` defaults to LENIENT: theme validation errors are reported, and the theme is still decoded and applied. `hostTheme` is never validated (amended by MIG-06: an invalid `createSurface` theme is now dropped in every validation mode and the surface is still created, see [`createSurface`](../reference/protocol/messages.md#createsurface-server-client).) | `SurfaceHost.kt:24`, `:262-273`; `SurfaceState.kt:97-99` |
| State resolution for the op chain | `RenderScope.modifier` collects pressed, hovered, focused and dragged from the node's `MutableInteractionSource`, adds the model states, and re-resolves the node. It re-decodes the op chain from the resolved node only when a transient state is active and the theme has state overrides for the component; otherwise it uses the ops it was given | `anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/RenderScope.kt:768-793` |
| State resolution for properties | Typed accessors (`resourceToken`, `boolean`, `number`) call `resolveEffectiveNode(node)` without states, which defaults to the model states. Transient-state `properties` from a theme therefore never reach a parameter that a renderer decodes through them | `RenderScope.kt:159-161`, `:441`, `:454`, `:463` |
| Generated renderers | Decode each parameter through an accessor in a `runCatching` step, then resolve tokens to Compose values in the catalog (for example `containerColor = scope.resourceToken(node, "containerColor")`). Colour parameters resolve through the generated `resolveDsColor`, which reads only the catalog's compiled `@SduiTheme` tokens and hex literals, never `ThemeSpec.colors` (amended (filed by the operator, 2026-10-18): it now reads `ThemeSpec.colors` first, through `resolveThemeColorOrNull`); `ColorRef` ops resolve through `resolveColorSpec`, which reads `ThemeSpec` first | `anysdui-processor/src/main/kotlin/dev/fediim/anysdui/processor/emit/ComponentParameterResolver.kt:169-219`; `emit/MapperEmitter.kt:119-133`; `anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ResourceResolver.kt:17-24`; `RenderScope.kt:1372-1402` |
| Child lists | `RenderChildren` renders a single id, a static id array (in order, unkeyed) or a data-bound template whose rows are keyed by index. No catalog uses a lazy list | `RenderScope.kt:479-535` |
| Components leaving the tree | `updateComponents` upserts by id and never removes one; a node leaves the rendered tree when no parent references it any more. Only `createSurface` and `deleteSurface` clear the map | `anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SurfaceState.kt:93`, `:128-133`, `:149` |
| Animation code | None in `anysdui-runtime`, `anysdui-protocol`, the catalog modules or the processor | — |
| Toolchain | Compose Multiplatform 1.12.0, CMP material3 1.12.0-alpha03, Kotlin 2.4.0. `org.jetbrains.compose.animation:animation` is already on `anysdui-runtime`'s classpath, as an `api` dependency of `compose.foundation` | `gradle/libs.versions.toml:13-20` |
| DTCG import | `duration`, `cubicBezier` and `transition` tokens are reported as unmapped | `anysdui-theme-import/src/main/kotlin/dev/fediim/anysdui/themeimport/DtcgImporter.kt:37-62` |

### 3.2 The A2UI position

The vendored v1.0 schemas (`contract/a2ui/`) say nothing about animation, motion or transitions. [RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) A.3 notes that the v1.0 release candidate's "Decoupled Branding" change defers visual styling to the target framework's native theme. Motion tokens live in the same place as the rest of AnySDUI's theme: the catalog's extension file, delivered through whichever theme carrier is accepted (`createSurface.metadata.extensions.anysdui_theme`, since MIG-06, under RFC-0004's accepted RD-18). This RFC adds no carrier of its own (§9).

## 4. Research

> Compose facts in this section were read from the sources jars of the resolved artifacts in the local Gradle cache: `org.jetbrains.compose.animation:animation` and `animation-core` 1.12.0, `org.jetbrains.compose.foundation:foundation` 1.12.0, `org.jetbrains.compose.ui:ui` 1.12.0, `androidx.compose.ui:ui-android` 1.12.0, and `org.jetbrains.compose.material3:material3` 1.12.0-alpha03, which maps to `androidx.compose.material3:material3` 1.5.0-alpha22. The common sources of the CMP artifacts are byte-identical to the androidx ones for every file cited. Platform facts are from the official documentation listed in §14, retrieved 2026-09-29.

### 4.1 Compose animation APIs at the pinned version

| Need | API | Where | Status |
|---|---|---|---|
| Animate one value to a target | `animateColorAsState`, `animateFloatAsState`, `animateDpAsState` (default spec: a spring) | `animation/SingleValueAnimation.kt:57`; `animation-core/AnimateAsState.kt:69`, `:119` | stable |
| Several values driven by one state | `updateTransition` with `animateFloat`, `animateDp`, `animateColor` | `animation-core/Transition.kt:88`, `:2194`, `:2224`; `animation/Transition.kt:61` | stable |
| Timed spec | `tween(durationMillis, delayMillis, easing)` | `animation-core/AnimationSpec.kt:816` | stable |
| Spring spec | `spring(dampingRatio, stiffness)`; `Spring.StiffnessLow = 200`, `StiffnessMedium = 1500`, `StiffnessHigh = 10 000`, `DampingRatioMediumBouncy = 0.5`, `DampingRatioNoBouncy = 1` | `AnimationSpec.kt:832`; `VectorizedAnimationSpec.kt:791-839` | stable |
| Easing curve | `CubicBezierEasing(a, b, c, d)` | `animation-core/Easing.kt:104` | stable |
| Enter and exit in a column or row | `ColumnScope.AnimatedVisibility` (default `fadeIn() + expandVertically()` / `fadeOut() + shrinkVertically()`) and `RowScope.AnimatedVisibility`, each also with a `MutableTransitionState` | `animation/AnimatedVisibility.kt:204`, `:277`, `:448`, `:522` | stable |
| Enter and exit builders | `fadeIn`/`fadeOut`, `expandVertically`/`shrinkVertically`, `expandHorizontally`/`shrinkHorizontally`, `slideInVertically`/`slideOutVertically`, `slideInHorizontally`/`slideOutHorizontally`, `scaleIn`/`scaleOut`, combined with `+` | `animation/EnterExitTransition.kt:312-851` | stable |
| Placement in a lazy list | `Modifier.animateItem(fadeInSpec, placementSpec, fadeOutSpec)`; its KDoc asks for item keys | `foundation/lazy/LazyItemScope.kt:84-96` | stable |
| Placement in an eager layout | `Modifier.animateBounds(lookaheadScope, …)` inside a `LookaheadScope` | `animation/AnimateBoundsModifier.kt:130`; `ui/layout/LookaheadScope.kt:50` | stable at this version (no opt-in annotation) |
| Size change | `Modifier.animateContentSize(animationSpec)` | `animation/AnimationModifier.kt:69` | stable |
| Repetition | `repeatable`, `infiniteRepeatable`, `rememberInfiniteTransition` exist | `AnimationSpec.kt:937`, `:974`; `InfiniteTransition.kt:45` | stable; this RFC does not expose them |

**`MotionDurationScale`.** A coroutine-context element whose `scaleFactor` multiplies every animation's duration; `0` makes an animation end on the next frame (`ui/MotionDurationScale.kt:23-50`). Every animation above reads it: `animate*AsState` and `Animatable` re-read it each frame, `Transition` when its frame loop starts, and a scale of 0 makes each of them snap (`animation-core/SuspendAnimation.kt:309-339`; `Transition.kt:1171-1184`, `:1362`). Where it comes from, per target:

| Target | Who sets the scale | Source |
|---|---|---|
| Android | Compose, from `Settings.Global.ANIMATOR_DURATION_SCALE`, observed live | `ui-android`, `platform/WindowRecomposer.android.kt:96-133`, `:333-343`, `:423-448` |
| iOS | Compose: `0` when `UIAccessibilityIsReduceMotionEnabled()`, otherwise from the layer speed. Updated when the view moves to a window and when the scene becomes active; no observer of the change notification was found, so a toggle while the app stays in front is picked up at the next activation | `ui` iosMain, `scene/ComposeContainer.ios.kt:100`, `:217`, `:410-418`, `:177-187`, `:275-279` |
| Desktop JVM | nobody; the scale is 1 | no match in `ui-desktop` |
| Web (Wasm, JS) | nobody; the scale is 1. `matchMedia` is used only for the colour scheme | `ui` webMain, `SystemThemeObserver.web.kt:41` |

### 4.2 Material 3 motion tokens

From `material3/tokens/MotionTokens.kt:23-50`, `MotionScheme.kt:43-197`, `tokens/StandardMotionTokens.kt:20-31` and `tokens/ExpressiveMotionTokens.kt:22-33`:

| Kind | Tokens |
|---|---|
| Durations (ms) | `short1`–`short4` = 50, 100, 150, 200; `medium1`–`medium4` = 250, 300, 350, 400; `long1`–`long4` = 450, 500, 550, 600; `extraLong1`–`extraLong4` = 700, 800, 900, 1 000 |
| Easings (cubic-Bézier) | `emphasized` (0.2, 0, 0, 1); `emphasizedAccelerate` (0.3, 0, 0.8, 0.15); `emphasizedDecelerate` (0.05, 0.7, 0.1, 1); `standard` (0.2, 0, 0, 1); `standardAccelerate` (0.3, 0, 1, 1); `standardDecelerate` (0, 0, 0, 1); `legacy` (0.4, 0, 0.2, 1); `legacyAccelerate` (0.4, 0, 1, 1); `legacyDecelerate` (0, 0, 0.2, 1); `linear` (0, 0, 1, 1) |
| Springs, standard scheme (`dampingRatio` / `stiffness`) | `defaultSpatial` 0.9 / 700; `fastSpatial` 0.9 / 1 400; `slowSpatial` 0.9 / 300; `defaultEffects` 1.0 / 1 600; `fastEffects` 1.0 / 3 800; `slowEffects` 1.0 / 800 |
| Springs, expressive scheme | `defaultSpatial` 0.8 / 380; `fastSpatial` 0.6 / 800; `slowSpatial` 0.8 / 200; effects as in the standard scheme |

`MotionScheme` is public and not experimental at this version. `MaterialTheme` defaults to `MotionScheme.standard()`; `MaterialExpressiveTheme` to `expressive()` (`MaterialTheme.kt:91-98`, `:201`, `:259-278`).

### 4.3 Material 3 components that already animate their state

| Component | Animates internally | Takes state colours without animating them |
|---|---|---|
| `Button` | elevation; shape on press (in the `shapes` overload) | container and content colours (`Button.kt:1861`, `:1870`) |
| `Switch` | thumb position and size | track, thumb and border colours (`Switch.kt:145-146`) |
| `Checkbox` | check drawing; checkmark, box and border colours (`Checkbox.kt:481`, `:819-914`) | — |
| `RadioButton` | dot radius; colour (`RadioButton.kt:84`, `:244`) | — |
| `TextField`, `OutlinedTextField` | indicator colour and width; label position and colours; focused container (`TextField.kt:643-788`; `internal/TextFieldImpl.kt:135`, `:2026-2095`) | — |
| `NavigationBarItem` | icon and label colours; indicator alpha and size (`NavigationBar.kt:217-270`) | — |
| Chips | icon enter and exit; shape; elevation | container, label and icon colours (`Chip.kt:3906-4080`) |

These components use the `MotionScheme` springs of §4.2, and all of them snap under a duration scale of 0.

### 4.4 Reduce-motion signals per platform

| Platform | User setting and API | Change notification | Reachable from `anysdui-runtime` without a new dependency |
|---|---|---|---|
| Android | "Remove animations" (accessibility) sets the window, transition and animator duration scales to 0 (AOSP Settings source). `Settings.Global.ANIMATOR_DURATION_SCALE` (API 17); `ValueAnimator.areAnimatorsEnabled()` (API 26, also false under Battery Saver); `ValueAnimator.getDurationScale()` (API 33). No dedicated reduce-motion API exists | `registerDurationScaleChangeListener` (API 33); Compose already observes the setting (§4.1) | yes |
| iOS | `UIAccessibility.isReduceMotionEnabled` (iOS 8); `prefersCrossFadeTransitions` (iOS 14) | `reduceMotionStatusDidChangeNotification` (iOS 8) | yes (Kotlin/Native UIKit interop) |
| macOS | `NSWorkspace.accessibilityDisplayShouldReduceMotion` (10.12) | `accessibilityDisplayOptionsDidChangeNotification` on the workspace notification centre | **no**: there is no Java or AWT API; JNI or JNA would be needed |
| Windows | `SystemParametersInfo(SPI_GETCLIENTAREAANIMATION)` (Vista+); `UISettings.AnimationsEnabled` (Windows 10) | `WM_SETTINGCHANGE`; `AnimationsEnabledChanged` (Windows 10 2004) | **no**: native calls need JNI or JNA |
| Linux | XDG settings portal `org.freedesktop.appearance` `reduced-motion`; GTK `gtk-interface-reduced-motion` (GTK 4.22); GNOME `enable-animations` | portal `SettingChanged` | **no**: D-Bus access needs a dependency |
| Web | `prefers-reduced-motion: reduce` (Media Queries Level 5, §12.1; Baseline since 2022) | `MediaQueryList` `change` event | yes (`window.matchMedia` through Kotlin/Wasm and Kotlin/JS interop) |

**Platform guidance.**
- Apple's Human Interface Guidelines: under Reduce Motion, cut automatic and repetitive animation, tighten springs, and replace movement along an axis with fades.
- Material 3: under the platform's reduced-animation setting, transitions use subtle fades instead of sliding or scaling.

### 4.5 Accessibility criteria (WCAG 2.2, W3C Recommendation)

- **SC 2.3.3 Animation from Interactions (AAA).** Motion animation triggered by interaction can be disabled unless it is essential. The Understanding document defines motion animation as steps that create movement, and excludes colour, blur and opacity changes that do not change perceived size, shape or position. Using the platform's reduce-motion setting is a sufficient technique (C39, SCR40).
- **SC 2.2.2 Pause, Stop, Hide (A).** Moving content that starts automatically and lasts more than five seconds needs a way to pause, stop or hide it.
- **SC 2.3.1 Three Flashes or Below Threshold (A).** Nothing flashes more than three times in any one second.

## 5. Terms

- **Transition**: the animation from one resolved style to another when the set of active states changes.
- **Spatial motion**: anything that moves or resizes content: `offset`, `scale`, `rotate`, size changes, slide and expand presets, and springs that overshoot.
- **Effects motion**: changes of colour and opacity only.
- **Target**: the value a style resolves to for the current states. Targets are exactly what RFC-0002 resolves today; this RFC only decides how the renderer gets there.

## 6. Proposal

### 6.1 MD-1 Motion tokens in `ThemeSpec.motion` — accepted

One new top-level section. Every motion key lives inside it, including the per-component declarations of MD-2 and MD-5:

```jsonc
"motion": {
  "durations": {
    "short2":  {"value": 100},
    "short4":  {"value": 200},
    "medium2": {"value": 300},
    "stateChange": {"ref": "short2"}
  },
  "easings": {
    "standard":             {"cubic": [0.2, 0.0, 0.0, 1.0]},
    "emphasizedDecelerate": {"cubic": [0.05, 0.7, 0.1, 1.0]},
    "linear":               {"cubic": [0.0, 0.0, 1.0, 1.0]}
  },
  "springs": {
    "fastEffects":  {"dampingRatio": 1.0, "stiffness": 3800},
    "fastSpatial":  {"dampingRatio": 0.9, "stiffness": 1400}
  },
  "defaultTransition": {"duration": "short2", "easing": "standard"},
  "components": { /* §6.2, §6.5 */ }
}
```

The example values are Material 3's (§4.2); `stateChange` shows an alias.

- **Token kinds.** `durations` are whole milliseconds. `easings` are cubic-Bézier curves given as `[x1, y1, x2, y2]`, the four control-point coordinates Compose's `CubicBezierEasing` takes. `springs` carry `dampingRatio` and `stiffness`, the two parameters of Compose's `spring()`.
- **Aliasing.** Every entry may instead be `{"ref": "<name>"}` to another token of the same kind, under RFC-0002's existing rule: at most 8 hops, cycles rejected at validation.
- **Entry shape.** A duration entry is `{"value": …}` or `{"ref": …}`, the shape `spacing` and `elevation` entries already use (`DimenToken`, `ElevationToken`). An easing entry is `{"cubic": […]}` or `{"ref": …}`; a spring entry is `{"dampingRatio": …, "stiffness": …}` or `{"ref": …}`.
- **A transition spec** names tokens, never literals: `{"duration": "<duration token>", "easing": "<easing token>"}` for a timed transition, or `{"spring": "<spring token>"}`. Literals live only in the token tables, so a design system's scale stays in one place and validation has one place to bound.
- **`defaultTransition`** applies to every component that has no entry in `motion.components`. When it is absent, such components do not animate.
- **No motion unless a theme asks for it.** A theme without `motion`, and every theme today, animates nothing: state changes snap and children appear at once. MD-4 does change two things for every theme, motion or not; §6.4 lists them.
- **Defaults.** When a theme names a token it does not define, the Material 3 value of the same name applies: the 16 durations, 10 easings and the standard scheme's 6 springs of §4.2. After that comes a kind default (duration 0, `linear`, a critically damped spring), with a `SduiDiagnostics` report, as unknown colour tokens already do. It never throws.
- **Placement.** No motion key goes under `ThemeSpec.components[type]` or inside a style block. Today's runtime rejects unknown keys there, and the rejection is fatal (§3.1): `setTheme` throws and a STRICT `createSurface` drops the theme (the surface stays since RFC-0004 A.3; see the note in §6.7). Today's runtime ignores an unknown top-level section, so an older AnySDUI renderer given a motion-bearing theme simply renders without motion (MD-8).

**Tag:** irreversible once published.

### 6.2 MD-2 Where transitions are declared — accepted

Centrally, in `motion.components`, keyed by the same component type names as `ThemeSpec.components`:

```jsonc
"components": {
  "DsButton": {
    "transition": {"duration": "short2", "easing": "standard"},
    "states": {
      "pressed":  {"spring": "fastEffects"},
      "disabled": {"duration": "short2", "easing": "linear"}
    }
  }
}
```

**Choosing the spec for one state change.** When the set of active states changes, the renderer picks one transition spec for the whole change:

1. Take the states that became active or stopped being active.
2. Of those, take the one latest in RFC-0002's precedence order (§4.3 there: `selected` … `pressed` → `error` → `disabled`), and use its entry in `states`, if there is one.
3. Otherwise use the component's `transition`, then `motion.defaultTransition`.
4. Otherwise the change snaps.

A single rule means one spec per change, even when several states flip in one frame, and it makes the most significant state's motion win. For example, pressing a hovered button uses `states.pressed`, and disabling it uses `states.disabled`.

**Nothing on nodes.** A node cannot carry a transition, for the reasons RFC-0002 §8.3 gives for per-node state styling: payload size, inconsistency across a surface, and agent control over what belongs to the design system.

**Tag:** irreversible once published.

### 6.3 MD-3 What animates in the modifier chain — accepted

The resolved op chain is built in segments: theme `defaults`, the active variant, each active state in precedence order, then the node's own ops (`RenderScope.kt:159-161` and RFC-0002 §5.3), and ordered by the theme's `modifierOrder`. Every op therefore has a **source key**: its segment (for a state segment, the state's name) and its index within that segment; the keys follow the theme's order.

When the active states change, the renderer compares the chain before and after by source key:

| Case | Effect |
|---|---|
| An op with the same key and type in both chains | Its animatable fields interpolate from the old value to the new one |
| An op present only in the new chain (a state's block appears) | It animates **in** from its identity value, when its type has one |
| An op present only in the old chain (a state's block goes away) | It animates **out** to its identity value, keeping its position in the chain, then is dropped |
| An op type with no identity value, or any other difference | It snaps |

Identity values, meaning the value at which the op has no visible effect:

| Op | Animatable fields | Identity | Kind |
|---|---|---|---|
| `background` with a colour | colour (in sRGB with alpha) | the same colour at alpha 0 | effects |
| `border` | `width`, colour | width 0 | effects |
| `alpha` | `alpha` | 1.0 | effects |
| `shadow` | `elevation`, colours | elevation 0 | effects |
| `scale` | `scaleX`, `scaleY` | 1.0 | spatial |
| `rotate` | `degrees` | 0 | spatial |
| `offset` | `x`, `y` | 0 | spatial |
| `padding` | every side | 0 | spatial |
| `graphicsLayer` (amended) | `scaleX`, `scaleY`, `rotationX`, `rotationY`, `rotationZ`, `translationX`, `translationY`, `alpha`, `shadowElevation`, `cameraDistance`, `transformOriginX`, `transformOriginY`, and both shadow colours | scales 1, rotations and translations 0, `alpha` 1, `shadowElevation` 0, the rest kept; a changed `shape`, `clip` or `compositingStrategy`, a token elevation, or one shadow colour set against none snaps | spatial |
| `size`, `sizeIn`, `fillMax*` | numeric fields, only between two matched ops | none: appearing and disappearing snap | spatial |
| `background` with a brush, `clip`, `aspectRatio`, `weight`, `align*`, `wrapContent*`, `zIndex`, `clickable`, `testTag` | — | none | snaps |

RFC-0002's `stateLayer` sugar resolves to a `background` op with an alpha multiplier, so a hover or press state layer fades in and out through the first row.

**Semantics never animate.** `enabled`, `selected`, the error message and every other semantics property take their new value in the frame the state changes, and so does hit-testing: a node that becomes disabled stops accepting input at once, whatever its appearance is still doing.

**Where the before and after chains come from.** Today `RenderScope.modifier` re-decodes the chain only when a transient state is active and the theme overrides states for the component (`RenderScope.kt:789-793`). Model-state changes reach the chain another way: `RenderChildren` resolves each child for its model states before the renderer decodes the child's `modifier` (`RenderScope.kt:486`, `:499`; `ModifierOps.kt:382`). MOT-02 builds both chains through one path, so that model and transient state changes are compared the same way.

**Tag:** reversible. This is renderer behaviour; no schema or API carries it.

### 6.4 MD-4 The state-transition hook for renderers — accepted

The op chain covers modifiers. Many state-driven appearances are component **parameters** instead: RFC-0002 §5.3 lets `defaults`, `variants` and `states` carry `properties`, such as a Material 3 button's `containerColor`. Generated renderers decode those through `RenderScope` accessors outside composition (§3.1). Two facts follow:

- they cannot animate, because the decode step is not composable;
- they see model states only, so a `states.pressed.properties` value never reaches a parameter today (§3.1).

**Proposal: the runtime owns the animation.** `RenderScope` gains composable, animated counterparts of its typed accessors:

```kotlin
@Composable fun animatedColor(node: ComponentNode, prop: String, default: Color): Color
@Composable fun animatedDp(node: ComponentNode, prop: String, default: Dp): Dp
@Composable fun animatedFloat(node: ComponentNode, prop: String, default: Float): Float
```

Each one:

1. resolves the node for **all** active states, model and transient, exactly as `RenderScope.modifier` does;
2. resolves the property's target value. A colour goes through the path `ColorRef` ops already use (`resolveColorSpec`, `RenderScope.kt:1372`: `ThemeSpec` colours, then the catalog's `ResourceResolver`, then a hex literal), so no second resolution path appears in catalog code. `default` applies when nothing resolves;
3. animates towards the target with the spec MD-2 selects, and returns the current value.

- **What triggers an animation.** A parameter animates only when its target changed because the set of active states changed, and the new value comes from a theme style block (`defaults`, the active variant or a state). A change that comes from the node's own value, a data binding or `updateComponents` snaps, and so does the first value a node renders.
- **No overshoot.** On every frame the returned value is clamped to the interval between the value the animation started from and its target. Both ends were valid values for the parameter, so every value in between is valid too, whatever the parameter's domain. This holds for `Float` parameters, which carry no range in the catalog schema.

**The processor** emits calls to these accessors, in the composable body of each generated renderer:

- for parameters of Compose type `Color` and `Dp` that a theme can set;
- for a `Float` parameter only when the catalog lists it as a style parameter, in the KSP option `anysdui.animatedFloats` (`Component.param` entries). A `Float` carries data as often as style: a progress value, or a 3D camera angle that gestures write back (`anysdui-compose-3d/src/commonMain/kotlin/dev/fediim/anysdui/compose/threed/Model3D.kt:116-120`). An unlisted `Float` keeps today's `number` accessor, which resolves model states only (§3.1): it never animates, and a theme's transient-state `properties` never reach it. A parameter that feeds semantics is never listed.

**Hand-written components** opt in by calling the same accessors, under the same rules. **Every other parameter type snaps**:

| Type | Why it snaps |
|---|---|
| Strings, enums, booleans | No meaningful in-between value |
| Icons, images | Needs a cross-fade of content, which is an enter/exit concern, not a value change |
| Typography (`TextStyle`) | Interpolating font size and weight reflows text on every frame; weight only exists in steps |
| Shapes | Shape morphing is out of scope |

**Components that already animate.** Some Material 3 components animate their own state colours: `Checkbox`, `RadioButton`, the text fields and `NavigationBarItem` (§4.3). Animating their colour parameters again would chase a moving target and blur the component's own motion. Others take state colours without animating them: `Button`, `Switch` and the chips. For the first group, the processor passes those parameters through the plain accessors.

- **The proposed mechanism:** a KSP option on the catalog module that lists these component types (`anysdui.animatesInternally`), or single parameters as `Component.param`. It needs no change to `anysdui-annotations`, so it stays reversible. The Material 3 catalog sets it for the §4.3 list.
- **The rejected alternative:** a new `@SduiComponent` parameter. It would be public API in a published module.
- **One resolution path for both groups.** `RenderScope` also gains the non-animated `resolvedColor`, `resolvedDp` and `resolvedFloat`. They perform steps 1 and 2 above without step 3. The processor uses them for the `Color`, `Dp` and listed `Float` parameters it does not animate, so a token such as `primary` resolves to the same colour on a `Checkbox` as on a `Button`.

**Effect on themes without `motion`.** Because the processor emits the animated or resolved accessors for every theme-settable `Color` and `Dp` parameter and every listed `Float`, MOT-02 changes two things for every theme, deliberately:

1. **Colour parameters read `ThemeSpec.colors` first.** Today a generated renderer resolves `containerColor: "primary"` through `resolveDsColor`, which only knows the catalog's compiled tokens (§3.1). After MOT-02 a theme's `colors.primary` overrides it, as `ColorRef` ops already do. This is what RFC-0002's research intended (`docs/plans/theming-styling-research.md:213`: the generated resolver consults the `ThemeSpec` first). (Amended (filed by the operator, 2026-10-18): for colours this shipped ahead of MOT-02, in the emitted `resolveDsColor`; it overrides the decision on open question 5 below, which had this ship inside MOT-02 (ledger `rfc0006-open-questions`, `361.md`). MOT-02 keeps the transient-state `properties` half.)
2. **Transient-state `properties` start to apply.** A theme's `states.pressed.properties` reaches the parameter, snapping when the theme has no `motion`. Today it never does (§3.1). They reach only the animated and resolved accessors, that is `Color`, `Dp` and listed `Float` parameters. Unlisted `Float` parameters, strings, booleans such as `enabled`, actions and every other accessor keep resolving model states only, so a theme cannot change behaviour on hover or press. MOT-02 pins this with a test.

Both are listed in MOT-02's work and in §12.1, and open question 5 asks whether to ship them in MOT-02 or ahead of it.

**Tag:** irreversible once published: public `RenderScope` API in a published module, and processor output in published catalogs (C7).

### 6.5 MD-5 Enter and exit for children — accepted

When an `updateComponents` or `updateDataModel` message changes a parent's child list, children that join the list can play an **enter** transition, and children that leave it an **exit** transition. They are declared per component type, for the child:

```jsonc
"components": {
  "DsCard": {
    "enter": {"presets": ["fade", "expand"], "duration": "medium2", "easing": "emphasizedDecelerate"},
    "exit":  {"presets": ["fade", "shrink"], "duration": "short4",  "easing": "standard"}
  }
}
```

- **Presets** are a closed set, combined with `+` in the order given. At most three combine.

  | Preset | Fields | Enter builder | Exit builder |
  |---|---|---|---|
  | `fade` | — | `fadeIn` | `fadeOut` |
  | `expand` / `shrink` | — | `expandVertically` in a column, `expandHorizontally` in a row | `shrinkVertically` / `shrinkHorizontally` |
  | `slide` | `direction` (`up`, `down`, `start`, `end`); `distance`, a fraction of the child's size | `slideInVertically` / `slideInHorizontally` | `slideOutVertically` / `slideOutHorizontally` |
  | `scale` | `from` (enter) or `to` (exit) | `scaleIn` | `scaleOut` |

  The renderer wraps the child in `ColumnScope.AnimatedVisibility` or `RowScope.AnimatedVisibility`, driven by a `MutableTransitionState` so that the first composition does not animate (§4.1). All of these APIs are stable at the pinned version.
- **Placement.** An entering child that expands, and a leaving child that shrinks, move their siblings smoothly with them, because the siblings' positions follow the animated size. This RFC adds no separate placement animation. `Modifier.animateBounds` (stable at this version, §4.1) could animate sibling moves that do not come from a size change, such as the content shift after a middle insert in a template. MOT-03 may adopt it only with its own measurement, and without new schema.
- **Static child arrays** are compared by component id: an id that appears enters, an id that disappears exits.
- **Templates** render rows keyed by index (`RenderScope.kt:479-535`), because an A2UI template has no item key. Growth therefore enters the new last rows, and shrinking exits the last rows. An insert or delete in the middle changes the content of the rows after it and enters or exits one row at the end. Adding an item-key field to templates would change the A2UI wire format, which C2 forbids (§10).
- **Where the leaving child comes from.** `updateComponents` never removes a component from the surface's map (§3.1): a child leaves when its parent stops referencing it. When it leaves, the runtime takes a snapshot of its resolved node and renders that snapshot until the exit ends, never a live read of the map, so the agent cannot change what a leaving child shows.
- **A leaving child is inert.** From the frame it leaves:
  1. pointer input to it is blocked;
  2. focus is cleared and it cannot take focus, so a text field inside it drops its input connection;
  3. its data-model writes and action dispatches are suppressed, so a template row at a removed index cannot write through a stale path;
  4. its semantics are removed, so assistive technology never announces content that has already gone.
- **Lifecycle.** When the same id is referenced again during its exit, the retained copy is dropped at once and the live child renders, so nothing renders twice or shares an interaction source. `createSurface` and `deleteSurface` drop every retained child.
- **Where presets apply.** Only in a child list that `RenderChildren` lays out in a `ColumnScope` or `RowScope`. Elsewhere, including a single-id child slot whose id changes and a box-like parent, children appear and leave at once.
- **First render.** Nothing enters on the surface's first composition, or on `createSurface`. Only changes after the surface is shown animate.
- **Bounds.** MD-7 caps how many children can enter or exit at once, and how many leaving children a surface keeps.

> Note (2026-10-19): the renderer draws the presets with `MotionRun` and `graphicsLayer`/`layout` modifiers, not with `ColumnScope.AnimatedVisibility` or `RowScope.AnimatedVisibility` as the wrapper bullet above says. The operator chose this (O1) for three reasons. `AnimatedVisibility`'s layout wraps the child for as long as it is shown, so the child's `weight` and `align` parent data no longer reach the Column or Row. It has no per-frame hook for MD-7's one-second wall-clock ceiling: its pixel visibility thresholds on springs, and a duration scale above 1, run past it, which is why MOT-02 rejected `animate*AsState`. And it cannot share `MotionRun`, its clock lease or the pool of 32 children that enter or leave at once. The presets, their fields and the schema are unchanged (MD-5 stays accepted); the table in §4.1 still lists the `AnimatedVisibility` entry points as stable, which is why they were the first candidate. An entering child's presets run on the effects clock, so a spring never overshoots; `slide` `start` and `end` follow the layout direction, and `expand` and `shrink` reveal the child from its top or start edge (both presets mean the size preset in an enter and in an exit).

**Tag:** irreversible once published (the preset names and fields are part of the schema).

### 6.6 MD-6 Reduce motion — accepted

**The user's setting wins wherever the platform exposes it.** A surface animates with reduced motion when the platform's reduce-motion signal is on (§4.4), or when the host asks for reduced motion. No host, theme or agent can turn motion back on when the user's setting is on (WCAG 2.2 SC 2.3.3, §4.5). On Desktop JVM, which has no reader (below), this holds only when the host passes `MotionPolicy.REDUCED`.

Under reduced motion:

| Motion | Behaviour |
|---|---|
| Spatial (the MD-3 table's spatial rows; the `slide`, `expand`, `shrink` and `scale` presets) | Snaps |
| Effects (colour, alpha, border, shadow) | Kept with their timed spec; a spring becomes critically damped (`dampingRatio` 1.0), so nothing bounces |
| Enter and exit | Replaced by `fade` alone, with the same duration |

This follows the platform guidance (§4.4): Material 3 and Apple both replace movement with fades. It also follows WCAG 2.3.3, whose motion animation excludes colour and opacity changes (§4.5).

**Where the platform zeroes the duration scale, everything snaps anyway.** That is Android with "Remove animations", and iOS with Reduce Motion (§4.1). There the effects row has no effect: Compose's own components and AnySDUI's transitions both snap. The fade rule matters on web, and wherever the host asks for reduced motion. Open question 2 (§12.2) asks whether to snap everything everywhere instead.

**Host API.** `SurfaceHost` gains `motionPolicy: MotionPolicy = MotionPolicy.SYSTEM`, with a second value, `REDUCED`. There is deliberately no value that forces full motion. It is set only by the host; no agent-callable function exposes it, unlike `setThemeMode`.

**Platform sources.** `anysdui-runtime` gets an `expect`/`actual` reader that follows changes while the surface is shown, and adds no dependency:

| Target | Reader |
|---|---|
| Android | the animator duration scale, as Compose already reads it: 0 means reduced |
| iOS | `UIAccessibility.isReduceMotionEnabled`, plus its change notification. Compose itself only re-reads the setting on scene activation (§4.1), so this reader makes AnySDUI's rule follow a mid-session change |
| Web | `window.matchMedia("(prefers-reduced-motion: reduce)")` and its `change` event, called through the `@JsFun` interop the runtime already uses (`anysdui-runtime/src/wasmJsMain/kotlin/dev/fediim/anysdui/runtime/getCurrentIsoTimestamp.kt`), not `kotlinx.browser`, which would be a new dependency on wasmJs |
| Desktop JVM | none. macOS, Windows and Linux expose the setting only through native APIs, and reading them from the JVM needs JNI or JNA, a new runtime dependency (`autonomy: gated`). Desktop hosts pass `MotionPolicy.REDUCED` from their own reading of the setting, and `docs/guides/catalog/theming.md` documents the gap |

**Platform animation scales still apply.** Where the platform scales or disables animations itself (§4.4), that applies on top of this rule, and can only shorten motion further.

**Tag:** reversible for the behaviour. `MotionPolicy` is public API, so its name and values are irreversible once published.

**Implementation note (2026-10-20).** `Dp` and `Float` component parameters snap under reduced motion and only `Color` parameters keep their transition, because a parameter cannot be shown to be non-spatial and the effects row above lists only colour, alpha, border and shadow. An `enter` or `exit` with an empty preset list stays empty under reduced motion, so no fade is added that the theme never declared. A chain or child run already playing when the setting changes finishes as started, but a `Dp` or `Float` parameter run snaps to its target at the flip, because its holder is dropped; the next change reads the new value.

### 6.7 MD-7 Bounds under C6 — accepted

`motion` is untrusted input like the rest of `ThemeSpec`. Every bound below is enforced twice:

- **Validation rejects.** The theme validator reports every out-of-range value, as it does for the existing bounds.
- **Decoding and resolution clamp or fall back, in every validation mode and for the host theme.** This is defence in depth. The drop rule below keeps an invalid agent `motion` from applying, but `hostTheme` is never validated (§3.1), and one missed validation path is enough. Out-of-range values would otherwise reach Compose preconditions that throw: a non-positive `stiffness`, a negative `dampingRatio`, or an easing `x` outside 0 – 1. So a value outside its bound is clamped to the bound, or replaced by the kind default when it cannot be clamped (a wrong type, an unknown preset), with a `SduiDiagnostics` report, as §6.1 does for unknown tokens. Integers are range-checked before they are narrowed. Nothing in `motion` throws.

> Note (2026-10-19): since RFC-0004 A.3 a theme that fails its checks is dropped and the surface is kept in every mode, so a STRICT `createSurface` never dropped the surface for a theme error. MOT-01 changes only that an error under `/motion` drops `motion` alone and not the theme.

**An invalid `motion` drops only itself.** A validation error under `/motion` is reported, and the rest of the theme applies with no motion, in every mode and on `setTheme`. Today any theme error makes `setTheme` throw and a STRICT `createSurface` drop the surface (§3.1). Motion is cosmetic, and no motion is the state every theme has today. This also keeps a 1.1.0 runtime usable when a later version adds a field inside `motion` (MD-8). Open question 6 asks the operator to confirm this scope.

| Bound | Value | Why |
|---|---|---|
| Duration token | integer, 0 – 1 000 ms | the longest Material 3 duration, `extraLong4` (§4.2). With no repetition (below), nothing a theme starts moves for more than a second, far inside WCAG 2.2.2's five-second threshold (§4.5) |
| Transitions into or out of `disabled`, `error` or `focused` | effective duration clamped to 200 ms at runtime; a spring is replaced by a 200 ms tween with the `standard` easing | a disabled control must look disabled, an invalid field invalid, and a focus indicator visible (WCAG 2.2 SC 2.4.7) almost at once. RFC-0002 §4.3 sets the state vocabulary, and its §6 leaves this unenforced; this is the first runtime enforcement. Semantics change immediately regardless (MD-3) |
| Spring `dampingRatio` | 0.5 – 1.0 | overshoot of at most 16.3 % (at 0.5); every Material 3 spring is inside the range, the lowest being expressive `fastSpatial` at 0.6 (§4.2) |
| Spring `stiffness` | 200 – 10 000 | `Spring.StiffnessLow` to `Spring.StiffnessHigh` (§4.1); every Material 3 spring is inside the range. With the damping bound, every allowed spring settles to within 1 % of its target in about 620 ms or less (table below) |
| Spring running time | a spring still moving 1 000 ms after it started snaps to its target | Compose runs a spring until an absolute visibility threshold, which for a large change at the softest allowed spring takes longer than a second; this keeps the 1 s ceiling true for springs |
| Easing control points | `x1`, `x2` in 0 – 1; `y1`, `y2` in −0.5 – 1.5 | `x` outside 0 – 1 is not a function of time; the `y` range bounds overshoot. Every Material 3 easing has `y` in 0 – 1 |
| Tokens per kind (`durations`, `easings`, `springs`) | at most 64 | Material 3 has 16 durations, 10 easings and 6 springs per scheme |
| `motion.components` entries | at most 64 | matches `ThemeSpec.components` |
| Presets per `enter` or `exit` | at most 3 | three presets is every useful combination |
| `slide` distance | fraction 0 – 1 of the child's size | with the overshoot rule below, a child never travels further than its own size |
| `scale` initial or final value | 0.5 – 1.0 | with the overshoot rule below, a child never grows beyond its own size |
| Every animated modifier value, on every frame | clamped to its field's domain: sizes, padding, border width and elevation at least 0; alpha and colour channels in 0 – 1; fill fractions in 0 – 1 (validation enforces only at least 0, so the clamp adds the upper bound); enter and exit scale between `from` (or `to`) and 1.0; slide offset between 0 and the distance | an easing with `y` up to 1.5 overshoots by about 30 %, and a spring at `dampingRatio` 0.5 by 16.3 %. Without the clamp, `padding` animating out to 0 goes negative, and Compose throws in layout, which takes down the host app |
| Overshoot in effects and enter or exit | none: for effects rows (MD-3) and for enter and exit, the easing's output is clamped to 0 – 1 and springs run critically damped (`dampingRatio` 1.0) | overshoot there adds nothing, and a colour spring's overshoot is a second change in luminance |
| Overshoot in component parameters (MD-4) | none: each value is clamped between its start and its target on every frame | a `Float` parameter has no declared domain to clamp to; between two valid values, every value is valid |
| Children entering or exiting at once, per surface | at most 32; further ones snap | bounds animation work per frame |
| Leaving children kept for their exit, per surface | at most 32; further ones are removed at once | bounds what a surface renders beyond its referenced tree |
| Running state-transition animations (MD-3, MD-4), per surface | at most 256; changes beyond that snap | one `updateDataModel` can flip a model state on every node, and repeat at the rate limit |
| Names and closed sets | motion token names and `motion.components` keys follow the existing token-name rule (at most 64 characters); `states` keys are RFC-0002's state names; `direction` is an enum; presets are unique within one `enter` or `exit` | the same rules as the rest of `ThemeSpec` |
| Aliases at runtime | the resolver's existing hop limit (`ThemeSpec.kt:252`, `MAX_ALIAS_HOPS`) applies to the three motion kinds | a merged host and agent theme is not re-validated, so a cycle across the two is caught here |
| Repetition, delay, keyframes | not in the schema | nothing a theme starts can loop, wait or follow a path |

Settling times for the spring bounds (a unit step, time until the value stays within 1 % of the target; computed by numerical integration for this RFC):

| `dampingRatio` \ `stiffness` | 200 | 400 | 1 500 | 10 000 |
|---|---|---|---|---|
| 0.5 | 620 ms | 439 ms | 226 ms | 88 ms |
| 0.75 | 466 ms | 329 ms | 170 ms | 66 ms |
| 1.0 | 470 ms | 332 ms | 172 ms | 67 ms |

**Tag:** reversible in one direction only. Loosening a published limit is reversible. Tightening one is a breaking change for agents: the runtime does not branch on `ThemeSpec.schemaVersion` (MD-8), so a theme already in flight is rejected whatever version it declares. What a version bump does is tell agents, through the extension file's `schemaVersion`, that the schema changed. On the renderer, an out-of-range value is clamped and an invalid `motion` drops only itself, so the effect of tightening is lost motion, never a lost theme. These are RFC-level limits under C6's principle; `CONSTRAINTS.md` is not amended (ledger `rfc0006-motion-bounds-rfc-level`).

### 6.8 MD-8 Versions, profile marker and compatibility — accepted

| Field | Before | From this RFC |
|---|---|---|
| `ThemeSpec.schemaVersion` (in a theme) | `"1.0.0"` | `"1.1.0"` for a theme that uses `motion`; a theme without it may keep `"1.0.0"` |
| The extension file's top-level `schemaVersion` | `"1.0.0"` | `"1.1.0"`, because its `$defs.ThemeSpec` gains `motion` |
| `x-profile` | `"anysdui-ext-2"` | unchanged |

- **The runtime still does not branch on `ThemeSpec.schemaVersion`.** Motion is present or absent; the version documents which schema the theme was written against.
- **Why the profile marker stays.** The change is purely additive, inside one `$defs` entry. An agent learns that a catalog supports motion from that catalog's extension file: `$defs.ThemeSpec.properties.motion` is present. A new marker would make every agent that checks for `anysdui-ext-2` treat unchanged vocabulary as unknown (§10).
- **An agent sends `motion` only to catalogs whose extension file declares it.** The published schema has `additionalProperties: false`, so a theme with `motion` fails validation against an older catalog's file.
- **An older AnySDUI renderer degrades gracefully.** If it receives a theme with `motion` anyway, its runtime ignores the unknown top-level section and renders without motion (§3.1). This holds only because MD-1 keeps every motion key inside `motion`.
- **Runtimes keep ignoring unknown top-level sections.** A 1.1.0 runtime, like today's, ignores a top-level `ThemeSpec` key it does not know, so a later additive section degrades on it the same way. This is a deliberate divergence between the runtime and the published schema: the schema's `additionalProperties: false` binds agents, while the runtime stays lenient so that renderers built earlier keep working. Unknown keys inside a known section keep their current treatment, except under `motion`, where an unknown key makes `motion` drop itself (MD-7). MOT-01 pins both with tests. Open question 6 covers this.
- **`setTheme` carries `motion`** like every other section. No new function or message is needed.
- **Merging under `themePolicy`.** On `createSurface`, and on `setTheme` once the `setTheme` `themePolicy` defect is fixed (§3.1). (amended by THM-15: the defect is fixed; `setTheme` and `setThemeMode` follow `themePolicy`, see [Renderer themePolicy for agent theme calls](../reference/protocol/themes-and-states.md#renderer-themepolicy-for-agent-theme-calls).) With `merge`, the default, `motion` merges like the other token kinds: agent entries override host entries per token name, and `defaultTransition` is replaced when the agent sets it. In `motion.components`, the agent's `transition`, `enter` and `exit` replace the host's for that component, and `states` entries merge per state name. `hostOnly` ignores an agent's `motion`; `agentWins` takes it whole. MD-6's rule is not part of any theme, so no policy lets an agent override the user's reduce-motion setting.

**Tag:** irreversible once published.

## 7. Security

`motion` arrives with the theme, from the agent (`createSurface` or `setTheme`) or from the host. It is untrusted input under C6. It can change how the UI looks over time, never what the UI does.

| Threat | Where | Mitigation |
|---|---|---|
| **A state change hidden by a slow transition.** For example, a disabled button that still looks enabled for seconds, or an error that fades in too slowly to notice | MD-2, MD-3, MD-4 | Semantics and hit-testing change in the frame the state changes (MD-3). Transitions into or out of `disabled`, `error` and `focused` are clamped to 200 ms at runtime, and springs there are replaced (MD-7). No tween exceeds 1 s, and a spring still moving at 1 s snaps |
| **A crash from an animated value leaving its range.** Overshoot drives `padding` or a size below 0, alpha outside 0 – 1, or a component `Float` past a Compose precondition, and Compose throws in layout | MD-3, MD-4, MD-5, MD-7 | Every animated modifier value is clamped to its field's domain on every frame; effects, enter or exit and component parameters do not overshoot (MD-7). MOT-02 tests a spring at `dampingRatio` 0.5 and an easing with `y1` = `y2` = 1.5 against `padding` and `size` animating to 0, and against a component `Float` |
| **Animating values that are not styling.** A pressed state animating a gesture-driven or data-bound value, or a value that feeds semantics | MD-4 | Only a change of active states whose value comes from a theme style block animates; data, `updateComponents` and node values snap. `Float` parameters animate only when the catalog lists them, never one that feeds semantics, and an unlisted `Float` never sees transient states |
| **A crash from an invalid value in the host theme, or on a path that skips validation.** A non-positive stiffness, a negative damping ratio or an easing `x` outside 0 – 1 reaches a Compose precondition | MD-7 | Decoding and resolution clamp or fall back in every mode and for the host theme; nothing in `motion` throws |
| **A malformed `motion` denies styling or the surface.** Today a theme error makes `setTheme` throw and a STRICT `createSurface` drop the surface (amended by MIG-06: an invalid `createSurface` theme is now dropped in every validation mode and the surface is still created, see [`createSurface`](../reference/protocol/messages.md#createsurface-server-client).) | MD-7, MD-8 | A validation error under `/motion` drops only `motion`; the rest of the theme applies |
| **Flashing content** (WCAG 2.3.1), or motion that triggers vestibular disorders | MD-3, MD-5 | No repetition, delay or keyframes exist in the schema. Easing overshoot and spring overshoot are bounded, and effects do not overshoot, so a colour change cannot add a second luminance swing. Reduce motion removes all spatial motion, and nothing can re-enable it against the user's setting (MD-6). Agent-driven state toggling at the rate limit can flash with or without motion; motion adds no repetition to it |
| **CPU, battery or frame-time exhaustion** | MD-3, MD-4, MD-5, MD-7 | At most 32 children enter or exit at once, at most 32 leaving children are kept, and at most 256 state-transition animations run per surface; the rest snap or are removed. Durations are capped, and nothing loops. The existing theme bounds still apply (§3.1). MOT-02 measures the worst case: every node flipping a state at the 10/s rate limit |
| **Leaving content that is still interactive or still changing** (a "ghost" button that takes a tap after the agent removed it, a field that keeps taking keystrokes, or hidden content the agent rewrites) | MD-5 | A leaving child is a frozen snapshot. Its pointer input is blocked, focus and input connection are cleared, writes and actions are suppressed, and semantics are removed at once. A re-referenced id drops the retained copy, and `createSurface` and `deleteSurface` drop all of them. MOT-03's DoD tests each |
| **Spoofing** (an agent restyling a host's UI, or sliding content over trusted chrome) | MD-8 | `themePolicy` governs `motion` as it governs every other section, which holds for `setTheme` only once the `setTheme` `themePolicy` defect is fixed; MOT-01 depends on it. (amended by THM-15: the defect is fixed, so this holds for `setTheme` too.) Motion adds no reach of its own: `offset`, `scale`, `rotate` and `zIndex` ops are already unbounded without motion, and an animation passes through values near the two states it runs between, overshooting a spatial op by at most about 30 %, which the unbounded static ops already exceed. Hit-testing follows animated layout and graphics-layer transforms, so what the user sees and where a tap lands stay aligned |
| **Validation bypass through nesting** | MD-1 | Every motion key sits inside `motion`, whose schema is `additionalProperties: false` at every level. Today's runtime ignores the whole section rather than half-applying it |
| **Resource exhaustion through aliases** | MD-1 | RFC-0002's alias rule applies: at most 8 hops, cycles rejected |

Nothing in `motion` names a URL, a file, a font or code, so it adds no fetch, load or execution path. The Playground's editor (MOT-05) writes the same validated JSON and adds no path of its own.

## 8. Constraint amendments

None requested.

- **C2.** Styling types already live in the per-catalog extension profile. `motion` is one more `ThemeSpec` section there, and no A2UI message or field changes.
- **C6.** The principle already covers every agent-supplied input. The MD-7 limits are RFC-level limits under it, as RFC-0004 B.8's A2A limits are; `CONSTRAINTS.md` is not amended (ledger `rfc0006-motion-bounds-rfc-level`).
- **C5.** The processor emits the new `$defs` deterministically, like the existing ones.
- No change to C1, C3, C4 or C7. MD-4 adds public API to `anysdui-runtime`, a module C7 already publishes.

## 9. A2UI v1.0 conformance

RFC-0002 §14.5's checklist, applied to this RFC. Read it with RFC-0004's substitutions (RFC-0002 §14 carries them).

1. **No new message type, and no new field on any message.** Motion rides the theme, in whichever carrier is accepted. `setTheme` already exists.
2. **No top-level key added to a catalog file, and no `$defs` entry beyond the standard ones.** `motion` is a property inside the extension file's existing `$defs.ThemeSpec`, not a catalog key.
3. **Every new type is defined in the sibling extension file.** The motion schema is emitted into `anysdui_types.<catalog-slug>.json`.
4. **Theme changes stay inside the catalog-declared schema.** `motion` is declared in that schema, with `additionalProperties: false` at every level.
5. **Agent-driven renderer behaviour goes through `functions`.** No new function is needed: `setTheme` carries `motion`.
6. **Each implementing PR adds its conformance case** and updates `docs/reference/a2ui-conformance.md`. Deliberate divergences go to `contract/DEVIATIONS.md`. This RFC adds none.

**The release candidate's "Decoupled Branding".** The RC defers visual styling to the target framework's native theme (RFC-0004 A.3). AnySDUI's native theme is `ThemeSpec`, and motion is part of the framework's own theme: Compose applies it through its own animation APIs. RFC-0004 A.3 records why AnySDUI's theme still travels in a surface-scope extension. Motion adds nothing to that question, and follows its answer.

## 10. Alternatives considered

### 10.1 Motion keys inside `ThemeSpec.components[type]` and the style blocks — rejected
A `transition` next to `defaults`, `variants` and `states`, and inside each state block, reads more naturally. But today's runtime rejects unknown keys there, and the rejection is fatal (§3.1): `setTheme` throws, and a STRICT `createSurface` drops the surface. On an older AnySDUI renderer, every `setTheme` call and every STRICT `createSurface` carrying a motion-bearing theme would fail. The top-level `motion` section costs one extra level of nesting and a repeated component name, and it degrades to "no motion" instead (MD-8).

### 10.2 Per-component animation properties in catalogs — rejected
Animation parameters as ordinary component properties (`animationDurationMs` on each component) would multiply every catalog's prompt size, let agents produce inconsistent motion across one surface, and give agents control over what belongs to the design system, which RFC-0002 §8.3 already rejects for states.

### 10.3 Platform defaults only, no tokens — rejected
Using each component's built-in Compose motion and adding nothing would leave the op chain and theme-driven parameters snapping (§2), and design systems could not express brand motion.

### 10.4 Keyframes or path animations from agents — rejected
Unbounded work per frame from untrusted input, a flashing risk, and an agent-controlled attention channel. A closed set of presets over bounded tokens covers the interaction feedback and list changes this RFC targets.

### 10.5 An `animate` op in `ModifierOps` — rejected
A node-level op would put motion on nodes (the §10.2 problem), and it could not describe the transition between two states, because a node does not know which states the theme styles.

### 10.6 A CSS-style `transition` shorthand — rejected
The operator ruled out CSS in any form on 2026-09-16 (RFC-0002 §2), and a string micro-grammar would need re-parsing at render time, which RFC-0002 §8.8 rejects for styling.

### 10.7 Processor-emitted `animate*AsState` wrapping instead of runtime accessors (MD-4) — rejected
Having the processor emit an `animateColorAsState` call around each parameter would copy the transition-selection logic of MD-2 into every generated renderer, leave hand-written components without motion, and freeze that logic into every published catalog. Runtime accessors keep it in one place.

### 10.8 Animate only the op chain (MD-4) — rejected
Theme-driven parameters, such as a Material 3 button's `containerColor`, would snap while the modifier chain around them animates, which reads as a defect.

### 10.9 A new profile marker `anysdui-ext-3` (MD-8) — rejected
RFC-0002 moved from `anysdui-ext-1` to `anysdui-ext-2` for a broad change of vocabulary. This change is one optional section inside one `$defs` entry, and it is detected by that section's presence. A new marker would make agents that recognise `anysdui-ext-2` treat an unchanged vocabulary as unknown.

### 10.10 An item key for templates (MD-5) — rejected
Keying template rows by an item key would let a middle insert animate as an insert. But an A2UI template carries only `componentId` and `path`, and adding a field changes the wire format, which C2 forbids. The limitation is documented instead (MD-5).

### 10.11 Lazy-list placement animation (MD-5) — rejected for now
Compose's lazy lists animate item placement, but no AnySDUI catalog uses a lazy list (§3.1). Placement follows from `expand` and `shrink` in the eager layouts that exist. A future lazy-list component can use the lazy APIs with the same presets.

### 10.12 A host setting that forces full motion (MD-6) — rejected
A host kiosk or demo mode that ignores the user's reduce-motion setting fails WCAG 2.2 SC 2.3.3 (§4.5). Hosts can only reduce motion further.

### 10.13 Enforce the bounds only at validation (MD-7) — rejected
That is how the existing theme bounds work. But the host theme is never validated (§3.1), and one missed validation path would let an out-of-range spring or easing reach a Compose precondition and crash the host app. Motion is enforced again where it is decoded.

### 10.14 An invalid `motion` rejects the whole theme (MD-7) — rejected (open question 6)
It matches how every other section behaves today. But motion is cosmetic, and the whole-theme rejection would turn one bad duration, or a field added in a later version, into a surface with no styling or no surface at all.

## 11. Rollout

Filed as issues from this table. Each issue states its effect on both entry points, `App()` (Android, Desktop, iOS) and `PlaygroundApp()` (Web), as RFC-0002 §9 requires.

| Seq | Work | Depends on | Gate |
|---|---|---|---|
| MOT-01 | `ThemeSpec.motion` model, decoding, merging and validation with the MD-7 bounds; decode-time clamping and fallback in every mode and for the host theme; an invalid `motion` dropping only itself, including on `setTheme`; the processor's `$defs.ThemeSpec.motion`; version fields (MD-8); tests that a pre-1.1.0 runtime path ignores `motion` and that unknown top-level keys stay ignored; the same validation and the same drop-only-`motion` scope on the server's theme path, which today rejects a whole theme on its first error (`PlaygroundScenarioHandler.kt:502-508`, `:618-624`) | acceptance | contract |
| MOT-02 | Op-chain transitions (MD-3); animated and resolved accessors (MD-4), with processor emission and the two rendering changes §6.4 lists for themes without `motion`; the per-frame value clamp, the no-overshoot rule for effects, the 1 s spring cut-off, the 256-animation cap and the 200 ms clamp (MD-7). DoD includes a 200-component surface measured before and after, and the worst case of every node flipping a state at 10/s, with frame time and allocation; and the overshoot test of §7; tests that a non-state change snaps, that component parameters never overshoot, and that transient-state `properties` reach only `Color`, `Dp` and listed `Float` parameters, never an unlisted `Float`. No performance number is promised here. It uses `compose.animation` through `compose.foundation`, where it already is (§3.1); declaring it explicitly would be a new runtime dependency (`autonomy: gated`) | MOT-01 | public API |
| MOT-03 | Enter and exit for child lists (MD-5), with the concurrency and retention caps, the 200 ms clamp, and the leaving-child rules: snapshot, blocked input, cleared focus, suppressed writes and actions, removed semantics, re-reference and lifecycle drops, each with a test | MOT-01 | — |
| MOT-04 | Platform reduce-motion readers and `MotionPolicy` (MD-6) | MOT-01 | public API |
| MOT-05 | Playground: a motion token editor, per-component transitions, and a reduce-motion preview toggle | MOT-02, MOT-03, MOT-04 | — |
| MOT-06 | Docs: `docs/reference/protocol/index.md`, `docs/guides/catalog/theming.md`, catalog `instructions` guidance on motion | MOT-01 to MOT-04 | — |
| MOT-07 | DTCG importer: map `duration`, `cubicBezier` and `transition` tokens into `motion` (RFC-0002 §8.5) | MOT-01 | — |

## 12. Risks and open questions

### 12.1 Risks

| Risk | Mitigation |
|---|---|
| Animated accessors cost frame time or allocation on long surfaces | MOT-02's DoD measures a 200-component surface before and after; the accessors allocate animation state only for nodes whose component has a transition |
| Double animation in components that animate internally (§4.3) | MD-4 passes their parameters through the non-animated resolved accessors, which share the animated ones' resolution path |
| Existing themes render differently once MOT-02 lands, with or without `motion`: `ThemeSpec.colors` starts to override catalog colour tokens on generated parameters (amended (filed by the operator, 2026-10-18): this half already shipped), and transient-state `properties` start to apply (§6.4) | Both are what RFC-0002 intended. MOT-02's PR lists them in its description and adds a test for each; open question 5 asks whether they ship ahead of motion |
| The runtime and the published schema diverge on unknown top-level `ThemeSpec` keys (MD-8) | Deliberate and documented; MOT-01 pins it with a test |
| Themes built against the old schema by hand fail once they add `motion` to an old catalog | MD-8: agents check the catalog's extension file; older AnySDUI runtimes ignore the section |
| The motion schema grows faster than its validation (the STRICT op-contents failure mode) | Every new field ships with its validation branch and a rejection test in the same PR, as RFC-0002 §10 requires |
| Desktop has no reduce-motion signal (§4.4) | `MotionPolicy.REDUCED` for hosts, and the gap documented |
| On iOS, Compose re-reads Reduce Motion only on scene activation (§4.1), so Compose's own components may keep animating until then | AnySDUI's reader follows the notification for its own transitions; the Compose behaviour is upstream's and is recorded as a known gap |

### 12.2 Open questions for the operator

All six were answered with this RFC's proposal (operator, 2026-09-29 comment); §13 records the answers.

1. **Defaults.** Should the Material 3 catalogs ship a default `motion` section, so surfaces animate without any theme work? This RFC proposes no: motion stays opt-in per theme, so nothing animates that does not animate today. The MD-4 changes of §6.4 apply either way.
2. **Reduced-motion effects** (MD-6). This RFC proposes that colour and opacity keep their transitions under reduced motion, following Material 3, Apple and WCAG 2.3.3. Android and iOS snap everything anyway, because their duration scale is 0. Should AnySDUI snap everything on every platform instead, for one consistent behaviour?
3. **Parameter marking** (MD-4). Should the internal-animation list and the animated `Float` list be the proposed KSP options (reversible), or `@SduiComponent` and parameter annotations (public API)?
4. **Expressive springs.** Should the fallback for undefined spring names be Material 3's standard scheme (proposed), or should a theme be able to select the expressive scheme by name?
5. **Rendering changes from MD-4** (§6.4). (Amended (filed by the operator, 2026-10-18): the operator brought the theme colours forward for colours only, overriding the decision recorded in §13 row Q5.) Should the two changes for themes without `motion`, theme colours on generated parameters and transient-state `properties`, ship inside MOT-02 (proposed), or as a separate issue ahead of it, so that they can be reviewed and released on their own?
6. **Failure scope and leniency** (MD-7, MD-8). This RFC proposes that an invalid `motion` drops only `motion`, in every mode and on `setTheme`, and that runtimes keep ignoring unknown top-level sections. The alternative is to treat `motion` like the rest of the theme: `setTheme` throws, and a STRICT `createSurface` drops the surface. Which scope applies?

## 13. Decision record

Accepted by the operator on 2026-09-29: "md1-md8 - approve all", and "agree with other questions" for §12.2.

| Item | Decision | Tag | Ledger |
|---|---|---|---|
| MD-1 | Motion tokens in a top-level `ThemeSpec.motion` (§6.1) | irreversible once published | — |
| MD-2 | Transitions per component and per state in `motion.components` (§6.2) | irreversible once published | — |
| MD-3 | Modifier-chain transitions matched by source key (§6.3) | reversible | `rfc0006-md3-op-chain-matching` |
| MD-4 | Animated and resolved `RenderScope` accessors, emitted by the processor, with the §6.4 rendering changes | irreversible once published | — |
| MD-5 | Enter and exit presets for Column and Row child lists; inert leaving children (§6.5) | irreversible once published | — |
| MD-6 | Reduce motion: the platform setting wins; `MotionPolicy` `SYSTEM` and `REDUCED` (§6.6) | behaviour reversible; `MotionPolicy` irreversible once published | `rfc0006-md6-reduce-motion-behaviour` |
| MD-7 | C6 bounds, enforced at validation and at decode; an invalid `motion` drops only itself (§6.7) | reversible when loosened | `rfc0006-md7-bounds-and-failure-scope` |
| MD-8 | `ThemeSpec.schemaVersion` 1.1.0, `x-profile` unchanged, unknown top-level sections stay ignored (§6.8) | irreversible once published | — |
| Q1 | No default `motion` in the Material 3 catalogs | reversible | `rfc0006-open-questions` |
| Q2 | Colour and opacity keep their transitions under reduced motion | reversible | `rfc0006-open-questions` |
| Q3 | Parameter marking through the KSP options `anysdui.animatesInternally` and `anysdui.animatedFloats` | reversible | `rfc0006-open-questions` |
| Q4 | Undefined spring names fall back to Material 3's standard scheme | reversible | `rfc0006-open-questions` |
| Q5 | The §6.4 rendering changes ship inside MOT-02 | reversible | `rfc0006-open-questions` |
| Q6 | An invalid `motion` drops only itself. The other half of Q6, runtimes keep ignoring unknown top-level sections, is part of MD-8 and irreversible | failure scope reversible; leniency irreversible (MD-8) | `rfc0006-open-questions` (failure scope only) |

## 14. Evidence

- **Repository:** `main` at `a6ee0d2`; paths and line numbers as cited in §3.
- **Compose sources** (sources jars in the local Gradle cache, read 2026-09-29):
  - `org.jetbrains.compose.animation:animation:1.12.0` and `animation-core:1.12.0`;
  - `org.jetbrains.compose.foundation:foundation:1.12.0`;
  - `org.jetbrains.compose.ui:ui:1.12.0` (common, iOS and web source sets);
  - `androidx.compose.ui:ui-android:1.12.0`;
  - `org.jetbrains.compose.material3:material3:1.12.0-alpha03`, which maps to `androidx.compose.material3:material3:1.5.0-alpha22`.
- **Android:**
  - [`Settings.Global`](https://developer.android.com/reference/android/provider/Settings.Global);
  - [`ValueAnimator`](https://developer.android.com/reference/android/animation/ValueAnimator);
  - [`AccessibilityManager`](https://developer.android.com/reference/android/view/accessibility/AccessibilityManager);
  - AOSP [`DisableAnimationsPreferenceController`](https://cs.android.com/android/platform/superproject/main/+/main:packages/apps/Settings/src/com/android/settings/accessibility/DisableAnimationsPreferenceController.java), for what "Remove animations" writes.
- **Apple:**
  - [`isReduceMotionEnabled`](https://developer.apple.com/documentation/uikit/uiaccessibility/isreducemotionenabled);
  - [`reduceMotionStatusDidChangeNotification`](https://developer.apple.com/documentation/uikit/uiaccessibility/reducemotionstatusdidchangenotification);
  - [`prefersCrossFadeTransitions`](https://developer.apple.com/documentation/uikit/uiaccessibility/preferscrossfadetransitions);
  - [`accessibilityDisplayShouldReduceMotion`](https://developer.apple.com/documentation/appkit/nsworkspace/accessibilitydisplayshouldreducemotion);
  - [Human Interface Guidelines: Accessibility](https://developer.apple.com/design/human-interface-guidelines/accessibility).
- **Windows:**
  - [`SystemParametersInfo`](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-systemparametersinfow);
  - [`UISettings.AnimationsEnabled`](https://learn.microsoft.com/en-us/uwp/api/windows.ui.viewmanagement.uisettings.animationsenabled).
- **Linux:**
  - [GTK `gtk-interface-reduced-motion`](https://docs.gtk.org/gtk4/property.Settings.gtk-interface-reduced-motion.html);
  - [XDG settings portal](https://flatpak.github.io/xdg-desktop-portal/docs/doc-org.freedesktop.portal.Settings.html).
- **Web:**
  - [Media Queries Level 5](https://www.w3.org/TR/mediaqueries-5/);
  - [MDN `prefers-reduced-motion`](https://developer.mozilla.org/en-US/docs/Web/CSS/Reference/At-rules/@media/prefers-reduced-motion).
- **Accessibility:**
  - [WCAG 2.2](https://www.w3.org/TR/WCAG22/);
  - [Understanding SC 2.3.3](https://www.w3.org/WAI/WCAG22/Understanding/animation-from-interactions.html);
  - [Understanding SC 2.2.2](https://www.w3.org/WAI/WCAG22/Understanding/pause-stop-hide.html).
- **Material 3:** [Applying transitions](https://m3.material.io/styles/motion/transitions/applying-transitions).
- All web sources were retrieved on 2026-09-29.
