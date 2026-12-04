# RFC-0002 — Theming, styling and component states

| | |
|---|---|
| **Status** | **Implemented** (the §9 rollout landed: `anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt`, `ChecksEvaluator.kt` in the same directory). Originally **Accepted — core decisions confirmed.** Sections 5.1–5.3 settled via the styling decision brief and confirmed by operator gate (Candidate 1.A for styling vocabulary, Candidate 2.A for ThemeSpec). Rollout sequence (§9) was ready for implementation when written. |
| **Date** | 2026-09-19 |
| **Affects** | `CONSTRAINTS.md` C2, C6 · `anysdui_types.json` extension profile · `anysdui-protocol` · `anysdui-runtime` · `anysdui-processor` · every catalog module · Playground |
| **Supersedes** | — |
| **Related** | [RFC-0001](0001-3d-model-rendering.md) · [RFC-0006](0006-motion-and-transitions.md) (motion) · research notes in `docs/plans/theming-styling-research.md` · decision brief · |
| **Tracking issues** | decision brief, modifier ops, color & typography — see §9 |

---

## 1. Summary

Give AnySDUI three things it lacks:

1. **A styling vocabulary** rich enough to express a real design — border, shape, shadow, alpha, gradients, sizing constraints — as typed, ordered operations whose names and value shapes mirror Compose parameters one-to-one. Not CSS.
2. **A runtime theme** (`ThemeSpec`): design tokens carrying a light and a dark value, a type scale, shapes, spacing, elevation, and per-component defaults, variants and state overrides — delivered as data over the existing A2UI `surfaceProperties` hook, with no new message type.
3. **A state model**: an explicit, closed vocabulary of component states, a rule for which states travel on the wire and which never do, and a theme-level way to style each one.

