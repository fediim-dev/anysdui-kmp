# Architecture & How It Works

AnySDUI-KMP uses a multi-module Kotlin Multiplatform structure to separate compilation-time metadata, runtime layout logic, protocol serialization, and implementation targets.

---

## Module Breakdown

The codebase is split into the following subprojects:

```
┌────────────────────────────────────────────────────────┐
│  anysdui-annotations (KMP common, 0 dependencies)       │
│  Declares annotations like @SduiComponent, @SduiRes   │
└───────────────────────▲────────────────────────────────┘
                        │
┌───────────────────────┴────────────────────────────────┐
│  anysdui-processor (KSP2 JVM compiler plugin)          │
│  Scans annotations, outputs catalog.json & Renderer.kt │
└───────────────────────▲────────────────────────────────┘
                        │
┌───────────────────────┴────────────────────────────────┐
│  anysdui-protocol (KMP common, kotlinx-serialization)  │
│  Defines A2UI message models (CreateSurface, Action)   │
└───────────────────────▲────────────────────────────────┘
                        │
┌───────────────────────┴────────────────────────────────┐
│  anysdui-validation (KMP common, no Compose, no Ktor)  │
│  Catalog model, validators, evaluators, theme model,   │
│  function registry, catalog registration               │
└───────────────────────▲────────────────────────────────┘
                        │
┌───────────────────────┴────────────────────────────────┐
│  anysdui-runtime (KMP Compose Multiplatform)            │
│  SurfaceState, RenderScope, Modifier chains, SduiHost  │
└────────────────────────────────────────────────────────┘

Beside the runtime, on the same two modules and without Compose:

┌────────────────────────────────────────────────────────┐
│  anysdui-agent (KMP common, no Compose, no Ktor)       │
│  Agent SDK: depends on anysdui-validation and          │
│  anysdui-protocol, never on anysdui-runtime            │
└────────────────────────────────────────────────────────┘
```

### 1. `anysdui-annotations`
A light, pure-Kotlin common module containing zero dependencies. It declares the metadata annotations (`@SduiComponent`, `@SduiCatalog`, `@SduiTheme`, `@SduiDefault`, `@SduiChildren`, `@SduiChild`, `@SduiUserGesture`, `@SduiReadyWhenResolved`, `@SduiCheckable`, `@SduiSchema`, `@SduiRes`, `@SduiExample`, `@SduiUsage`, `@SduiPreferred`, `@SduiAction`, `@SduiIgnore`) that developers place on their design system code. The processor declares `@SduiAction` and `@SduiIgnore` but does not read them yet. Because it has no dependencies, it can be added to any Kotlin design system library without bringing in Compose or KSP runtimes.

