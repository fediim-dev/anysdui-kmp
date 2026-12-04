# RFC-0014 — A2UI v1.0 MCP Topologies, Bug Fixes, and Extensible Rendering

| | |
|---|---|
| **Status** | **Proposed — awaiting operator review.** |
| **Date** | 2026-11-07 |
| **Issue** | `MCP-00` |
| **Affects** | `anysdui-protocol` · `anysdui-compose-mcp` · `anysdui-processor` · `anysdui-validation` · `anysdui-runtime` · `anysdui-agent` · `server` · `shared` · new modules `anysdui-mcp`, `anysdui-agent-mcp`, `anysdui-web-module` · `CONSTRAINTS.md` Seams & C1, C2, C5, C7 (on publication gates) · `contract/DEVIATIONS.md` §2, §5 |
| **Related** | [RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) · [RFC-0008](0008-kotlin-agent-sdk.md) · [RFC-0009](0009-runtime-logic-ui-separation.md) · [RFC-0010](0010-host-interface-for-functions-and-checks.md) · [A2UI conformance](../reference/a2ui-conformance.md) · [MCP catalog guide](../guides/catalogs/mcp.md) · `fediim-dev/translatio` (`docs/canvas-anysdui-custom-catalogs-spec.md`, `docs/module-contract.md`) |
| **Tree read at** | `anysdui-kmp` `HEAD` (A2UI wire pin `ccf5dc20d0` in `contract/a2ui/PROVENANCE.md:20`; note `contract/DEVIATIONS.md` §2:18 and §5:75 still cite the older `ba4c47ba` pin and are reconciled in `MCP-05`/`MCP-06`) and `fediim-dev/translatio` commit `30c8f85769` |

---

## 1. Summary & Current State Audit

A2UI v1.0 defines three integration topologies for Model Context Protocol (MCP):

| Pattern | How It Works | Current Status in `anysdui-kmp` |
|---|---|---|
| **1. A2UI over MCP (Native-First)** | The MCP server emits `application/a2ui+json` payloads via MCP Resources (`a2ui://` static layout templates) and Tools (`EmbeddedResource` dynamic data updates + `_meta.ui.resourceUri`). The host parses the JSON and renders native UI components directly with zero iframes, dispatching `a2ui_action` and `a2ui_error` via `tools/call`. | **Not implemented.** `anysdui-kmp` ships WebSocket (`anysdui-transport-ktor`) and A2A (`anysdui-a2a`, `anysdui-agent-a2a`), but has no MCP client transport (`anysdui-mcp`) or MCP server/agent adapter (`anysdui-agent-mcp`). |
| **2. MCP Apps in A2UI (Hybrid Canvas)** | An A2UI native surface embeds the `McpApp` component (`https://a2ui.org/specification/v1_0/catalogs/mcp/catalog.json`), mounting a third-party HTML/JS MCP App inside a double-iframe sandbox (`sandbox="allow-scripts"` outer proxy + `sandbox="allow-scripts allow-forms"` inner frame without `allow-same-origin`) and coordinating state via JSON-RPC 2.0 `postMessage`. | **Partially implemented (`anysdui-compose-mcp`).** Has 2 bugs (`SandboxDocument.kt` `limitFrames` regex and `GenerationProfileEmitter` dropping `McpApp.data` / `callMcpTool.args.arguments`), incomplete `callMcpTool` server/runtime wiring, 6 actionable deviations among the ~14 documented in `contract/DEVIATIONS.md §5`, and a Web `z-index: 10` iframe overlay (`McpAppView.web.kt:137-139`) that occludes Compose modals. |
| **3. A2UI in MCP Apps (Inlined Portable)** | A portable iframe-based MCP App bundles an A2UI `SurfaceHost` and Compose Wasm renderer inside a self-contained HTML/Wasm bundle, speaking MCP Apps JSON-RPC 2.0 (`ui/initialize`, `tools/call`) with legacy iframe-only MCP hosts. | **Implemented in `fediim-dev/translatio` (`kmp-app/module-sdk` at `30c8f85769`) for Contract 1; not yet upstreamed or wired to MCP Apps JSON-RPC 2.0.** |

This RFC consolidates four bodies of work into one architecture and delivery plan:

1. **Chapter A (§3) — A2UI v1.0 Protocol, Conformance, and Topology 2 Bug Fixes (`anysdui-compose-mcp`, `anysdui-processor`, `anysdui-validation`, `anysdui-runtime`, `server`, `shared`):**
   - Fix the `SANDBOX_PROXY_HTML` `limitFrames` regex bug in `anysdui-compose-mcp/src/commonMain/kotlin/dev/fediim/anysdui/compose/mcp/SandboxDocument.kt:299` that silently resets every valid `https://` `csp.frameDomains` entry to `'none'`.
   - Fix `GenerationProfileEmitter.kt` so `contract/catalogs/compose-mcp.generation-profile.json:222-392` preserves `McpApp.data.paths` (`toolInput`, `toolResult`, `modelContext`) and `callMcpTool.args.arguments`.
   - Complete end-to-end `callMcpTool` execution (`targetDataPath` automatic write on `SurfaceHost.applyNow` at `SurfaceHost.kt:851-857` / `AgentFunctionCalls.kt:339-349`, handler on `A2aTurnHandler.handleInbound` at `A2aTurnHandler.kt:321-337` and WebSocket `Main.kt`, and catalog function metadata wiring in `PlaygroundServerClientPanel.kt`).
   - Close the 6 actionable `McpBridge` and `McpApp` deviations in `contract/DEVIATIONS.md §5` (`L73-145`): policy-only updates without iframe reload, granular `subpath` in `ui/notifications/data-model-update` and echo suppression, optional async `callTool` delegate on `McpBridgeHost` (`McpBridge.kt:26-38`), catalog-backed `ui/requests/function-call` with schema validation, `ui/notifications/host-context-changed`, and `ui/open-link` routed through `SurfaceState.offerUrlHandOff` (after `McpAppView.web.kt` canvas hole-punching lands so the confirmation modal is never occluded).
   - Close the remaining A2UI v1.0 inline-schema validation checks in `ComponentPropertyValidation.kt` (`Slider.steps` `minimum`, inline `boolean`/`array`/`object`/`oneOf` shapes) and add `RcCatalog.toJson()` to unskip the `catalog.yaml` round-trip conformance cases.
2. **Chapter B (§4) — Topology 1: "A2UI over MCP" Native-First Transport (`anysdui-protocol`, `anysdui-mcp` & `anysdui-agent-mcp`):**
   - Shared MCP JSON-RPC 2.0 wire DTOs in `anysdui-protocol` (`package dev.fediim.anysdui.protocol.mcp`), client `McpTransport : SduiTransport` in `anysdui-mcp`, and agent adapter `anysdui-agent-mcp` supporting stateful (`initialize` `capabilities.a2ui`) and stateless (`_meta.a2ui`) capability negotiation, `a2ui://` presentation template resources (`application/a2ui+json`), dynamic state injection via `EmbeddedResource` (with `annotations.audience = ["user"]` on the outer `McpToolContent` block) + `_meta.ui.resourceUri`, client-to-server `a2ui_action` (all 5 required fields, bound to session `surfaceId`) and `sendDataModel`-gated `a2ui_error` tool calls, client-side `STRICT` ingress validation, and allow-listed `_meta` forwarding across sub-agent hops (`filterForwardableMcpMeta`).
3. **Chapter C (§5) — Extensible Rendering from `fediim-dev/translatio` (`30c8f85769`) & Topology 3 ("A2UI in MCP Apps"):**
   - Upstream `translatio`'s custom-catalog rendering and localization capabilities into AnySDUI:
     1. **Schema-driven `CustomCatalogRenderer` & `ComponentAlias`** (`kmp-app/composeApp/src/commonMain/kotlin/com/translatio/ui/sdui/CustomCatalogRenderer.kt:34-196`) for zero-code rendering of imported `catalog.json` files with alias mapping and fallback placeholders.
     2. **Opt-in Digest/Signature-Verified Desktop JVM `.jar` Catalog Loader & `ClassLoaderResourceReader`** (`kmp-app/composeApp/src/jvmMain/kotlin/com/translatio/ui/sdui/NativeCatalogs.jvm.kt:32-126`).
     3. **Web canvas underlay hole-punching (`BlendMode.Clear`)** (`kmp-app/composeApp/src/wasmJsMain/kotlin/com/translatio/ui/sdui/ModuleFrame.wasmJs.kt:112-136` + `module-host.js:220-357`) so embedded iframes (`McpApp` and web modules) render *under* the Compose canvas without occluding Compose dialogs/overlays (`SurfaceState.pendingUrlHandOff`).
     4. **Sandboxed Wasm Renderer SDK (`anysdui-web-module`)** generalizing `runAnySduiModule` (`kmp-app/module-sdk/src/wasmJsMain/kotlin/dev/fediim/translatio/module/AnySduiModule.kt:55-123`) and `FetchResourceReader` (`FetchResourceReader.kt:18-30`) to support both **Topology 3 ("A2UI in MCP Apps" JSON-RPC 2.0)** for legacy iframe-only MCP hosts and experimental **Translatio Contract 1** (`anysduiModule: 1`).
     5. **Bidirectional `/strings/<escaped-key>` localization convention** (`services/format-service/src/codecs/track3/A2uiCodec.ts:73-348` and `AnySduiSession.kt:300-306`).