The design borrows the *data model* ideas that [AGenUI](https://github.com/AGenUI/AGenUI) got right — tokens with light and dark values, component defaults and variant presets expressed as data — and rejects its CSS-subset styling surface outright (§8.1).

## 2. Motivation

- **Agents cannot express a design today.** The wire has 11 modifier ops, of which exactly one is visual (`background` with a solid color). A generated surface cannot have a border, a corner radius, a shadow or a gradient.
- **Themes are compiled in.** `@SduiTheme` turns a Kotlin object into a closed token enum and a generated `when` resolver. No agent, server or Playground user can change a color, a type scale or the light/dark mode at runtime. The Playground preview is hard-wired to `DsTheme { MaterialTheme { … } }` (`PlaygroundPreviewPanel.kt:418`).
- **States are invisible.** `enabled` on 12 Material components and `selected` on two radio buttons is the entire vocabulary. `InteractionSource` appears nowhere in `anysdui-runtime` or the catalog modules, so a design system cannot style a pressed, focused or error state, and a catalog author cannot expose one.
- **A standard capability was unimplemented when this RFC was written (since implemented, see Status).** A2UI v1.0's `Checkable.checks` — the spec's renderer-side validation, and therefore its error state — has no implementation here.
- **The Playground cannot edit any of it.** `modifier` is filtered out of the property panel entirely (`PlaygroundModels.kt:158`), and the color editor is a text field with a five-colour swatch preview.

### Non-goals

- **A second layout engine.** No flexbox, no `position: absolute`, no percentage strings. Compose's layout model is the model.
- **CSS compatibility in any form**, including an ingress normalizer that accepts CSS. Operator direction, 2026-09-16.
- **Animation and motion tokens.** State *transitions* (duration, easing) are deliberately deferred to a later RFC; this one defines the target values a transition would animate between. Decided in [RFC-0006](0006-motion-and-transitions.md).
- **Per-node state overrides** (CSS pseudo-class style). States are styled by the design system, not by the agent — §8.3.
- **Streaming interaction state back to the agent.** §5.5.
- **Replacing `@SduiTheme`.** The compiled tokens stay as the fallback and the source of the catalog's token enum.

## 3. Background

### 3.1 What exists in this repository

> Line references in this section are measured at `20d4658` (`main` with the card-colour pull request merged). Re-check them against that commit before filing work from them — stale citations are the failure mode.

| Concern | Today | Reference |
|---|---|---|
| Styling vocabulary | 11 ops: `padding{all,horizontal,vertical}`, `fillMaxWidth/Height/Size`, `weight`, `align*`, `size`, `background{color}`, `clickable{action}` | `contract/catalogs/anysdui_types.json` (since split per catalog) |
| Op application | `decodeModifierOps()` decodes purely, then `RenderScope.modifier(node, ops)` applies them in order. A structural defect in the first 33 ops fails the decode and routes to `RenderErrorComponent` (ops past the 33rd are not read); an unresolvable colour token is reported and its op skipped. Never throws | `ModifierOps.kt`, `RenderScope.kt` |
| Token resolution | generated `resolveDsColor/Typography/Icon` `when` expressions over `@SduiTheme` objects | `AnySduiProcessor.kt:606-658` |
| Unsupported parameter types | `Shape`, `Dp`, `BorderStroke`, `Brush`, `PaddingValues`, `FontWeight`, `TextUnit` are **skipped with a warning** | `AnySduiProcessor.kt:1242` |
| States | `enabled` (12 components), `selected` (2) as `DynamicBoolean` | `contract/catalogs/compose-material3-catalog.json` |
| Validation of styling input | shape only: `modifier` must be an array or object; `ColorRef` must have `type` and `value` | `CatalogValidator.kt:330-352` |
| Surface-level theme hook | `createSurface.surfaceProperties` is modelled as an open `JsonObject?` and reaches `SurfaceState`, bounded at 64 KB in `SurfaceHost`. The catalog still declares the schema as `additionalProperties: true`, so nothing validates its *contents* yet | `A2uiMessage.kt`, `SurfaceState.kt`, `SurfaceHost.kt` |
| Theme-token properties | Generated renderers decoded `ColorRef` / `TypographyRef` / `IconRef` with `RenderScope.string`, which returns null for the catalog-declared reference object, so **every** such property silently fell back to its default. Fixed by `RenderScope.resourceToken` in the card-colour pull request, merged as `ec32eda`; the rest of this table describes behaviour that is still live | |

### 3.2 Prior art surveyed

**AGenUI** (v1.5.0). Its useful ideas are data-shaped: design tokens carrying `light` and `dark` values resolved per mode with fallback; a `token()` call usable anywhere a value is accepted; and a **component property spec** giving per-component defaults and named variant presets, merge-patched per theme. Its styling surface is a 58-property CSS subset over a Yoga flexbox core, which this RFC rejects (§8.1). **It has no state model at all**: `pressed`, `focus`, `disabled` and `hover` each appear zero times in `agenui_catalog.json`; the single state-aware style key in the engine is `tab-font-color-selected`.

**A2UI v1.0.** `ComponentCommon` carries `id` and `accessibility` only — no styling. The standard's one state concept is `Checkable.checks`: a list of `{condition: DynamicBoolean, message: string}` evaluated renderer-side. Surface-level appearance belongs in catalog-defined `surfaceProperties`.

**W3C Design Tokens Format Module.** Checked 2026-09-16: still a preview draft that says not to implement it, and it **does not address light/dark modes or any conditional value** (§8.5).

> **Correction (2026-09-29).** The draft checked above was the editors' preview (`tr.designtokens.org/format/` redirects there). The [Format Module 2025.10](https://www.designtokens.org/TR/2025.10/format/) is a Final Community Group Report (28 October 2025). Its companion [Resolver Module](https://www.designtokens.org/TR/2025.10/resolver/) can express light and dark as modifier contexts. §8.5's decision stands: DTCG is an interchange format, not the runtime format. The importer reads 2025.10 with modes supplied as two token sets.

## 4. Research: the full state vocabulary

### 4.1 What each platform calls a state

| Compose foundation (`Interaction`) | Compose semantics | ARIA 1.2 states | Android drawable | CSS pseudo-class |
|---|---|---|---|---|
| `PressInteraction.Press/Release/Cancel` | — | `aria-pressed` (toggle buttons) | `state_pressed` | `:active` |
| `HoverInteraction.Enter/Exit` | — | — | `state_hovered` | `:hover` |
| `FocusInteraction.Focus/Unfocus` | `focused` | — | `state_focused`, `state_window_focused` | `:focus`, `:focus-visible`, `:focus-within` |
| `DragInteraction.Start/Stop/Cancel` | — | `aria-grabbed` (deprecated) | — | — |
| — (the `enabled` parameter) | `disabled()` | `aria-disabled` | `state_enabled` | `:disabled` / `:enabled` |
| — (`selectable`) | `selected` | `aria-selected` | `state_selected`, `state_activated` | `:checked` (radio) |
| — (`toggleable`, `triStateToggleable`) | `toggleableState` = `On`/`Off`/`Indeterminate` | `aria-checked` (`true`/`false`/`mixed`) | `state_checked`, `state_checkable` | `:checked`, `:indeterminate` |
| — | `error(message)` | `aria-invalid` | — | `:invalid` / `:valid`, `:required` |
| — | `expand {}` / `collapse {}` actions | `aria-expanded` | — | — |
| — | `progressBarRangeInfo` | `aria-busy` | — | — |
| — | `stateDescription` (custom label) | `aria-current` | — | `:target` |
| — | (read-only inputs) | — | — | `:read-only`, `:placeholder-shown` |
| — | — | `aria-hidden` | — | `[hidden]` |

Sources: Compose interaction and semantics documentation (`developer.android.com`, retrieved 2026-09-16); WAI-ARIA 1.2 §"States and Properties"; platform vocabularies for comparison.

### 4.2 The distinction that matters

ARIA draws exactly the line this RFC needs: a **state** is a "dynamic property expressing a characteristic that may change in response to user action", while a property is "essential to the nature of the object". Within states, two kinds behave completely differently in a server-driven renderer:

- **Transient input states** (`pressed`, `hovered`, `focused`, `dragged`) are produced by the input system at frame rate, are meaningless to an agent, and are owned by the device. C6 caps data updates at 10/sec; a pressed state changes faster than that on a single tap.
- **Model states** (`enabled`, `selected`, `checked`, `expanded`, `readOnly`, `loading`, `error`) are facts about the data, are authored by the agent or edited by the user, and must round-trip.

`disabled` is the interesting boundary case: every platform above treats it as a state for *styling*, but its source of truth is always a model value (`enabled = false`). This RFC styles it as a state and transports it as data.

### 4.3 Adopted state vocabulary

A closed enum, `SduiState`:

| State | Source of truth | On the wire | Compose mapping | Platform availability |
|---|---|---|---|---|
| `pressed` | input | **no** | `interactionSource.collectIsPressedAsState()` | all |
| `hovered` | input | **no** | `collectIsHoveredAsState()` | desktop, web; never true on touch |
| `focused` | input / focus manager | **no** | `collectIsFocusedAsState()` | all (keyboard and a11y focus) |
| `dragged` | input | **no** | `collectIsDraggedAsState()` | components with drag (slider, handles) |
| `disabled` | `enabled` property | yes (as `enabled`) | `enabled = false` on the component and on `clickable` | all |
| `selected` | `selected` property | yes | `selected` semantics, `selectable` | all |
| `checked` | `checked` / `value` property | yes | `ToggleableState.On` | all |
| `indeterminate` | `checked = null` (tri-state) | yes | `ToggleableState.Indeterminate` | all |
| `expanded` | `expanded` property | yes | `expand {}` / `collapse {}` semantics | all |
| `readOnly` | `readOnly` property | yes | input components only | all |
| `loading` | `loading` property | yes | `aria-busy` equivalent; `stateDescription` | all |
| `error` | failing `checks`, or an explicit `isError` property | yes | `error(message)` semantics | all |

Deliberately excluded: `activated` and `current` (fold into `selected`); `grabbed` (deprecated in ARIA, and `dragged` covers it); `hidden` (absence from the tree, not a style); `visited` and `target` (web-only navigation concepts with no renderer equivalent).

**Precedence.** When several states are active at once, style blocks are applied in this order, later overriding earlier on conflicting scalars and appending on op chains:

`selected` → `checked` / `indeterminate` → `expanded` → `readOnly` → `loading` → `hovered` → `focused` → `dragged` → `pressed` → `error` → `disabled`

`disabled` is last because a disabled control must look disabled no matter what else is true, and a disabled control receives no input states anyway. `error` sits directly before it so an invalid field still reads as invalid while focused.

## 5. Proposal

### 5.1 Extension profile `anysdui-ext-2`

Names are Compose function and parameter names, camelCase. Numbers are unitless: **dp** for layout, **sp** for text, a fraction in `0.0..1.0` where Compose takes a fraction, degrees for rotation. The ops array **is** the modifier chain, applied in order — the property a CSS map cannot express.

Existing ops keep their names and gain fields; new ops are marked.

```jsonc
// layout
{"type":"padding","all":16}                        // or horizontal/vertical, or start/top/end/bottom
{"type":"size","width":100,"height":48}            // and "width" / "height" alone
{"type":"sizeIn","minWidth":0,"maxWidth":600,"minHeight":0,"maxHeight":400}       // new
{"type":"fillMaxWidth","fraction":0.5}             // fraction new, default 1.0 (also fillMaxHeight/Size)
{"type":"wrapContentWidth","align":"CenterHorizontally"}                          // new
{"type":"aspectRatio","ratio":1.7777,"matchHeightConstraintsFirst":false}         // new
{"type":"weight","weight":1,"fill":true}
{"type":"offset","x":0,"y":-4}                                                    // new
{"type":"align","alignment":"Center"}              // and alignHorizontally / alignVertically
{"type":"zIndex","z":1}                                                           // new

// visual
{"type":"background","color":ColorRef,"shape":ShapeRef}                           // shape new
{"type":"background","brush":BrushRef,"shape":ShapeRef}                           // new
{"type":"border","width":1,"color":ColorRef,"shape":ShapeRef}                     // new
{"type":"clip","shape":ShapeRef}                                                  // new
{"type":"shadow","elevation":ElevationRef,"shape":ShapeRef,"clip":false,
 "ambientColor":ColorRef,"spotColor":ColorRef}                                    // new
{"type":"alpha","alpha":0.6}                                                      // new
{"type":"rotate","degrees":90}                                                    // new
{"type":"scale","scaleX":1.0,"scaleY":1.0}                                        // new
{"type":"graphicsLayer","rotationY":25,"translationX":8,"alpha":0.9,"shadowElevation":6,
 "shape":ShapeRef,"clip":true,"compositingStrategy":"auto"}                       // new (amended): 17 optional fields, see protocol/modifiers.md

// interaction and test
{"type":"clickable","action":Action,"enabled":true,"role":"Button","indication":"ripple"}  // enabled/role/indication new
{"type":"testTag","tag":"submit"}                                                 // new
```

Value references, each accepting a literal or a token:

```jsonc
"ColorRef":      {"type":"color","value":"primary","alpha":0.08}     // alpha is an optional multiplier
               | {"type":"color","value":"#FF6750A4"}
"DimenRef":      16 | {"type":"dimen","value":"lg"}
"ShapeRef":      {"type":"shape","value":"medium"}
               | {"type":"roundedCorner","all":12}                    // or topStart/topEnd/bottomStart/bottomEnd
               | {"type":"circle"} | {"type":"rectangle"}
"ElevationRef":  4 | {"type":"elevation","value":"level2"}
            // angleDegrees (amended): CSS linear-gradient angle, 0 up, 90 right, clockwise; used only without startX/startY/endX/endY
"BrushRef":      {"type":"linearGradient","colors":[ColorRef…],"stops":[…],"angleDegrees":90}
               | {"type":"radialGradient","colors":[…],"radius":0.5,"centerX":0.5,"centerY":0.5}
               | {"type":"sweepGradient","colors":[…]}
               | {"type":"shader","preset":"aurora","colors":[…],"uniforms":{…},"speed":0,"fallback":ColorRef}   // (amended)
               | {"type":"shader","source":"…","uniforms":{…},"fallback":ColorRef|gradient BrushRef}   // (amended)
               | {"type":"meshGradient","rows":2,"columns":2,"colors":[…],"positions":[[x,y],…],"bicubic":false}   // (amended)
"TypographyRef": {"type":"typography","value":"title"}
"TextStyleOverride": {"base":TypographyRef,"color":ColorRef,"fontSize":16,"fontWeight":500,
                      "lineHeight":24,"letterSpacing":0.1,"fontFamily":"brandSans",
                      "textAlign":"Start","textDecoration":"Underline",
                      "maxLines":2,"overflow":"Ellipsis"}
```

`fontWeight` takes 100–900 in steps of 100 (`FontWeight(int)`). `textAlign`, `overflow` and `role` use the Compose enum spellings the processor already emits for `SduiTextAlign` and `SduiTextOverflow`.

The profile marker moves from `anysdui-ext-1` to `anysdui-ext-2` (`AnySduiProcessor.kt:364`). Old payloads stay valid: every change is additive.

### 5.2 `ThemeSpec`

> Note (2026-10-19): `ThemeSpec` also has an optional `motion` section, defined in [RFC-0006](0006-motion-and-transitions.md) MD-1 and not repeated here.

```jsonc
{
  "schemaVersion": "1.0.0",
  "mode": "system",                                   // light | dark | system
  "colors":     {"primary": {"light":"#6750A4","dark":"#D0BCFF"}},
  "typography": {"title": {"fontFamily":"brandSans","fontSize":24,"fontWeight":700,
                           "lineHeight":32,"letterSpacing":0}},
  "fontFamilies": {"brandSans": "SansSerif"},         // allowlisted family names, never URLs
  "shapes":    {"small":{"all":8},"medium":{"all":12},"large":{"all":16}},
  "spacing":   {"xs":4,"sm":8,"md":12,"lg":16,"xl":24,"xxl":32},
  "elevation": {"level0":0,"level1":1,"level2":3,"level3":6},
  "stateLayers": {"hovered":0.08,"focused":0.10,"pressed":0.10,"dragged":0.16,
                  "disabledContent":0.38,"disabledContainer":0.12},
  "components": { /* §5.3 */ }
}
```

Token rules:

- A token entry carries a value per mode. `dark` falls back to `light` and vice versa, so a mode-independent token needs one value.
- Token **aliasing** is supported: a value of the form `{"ref":"primary"}` resolves to another token of the same kind, at most 8 hops, cycles rejected at validation. AGenUI has no aliasing and duplicates literals across tokens as a result.
- An unknown token reports through `SduiDiagnostics` and falls back to the compiled `@SduiTheme` value, then to a kind-specific default. It never throws and never silently paints the token name, which is AGenUI's behaviour.
- Which token names are legal is the **catalog's** business: the token enums generated from `@SduiTheme` are the schema, once they are namespaced per catalog.

The default `stateLayers` values above are Material 3's: `DraggedStateLayerOpacity = 0.16f`, `FocusStateLayerOpacity = 0.1f`, `HoverStateLayerOpacity = 0.08f`, `PressedStateLayerOpacity = 0.1f` (read from `androidx.compose.material3.tokens.StateTokens`, material3 1.4.0 sources). Disabled is not one number in M3: disabled *content* is consistently `0.38`, while disabled *container* opacity varies per component (`0.1`, `0.12`, `0.38`, `0.04` all occur in the token set). `disabledContainer` is therefore a default that components override through their own `states.disabled` block (§5.3).

### 5.3 Component overrides: defaults, variants, states

```jsonc
"components": {
  "DsButton": {
    "defaults": {"modifier":[{"type":"clip","shape":{"type":"shape","value":"medium"}}],
                 "properties":{"textStyle":{"base":{"type":"typography","value":"button"}}}},
    "variants": {
      "ghost":  {"modifier":[{"type":"border","width":1,"color":{"type":"color","value":"primary"}}]},
      "danger": {"modifier":[{"type":"background","color":{"type":"color","value":"error"}}]}
    },
    "states": {
      "hovered":  {"stateLayer":{"color":{"type":"color","value":"primary"},"opacity":0.08}},
      "focused":  {"modifier":[{"type":"border","width":2,"color":{"type":"color","value":"primary"}}]},
      "pressed":  {"stateLayer":{"color":{"type":"color","value":"primary"}}},
      "selected": {"modifier":[{"type":"background","color":{"type":"color","value":"primaryContainer"}}]},
      "error":    {"modifier":[{"type":"border","width":1,"color":{"type":"color","value":"error"}}]},
      "disabled": {"modifier":[{"type":"alpha","alpha":0.38}]}
    }
  }
}
```

**Resolution order**, narrowest last:

1. **Catalog defaults** — the composable's own default arguments, which the processor already captures as `x-default`.
2. **`ThemeSpec.components[type].defaults`**.
3. **`variants[value]`**, selected by the node's `variant` property when the component declares one.
4. **`states[…]`**, every active state, applied in the §4.3 precedence order.
5. **Node properties and the node's own `modifier` array**.

Merge rules, which must be stated because they are the part reviewers will disagree about:

- **Op chains concatenate** in resolution order. Later ops therefore wrap earlier ones, which is exactly Compose's semantics — a theme `clip` applies before a node `padding`, and that is intentional and testable.
- **`modifierOrder`** (on `defaults` and variants only; a state block refuses it) sets how the layers' ops are ordered, and the active variant's value wins over the defaults'. `append` (the default) keeps the chain above. `prepend` reverses the layers: node, states in reverse precedence, variant, defaults. `outerBeforePadding` puts a layer's ops before its first `padding` ahead of every layer's ops from its first `padding` on, so a later layer's `background` or `border` wraps an earlier layer's padding. Every layer keeps its own op order under every value.
- **Scalar properties override**, last writer wins.
- **`stateLayer`** is sugar for "overlay this colour at this opacity", resolved to a `background` op with an alpha multiplier. Omitting `opacity` uses the matching `ThemeSpec.stateLayers` value.
- A state block may only contain ops and properties the component's schema declares. Validation rejects the rest, so a theme cannot smuggle a `clickable` onto a component that has no action.

### 5.4 Renderer machinery

- The runtime creates **one `MutableInteractionSource` per rendered node** that declares any interaction state in the active theme, and passes it into `clickable` (which emits press, hover and focus) and, where relevant, `hoverable` / `focusable` / draggable components.
- Transient states are read with `collectIsPressedAsState`, `collectIsHoveredAsState`, `collectIsFocusedAsState`, `collectIsDraggedAsState`.
- Model states come from the node's decoded properties, so they are already available before composition.
- `hovered` is a no-op on touch. The renderer does not fake it, and the Playground warns when a theme styles `hovered` without also styling `pressed` or `focused` (§5.8).
- When no theme declares states for a component, no `InteractionSource` is allocated and behaviour is exactly today's.

### 5.5 What never goes back to the agent

Transient states are **not** data-model writes and **not** actions. C6 caps data updates at 10 updates/sec; a single tap toggles `pressed` twice, and a drag emits continuously. Sending them would also make the surface's appearance depend on a round trip.

Model states use the existing mechanisms: a bound property for agent-authored state, `x-twoWay` for user-editable state (`checked`, `value`), and an `Action` for events the agent asked for. If an agent genuinely needs focus (analytics on form abandonment, say), that is a future opt-in, explicitly debounced property — not part of this RFC.

### 5.6 Delivery and precedence of themes

- **Agent-supplied:** `createSurface.metadata.extensions.anysdui_theme` ([RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) A.3), bounded at 65 536 UTF-16 characters, decoded as `ThemeSpec` against the catalog's extension file, and governed by `themePolicy`. (amended by THM-15: the runtime checks the theme with `validateThemeSpec`; amended by the catalog extension schema check: a host that passes the catalog's extension file to `CatalogValidator.fromJsonString` or `fromJsonObject` has the `createSurface` theme also checked against that file's `$defs.ThemeSpec` after `validateThemeSpec`, in every validation mode; unknown keys stay ignored (RFC-0006 MD-8); `setTheme` keeps only `validateThemeSpec`, so the check is a consistency check for agents and not a security boundary.) (amended by the `setTheme` bound: `setTheme` is bounded by the same `maxThemeChars`, and every renderer path, error messages included, resolves the mode as the mode override (`setThemeMode` or the host's `updateMode`), then the theme's `mode`, then the system setting.)
- **Host-supplied:** the embedding app passes a `ThemeSpec` (or none) when it creates the `SurfaceHost`.
- **Precedence is the host's choice**, declared per host as a `themePolicy`: `hostOnly` (agent theme ignored — the default, because an agent restyling a host's UI is a spoofing surface), `merge` (agent may override tokens the host marks overridable), or `agentWins`. The chosen default is an open question for the operator (§11). (amended by THM-15: the shipped default is `merge` (§11 Q2, ledger `theme-policy-default-merge-215`), and `merge` lets any agent token override the matching host token; hosts mark nothing overridable. See [Renderer themePolicy for agent theme calls](../reference/protocol/themes-and-states.md#renderer-themepolicy-for-agent-theme-calls).)
- `mode: system` follows the platform's dark-mode setting; an explicit `light`/`dark` pins it. A mode change re-resolves tokens and recomposes bound surfaces without re-sending any payload. (Amended (filed by the operator, 2026-10-18): a surface whose mode is `system` takes the mode its host provides around it, the Playground canvas toggle, and the platform's setting only when the host provides none.)

### 5.7 Processor changes

- Map `Dp` → `DimenRef`, `Shape` → `ShapeRef`, `BorderStroke` → `{width,color}`, `Brush` → `BrushRef`, `TextStyle` → `TextStyleOverride` (with `TypographyRef` still accepted), `FontWeight` → integer 100–900, instead of skipping them (`AnySduiProcessor.kt:1242`).
- Emit per-component **state support**: which states a component can render, derived from its parameters (`enabled` → `disabled`, `selected` → `selected`, an `Action` parameter → `pressed`/`hovered`/`focused`).
- Emit richer descriptions for agents: the KDoc summary, the value shape, and platform caveats — AGenUI's one clear advantage in LLM ergonomics.
- Keep deterministic key ordering (C5) and the byte-for-byte determinism test.

### 5.8 Playground

- **Theme creator** panel: token list with light and dark swatches, a Canvas-based colour picker in `commonMain` (no new dependency), typography editor, shape/spacing/elevation scales, and a side-by-side light and dark preview.
- **State matrix**: toggles that force `pressed` / `hovered` / `focused` / `dragged` / `disabled` / `selected` / `error` on the previewed node, because reproducing those gestures on an emulator is slow and unreliable.
- **Contrast badges** on on-colour pairs (WCAG ratio, pure arithmetic), and a warning when a theme styles `hovered` only.
- **Modifier editor**: the ordered op stack, finally exposing `modifier` in the property panel.
- Import and export: `ThemeSpec` JSON, a Kotlin `DsColors`/`DsTypography` snippet, and an importer for AGenUI `designTokens` and for DTCG files (§8.5).

## 6. Security

`ThemeSpec` is untrusted ingress under C6 and is validated in STRICT mode before it reaches a renderer:

- **Bounds:** at most 256 tokens per kind, 64 `components` entries, 32 ops per block, 8 alias hops, and per-string length caps. The whole spec is inside the existing 256 KB payload limit.
- **Fonts:** `fontFamilies` maps a token to a host-allowlisted family name. No URL, no file path, no remote font loading, ever.
- **Colours:** literals must match `#RRGGBB` or `#AARRGGBB` (8 digits are read alpha first); alpha multipliers are clamped to `0.0..1.0`. (amended: this line used to give the 8-digit form with alpha last; the operator decided the text follows the shipped parser. The runtime KDoc and messages that gave the old order were corrected with it.)
- **No new capability through a theme.** A state or default block may only carry ops and properties the component already declares, so a theme can never add a `clickable` action to a component, and never changes what a node does — only how it looks.
- **Spoofing.** A theme that can repaint a host's UI is a phishing surface. Hence `themePolicy` defaulting to `hostOnly` (§5.6) and the recommendation that hosts embedding agent surfaces keep a visible, theme-immune chrome. (amended by THM-15: the shipped default is `merge`; hosts that embed agent surfaces should set `hostOnly`.)
- **Accessibility as a safety property.** Styling `disabled` to look enabled, or `error` to look normal, misleads users. The Playground warns; the runtime does not enforce.

This RFC also depends on the work which makes STRICT validation actually inspect op contents. Growing the vocabulary before that lands would widen a hole rather than close it.

## 7. Constraint amendments requested

- **C2 (wire protocol).** Record that the extension profile is versioned, and that `anysdui-ext-2` adds shape, brush, dimension, elevation and text-style references plus the state vocabulary. No change to the nine A2UI message types.
- **C6 (untrusted ingress).** Add `ThemeSpec` to the list of validated inputs, with the bounds in §6.
- No change to C1, C3, C4, C5 or C7.

## 8. Alternatives considered

### 8.1 AGenUI's CSS-subset `styles` object — rejected
Familiar to LLMs and payload-compatible with the A2UI v0.9 ecosystem, but: its semantics are Yoga flexbox, so `margin`, `position: absolute`, percentage heights and `flex-shrink` have no faithful Compose mapping and each renderer would silently approximate; every value is a regex-validated string re-parsed at render time; and an unordered map cannot express modifier order, where `padding` before `background` differs from the reverse. The operator ruled out CSS in any form on 2026-09-16, including as an ingress format.

### 8.2 Keep compile-time `@SduiTheme` only — rejected
No runtime theming means the Playground theme creator cannot preview without a recompile, and a host cannot follow the system dark-mode setting for an agent surface. The compiled tokens are kept as the fallback layer instead.

### 8.3 Per-node state overrides (pseudo-class style) — rejected for v1
`{"modifier":[…],"states":{"pressed":[…]}}` on every node multiplies payload size, invites inconsistency across a surface, and hands an agent control over interaction feedback that belongs to the design system. States are themed centrally. Revisit only with evidence of a real case the theme cannot express.

### 8.4 A global theme singleton, as AGenUI does — rejected
`registerDefaultTheme` plus `setDayNightMode` is simple, but global mutable state contradicts C4's single reactive tree, and two surfaces with different themes on one screen become impossible. `ThemeSpec` is per surface, with a host default.

### 8.5 W3C DTCG as the runtime format — rejected as the runtime, adopted as interchange
The spec is a preview draft that says not to implement it, its color values are structured objects (`colorSpace` plus components) that are heavier to resolve at render time, and — decisively — it does not model modes at all, which is the single most important thing a runtime theme needs. DTCG stays an **import/export** format so designers can keep Figma, Tokens Studio or Style Dictionary, with modes supplied as two token sets.

> **Correction (2026-09-29).** DTCG 2025.10 is now a stable report, and its Resolver Module models modes (see the correction in §3.2). The decision above is unchanged, and the importer reads two token sets. RFC-0007 §4 names the Resolver input that FIG-04 adds.

### 8.6 Sending interaction states to the agent — rejected
See §5.5: frame-rate updates against a 10/sec cap, and appearance that depends on a network round trip.

### 8.7 Styling vocabulary: Grouped Category Style Object / Property Bags (Candidate 1.B) — rejected
Scored 3.025 / 5.0 (vs adopted Candidate 1.A's 4.20) in the decision brief. While offering familiar CSS-like categorization (`layout`, `border`, `effects`), unordered property bags destroy Compose modifier execution order. In Compose, order is load-bearing (e.g. `padding` before `background` creates inner padding, while after creates margin). Emulating order through ad-hoc priority indices adds substantial parser complexity and breaks 1:1 Compose fidelity.

### 8.8 Styling vocabulary: Attribute-Dictionary / Key-Value Style Map (Candidate 1.C) — rejected
Scored 2.775 / 5.0 in the decision brief. An open string-to-value map (`{"border": "...", "radius": "..."}`) defeats JSON Schema typing, forces re-parsing of ad-hoc micro-grammars at render time, provides zero compile-time or schema-time guarantees, and loses modifier ordering.

### 8.9 ThemeSpec shape: Dual-Palette Partitioned Dictionaries per Mode (Candidate 2.B) — rejected
Scored 3.825 / 5.0 (vs adopted Candidate 2.A's 4.325) in the decision brief. Duplicating entire token trees under top-level `light: { ... }` and `dark: { ... }` blocks inflates payload size by ~36% because typography scales, shape definitions, and spacing grids are invariant across light and dark modes.

### 8.10 ThemeSpec shape: Design-Token-Centric Flat Variable Map (Candidate 2.C) — rejected
Scored 2.275 / 5.0 in the decision brief. Flat key-value dictionaries (`"colors.primary.light": "..."`) require heavy `patternProperties` regex validation in schema, sacrifice hierarchical type-safety, and make component-level property overrides awkward to model and validate.

## 9. Rollout

| Seq | Work | Depends on | Gate |
|---|---|---|---|
| 0 | Land the filed defects | — | (P1) |
| 1 | Decision brief: `anysdui-ext-2` vocabulary (§5.1) + `ThemeSpec` (§5.2–5.3) + state enum (§4.3) | | **operator** |
| 2 | Value refs: `DimenRef`, `ShapeRef`, `ElevationRef`, `BrushRef`, `TextStyleOverride` | 1 | contract |
| 3 | Modifier ops: border, clip, shadow, alpha, sizeIn, aspectRatio, offset, rotate, scale, zIndex, testTag, wrapContent*, background(shape\|brush), fillMax*(fraction), clickable(enabled, role, indication) | 2 | contract |
| 4 | Processor: map `Dp`/`Shape`/`BorderStroke`/`Brush`/`TextStyle`/`FontWeight`; emit state support and richer descriptions | 3 | — |
| 5 | Runtime `ThemeSpec`: model, validation, `CompositionLocal`s, aliasing, light/dark/system, live mode switch |, 1 | public API |
| 6 | Component overrides: defaults, variants, resolution order (§5.3) | 5 | — |
| 7 | State machinery: per-node `MutableInteractionSource`, the state enum, precedence, `stateLayer` sugar | 3, 6 | — |
| 8 | A2UI `Checkable.checks` → `error` state and message | 7 | conformance |
| 9 | Consistency pass: `enabled` on every interactive component, `selected` where selection exists, `readOnly`/`loading` where meaningful | 7 | contract |
| 10 | Material 3 token set: real colour roles, type scale, shapes, per-component disabled containers | 4, 5 | contract |
| 11 | Playground: colour picker, typography editor, modifier stack editor | 3, 5 | — |
| 12 | Playground: theme creator, light/dark side-by-side, state matrix, contrast and hover-only warnings | 11, 7 | — |
| 13 | Server: validate and broadcast `ThemeSpec`; `themePolicy` enforcement | 5 | security review |
| 14 | Importers: AGenUI `designTokens`, DTCG (with mode mapping); shipped as `anysdui-theme-import` | 5 | — |
| 15 | Docs: `docs/reference/protocol/index.md`, `docs/guides/catalog/theming.md`, `docs/reference/a2ui-conformance.md`, catalog `instructions` guidance; shipped in THM-15 | 3, 5, 7 | — |

Per the 3D catalog issues' lesson, each issue must be reachable through its own declared dependencies, and must state its effect on both entrypoints: `App()` (Android, Desktop, iOS) and `PlaygroundApp()` (Web) wire catalogs separately.

## 10. Risks

| Risk | Mitigation |
|---|---|
| The vocabulary grows faster than the validator, repeating the op-contents hole | Sequencing: the STRICT op-contents fix first, and every new op ships with its validation branch and a rejection test in the same PR |
| Per-node `MutableInteractionSource` allocation hurts long lists | Allocate only when the active theme declares states for that component; measure a 200-component surface (C6's cap) before and after |
| Theme layering becomes hard to reason about | The five-layer order is fixed and documented; the Playground shows the resolved chain per node |
| Token enums churn as design systems evolve, breaking published catalogs | Tokens are catalog-scoped and additive; removing a token is a breaking catalog change, called out in `docs/guides/release/publishing.md` |
| `hovered` styling looks broken on touch | Renderer never fakes hover; Playground warns on hover-only styling |
| Scope creep into motion and animation | Explicit non-goal; decided in [RFC-0006](0006-motion-and-transitions.md) |

## 11. Open questions

> Operator decisions on questions 1, 2, and 4 confirmed on the decision brief:
> ```
> 1. Confirm
> 2. merge
> 3. yes, desktop web only
> ```

1. **Token namespacing**: **RESOLVED.** Partitioned per catalog as `anysdui_types.<catalog-slug>.json` under `contract/catalogs/` with unique `$id`s, conforming to A2UI v1.0 `$defs` constraints (assumption `per-catalog-extension-types-202`).
2. **`themePolicy` default:** **RESOLVED.** Default is `merge` on `SurfaceHost` (host theme provides the base design tokens, agent can supply overrides for unpinned tokens; assumption `theme-policy-default-merge-215`). (amended by THM-15: no token pinning shipped; every agent token overrides the matching host token, see §5.6.)
3. **Variant selection:** a reserved `variant` property name on every component, or a per-component property the catalog nominates?
4. **Is `hovered` in v1:** **RESOLVED.** Retained in `SduiState`, active on **desktop and web only**; ignored as a no-op on touch targets (Android/iOS) with a Playground diagnostic warning if hover styling lacks pressed/focused styling (assumption `hovered-state-scope-desktop-web-215`).
5. **Tri-state checkboxes:** model `indeterminate` as `checked: null`, or as a separate property?
6. **Disabled containers:** one `disabledContainer` opacity token plus per-component overrides (proposed), or per-component only, matching M3 exactly?
7. **`testTag`:** ship it in the public vocabulary, or keep it behind a host flag so production surfaces cannot be fingerprinted by tag?

## 12. Verification

- Schema: every new op and ref has a STRICT-mode rejection test and an acceptance test run against the **vendored generated catalogs**, never a hand-built schema.
- Runtime: composition tests for resolution order (catalog → theme → variant → states → node), state precedence, and mode switching, in `commonTest` with `runTest`.
- States: a headless test forcing each state through a fake `InteractionSource` and asserting the resolved modifier chain.
- Conformance: `Checkable.checks` cases added to `A2uiConformanceTest`; `docs/reference/a2ui-conformance.md` updated in the same PR.
- Apps: install and launch `androidApp` after any change touching `SurfaceHost`, validator or renderer wiring — a green test suite has already failed to catch a launch crash once.
- Evidence for the Playground work: screenshots of the state matrix and the light/dark preview attached to the PR, read back after capture.

## 13. Evidence

- Repository state: `origin/main` 94725d9 (2026-09-15), paths and line numbers as cited.
- AGenUI: [AGenUI/AGenUI](https://github.com/AGenUI/AGenUI) v1.5.0, Apache-2.0, read 2026-09-15 — `agenui_catalog.json`, `core/src/surface/token_parser/`, `core/src/surface/component_property_spec/`, `playground/`.
- Compose interactions and semantics: `developer.android.com` Compose documentation, retrieved 2026-09-16.
- ARIA states: W3C WAI-ARIA 1.2, "States and Properties", retrieved 2026-09-16.
- Material 3 state layer opacities: `androidx.compose.material3.tokens.StateTokens`, material3 1.4.0 sources jar in the local Gradle cache.
- W3C Design Tokens Format Module, 2025.10 preview draft, retrieved 2026-09-16.

---

## 14. A2UI v1.0 compliance audit

> **Superseded in part by [RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) (A2UI v1.0 release candidate).** The facts in §14.1 describe the July 2026 draft. Under the pinned RC the agent-to-renderer messages are `createSurface`, `updateComponents`, `updateDataModel`, `deleteSurface`, `callRendererFunction` and `agentFunctionResponse`; the renderer-to-agent messages are `action`, `callAgentFunction`, `rendererFunctionResponse` and `error`; `surfaceProperties` no longer exists; a catalog's `$defs` is closed to `anyComponent` and `anyFunction`; functions declare `allowedCallers`. Read §14.1–§14.5 with these substitutions: `callFunction` → `callRendererFunction`, `callableFrom` → `allowedCallers`, `functionResponse` → `rendererFunctionResponse`, `createSurface.surfaceProperties.theme` and `$defs.surfaceProperties` → `createSurface.metadata.extensions.anysdui_theme`, whose `ThemeSpec` schema lives in the catalog's sibling extension file (C2). Checklist item 1 counts the RC's message sets above; item 2 counts the RC's two `$defs` keys; item 4 applies to the `anysdui_theme` value.

Operator requirement, 2026-09-16: **everything in this RFC must comply strictly with A2UI v1.0.** Audited against the vendored normative schemas in `contract/a2ui/`. Three findings changed the proposal; they are folded in below and supersede the earlier text where they conflict.

### 14.1 What the protocol fixes

| Fact (from the vendored schemas) | Consequence |
|---|---|
| `agent_to_renderer.json` has exactly **six** message types — `createSurface`, `updateComponents`, `updateDataModel`, `deleteSurface`, `callFunction`, `actionResponse` — each with `additionalProperties: false` | No new message type, and no new field on an existing one. **There is no `updateSurfaceProperties`.** |
| `createSurface` accepts `surfaceProperties`, validated against the catalog's `$defs.surfaceProperties` | The theme's home at surface creation. Requires. |
| `catalog_definition.json` sets `additionalProperties: false` on the catalog object; the allowed keys are `$schema`, `$id`, `$defs`, `title`, `description`, `catalogId`, `instructions`, `components`, `functions` | A catalog file may carry **no custom top-level keys**. |
| Its `$defs` is itself closed to exactly `surfaceProperties`, `anyComponent`, `anyFunction` | A catalog may **not** define extra `$defs` entries. |
| `components.<Name>` is an arbitrary JSON Schema | Component-level annotations (`x-…`), internal `$defs` and refs to a sibling extension file are all fine. |
| `functions` entries carry `callableFrom: rendererOnly \| agentOnly \| rendererOrAgent`, and `callFunction` is a standard message | The spec-native way for an agent to invoke renderer-side behaviour. |
| `renderer_to_agent.json` carries only `action`, `functionResponse`, `error` | There is no channel for reporting interaction state, which independently confirms §5.5. |
| `renderer_capabilities.json` defines `inlineCatalogs`, gated by the agent's `acceptsInlineCatalogs` | The standard way to hand an agent a self-contained catalog (see RFC-0003 §4.2). |

### 14.2 Correction 1 — extension types cannot live in the catalog's `$defs`

Because `$defs` is closed to three keys, per-catalog token enums **must** stay in the sibling extension file (`anysdui_types*.json`), referenced from component schemas. This **overrides the recommendation in **, which proposed moving token enums into each `catalog.json`'s `$defs`: that shape would not validate against `catalog_definition.json`. The compliant fix is the alternative already listed there — one types file per catalog with a unique `$id`.

### 14.3 Correction 2 — a theme changes by function call, not by a new message

With no `updateSurfaceProperties`, three compliant options exist for changing a theme or mode after `createSurface`:

| Option | Compliance | Verdict |
|---|---|---|
| Catalog **function** invoked with `callRendererFunction` (e.g. `setTheme`, `setThemeMode`, declared `allowedCallers: agentOnly`) | Fully standard; uses an existing message and the existing `FunctionRegistry` | **Adopted** for agent-driven changes |
| Theme in the **data model** at a reserved path, updated with `updateDataModel` | Legal — `value` is free-form — but the data model is bound UI data and is mirrored back to the agent under `sendDataModel`; a theme is not surface data | Rejected |
| `deleteSurface` + `createSurface` with a new `metadata.extensions.anysdui_theme` | Legal but destroys surface state for a cosmetic change | Rejected except on catalog change |
| Host-local (system dark mode, user toggle) | No protocol involvement at all | **Adopted** for `mode: system` and host toggles |

So §5.6 becomes: the **initial** theme rides `createSurface.metadata.extensions.anysdui_theme`; **subsequent** agent-driven changes are a catalog function call; **mode** follows the host or an explicit call. `themePolicy` still governs whether an agent-supplied theme or `setTheme` call is honoured at all (for `setTheme`, once its `themePolicy` gap is fixed). (amended by THM-15: the gap is fixed: `setTheme` and `setThemeMode` follow `themePolicy`.)

### 14.4 Correction 3 — the state vocabulary is catalog-level, not protocol-level

`ComponentCommon` in A2UI v1.0 carries only `id` and `accessibility`; the sole state concept in the standard is `Checkable.checks`. Therefore:

- `enabled`, `selected`, `checked`, `expanded`, `readOnly`, `loading` are ordinary **catalog-declared component properties** (as `enabled` already is today) — compliant by construction.
- The `states` and `stateLayers` blocks live inside `ThemeSpec`, carried in `createSurface.metadata.extensions.anysdui_theme` and declared in the catalog's sibling extension file (RFC-0004 A.3).
- The `error` state derives from standard `checks` (§5.5, class 3), so the conformant path is the primary one rather than a bespoke `isError` property.

### 14.5 Conformance checklist for every issue from this RFC

1. No new message type, and no new field on any of the six.
2. No top-level key added to a catalog file, and no `$defs` entry beyond the three standard ones.
3. Every new type is referenced from a component schema and defined in the sibling extension file.
4. `surfaceProperties` changes stay inside the catalog-declared schema for that key.
5. Agent-driven renderer behaviour goes through `functions` + `callFunction` with an explicit `callableFrom`.
6. Each PR adds its case to `A2uiConformanceTest` and updates `docs/reference/a2ui-conformance.md`; deliberate divergences are recorded in `contract/DEVIATIONS.md`.
