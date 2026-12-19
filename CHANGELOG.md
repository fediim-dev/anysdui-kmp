# Changelog

All notable changes to the published `dev.fediim` artifacts are listed here, newest first. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/). See the [compatibility policy](COMPATIBILITY.md) for what a pre-1.0 version promises.

## [Unreleased]

## [1.0.0-alpha06] - 2026-12-17

### Breaking
- `anysdui-compose-material3` includes the A2UI basic catalog from `anysdui-compose-foundation` (all 18 components plus `Box`, `Spacer`, `FlowRow`, `FlowColumn`, `ThemeScope`, under their A2UI names) and drops its 12 duplicates (#2015). Migration, by component: `M3Column`/`M3Row` → `Column`/`Row` (`content` → `children`, arrangement → `justify`, alignment → `align`; `spacing` is gone and the default `align` is now stretch); `M3Box` → `Box` (`contentAlignment` → `align`, `content` → `children`; `propagateMinConstraints` is gone); `M3Text` → `Text` (`style` → `variant` `body` or `caption`; `color`, `textAlign`, `overflow`, `softWrap`, `maxLines`, `minLines` and heading sizes are gone); `M3Button` → `Button` (`content` → one `child`, `onClick` → `action`, `variant: "primary"`; `enabled`, `loading` and colours are gone: use `M3FilledTonalButton` or `M3ElevatedButton` where they matter); `M3Card` → `Card` (`content` → one `child`; use `M3ElevatedCard` for colours); `M3Divider` → `Divider`, `M3VerticalDivider` → `Divider` with `axis: "vertical"` (`color`, `thickness` gone); `M3Icon` → `Icon` (`image` → `name`; `tint` gone); `M3TextField` → `TextField` (`label` required; `enabled`, `readOnly` and colours gone: use `M3OutlinedTextField` where they matter); `M3Checkbox` → `CheckBox` (`label` required; `enabled` gone); `M3Slider` → `Slider` (`max` is now explicit, the old range was 0..1; `enabled` gone). `anysdui.animatesInternally` for the catalog drops `M3Checkbox` and `M3TextField`. ABI: the 12 public composables leave the dumps, a source and binary break of `1.0.0-alpha05`. A client that registers only `ComposeMaterial3Renderer` renders A2UI basic documents whose surface `catalogId` is the Material 3 id; a document on the basic catalog's own URL still needs `ComposeFoundationRenderer`.
- `anysdui-compose-basic` is merged into `anysdui-compose-foundation` and deleted (#2014); `anysdui-compose-foundation` is now the A2UI v1.0 basic catalog and adds Ktor (`ktor-client-core`, `api`, and one engine per platform) to its POM, and so to `anysdui-compose-material3`'s. Migration: depend on `dev.fediim:anysdui-compose-foundation` instead of `dev.fediim:anysdui-compose-basic`, import `dev.fediim.anysdui.compose.foundation` instead of `dev.fediim.anysdui.compose.basic`, and register `ComposeFoundationRenderer` instead of `ComposeBasicRenderer`; the catalog files are `compose-foundation-catalog.json` and `anysdui_types.compose-foundation.json`.
- Foundation's `BasicText`, `BasicTextField`, Compose-style `Row`, `Column` and `Image`, and its catalog id `urn:anysdui:compose-foundation` are removed (#2014); the catalog id is now `https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json`. Migration: send A2UI `Text`, `TextField`, `Row` and `Column` with `justify` and `align`, and `Image` with `url`, on that catalog id. `Box`, `Spacer`, `FlowRow`, `FlowColumn` and `ThemeScope` stay, and now take their children as `children` (`ThemeScope`: `children` instead of `child`), with `justify` and `align` in place of the arrangement and alignment properties, and `Box`'s `align` in place of `contentAlignment`; `Box`'s `propagateMinConstraints` is removed.
- `dev.fediim:anysdui-compose-material` (the Material 2 catalog, `M2*` components) is removed (#2016); `v1.0.0-alpha05` is its last release. Migration: use `anysdui-compose-material3` (`M3*` components).
- `FoundationColors`, `FoundationTypography` and `FoundationIcons` are removed from `anysdui-compose-foundation`, with their tokens (`black`, `white`, `red`, `green`, `blue`, `gray`, `lightGray`, `darkGray`, `transparent`, `unspecified`, `default`, `dummy`) (#2013). The `compose-foundation` catalog and the built-in token sets of `anysdui-validation` now use the Material 3 colour, typography and icon tokens. Migration: use a Material 3 role token (`primary`, `onSurface`, `surfaceVariant`, `titleMedium`, `star`) or a hex colour.
- `Material3Colors`, `Material3Shapes`, `Material3Typography` and `Material3Icons` move from `dev.fediim.anysdui.compose.material3` to `dev.fediim.anysdui.compose.foundation` (#2013); `anysdui-compose-foundation` now exposes `compose.material3` as `api` and `anysdui-compose-material3` has `api(project(":anysdui-compose-foundation"))`. Migration: change the import; the token names are unchanged.

#### Component Changes (`1.0.0-alpha05` → `1.0.0-alpha06`)

> **Migration skill for coding agents:** Copy [`skills/migrating-anysdui-alpha05-to-alpha06/SKILL.md`](skills/migrating-anysdui-alpha05-to-alpha06/SKILL.md) into your consumer project's skills directory to automate upgrading dependencies, catalog IDs, component names, and theme token imports from `1.0.0-alpha05` to `1.0.0-alpha06`.

| Old (`1.0.0-alpha05`) | New (`1.0.0-alpha06`) | Notes |
|---|---|---|
| `M3Column` | `Column` | `content` → `children`, arrangement → `justify`, alignment → `align`; `spacing` removed; default `align` is stretch |
| `M3Row` | `Row` | Same as `Column` |
| `M3Box` | `Box` | `content` → `children`, `contentAlignment` → `align`; `propagateMinConstraints` removed |
| `M3Text` | `Text` | `style` → `variant` (`"body"` / `"caption"`); `color`, `textAlign`, `overflow`, `softWrap`, `maxLines`, `minLines`, heading sizes removed |
| `M3Button` | `Button` | `content` → single `child`, `onClick` → `action`, `variant: "primary"` (use `M3FilledTonalButton` / `M3ElevatedButton` for `enabled`, `loading`, colors) |
| `M3Card` | `Card` | `content` → single `child` (use `M3ElevatedCard` for custom colors) |
| `M3Divider` | `Divider` | `color`, `thickness` removed |
| `M3VerticalDivider` | `Divider` | Set `axis: "vertical"`; `color`, `thickness` removed |
| `M3Icon` | `Icon` | `image` → `name`; `tint` removed |
| `M3TextField` | `TextField` | `label` required (use `M3OutlinedTextField` for `enabled`, `readOnly`, colors) |
| `M3Checkbox` | `CheckBox` | Capital `B`; `label` required; `enabled` removed |
| `M3Slider` | `Slider` | `max` explicit (old range `0..1`); `enabled` removed |
| `BasicText` | `Text` | Removed from `compose-foundation` |
| `BasicTextField` | `TextField` | Removed from `compose-foundation`; `label` required |
| `anysdui-compose-basic` (18 components) | `anysdui-compose-foundation` (same 18 names) | Catalog ID is `https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json`; also included in `compose-material3` |
| `Box`, `FlowRow`, `FlowColumn`, `ThemeScope` | Same names (A2UI props) | `children` (incl. `ThemeScope`), `justify`, `align`; `Box.propagateMinConstraints` removed |
| `M2Box` / `M2Column` / `M2Row` / `M2Text` | `Box` / `Column` / `Row` / `Text` | `anysdui-compose-material` removed |
| `M2Button` / `M2OutlinedButton` / `M2TextButton` / `M2IconButton` / `M2FAB` | `Button` / `M3OutlinedButton` / `M3TextButton` / `M3IconButton` / `M3FloatingActionButton` | `anysdui-compose-material` removed |
| `M2Card` / `M2Divider` / `M2Icon` / `M2Slider` | `Card` / `Divider` / `Icon` / `Slider` | `anysdui-compose-material` removed |
| `M2TextField` / `M2OutlinedTextField` / `M2Checkbox` | `TextField` / `M3OutlinedTextField` / `CheckBox` | `anysdui-compose-material` removed |
| `M2RadioButton` / `M2Switch` / `M2CircularProgressIndicator` / `M2LinearProgressIndicator` | `M3RadioButton` / `M3Switch` / `M3CircularProgressIndicator` / `M3LinearProgressIndicator` | `anysdui-compose-material` removed |

### Added
- **On-device model generation (`dev.fediim.anysdui.agent.edge`):** `OnDevicePromptBuilder`, `OnDeviceConstrainedSchema`, `OnDeviceFormat` (`SEMANTIC`, `CALL_SYNTAX`, `EXPRESS`, `DIRECT_JSON`), `OnDevicePromptBudget`, `OnDevicePromptBundle`, and `OnDeviceFlatPayloadAdapter` in `anysdui-agent` for running compact, constrained A2UI layout generation on small local models (such as Gemma 4 on LiteRT-LM / Tensor NPU) without bundling model weights or runtime dependencies (#2175).
- **Multi-format Agent SDK (`anysdui-agent`):**
  - Semantic Screen Ontology format & static layout synthesizer (`SemanticSpecFormatFactory`, `SemanticSpecFormat`, `SemanticSpecOptions`, `SemanticSpecSchema`, `SemanticSpecPromptGenerator`, `SemanticSpecParser`) (#2136).
  - KSP-driven Compose-style call syntax format (`CallSyntaxFormatFactory`, `CallSyntaxPromptGenerator`, `CallSyntaxParser`) backed by KSP `paramOrder`, semantic traits, `OntologyOverlay`, and `Row` weight (#2132, #2134).
  - KMP-pure A2UI `ExpressFormat`, `StructureIrFormat` / `StructureCompiler` / `compileA2ui` CLI, and KSP `.d.ts` emission with TSX format & compiler (`TsxFormatFactory`, `TsxToIrCompiler`) (#2065, #2067, #2107).
  - Streaming partials & deterministic recovery: `PartialJsonSnapshot`, raw-text streaming, `FormatBridge`, ontology-driven `SurfaceNormalizer`, `OntologyReasoner`, `CompositeRegistry`, `SduiTreeBuilder`, `DecisionCatalogHelper`, and `StrictSchemaBuilder` (#2035, #2036, #2038, #2063, #2102, #2106, #2133).
- `anysdui-transport-ktor` gains `pinnedHttpEngine(pin)` and `WebSocketTransport.pinned(…)` for connecting to a LAN server with a self-signed certificate, trusting only the P-256 key whose RFC 7638 thumbprint is the pin (#2019). iOS throws "pinned mode is not verified on this platform" until its tests have run on a macOS host, and JS and Wasm throw because a browser cannot pin.
- KSP options `anysdui.componentModifier` (declares optional `modifier: ModifierOps` on every component under `a2ui-basic` schema style; enabled by `anysdui-compose-foundation`) and `anysdui.themeObjects` (names `@SduiTheme` objects from a classpath library) (#2013, #2014).

### Fixed
- `Avatar` and `Icon` images in `anysdui-compose-foundation` use a compact placeholder instead of expanding to full width (#2120).
- `SurfaceNormalizer.normalizeIr` preserves IR `ChildList` templates intact (#2117).
- Generated `.d.ts` files emit accurate `ModifierOps` and schema types (#2078).
- `Slider` overhang and 3D geometry bounds handling in layout verification (#2100).

## [1.0.0-alpha05] - 2026-12-09

### Breaking
- `anysdui-validation` no longer has built-in token sets for `urn:anysdui:sample-designsystem:*` (#1961): such a catalog resolves tokens from its own `$defs` or its `anysdui_types.sample-designsystem.json` enums, else none. Migration: pass the extension file to `CatalogValidator.fromJsonString`.
- `CodeFirstCatalog` takes two new last parameters, `title` and `description` (#1958). Migration: code compiled against 1.0.0-alpha04 or earlier must be recompiled; existing calls are source-compatible.
- The Compose-derived catalog IDs move to `1.13.0` (#1988): `urn:anysdui:compose-foundation:1.12.0`, `urn:anysdui:compose-material:1.12.0` and `urn:anysdui:compose-material3:1.12.0-alpha03` become `urn:anysdui:compose-foundation:1.13.0`, `urn:anysdui:compose-material:1.13.0` and `urn:anysdui:compose-material3:1.13.0`. Migration: servers, agents and stored payloads send the new IDs.
- The artifacts are built with Kotlin 2.5.0 and Compose Multiplatform 1.13.0, with Material3 1.13.0 (#1988). Migration: build the consuming project with Kotlin 2.5.0 or later and Compose Multiplatform 1.13.0 or later.

### Changed
- Expression templates follow upstream's UAX #31 rule for names (#1948): a function or argument name starts with `_` or an `XID_Start` character, so `${foo.bar()}`, `${foo-bar()}`, `${/foo()}` and `${add(1: 2)}` are refused.
- `formatNumber`, `formatCurrency` and `pluralize` read a `value` that is a string written as a number, as a number-variant `TextField` writes it; a `value` that is no number now formats as `""` instead of no value, and `pluralize` picks `other`. A string `decimals` is an expression error (#1948).
- A v1.0 catalog may declare the `@catalogId`, `@metadata`, `@accessibility` and `@checks` envelope keys as component properties; any other `@`-prefixed property name is refused (#1948).

### Added
- A `CodeFirstCatalog` may state a `title` and a `description`, written into its `catalog.json` document as the A2UI v1.0 catalog definition allows (#1958).

### Fixed
- A `PieChart` with a long legend in a box of limited height, such as 50 slices at 180 dp, drew nothing at all. When the legend would leave the circle less than 48 dp (or half the box, if that is less), the legend is now cut there; a chart free to grow keeps its whole legend as before (#2005).

## [1.0.0-alpha04] - 2026-11-29

### Breaking
- Both `SurfaceHost` constructors take a new last parameter `allowCustomShaderSource` (#1414). Migration: code compiled against 1.0.0-alpha03 or earlier must be recompiled; a call that names its parameters is source-compatible.
- `BrushSpec` gains the subtype `CustomShader` (#1414). Migration: an exhaustive `when` over `BrushSpec` needs a branch for it.
- `A2aAgentConnection` takes a new last parameter `platform`, and `WebSocketTransport` takes `platform` between `headers` and `client` (#1892). Migration: code compiled against 1.0.0-alpha03 or earlier must be recompiled, and a `WebSocketTransport` call that passes `client`, `onMessageSent` or `onStateChanged` by position must name them.

### Added
- A `shader` BrushRef may carry agent-supplied AGSL/SkSL `source` with `uniforms` and a `fallback`; it runs only when the host passes `SurfaceHost(allowCustomShaderSource = true)` (#1414). See [theme references](docs/reference/protocol/theme-references.md).
- `AnysduiPlatform` in `anysdui-protocol` names the renderer platform a client may send as the untrusted `anysduiPlatform` hint in the WebSocket `hello` and A2A `message.metadata`; the server reads it (#1893).
- `detectedAnysduiPlatform()` in `anysdui-runtime` returns the platform the code was compiled for, and `A2aAgentConnection` and `WebSocketTransport` send it as the `anysduiPlatform` hint by default; `platform = null` sends no key (#1892).
- `DesignGuides`, `DesignGuideSet` and `DesignGuideCombine` in `anysdui-agent` put platform-selected design guides (a core guide plus per-`AnysduiPlatform` overlays, built-in or custom, layered or replaced) into the agent prompt (#1894).
- Signed release publishing to Maven Central under `dev.fediim` (#1671), including `anysdui-compose-mcp` (`21` total publications: `20` code modules + `anysdui-bom`, #1936).

### Fixed
- `WebSocketTransport` reports a server that closes the socket during the `hello` handshake as `Failed` and reconnects, instead of stopping in `Disconnected`; Ktor can report that close as a cancellation (#1968).

## [1.0.0-alpha03] - 2026-11-25

Not published to Maven Central.

### Breaking
- An absolute data-binding path inside a template row now reads and writes the data model's root. Up to 1.0.0-alpha02 it was read and written under the row's item, and only `/global/...` reached the root. Migration: write per-row state as a relative path (`name`, not `/name`); shared state keeps `/global/...` or any other absolute path. The unbound `Model3D` camera now writes the root camera paths (`/camera/*`) inside a row too (#1722); see [data binding](docs/reference/protocol/data-binding.md).
- The snapshot state of `SurfaceHost` and `SurfaceState` is read-only in the public API (#1738).
- Components use the upstream A2UI `@`-prefixed envelope keys (#1682, #1701); migrate emitters and stored messages to the `@` form.
- `Model3D` in `anysdui-compose-3d` refuses model loads by default, and the default allowed schemes no longer include `http`. Migration: list trusted origins in `allowedOrigins`, and add `http` to `allowedSchemes` only where needed (#1733).
- `SurfaceHost` validates in `ValidationMode.STRICT` with `SurfaceHostLimits.DEFAULT` by default. Migration: pass `validationMode = ValidationMode.LENIENT` or `SurfaceHostLimits()` explicitly only for a trusted agent (#1732).
- `ErrorPart.error` is now `Throwable` instead of `IllegalArgumentException` (#1761).
- The packages of `anysdui-validation` and `anysdui-transport-ktor` no longer share `dev.fediim.anysdui.runtime` with `anysdui-runtime` (#1737). `anysdui-validation` is now `dev.fediim.anysdui.validation`, `.validation.validation` and `.validation.catalog` (was `dev.fediim.anysdui.runtime`, `.runtime.validation`, `.runtime.catalog`); `anysdui-transport-ktor` is `dev.fediim.anysdui.transport.ktor` (`WebSocketTransport`, `WebSocketConnectionState`). `AnysduiInternalApi` is `dev.fediim.anysdui.validation.AnysduiInternalApi`: change `languageSettings.optIn(...)` to it. Migration: replace the import prefix; `anysdui-runtime` types keep their package.
- The deprecated `RenderScope.twoWay` and `TwoWayBinding` are removed, and so are the hidden compatibility constructors of `RcCatalog`, `WebSocketTransport` and `SduiTestController`. Migration: replace `twoWay`/`TwoWayBinding` with `RenderScope.bindValue(node, prop, codec)`; code compiled against 1.0.0-alpha01 or alpha02 that called a hidden constructor must be recompiled (#1740).

### Added
- Markdown rendering in `anysdui-compose-markdown`: public markdown helper, inline markdown text, code highlighting and markdown images (#1635, #1639, #1640, #1641, #1642).
- ABI validation with committed reference dumps on every published code module (#1670).
- Dokka API reference and javadoc jars (#1688).

### Changed
- `SduiDiagnostics.handler` defaults to a no-op, so set it to see diagnostics (#1761).
- The A2UI v1.0 schemas are re-pinned to upstream `0d3ebdcd` (#1682, #1710); see `contract/a2ui/PROVENANCE.md`.
- The `anysdui-compose-mcp` catalog functions `split`, `regexCapture` and `updateDataModel` run in the renderer once the host calls `registerMcpDataFunctions()`, instead of being sent to the agent (#1585).
- Compose and annotations dependencies that appear in the public ABI are declared as `api` (#1736).
- Per-write `DataModel` costs are lower: a size ceiling, a cheaper compare and no list copy (#1745).
- The function-call schema walk is bounded per message, closing an `anyOf` x array denial of service (#1613).
- Transports rethrow cancellation from their catch-all blocks (#1747).

### Fixed
- The sample design system follows the surface theme (#1634).

## [1.0.0-alpha02] - 2026-11-10

Not on Maven Central.

### Added
- A2UI v1.0 stable support: function evaluation, regex dialect, renderer error messages, metadata APIs and the Compose adapter.
- `anysdui-agent`: agent function routing, direct JSON repair, emitting messages before close, stream error parts and skill export.
- `required`, `length`, numeric and `email` checks return a `ValidationResult` (#1590).
- `anysdui-agent` validates `callRendererFunction` calls in compiled Direct JSON output (#1602).

### Changed
- Catalog loading is stable across runs (#1577).

## [1.0.0-alpha01] - 2026-11-06

Not on Maven Central. First tagged release.

### Added
- KSP processor that turns annotated `@Composable` components into a type-safe renderer and JSON schema.
- Core modules: `anysdui-protocol`, `anysdui-runtime`, `anysdui-validation`, `anysdui-a2a`, `anysdui-transport-ktor`, `anysdui-bom` and the `anysdui-compose-*` catalogs.
- Public samples, including the brand chatbot (#1539).
