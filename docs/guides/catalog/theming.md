---
description: Let the host app set a runtime theme and decide which parts an agent may change.
---

# 6. Runtime theming

<figure>
<img src="../../../assets/media/gallery-theming-light-web.poster.png" alt="AnySDUI web viewer showing the theming-light gallery entry">
<figcaption>The live gallery&#x27;s theming-light entry, rendered by the web viewer.</figcaption>
</figure>

<figure>
<img src="../../../assets/media/gallery-theming-dark-web.poster.png" alt="AnySDUI web viewer showing the theming-dark gallery entry">
<figcaption>The live gallery&#x27;s theming-dark entry, rendered by the web viewer.</figcaption>
</figure>

## Install

1. Nothing beyond the runtime: `ThemeSpec` comes with `anysdui-runtime` (from `anysdui-validation`).

## Use

1. Give the host a base theme and a policy:

    ```kotlin
    val host = SurfaceHost(
        registrations = registrations,
        hostTheme = ThemeSpec(
            colors = mapOf("primary" to ColorToken(light = "#6750A4", dark = "#D0BCFF"))
        ),
        themePolicy = ThemePolicy.MERGE // the default; also HOST_ONLY, AGENT_WINS
    )
    ```

2. In layouts, refer to tokens instead of literal colours: `{"type":"color","value":"primary"}`. A colour prop or `ColorRef` takes the theme's colour in the surface's mode, then the catalog's own value; a `#hex` is drawn unchanged (path 1 in [Theme colours on components](theming.md#runtime-theming)).
3. For the colours a component uses when it has no colour prop, build the host's `MaterialTheme` or `DsTheme` from the theme's colour tokens by role name, as the Playground preview does in `PlaygroundPreviewTheme.kt` (path 2). The runtime does not do this for you.
4. On the server, attach a theme to `createSurface` with `SduiMessageBuilder.theme(…)`.
5. Change it later from the agent with the `setTheme` or `setThemeMode` renderer functions, or from the app with `SurfaceState.updateTheme` and `updateMode`.