4. **Chapter D (§7–§8) — Verbatim `CONSTRAINTS.md` Amendments and Dependency-Ordered Rollout Plan (`MCP-01`–`MCP-11`).**

---

### 1.1 Decision Register (`MD-1`–`MD-13`)

Tags follow [RFC-0008](0008-kotlin-agent-sdk.md): **reversible** (work proceeds), **reversible · confirm at the tag gate** (unreleased public API), **irreversible** (changes a published contract), and **gated** (new runtime dependency, `CONSTRAINTS.md` Seams/C1/C2/C5/C7 register amendment, or auth/security boundary — Human Gate 2).

| ID | Decision | Section | Class |
|---|---|---|---|
| **MD-1** | Fix `SANDBOX_PROXY_HTML` `limitFrames` regex in `SandboxDocument.kt` (interpolated from `CSP_DOMAIN.pattern`) to validate space-separated `https://` origin tokens and re-evaluate the `frameDomains` residual | §3.1 | reversible |
| **MD-2** | Emit structured schema definitions for `McpApp.data` (`paths.toolInput`, `paths.toolResult`, `paths.modelContext`) and `callMcpTool.args.arguments` in `GenerationProfileEmitter` | §3.2 | reversible |
| **MD-3** | `SurfaceHost` writes `agentFunctionResponse.value` (when a `JsonObject`) to resolved `args.targetDataPath` for `callMcpTool`; `server` (A2A & WS) and `shared` wire `callMcpTool` end-to-end | §3.3 | reversible · confirm at the tag gate |
| **MD-4** | Split `McpSandbox` identity (`htmlContent`, `csp`, `permissions`) from live `McpAppPolicy` (`allowedTools`, `allowedFunctions`, `data.paths`, `title`) so policy/title updates do not reload the iframe | §3.4 | reversible |
| **MD-5** | Add optional `suspend fun callTool(name: String, arguments: JsonObject): JsonObject?` to `internal interface McpBridgeHost` with composition-scope dispatch, 8-call concurrency cap, and 10 s timeout | §3.4 | reversible |
| **MD-6** | Emit `subpath` in `ui/notifications/data-model-update`, track `(key, subpath)` in echo suppression, emit `ui/notifications/host-context-changed`, and route `ui/open-link` through `SurfaceState.offerUrlHandOff` (gated on `MD-12`) | §3.4 | reversible · confirm at the tag gate |
| **MD-7** | Complete inline-schema validation (`Slider.steps`, `Tabs.tabs`, `ChoicePicker.options`/`filterable`, `DateTimeInput`, `Icon.name`) in `ComponentPropertyValidation.kt` and add `RcCatalog.toJson()` | §3.5 | reversible · confirm at the tag gate |
| **MD-8** | Build Topology 1 wire DTOs in `anysdui-protocol`, client transport in `anysdui-mcp` (`McpTransport : SduiTransport`), and agent packaging in `anysdui-agent-mcp` over `kotlinx-serialization-json` (zero third-party MCP SDK dependency) | §4 | module: reversible · Seams/C1/C2/C7 amendments: **gated** |
| **MD-9** | Enforce sub-agent privacy by allow-list filtering outbound `_meta` via `filterForwardableMcpMeta` (stripping `a2uiRendererDataModel` and unknown host-private keys) and gating `a2ui_error` details on `sendDataModel` | §4.5, §4.6 | reversible · confirm at the tag gate |
| **MD-10** | Upstream bounded `CustomCatalog` and `ComponentAlias` into `anysdui-validation` and `CustomCatalogRenderer` into `anysdui-runtime` | §5.2 | reversible · confirm at the tag gate |
| **MD-11** | Upstream opt-in SHA-256/signature-verified `loadCatalogJars` and `ClassLoaderResourceReader` from `fediim-dev/translatio` into `anysdui-runtime` (`jvmMain`) | §5.3 | **gated** (C5 amendment + Security Reviewer sign-off) |
| **MD-12** | Adopt `fediim-dev/translatio`'s canvas underlay hole-punching (`BlendMode.Clear` + `z-index: 0` + CSS transform/clip + focus management) in `McpAppView.web.kt` so Compose modals draw above iframes | §5.4 | reversible |
| **MD-13** | Upstream `fediim-dev/translatio`'s `module-sdk` (`FetchResourceReader`, `ModuleManifest`, `@ExperimentalAnysduiWebModuleApi fun runAnySduiModule`) into `anysdui-web-module` (`wasmJs`, `js`) and add `runAnySduiMcpApp` for Topology 3 | §5.5 | module: reversible · C7 publication: **gated** |

---

### 1.2 A2UI v1.0 Capabilities Already Shipped in `main` (Out of Scope for New Fixes)

Our codebase audit confirmed that the following A2UI v1.0 capabilities from the research checklist are **already implemented and tested** in `anysdui-kmp` `main` and therefore require no changes in this RFC:
- **Single-message `createSurface` inline initialization:** `CreateSurface` (`anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:52-76`) and `SurfaceHost.applyNow` (`SurfaceHost.kt:712-789`) already parse, validate, and apply optional inline `components: List<JsonObject>?` and `dataModel: JsonObject?` in a single `createSurface` envelope.
- **`updateDataModel` `null` deletion & RFC 6901 unescaping:** `DataModel.set` (`DataModel.kt`) and `McpBridge` (`McpBridge.kt:381-412`, `ui/notifications/data-model-change` with `JsonNull` and RFC 6901 pointer segments) already support `value: null` key deletion and `~0`/`~1` unescaping.
- **`CatalogRcLoader`, `ChildList` template validation, `formatDate` TR35 & locale formatting, and `openUrl` host hand-off:** Shipped in FN-02, MIG-05b and [RFC-0010](0010-host-interface-for-functions-and-checks.md).
- **`PendingAgentCalls` timeout & surface-deletion cleanup:** `PendingAgentCalls` (`AgentFunctionCalls.kt:37-170`) already bounds per-surface calls (`MAX_PENDING_AGENT_CALLS_PER_SURFACE = 16`), enforces `DEFAULT_AGENT_CALL_TIMEOUT_MS = 10_000L` (`L120-133`), and cancels pending calls on `deleteSurface` via `failSurface` (`L160-169`).

---

## 2. Findings from `fediim-dev/translatio` (`30c8f85769`) Inspection

Inspection of `fediim-dev/translatio` at commit `30c8f85769` (`README.md`, `docs/canvas-anysdui-custom-catalogs-spec.md`, and `docs/module-contract.md`) revealed five production-tested SDUI rendering mechanisms that exist in `translatio` today and directly address gaps in `anysdui-kmp`:

```mermaid
flowchart TB
    subgraph Translatio["fediim-dev/translatio (30c8f85769) Rendering Additions"]
        T1["1. CustomCatalogRenderer & ComponentAlias<br/>(Runtime catalog.json import + alias map + placeholder)"]
        T2["2. NativeCatalogs.jvm.kt<br/>(Desktop URLClassLoader JAR discovery + ClassLoaderResourceReader)"]
        T3["3. CompiledCatalogs Gradle Generator<br/>(-PcompiledCatalogs.dependencies / .renderers)"]
        T4["4. ModuleFrame.wasmJs.kt + module-host.js<br/>(Under-canvas iframe + BlendMode.Clear hole-punching + SHA-256 VFS)"]
        T5["5. module-sdk (runAnySduiModule + FetchResourceReader)<br/>(Sandboxed Wasm SduiSurface inside opaque-origin iframe)"]
        T6["6. A2uiCodec.ts & /strings/key Binding<br/>(Bidirectional A2UI v1.0 localization AST codec)"]
    end

    subgraph AnySDUI["anysdui-kmp Target Architecture"]
        A1["anysdui-validation + anysdui-runtime<br/>Zero-code catalog preview & aliasing (§5.2)"]
        A2["anysdui-runtime (jvmMain)<br/>Opt-in verified loadCatalogJars (§5.3)"]
        A3["anysdui-compose-mcp (webMain)<br/>Non-occluding iframe underlay (§5.4)"]
        A4["anysdui-web-module<br/>Topology 3 (A2UI in MCP Apps) + Contract 1 Module SDK (§5.5)"]
    end

    T1 --> A1
    T2 --> A2
    T4 --> A3
    T4 --> A4
    T5 --> A4
```

### 2.1 Detailed Inventory of `translatio` (`30c8f85769`) Rendering Mechanisms

1. **Zero-Code `catalog.json` Import, Component Aliasing, and Schema-Driven Fallback (`kmp-app/composeApp/src/commonMain/kotlin/com/translatio/ui/sdui/CustomCatalogRenderer.kt:34-196`):**
   - `CustomCatalog.parse(catalogJson, aliasJson)` (`L67-86`) reads any KSP-emitted `catalog.json`, extracts `catalogId` and component schemas (walking top-level `properties` and `allOf` mixins), and classifies properties by their `\$ref` target (`DynamicString`, `ChildList`, `Child`).
   - When an optional alias map (`ComponentAlias`) is provided, `CustomCatalogRenderer` (`L140-196`) rewrites the custom `ComponentNode` (`targetComponent`, merged `defaultProps`, remapped `propBindings`) and delegates rendering to a host `CatalogRenderer`.
   - When no alias exists (or the target renderer cannot render it), `CustomCatalogRenderer` renders a structured placeholder box displaying the component name, every resolved `DynamicString` property via `scope.string(node, prop)`, every `ChildList` via `scope.RenderChildren(node, prop)`, and every single `Child` via `scope.RenderChild(childId)`.