### 2. `anysdui-processor`
A JVM-only Kotlin Symbol Processing (KSP) module. It hooks into the Kotlin compilation pipeline. It:
1.  Validates that annotated `@SduiComponent` functions are public, non-suspending `@Composable`s and have valid UAX #31 identifier names.
2.  Inspects primary constructors of `@SduiTheme` collections to compile a list of valid colors, typography styles, and icons, as well as `@SduiCatalog` metadata.
3.  Outputs `catalog.json` - an A2UI v1.0 catalog definition validating against `contract/a2ui/catalog_definition.json`: `protocolVersion: "1.0"`, relative `common_types.json` `$ref`s, `$defs.anyComponent` and `$defs.anyFunction`, a component's `@Deprecated(message)` as `deprecated` plus `x-deprecated-reason`, and `functions` declaring the 14 upstream basic-catalog functions, `setTheme` and `setThemeMode`. The KSP option `anysdui.functionSets` (comma-separated; `model3d` and `mcp`) adds catalog-specific functions; an unknown set name fails the build. The KSP option `anysdui.instructions` supplies the catalog's `instructions` (the text of the module's `catalog-instructions.md`), with `@SduiCatalog(instructions)` as the fallback. A component's `@SduiUsage` text is emitted as `x-usage`, and `@SduiPreferred` on a component or a parameter as `x-preferred: true` (it selects the generation profile only). The KSP option `anysdui.catalogSlug` names the types file for a URL catalog id, and `anysdui.schemaStyle=a2ui-basic` emits components in the upstream basic catalog's flat shape (see [usage](../guides/catalog/annotate-components.md)).
4.  Checks each `@SduiExample` structurally (envelope, ids, component names, declared and required properties, enum literals, child ids, unquoted values that are not JSON, numbers no 64-bit float holds), writes it to `examples/<name>.json`, and emits as each component's `x-example` its first node in its own example, or else its first node across the catalog's examples in name order. An invalid example fails the build; STRICT validation of the lists is a test's job, because the processor never imports the runtime.
5.  Outputs `anysdui_types.<catalog-slug>.json` - sibling JSON Schema resource defining Compose extension profile types (`ModifierOps`, `ColorRef`, `TypographyRef`, `IconRef`, `DimenRef`, `ShapeRef`, `ElevationRef`, `BrushRef`, `TextStyleOverride`).
6.  Outputs `catalog.bundle.json` - the same catalog with every `common_types.json` and extension `$ref` inlined, a self-contained catalog definition for `inlineCatalogs` (usage).
7.  Outputs `<catalog-slug>.generation-profile.json` - a non-normative strict-subset view of the catalog for agents to read: the components and properties `@SduiPreferred` selects, closed objects, constraints as description prose, calls nested one level. It is never a catalog and never validates (usage).
8.  Generates `Mappers.kt` and `<ThemeName>Renderer.kt` - Kotlin glue code that reads JSON trees and calls the native Compose functions.

### 3. `anysdui-protocol`
A KMP serialization module that implements a partial **A2UI v1.0** subset over a custom WebSocket binding. It defines the core JSON envelope and message models:
- **Server to Client**: `CreateSurface`, `UpdateComponents`, `UpdateDataModel`, `DeleteSurface`, `CallRendererFunction`, `AgentFunctionResponse`.
- **Client to Server**: `Action`, `CallAgentFunction`, `RendererFunctionResponse`, `A2uiError`.

These are the A2UI v1.0 messages since MIG-03; see the [migration notes](../reference/protocol/messages.md#migration-notes-rfc-0004-a2).

### 3a. `anysdui-a2a`
A KMP module that connects a renderer to an A2A agent ([RFC-0004](../rfc/0004-a2ui-v1-conformance-and-a2a.md) chapter B).
- **Wire model** (`model/`): the A2A 0.3 and 1.0 objects (agent card, message, part, task, JSON-RPC envelopes) and the A2UI extension helpers: extension URI and version selection, renderer capabilities and data model, and conversion between A2A data parts and A2UI messages. Entry points: `A2aJson`, the `*V03` and `*V10` DTOs, `selectNewestA2uiExtension`, `decodeA2uiPayload`. Field sources are in the wire reference.
- **Client**: `A2aAgentConnection.connect()` fetches the card from the agent origin's `/.well-known/agent-card.json` and picks the first JSON-RPC interface at 1.0 or 0.3 (B.1). The resulting `A2aSession` runs one turn at a time over `SendStreamingMessage` / `message/stream`, resubscribes after a dropped stream, and reports A2UI messages, text, task states and failures as one ordered `events` flow. `A2aTransport` adapts a session to the runtime's `SduiTransport`, so a `SurfaceHost` renders an agent as it renders the WebSocket server.
- **Bounds and URL policy**: the stream-level B.8 limits (`A2aLimits`: event, line, body, card, message, depth, parts, rate, outbound, timeouts) are enforced while reading, by a hand-written SSE reader over the response body, before anything is parsed. The surface-level rows (components, surfaces and data model per surface, recomposition rate) are not enforced yet. Only the card and the selected interface URL are fetched, both on the configured origin (§8.1); `http` needs an explicit loopback development flag.
- **Engine contract (B.7)**: the app passes a Ktor `HttpClientEngine`; the SDK builds its own client with redirects off and, on web, `credentials: "omit"`. The engine must not follow redirects, keep cookies or add credentials itself.
- **Credentials (B.7)**: `A2aAgentConnection(..., credentials = A2aCredentials { scheme -> secretOrNull })` is asked before every request to the selected interface (and before the extended-card request), never for the public card fetch, and only after the TLS and origin checks. The SDK maps the card's bearer, `oauth2`, `openIdConnect` and header API-key requirements to `Authorization: Bearer` or the key's header, tries the card's requirements in order, and never stores, logs or prints a secret. The scheme name is the agent's choice, so a provider keys its lookup by the connection's origin too. A card that advertises an extended card is replaced by it once, when a request would carry a credential. Recipe: `val session = A2aAgentConnection(origin, catalogIds, engine, credentials = A2aCredentials { scheme -> tokenStore.accessTokenFor(origin, scheme.name) }).connect()`.
- **Inline catalogs (B.3)**: `A2aAgentConnection(..., inlineCatalogs = mapOf(catalogId to bundle))` is read once in `connect()`. The catalogs go in `a2uiRendererCapabilities.inlineCatalogs` on every message, only when the selected card's A2UI extension (the extended card's, when it replaced the public one) says `acceptsInlineCatalogs: true`, and only for advertised ids the card's `supportedCatalogIds` does not list. More than 8 catalogs, or more than 256 KiB, make `connect()` throw `OUTBOUND_TOO_LARGE` before any message is sent; each message is still bounded by `maxOutboundBytes`. The server card stays `acceptsInlineCatalogs = false`.
- **Validation**: the module cannot see catalogs, so the `SurfaceHost` fed by `A2aTransport` must validate STRICT; the Studio's experimental A2A mode does.
- **Server side**: the AnySDUI server uses the same wire model to serve A2A 1.0 as an agent ([protocol: A2A 1.0 agent binding](../reference/protocol/transport-security.md#a2a-10-agent-binding)). The code is in the server's `a2a/` package.
  - Entry points: `A2aServerConfig.fromEnv` and `requireStartable` (mode and startup checks), `agentCardRoute`, and `jsonRpcRoute`.
  - It depends on `anysdui-a2a`'s `model/`, `anysdui-protocol` messages, the runtime's STRICT validator, the server's `ai/` access policy and pipeline, and the scenarios through `SduiSession`.
  - It does not depend on the `/a2ui` WebSocket or `/playground/ws` routes. A2A turns share only the scenario handlers, the pipeline, the keys and the daily budget with them.

The `anysdui-a2a` module depends on `anysdui-protocol`, `anysdui-runtime` (for `SduiTransport` only), kotlinx-serialization-json, kotlinx-coroutines and ktor-client-core, all `api` (C7). `.fediim/guards.json` keeps Ktor out of `model/`, and Compose, the server and any runtime type other than `SduiTransport` out of every main source set.

[Recipe] Render an agent
```kotlin
val session = A2aAgentConnection("https://agent.example.com", catalogIds, engine).connect() // close engine after the session
lateinit var host: SurfaceHost
val transport = A2aTransport(session, dataModel = ::sendDataModelSurfaces, onTurnStart = { host.beginTurn() }, onTurnEnd = { host.endTurn() })
host = SurfaceHost(registrations, transport, validationMode = ValidationMode.STRICT, limits = SurfaceHostLimits.A2A) // one host per session
transport.incoming.collect { host.apply(it) }
```
A host applies messages one at a time, in the order `apply` was called, and `apply` may be called from any thread; collect `incoming` once (the full contract is on `SurfaceHost.apply`).

### 3b. `anysdui-agent`
A KMP module for the agent side: the Kotlin agent SDK of [RFC-0008](../rfc/0008-kotlin-agent-sdk.md), which implements upstream's agent blueprint (catalog management, capability negotiation, prompt generation, response parsing, validation, skill generation).
- **What it holds**: catalog providers and transformers, capability negotiation (`resolveCatalogs`), the Direct JSON prompt generator and parser (whole and streamed), `CatalogLookup` (one component's prompt text; `server`'s AI pipeline takes its catalog lookup from it), `AgentMessageValidator` with repair hints and classified errors (`ModelReadableError`, which `server`'s AI pipeline uses for its repair turns), the facade (`A2uiGenerator`, `A2uiRequestProcessor`, `A2uiResponseStream`) and `SkillGenerator`. It calls no model and has no transport. Published as `dev.fediim:anysdui-agent`; usage is in the [guide](../agent-sdk/index.md).
- **Dependency rule**: it depends on `anysdui-protocol`, `anysdui-validation` and kotlinx-serialization-json, all `api`, and not on `anysdui-runtime`, so an agent's classpath has no Compose (RFC-0009). `.fediim/guards.json` keeps Compose, Ktor, LLM frameworks, `server`, the catalog modules and `anysdui-a2a` out of it, keeps it from opting in to `@AnysduiInternalApi`, and forbids the direct forms of a runtime or Compose dependency in its build file (RFC-0008 §6.2). `anysdui-agent-a2a` and `server` (its catalog lookup) import it; nothing else in the repository does.
- **`anysdui-agent-a2a`**: a second, unpublished module with three conversions between the SDK and `anysdui-a2a`'s wire model (capabilities from message metadata; response parts to A2A 0.3 and 1.0 parts). It exists so that the Ktor client `anysdui-a2a` exports never reaches the core SDK. Unlike the core SDK it still has `anysdui-runtime`, and so Compose at runtime scope, on its classpath: `anysdui-a2a` exposes the runtime for `SduiTransport`.

### 3c. `anysdui-validation`
A KMP module without Compose and without Ktor ([RFC-0009](../rfc/0009-runtime-logic-ui-separation.md)): what is needed to check A2UI messages against a catalog, and what the runtime renders from.
- **What it holds**: the catalog model (`RcCatalog`, the typed basic catalog), `CatalogValidator`, `CompositeCatalogValidator` and the rules under `validation/`, `ComponentIntegrity`, the JSON depth guard, the expression evaluator with its functions, `SafeRegex` and the locale formatters, `LenientRecovery`, `SduiDiagnostics`, the modifier model (`ModifierOp`, `ColorSpec` and their decoders), and the checks evaluator (`ChecksEvaluator`, `CheckResult`) with `CheckScope`, the interface it reads values through: `RenderScope` implements it, and a server or an agent can implement it to evaluate a component's `checks` without a UI ([RFC-0010](../rfc/0010-host-interface-for-functions-and-checks.md)). It also holds the theme model (`ThemeSpec`, `ThemeMode`, `ThemePolicy`, the token types and `decodeThemeSpec` / `encodeThemeSpec`) and the spatial panel model (`XrPanelSpec`, `XrOffsetDp`, `XrPassthroughPolicy`, `validateXrPanelSpec`, `decodeXrPanelSpec`, [RFC-0013 §3](../rfc/0013-spatial-computing-and-xr.md)); resolving a theme token to a Compose value (`ThemeSpec.resolveColor` and its siblings) stays in `anysdui-runtime`. The function registry is here too: `FunctionRegistry<H>`, generic in the host, with the standard functions of `FunctionRegistry.default()` (`openUrl`, `setTheme`, `setThemeMode`, the `model3d_*` camera commands) written against `FunctionHost`, the interface that names what they ask of a host. `SurfaceHost` implements it; a host without a UI can implement it to run the same functions. `Model3dCameraController` is here because the camera functions use it. So is `CatalogRegistration<R>`, the pair of a catalog's renderer and validator, generic in the renderer: `anysdui-validation` knows a renderer only as a `CatalogIdentity` (its catalog ids), and the functions that return a renderer that draws (`toRenderer`, `toPair`) are extensions in `anysdui-runtime`.
- **Packages**: its Kotlin packages are `dev.fediim.anysdui.validation`, `.validation.validation` and `.validation.catalog`; no package is shared with `anysdui-runtime`. The files were in `anysdui-runtime` and moved with an import change in each importer ([CHANGELOG](https://github.com/fediim-dev/anysdui-kmp/blob/main/CHANGELOG.md)).
- **Dependency rule**: it depends on `anysdui-protocol` and kotlinx-serialization-json, both `api`. `.fediim/guards.json` keeps Compose, Ktor, the catalog modules, `server`, `anysdui-agent` and `anysdui-a2a` out of it. `anysdui-runtime` depends on it as `api`.
- **Shared internals**: what the runtime needs from it beyond its API is public behind `@AnysduiInternalApi`, which only AnySDUI's own modules opt in to.

### 4. `anysdui-runtime`
The core client engine built with Compose Multiplatform. It coordinates state management and UI assembly:
-   **`SurfaceState`**: Manages the observable layout trees and the client-side data model (JSON Pointers).
-   **`SduiSurface`**: The host Composable that listens to the `SurfaceState` and kicks off the rendering chain.
-   **`RenderScope`**: Decodes JSON properties into Compose arguments, parses dynamic bindings (pointers like `{"@path": "/user/name"}`), evaluates function calls in dynamic values synchronously through `ExpressionEvaluator` (see [Function calls in dynamic values](../reference/protocol/data-binding.md#function-calls-in-dynamic-values)), resolves resources, and chains `Modifier` arrays.
-   **Transports**: Defines the `SduiTransport` interface and a fixture transport. The WebSocket transport (`WebSocketTransport`) is in `anysdui-transport-ktor`, which depends on this module and on the Ktor client; the runtime itself has no Ktor dependency.

---

## Detailed Data Flow

The sequence below illustrates the life of a live server-driven session:

```mermaid
sequenceDiagram
    autonumber
    participant Client as Client (anysdui-runtime)
    participant Server as Ktor Server (server)
    
    Note over Client,Server: 1. Handshake Phase (Custom Transport Binding)
    Client->>Server: WebSocket Connect & hello (a2uiRendererCapabilities v1.0 supportedCatalogIds)
    Server->>Client: helloAck (catalogId)
    
    Note over Client,Server: 2. Initialization Phase
    Server->>Client: CreateSurface (surfaceId, components list, initial dataModel)
    Client->>Client: Parse components & save to SurfaceState
    Client->>Client: SduiSurface triggers RenderScope -> native composables
    
    Note over Client,Server: 3. User Interaction
    Client->>Client: User types in DsTextField
    Client->>Client: Local state updates instantly in dataModel path (no network)
    Client->>Client: User clicks DsButton
    Client->>Server: Action message (name, surfaceId, componentId, context)
    
    Note over Client,Server: 4. Server-Side Processing
    Server->>Server: Run Scenario logic (e.g. increment counter or validate form)
    Server->>Client: UpdateDataModel (patches at specific JSON Pointer paths)
    Client->>Client: Recompose affected Composables reading those paths
```

### Key Lifecycle Stages

1.  **Handshake (Custom WebSocket Binding)**: The client advertises its supported design catalog IDs (e.g. `urn:anysdui:sample-designsystem:1.0.0`) in `hello`, inside the spec capabilities object `a2uiRendererCapabilities: {"1.0": {supportedCatalogIds}}`; if compatible, the server responds with `helloAck`. (Note: full A2UI v1.0 carries that object in transport metadata, such as A2A message metadata, rather than an in-band frame.)
2.  **Layout Trees**: The server sends a **flat list** of component nodes (`CreateSurface`). Each component node has a unique `id`, a `component` name (e.g., `"DsButton"`), and a properties map. Children are represented by lists of IDs (slots). This flat architecture enables fast lookups and streaming tree updates.
3.  **Data Binding**: A component property can be static (e.g. `"Welcome!"`) or dynamic (e.g., `{"@path": "/user/firstName"}`). When rendering, `RenderScope` reads the value from the local data model, evaluating any function call such as `formatString` without suspending. If the value at that path changes, only the composable reading that path is recomposed.
4.  **Interaction**: Actions collect declared context parameters and send them as context. The server processes the action, mutates its own server state, and pushes minimal JSON pointer patches (`UpdateDataModel`) to the client, keeping network payloads tiny.

---

## Multi-Catalog Invariant & Catalog Resolution

A surface may mix components from several design system catalogs. Each component and each function call resolves its catalog by **`catalogId`**, as RFC-0004 A.4 specifies: its own `@catalogId` (a function call's `catalogId`) wins, otherwise the surface default (`createSurface.catalogId`) applies, otherwise it is an error. There is no fallback by component name, so two catalogs can both declare `Row` and each node renders and validates through its own catalog. `CompositeCatalogValidator` and `CompositeCatalogRenderer` resolve the same way and both require distinct catalog ids. The rules, messages and error codes are in [protocol/messages.md](../reference/protocol/messages.md#catalog-resolution-mig-04).

To preserve ingress integrity (`CONSTRAINTS.md` C6), **one ordered catalog registration governs both the validated and the rendered catalogs**. Registering a catalog binds its `CatalogRenderer` and `CatalogValidator` atomically into a `CatalogRegistration`:

```kotlin
val registrations = listOf(
    CatalogRegistration(ComposeFoundationRenderer, foundationValidator),
    CatalogRegistration(SampleDesignsystemRenderer, designsystemValidator)
)

val (renderer, validator) = registrations.toPair()
```

- **Invariant**: `compositeRenderer.supportedCatalogIds == compositeValidator.supportedCatalogIds`.
- **Symmetry**: Untrusted ingress input is validated against the exact schema of the catalog that renders it, because both sides resolve the node to the same `catalogId`.
- **Fail-Fast Enforcement**: If renderers and validators are manually wired with mismatched catalog lists, `CatalogRegistration.checkPrecedence` and `SduiSurface` eagerly throw `IllegalArgumentException` naming the divergent catalog ID lists before rendering begins. The order no longer decides which catalog serves a name.

### Multi-Catalog Playground & Server Synchronization
The visual Playground IDE renders through `PlaygroundCatalogRenderer`, a `CompositeCatalogRenderer` combining the seven renderers the editor can preview: `SampleDesignsystemRenderer`, `ComposeFoundationRenderer`, `ComposeMaterial3Renderer`, `ComposeMaterialRenderer`, `Compose3dRenderer`, `ComposeMcpRenderer` and `ComposeBasicRenderer`. The server's `PlaygroundScenarioHandler` validates layouts with a `CompositeCatalogValidator` built from seven catalog definitions (sample design system, foundation, Material 3, Material 2, the 3D catalog, MCP and the A2UI basic catalog), wrapped in `ModelSourceGuard` for the `Model3D` origin allowlist and size cap, and rejects anything else in `STRICT` mode. `MaterialSymbol` is in the sample catalog.

The room's surface default is the sample design system. A component added from the editor's palette is stamped at creation with the catalog it was created in. A built-in template is stamped when it is loaded, each component with the first shipped catalog that declares it, except under Custom. The starter canvas, AI results and pasted JSON are not stamped. For those, the authoring edges act as the agent and stamp an `@catalogId` on each component that the default catalog does not declare, using the first registered catalog that does (`stampForeignCatalogIds`, ledger `mig04-authoring-stamps-334`):
- the server stamps every received `updateLayout` before validating, storing and relaying it, and stamps rooms loaded from disk;
- an `updateLayout` names the editor's active catalog in its own `catalogId` field, and the server first gives that catalog every unstamped component it declares (`stampPreferredCatalogId`). A name several catalogs share, such as the ten basic and foundation both declare, therefore belongs to the catalog the user is authoring in, on the server as in the preview;
- the server AI pipeline (`LayoutPipeline`) and the editor's AI-apply check validate a stamped copy, and the result they pass on stays unstamped;
- the editor preview stamps the tree it applies to its local surface, with the active catalog as the surface default.

The editor keeps the `@catalogId` of the components it receives in `layoutSynced` (which reverses ledger `mig04-editor-strips-catalogid-334`). For a stamped component the sanitizer, the property panel and the tree commands read that catalog's schema (`schemaForNode`), fetched for every palette on connect (`loadPaletteSchemas`), whichever palette is active; an unstamped component is read by type, as before. The allowed-children offer reads the node's own schema for a basic-stamped component under another palette and goes by type otherwise, and the AI-apply check validates against every loaded catalog (`buildActiveValidator`). While a basic-stamped component's schema is not loaded the tree commands are refused. The editor handles `Model3D` through a supplemental schema: `PlaygroundState.schemaFor` consults the active catalog first, then the 3D catalog fetched from `/playground/catalog?id=compose-3d`, so sanitization keeps `src` and the property panel can edit it.