Details: [Runtime theming](theming.md#runtime-theming); [Theme on the wire](../../reference/protocol/messages.md#theme-on-the-wire-rfc-0004-a3); [RFC-0002](../../rfc/0002-theming-styling-and-states.md).

## Test

1. Run the theme model and resolution tests (`ThemeSpecLogicTest`, `ThemeSpecTest`, and `ThemeColorLookupTest` for the theme-first colour lookup and the host-provided mode):

    ```bash
    make test-validation
    ```

    ```bash
    make test-runtime
    ```

2. Run the tests for theme colours on components: `ThemeColorLookupTest` (`:anysdui-runtime:jvmTest`, path 1 and the host-provided mode) and `AnySduiProcessorTest` (`:anysdui-processor:test`, the emitted theme-first `resolveDsColor`).

---

## In depth

### Runtime theming

A surface's look comes from a `ThemeSpec` resolved at run time, on top of the compiled `@SduiTheme` tokens. `ThemeSpec` (`anysdui-validation`, `ThemeSpec.kt`; the functions that resolve a token to a Compose value are extensions in `anysdui-runtime`, `ThemeSpecResolve.kt`, so code in another package imports the ones it calls, for example `import dev.fediim.anysdui.runtime.resolveColor`) holds `mode`, token maps (`colors`, `typography`, `fontFamilies`, `shapes`, `spacing`, `elevation`), `stateLayers` opacities and per-component `components` overrides. The JSON shape is [RFC-0002 §5.2](../../rfc/0002-theming-styling-and-states.md#52-themespec); `decodeThemeSpec` and `encodeThemeSpec` convert between it and the Kotlin type.

- **Tokens and modes.** Only color tokens carry per-mode values: `{"light": "#6750A4", "dark": "#D0BCFF"}`. A missing mode falls back to the other one, and a plain hex string is mode-independent. A plain number is accepted for shapes, spacing and elevation (`"md": 12`), and the published `$defs.ThemeSpec` accepts it too.
- **Aliases.** A token of any kind except `fontFamilies` can point at another token of the same kind with `{"ref": "primary"}`.
- **Bounds.** Token counts, name rules, colour formats, alias hops and size limits are in the [Theme on the wire](../../reference/protocol/messages.md#theme-on-the-wire-rfc-0004-a3) table.
- **Motion.** `ThemeSpec.motion` ([Theme motion](../../reference/protocol/motion.md#theme-motion-themespecmotion-rfc-0006-md-1-md-2)) plays the change from one state's style to the next instead of showing it at once ([State transitions](../../reference/protocol/motion.md#state-transitions-rfc-0006-md-2-to-md-4-md-7)); without it every change is immediate. A `states` block's `properties` reach colour, dp and listed float parameters of generated components on hover and press with or without `motion`; they never reach a plain number, a boolean or a text. When the platform's reduce-motion setting is on, or the host sets `motionPolicy = MotionPolicy.REDUCED`, spatial changes snap and fades and colours play ([Reduced motion](../../reference/protocol/motion.md#reduced-motion-rfc-0006-md-6)).
- **Component overrides.** `components[type]` has `defaults`, `variants` (picked by the node's `variant` property) and `states`. A `states` block may style `hovered`, `focused`, `pressed`, `dragged`, `selected`, `error` and `disabled`. A `defaults` or variant block may set `modifierOrder` to change how the layers' ops are ordered. The resolution order and merge rules are [RFC-0002 §5.3](../../rfc/0002-theming-styling-and-states.md#53-component-overrides-defaults-variants-states).
- **Subtree themes.** A container component can theme its children apart from the rest of the surface: `scope.WithTheme(theme) { themed -> themed.RenderChild(childId) }` (`anysdui-runtime`, `ThemeScope.kt`) merges `theme` over the surface's (`ThemeSpec.mergeWith`) for every component below, so its tokens, `components` overrides and `mode` apply there; a `system` mode keeps the enclosing one, nested wrappers merge inner over outer, and `motion` stays the surface's. Children must go through the handed scope (`themed.RenderChild`, `themed.RenderChildren`); the container's own slot read, `themed.RenderChildren(node, prop)`, uses the theme the container was placed under. A generated slot lambda (`@SduiChildren`, `@SduiChild`) renders through `LocalRenderScope`, so a generated container's children get `WithTheme` and `WithActionInterceptor` too. The theme it is given is not validated: check one taken from agent input with `checkComponentTheme`. An agent can theme a subtree itself with the compose-foundation `ThemeScope` component; its bounds are in [Theme on the wire](../../reference/protocol/messages.md#theme-on-the-wire-rfc-0004-a3).

The host app sets a base theme and decides how far an agent may change it:

```kotlin
val host = SurfaceHost(
    registrations = registrations,
    hostTheme = ThemeSpec(
        colors = mapOf("primary" to ColorToken(light = "#6750A4", dark = "#D0BCFF"))
    ),
    themePolicy = ThemePolicy.MERGE, // the default; also HOST_ONLY, AGENT_WINS
    motionPolicy = MotionPolicy.SYSTEM // the default; also REDUCED
)
```

`themePolicy` governs every agent theme path: the theme in `createSurface` and the agent-callable `setTheme` and `setThemeMode` functions. What each policy does is in [Renderer themePolicy for agent theme calls](../../reference/protocol/themes-and-states.md#renderer-themepolicy-for-agent-theme-calls). `hostTheme` is not validated, so it is the app's responsibility.

`motionPolicy` is set by the host only ([Reduced motion](../../reference/protocol/motion.md#reduced-motion-rfc-0006-md-6)): an agent has no function that reads or changes it, and there is no value that forces full motion. `SYSTEM` follows the platform's reduce-motion setting on Android, iOS and the web; `REDUCED` reduces a theme's motion whatever the setting says. Desktop has no reader, so a Desktop host that wants to honour the operating system's setting reads it itself and passes `MotionPolicy.REDUCED`. To see reduced motion without writing a host, turn on Theme, Motion, "Reduce motion preview" in the Playground; it affects the preview canvas only.

**Live changes.** An agent sends its first theme in `createSurface` and changes it later with `setTheme` (a whole `ThemeSpec`) or `setThemeMode` (`light`, `dark` or `system`), both through `callRendererFunction`; see [Theme on the wire](../../reference/protocol/messages.md#theme-on-the-wire-rfc-0004-a3). The host app changes a surface directly with `SurfaceState.updateTheme` and `updateMode`, which `themePolicy` does not restrict. The active mode is the mode override, else the theme's `mode`, else `system`, which follows the platform's dark setting. A `system` result takes the `LocalThemeMode` the host provides around `SduiSurface`, if any, before the platform's setting; an explicit `light` or `dark` always wins for the surface; inside `WithTheme` a wrapper's own `light`/`dark` applies (Subtree themes).

**Theme colours on components.** A `ThemeSpec` colour reaches a component by two paths.

1. A colour prop or `ColorRef` token (`containerColor`, a `background` op) takes the `ThemeSpec` colour of that name in the surface's mode, then the catalog's `@SduiTheme` value. A `#hex` is drawn unchanged. The theme is read first, so a theme `primary` replaces the catalog's `primary` on every component that names it.
2. A component's default colours (a `Button` with no `containerColor`) come from the host's `MaterialTheme` or `DsTheme`. The runtime does not derive these from the `ThemeSpec`. The Playground preview maps each colour token onto the colour of the same name in the M3 `ColorScheme`, the M2 `Colors` and the sample `DsColors`; a host that wants the same builds its own `MaterialTheme` from the theme.

**States from checks.** A component whose `Checkable.checks` fail enters the `error` state, so the theme's `states.error` styling applies until the input is valid again ([`Checkable.checks`](../../reference/protocol/actions-and-checks.md#checkablechecks-validation-error-state)).

On the server, `SduiMessageBuilder.theme(…)` attaches a validated theme to `createSurface`. To start from design-tool tokens, see [Importing design tokens](design-tokens.md#importing-design-tokens-dtcg-agenui).

#### Guidance for agents: theme tokens

The Material 3, Material and sample catalogs quote this text in their `instructions` (`catalog-instructions.md` in each module), each with a token it declares. Only the sample catalog quotes the `variant` sentence, because only it has a component with a `variant` property:

> Style with theme tokens, never literal colors: write `{"type":"color","value":"primary"}`, not `"#6750A4"`. Leave light and dark to the host, or call `setThemeMode`. Pick a component's preset look with its `variant` property. Send a theme only in `createSurface` or with `setTheme`, never inside a component; animate only through the theme's motion section ([Theme motion](../../reference/protocol/motion.md#theme-motion-themespecmotion-rfc-0006-md-1-md-2)).