2. **Desktop Dynamic Design-System `.jar` Loading (`kmp-app/composeApp/src/jvmMain/kotlin/com/translatio/ui/sdui/NativeCatalogs.jvm.kt:32-126`):**
   - Scans `.jar` files, loads them into a shared `URLClassLoader` parented to `CatalogRenderer::class.java.classLoader`, discovers every `*/anysdui/generated/*Renderer.class`, instantiates Kotlin `object` (`INSTANCE`) or class renderers, and eagerly links `supportedComponentNames`.
   - Provides `ClassLoaderResourceReader` (`L112-126`) implementing `org.jetbrains.compose.resources.ResourceReader` so fonts, images, and strings bundled inside the external `.jar` work inside `CompositionLocalProvider(LocalResourceReader provides ...)`.
3. **Under-Canvas Iframe Hole-Punching on Web (`kmp-app/composeApp/src/wasmJsMain/kotlin/com/translatio/ui/sdui/ModuleFrame.wasmJs.kt:69-137` & `kmp-app/composeApp/src/wasmJsMain/resources/module-host.js:220-357`):**
   - Unlike `mountMcpSandbox` in `McpAppView.web.kt:123-191` (which sets `outer.style.setProperty("z-index", "10")` at `L138` *above* the Compose canvas, covering any host dialogs or overlays), `translatio` mounts the iframe wrapper *before* the Compose `<canvas>` in `document.body` at `z-index: 0`.
   - Inside Compose, `ModuleFrame` clears its layout box to transparent via `.drawBehind { drawRect(Color.Black, blendMode = BlendMode.Clear) }` so the underlying iframe shows through the canvas hole while Compose dialogs, popups, and overlays still paint on top of the iframe.
   - `placeFrame` computes both the root offset (`coordinates.localToRoot(Offset.Zero)`), zoom scale (`(localToRoot(Offset(1000f, 0f)).x - origin.x) / 1000f`), and clipped viewport rectangle (`coordinates.boundsInRoot()`), applying CSS `clip` on the wrapper `<div>` and `transform: translate(...) scale(...)` on the `<iframe>`.
4. **Opaque-Origin Sandboxed Wasm Renderer SDK (`kmp-app/module-sdk/src/wasmJsMain/kotlin/dev/fediim/translatio/module/AnySduiModule.kt:55-123`):**
   - Solves running a compiled Compose Multiplatform Wasm `SduiSurface` inside an `<iframe sandbox="allow-scripts">` (opaque `null` origin, `connect-src 'none'`, no `window.caches`).
   - Uses `FetchResourceReader` (`FetchResourceReader.kt:18-30`) paired with an in-frame `window.fetch` override backed by transferred `ArrayBuffer` files verified by SHA-256 against `module.json` (`ModuleManifest.kt:35-92`).
   - This exact architecture—a self-contained HTML/Wasm bundle running `SurfaceHost` + `SduiSurface` inside a sandboxed iframe and communicating with `window.parent.postMessage`—is the foundation needed for **Topology 3 ("A2UI in MCP Apps")**.
5. **Bidirectional A2UI v1.0 Localization Codec (`services/format-service/src/codecs/track3/A2uiCodec.ts:73-348`) & Live `/strings/<key>` Binding (`kmp-app/composeApp/src/commonMain/kotlin/com/translatio/ui/sdui/AnySduiSession.kt:300-306`):**
   - Standardizes `/strings/<rfc6901-escaped-key>` in the surface `DataModel` for live string updates without recreating the surface or reconnecting the transport.

---

## 3. Chapter A — A2UI v1.0 Protocol, Conformance & Topology 2 Fixes

### 3.1 Fix `SANDBOX_PROXY_HTML` `limitFrames` Regex & Re-evaluate `frameDomains` Residual (`MD-1`)

**The bug.** In `anysdui-compose-mcp/src/commonMain/kotlin/dev/fediim/anysdui/compose/mcp/SandboxDocument.kt:38`, `csp.frameDomains` entries are validated by `CSP_DOMAIN = Regex("https://(\\*\\.)?[a-z0-9-]+(\\.[a-z0-9-]+)*(:\\d{1,5})?")`. Every valid domain begins with `https://`. However, `SANDBOX_PROXY_HTML` (`SandboxDocument.kt:296-304`) sanitizes `d.frameSrc` with:

```javascript
function limitFrames(value) {
  if (typeof value !== 'string' || !/^[A-Za-z0-9 .:*'-]+$/.test(value)) value = "'none'";
  var meta = document.createElement('meta');
  meta.httpEquiv = 'Content-Security-Policy';
  meta.content = 'frame-src ' + value;
  document.head.appendChild(meta);
}
```

Because `/` is missing from the character class, any `frameSrc` containing `"https://..."` fails the regex and is overwritten with `"'none'"`.

**The fix.** Interpolate `CSP_DOMAIN.pattern` (with backslashes doubled via `CSP_DOMAIN.pattern.replace("\\", "\\\\")` so JS string-literal parsing preserves the regex escapes for `new RegExp`), `MAX_CSP_ENTRIES`, and `MAX_CSP_ENTRY_CHARS` directly from Kotlin into `SANDBOX_PROXY_HTML` so there is a single source of truth for origin validation, and keep the full `frameMeta` update logic:

```javascript
function limitFrames(value) {
  var originRe = new RegExp('^' + '${CSP_DOMAIN.pattern.replace("\\", "\\\\")}' + '$');
  if (
    typeof value !== 'string' ||
    value.length > ${MAX_CSP_ENTRIES * (MAX_CSP_ENTRY_CHARS + 1)} ||
    (value !== "'none'" && !value.split(' ').every(function(t) { return t.length <= $MAX_CSP_ENTRY_CHARS && originRe.test(t); }))
  ) {
    value = "'none'";
  }
  if (frameMeta && frameMeta.parentNode) frameMeta.parentNode.removeChild(frameMeta);
  frameMeta = document.createElement('meta');
  frameMeta.httpEquiv = 'Content-Security-Policy';
  frameMeta.content = 'frame-src ' + value;
  document.head.appendChild(frameMeta);
}
```

**Security residual (`contract/DEVIATIONS.md §5:132-140`).** `contract/DEVIATIONS.md §5:133` notes that the proxy currently fails closed on all `frameDomains` because of this regex bug, and `L137-140` notes that once `frameDomains` is active, an inner app can navigate a nested frame to an allowlisted `frameDomains` origin with query parameters containing bound data. `MCP-01` will update `contract/DEVIATIONS.md §5:132-140` to remove the unintended dead-end while documenting that `csp.frameDomains` must only contain origins trusted to receive data bound to that `McpApp`.

### 3.2 Preserve `McpApp.data` and `callMcpTool.args.arguments` in Generation Profiles (`MD-2`)

