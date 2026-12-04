# Motion

## Theme motion (`ThemeSpec.motion`, RFC-0006 MD-1, MD-2)

`motion` is an optional section of a `ThemeSpec`. A theme without it animates nothing. Every transition is declared here, never on a node, under `ThemeSpec.components` or in a style block (RFC-0006 §6.2):

- `durations`, `easings`, `springs`: named tokens, each a value (`{"value": 300}`, `{"cubic": [0.2, 0, 0, 1]}`, `{"dampingRatio": 1.0, "stiffness": 1500}`) or an alias (`{"ref": "short2"}`) (§6.1).
- `defaultTransition`: the transition every state change uses unless a component names its own. A transition names a `duration` and an `easing`, or a `spring`.
- `components.<type>`: `transition` for that component's state changes, `states.<state>` for one state, and `enter` / `exit` with `presets` for children joining or leaving a list that provides its own Column or Row scope (§6.5).

```json
"motion": {
  "durations": {"short2": {"value": 100}},
  "easings": {"standard": {"cubic": [0.2, 0.0, 0.0, 1.0]}},
  "defaultTransition": {"duration": "short2", "easing": "standard"},
  "components": {"DsCard": {"enter": {"presets": ["fade", "expand"], "duration": "short2", "easing": "standard"}}}
}
```

The full shape is the `$defs/ThemeSpec/properties/motion` schema in each catalog's `contract/catalogs/anysdui_types.<slug>.json`, and the limits are the `motion` rows of the [agent theme bounds](messages.md#theme-on-the-wire-rfc-0004-a3). How a renderer plays them: [State transitions](#state-transitions-rfc-0006-md-2-to-md-4-md-7), [Enter and exit for children](#enter-and-exit-for-children-rfc-0006-md-5-md-7) and [Reduced motion](#reduced-motion-rfc-0006-md-6).

## State transitions (RFC-0006 MD-2 to MD-4, MD-7)

