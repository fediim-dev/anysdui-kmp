# Changelog

All notable changes to the published `dev.fediim` artifacts are listed here, newest first. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/). See the [compatibility policy](COMPATIBILITY.md) for what a pre-1.0 version promises.

## [Unreleased]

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