**The bug.** `GenerationProfileEmitter.kt` in `anysdui-processor` strips open `JsonObject` maps (`additionalProperties` without fixed `properties`) so Gemini/OpenAI structured-output schemas accept the profile. As a result, `contract/catalogs/compose-mcp.generation-profile.json:222-392` drops:
1. `McpApp.properties.data` (even though `McpApp`'s `x-example` at lines 329–333 uses `"data": {"paths": {"toolResult": "/greeting"}}`).
2. `callMcpTool.properties.args.properties.arguments`.

**The fix.**
1. In `GenerationProfileEmitter`, emit `McpApp.properties.data.properties.paths` with explicit optional string properties for the three spec-defined reserved keys (`toolInput`, `toolResult`, `modelContext`) from `contract/a2ui/mcp_catalog.json:39-53`.
   - *Deliberate generation-profile ceiling:* While the full wire schema (`contract/a2ui/mcp_catalog.json:46-48`) permits arbitrary custom state keys in `data.paths` via `additionalProperties: {"type": "string"}`, Gemini/OpenAI strict structured-output mode rejects open `additionalProperties`. Restricting the generation profile to the three reserved keys is a deliberate LLM-generation constraint; `CatalogValidator` on the wire continues to accept arbitrary custom keys in `McpApp.data.paths`.
2. For `callMcpTool.properties.args.properties.arguments` (`contract/a2ui/mcp_catalog.json:132-138`), emit a bounded entry representation in `GenerationProfileEmitter` and add a test in `McpCatalogSchemaTest` verifying that `McpApp`'s `x-example` in `compose-mcp.generation-profile.json` validates against the regenerated profile (regenerated via `make ksp`, never hand-edited).

### 3.3 End-to-End `callMcpTool` Execution & `targetDataPath` Binding (`MD-3`)

**The gap.** `callMcpTool` in `contract/a2ui/mcp_catalog.json:117-150` specifies:
- `name: DynamicString` (`common_types.json#/$defs/DynamicString`, required)
- `arguments: JsonObject` (`additionalProperties` of `DynamicValue`, or a function call returning an object; optional)
- `targetDataPath: DynamicString` (`common_types.json#/$defs/DynamicString`, optional — *"Optional JSON Pointer path on the surface data model where a resolved MCP App resource payload (`resourceUri`, `html`, `csp`, `permissions`, `toolInput`, `toolResult`) is written"*)

Today:
1. At dispatch time, `SurfaceHost.routeActionFunction` (`AgentFunctionCalls.kt:325, 339`) and `RenderScope` expression evaluation resolve `DynamicString` / `DynamicValue` arguments against the calling surface's `DataModel` before `PendingAgentCalls.start` (`AgentFunctionCalls.kt:83-136`) sends `CallAgentFunction` with the resolved `args: JsonObject`. However, when `SurfaceHost.applyNow` (`SurfaceHost.kt:851-857`) receives `AgentFunctionResponse` and calls `PendingAgentCalls.complete` (`AgentFunctionCalls.kt:143-154`), `AgentCallValues.read` (`AgentFunctionCalls.kt:468-475`) only stores `FunctionResult.Value.value` in `Site.answer` (`L548-556`) and `routeActionFunction` (`L341-348`) only logs `FunctionResult.Failure`—nothing writes `FunctionResult.Value.value` into the surface's `DataModel` at `targetDataPath`.
2. The `is CallAgentFunction ->` branch in `A2aTurnHandler.handleInbound` (`server/src/main/kotlin/dev/fediim/anysdui/server/a2a/A2aTurnHandler.kt:321-337`) rejects every `CallAgentFunction` with `INVALID_FUNCTION_CALL`, WebSocket `Main.kt` ignores `CallAgentFunction`, and `PlaygroundServerClientPanel.kt` does not pass `functionDefinitions` to `A2uiValidator`.

**The design:**
1. **Resolution & `SurfaceHost` `targetDataPath` write (`anysdui-runtime`):**
   - `name`, `arguments`, and `targetDataPath` are resolved against the calling surface's `DataModel` **at dispatch time** (when `routeActionFunction` or `RenderScope` evaluates `args`), and the resolved `args: JsonObject` is stored in `PendingAgentCalls.Identity` (`AgentFunctionCalls.kt:44-49`). Because `targetDataPath` is captured in `Identity.args` at dispatch, later mutations to the surface's `DataModel` while the call is in flight cannot redirect the write target.
   - Raise `PendingAgentCalls.Identity` (`AgentFunctionCalls.kt:44`) from `private` to `internal` and have `PendingAgentCalls.complete(functionCallId, result)` return the completed `Identity?` to `SurfaceHost.applyNow` (`SurfaceHost.kt:851-857`).
   - When `result` is `FunctionResult.Value`, `identity.call == "callMcpTool"`, the effective catalog (`identity.catalogId ?: surface.catalogId`) is `McpCatalog.CATALOG_ID`, and `identity.args["targetDataPath"]` is present and not `JsonNull`:
     - Validate that the resolved `targetDataPath` is a non-empty `JsonPrimitive` string that is a valid RFC 6901 JSON Pointer (`ComponentIntegrity.isJsonPointer(path)` and `path.isNotEmpty()`), and that `result.value` is a `JsonObject`.
     - If `targetDataPath` is not a string, is empty/malformed, or `result.value` is not a `JsonObject`, or if `surface.dataModel.trySet(path, result.value)` refuses the write (enforcing the same depth and size bounds as `updateDataModel`), leave `DataModel` unchanged and emit `A2uiError.Validation` via `reportRejectedDataWrite(surface.surfaceId, reason, prefix = "callMcpTool targetDataPath refused", errorPath = "/args/targetDataPath")` (generalizing `SurfaceHost.kt:1187-1196`, which defaults `prefix = "updateDataModel refused"` and `errorPath = "/path"`).
     - Otherwise, apply the write through `applyToSurface(surface, UpdateDataModel(surfaceId = surface.surfaceId, path = path, value = result.value))`. Because this write originates from the host/agent rather than from `McpBridge`'s `ui/notifications/data-model-change`, `McpBridge`'s `LastWrite` echo suppression (`MD-6`) does **not** suppress it, and any `McpApp` bound to `targetDataPath` (or a subpath under it) receives the corresponding `ui/notifications/data-model-update` / `tool-input` / `tool-result` notification.
2. **Server & Companion wiring (`server`, `shared`):**
   - Add an injectable `AgentFunctionExecutor` functional interface to `A2aTurnHandler` (and WebSocket `Main.kt`), with a built-in handler for `callMcpTool` that resolves registered MCP tools by `args["name"]` (including the `greet` tool used by `contract/fixtures/mcp-app.json:38-77`) and returns `AgentFunctionResponse`.
   - Pass `functionDefinitions` from registered catalog schemas into `A2uiValidator` in `PlaygroundServerClientPanel.kt`.

### 3.4 Closing `McpBridge` and `McpApp` Protocol Deviations (`MD-4`, `MD-5`, `MD-6`)

| Deviation in `contract/DEVIATIONS.md §5` (`L73-145`) | Upstream Spec (`contract/a2ui/mcp_app_specification.md`) | RFC-0014 Design |
|---|---|---|
| **Full iframe reload on any prop change** (`L123-124`) | §3.3.D: Reload the sandbox only when `htmlContent`, `csp`, or `permissions` change (`DEVIATIONS.md` `L124`'s shorthand "only when the HTML changes" will be updated to name all three security-boundary properties) | In `McpApp.kt:109-133`, key `McpSandbox` only on `(htmlContent, csp, permissions)`. Add `McpBridge.updatePolicy(policy: McpAppPolicy)` and `McpSandboxMount.updateTitle(title: String?)` so changes to `allowedTools`, `allowedFunctions`, `data.paths`, or `title` update the active bridge/iframe attribute in-place without reloading the iframe. |
| **`tools/call` empty synchronous reply** (`L96-97`) | §3.2.A: Validate against `allowedTools`, forward to MCP client, return `CallToolResult` | Add `suspend fun callTool(name: String, arguments: JsonObject): JsonObject? = null` to `internal interface McpBridgeHost` (`McpBridge.kt:26-38`). When non-null, `McpBridge` launches the call on the composition `CoroutineScope` (preserving the single-thread invariant in `McpBridge.kt:24`), enforces at most `MAX_IN_FLIGHT_TOOL_CALLS = 8` concurrent calls per bridge (returning JSON-RPC `ERROR_REFUSED = -32000` when saturated, independent of the 50 msg/s rate window at `L45-59`) and a `10_000L` ms per-call timeout, and cancels in-flight calls on bridge/surface disposal. When `null`, it preserves the current A2UI `action` dispatch + `{"content": []}` reply. |
| **Echo suppression ignores `subpath` & `data-model-update` always sends `subpath = ""`** (`L120-121` & `McpBridge.kt:163-175`) | §3.3.A: `params: { key, subpath, value }` and echo suppression on app writes | Track `LastWrite(val key: String, val subpath: String, val value: JsonElement?)` in `McpBridge` so app writes with a non-empty `subpath` are also suppressed on the immediate read-back, and compute relative `subpath` when `DataModel` changes under `paths[key]`. |
| **`ui/requests/function-call` rejects non-empty schemas and custom functions** (`L99-103`) | §3.2.C: Validate `args` against `allowedFunctions[call]` JSON Schema and evaluate via catalog | Validate `args` against `allowedFunctions[call]` using `anysdui-validation`'s `ComponentPropertyValidation.kt`. Allow delegating pure/renderer functions registered on `McpBridgeHost` in addition to `ExpressionFunctions.DEFAULT` (still forbidding `openUrl` and `@index` on this path). |
| **`ui/notifications/host-context-changed` never sent** (`L93-94`) | §3.3.C: Notify app when theme (`light`/`dark`) or container `width`/`height` changes | Add `McpBridge.notifyHostContextChanged(theme: String, widthPx: Int, heightPx: Int)` and trigger it from `McpApp` when `LocalThemeMode.current.isDark` or the measured container size changes after `initialized`. |
| **`ui/open-link` unconditionally refused** (`L105`) | §3.2.F: Validate `http:`/`https:` and delegate to host `openLink` | Validate the requested URL's scheme and host via `urlHandOffHost(url)` (`anysdui-validation`) and route it to `SurfaceState.offerUrlHandOff(url)` (which populates `SurfaceState.pendingUrlHandOff`), raising the standard user-confirmation prompt instead of returning `-32000`. **Ordering requirement:** On Web, this change is gated on `MD-12` (`MCP-04` Web canvas hole-punching) so the confirmation dialog is never occluded by the `McpApp` iframe. |

### 3.5 Remaining A2UI v1.0 Core Validation & Conformance Gaps (`MD-7`)

1. **Inline property schema validation in `ComponentPropertyValidation.kt` (`anysdui-validation`):**
   - [A2UI conformance](../reference/a2ui-conformance.md) (`L136`) notes that STRICT mode does not yet check `minimum` on `Slider.steps` or inline `boolean`, `array`/`items`, `object`, and `oneOf` shapes (`Tabs.tabs`, `ChoicePicker.options`/`filterable`, `DateTimeInput.enableDate`/`enableTime`/`min`/`max`, `Icon.name`).
   - Extend `ComponentPropertyValidation.kt` (invoked by `CatalogValidator`) to compile and enforce inline `minimum`, `boolean`, `array`/`items`, `object`/`required`/`properties`, and `oneOf` constraints on literal values (while still permitting valid `{"@path"}` and `{"@call"}` dynamic expressions where a `Dynamic*` union is part of `oneOf`).
2. **`RcCatalog.toJson()` in `RcCatalog.kt` (`anysdui-validation`):**
   - Add `fun toJson(): JsonObject` (companion to `toSchema()` that preserves function metadata and component definitions in canonical v1.0 catalog format) and wire it into `CatalogAdapter` in `A2uiUpstreamConformanceTest`, allowing the 2 skipped `round_trip` cases in `catalog.yaml` (`contract/DEVIATIONS.md §2:36`) to run and pass.

---

## 4. Chapter B — Three Topologies & Topology 1: "A2UI over MCP" (`MD-8`, `MD-9`)

### 4.1 Architecture, Module Boundaries & Wire Pin

Following the exact split between `anysdui-a2a` (client transport) and `anysdui-agent-a2a` (agent/server packaging) established in [RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) and [RFC-0008](0008-kotlin-agent-sdk.md), with shared wire DTOs placed in `anysdui-protocol` (`package dev.fediim.anysdui.protocol.mcp`) so neither `anysdui-mcp` nor `anysdui-agent-mcp` duplicates envelope definitions:

```mermaid
graph TD
    subgraph Client["Client / Renderer Side"]
        McpTransport["anysdui-mcp<br/>McpTransport : SduiTransport<br/>McpJsonRpcClient · McpTemplateCache"]
        Runtime["anysdui-runtime<br/>SurfaceHost · SduiSurface"]
    end

    subgraph Protocol["Shared Wire DTOs"]
        ProtoMcp["anysdui-protocol (dev.fediim.anysdui.protocol.mcp)<br/>McpCallToolResult · McpToolContent · McpTextResourceContents"]
    end

    subgraph Wire["MCP 2025-06-18 JSON-RPC 2.0 Wire"]
        Init["initialize (capabilities.a2ui) / _meta.a2ui"]
        Res["resources/list & resources/read (a2ui://)"]
        ToolCall["tools/call → CallToolResult<br/>(TextContent + EmbeddedResource + _meta.ui)"]
        ActionTool["tools/call: a2ui_action & a2ui_error"]
    end

    subgraph Agent["Server / Agent Side"]
        AgentMcp["anysdui-agent-mcp<br/>rendererCapabilitiesFromMcp*<br/>toMcpCallToolResult · McpA2uiTools"]
        AgentCore["anysdui-agent<br/>A2uiGenerator · A2uiRequestProcessor"]
    end

    Runtime --> McpTransport
    McpTransport --> ProtoMcp
    AgentMcp --> ProtoMcp
    McpTransport <-->Init
    McpTransport <-->Res
    McpTransport <-->ToolCall
    McpTransport <-->ActionTool
    Init <--> AgentMcp
    Res <--> AgentMcp
    ToolCall <--> AgentMcp
    ActionTool <--> AgentMcp
    AgentMcp --> AgentCore
```

> [!IMPORTANT]
> **Wire Pin & Zero New Third-Party Runtime Dependencies (`CONSTRAINTS.md` Gate 2):**
> - **Protocol pin:** The MCP JSON-RPC 2.0 wire shapes (`InitializeRequest`, `CallToolRequest`, `CallToolResult`, `ReadResourceResult`, `EmbeddedResource`) target **MCP specification revision `2025-06-18`** and the vendored A2UI MCP specification `contract/a2ui/mcp_app_specification.md` (blob `d643e4bbb8b7` at A2UI pin `ccf5dc20d0` in `contract/a2ui/PROVENANCE.md:47`).
> - **Zero external SDK:** `anysdui-protocol`, `anysdui-mcp`, and `anysdui-agent-mcp` model the MCP JSON-RPC 2.0 envelopes directly with `kotlinx-serialization-json` (and `anysdui-transport-ktor` / `ktor-client-core` in `anysdui-mcp` for Streamable HTTP / SSE transport, already approved in the root version catalog). Neither module pulls in `io.modelcontextprotocol:kotlin-sdk`.

### 4.2 Step 1 — Stateful & Stateless Capability Negotiation

In `anysdui-agent-mcp` (`package dev.fediim.anysdui.agent.mcp`):

```kotlin
/**
 * Extracts [A2uiRendererCapabilities] from an MCP `initialize` request's `params.capabilities`
 * (`capabilities.a2ui`) or from a `tools/call` request's `params._meta` (`_meta.a2ui`).
 *
 * [Invariant] Enforces [limits] (`maxCapabilitiesChars`, `maxJsonDepth`, `maxInlineCatalogs`) before decoding.
 * Throws [A2uiCatalogException] when `a2ui` capabilities are missing, malformed, or not v1.0.
 */
fun rendererCapabilitiesFromMcpCapabilities(
    capabilities: JsonObject?,
    limits: AgentLimits = AgentLimits(),
): A2uiRendererCapabilities

fun rendererCapabilitiesFromMcpMeta(
    meta: JsonObject?,
    limits: AgentLimits = AgentLimits(),
): A2uiRendererCapabilities
```

In `anysdui-mcp` (`package dev.fediim.anysdui.mcp`):

```kotlin
/** Builds the `{"a2ui": {"version": "v1.0", "supportedCatalogIds": [...], "inlineCatalogs": [...]}}` block for MCP `initialize.params.capabilities` or `tools/call.params._meta`. */
fun mcpA2uiCapabilities(
    supportedCatalogIds: List<String>,
    inlineCatalogs: List<JsonObject> = emptyList(),
): JsonObject
```

### 4.3 Step 2 — Presentation Templates via MCP Resources (`a2ui://`)

MCP servers expose static A2UI v1.0 layout templates as MCP Resources (`resources/list`, `resources/read`) with `mimeType = "application/a2ui+json"` and an `a2ui://` URI prefix (distinct from `ui://`, which MCP Apps uses for HTML/JS iframe bundles):

```kotlin
// anysdui-protocol: package dev.fediim.anysdui.protocol.mcp
const val A2UI_MIME_TYPE = "application/a2ui+json"
const val A2UI_URI_PREFIX = "a2ui://"

data class McpA2uiResourceTemplate(
    val uri: String,
    val name: String,
    val description: String? = null,
    val messages: List<A2uiMessage>,
) {
    init {
        require(uri.startsWith(A2UI_URI_PREFIX)) { "Template URI must start with $A2UI_URI_PREFIX" }
    }
}
```

- **Server side (`anysdui-agent-mcp`):** Validates template `messages` (`createSurface` / `updateComponents`) via `AgentMessageValidator` at registration time and serializes them into MCP `ReadResourceResult` (`contents = [{ uri, mimeType: "application/a2ui+json", text }]`).
- **Client side (`anysdui-mcp`):** `McpTemplateCache` caches client-validated `List<A2uiMessage>` by `a2ui://` URI (bounded to `maxCachedTemplates = 64` and `maxFrameBytes = 1_048_576` per resource; see §4.6 for `STRICT` client-side ingress validation). When a tool result carries `_meta.ui.resourceUri`, `McpTransport` resolves the template from cache or issues `resources/read` before applying the tool's dynamic `updateDataModel` payload.

### 4.4 Step 3 — Dynamic State Injection & Token Hygiene (`EmbeddedResource` + `_meta.ui`)

In MCP `2025-06-18`, `annotations` (`audience: ["user"]`) sits on the outer `EmbeddedResource` content block (`McpToolContent`), while `resource` holds `TextResourceContents { uri, mimeType, text }`:

```kotlin
// anysdui-protocol: package dev.fediim.anysdui.protocol.mcp
@Serializable
data class McpToolContent(
    val type: String,
    val text: String? = null,
    val resource: McpTextResourceContents? = null,
    val annotations: McpContentAnnotations? = null,
)

@Serializable
data class McpTextResourceContents(
    val uri: String,
    val mimeType: String = A2UI_MIME_TYPE,
    val text: String,
)

@Serializable
data class McpContentAnnotations(
    val audience: List<String> = listOf("user"),
)

@Serializable
data class McpCallToolResult(
    val content: List<McpToolContent>,
    val isError: Boolean = false,
    @SerialName("_meta") val meta: JsonObject? = null,
)
```

In `anysdui-agent-mcp` (`package dev.fediim.anysdui.agent.mcp`):

```kotlin
/**
 * Packages validated [ResponsePart]s from [A2uiRequestProcessor] into an [McpCallToolResult].
 *
 * - [TextPart]s become `"type": "text"` blocks (visible to the LLM).
 * - [A2uiPart]s become `"type": "resource"` blocks (`resource.mimeType = "application/a2ui+json"`,
 *   `resource.uri = "a2ui://<surfaceId>/data"`, and outer `annotations.audience = ["user"]`) so
 *   MCP hosts route the A2UI JSON directly to the renderer without bloating the LLM context window.
 * - When [templateResourceUri] is set, attaches `_meta.ui = {"resourceUri": templateResourceUri, "mimeType": "application/a2ui+json"}`.
 */
fun List<ResponsePart>.toMcpCallToolResult(
    defaultSurfaceId: String = "default",
    templateResourceUri: String? = null,
): McpCallToolResult
```

### 4.5 Step 4 — Two-Way Data Binding and `a2ui_action` / `a2ui_error` Tools (`MD-9`)

1. **Standardized `a2ui_action` and `a2ui_error` Tool Schemas (`anysdui-agent-mcp`):**
   - `McpA2uiTools.A2UI_ACTION_TOOL_SCHEMA` explicitly declares all 5 mandatory properties (`name`, `surfaceId`, `sourceComponentId`, `timestamp`, `context`) in `inputSchema.properties` and `required` so strict MCP SDK validators never strip `surfaceId`.
   - `McpA2uiTools.A2UI_ERROR_TOOL_SCHEMA` declares `code`, `surfaceId`, `path`, and `message`.
2. **Client-to-Server Dispatch in `McpTransport` (`anysdui-mcp`):**
   - When `SurfaceHost` calls `transport.send(message)`:
     - `Action` → invokes MCP `tools/call` with `name = "a2ui_action"` and `arguments = { name, surfaceId, sourceComponentId, timestamp, context }`.
     - `A2uiError` → when the target surface has `sendDataModel == true` (or for surface-independent schema errors carrying no data value), invokes MCP `tools/call` with `name = "a2ui_error"` and `arguments = { code, surfaceId, path, message }` so the MCP server/agent can self-heal using `ModelReadableError.toPromptText()`. When `sendDataModel == false`, `McpTransport` redacts `path` and replaces `message` with a fixed code-only summary before sending (see §4.6).
     - `CallAgentFunction` → when `call == "callMcpTool"`, invokes the target MCP tool `args.name` with `args.arguments`, correlates the result back into `AgentFunctionResponse`, and unpacks any returned `EmbeddedResource` (`application/a2ui+json`).

### 4.6 Untrusted Ingress, Forged Actions & Privacy Controls for Topology 1 (`MD-8`, `MD-9`)

1. **Client-Side Untrusted Ingress Validation (`CONSTRAINTS.md` C6):**
   - An MCP tool server is an untrusted peer. Every `a2ui://` resource body (`resources/read`) and every `EmbeddedResource` (`tools/call`) received by `McpTransport` is bounded by `maxFrameBytes = 1_048_576`, `maxJsonDepth = 64`, and `maxComponents = 200`, decoded through `A2uiJson`, and validated client-side in `STRICT` mode by `SurfaceHost`'s `CatalogValidator` before rendering.
2. **Preventing LLM-Forged `a2ui_action` Calls:**
   - Because `a2ui_action` and `a2ui_error` are MCP tools, an orchestrator that exposes all `tools/list` entries to the LLM would allow the model to call `a2ui_action` itself and forge a user click.
   - `anysdui-agent-mcp` provides `McpA2uiTools.isClientOnlyTool(name: String): Boolean` (returning `true` for `"a2ui_action"` and `"a2ui_error"`) so orchestrators filter them out of the LLM's tool definitions, and `McpA2uiSession` verifies that any incoming `a2ui_action` names a `surfaceId` created in the current session, treating `context` as untrusted user/client input.
3. **`a2ui_error` Data-Model Privacy (`sendDataModel: false`):**
   - Consistent with `contract/DEVIATIONS.md §3:53-59` (which refuses `callRendererFunction` path reads on `sendDataModel: false` surfaces so error messages cannot leak private state), `McpTransport` checks `host.isSendDataModelEnabled(error.surfaceId)` before dispatching `a2ui_error`: when `false`, `path` is omitted and `message` is replaced with `"Error ${error.code} on surface (sendDataModel is false)"`.
4. **Allow-Listed `_meta` Forwarding Across Sub-Agent Hops (`MD-9`):**
   - When any active surface has `sendDataModel = true`, `McpTransport` attaches `_meta.a2uiRendererDataModel` (`host.getRendererDataModel()`) on outbound `a2ui_action` calls to the primary agent.
   - Rather than a single-key deny-list, `anysdui-agent-mcp` provides `fun filterForwardableMcpMeta(meta: JsonObject?, allowedKeys: Set<String> = emptySet()): JsonObject?`, which strips `a2uiRendererDataModel` and any other unallowlisted host-private `_meta` keys by default before an orchestrator forwards a request to a sub-agent or third-party MCP server.

---

## 5. Chapter C — Extensible Rendering from `translatio` (`30c8f85769`) & Topology 3

### 5.1 Why Upstream from `fediim-dev/translatio`?

`fediim-dev/translatio` (`30c8f85769`) built a complete extensible rendering stack on top of `anysdui-runtime` `1.0.0-alpha01` (`kmp-app/composeApp/src/.../ui/sdui/` and `kmp-app/module-sdk/`). Keeping those general-purpose SDUI capabilities inside `translatio` has three drawbacks:
1. Other AnySDUI hosts (the AnySDUI Playground, companion apps, `fediim-design-system`, and MCP hosts) cannot use runtime `catalog.json` aliasing, desktop `.jar` plugin loading, or sandboxed Wasm module rendering without duplicating code.
2. `translatio`'s under-canvas hole-punching (`BlendMode.Clear`) solves `anysdui-compose-mcp`'s DOM overlay occlusion limitation (`contract/DEVIATIONS.md §5:133-134` and `McpAppView.web.kt:137-139`).
3. `translatio`'s `module-sdk` (`runAnySduiModule` + `FetchResourceReader`) is already a portable sandboxed Wasm A2UI renderer—extending its bridge to speak MCP Apps JSON-RPC 2.0 gives AnySDUI **Topology 3 ("A2UI in MCP Apps")** with minimal extra code.

### 5.2 Bounded Runtime `catalog.json` Import, Aliasing & Fallback Renderer (`MD-10`)

Upstream `CustomCatalog` (`CustomCatalogRenderer.kt:45-132`) and `ComponentAlias` (`CustomCatalogRenderer.kt:34-38`) into `anysdui-validation` (`package dev.fediim.anysdui.runtime.catalog`, matching the package preserved in `anysdui-validation` by [RFC-0009](0009-runtime-logic-ui-separation.md) while remaining Compose-free per `CONSTRAINTS.md` Seam 8) and `CustomCatalogRenderer` (`CustomCatalogRenderer.kt:140-196`) into `anysdui-runtime`:

```kotlin
// anysdui-validation: package dev.fediim.anysdui.runtime.catalog
data class ComponentAlias(
    val targetComponent: String,
    val defaultProps: JsonObject = JsonObject(emptyMap()),
    val propBindings: Map<String, String> = emptyMap(),
)

class CustomCatalog private constructor(
    override val catalogId: String,
    val componentNames: Set<String>,
    val aliases: Map<String, ComponentAlias>,
    val textProps: Map<String, List<String>>,
    val childListProps: Map<String, List<String>>,
    val childProps: Map<String, List<String>>,
) : CatalogIdentity {
    companion object {
        fun parse(
            catalogJson: String,
            aliasJson: String? = null,
            maxChars: Int = MAX_CUSTOM_CATALOG_CHARS,
            maxDepth: Int = MAX_JSON_DEPTH,
            maxComponents: Int = MAX_CATALOG_COMPONENTS,
        ): Result<CustomCatalog>
    }
}

// anysdui-runtime: package dev.fediim.anysdui.runtime
class CustomCatalogRenderer(
    private val catalog: CustomCatalog,
    private val aliasTarget: CatalogRenderer? = null,
) : CatalogRenderer
```

- **Untrusted Schema Bounds (`CONSTRAINTS.md` C6 & `DEVIATIONS.md §7:157-165`):** `CustomCatalog.parse` enforces `maxChars` (default 512 KB), `maxDepth` (`MAX_JSON_DEPTH = 64`), `maxComponents` (200), cycle-free `allOf` traversal (visiting at most 16 schemas per component), and the same external `\$ref` allowlist (`common_types.json`, `anysdui_types.<slug>.json`) defined in `contract/DEVIATIONS.md §7:157-165`.
- **Decoupled from FDS:** In `translatio`, `CustomCatalogRenderer.Placeholder` used `FediimTheme.colors`. In `anysdui-runtime`, `Placeholder` resolves colors, typography, and corner radius from `LocalThemeSpec.current` and `LocalThemeMode.current` (using `anysdui-runtime`'s built-in theme tokens), so `anysdui-runtime` gains zero new dependencies.

### 5.3 Opt-in Verified Desktop JVM Catalog `.jar` Loader (`MD-11`)

Upstream `loadNativeCatalogs` (`NativeCatalogs.jvm.kt:32-79`) and `ClassLoaderResourceReader` (`NativeCatalogs.jvm.kt:112-126`) into `anysdui-runtime` (`jvmMain`) under the unified name `loadCatalogJars`:

```kotlin
// anysdui-runtime (jvmMain): package dev.fediim.anysdui.runtime
data class JarCatalogLoadResult(
    val renderers: List<CatalogRenderer>,
    val errors: List<String>,
    val resourceReader: ResourceReader?,
    val closeable: AutoCloseable,
)

/**
 * Loads compiled [CatalogRenderer] implementations from [jars] on Desktop JVM.
 *
 * [Invariant] Security boundary (MD-11): Because loading a JAR into a [URLClassLoader] executes
 * static initializers in the host JVM process, every file in [jars] MUST match its expected
 * lowercase hex SHA-256 digest in [expectedSha256ByFileName] (or be verified against [trustedSigners]
 * X.509 certificates) before [URLClassLoader] opens it. Any unverified JAR is rejected and recorded
 * in [JarCatalogLoadResult.errors].
 */
fun loadCatalogJars(
    jars: List<File>,
    expectedSha256ByFileName: Map<String, String>,
): JarCatalogLoadResult
```

- **Security Gate (`MD-11`):** Loading a `.jar` into a `URLClassLoader` parented to `CatalogRenderer::class.java.classLoader` is host code execution; the `*/anysdui/generated/*Renderer.class` filter is a discovery filter, not a sandbox. Therefore:
  1. `loadCatalogJars` is strictly opt-in (never invoked automatically by `SurfaceHost`) and requires `expectedSha256ByFileName` (verified before `URLClassLoader` construction).
  2. `MD-11` and `MCP-07` require both the `CONSTRAINTS.md` C5 amendment and **Security Reviewer sign-off** before merge.
- Discovers all `*/anysdui/generated/*Renderer.class` entries implementing `CatalogRenderer` across verified `jars`, links `supportedComponentNames` eagerly (catching `LinkageError` per JAR so a binary-incompatible JAR is reported in `errors` without crashing the host), and returns a `ClassLoaderResourceReader` + `AutoCloseable` for releasing the `URLClassLoader` on Windows/JVM.

### 5.4 Web Canvas Underlay Hole-Punching for `McpAppView.web.kt` (`MD-12`)

In `mountMcpSandbox` (`anysdui-compose-mcp/src/webMain/kotlin/dev/fediim/anysdui/compose/mcp/McpAppView.web.kt:123-191`, specifically `L137-139`), the outer iframe currently sits at `position: absolute; z-index: 10` above the Compose canvas, which means:
- Any Compose modal, dropdown, or confirmation prompt (including `SurfaceState.pendingUrlHandOff` when an `McpApp` calls `ui/open-link`) is covered by the iframe (`contract/DEVIATIONS.md §5:133-134`).
- Canvas zoom/pan transforms (`GraphicsLayer` scale/translation) are not reflected on the iframe.

**Design (ported from `translatio` `30c8f85769` `ModuleFrame.wasmJs.kt:112-136` and `module-host.js:220-357`):**
1. **Canvas Alpha Prerequisite & DOM Ordering:** Ensure the Web Compose `<canvas>` is initialized with `alpha: true` (transparent backdrop) and insert the iframe's clipping wrapper `div` (`position: fixed; overflow: hidden; contain: strict; z-index: 0`) *before* the Compose `<canvas>` top-level ancestor in `document.body`.
2. **Hole-Punching (`BlendMode.Clear`):** In `McpAppView.web.kt:58-69`, clear the `Box` area on the Compose canvas with `.drawBehind { drawRect(Color.Black, blendMode = BlendMode.Clear) }`. Any Compose dialog, popup, or confirmation banner drawn in a higher Compose layer paints *after* the `McpApp` slot on the canvas and therefore visually occludes the underlying iframe.
3. **Transform & Clipping:** Compute `origin = coordinates.localToRoot(Offset.Zero)`, uniform scale `scale = (coordinates.localToRoot(Offset(1000f, 0f)).x - origin.x) / 1000f` (assuming axis-aligned uniform scale without rotation), and `clip = coordinates.boundsInRoot()`, positioning the clipping wrapper to `clip` and setting `iframe.style.transform = translate(...) scale(...)`.
4. **Pointer Events & Keyboard Accessibility:** When no host modal is active (`SurfaceState.pendingUrlHandOff == null`), pointer events inside the `McpApp` bounds pass through to the iframe and the iframe remains in the DOM tab order (`tabIndex = 0`). When a host modal (`SurfaceState.pendingUrlHandOff != null`) is active, `McpAppView.web.kt` sets `pointer-events: none` and `tabIndex = -1` (and `aria-hidden = "true"`) on the outer iframe and blurs it if focused, trapping keyboard and screen-reader focus inside the Compose confirmation dialog.

### 5.5 Portable Web Module SDK & Topology 3: "A2UI in MCP Apps" (`MD-13`)

Create a new KMP library `anysdui-web-module` (`wasmJs` and `js` targets only; build-time HTML bundling tasks live in `build-logic` so no unused JVM artifact is published) that upstreams `translatio`'s `module-sdk` (`AnySduiModule.kt:55-123`) and adds **Topology 3 ("A2UI in MCP Apps")**:

```kotlin
package dev.fediim.anysdui.web.module

/**
 * Mode 1 (Translatio Contract 1, experimental): Runs this page as an installable design-system module
 * speaking `{ "anysduiModule": 1, "type": "init" | "viewport" | "a2ui" | "ready" | "size" | "painted" | "error" }`
 * over `window.parent.postMessage`, with [FetchResourceReader] for opaque-origin sandboxes.
 */
@RequiresOptIn(message = "Contract 1 (anysduiModule: 1) is an experimental host-module protocol.")
@Retention(AnnotationRetention.BINARY)
annotation class ExperimentalAnysduiWebModuleApi

@ExperimentalAnysduiWebModuleApi
fun runAnySduiModule(renderers: List<CatalogRenderer>)

/**
 * Mode 2 (Topology 3 — A2UI in MCP Apps): Runs this page as a portable MCP App inside any
 * standard MCP host iframe (Claude Desktop, Cursor, or `McpApp`).
 *
 * - Performs the MCP App JSON-RPC 2.0 handshake (`ui/initialize` → `ui/notifications/initialized`).
 * - Shares envelope parsing and ingress bounds with `McpBridge` (`MAX_MESSAGE_BYTES = 65_536`,
 *   `MAX_JSON_DEPTH = 10`, 50 messages/s rate limit).
 * - Applies incoming A2UI v1.0 messages received via `ui/notifications/tool-input`,
 *   `ui/notifications/tool-result`, or `ui/notifications/data-model-update` to an internal [SurfaceHost].
 * - Forwards user actions (`Action`) and errors (`A2uiError`) to the parent MCP host via
 *   JSON-RPC `tools/call` (`a2ui_action` / `a2ui_error`).
 * - Reports layout size changes via `ui/notifications/size-changed` and adopts theme changes from
 *   `ui/notifications/host-context-changed`.
 */
fun runAnySduiMcpApp(
    registrations: List<CatalogRegistration<CatalogRenderer>>,
    initialMessages: List<A2uiMessage> = emptyList(),
)
```

Also upstream `checkModuleManifest` (`ModuleManifest.kt:35-92` in `commonMain`) and add a convention task (`bundleSingleFileMcpApp`) in `build-logic` that inlines the compiled JS/Wasm and assets into one portable HTML document for Topology 3 MCP servers.

---

## 6. Alternatives Considered & Testing Strategy

### 6.1 Topology 1 MCP Implementation
- **Alternative A1 (Adopt `io.modelcontextprotocol:kotlin-sdk` as a runtime dependency):**
  - *Rejection reason:* Adds a third-party runtime dependency (Human Gate 2), brings Ktor/coroutines transitive version constraints into agent/validation layers, and does not natively model the A2UI v1.0 extensions (`capabilities.a2ui`, `_meta.ui`, `a2ui://` templates, `a2ui_action` 5-field schema). Modeling the lean JSON-RPC 2.0 MCP wire types directly in `anysdui-protocol`, `anysdui-mcp`, and `anysdui-agent-mcp` with `kotlinx-serialization-json` (just as `anysdui-a2a` models A2A 0.3/1.0 without an external A2A SDK) keeps the dependency graph self-contained and multiplatform across all 6 C1 targets.
- **Alternative A2 (Put MCP client and agent adapters inside `anysdui-a2a` and `anysdui-agent-a2a`):**
  - *Rejection reason:* Violates single-responsibility module boundaries; callers using A2A should not pull MCP types, and MCP callers should not pull A2A task/SSE state machines.

### 6.2 `CustomCatalogRenderer` and `module-sdk` Location
- **Alternative B1 (Keep `CustomCatalogRenderer`, `NativeCatalogs.jvm.kt`, and `module-sdk` in `fediim-dev/translatio` only):**
  - *Rejection reason:* Prevents AnySDUI's own Playground, companion apps, and Topology 3 MCP App bundles from using zero-code `catalog.json` rendering, desktop `.jar` plugin loading, and opaque-origin `FetchResourceReader` Wasm rendering.
- **Alternative B2 (Put `CustomCatalogRenderer` in `anysdui-validation`):**
  - *Rejection reason:* `CustomCatalogRenderer` implements `CatalogRenderer`, whose `Render` function is `@Composable`. Under `CONSTRAINTS.md` Seam 8 and [RFC-0009](0009-runtime-logic-ui-separation.md), `anysdui-validation` must never import Compose. Therefore the Compose-free parser/model (`CustomCatalog`, `ComponentAlias`) goes in `anysdui-validation` and the `@Composable` renderer (`CustomCatalogRenderer`) goes in `anysdui-runtime`.

### 6.3 Fixing `McpApp` Reload Behaviour
- **Alternative C1 (Keep full iframe reload on any `McpApp` property change):**
  - *Rejection reason:* Violates `contract/a2ui/mcp_app_specification.md §3.3.D` (`L276-280`) and wipes out the embedded MCP App's internal DOM/JS state whenever the agent updates `allowedTools` or `data.paths`. Splitting `McpSandbox` (`htmlContent`, `csp`, `permissions`) from `McpAppPolicy` (`allowedTools`, `allowedFunctions`, `data.paths`, `title`) preserves iframe state while still enforcing the new policy immediately on the next bridge message.

### 6.4 Testing & Conformance Strategy
- **Topology 1 (`anysdui-mcp` & `anysdui-agent-mcp`):** Recorded JSON-RPC 2.0 conversation fixtures under `contract/fixtures/mcp/` covering stateful (`initialize`) and stateless (`_meta.a2ui`) negotiation, `a2ui://` template caching and `STRICT` validation rejection, `EmbeddedResource` (`audience: ["user"]`) + `_meta.ui.resourceUri` merging, 5-argument `a2ui_action` round-trips, `sendDataModel: false` redaction on `a2ui_error`, and `filterForwardableMcpMeta` sub-agent stripping.
- **Topology 2 (`anysdui-compose-mcp`):** Unit tests in `McpBridgeTest` and headless browser tests in `McpAppWebTest` (`:anysdui-compose-mcp:jsBrowserTest`, `:anysdui-compose-mcp:wasmJsBrowserTest`) verifying `limitFrames` `https://` origin acceptance and injection rejection, policy updates without iframe reload, `BlendMode.Clear` underlay positioning and focus trapping during `pendingUrlHandOff`, and `callMcpTool` `targetDataPath` writes.
- **Topology 3 (`anysdui-web-module`):** End-to-end loopback test mounting `runAnySduiMcpApp` inside `McpBridge` to verify that a portable AnySDUI MCP App initializes, renders an A2UI surface, and round-trips `a2ui_action` over `postMessage`.

---

## 7. Verbatim `CONSTRAINTS.md` Amendments

When the operator ratifies the gated decisions (`MD-8`, `MD-11`, `MD-13`), the implementation issues (`MCP-07`, `MCP-08`, `MCP-09`, `MCP-10`) will apply the following verbatim clauses to `CONSTRAINTS.md`:

### 7.1 `Seams & Boundaries` (add Seam 9)
> 9. `anysdui-agent-mcp` depends on `anysdui-agent`, `anysdui-validation` and `anysdui-protocol` — it must **never** import Compose, Ktor, `anysdui-runtime`, `anysdui-a2a`, `anysdui-mcp` or `server`. `anysdui-mcp` is the client-side MCP transport (`McpTransport : SduiTransport`): it depends on `anysdui-runtime`, `anysdui-transport-ktor` and `anysdui-protocol`, and must **never** import Compose UI catalog modules, `anysdui-agent` or `server`. `anysdui-web-module` targets Web (`wasmJs`, `js`) only and must **never** import Ktor or `server`. See `docs/rfc/0014-a2ui-v1-mcp-and-extensible-rendering.md`.

### 7.2 `C1 · Language & Runtime` (amend module list)
> Add `anysdui-compose-mcp`, `anysdui-mcp` and `anysdui-agent-mcp` to the KMP library modules declaring Android, Desktop JVM, iOS, `wasmJs` and `js` targets; add `anysdui-web-module` as a Web-only KMP library module declaring `wasmJs` and `js` targets.

### 7.3 `C2 · Wire Protocol & Contract Boundary` (amend transport sentence)
> A2UI is carried over AnySDUI's WebSocket binding (`/a2ui`), over A2A 0.3 and 1.0 (JSON-RPC with SSE) as the A2UI A2A extension `https://a2ui.org/a2a-extension/a2ui/v1.0` (RFC-0004), and over MCP `2025-06-18` JSON-RPC 2.0 (`a2ui://` resources with `application/a2ui+json`, `EmbeddedResource` tool responses with `_meta.ui`, `a2ui_action` / `a2ui_error` tools, and the MCP Apps bridge pinned in `contract/a2ui/mcp_app_specification.md`; RFC-0014).

### 7.4 `C5 · Provenance & Catalog Generation` (append runtime preview & verified Desktop JAR clause)
> A client host MAY preview an untrusted `catalog.json` document at runtime without code execution through `CustomCatalog` and `CustomCatalogRenderer` (bounded by size, depth, component count and the external `\$ref` allowlist). Desktop JVM tooling MAY load KSP-generated `CatalogRenderer` JARs at runtime through `loadCatalogJars` only when explicitly opted in by the host application and after verifying each JAR's expected SHA-256 digest before classloading (RFC-0014 §5.2–§5.3).

### 7.5 `C7 · Published Coordinates & Distribution` (amend published artifact list)
> Add `anysdui-compose-mcp`, `anysdui-mcp`, `anysdui-agent-mcp` and `anysdui-web-module` to the published `dev.fediim:<module directory name>` libraries and `dev.fediim:anysdui-bom`.

---

## 8. Rollout Plan (`MCP-01`–`MCP-11`)

Issues that touch overlapping files (`McpBridge.kt`, `McpApp.kt`, `contract/DEVIATIONS.md`, `CONSTRAINTS.md`, `settings.gradle.kts`, `.fediim/guards.json`) execute **serially** in the dependency order below (`Depends on` column), never in parallel batches:

| Seq | Issue ID | Depends on | Scope | Key Files Touched | Gate / Tag |
|---|---|---|---|---|---|
| **1** | `MCP-01` | — | **Fix `SandboxDocument` `limitFrames` bug & selective `McpApp` policy reload** (`MD-1`, `MD-4`) | `anysdui-compose-mcp/.../SandboxDocument.kt`, `McpApp.kt`, `McpBridge.kt`, `McpBridgeTest.kt`, `McpAppWebTest.kt`, `contract/DEVIATIONS.md` | reversible |
| **2** | `MCP-02` | — | **Fix `GenerationProfileEmitter` for `McpApp.data` & `callMcpTool.args.arguments`** (`MD-2`) | `anysdui-processor/.../GenerationProfileEmitter.kt`, `FunctionEmitter.kt`, `contract/catalogs/compose-mcp.generation-profile.json` (regenerated via `make ksp`), `McpCatalogSchemaTest.kt` | reversible |
| **3** | `MCP-03` | — | **End-to-end `callMcpTool` execution & `targetDataPath` write** (`MD-3`) | `anysdui-runtime/.../AgentFunctionCalls.kt`, `SurfaceHost.kt`, `server/.../A2aTurnHandler.kt`, `server/.../Main.kt`, `shared/.../PlaygroundServerClientPanel.kt` | reversible · confirm at the tag gate |
| **4** | `MCP-04` | `MCP-01` | **Web canvas underlay hole-punching (`BlendMode.Clear`) & modal focus trap in `McpAppView.web.kt`** (`MD-12`) | `anysdui-compose-mcp/src/webMain/.../McpAppView.web.kt`, `McpAppWebTest.kt`, `contract/DEVIATIONS.md` | reversible |
| **5** | `MCP-05` | `MCP-01`, `MCP-04` | **Close `McpBridge` deviations: `subpath`, bounded `callTool`, catalog `function-call`, `host-context-changed`, `open-link`** (`MD-5`, `MD-6`) | `anysdui-compose-mcp/.../McpBridge.kt`, `ScopeBridgeHost.kt`, `McpApp.kt`, `contract/DEVIATIONS.md` | reversible · confirm at the tag gate |
| **6** | `MCP-06` | `MCP-05` | **Complete A2UI v1.0 inline-schema validation & `RcCatalog.toJson()`** (`MD-7`) | `anysdui-validation/.../ComponentPropertyValidation.kt`, `RcCatalog.kt`, `anysdui-runtime/.../A2uiUpstreamConformanceTest.kt`, `contract/DEVIATIONS.md` | reversible · confirm at the tag gate |
| **7** | `MCP-07` | — | **Upstream bounded `CustomCatalog`, `ComponentAlias`, `CustomCatalogRenderer` & verified `loadCatalogJars` from Translatio** (`MD-10`, `MD-11`) | `anysdui-validation/.../catalog/CustomCatalog.kt`, `anysdui-runtime/.../CustomCatalogRenderer.kt`, `anysdui-runtime/src/jvmMain/.../JvmJarCatalogLoader.kt`, `CONSTRAINTS.md` | **gated** (`MD-10` is reversible · confirm at the tag gate; `MD-11` requires C5 amendment + Security Reviewer sign-off) |
| **8** | `MCP-08` | `MCP-07` | **Topology 1 Wire DTOs (`anysdui-protocol`) & Agent SDK adapter (`anysdui-agent-mcp`)** (`MD-8`, `MD-9`) | `anysdui-protocol/.../mcp/McpWireModels.kt`, `anysdui-agent-mcp/**`, `settings.gradle.kts`, `.fediim/guards.json`, `CONSTRAINTS.md` | **gated** (Seams/C1/C2/C7 amendment) |
| **9** | `MCP-09` | `MCP-08` | **Topology 1 Client Transport: `anysdui-mcp` (`McpTransport : SduiTransport`)** (`MD-8`, `MD-9`) | `anysdui-mcp/**`, `settings.gradle.kts`, `.fediim/guards.json`, `CONSTRAINTS.md` | **gated** (Seams/C1/C2/C7 amendment) |
| **10** | `MCP-10` | `MCP-05`, `MCP-09` | **Topology 3 & Web Module SDK: `anysdui-web-module` (`runAnySduiMcpApp` + `@ExperimentalAnysduiWebModuleApi runAnySduiModule`)** (`MD-13`) | `anysdui-web-module/**`, `build-logic/**`, `settings.gradle.kts`, `.fediim/guards.json`, `CONSTRAINTS.md` | **gated** (Seams/C1/C7 publication) |
| **11** | `MCP-11` | `MCP-09`, `MCP-10` | **Documentation, `/strings/<key>` localization guide, and end-to-end MCP conformance fixtures** (`MD-8`–`MD-13`) | `docs/guides/catalogs/mcp.md`, `contract/fixtures/mcp/*.json`, `docs/reference/a2ui-conformance.md` | reversible |