A theme without `ThemeSpec.motion` animates nothing: a state change shows its new style in the same frame, as before. With `motion`, the renderer plays the change from the old style to the new one. This is renderer behaviour; no message, field or function carries it ([a2ui-conformance](../a2ui-conformance.md#features-extensions)).

1. **One spec per change.** When the set of active states changes (model states from the node's properties and transient states from input), the renderer takes the states that became active or stopped being active, picks the latest of them in the state precedence order, and uses its entry in `motion.components[type].states`; else the component's `transition`, else `motion.defaultTransition`; else the change snaps. A token the theme does not define takes the Material 3 value of that name, then a default (0 ms, linear, a critically damped spring), with one diagnostic that names the kind and never the value.
2. **The op chain.** The chain is built in segments (`defaults`, `variant`, one per active state, then the node's own ops) and ordered by the theme's `modifierOrder` (RFC-0002 §5.3), and every op has a key: its segment and its index in it (a `stateLayer` is index 0 of its state). The transition keeps that order. Across the change, per key:

   | Case | Effect |
   |---|---|
   | The same key and op type before and after | its fields interpolate (colours per channel in sRGB) |
   | A key only after (a state's block appears) | animates in from the op's identity: the colour at alpha 0, `alpha` 1, elevation 0, border width 0 (with its colour at alpha 0), `scale` 1, `rotate` and `offset` 0, `padding` 0, `graphicsLayer` with its scales 1, its rotations and translations 0, its `alpha` 1 and its `shadowElevation` 0 and every other field kept |
   | A key only before (a block goes away) | animates out to the identity, keeping its place, then is dropped |
   | `size`, `sizeIn`, `fillMax*` appearing or leaving, a brush, a changed shape, `clip`, `aspectRatio`, `weight`, `align*`, `wrapContent*`, `zIndex`, `clickable`, `testTag` | snaps |

   Colour and opacity ops (`background`, `border`, `alpha`, `shadow`) play on the effects clock: a spring is critically damped and the progress is held in 0 to 1, so they never overshoot. The other ops, `graphicsLayer` among them, are spatial and play on the raw curve (they snap under [Reduced motion](#reduced-motion-rfc-0006-md-6)). The node's own ops, the first render and any change that is not of the states (an `updateComponents`, a data write, a theme swap) snap, and a change in the middle of a run starts from what is shown.
3. **Semantics never animate.** `enabled`, `selected`, the error state and every other semantics property, `clickable.enabled` and hit-testing take the new state in the frame it changes, whatever the appearance is still doing.
4. **Component parameters.** A generated renderer reads each `Color`, each `Dp` with a fallback, and each `Float` the catalog lists in the KSP option `anysdui.animatedFloats` through `RenderScope.animatedColor`, `animatedDp` and `animatedFloat`, which resolve the node for all active states and animate a change of states with the spec above. The returned value is held between the start value and the target on every frame. The first value, a value of the node's own, a data or `updateComponents` change, a start or target that is `Color.Unspecified` or not finite, and a component with no transition snap. A component that animates its own state colours is listed in `anysdui.animatesInternally` and reads `resolvedColor`, `resolvedDp` and `resolvedFloat`, which do not animate. Every other parameter type and an unlisted `Float` snap and see model states only: `RenderScope.string`, `boolean`, `number` and `resourceToken` never see a transient state.
5. **Two changes for every theme, with or without `motion`.** A theme's `states.<state>.properties` (`hovered`, `pressed`, `focused`, `dragged`) now reach the `Color`, `Dp` and listed `Float` parameters of a generated renderer, at once when there is no `motion`; they never reach a plain number, a boolean or a string, so a theme cannot change what a component does on hover or press. And a theme's `colors` are read before the catalog's tokens on those parameters (shipped ahead of this).
6. **Bounds at runtime** (RFC-0006 MD-7). A change into or out of `disabled`, `error` or `focused` plays for at most 200 ms, and a spring there becomes a 200 ms tween on the Material 3 `standard` curve. Nothing runs longer than one second: a transition still moving one second after its first frame (wall time, under any duration scale) is set to its end. The platform's duration scale applies on top: a scale of 0 snaps and a scale of 2 doubles the time. Every animated modifier value is held in its domain on every frame (padding, size, border width and elevation at least 0, alpha, fill fractions and colour channels in 0 to 1). At most 256 placements of a surface animate at once, a placement counting once however many of its values move (one id placed twice counts twice); the rest snap. A chain whose old and new ops together exceed the 32-op cap snaps, so no op of the node is cut off mid-animation.

## Enter and exit for children (RFC-0006 MD-5, MD-7)

A theme without `motion`, or with `motion` that declares no `enter` or `exit`, changes nothing: a child that joins a list appears in the same frame, and one that leaves is gone in it. With `motion.components[type].enter` or `.exit`, a child of that type that joins or leaves a list of a Column or Row animates. This is renderer behaviour; no message, field or function carries it.

1. **Where.** A static `children` array and a template list, in a list that is its own Column or Row: its container provided `LocalColumnScope` or `LocalRowScope` to its children (the foundation, basic, Material 3 and Material 2 Column and Row, and `DsColumn`, `DsRow` and `DsCard`). A single-id slot, a card- or box-like container that provides no scope, and a list inside a leaving child render and remove children at once.
2. **Presets and bounds.** `fade` is the alpha, `scale` a scale from or to 0.5 to 1, `slide` a move of `distance` (0 to 1) of the child's size in a direction (`start` and `end` follow the layout direction), and `expand` and `shrink` (the same preset in an enter and an exit) reveal the child along the list's axis from its top or start edge; the siblings follow the animated size. Out-of-range values of a Kotlin-built theme are clamped, duplicate presets removed and at most three kept. Presets play on the effects clock: a spring is critically damped and never overshoots, and nothing runs longer than one second. Under [Reduced motion](#reduced-motion-rfc-0006-md-6) every preset becomes `fade`. A child that is `disabled` or in `error` takes at most 200 ms.
3. **What enters.** Nothing enters on a list's first composition or after `createSurface`. A static id that is new to the list enters (a repeated id counts once per placement); a template list that grows enters its new last rows. A child that is removed while it enters leaves from where it was. An id referenced again while it leaves removes its copy at once and joins like a new child.
4. **What leaves.** A child that stops being referenced is kept as an inert copy until its exit ends: up to one second, and 200 ms for a `disabled` or `error` child. The child's own node and the data model are frozen: the copy is built from the node the child last rendered and the data model as of the last applied frame, so a change that arrives in the same message as the removal is not in it, and it never reads the live data. The nodes of its descendants are read live from the surface, as the child's would be. A template shrink keeps the removed last rows, showing their old items; a middle delete changes the rows after it and removes one row at the end, because rows are keyed by index.
5. **Inert.** From the frame it leaves, a copy takes no pointer input, cannot take focus by request or by traversal (a focused child loses focus as it is removed), has no semantics, and cannot write to the data model, send an action or call the agent: it shows the last cached answer of a function call and sends nothing. An overlay in the copy (`M3AlertDialog`, `M3ModalBottomSheet`, `M3DropdownMenu`) is closed, since its window would be outside the copy. Platform-interop views, such as the `Model3D` Web canvas, are inert at the scope level only: their writes and actions are suppressed, but DOM pointer events still reach the canvas. A copy is never drawn together with a live placement of the same id: the id placed anywhere else on the surface, in another list or twice in the same one, leaves no copy, and a placement that appears removes the copies of its id in that frame, also when the id was a descendant of the removed child (the whole copy is dropped then). The drop happens as the placement or the copy is remembered, in the apply that composes it, so the one frame that applies the update can still draw the copy once; every frame after draws the id once. A descendant id that is already live elsewhere when the copy is made drops the whole copy in the same way. This descendant rule applies to the copies of static children only; the copy of a removed template row keeps its exit while the live rows show the same ids.
6. **Caps.** At most 32 children of a surface enter or leave at once, counted per placement and not per id; a child past the cap appears or vanishes at once. A copy takes a place in the surface's render budget and is removed when it is refused. `createSurface` and `deleteSurface` remove every copy.
7. **Weights.** The Material 3 and Material 2 `Column` and `Row` now provide their scopes, so a child's `weight` takes effect inside them (it was reported and ignored); their `Box` provides none, so a `weight` inside it is reported once and ignored.

## Reduced motion (RFC-0006 MD-6)

A surface with a theme `motion` has reduced motion when the platform's reduce-motion setting is on or its host constructs its `SurfaceHost` with `motionPolicy = MotionPolicy.REDUCED`. A theme without `motion` is not affected. This is renderer behaviour; no message, field or function carries it.

1. **Only reducing.** `MotionPolicy` has two values, `SYSTEM` (the default: follow the platform's setting) and `REDUCED`. Nothing turns reduced motion off against the platform's setting: no value forces full motion, and an agent has no function that reads or changes the policy.
2. **State transitions.** Colour and opacity ops (`background`, `border`, `alpha`, `shadow`) and `Color` parameters keep the theme's step. Every spatial op (`padding`, `offset`, `scale`, `rotate`, `size` and the rest) shows its new value in the first frame, and a change of spatial ops alone starts no run and takes no slot. A `Dp` or `Float` parameter snaps, because a parameter cannot be shown to be non-spatial.
3. **Enter and exit.** A child that enters or leaves fades with the duration the theme gives it, whatever presets the theme listed, so it never slides, scales or expands; an `enter` or `exit` with no presets stays without any.
4. **When it applies.** A chain or child run in flight finishes as it started; a `Dp` or `Float` parameter run in flight snaps to its target at the flip, because its holder is dropped; the next change reads the setting. A mid-session toggle therefore changes the next transition.
5. **Readers.** The platform reader follows the setting while a surface with a motion theme is shown, and a surface with no `motion` adds none.

   | Target | Reduced when |
   |---|---|
   | Android | the system's animator duration scale is 0 ("Remove animations"), the value Compose reads; Battery Saver alone does not count |
   | iOS | `UIAccessibilityIsReduceMotionEnabled()`, followed through its change notification. Compose's own components re-read the setting only when the scene is activated, so after a mid-session toggle they keep moving until then while AnySDUI reduces at once |
   | Web (JS, Wasm) | `(prefers-reduced-motion: reduce)` matches, followed through the `change` event; a browser without `matchMedia` reads as not reduced |
   | Desktop JVM | never from the system: reading it needs JNI or JNA, a new dependency. A Desktop host reads the operating system's setting itself and passes `MotionPolicy.REDUCED` |

   Where the platform's duration scale is 0 (Android "Remove animations", iOS Reduce Motion) every run also snaps, colour included, on top of this rule.

