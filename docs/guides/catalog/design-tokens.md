---
description: Turn DTCG or AGenUI design tokens into a ThemeSpec, including the export from Figma.
---

# 7. Importing design tokens

## Install

1. Nothing: `anysdui-theme-import` is a JVM tool in this repository and is not published.
2. Export your tokens as W3C Design Tokens (DTCG 2025.10) files, or as AGenUI `designTokens` JSON. The repository ships sample inputs under `anysdui-theme-import/src/test/resources/`.
3. Or export them from Figma with the plugin in `tools/figma-plugin`: `npm ci --ignore-scripts`, then `ANYSDUI_SERVER_ORIGIN=https://your-server.example npm run build` (Node 20+), and import `build/manifest.json` in Figma desktop. See [Exporting from Figma (plugin)](design-tokens.md#exporting-from-figma-plugin).

## Use

1. Convert DTCG tokens. `--dark` and `--mapping` are optional; relative paths resolve against the repository root.

    ```bash
    ./gradlew :anysdui-theme-import:run --args="dtcg --light anysdui-theme-import/src/test/resources/dtcg/light.tokens.json --dark anysdui-theme-import/src/test/resources/dtcg/dark.tokens.json --mapping anysdui-theme-import/src/test/resources/dtcg/mapping.json --out build/theme.json"
    ```

2. Or convert AGenUI tokens:

    ```bash
    ./gradlew :anysdui-theme-import:run --args="agenui --in anysdui-theme-import/src/test/resources/agenui/design-tokens.json --out build/theme.json"
    ```

3. Or run the Figma plugin on your file, save the files it shows, and convert them: `semantic.light.tokens.json` and `semantic.dark.tokens.json` (your collection's mode files) go to `--light` and `--dark`, and every other `*.tokens.json` goes to `--light` of its own run.
4. Read stderr for unmapped tokens and warnings, and the plugin's report for what the export left out.
5. Use `build/theme.json` as the `hostTheme` or the `createSurface` theme of [section 6](theming.md).

Details: [Importing design tokens](design-tokens.md#importing-design-tokens-dtcg-agenui) for the mapping rules and exit codes.

## Test

1. Run the tool's tests:

    ```bash
    ./gradlew :anysdui-theme-import:test
    ```

2. For your own tokens, the command of Use is the test: exit code 0 means the theme was written and passed the runtime's theme validation, 1 means the import or the validation reported errors, 2 means a malformed command line.

3. Run the Figma plugin's tests (they build the plugin first, with an example origin):

    ```bash
    cd tools/figma-plugin && npm ci --ignore-scripts && npm test
    ```

---

## In depth

### Importing design tokens (DTCG, AGenUI)
The `anysdui-theme-import` tool converts design tokens exported from design tools into a `ThemeSpec` JSON file. The file is validated with the same `validateThemeSpec` rules the runtime applies to the `createSurface` theme (`metadata.extensions.anysdui_theme`); the runtime additionally checks that theme against the extension file's schema where the host holds it. The tool is stricter in one case: any validation error fails the import, while the runtime, when every error is under `motion`, drops only `motion` and applies the rest of the theme. The tool reads two formats: [W3C Design Tokens](https://www.designtokens.org/TR/2025.10/format/) (DTCG Format Module 2025.10), such as Figma, Tokens Studio or Style Dictionary exports, and AGenUI `designTokens` (the JSON an AGenUI 1.5.0 host passes to `registerDefaultTheme`). It covers [RFC-0002 §9 Seq 14](../../rfc/0002-theming-styling-and-states.md#9-rollout).

```bash
# DTCG: modes come as two token sets; --dark is optional.
./gradlew :anysdui-theme-import:run --args="dtcg --light tokens/light.tokens.json --dark tokens/dark.tokens.json --mapping tokens/mapping.json --out build/theme.json"

# AGenUI designTokens
./gradlew :anysdui-theme-import:run --args="agenui --in agenui-tokens.json --out build/theme.json"
```

Relative paths resolve against the repository root. Unmapped tokens, warnings and errors go to stderr.

| Exit code | Meaning |
|---|---|
| 0 | The theme was written (or `--help` was printed). Unmapped tokens and warnings alone do not fail. |
| 1 | The import or the validation of its result reported errors, an input file is missing or not valid JSON, or `--out` could not be written. |
| 2 | The command line was malformed. |

**How DTCG tokens map.** A token's `$type` picks its `ThemeSpec` section. The type comes from the token itself, else from its alias target, else from the closest group.

| DTCG `$type` | `ThemeSpec` section | Conversion |
|---|---|---|
| `color` | `colors` | `hex`, or `srgb` components, plus `alpha`. The result is `#RRGGBB`, or `#AARRGGBB` when translucent (alpha first). Light and dark come from the two sets. |
| `typography` | `typography` | `fontSize` and `letterSpacing` convert to sp. `lineHeight` (a multiplier) is multiplied by `fontSize`. Named weights such as `bold` become numbers clamped to 100–900. |
| `fontFamily` | `fontFamilies` | Takes the first generic family in the list (`sans-serif`, `serif`, `monospace`, `cursive`, …), which is all `ThemeSpec` allows. |
| `dimension` | `shapes`, `elevation` or `spacing` | px maps 1:1 to dp, and 1rem to 16. The section comes from the first path segment: `radius`, `radii`, `shape`, `shapes`, `corner` or `borderRadius` go to `shapes`, `elevation` goes to `elevation`, and anything else to `spacing`. |
| `duration` | `motion.durations` | `{value, unit}` with `ms` or `s`, rounded to whole milliseconds, with a warning when rounding changes the value. A value outside 0–1000 ms is clamped, with a warning. See [RFC-0006](../../rfc/0006-motion-and-transitions.md) §6.7. |
| `cubicBezier` | `motion.easings` | Four numbers `[x1, y1, x2, y2]`. An x outside 0–1 or a y outside −0.5 to 1.5 is clamped, with a warning. See [RFC-0006](../../rfc/0006-motion-and-transitions.md) §6.7. |
| `transition` | `motion.defaultTransition` or `motion.components.<ComponentType>.transition` | A transition whose path ends in `default` becomes `defaultTransition`. Any other transition is reported as unmapped until the mapping file sends it to `transitions.<ComponentType>`. A transition names tokens ([RFC-0006](../../rfc/0006-motion-and-transitions.md) §6.1), so a literal `duration` or `timingFunction` becomes a token named `<name>-duration` or `<name>-easing`. An alias keeps the aliased token's name when that token is itself imported as a duration or easing; any other alias is resolved and named like a literal. Every such token counts toward the 64-per-kind cap of [RFC-0006](../../rfc/0006-motion-and-transitions.md) §6.7, and going past it fails the import with a reported validation error. `delay` is not part of `ThemeSpec`, so a delay over 0 is dropped with a warning. |

- **Other types** (`shadow`, `number`, `fontWeight`, `border`, …) are reported as unmapped. `fontWeight` and `number` tokens are still used when a typography token aliases them.
- **Other unmapped tokens.** These are also reported as unmapped:
  - a token with no resolvable `$type`;
  - a `fontFamily` token with no generic fallback;
  - a `$ref` that points into a sub-value rather than a whole token's `$value`.
- **Aliases.**
  - An alias `{group.token}`, or `$ref: "#/group/token/$value"`, becomes a `ThemeSpec` reference `{"ref": "<name>"}` when its target lands in the same section and every set holding the token aliases the same target. A set without the token does not count.
  - `fontFamilies` has no reference form, so aliases there are always inlined.
  - Any other alias is resolved to its value.
- **Alias problems.** An alias cycle or a missing target is an error. So is a `$type` that differs between the light and dark sets.
- **Self-contained sets.** Each set must be self-contained: an alias in the dark set must point at a token in the dark set.
- **Unsupported and legacy input.** `$extends` is an error, so flatten the groups before importing. So is a token that also has child tokens. Pre-2025.10 string forms (`"#RRGGBBAA"`, `"16px"`) are accepted with a warning.
- **Mode differences.** A non-colour token whose light and dark values differ keeps the light value, with a warning, because only colours carry modes in `ThemeSpec`.
- **Typography font families.** A typography `fontFamily` that names a font with no generic fallback, such as `"Inter"`, is dropped with a warning, and the rest of the token is kept.

**Token names.** By default a token is named by its path joined with `-`. Every character outside `[A-Za-z0-9_-]` becomes `_`, so `color.brand.primary` becomes `color-brand-primary`.

- A path-derived name longer than 64 characters is reported as unmapped. A name from the mapping file that is longer than 64 characters or uses other characters is an error.
- Two tokens that produce the same name in one section are an error that names both.
- A mapping file renames tokens and can move a dimension between `shapes`, `spacing` and `elevation`, and sends a transition to `transitions.<ComponentType>`. Durations and easings go to `durations.<name>` and `easings.<name>`. A section that does not fit the token's `$type` is an error, and a key that matches no token is a warning.

```json
{
  "color.brand.primary": "colors.primary",
  "size.gap.md": "spacing.md",
  "size.corner.card": "shapes.card",
  "motion.duration.short": "durations.short",
  "motion.easing.standard": "easings.standard",
  "motion.transition.button": "transitions.DsButton"
}
```

**How AGenUI tokens map.** `{"designTokens": {"<name>": {"type": "color", "light": "#…", "dark": "#…"}}}` becomes `colors`.

- AGenUI writes hex with alpha last (`#RRGGBBAA`, `#RGBA`). The tool rewrites it alpha first.
- A token whose `light` and `dark` are both missing or empty is skipped silently, whatever its `type`.
- Tokens of any other `type` are reported as unmapped, because AGenUI 1.5.0 defines only colours. A token with no `type` is read as a colour.
- Values that are not hex, such as `rgb(…)` or named colours, are reported as unmapped.
- Names such as `Color_White(E6)` are renamed to `Color_White_E6_`, with a warning. A mapping file (`{"Color_Text_Body": "colors.onSurface"}`) can rename them instead.

#### Exporting from Figma (plugin)

The Figma plugin in [`tools/figma-plugin`](https://github.com/fediim-dev/anysdui-kmp/tree/main/tools/figma-plugin) (RFC-0007 FIG-02) reads a Figma file and writes files for `anysdui-theme-import dtcg`, and exports a selected frame and the frames its prototype links reach as a flow and pushes it to a room. It is a development plugin, built from the repository. The only thing it ever writes to the file is the list mark described under [Exporting a flow](#exporting-a-flow-and-pushing-it).

What the export writes:

- **Variables**: one DTCG file per collection and mode, `<collection>.<mode>.tokens.json`; names are lower-cased, each run of other characters than `[a-z0-9]` becomes `-`, and leading and trailing `-` are trimmed. A collection with modes Light and Dark gives `semantic.light.tokens.json` and `semantic.dark.tokens.json`: pass them as `--light` and `--dark`. A collection with one mode gives one file: pass it as `--light`. In a local collection, an alias inside that collection stays a `{path}` reference; library files hold values only. An alias to another collection is written as the target's value in the mode of the same name (else the target's default mode), so each file imports on its own; the alias id is kept in `$extensions`.
- **Styles**: `styles.tokens.json` holds solid paint styles (`color`), text styles (`typography`) and shadow effects (`shadow`, which the importer reports as unmapped). Styles have no modes.
- **Components**: `figma-components.json` (version 1, RFC-0007 §4.3) for component sets.
- **Resolver**: `resolver.json` names the modes in the DTCG Resolver 2025.10 shape. The importer does not read it yet.
- **Report**: `export-report.json`, also shown in the plugin. It lists everything left out or changed:
    - left out: boolean and string variables, an easing without a cubic-bezier, a colour that is not RGB, a number or duration that is not numeric, an alias cycle or a missing alias target, an alias to a library variable without the library option, a variable with no value in the mode, a name segment DTCG forbids, a token path that clashes with a group or another token, a style whose paint is not solid or that has several paints, an effect other than a shadow, a component property of an unknown type, standalone components, library variables that are not in the file, and the files of an export step that failed;
    - dropped from a token that is still written: automatic line height (`lineHeight`) and an unknown font weight (`fontWeight`);
    - exported as written: a name the catalog cannot use, and colliding names.

    A collection whose name is empty or clashes with another, or two files with the same name, fail the whole export and no files are written.

Build and run:

1. In `tools/figma-plugin`: `npm ci --ignore-scripts`, then `ANYSDUI_SERVER_ORIGIN=https://your-server.example npm run build`. The build fails without that origin; it becomes the one domain the manifest allows (`networkAccess.allowedDomains`). Add `ANYSDUI_FIGMA_LIBRARY=1` for the library option (the manifest then also asks for the `teamlibrary` permission).
2. In Figma desktop, import `build/manifest.json` as a development plugin and run it on the file. The panel opens on the **Flow** tab at 360 x 600.
3. Open the **Tokens** tab and press **Export tokens**. Each file has **Copy**, **Download** and **Show text** (if a download is blocked, use Copy, or Show text and copy from the box). Then run `dtcg` on them as in the examples above.

The library option lists variables from libraries. It writes a library variable only when a local alias already points at it, directly or through a chain of aliases (as `library.<collection>.<mode>.tokens.json`); other library variables are listed in the report, because reading their values would mean importing them into the file.

**The push token.** Open settings with the gear in the panel header to paste, **Save** or **Clear** the token; the library checkbox is there too, in a library build. The header shows "Connected · N catalogs", "No push token" or the failure text. The plugin reads the capabilities when the panel opens and after Save, and only when a well-formed token is stored; with none, as after Clear, it sends no request and shows "No push token". The plugin holds a push token (RFC-0012 §14) for the flow push. It checks the shape (`asp_` and 43 characters), keeps it in Figma's `clientStorage` under `anysdui.pushToken`, and never shows it again, writes it into a file or posts it to its own UI. The main thread reads it for each request and sends it in one `Authorization` header to the build's origin; it is never logged, exported or put in plugin data. `clientStorage` is keyed by the plugin id, which is public, so another development plugin with the same id on the same machine can read the token. Revoke the token on the token page when you leave a machine.

##### Exporting a flow and pushing it

On the **Flow** tab, select one screen frame (a frame on a page, placed directly or inside sections) and press **Export flow**. The flow is that frame plus every top-level frame its prototype links reach (only on-click links that navigate to a screen frame; other triggers and actions are noted on their node), up to the server's `PLAYGROUND_MAX_FRAMES_PER_FLOW` (20 without capabilities). With a push token saved, the plugin first reads `GET /playground/push/capabilities`, so a component set whose name (RFC-0007 §4.3) is in the server's catalogs becomes that catalog component. With no token, or when that read fails, no catalog names are known: every set instance becomes a composite definition and one report row says "no capabilities: catalog match skipped". The plugin shows `flow.json` (the push body, `pushId` null) and `flow-report.json` for download.

| Figma | Becomes |
|---|---|
| Instance of a component set the catalog has | The catalog component; TEXT, BOOLEAN and VARIANT properties become props under their normalised names; an INSTANCE_SWAP takes the nested instance |
| Instance of a set the catalog lacks | A composite definition (one per used variant component) and an instance node; a TEXT property is a `$prop`, an INSTANCE_SWAP a `$slot`; VARIANT is not a substitution point |
| Auto-layout frame | Foundation `Column` or `Row` with spacing and alignment; `BASELINE` and wrap are reported. Its modifiers come in the order sizing, `clip`, `background`, `border`, padding, so a fill covers the padding as in Figma |
| Size | FIXED on an axis is `size` in dp; FILL on the parent's cross axis is `fillMaxWidth` or `fillMaxHeight`, on its primary axis `weight`; HUG is nothing, except in a row that is fixed or fills its parent and has no child that fills: there the row's last child keeps its natural width, and every other child that hugs its width shares what is left in proportion to its Figma width, never growing past its content (`weight` with `fill: false`; only auto-layout frames and `BasicText` share: a basic `Text`, a catalog or composite instance, and an image keep their size); a min or max is `sizeIn`. The screen frame gets `fillMaxWidth` and its fixed height is reported |
| Fill | The first visible fill, when it is solid, is a `background` modifier; when it is a gradient or image it is reported and no `background` is written, even if a later fill is solid. A variable the owning catalog declares (the `tokens` of the capabilities) is a colour reference; any other bound colour is written as its value `#AARRGGBB` (alpha first) and reported "does not declare it"; an unbound colour is written as `#AARRGGBB` and reported "not tokenised". Later fills are reported |
| Stroke | One visible solid stroke is a `border` (width and colour by the fill rule). A dash pattern, unequal side weights, a stroke aligned CENTER or OUTSIDE, and extra strokes are reported; a bound weight is written as its number |
| Radius | A uniform radius is `roundedCorner` `all`, per-corner radii are `topStart` and so on; the shape goes on `background` and `border`, and on `clip` when the frame clips its content. A radius bound to one variable is a shape token (it renders only if the app's theme declares it, else square, and the report says so). `cornerSmoothing` is reported |
| Text layer | Foundation `BasicText` with a typography reference and a colour when the catalog declares the text style's name (or the variable bound to the font size); otherwise basic `Text` with `variant` caption (font size 13 or less) or body, and the typography, colour, font, line height, letter spacing and sizing it cannot carry are reported. A text with mixed styles is `Text` variant body, and mixed colours are reported |
| Instance of a component that is not in a component set | An image; the report says "not a reusable component: make it a component set" |
| Sizing or styling changed on a catalog or composite instance | Not carried and reported: a component's styling lives in its component |
| Variable bound to a spacing, padding or size field | Written as its number and reported "no token form" |
| Auto-layout frame marked as a list | A `ChildList` template plus data when its children are instances of one catalog set; otherwise plain children, reported |
| Click on a node with a `NAVIGATE` link | A Foundation `clickable` modifier with the `anysdui.navigate` action and `targetFrameId`; a node that is not a Column, Row or Box is wrapped in a `Box` |
| Group, frame without auto-layout, vector, shape | An image (`exportAsync` PNG, or JPG when the layer has an image fill, at 2x and at most `PLAYGROUND_MAX_IMAGE_SIDE_PX` on a side), uploaded by content hash. WebP is never produced |
| Hidden layer, sticky, any other type | Reported as unmapped |
| Any other trigger or action | Noted in the row of its node, or of the layer that covers it, whatever that row's outcome |

**Marking a list.** Select one auto-layout frame: **Mark as list** appears on the Flow tab for an eligible frame, **Unmark** for a marked one. This is the only write the plugin makes: it stores the private plugin data `anysdui.list` = `1` (or removes it) on that frame. Other plugins cannot read it. A list of a set the catalog lacks is reported and exported as plain composite instances, because a composite takes only plain values.

**The report.** Every property the export reads is either carried or named in the row of its node: a value written without a token is reported "not tokenised" or "does not declare it", and sizing, strokes, effects and text properties that are not carried are listed. Every node gets one row (the panel shows `outcome · layer · detail`; `flow-report.json` also holds the frame id), with the outcome `mapped`, `expanded`, `rasterised`, `substituted` or `unmapped`, or sits under a row that covers it (a catalog instance, an expanded composite, a raster). Nothing is dropped silently.

**Pushing.** Type the room code (an editor creates the room; the code is never stored) and press **Push**. The plugin reads the capabilities again and checks the flow before it uploads anything: a component the server lacks, an image of a type or size it does not take, or images over a frame's pixel budget become a "Unavailable: <layer>" `Text` and are listed as `substituted`; a wrong format version, no `Text` component, or an exceeded frame, component, payload, composite or push cap blocks the push and disables the button. Then the images are uploaded (`PUT /playground/push/images/<sha256>`, shown as "Uploading image 3 of 7" while buttons cannot be pressed) and the flow is pushed with a `pushId` made for that export. The plugin remembers, in memory, the images one room accepted, so a repeat push of the same export to the same room uploads nothing again and is a no-op on the server; it forgets them after any push that was not applied (a refusal, a 401, a 500 or a lost connection), a failed upload or a push to another room. After a refusal the server records (a 422), the next push gets a new `pushId`; after a 401, a 500 or a lost connection it keeps the same one, because the push may have been applied. A refusal shows the server's message, its cap and the layer name of each failing node in the report, with one line next to **Push** saying how many rows there are. A room code, a number of days or a library name that is not valid is shown at its field and nothing is sent. Linking and publishing use the same room field: **Create link** (1 to 30 days, default 7; a larger number is refused at the field, and a deployment with a lower `SHARE_LINK_MAX_DAYS` shows the server's refusal, which the plugin cannot know beforehand) shows the link and its expiry date; **Publish** takes a library name and shows "Published <name> version <n>".

**What the plugin may call.** Only these five requests, from its main thread, to the one origin it was built for: `GET /playground/push/capabilities`, `PUT /playground/push/images/{sha256}`, `POST /playground/push`, `POST /playground/links`, `POST /library/flows/{name}/versions`. Each sends `redirect: "error"` and `credentials: "omit"`. Figma applies CORS to plugin requests (the page [Making network requests](https://developers.figma.com/docs/plugins/making-network-requests/) says plugins "will only be able to call APIs with `Access-Control-Allow-Origin: *`"), which is why the link and publish routes answer it ([Share links](../tools/playground.md#share-links), [Screen library](../tools/playground.md#screen-library)).

---

