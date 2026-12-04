# 3. Core Envelope Messages

All message envelopes are JSON objects containing a `version` indicator and exactly one envelope key.

## `createSurface` (Server -> Client)
Creates a new rendering viewport. Carries layout component nodes and initial data model values.

`sendDataModel` (default false) says whether the renderer attaches the surface's data model to the messages it sends the agent. The optional `components` and `dataModel` fields carry the initial component nodes and data model values. `catalogId` (the surface's default catalog) is optional in v1.0; when it is absent the surface names no default and `SurfaceState.catalogId` is null, so every component must name its own `@catalogId`. Components and function calls resolve by catalog as described in [Catalog resolution](#catalog-resolution-mig-04). The optional `metadata` object carries `extensions`, kept verbatim (`A2uiMetadata`); any other key in `metadata` is rejected.

The agent's initial theme rides `metadata.extensions.anysdui_theme` (`CreateSurface.ANYSDUI_THEME`, [RFC-0004 A.3](../../rfc/0004-a2ui-v1-conformance-and-a2a.md#a3-theme-carrier-rd-18-accepted)), a `ThemeSpec` object per [RFC-0002 §5.2](../../rfc/0002-theming-styling-and-states.md#52-themespec). `SurfaceHost` checks it with `validateThemeSpec` and caps its encoded size at `maxThemeChars` (the bounds are in [Theme on the wire](#theme-on-the-wire-rfc-0004-a3)). A host that passes the catalog's extension file (`anysdui_types.<slug>.json`) to `CatalogValidator.fromJsonString` or `fromJsonObject` has the theme also checked against that file's `$defs.ThemeSpec` after `validateThemeSpec`, in every validation mode; unknown keys stay ignored ([RFC-0006](../../rfc/0006-motion-and-transitions.md) MD-8). `setTheme` keeps only `validateThemeSpec`, so the schema check is a consistency check for agents and not a security boundary: the bounds in the table under [Theme on the wire](#theme-on-the-wire-rfc-0004-a3) are what bound both paths. A theme that is not an object, fails a check or is over the cap is dropped with a `VALIDATION_FAILED` error at `/metadata/extensions/anysdui_theme…`, in every validation mode; the surface is still created and renders with the host theme. An invalid `motion` section is the exception ([RFC-0006](../../rfc/0006-motion-and-transitions.md) MD-7): when every error lies under `/motion`, only `motion` is dropped, the rest of the theme applies, and the errors are still sent. A theme that uses `motion` declares `schemaVersion` `"1.1.0"` (MD-8; the runtime does not branch on it). Non-theme extension entries (up to `MAX_SURFACE_EXTENSIONS = 16` keys, of any value type, and `MAX_SURFACE_EXTENSION_CHARS = 4_096` characters per entry, nested at most `MAX_JSON_DEPTH = 64` levels) are kept on `SurfaceState.metadata` with the applied theme, and the object-valued ones on `SurfaceState.extensions` ([RFC-0013 §4](../../rfc/0013-spatial-computing-and-xr.md)), with `anysdui_xr_panel` (`CreateSurface.ANYSDUI_XR_PANEL`) validated by `validateXrPanelSpec` ([RFC-0013 §3](../../rfc/0013-spatial-computing-and-xr.md)) and ignored on 2D targets; extension keys the runtime does not know are otherwise uninterpreted. `themePolicy` then decides how an accepted agent theme combines with the host theme ([RFC-0002 §5.6](../../rfc/0002-theming-styling-and-states.md#56-delivery-and-precedence-of-themes)).
Component styling overrides (`ThemeSpec.components`) configure per-component property defaults, variant presets,
and state layers, evaluated across the five-layer resolution order: catalog defaults -> theme defaults -> active variant ->
state layers -> explicit node properties/modifiers ([RFC-0002 §5.3](../../rfc/0002-theming-styling-and-states.md#53-component-overrides-defaults-variants-states)).
Interactive and data model state tokens are defined by the closed `SduiState` enum (`pressed`, `hovered`, `focused`, `dragged`, `disabled`, `selected`, `checked`, `expanded`, `readOnly`, `loading`, `error`), resolving in deterministic precedence order (`selected` -> `checked` -> `expanded` -> `readOnly` -> `loading` -> `hovered` -> `focused` -> `dragged` -> `pressed` -> `error` -> `disabled`). Hover tracking is active on desktop/web targets and statically disabled on touch targets (Android/iOS) with zero listener overhead ([RFC-0002 §4.3, §5.4](../../rfc/0002-theming-styling-and-states.md#54-renderer-machinery)).

```json
{
  "version": "1.0",
  "createSurface": {
    "surfaceId": "surf_counter",
    "catalogId": "urn:anysdui:sample-designsystem:1.0.0",
    "metadata": { "extensions": { "anysdui_theme": { "mode": "dark" } } },
    "components": [
      {
        "id": "root_card",
        "component": "DsCard",
        "content": ["counter_text", "increment_btn"]
      },
      {
        "id": "counter_text",
        "component": "DsText",
        "text": { "@path": "/state/count" }
      },
      {
        "id": "increment_btn",
        "component": "DsButton",
        "onClick": { "event": { "name": "increment" } },
        "content": ["btn_label"]
      },
      {
        "id": "btn_label",
        "component": "DsText",
        "text": "Increment Count"
      }
    ],
    "dataModel": {
      "state": { "count": 0 }
    }
  }
}
```

## Theme on the wire (RFC-0004 A.3)
A theme reaches a renderer in two ways (and a third, below, for one subtree), and each carries a `ThemeSpec` object ([RFC-0002 §5.2](../../rfc/0002-theming-styling-and-states.md#52-themespec)):

- **Initial theme:** `createSurface.metadata.extensions.anysdui_theme`, as described under [`createSurface`](#createsurface-server-client).
- **Later changes:** the agent-only renderer functions `setTheme` and `setThemeMode`, sent with [`callRendererFunction`](#callrendererfunction-server-client) and answered with `rendererFunctionResponse`.

| Function | Arguments | Answer on failure |
|---|---|---|
| `setTheme` | `theme` (required, a `ThemeSpec` object), `surfaceId` (optional; when absent the call targets one of the host's surfaces, so name it when the host has several) | `INVALID_FUNCTION_CALL` when `themePolicy` is `HOST_ONLY` (checked before the handler reads any argument; on a host that holds the catalog, an argument of a refused kind is answered first by the host, see [`callRendererFunction`](#callrendererfunction-server-client)); otherwise when `theme` nests deeper than 64 levels or is over `maxThemeChars` (both checked before the surface; the depth first, because measuring a deeper theme as text recurses), is missing or not an object, fails `validateThemeSpec` outside `/motion` (the message names the first validation error; errors only under `/motion` drop `motion` alone, the call succeeds and a diagnostic is reported) or cannot be decoded (the message is the decoder's, cut to 512 characters and `…` like every handler's text), or the surface is unknown |
| `setThemeMode` | `mode` (required: `light`, `dark` or `system`), `surfaceId` (optional, as for `setTheme`) | `INVALID_FUNCTION_CALL` for `HOST_ONLY` (checked before the handler reads any argument, as for `setTheme`), a missing or unknown `mode` (the message repeats at most 64 characters and `…` of it), or an unknown surface |

What `HOST_ONLY` answers, and how each policy combines an accepted theme with the host theme, is in [Renderer themePolicy for agent theme calls](themes-and-states.md#renderer-themepolicy-for-agent-theme-calls).

Agent themes are bounded as follows (every row applies on both paths; all but the first are `validateThemeSpec` checks):

| Bound | Limit |
|---|---|
| Encoded size | 65 536 UTF-16 characters (`SurfaceHost.maxThemeChars`, default `DEFAULT_MAX_THEME_CHARS`). Over the cap, a `createSurface` theme is dropped with `VALIDATION_FAILED` and a `setTheme` call fails with `INVALID_FUNCTION_CALL`; the transport's own payload limit, if any (below), still applies. A `SurfaceState` fed without a host runs the same size check and validation on a `createSurface` theme (its `maxThemeChars` constructor parameter, the same default): a failing theme is dropped with a diagnostic and no `error` message; such a state has no `themePolicy`, so a theme that passes is merged as under `MERGE`, and locking the theme needs a `SurfaceHost` |
| Tokens per kind (`colors`, `typography`, `fontFamilies`, `shapes`, `spacing`, `elevation`) | 256 |
| Token names | 1–64 characters of `A–Z`, `a–z`, `0–9`, `_`, `-` |
| Aliases (`{"ref": …}`) | 8 hops; cycles rejected. A cycle of up to 8 tokens gets one cycle error, however many tokens reach it; a chain that passes 8 hops before it closes gets a hop-limit error for each token it starts from, bounded by the errors-per-theme row below. No chain runs through a token with an invalid name |
| Colors | `#RRGGBB`, or 8 hex digits read alpha first (`#AARRGGBB`) |
| Font families | Generic family names from an allowlist, never URLs |
| `components` | 64 entries, 32 modifier ops per style block |
| `states` keys | `hovered`, `focused`, `pressed`, `dragged`, `selected`, `error`, `disabled` |
| `motion` durations | integers, 0–1 000 ms; decoding clamps (a host theme is never validated), reading the number as a decimal before narrowing it |
| `motion` tokens per kind (`durations`, `easings`, `springs`), `motion.components` | 64 each; aliases 8 hops, cycles rejected per kind, and a cycle across the host and agent themes is caught by the resolvers |
| `motion` easings | exactly 4 numbers; `x1`, `x2` in 0–1, `y1`, `y2` in −0.5–1.5 |
| `motion` springs | `dampingRatio` 0.5–1.0, `stiffness` 200–10 000, both required |
| `motion` presets | 1–3 distinct presets per `enter` or `exit`; `slide` `distance` 0–1; `scale` `from` (enter) or `to` (exit) 0.5–1.0; no repetition, delay or keyframes, and an unknown key anywhere inside `motion` drops `motion` |
| Validation errors per theme | 100 (`MAX_THEME_SPEC_ERRORS`), counted separately for the theme and for `motion` (a second 100 plus one at `…/motion`), then one more at the theme's path that says how many there were and how many are omitted |
| A theme's name or value echoed in an error's `message` or `path` | 64 UTF-16 characters plus `…`, control characters and line separators replaced. The cut counts characters, not bytes. In a `path` the cut name is then escaped (RFC 6901), so its segment is at most twice that |

**A subtree theme (`ThemeScope`).** The compose-foundation component `ThemeScope` (`theme`, a `ThemeSpec` object; `child`, one component id) themes its child apart from the rest of the surface. Its `theme` gets the same nesting, `maxThemeChars`, object and `checkThemeSpec` bounds as the `createSurface` theme, and obeys `themePolicy`: under `HOST_ONLY` it is ignored. Under `MERGE` and `AGENT_WINS` alike it is merged over the enclosing theme. `motion` is dropped. A `ThemeScope` is checked once per surface for as long as the same theme instance is sent, however many template rows hold it, and rows share one merged theme; a `ThemeScope` nested inside 8 others is refused like a failing theme. A surface also holds at most 64 merged theme layers from `ThemeScope`s at once (a child shared by several parents places one `ThemeScope` under many enclosing layers); one that would build another is refused like a failing theme, with one diagnostic per surface. A theme that fails is not applied: the child renders under the enclosing theme, one renderer diagnostic is reported and no error goes to the agent. A STRICT host also checks every `ThemeSpec` property of a component with `validateThemeSpec` when it ingests the tree, and refuses the component (`VALIDATION_FAILED` at `/components/<index>/theme…`) on a failure, `motion` included; a LENIENT host does not, so the renderer's check above is the one that applies. Under LENIENT a non-object `theme` decodes to an empty theme, as for any `JsonObject` parameter, so it changes nothing.

The check against the catalog extension file's schema is not a row of this table and does not apply to `setTheme`.

Over `WebSocketTransport`, every inbound message is also bounded by the C6 transport limits (by default 1 MB frame, 256 KB payload; see [Transport Security & Frame Limits](transport-security.md)); other `SduiTransport` implementations set their own.

## Catalog resolution (MIG-04)
A surface may mix components from several catalogs. Each component and each function call resolves its catalog as RFC-0004 A.4 specifies:

1. its own `@catalogId` wins;
2. otherwise the surface's default, `createSurface.catalogId`, applies;
3. otherwise it is an error. There is no fallback, and a component is never routed by its name.

Only catalogs the host holds resolve: the validator's `supportedCatalogIds`, which are the ids the client advertises in `hello`. A component carries `@catalogId` as a top-level key:
```json
{ "id": "chart", "component": "LineChart", "@catalogId": "urn:example:charts:1.0.0", "data": { "@path": "/series" } }
```

A function call inside a component value resolves by its own `catalogId`, then the surface default, and never by the enclosing component's catalog. Its name must be a UAX #31 identifier and is checked against that catalog's `functions`: `formatString` too, unless the catalog declares no functions at all. `@index` is the one function no catalog declares, so a call to it with no `catalogId` needs no catalog. A literal argument of a declared type (`string`, `number`, `integer`, `boolean`) that does not fit it is refused, naming the argument. A call in an object or array inside a component's untyped array property is checked like any other.

A component that does not resolve fails validation at `/components/<i>/@catalogId` (a call fails at the call's own path plus `/catalogId`):

| Case | Message |
|---|---|
| The id is not held | `Catalog not found: <id>. Catalog '<id>' is not supported by surface '<surfaceId>'.` (both phrasings, which upstream's cases expect) (also when the surface default is not held, or when the catalog is built for another protocol version than `1.0`, which a `CompositeCatalogValidator` holds out and says so) |
| No id and no surface default | `Component '<id>' names no catalogId and surface '<surfaceId>' has no default catalogId.` |
| `catalogId` is not a string | `catalogId must be a string` |

A component whose resolved catalog does not declare its name is `Unknown component: '<name>'`, even when another held catalog declares it. The renderer (`CompositeCatalogRenderer`) resolves the same way and draws an unresolvable node as the unknown-component placeholder: a zero-size node, with the text `Unknown component: <name> (id: <id>)` in the diagnostics and sent to the agent as `UNKNOWN_COMPONENT_TYPE` (see [Render-time reports](#render-time-reports)). A host with no validator does not check catalogs at ingress.

**`Surface` is reserved.** `createSurface` implicitly creates a `Surface` container whose child is `root`. It is never stored in `SurfaceState.components`. A component of type `Surface` is rejected at ingress, and a catalog that defines `Surface` fails to load (`CatalogValidator.fromJsonObject` throws). So does a catalog in which a component's local `$ref`s through `$defs` return to a definition already followed, or follow more than 64 definitions in a row: the `IllegalArgumentException` names the component and the definition, each cut to 64 characters. A catalog document that nests arrays and objects deeper than 64 levels (`MAX_JSON_DEPTH`) is refused with an `IllegalArgumentException` as well, by `CatalogValidator.fromJsonString` before it parses the text; that message names no component and no definition. So is a catalog whose components make the loader read more than 65,536 entries out of `$defs`: one per local `$ref` link followed, plus the properties, `required` names and `enum` values of every definition read on the way, counted again for every component and `allOf` item that reaches it (what a component or an `allOf` item holds itself is read once and is not counted); the message names the component, cut to 64 characters. A `$ref` the loader follows there (a component's, an `allOf` item's, a definition's) may be at most 1,024 characters: a definition's own `$ref` is scanned again on every re-read, which that count charges as one entry whatever its length; the message names the component and the first 64 characters of the reference. A property name or `required` name the loader reads out of a definition there may be at most 256 characters: it is inserted again on every re-read, which that count charges as one entry; the message names the component and the first 64 characters of the name. Names a component or an `allOf` item holds itself are read once and are not bounded. Any `$ref` value of the document longer than 1,024 characters is refused as well, followed or not: a property's own, one in a property's schema or in a `$defs` entry only a property reaches, one in a function's argument schema, and one inside `default`, `examples` or `const` data. Validation therefore never scans a long reference per component or per value; that message gives the first 64 characters of the reference.

**Composition rules.** A catalog component may declare `allowedParents` and `allowedChildren`. The validator checks the edges inside one message: `ChildList` ids and a template's `componentId`, `Child` and `ComponentId` properties, plus the node `root` under the implicit `Surface`. Edges to components from earlier messages are not checked, so these rules are a correctness aid for agents, not an isolation boundary a host can rely on. Each (parent, child, rule) failure is reported once, echoed ids and type names longer than 64 characters are cut, and after 100 distinct failures the rest share one `VALIDATION_FAILED` error at `/components` ("Further composition errors omitted after the first 100."); in LENIENT mode every offending child is still replaced. A violation is an `error` with its own code, still carrying `surfaceId` and `path`:
- `UNALLOWED_PARENT` at `/components/<child>`: `Component '<child>' (<Type>) cannot be placed under parent '<parent>' (<ParentType>). Allowed parents: ['A', 'B'].` For `root` the parent is `'Surface' (Surface)`.
- `UNALLOWED_CHILD` at `/components/<parent>/<slot>` (`/<index>` of the child when the slot is a list): `Container '<parent>' <Type> cannot contain child '<child>' <ChildType>. Allowed children: <A, B>.`

A validator error names an object or array it was given by its kind (`an object`, `an array`) and repeats at most 64 characters and `…` of a primitive, in quotes when it is a string, so a short value reads as it always did (`got: "x"`, `got: 12`); a property key, a token, an op `type`, a function name and the type names of a composition error are cut the same way. A `CompositeCatalogValidator` refuses a member whose `catalogId` is blank (`IllegalArgumentException`): it resolves an agent's `""` against several catalogs. A lone `CatalogValidator` with no `catalogId` still loads, with the id `""`.

Both messages, and the error for a value outside a property's `enum`, repeat at most 16 names of the catalog's list, each cut to 64 characters plus `…` with control characters replaced, then `and N more`. The messages for an unknown color, typography or icon token repeat the declared tokens the same way, as `Declared tokens: [a, b, … and N more]`, and cut the catalog id to 64 characters.

LENIENT mode replaces the offending child with a placeholder.

**Error lists are bounded.** The catalog validators collect at most 100 errors for one component and list at most 256 for one message; a last error, at the component's path or at `/components`, counts the rest. The `/components` error counts the errors listed for the components past the 256th, a component's own count error being one of them. A path in a kept error is cut to its first 256 characters plus `…` (255 when the 256th is the first half of a surrogate pair or the `~` that opens an escape); an unknown-property error keeps its whole path, because it holds the key, which its message already repeats whole. Errors equal once their paths are cut are listed once. Modifier ops past the 32nd are not checked. `ModelSourceGuard` stays within the same bound: the catalog validator's errors followed by the guard's own list at most 256, and one last error counts the rest, including what the validator had counted. A component with more than 100 errors is replaced with the placeholder in LENIENT mode: it is never kept with only the collected errors repaired. Each component is repaired from its own errors, so the message bound does not change what LENIENT renders.

**A `DynamicString` literal is a string.** A property typed `DynamicString` that holds a number, a boolean or null is `VALIDATION_FAILED` at the property (detail `type_mismatch`, "Property '<name>' expects a string, got <kind>") on every validating host: STRICT, the default, refuses the message and LENIENT, an explicit opt-in, replaces the component with its placeholder. A literal in a call into another catalog is judged by that catalog.

**Reference cycles at render time.** A `Child`, `ChildList` or template id that is already on the render path from `root` is not rendered again: the renderer reports a cycle through `SduiDiagnostics` and to the agent as `CYCLIC_REFERENCE`, and draws the error component for it instead of recursing, or a zero-size node when the host gave no error component (`RenderScope.RenderChildren`; the basic-catalog `Tabs` renders `tabs[].child` through `RenderScope.RenderChild`, which a hand-written renderer must also use for ids outside a slot). The log line is written at most once per composition pass of the surface, for the first offending placement, while every offending placement draws its error component; a later pass that adds a new offending placement reports again; a `Modal`'s body is drawn in a dialog and is a pass of its own. The guard tracks only the current path; a child shared by several parents is rendered once per parent, and the render budget below bounds the total. A STRICT host with a validator also rejects a cycle at ingress ([Ingress integrity](#ingress-integrity)); on every other host this guard is the only cycle check.

**Depth at render time.** A child or template that would render more than 50 levels below `root` (`SurfaceHost.MAX_NESTING_DEPTH`; a chain of 51 components is drawn) is not rendered: the renderer reports it through `SduiDiagnostics` and draws the error component for it. Like the cycle, it is reported at most once per composition pass of the surface, naming the first child past the limit; each such child still draws its error component. This holds for every surface, however its components arrived, as long as a renderer draws children through `RenderScope.RenderChildren` or `RenderScope.RenderChild`; a hand-written renderer that calls `renderer.Render` on a child skips this limit and the cycle guard. A template at the limit draws the error component even when its list is empty. A chain at the limit (50 basic-catalog `Column` and `Card` containers and a `Text`) is composed, measured and laid out with its leaf drawn by `NestingDepthRenderTest` on the JVM (JBR 21) and on Wasm in ChromeHeadless 155, on macOS x86_64; it has not been run on iOS, in another browser, or on Kotlin/JS (where the test bundle cannot draw).

**Readiness at render time.** A renderer can report a component as not ready (`CatalogRenderer.isReady`; a generated renderer does so for a parameter marked `@SduiReadyWhenResolved` while its property resolves to no value or JSON `null`). Such a component is not rendered: the surface's loading slot is drawn in its place, or nothing when the host gave `SduiSurface` none, and the question is asked again when the values it read change. There is no time limit and no failed state: a value that never arrives (a literal `null`, a path nothing writes, a call that failed) keeps the component in the loading slot; the slot receives the component id, so an app can time out itself. A hand-written renderer that calls `renderer.Render` on a child skips this gate too, so the child is rendered with its missing value; draw children through `RenderScope.RenderChildren` or `RenderScope.RenderChild`. This readiness is not the `loading` state a component's own `loading` property drives.

**Render budget.** One composition of a surface holds at most 5,000 component placements (`SurfaceHost.MAX_RENDERED_COMPONENTS`). A message can ask for far more placements than it has components: a component that lists the next one twice, 20 levels deep, is 21 components and about two million placements, and nested templates multiply their row counts.

| What | Counts |
|---|---|
| The root | one placement |
| Each child rendered through `RenderScope.RenderChildren` or `RenderScope.RenderChild`, also when it draws the missing, cycle or depth placeholder | one placement each time it is rendered (per reference, also twice from one parent) |
| Each template row | one placement; a row of a lazily drawn template `List` holds it only while the row is composed |
| A template slot's own missing, cycle or depth placeholder, and the budget placeholder | none |

The placement past the budget is not rendered: the renderer reports it through `SduiDiagnostics` and draws the error component for it, and the rest of that id array or template list is not composed. In a lazily drawn template `List` the rest is not skipped: every refused visible row draws the budget placeholder, and a lazy list lists at most 5,000 rows. The report is at most one line per composition pass, not one per refused child: the first refusal reports, and a release re-arms the report for the next newly refused placement. No `error` message is sent to the agent. Placements are granted in composition order: on a first render the content dropped is the content rendered last, and after an update it is whatever is composed last, which can be a list that grew while later content keeps its placements. A refused placement is composed when another one leaves the composition, for example when a list shrinks. The budget belongs to one `SduiSurface` composition of a surface and is the same on every host and in both validation modes.

**The cost of one placement**. The budget counts placements; these bounds limit what each one can ask for.

| What | Bound | Past it |
|---|---|---|
| Entries of an id array (`children`) | the first 5,001 are read, per placement and pass | an id further on is not placed; an entry that is not an id takes no placement |
| A string a component reads through its scope (`RenderScope.resolveValue`, `string`, `bindValue`): a literal, a data-model value, a call result; and a check's `message` | 64,000 characters, the limit of a `formatString` result | no value (`null`, so the renderer's fallback applies); a check shows its other message, else `Invalid value` |
| Rules in a `checks` array | 32 | none is evaluated: the component is in error with `Invalid value` |
| `tabs` of the foundation and basic `Tabs`, `options` of the foundation `ChoicePicker` (the basic `ChoicePicker` already drew 200) | the first 200 are read and drawn, per placement and pass; each drawn tab or option resolves its title or label once per composition, so a bound label follows the data model | the rest are left out, with one diagnostic per count; no `error` to the agent; STRICT and LENIENT behave the same |
| Ops of a `modifier` array | 33 are decoded: the 32 that are applied, and one that shows the list is over | the rest of the list is not read, so a malformed op there is no failure; the one diagnostic of the 32-op cap is reported |
| What a basic container reads to stretch its children | the first 5,001 entries of its `children`, `child` or `content` slot; a depth walk of 65,536 values, where each property object it reads (a theme style block too, even an empty one) and each entry it walks counts as one | past the walk the container counts as deep: a deeper container that its parent does not stretch draws `stretch` as start |
| A bound path, as written and as resolved (in a template row a relative path is under the row's item, an absolute path is the root) | 1,024 characters and 50 `/` | no value; a template renders no row; a two-way binding is read-only |
| A component name and an id in the default placeholders and in the missing-template message | 64 characters, control characters replaced | cut, with `…` |

The string, the path and the checks bound each report a diagnostic with the limit and the surface, never the content, and not again while the diagnostics remember it (the last 64 distinct once-only messages of the process). A value over a bound is no value wherever it is read through the scope or a path, so `not` of a bound over-long string is true; a literal written as an argument inside a call is passed to the function whole. The bound is on each string a placement reads, not on their sum: a component that reads a label, a value and a check message can lay out three such strings. One composition therefore lays out at most 5,000 × 64,000 characters for each string its components read, whatever the frame limit is. An input does not write an edit that takes its text over 64,000 characters: the field keeps what the user typed, and the stored text stays. A string the agent stored over the bound shows as an empty input, and the user's first edit replaces it. An object-form action context value over the bound is left out of the action; the array form sends the stored value whole.

A component a theme override applies to is not copied for a placement: its own properties are read over the theme's, so resolving it costs the same whatever the number of its properties, unless a renderer walks them all. `formatString` of a bound object or array writes its text entry by entry and stops once it is past the string bound, cutting a single key, string or number that is itself over it, so a value far over the bound is not turned into text first; the result is no value, as before. Where such a text is an argument of a call or an entry of an array, the whole evaluation stops with no value and a diagnostic, and an agent function is not called with it. The bound is checked again after each key, so a key never leads on to its value, and the text of one `formatString` is at most 448,100 characters, since a key or string within the bound is written whole, escaped. A `checks` array is evaluated by `RenderScope.checkResults` at 96 evaluations at most per call (32 rules, each with a value, a `min` and a `max`), each evaluation within its own 1,000 steps, and a basic `TextField` calls it 5 times per placement and pass (`ChecksCostTest`): the cost is a constant, stated here and not bound further.

Not bound: what a renderer reads from the node itself and not through the scope, which a generated renderer does for a parameter of type `JsonArray`, `JsonObject` or `JsonElement`, so a renderer of your own bounds those reads itself, as the `Tabs` and `ChoicePicker` above do for theirs; a list or an object read through `resolveValue`; a `StringList` two-way binding; and the message of the exception a renderer throws. A write has no path-length bound, so a value stored under keys that add up to more than 1,024 characters is not read by rendering.

A component sent again in `updateComponents` with the same content keeps the node the surface holds: it is compared once, when the message is applied, and its placements are not composed again.

A hand-written renderer that calls `renderer.Render` on a child skips the budget, like the two guards above. One that loops over `RenderScope.RenderChild` is counted, but the call does not tell the caller it was refused, so each refused call draws its own placeholder; such a renderer should bound its loop, or keep the ids in a slot that `RenderChildren(node, prop)` reads.

**Protocol versions.** A multi-catalog validator (`CompositeCatalogValidator`, or `CatalogRegistration.toValidator` with more than one registration) refuses any catalog that declares a `protocolVersion` other than exactly `1.0` (so `v1.0` is refused too): `Protocol version mismatch: cannot mix catalog '<id>' (<declared>) with surface version 1.0.` A catalog that declares no version is not checked. A single catalog is never checked, so one v0.9 catalog is accepted on its own (ledger `mig04-protocol-version-334`). A `createSurface` whose `catalogId` is outside a validator's non-empty `supportedCatalogIds` is refused and creates no surface (`CATALOG_ERROR`, on the wire `CATALOG_NOT_FOUND`, "Catalog not found: <id>"); a host with no validator checks nothing.

**Authoring edges.** The Playground editor, the Playground server and the server AI pipeline act as the agent. They stamp an `@catalogId` on each component that their default catalog does not declare, using the first registered catalog that does (see [architecture](../../get-started/how-it-works.md)). The Playground editor also stamps each component it creates with the catalog it was created in, stamps a built-in template when it is loaded, and keeps the stamps it receives. For the components left unstamped, the editor's active catalog travels on `updateLayout` and wins a name several catalogs share (`updateLayout.catalogId`).

## Ingress integrity
`SurfaceHost.apply` checks each `createSurface`, `updateComponents` and `updateDataModel` before it changes a surface. A rejected message changes nothing. A message applied with `SurfaceHost.apply(message, ValidationConfig)` is judged as on a STRICT host, whatever the host's mode, with only its flagged topology rules relaxed ([DEVIATIONS §15](https://github.com/fediim-dev/anysdui-kmp/blob/main/contract/DEVIATIONS.md#15-per-call-validationconfig-1581)). On a host given a turn signal, a dangling child alone does not reject a message while the turn is open (a message applied with a `ValidationConfig` is judged by its flags instead and is not deferred by the turn); when the turn ends, each surface still holding one is reported, and the message is not undone ("Open turn" below).

**Wire codes.** The `Error` column below is the code the host keeps in process (`SurfaceHost.emittedErrors`); the frame the agent receives carries the stable spec's code: `SURFACE_NOT_FOUND`, `DUPLICATE_COMPONENT_ID`, `DANGLING_REFERENCE` and `ORPHANED_COMPONENT` are `INTEGRITY_ERROR`; `CIRCULAR_REFERENCE` and `SELF_REFERENCE` are `RECURSION_LIMIT_EXCEEDED`; `CATALOG_ERROR` and a catalog that does not resolve for a component or call are `CATALOG_NOT_FOUND` (no `path`); a data-model write the model refuses (`data_write_rejected`) is `DATA_ERROR` (no `path`); every other code is unchanged. A value nested past the data model's limit stays `VALIDATION_FAILED`. The change is breaking for an agent that read the fine codes.

| Rule | Runs on | Error | Outcome |
|---|---|---|---|
| A `createSurface` for a held `surfaceId` | every host | `INTEGRITY_ERROR` | rejected; the first surface is kept |
| Update to a surface that was never created or is deleted | every host | `SURFACE_NOT_FOUND` | nothing to apply |
| Depth: JSON nesting past 50 levels counted from the message (47 for a component, its own object included), or a chain of component references more than 50 levels below the root, which is 51 components (`SurfaceHost.MAX_NESTING_DEPTH`) | every host | `RECURSION_LIMIT_EXCEEDED` | rejected |
| The same component id twice in one message | every host | `DUPLICATE_COMPONENT_ID` | STRICT rejects; LENIENT keeps the last one |
| A component id that is not a UAX #31 identifier (`_` or an `XID_Start` character, then `XID_Continue` characters, judged by code point) | STRICT hosts | `VALIDATION_FAILED` at `/components/<i>/id` | rejected |
| An `updateDataModel.path` that is not RFC 6901 syntax | STRICT hosts | `VALIDATION_FAILED` at `/path` | rejected |
| A `@path` binding in a component value that uses `~` other than as `~0` or `~1` (message "Invalid path syntax") | hosts with a validator | `VALIDATION_FAILED` at the binding | rejected |
| A component that names itself, a cycle ("Circular reference detected"), or a child slot naming a component that is neither on the surface nor in the message ("references non-existent component … in field '<path>'"; a slot inside an array item counts, such as `tabs[].child` of the basic catalog) | STRICT hosts with a validator, and any validating host for a call with a `ValidationConfig` | `SELF_REFERENCE`, `CIRCULAR_REFERENCE`, `DANGLING_REFERENCE` | rejected; a dangling child alone is accepted while a signalled turn is open ("Open turn" below). A message applied with a `ValidationConfig` is judged by `allowDanglingReferences`, and an open turn does not defer it |
| A component in the message that is not reachable from the root; a text in a property typed `Dynamic*` that equals its id is not a reference | STRICT hosts with a validator, and any validating host for a call with a `ValidationConfig` | `ORPHANED_COMPONENT` | rejected; with a `ValidationConfig`, every component of the surface the root does not reach is judged, unless `allowOrphanComponents` is set |
| A `createSurface` when the host already holds `maxSurfaces` surfaces | every host unless built with `SurfaceHostLimits()` | `SURFACE_LIMIT_EXCEEDED` | rejected |
| A message carrying more than `maxComponentsPerSurface` components, or whose ids merged over the surface's would exceed it | every host unless built with `SurfaceHostLimits()` | `VALIDATION_FAILED` at `/components` | rejected |
| A `createSurface.dataModel` over `maxDataModelBytes` (compact JSON, UTF-8 bytes, counted without encoding and stopping at the first byte past the limit; a lone surrogate counts 3 bytes) | every host unless built with `SurfaceHostLimits()` | `VALIDATION_FAILED` at `/dataModel` | rejected |
| A property value that does not match the catalog-scoped leaf `$defs` it reaches (a local `#/$defs/<Name>` object definition: `enum`, `const`, `pattern`, `minimum`, `required`, `items`, `oneOf`, `unevaluatedProperties`) | hosts with a validator | `VALIDATION_FAILED` (`invalid_value`) at the property: "Invalid value for property '<name>': does not match its catalog definition" | as for an invalid enum value; bounded per message, and a value past the bound fails closed ([DEVIATIONS §18](https://github.com/fediim-dev/anysdui-kmp/blob/main/contract/DEVIATIONS.md#18-catalog-loading-1577)) |
| A `createSurface.metadata.extensions` key that is not a UAX #31 identifier or starts with `@`, for example `a2ui:experimental` | every host | `VALIDATION_FAILED` at `/metadata/extensions/<key>` | STRICT: rejected; LENIENT: applied, reported |
| A component `metadata` that is not an object of `extensions`, or whose extensions hold more than 16 entries, a key that is not a UAX #31 identifier or starts with `@`, or an entry over 4096 characters or nested past 64 levels, in `createSurface.components` or `updateComponents` | every host | `VALIDATION_FAILED` at `/components/<i>/metadata…` (one per message, the first fault) | STRICT: rejected; LENIENT: applied without that `metadata`, reported |
| An `updateDataModel` that would add more than 100 000 list items in one write (see "Refused writes" under `updateDataModel` below) | every host | `VALIDATION_FAILED` at `/path` | rejected |
| An `updateDataModel.path` of more than 50 segments (see "Refused writes" under `updateDataModel` below) | every host | `VALIDATION_FAILED` at `/path` | rejected |
| An `updateDataModel` whose path segments plus the levels its value nests exceed 50 (see "Refused writes" under `updateDataModel` below) | every host | `VALIDATION_FAILED` at `/path` | rejected |
| A `createSurface.dataModel` that nests objects and lists deeper than 50 levels (see "Refused writes" under `updateDataModel` below) | every host | `VALIDATION_FAILED` at `/dataModel` | surface created with an empty data model |

A duplicate `createSurface` was reported as `DUPLICATE_SURFACE_ID`; A2UI v1.0 names it a state integrity error, `INTEGRITY_ERROR`, and the code changed with no release between. The agent SDK's `AgentMessageValidator` predicts the same code.

The three `SurfaceHostLimits` rows apply to every host by default through `SurfaceHostLimits.DEFAULT` (200 components, 16 surfaces, 256 KB); `SurfaceHostLimits()` turns them off and is unsafe for an untrusted agent. They run after the surface-id checks (`INTEGRITY_ERROR`, `SURFACE_NOT_FOUND`) and before the per-message walks and validation; `SurfaceHostLimits.A2A` is `DEFAULT` plus the RFC-0004 B.8 repaint cap of 10 a second. A host built with `SurfaceHostLimits()` is not bounded by them. Components are bounded by count, not by bytes: each can be one whole message, so a surface can hold about 200 times the message cap, the accepted bound (RFC-0004 B.8).

**Repaint rate.** A fourth limit, `maxRepaintsPerSecond`, throttles what a surface publishes to Compose, not what the host applies. Every `updateComponents` and `updateDataModel` is still applied when `SurfaceHost.apply` returns, in order, and the ingress rules and limits above judge that applied state. A surface publishes its tree (`components`, `rootComponentId`) and its data model (`dataModel.root`, and so every render read, action context, check and `a2aDataModels`) at most n times a second: the first change after a quiet window is published at once (the leading edge), the changes of the next `ceil(1000 / n)` ms are published together when the window ends (the trailing edge, with no further message needed), and the window then stays open while changes keep coming. A burst of messages therefore recomposes at most n times a second, and a change that is reverted inside one window writes nothing. Because the shown state trails the applied one by up to one window, code that reads `SurfaceState.components` or `dataModel` right after `apply` on a throttled host sees the published state. A scope that is cancelled publishes at once. `createSurface`, themes, display mode and `deleteSurface` are not throttled (a new surface's first update waits for its window); the churn of surfaces created and deleted is bounded by the stream message rate (RFC-0004 B.8, at most 100 messages a second), not by `maxRepaintsPerSecond`. A host whose coroutine scope is cancelled stops throttling and reports one diagnostic per surface. **`callRendererFunction` is another exception:** the first path its arguments read publishes the target surface's staged data-model writes (not its staged components), so the call sees every earlier envelope of the batch; a call that reads no path publishes nothing. An agent that alternates `updateDataModel` with a path-reading `callRendererFunction` can therefore force a publish per pair, bounded by the stream message rate (RFC-0004 B.8, at most 100 messages a second, so about 50 publishes a second), not by `maxRepaintsPerSecond`. **Local writes are an exception:** a component's own write (`RenderScope.writeScoped`, a two-way binding, `DataModel.set` / `trySet`) is shown at once and publishes the staged agent model writes with it, so with concurrent user input an agent write can reach the screen sooner than n a second, and a staged component change can briefly show with a newer model.

The graph is the surface's components overlaid with the message, so a STRICT validating host accepts an incremental `updateComponents` only when it leaves no dangling child and carries no unreachable component: send a parent together with its new children. A component already on the surface that an update detaches stays there, unrendered, and is no error, because A2UI has no component delete; a message applied with a `ValidationConfig` is the exception, and reports it (the message reads "Component '<id>' is not reachable from '<root>'") unless `allowOrphanComponents` is set. The self-reference, cycle and dangling rules read the child slots a catalog declares at a component's top level (`ChildList`, `Child`, `ComponentId`), so a cycle held only in a nested slot such as `tabs[].child` is left to the render-time guard. Reachability and chain length follow every value that names a component, so a nested slot counts there. A message that would leave a surface with no `root` is reported as `Missing root component: …` on a STRICT host unless it allows the first component as the root; a LENIENT host, an explicit opt-in, holds the components until a `root` arrives. A component with two or more validation errors also gets one summary `VALIDATION_FAILED` at `/components/<i>` ("Component '<id>' (<Type>) has <n> validation errors") after the validator's own errors; the validator's output is unchanged.

**Open turn.** `SurfaceHost.beginTurn()` and `endTurn()` tell a host when the agent's turn is open; `A2aTransport` calls them through its `onTurnStart` and `onTurnEnd` callbacks (`TurnEnded` is the session's last event of a turn, whatever ended it). Only a STRICT host with a validator acts on them, and only `DANGLING_REFERENCE` is relaxed: a child sent before its parent is still `ORPHANED_COMPONENT`, and self-reference, cycle, depth, duplicate and id rules are unchanged. While the turn is open a missing child is pending (loading slot, or the placeholder). `endTurn` reports one `DANGLING_REFERENCE` per surface the turn touched that still holds a child that is not on it. Nothing is rolled back: the parent stays, the missing child draws the "Missing component reference" placeholder, and a child sent in a later turn still attaches. The error goes to `emittedErrors` and the transport; over A2A it stays local. After a turn ends, every missing child on that host draws the placeholder, including one in a nested slot such as `tabs[].child` that the dangling rule never read, with no error naming it. A turn that never ends keeps the child pending. A message applied with a `ValidationConfig` is not deferred by an open turn: its flags decide, and `endTurn` still reports per the host's own mode. A host given no signal, a LENIENT host and a host with no validator behave as before.

**Not arrived yet.** The rules above are unchanged: a STRICT validating host still rejects a message that leaves a dangling child, so a parent must be sent together with its children there. That includes every A2A host, which must be STRICT, unless it is given a turn signal ("Open turn" above), which lets a child arrive later in the same turn. A child id that is not on the surface can still reach a renderer: on a host that does not validate or is LENIENT, on a `SurfaceState` with no host, and in a nested slot such as `tabs[].child` on any host. There it is treated as pending for as long as it is absent. When the host gave `SduiSurface` a loading slot, the slot is drawn in the child's place and the child is drawn once it arrives; with no loading slot the "Missing component reference" placeholder is drawn, as before. Data that arrives later is always legal: an `updateDataModel` can follow its components on every host.

Each rule reports at most one error per message. An error lists at most 8 offending ids, each cut to 64 characters with control characters replaced, and counts the rest. The codes other than `VALIDATION_FAILED` use the surface error shape (`code`, `message`, `surfaceId`). A sender can run the same rules before it sends: `isComponentIdentifier`, `strictMessageErrors` and `strictGraphErrors` return what a STRICT host would report (`strictMessageErrors` does not cover the component-`metadata` rule above). The server's AI pipeline and the A2A agent's emission gate do (see [A2A 1.0 agent binding](transport-security.md#a2a-10-agent-binding)). The Playground server applies the message rules (ids, duplicates, JSON depth) to `updateLayout`. It applies the graph rules to what it relays, not to what it stores: a paired client is sent only the components the root reaches, and none for a revision in which those have a graph fault (see Playground editor revisions, acks and resync).

The chain rule rejects early what it can see. It skips a back edge (a back edge adds no level), so it can undercount a chain that runs through a reference cycle, and it does not see a child slot that an agent theme adds to a component. The bound that holds for every surface is at render time: nothing a renderer draws through `RenderScope` renders more than 50 levels below the root (see [Catalog resolution](#catalog-resolution-mig-04), "Depth at render time"). The number of placements is likewise bounded at render time, not at ingress: no ingress rule limits how often a shared child or a template row is placed ("Render budget" in the same section).

## `updateDataModel` (Server -> Client)
Writes one value into the client data store, triggering reactive recomposition of any component bound to that path:
```json
{
  "version": "1.0",
  "updateDataModel": {
    "surfaceId": "surf_counter",
    "path": "/state/count",
    "value": 1
  }
}
```

One message carries exactly one path — A2UI v1.0 defines no batch form, so several paths mean several messages, applied in arrival order.

`path` is an RFC 6901 JSON Pointer. A STRICT host rejects a `path` that is not pointer syntax (it must be empty or start with `/`, with `~` only as `~0` or `~1`) with `VALIDATION_FAILED` at `/path` (the message starts "Invalid path syntax"); a LENIENT host applies it as before. On every host, an `updateDataModel` for a surface that does not exist is reported as `SURFACE_NOT_FOUND`; a STRICT host checks the path first, so a malformed path for an unknown surface reports only `VALIDATION_FAILED` (see [Ingress integrity](#ingress-integrity)). `path` is optional and defaults to `/`, which addresses the **entire** data model — a value written there replaces it wholesale rather than merging:
```json
{
  "version": "1.0",
  "updateDataModel": {
    "surfaceId": "surf_counter",
    "value": { "state": { "count": 0 } }
  }
}
```

**Refused writes.** On every host, STRICT or LENIENT, the data model refuses six kinds of write, changes nothing, and the host answers with a `VALIDATION_FAILED` error at `/path`. A host with `SurfaceHostLimits.maxDataModelBytes` (set by default) refuses one more the same way (the size is counted as compact JSON in UTF-8 bytes without encoding it, and a lone surrogate counts 3 bytes, as the JS, Wasm and native encoders write it; the JVM encoder writes 1, so a model with lone surrogates is refused up to 2 bytes each earlier there): an `updateDataModel` that would leave the surface's data model over the limit, unless it makes an already over-limit model smaller (a component's own write is not judged, so user input can pass the limit). The six kinds refused everywhere:

- a path that continues through a string, number or boolean, for example `/user/name/first` when `/user/name` is `"Ada"` (message: `Cannot set path …`);
- a segment under an existing list that is not a canonical index — digits only, no leading zero, no sign — for example `/items/01` or `/items/first` (message: `non-numeric segment …`), or an index too large to address (`Cannot set path …`);
- a write that would add more than 100 000 list items, counted over every list it pads or creates on its path, for example `/items/2000000000` or `/a/60000/60000`; it is refused before anything is allocated (message: `Cannot set path …: the write would add more than 100000 list items`). A `null` value adds nothing and is not counted;
- a write that would create a list item above index 10 000, for example `/items/10001` or `/fresh/10001/name`; an item that already exists is written at any index, and a `null` is not counted (message: `Cannot set path …: a list index above 10000`). This is upstream's limit at the pin;
- a path of more than 50 segments, for any value including `null`; it is refused before the path is followed (message: `Cannot set path …: it has more than 50 segments`). For a component's own write the count is over the resolved path, so a relative path in a deeply nested template row, which carries the row's prefix, has fewer segments left for its own path. The limit was 128 until the data model depth bounds, then 64 until the `@path`/`@call` re-pin, which took upstream's 50;
- a value that nests objects and lists deeper than the path leaves of 50 levels: the path's segments plus the levels the value nests (a string, number or boolean nests none, `{}` and `[]` one) may be at most 50 (message: `Cannot set path …: Global recursion limit exceeded, the value would nest the data model deeper than 50 levels`). A value written at the root counts with no segments. One level is kept for what the write adds beside the value: the object a root value that is no object is wrapped in, and the empty items a final index pads before it. That rule is exact: with a path of exactly 50 segments a string, number or boolean is refused only where its final segment pads, that is under an existing list at an index above its size (item 1 of a two-item list and the index that appends are written, index size + 1 is refused), and under a list the write creates (the path left the tree above, or the last level is a `null`) at a segment that parses as a number above 0, `05` and `+5` included. A numeric segment under an existing object is a key and pads nothing; a `null` is not affected. So a write into a data model within 64 levels leaves no value under more than 50 objects and lists, within the 64 a frame may have; a tree at that depth is read, compared and printed on a 256 KB stack.

The path is decoded and the value's depth is checked before the data model's write lock is taken; the padding check at 50 segments needs the held tree, so it runs under the lock. The path's length has no limit of its own: it is part of the message, which the transport bounds (by default 256 KB of payload on `WebSocketTransport`, 256 KiB per message over A2A; other `SduiTransport` implementations set their own). A refused write does not touch the held tree. The bound is on writes and on the data model a `createSurface` carries: one that nests deeper than 50 levels is not installed, the surface is created with an empty data model, and the agent gets `VALIDATION_FAILED` at `/dataModel` in every validation mode, with or without limits. `SurfaceState.apply` makes the check, so a surface applied without a host drops it too and reports one diagnostic. `DataModel.reset` and the constructor still take a host's own tree.

A missing key, an index past the end of a list (within the bounds above) and an explicit `null` on the way are not refused: the write creates the objects and lists it needs. The count reads every later segment that parses as a non-negative number as an index, so under a list the write itself creates, a negative segment followed by a far index (`/fresh/-1/100000`) is refused too, although nothing would be padded. A trailing slash is ignored, so `/foo/` is `/foo`. A component's own write to a bound path follows the same rules: a refused one is dropped with no `error` frame. Inputs and `Model3D`'s camera write-back report one diagnostic for it, and `Model3D` sends no `updateDataModel` for a value it did not store. A component's write is refused, with no diagnostic, for the empty path, `/` and `@index`: for `@index` both as written after any leading slashes (`//@index`) and as the path decodes, so `@index/` and `/@index/` are refused as well. Inside a template row the bound path `/global/` is `/global`, so a write there replaces that whole object.

An explicit `null` **deletes** the key at `path` rather than storing a null. At an index of a list it does not remove the item: the slot holds `null` and the later items keep their indices; past the end of the list it changes nothing. To remove an item, send the list again:
```json
{
  "version": "1.0",
  "updateDataModel": {
    "surfaceId": "surf_counter",
    "path": "/state/count",
    "value": null
  }
}
```

## `action` (Client -> Server)
Sent on user interactions. Packages the declared context bindings so the server can evaluate changes. An action is **fire-and-forget**: nothing correlates a reply to it, and the agent answers, if at all, with ordinary messages such as `updateDataModel`. `userMessage` is the component's `action.event.userMessage` after binding resolution, omitted when the event declares none or it resolves to nothing. An event with no `name` (no key, `null`, or a JSON-null or array action), or with a `userMessage` that resolves to something other than a string, is not sent: the agent gets one `error` with code `INVALID_ACTION` and the `surfaceId`, and a local function that throws in an action sends one `EXECUTION_ERROR` the same way; `metadata.extensions` is optional, and the renderer sets it with `RenderScope.action(…, metadata = …)`: a copy of the value, checked as a component's `metadata` is (a fault throws `IllegalArgumentException` when `action` is called and nothing is sent), set on `event` actions only.
```json
{
  "version": "1.0",
  "action": {
    "name": "increment",
    "surfaceId": "surf_counter",
    "sourceComponentId": "increment_btn",
    "timestamp": "2026-07-15T00:26:00Z",
    "context": {
      "count": 0
    },
    "userMessage": "Incremented the counter"
  }
}
```

## `callRendererFunction` (Server -> Client)
Asks the renderer to run one of its registered functions (e.g. `setThemeMode`) for the agent. `functionCallId` and `callFunction` sit inside the payload, and `callFunction.catalogId` is required on this message. An optional `surfaceId` names the surface whose data model the call's `@path` arguments read; without it they read an empty model ([usage](../../guides/client/multiple-catalogs.md#calling-a-renderer-function-with-a-surface)):
```json
{
  "version": "1.0",
  "callRendererFunction": {
    "functionCallId": "fc_1",
    "callFunction": {
      "@call": "setThemeMode",
      "catalogId": "urn:anysdui:sample-designsystem:1.0.0",
      "args": { "mode": "dark" }
    }
  }
}
```

The renderer answers every call with a `rendererFunctionResponse` carrying the same `functionCallId` (below). When the host has a validator and `callFunction.catalogId` is not one of its `supportedCatalogIds`, the answer is `rendererFunctionResponse.error{code: "INVALID_FUNCTION_CALL", message: "Catalog not found: <id>"}`, as the stable spec says (RFC-0004 A.4 as amended); no top-level `error` is sent and `SurfaceHost.emittedErrors` stays empty. A host with no validator, or one whose validator declares no catalog ids, does not check the catalog.

The agent may call a function only when both of these allow it (RFC-0004 A.5):
- the function registry (`CallableFrom`): the function is registered and is not `rendererOnly`;
- the catalog the call names, when the host's validator holds function metadata for it (a `CatalogValidator` loaded from catalog JSON with a non-empty `functions` map, also inside a `CompositeCatalogValidator` or a `ModelSourceGuard`): the catalog declares the function, and not as `rendererOnly`. An absent `allowedCallers` means `rendererOnly`.

The catalog can narrow what the registry allows and never widens it. `allowedCallers` is read only from the catalogs of the host's validator, never from anything the agent sent, such as an inline catalog in `createSurface`. A host without function metadata for the named catalog has the registry as its only boundary. An unregistered function, or one the named catalog does not declare, is answered with `error{code: "INVALID_FUNCTION_CALL", message: "Function not found: <name>"}`, a `rendererOnly` one with `"Function '<name>' cannot be called by agent (allowedCallers is rendererOnly)."`, a function that throws with `EXECUTION_ERROR` and "An error occurred during function execution. " followed by its message (the whole text is cut to 513 characters), and, where the host holds the catalog, a catalog whose declared `protocolVersion` is not the message's with `"Catalog '<id>' protocol version '<version>' does not match message protocol version '1.0'."` (the compare is exact, so `v1.0` does not equal `1.0`; an undeclared version is unchecked) and an argument whose kind the function's declared argument schema refuses with `"Invalid argument '<path>' for function '<name>': expected <types>, got <kind>."` (the handler does not run). The kind check reads only `type` (a string, or a union array) through `properties`: `string`, `boolean` and `null` refuse an object or array; `number` and `integer` refuse a non-null value that is not written as a JSON number (text that is, such as `"5"`, passes; `integer` also refuses `1.5`); `object` and `array` refuse any other kind. `required`, `$ref`, `enum`, `items` and undeclared keys are not checked, and the message never repeats an agent value. After the boundary and user-activation checks, and before the kind check, the arguments are evaluated together, so a `{"@path"}` reads the data model of the `surfaceId` surface, and three more answers are `INVALID_FUNCTION_CALL` without running the handler: `"Surface not found: <id>"` (no held surface has the id), `"Surface '<id>' does not share its data model (sendDataModel is false)."` (an argument read a path of a surface created with `sendDataModel` false; a call that reads no path runs) and `"Arguments of '<name>' could not be evaluated."` (the evaluation stopped on a limit, one step budget for the whole call, or an error, or the evaluated arguments are over 1 MB as compact JSON; the text repeats no value). The checks run in that order, and the kind check above sees the evaluated arguments. On a `HOST_ONLY` host `setTheme` and `setThemeMode` skip this step and get their one fixed reply (after the kind check on the raw arguments, on a host that holds the catalog). These answered failures are reported to `SduiDiagnostics`, never to `SurfaceHost.emittedErrors`. Envelopes of one batch are applied in arrival order: the arguments see every earlier envelope, a throttled host first publishing the target surface's staged data writes (see "Repaint rate"), and the handler runs asynchronously, so it does not hold the envelopes after the call.

The generated catalogs declare each function's boundary as the v1.0 `allowedCallers` (omitted for the default `rendererOnly`, except beside `requiresUserActivation: true`, where a2ui-agent-sdk 0.9.0 needs it written) and `requiresUserActivation` (true for `openUrl`). The renderer reads both: a function that requires a user activation is never run for the agent, which gets `INVALID_FUNCTION_CALL` ("Function '<name>' requires user activation context to execute.", the text upstream's conformance suite expects), and it runs or is routed only from a [user-activated action](actions-and-checks.md#running-a-renderer-function-from-an-action). `openUrl` is `rendererOnly` and requires a user activation in the registry, as in the catalogs: the agent cannot call it. It accepts `http` and `https` URLs only. Built-in agent functions include `setTheme` (updating a surface's active `ThemeSpec`) and `setThemeMode` (updating the mode override to `"light"`, `"dark"`, or `"system"`); both are subject to the host's `themePolicy` and fail under `HOST_ONLY` (see [Renderer themePolicy for agent theme calls](themes-and-states.md#renderer-themepolicy-for-agent-theme-calls)); their arguments and bounds are in [Theme on the wire](#theme-on-the-wire-rfc-0004-a3). Server code builds this message with `Catalog.callRendererFunction(call, args)`. The boundary covers every call evaluated for the arguments, not only the outer `callFunction`: a nested `{"@call"}` and a `${...}` template part meet the same checks (`rendererOnly`, a required user activation, and a `catalogId` the host does not hold, which is `Catalog not found`), and the first refusal is answered `INVALID_FUNCTION_CALL` before any `EXECUTION_ERROR`; nothing the arguments call runs once one is refused. A host registers a function that takes a template with `FunctionRegistry.register(function, templateArgs)`: an argument of a declared name whose sent value is a string literal reaches the function interpolated, as a `formatString` literal is, on the agent path (outer and nested), in a user-activated action and in a surface binding, each under that path's caller checks. A value read from a path or returned by a call is never interpolated, so data cannot read other data.

## `rendererFunctionResponse` (Client -> Server)
Answers a `callRendererFunction`. The body carries `value` **or** `error{code, message}`, never both and never neither; a `null` result is sent as an explicit `"value": null`:
```json
{
  "version": "1.0",
  "rendererFunctionResponse": {
    "functionCallId": "fc_1",
    "value": { "status": "ok" }
  }
}
```
```json
{
  "version": "1.0",
  "rendererFunctionResponse": {
    "functionCallId": "fc_2",
    "error": {
      "code": "INVALID_FUNCTION_CALL",
      "message": "Function not found: unknownFunc"
    }
  }
}
```

## `callAgentFunction` (Client -> Server)
Asks the agent to run an agent-side function for a surface. `callFunction.catalogId` is optional in this direction:
```json
{
  "version": "1.0",
  "callAgentFunction": {
    "surfaceId": "surf_counter",
    "functionCallId": "agent_call_0",
    "callFunction": {
      "@call": "lookupAddress",
      "args": { "postcode": "SW1A 1AA" }
    }
  }
}
```

The runtime sends it through `SurfaceHost.callAgentFunction(surfaceId, call, args, catalogId, timeoutMs = 10_000, functionCallId = null)`, which returns a `Deferred<FunctionResult>` (RFC-0004 A.5):

- an id names at most one pending call host-wide: the runtime generates `agent_call_<n>` and skips ids that are held, and a `functionCallId` the caller gives that is pending on any surface is refused with `DUPLICATE`;
- at most 16 calls per surface are in flight; an identical call (same surface, function, catalog and arguments) already in flight shares its result, and no second message is sent, unless the caller does not share, as an action never does;
- local failures are `FunctionResult.Failure` with `TIMEOUT` (after `timeoutMs`), `CALL_LIMIT_EXCEEDED`, `SURFACE_DELETED` (the surface is deleted first; only that surface's calls fail), `SURFACE_NOT_FOUND`, `CANCELLED` (the surface's calls were cancelled, or the host's scope ended with the call in flight), `DISPOSED` (the call was made after the scope ended), `NO_LISTENER` (the host has no transport; nothing is sent) and `DUPLICATE`.

### Automatic routing of bound functions (RFC-0004 A.4, A.5)

A function call bound in the UI — in a component property, a check `condition`, an action `functionCall`, an `event.context` value or `event.userMessage` — is sent to the agent as `callAgentFunction` when the renderer does not implement the name (it is not an expression function, a check function or a function in the host's registry) and no held catalog refuses it:

- a held catalog or the registry that declares it `agentOnly` makes the call refused, also when the renderer implements it (below);
- a catalog that declares it with `requiresUserActivation: true` makes the call refused unless it is bound in a user-activated action.

A name no held catalog declares is sent too (spec "Function Location Resolution & Fallback Routing"). A host that validates has already refused an undeclared name when the message arrived, so this reaches a host with no validator or none that holds function metadata. A `@` name is never sent: an unknown one is an `EXPRESSION_ERROR`. A function in a `formatString` template part is never sent: it reports one `EXPRESSION_ERROR` naming it and renders as empty text.

A refused call is not sent and has no value. In a binding it stops the evaluation and is reported once per binding as `EXPRESSION_ERROR` ("Function '<name>' requires user activation; it was not sent." or "... cannot be called by renderer (allowedCallers is agentOnly)."). In an action `functionCall` or `event` entry it sends the agent one `EXPRESSION_ERROR` and nothing runs; a missing user activation says "Function '<name>' requires a user activation; nothing ran.", once per surface and function name.

The arguments of a routed call are parsed against the declaration's `args` schema when there is one: a value must have the JSON type the schema names (a number is not a `string`), `required` and `additionalProperties: false` are enforced, and defaults are applied, nested ones included. A number with no JSON form (`NaN`, an infinity), arguments over 1 MiB and any mismatch refuse the call with an `EXPRESSION_ERROR` "Validation failed for function '<name>'" that repeats no argument value. An argument that is itself a routed call is resolved first: the outer call is sent only once every nested call has answered, and with a nested call pending or failed it is not sent.

A failed routed call is reported to the agent once, as an `EXPRESSION_ERROR` that carries the `functionCallId` and the agent's message (cut at 512 characters); a timeout is reported the same way. A call that has no id (no transport, the call limit, a duplicate id) is a surface `EXPRESSION_ERROR`. A cancelled call, a call on a deleted surface and a call after the host's scope ended report nothing. Once the host calls `registerMcpDataFunctions()`, two shipped functions route: `callMcpTool` and `transformData` of the [MCP catalog](../../guides/catalogs/mcp.md#the-mcp-catalog), which declares them and the renderer does not implement them; `split`, `regexCapture` and `updateDataModel` are then local. With `FunctionRegistry.default()` alone, all five MCP functions route.

| Bound in | While the call is pending | On an answer | On a failure |
|---|---|---|---|
| A component property | No value before the first answer; afterwards the previous answer | The answer; the component recomposes | No value; one error |
| A check: its `condition`, or a call it evaluates in its arguments | The check does not fail: it passes, and a Button it gates stays enabled until the agent answers | A `condition` that is itself the routed call passes only on boolean `true`; a check function is evaluated on the answer | The check fails; one error |
| An `event.context` value or `event.userMessage` | The event waits: entries resolve one after another, in declared order, then the `userMessage`, and the event is sent once every one has settled | Used by this invocation; the call is never shared and never read from the cache | One error; later entries are not evaluated and the event is not sent |
| An action `functionCall` | The action waits; sibling arguments of one call (keys of `args` or entries of a list) are sent together, a nested call is awaited before the function that holds it runs | The value goes to the function that holds the call; the call is never shared and never read from the cache | One error; the rest of the action does not run and its earlier effects stay |

A property such as `enabled` bound to a routed call has no value before the first answer, after a failure, and when the binding is refused at the limit below; the component's own default then applies. While a call with changed arguments is pending it keeps the previous answer. A check passes while its call waits, as the blueprint says (a rule that waits does not fail), and fails once the call failed or was refused; it also fails when a limit or an error stops an expression it evaluates. A Button disables itself only when a check fails, so a Button gated by a check on a routed call is clickable until the agent answers. A failing check marks the component as in error (see [`Checkable.checks`](actions-and-checks.md#checkablechecks-validation-error-state)); a Button also disables.

A property or check calls again only when its evaluated arguments change, when the surface is created again, or when its binding was given back (see Limits) and is read again, for example on a tab that is shown again; an answered or failed call is not repeated by the binding that made it. A call that was cancelled while the surface stays live clears the binding, so its next read calls again. A binding is one placement's reader: a new binding after a failure calls again, and the same binding does not. The previous answer is kept per binding: the call as written, in its template item, read by one placement reader. That holds for every component in a row, including basic-catalog components: a routed call in a row component's `accessibility`, `value` or checks is one binding per row. A settled answer is also kept in a cache of the surface, at most 256 entries, the oldest evicted first, an entry only when its arguments and answer come to 64 KiB or less; a binding that starts a call the cache holds takes the answer and sends nothing. Two bindings with the same call in flight together share one call, and so do a property and a check.

Limits:

- A surface keeps at most 256 bindings at a time (a call as written, in one template item, by one placement; a check counts separately from a property). A further binding has no value and sends nothing while the surface is full; a check on it fails; it is asked for again once a binding has been given back. A binding is held by the component placement or template row that reads it, whenever it reads it (while it composes, or later), and is given back, with its answer, once no holder is left. A holder lets go of all its bindings when it leaves the composition. When `updateComponents` changes its component (another component name or other properties; the same content sent again changes nothing), or a row gets another index or item path, it lets go of the bindings it does not read again in that pass; one read only after the pass is given back and has no value until the agent answers a new call or the cache holds the answer. An answer still on its way to a binding that was given back is dropped. Kept until the surface is created again: a binding first read by host code through the surface's own scope, outside any component, and one read through a component that has already left. A binding read through a component between a composition pass of it that was discarded and its next pass can be kept in the same way. The first refusal is reported as one diagnostic. An action reads no binding: its calls are not held.
- A superseded call is not cancelled. It holds one of the 16 slots until it is answered or times out, so fast changes against a slow agent can reach the cap. A binding whose latest call is refused at the cap has no value until its arguments change. A template list with more than 16 distinct routed calls leaves the excess without a value.
- A call starts when the binding is first read during composition, so a composition pass that is later discarded can still send one; when that pass was a component's first, the pass that replaces it can send the call again.
- The reactive errors of a surface are remembered up to 64 distinct ones (per surface, placement, code and message) for the host's lifetime; then one `EXPRESSION_ERROR` notice per surface says that further ones are not reported. The errors of routed calls and of actions are not part of that count.
- An action or event continues on the thread that completes its call, not necessarily the one that started it; one with no routed call runs and sends on the caller's thread.
- On A2A a routed call carries the data model of every `sendDataModel` surface, like any other renderer message, and a call from the first render during a streaming turn queues behind that turn and can time out before it is sent.

## `agentFunctionResponse` (Server -> Client)
Answers a `callAgentFunction`, with the same `value` xor `error` body as `rendererFunctionResponse`. A response whose `functionCallId` is not pending (unknown, already answered or timed out) is dropped and reported to `SduiDiagnostics`; nothing is sent back.
```json
{
  "version": "1.0",
  "agentFunctionResponse": {
    "functionCallId": "agent_call_0",
    "value": { "street": "Downing Street" }
  }
}
```

**The playground server** (`Main.kt`) dispatches only `action`. It logs and ignores every other inbound message and never closes the session for one: an inbound `callAgentFunction` gets no answer, so the renderer's call ends with its local `TIMEOUT` after 10 s, and the `rendererFunctionResponse` that answers each `setTheme` broadcast is logged and dropped. A frame the server cannot decode, including one carrying a removed July key, is logged and dropped too, since A2UI v1.0 has no server-to-client `error`.

## `error` (Client -> Server)
Reports a renderer-side failure. **This direction is one-way**: A2UI v1.0 defines no server-to-client `error`, so a server that cannot serve a request closes the transport with a reason code or replies in-band instead.

`surfaceId` and `functionCallId` are mutually exclusive — an error belongs to a surface or to a function call, never both:
```json
{
  "version": "1.0",
  "error": {
    "code": "MALFORMED_FRAME",
    "message": "Could not parse message",
    "surfaceId": "surf_counter"
  }
}
```

An error carries `functionCallId` only when no `rendererFunctionResponse` can be formed or none is sent: a frame that fails to decode but whose `functionCallId` is still readable. A `callRendererFunction` body with a readable string `functionCallId` gets `INVALID_FUNCTION_CALL`; an `agentFunctionResponse` body or a stale top-level `functionCallId` gets `MALFORMED_FRAME`. An unheld `catalogId` is not an error frame: it is answered in `rendererFunctionResponse.error` (see [`callRendererFunction`](#callrendererfunction-server-client)). A fault in a `createSurface`, `updateComponents`, `updateDataModel` or `deleteSurface` body is `VALIDATION_FAILED` with the body's `surfaceId` (`""` when it has none) and a `path` relative to the body, such as `/surfaceId`; any other undecodable frame is `MALFORMED_FRAME`. An error never carries `path` together with `functionCallId`, and never a validation code (`VALIDATION_FAILED`, `UNALLOWED_PARENT`, `UNALLOWED_CHILD`) with `functionCallId`:
```json
{
  "version": "1.0",
  "error": {
    "code": "INVALID_FUNCTION_CALL",
    "message": "callRendererFunction missing required 'callFunction'",
    "functionCallId": "fc_2"
  }
}
```

`VALIDATION_FAILED`, `UNALLOWED_PARENT` and `UNALLOWED_CHILD` additionally require `path`, a JSON Pointer to the field that failed (RFC 6901: a key's `~` is written `~0` and its `/` is written `~1`, so a key `a/b` is the segment `a~1b`):
```json
{
  "version": "1.0",
  "error": {
    "code": "VALIDATION_FAILED",
    "message": "Expected stringOrPath, got integer",
    "surfaceId": "surf_counter",
    "path": "/components/0/text"
  }
}
```

The composition codes `UNALLOWED_PARENT` and `UNALLOWED_CHILD` have the same shape (`A2uiError.Validation` with a `code`; see [Catalog resolution](#catalog-resolution-mig-04)):
```json
{
  "version": "1.0",
  "error": {
    "code": "UNALLOWED_PARENT",
    "message": "Component 'invalid_header' (ColumnHeader) cannot be placed under parent 'root' (Row). Allowed parents: ['Column'].",
    "surfaceId": "surf_counter",
    "path": "/components/1"
  }
}
```

The ingress integrity codes `INTEGRITY_ERROR`, `SURFACE_NOT_FOUND`, `RECURSION_LIMIT_EXCEEDED`, `DUPLICATE_COMPONENT_ID`, `SELF_REFERENCE`, `CIRCULAR_REFERENCE`, `DANGLING_REFERENCE` and `ORPHANED_COMPONENT` use the first shape above (`A2uiError.Surface`): they name the offending ids in `message` and carry no `path`. `SURFACE_LIMIT_EXCEEDED` uses the same shape, with the refused surface in `surfaceId`. So do `EXPRESSION_ERROR` and `CATALOG_ERROR`, sent once per surface and message while the renderer evaluates a dynamic value: a function refused its arguments (`regex` with a rejected pattern, whose message names the token such as `UNSUPPORTED_SYNTAX` or `ADJACENT_OVERLAP`, never the pattern; `and` or `or` with fewer than two values, `openUrl` with anything but an http or https URL), or a call resolved to no catalog (it names one the renderer does not hold, or names none and the surface has no default `catalogId`; a nested call does not inherit its parent's catalog). The evaluation stops with no value. Used as a value, the five check functions `required`, `regex`, `length`, `numeric` and `email` return the ValidationResult `{"valid": <bool>}`.

### Render-time reports

Three things the renderer finds while it draws, or while it runs an action, are sent to the agent as `A2uiError.Surface` messages, and are not kept in `SurfaceHost.emittedErrors`:

- `UNKNOWN_COMPONENT_TYPE`: the surface draws a component whose type no held catalog renders. The message is `Unknown component: <name> (id: <id>)`, with the name and the id cut to 64 characters.
- `CYCLIC_REFERENCE`: the surface draws a component that is its own ancestor. The message names the cycle, with at most a few ids, each cut to 64 characters.
- `EXPRESSION_ERROR`: a function call was refused (a missing user activation, or `agentOnly`), or an action or event failed (see the `callAgentFunction` section).

Each is sent once per surface, code and message, whether or not a host hook (`unknownComponent`, `errorComponent`) draws the node. A host keeps one ledger for these three, apart from the one for evaluation failures: at most 64 distinct sends, then one `EXPRESSION_ERROR` notice per surface, for the host's lifetime. A flood of unknown components can use it up, and a long-lived host then sends no new report of these kinds. The cycle and activation-refusal diagnostics still log; the unknown-type line is logged only when the ledger admits a send. An evaluation failure is never silenced by it.

In process, `A2uiError.Validation.detailCode` classifies some validation errors as `missing_field`, `type_mismatch`, `invalid_value`, `data_write_rejected` or `catalog_unresolved`: a missing or mistyped `id` or `component`, an unknown component, a missing required property, an invalid enum value, the id and pointer syntax rules of [Ingress integrity](#ingress-integrity), and (`data_write_rejected`) an `updateDataModel` whose path is a well-formed pointer that the data model refused to write, and (`catalog_unresolved`) a catalog that is not held, has no default or is another version. It is never written as such: `catalog_unresolved` goes out as `CATALOG_NOT_FOUND` and `data_write_rejected` as `DATA_ERROR`, both without a `path`, and the other codes as `VALIDATION_FAILED`, because the v1.0 schema closes this error at `code`, `message`, `surfaceId` and `path`; a decoded error has it null.

## Envelope errors
Decoding fails with a `SerializationException` using upstream's texts: `Missing required version field`, `Unsupported protocol version '<v>'`, `Message contains multiple conflicting update actions`, `action '<key>' is not supported in protocol version 1.0` (an unknown or removed payload key) and `surfaceId must be a string` and `missing required 'surfaceId'` (a `createSurface`, `updateComponents`, `updateDataModel` or `deleteSurface` body without one). The first, the last and the new one throw its subtype `A2uiDecodeException`, which also carries the field's JSON Pointer and a detail code (`/version` with `missing_field`, `/<payload key>/surfaceId` with `missing_field` or `type_mismatch`). A key v1.0 removed is rejected, never dropped (see [Migration notes](#migration-notes-rfc-0004-a2)). The envelope errors listed here, and the unexpected-key errors of the function-call messages, repeat at most 64 characters of a value or key the sender wrote, with control characters replaced (an object or an array is named by its kind, `an object` or `an array`, and never repeated), and list at most 8 unexpected keys followed by the count of the rest. An error the serialization library writes for a message body (an unknown key in `createSurface`, for example) is rethrown as a `SerializationException` with at most 256 characters of its message on one line and without its cause, which holds the text whole. The decode errors of `DimenRef`, `ShapeRef`, `ElevationRef` and `BrushRef` repeat at most 64 characters of the sender's value, and name only the kind of an object or an array. These host errors cut ids as the envelope errors do: a catalog-resolution error, `Catalog not found`, `Function not found` and the `CALL_LIMIT_EXCEEDED` and `SURFACE_DELETED` failures repeat at most 64 characters of a surface, catalog or component id or a function name. The diagnostics line of an emitted error or a failed `callRendererFunction` repeats at most 512 characters of its message, on one line; the error sent to the agent is whole, except that a handler's exception text in a failed `callRendererFunction` is sent at most 512 characters long too. Every diagnostics line (`SduiDiagnostics.report`) is at most 1,024 characters and one line. `SurfaceHost.emittedErrors` keeps a path longer than 256 characters cut (never inside an escape), while the error sent to the agent keeps it whole.

## Migration notes (RFC-0004 A.2)
The stable v1.0 re-pin moved the pin from the release candidate to the stable v1.0 specification, a second hard break on the version string. Peers must send `"1.0"` in every envelope `version` and in the `a2uiRendererCapabilities` key. `"v1.0"` is refused with the decode text `Unsupported protocol version 'v1.0'. Only '1.0' is supported.` The extension URI `https://a2ui.org/a2a-extension/a2ui/v1.0` is unchanged.

MIG-03 moved the envelope from the July 2026 draft to the A2UI v1.0 as a hard break: no deprecation cycle, no binary bridges and no transition window on the wire. Old and new peers cannot talk, so clients and servers upgrade together. The break ships in the same pre-1.0 minor version as MIG-06.

Wire, before and after:

| July 2026 draft | v1.0 |
|---|---|
| `hello` with top-level `a2uiVersion` and `supportedCatalogIds` | `hello` with `a2uiRendererCapabilities: {"1.0": {supportedCatalogIds}}`; `assetFormats` unchanged |
| `callFunction` with sibling `functionCallId` and `wantResponse` | `callRendererFunction{functionCallId, callFunction{@call, catalogId, args}}`, always answered, except an unresolvable `catalogId` |
| `functionResponse{functionCallId, call, value}` | `rendererFunctionResponse{functionCallId, value}` or `{functionCallId, error{code, message}}` |
| Failed agent call reported as `error{functionCallId}` | `rendererFunctionResponse.error`; `error{functionCallId}` only for an undecodable frame or an unresolvable `catalogId` |
| `action` with `wantResponse` / `actionId`; `actionResponse` with sibling `actionId` | Fire-and-forget `action` (plus `userMessage`, `metadata`); the agent replies with ordinary messages such as `updateDataModel` |
| Component `event.wantResponse` / `event.responsePath` | Removed; `event.userMessage` added |
| (none) | `callAgentFunction` / `agentFunctionResponse` for renderer-to-agent calls |
| `createSurface.catalogId` required | Optional; `createSurface.metadata` added |
| `createSurface.surfaceProperties.theme` | `createSurface.metadata.extensions.anysdui_theme`; `surfaceProperties` itself is removed |
| Agent card A2UI extension `params` wrapped as `{"1.0": {supportedCatalogIds, acceptsInlineCatalogs}}` | `params` is the `"1.0"` object itself, flat, as the A2UI extension spec says; the reader still accepts the wrapped form |
| A2UI inputs of a turn whose message has no `a2uiRendererCapabilities["1.0"]` naming a registered catalog were run | Not run: the reply is text only (the capabilities are read from `message.metadata`, then from each A2UI part's `metadata`) |

Every removed key is rejected, never dropped: decoding fails with an error naming it, which the client reports as `MALFORMED_FRAME` (`INVALID_FUNCTION_CALL` for a `callRendererFunction`, `VALIDATION_FAILED` for a surface body) and the server logs.

Kotlin (`anysdui-protocol`, `anysdui-runtime`), removed and replacement:

| Removed | Replacement |
|---|---|
| `CallFunction` | `CallRendererFunction(functionCallId, FunctionInvocation(call, catalogId, args))` |
| `FunctionResponse` | `RendererFunctionResponse(functionCallId, FunctionResult)` |
| `ActionResponse`, `ActionResult` | None for actions; `FunctionResult.Value` / `Failure` carry function results |
| `Action.wantResponse`, `Action.actionId` | `Action.userMessage`, `Action.metadata` |
| `ComponentAction.Event.wantResponse`, `.responsePath` | `ComponentAction.Event.userMessage` |
| `A2uiMessageSerializer.KEY_ACTION_RESPONSE`, `KEY_FUNCTION_RESPONSE`, `KEY_ACTION_ID`, `KEY_WANT_RESPONSE` | `KEY_CALL_RENDERER_FUNCTION`, `KEY_AGENT_FUNCTION_RESPONSE`, `KEY_CALL_AGENT_FUNCTION`, `KEY_RENDERER_FUNCTION_RESPONSE` (`KEY_CALL_FUNCTION` is now only the nested key) |
| `SurfaceHost.registerPendingAction`, `completeActionResponse`, `dispatchActionEvent` | `SurfaceHost.callAgentFunction` for calls that need an answer |
| `SurfaceHost.handleCallFunction` | `SurfaceHost.apply(CallRendererFunction(...))` |
| `SurfaceState.nextActionId` | None |
| `CreateSurface.catalogId: String`, `SurfaceState.catalogId: String` | `String?`; since MIG-04 `SurfaceState.catalogId` is observable, with a private setter, and follows each `createSurface` |
| `SduiValidator.validateComponent(json, surfaceId, index)`, `validateTree(components, surfaceId, mode)` | The same with `defaultCatalogId`, which defaults to a single validator's own id and to null for a composite. Implementations must add the parameter |
| `A2uiError.Validation(message, surfaceId, path)` with a fixed `VALIDATION_FAILED` code | `A2uiError.Validation(message, surfaceId, path, code = VALIDATION_FAILED)`, where `code` is one of `A2uiError.VALIDATION_CODES` |
| First-registered-wins routing by component name in `CompositeCatalogValidator` / `CompositeCatalogRenderer`, with shadow warnings | Resolution by `catalogId` (see [Catalog resolution](#catalog-resolution-mig-04)); both composites require distinct catalog ids |
| `CatalogValidator.ComponentDefinition(name, properties, required)` | Adds `allowedParents` and `allowedChildren`, both defaulting to null |
| Server DSL `action(..., wantResponse, responsePath)`, `clickable(..., wantResponse, responsePath)` | The same calls without the flags; reply with `updateDataModel` |
| `CreateSurface.surfaceProperties`, `SurfaceState.surfaceProperties` | `CreateSurface.metadata.extensions[CreateSurface.ANYSDUI_THEME]` for the theme; other `surfaceProperties` keys have no replacement |
| `SurfaceHost.maxSurfacePropertiesChars`, `DEFAULT_MAX_SURFACE_PROPERTIES_CHARS` | `SurfaceHost.maxThemeChars`, `DEFAULT_MAX_THEME_CHARS` (still 64 KB), bounding the theme value only; an over-cap theme is dropped instead of failing the surface |
| `validateSurfaceProperties` | `validateThemeSpec`, whose default `basePath` is now `/metadata/extensions/anysdui_theme` |
| Server DSL `surfaceProperties { }` | `theme(…)`, which writes `metadata.extensions.anysdui_theme` |

## Migration notes
The re-pin to upstream `ba4c47ba` renamed the two reserved keys of a dynamic value, a hard break like the one above: an agent that still sends `path` or `call` gets no binding and no call: the object is literal data, which a STRICT host rejects where the property is typed `DynamicString`, `DynamicNumber` or `DynamicBoolean`.

| Before | After |
|---|---|
| `{"path": "/user/name"}` binding | `{"@path": "/user/name"}` |
| `{"call": "formatString", "args": {...}}` function call | `{"@call": "formatString", "args": {...}}` |
| `callRendererFunction.callFunction.call`, `callAgentFunction.callFunction.call` | `callFunction["@call"]` |
| `{"path": ""}` or `{"path": "@index"}` inside a `ChildList` template | `{"@path": ""}`, `{"@path": "@index"}`; `{"@call": "@index"}` |
| A bare `${@index}` (or any `${@name}`) in a `formatString` template | `${@index()}`; a call needs its parentheses |
| A literal object with a key such as `@foo` | Rejected by a STRICT host (any single-`@` key outside `@path`, `@call` and the escape below); write `@@foo` for a literal `@foo` key |

What stays: the `path` of a `ChildList` template (`{"componentId", "path"}`), of `updateDataModel` and of an `error` message. A `@path` object takes no other key, a `@call` object takes only `args` and `catalogId`, and the two never share an object; a STRICT host rejects such an object. A non-STRICT host reads it as a literal where a value is read: a property, an action context value or a function argument. A check condition, an action `functionCall`, and the two-way binding of an input still read its `@path` or `@call`, so send only well-formed objects.

Re-generate prompts, examples and catalogs from the pinned catalogs and skills of this release, which already write `@path` and `@call`. `{"@@path": "/x"}` is literal data and resolves to `{"@path": "/x"}` (one level, top level of the object only).

Kotlin: `A2uiMessageSerializer.KEY_CALL` is now `"@call"`, and `KEY_BINDING_PATH` (`"@path"`), `isUnknownReservedKey`, `reservedKeyFault` and `unescapeReservedKeys` are new. The conformance side of this change is in [A2UI v1.0 Conformance Status](../a2ui-conformance.md) and `contract/DEVIATIONS.md` (reserved keys and the two cases that fail by design).

---

