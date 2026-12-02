# RFC-0001 — 3D Model Rendering in AnySDUI

| | |
|---|---|
| **Status** | Accepted — amendments landed in `CONSTRAINTS.md` C1 and C3 |
| **Date** | 2026-09-05 |
| **Affects** | `CONSTRAINTS.md` C1, C3, C6 · new module `anysdui-compose-3d` · `contract/catalogs/` |
| **Supersedes** | — |
| **Tracking issues** | – (see §8.1) |

> This is the first RFC in this repository. `CONSTRAINTS.md` requires that any constraint
> amendment ship with "the related spec/RFC and this register in the same PR"; this document
> establishes `docs/rfc/` as that location.

---

## 1. Summary

Add a `Model3D` component to AnySDUI so an agent can stream a 3D model into a surface the
same way it streams a `DsCard` or an `Image` — declaratively, over the existing A2UI wire
format, with no new message types.

The proposal is a **new opt-in catalog module** (`anysdui-compose-3d`) exposing a single
component whose parameters are catalog-representable primitives, backed by
[SceneView](https://github.com/sceneview/sceneview)'s `sceneview-compose` on Android, iOS
and Desktop, and by `sceneview-web` through `WebElementView` on Web. Models travel as
URLs; bytes travel over HTTP, never over the WebSocket.

No change to `anysdui-protocol`. No change to the nine A2UI message types.

## 2. Motivation

- Agent-driven product, configurator, and AR-adjacent surfaces need a model viewport, and
  today the only way to show one is a screenshot bound to `Image`.
- The upstream A2UI basic catalog (`contract/a2ui/basic_catalog.json`) has no 3D component,
  so nothing is inherited — this is a first-party catalog extension, the same lane that
  `anysdui_types.json` already occupies (C2).
- The renderer-side work is genuinely new: AnySDUI has never loaded a remote binary asset
  on a client, and has never hosted a platform interop view.

### Non-goals

- **AR.** ARCore/ARKit are out of scope; the intersection of five renderers has no honest
  AR shape and the security posture would be entirely different.
- **Scene authoring.** No lights-as-components, no materials, no physics. The contract is
  "load a model, orbit it, light it, tap it" and it deliberately stops there.
- **Re-projecting the 2D component tree into a 3D scene graph.** See §7.5.
- **Client-side model generation or conversion.** Generation and format conversion are
  server-side concerns (§4.4).

## 3. Background — what the current architecture already provides

| Requirement | Existing mechanism | Reference |
|---|---|---|
| Declare a custom component | KSP `@SduiComponent` → `catalog.json` + renderer glue | `anysdui-annotations` |
| Mix 3D with 2D on one surface | Multi-catalog dispatch, marked Conformant | `CatalogRegistration.kt`, `docs/reference/a2ui-conformance.md` |
| Bindable `src` / camera / flags | `String`/number/`Boolean`/enum → `DynamicString` / `DynamicNumber` / `DynamicBoolean` | `AnySduiProcessor.kt` §schema mapping |
| Agent → viewport commands | `callFunction` / `functionResponse` + `FunctionRegistry` with `callableFrom` | `FunctionRegistry.kt` |
| Per-client capability gating | `hello` advertises `supportedCatalogIds` | `WebSocketTransport.kt` |
| Sizing a viewport | `ModifierOps` decodes `size` / `width` / `height` | `RenderScope.kt` |
| Placeholder over silent failure | `Video` / `AudioPlayer` ship as placeholders — identical on every target, naming no platform (see §4.6) | `A2uiBasicComponents.kt` |

Two limits of the current renderer shape constrain the design:

1. **KSP runs on `kspCommonMainMetadata` only.** Platform `actual`s are invisible to the
   processor, so the annotated function must live in `commonMain` and delegate to an
   `internal expect` viewport.
2. **`JsonObject` parameters are not data-bindable** — they decode via a raw `node[...]`
   lookup that bypasses `resolveValue`. Every dynamic property must therefore be a flat
   primitive; there is no `camera: JsonObject`.

## 4. Proposal

### 4.1 Module

A new Gradle module `anysdui-compose-3d`, published with its own catalog id
`urn:anysdui:compose-3d:1.0.0`, never folded into `anysdui-compose-foundation`.

Rationale: 3D drags in native binaries that most consumers do not want, and catalog-level
separation keeps that cost opt-in. It also gives a deployment that wants no 3D at all a clean
exit: a client may omit the catalog from its `hello` frame, and the server then refuses any
scenario requiring it outright (`helloErr`, connection closed). That is an opt-out, not
degradation — a client that should still show 3D surfaces advertises the catalog and relies on
the placeholder path in §4.6.

A `forbiddenImports` guard is added to `.fediim/guards.json` so the renderer dependency
cannot leak out of the module.

### 4.2 Component contract

```kotlin
@SduiComponent
@Composable
fun Model3D(
    src: String,                                   // absolute http/https URL
    alt: String = "",                              // accessibility + failure text
    autoRotate: Boolean = false,
    cameraDistance: Float = 4f,
    cameraAzimuth: Float = 0f,                     // degrees
    cameraElevation: Float = 15f,                  // degrees
    gesturesEnabled: Boolean = true,
    environment: String = "default",               // enum-like token
    lightIntensity: Float = 80_000f,               // lux
    castShadows: Boolean = true,
    @SduiAction onTap: () -> Unit = {},
    @SduiAction onLoadError: () -> Unit = {},
    modifier: Modifier = Modifier,
)
```

Every parameter maps to a type the processor already emits (`DynamicString`,
`DynamicNumber`, `DynamicBoolean`, `Action`, `ModifierOps`), so the generated
`catalog.json` needs no new schema machinery.

`Model3D` is a thin `commonMain` wrapper; the platform work sits behind
`internal expect fun PlatformModelViewport(...)`, keeping the annotated symbol
KSP-visible and the renderer choice swappable per platform.

### 4.3 Renderer backends

| Target | Backend | Status upstream |
|---|---|---|
| Android | `io.github.sceneview:sceneview-compose` → Filament | Stable |
| iOS (arm64, simulatorArm64) | same artifact → RealityKit via `SceneViewSwift` | Alpha |
| Desktop JVM | same artifact → Filament via `filament-kmp` (offscreen → Skia) | Alpha |
| Web (wasmJs + js) | `sceneview-web` (Filament.js/WebGL2) hosted in `WebElementView` | Alpha |

Three of four legs are one `commonMain` call. Web is a second integration because
`sceneview-compose` publishes no wasm or js variant; `sceneview-web` ships as a plain JS
bundle, which a `wasmJs` target can drive through JS interop.

iOS additionally requires a one-time Swift-side registration in `iosApp`
(`SceneViewerBridge.factory`), because a KMP module cannot depend on a Swift Package.
Without it the viewport draws an upstream "no renderer registered" notice.

### 4.4 Asset pipeline and format negotiation

- **Models never travel on the WebSocket.** The frame cap is 1 MB and the payload cap
  256 KB (C6); the wire carries only a URL and bytes are fetched over HTTP.
- **Two formats are canonical**: `.glb` (Draco-compressed) for Android/Desktop/Web, and
  `.usdz` for iOS. RealityKit does not read glTF and never will; this is a permanent
  property of the platform, not a gap to be closed client-side.
- **The server emits both.** Where models are generated (e.g. a headless Blender pipeline),
  decimation, material baking, compression and dual export are server-side steps. The
  client resolves a URL and renders it.
- **Format selection** rides the existing handshake: the client's advertised catalog id
  identifies which renderer it has, and the agent picks the matching URL.

### 4.5 Agent control surface

Imperative commands (`resetCamera`, `frameContent`, `focusOn`) are registered in
`FunctionRegistry` with `callableFrom = AGENT_ONLY` and invoked via `callFunction` — not
routed through the data model.

Reason: `RenderScope.string/number` read `DataModel.root` wholesale, so every
`updateDataModel` invalidates every component that read any value. A camera animated
through the data model would recompose the whole surface per frame, and the server's
10 updates/sec rate limit would throttle it anyway. Gesture-driven camera changes are
mirrored back into the data model **on gesture end only**.

> Note (2026-09-29): static bindings are invalidated per path, not wholesale. The rate-limit reason and this decision still stand.

### 4.6 Degradation

On a target with no renderer, `PlatformModelViewport` draws a bounded placeholder naming
the platform and the reason. A viewport that renders nothing is indistinguishable from a model
that failed to load.

`Video` and `AudioPlayer` establish the weaker half of this: shipping a placeholder rather than
failing silently. They do not establish the rest — both are plain `commonMain` composables with
no `expect`/`actual`, rendering identical text on every target, naming neither platform nor
reason. Naming them, and varying renderer coverage per target, are new requirements here.
`sceneview-compose`'s own `UnsupportedPlatformPlaceholder` is the closer precedent.

**A capability-gated catalog stays advertised in the `hello` frame.** Degradation and
non-advertisement are separate modes, not a single condition: a client that omits a catalog from
`hello` is refused outright by the server (`helloErr`, connection closed) for any scenario
requiring it, so it never receives the component and never renders the placeholder. See
`CONSTRAINTS.md` C1 for the normative wording.

### 4.7 Behavioural intersection is part of the contract

The backing renderers do not agree on behaviour. Documented divergences include: `onFrame`
never fires on iOS; a tap that *misses* calls back with `null` on Android and not at all on
iOS; hit position is a true ray intersection on Android and a bounds centre on iOS; camera
distance is clamped to 1–50 on iOS only; lighting and materials do not map exactly between
Filament and RealityKit.

In SDUI this is not a per-app bug — one declarative tree is broadcast to every client, so a
divergence is a semantic inconsistency in the protocol. The catalog validator checks shape,
not semantics, and cannot catch it.

Mitigation: `Model3D`'s contract is defined as the **intersection** of the renderers, and
the divergences are written into the catalog's `instructions` (since 2026-10-05, in
`anysdui-compose-3d/catalog-instructions.md`, before that in `@SduiCatalog(instructions = ...)`),
which the processor emits into `catalog.json` and agents read. Example clauses:

- do not bind deselection to a tap-miss; it is not delivered on every client
- treat hit position as "which model", not "where on the model"
- keep `cameraDistance` within 1–50
- ship an HDR environment if a look must be reproducible across clients

## 5. Security

`Model3D.src` is agent-supplied untrusted ingress (C6) feeding a native glTF/USD parser —
historically a CVE-rich surface. Controls:

1. **Scheme restriction.** Absolute `http`/`https` only. Upstream enforces this in
   `commonMain` (`ModelSource.Url`), and `ModelSource.Asset` rejects every URI scheme; we
   re-assert it in our own decode path rather than inheriting it silently.
2. **Origin allowlist.** Model hosts are configured, not agent-chosen. Precedent exists:
   `FunctionRegistry.ALLOWED_URL_SCHEMES` already gates `openUrl`.
3. **Size cap enforced server-side.** Upstream's 64 MB cap and timeouts apply on Android and,
   since the sceneview Desktop renderer, Desktop (`ModelDownload.kt` is in sceneview's `androidAndDesktopMain`); they follow
   same-protocol redirects unvetted. The server and validator must cap independently. (Amended by the deny-by-default 3D loads change: a host
   that provides no `LocalModelSourcePolicy` now gets the deny-all default, so every model is
   refused and nothing is fetched.)
4. **No dynamic code loading.** Rules out the `<model-viewer>`-in-a-WebView approach (§7.3),
   which would fetch and execute remote JS — against C5's provenance rule and widening C6.

This section requires `security-reviewer` sign-off before implementation starts.

## 6. Constraint amendments requested

| # | Current text | Requested change | Why |
|---|---|---|---|
| C1 | "Kotlin Multiplatform 2.x across Android …, Desktop JVM (**JDK 17/21**), iOS …, Web (WasmJs)" | Desktop JVM **JDK 22** where the 3D catalog is present | `sceneview-compose` desktop uses FFM/Panama: `jvmToolchain(22)`, `jvmTarget = JVM_22`, JDK 22 at compile *and* run |
| C1 | Implies uniform platform parity | Add: a catalog MAY ship renderers for a **subset** of targets, provided it still compiles everywhere and targets lacking a renderer draw a bounded placeholder naming the platform and reason. Such a catalog remains advertised in `hello`; omitting it from `hello` is a separate, deliberate opt-out that the server answers with `helloErr` and a closed connection | Otherwise any non-universal component is a constraint violation. `Video`/`AudioPlayer` show the placeholder-over-silent-failure half only — they gate on no target and name no platform |
| C1 | (module bytecode) | Raise `jvmTarget` from `JVM_11` to `JVM_21` on modules in the 3D catalog's dependency path | The Android artifact emits JVM 21 bytecode; JVM 11 consumers cannot link it |
| C3 | "Stateless client runtime; zero persistent local database dependencies" | Add: a **bounded on-disk model cache** (size- and count-capped, evictable, no database) is permitted | Re-downloading a 10 MB model on every surface creation is not viable; a file cache is not a database, but the constraint text does not say so |
| C6 | (unchanged) | No amendment — §5 operates inside it | |

> **2026-10-22:** the JDK 22 amendment is superseded. `sceneview-compose` 4.62.0 renders on Desktop through Filament's JNI runtime (filament 0.8.0, JVM 17 bytecode), so Desktop stays on JDK 21. macOS x64 has no Filament runtime and draws the C1 placeholder.

Each amendment is a gated action under AGENTS.md human-gates and must be approved before
implementation, not merged alongside it.

## 7. Alternatives considered

### 7.1 kool (`de.fabmax.kool`) as a single cross-platform engine — rejected

Published variants for 0.19.0 are `androidJvm`, `jvm`, `js` only: **no iOS, no wasm**
(`wasmJsMain` exists on `main` but ships in no release; latest release 2025-12-20).
More decisively, `KoolSystem` is a global object holding a single `defaultContext`,
`initialize()` throws on re-init with a different config, and the window subsystem owns a
blocking render loop. SDUI mounts and unmounts N viewports per surface from agent messages;
kool is an application framework that owns the process. Serving N viewports would mean
building and maintaining a shared-context, multi-render-target compositing layer.

Kept on the watch list for one reason: its desktop backend needs only Java 17 (LWJGL), where
the SceneView desktop leg needs JDK 22.

### 7.2 `io.github.erkko68.filament:filament-compose` directly — rejected for now

The only artifact found that publishes **all five** of our targets, wasmJs included, and it
is what `sceneview-compose-desktop` already depends on. Rejected at v0.4.0: single
maintainer, 44 stars, first published weeks ago, and its desktop module leaks a
build-host-specific `desktop-jvm-macos-arm64` runtime dependency. Adopting it directly would
also mean writing our own viewer layer that SceneView already provides. **Revisit when it
stabilises** — it is the only credible path to a single backend on all five targets.

### 7.3 `<model-viewer>` / three.js in a WebView on every platform — rejected

One asset format and one behaviour across four targets, which is genuinely attractive. It
loads and executes remote JavaScript at runtime, which reads as dynamic code loading against
C5 and widens C6's untrusted-ingress surface; desktop would additionally need a ~100 MB
Chromium (KCEF/JCEF) download.

### 7.4 Hand-rolled per-platform renderers (Filament / SceneKit / three.js), no SDK — rejected

Maximum control, four independent integrations to write and maintain, and Google publishes
no desktop Filament artifact, so desktop would mean building Filament from source. Strictly
more work than §4.3 for a worse result.

### 7.5 Reinterpreting the whole 2D component tree in a 3D scene graph — rejected

Structurally impossible without a rewrite: the renderer is KSP-generated *direct Compose
calls*; there is no intermediate layout IR to re-target.

### 7.6 Pure-Kotlin software rasterizer drawing into Compose `Canvas` — rejected

Zero dependencies, zero interop, true five-target parity, and honest for very low-poly
content. Fails on the actual use case: real models, PBR materials, and interactive frame
rates on mobile.

## 8. Rollout

Each phase is a separate issue, branch and PR, in order. A phase closes only on the stated
acceptance criteria.

| Phase | Scope | Accepts when |
|---|---|---|
| 0 | Spike: `@SduiComponent` on a `commonMain` wrapper delegating to `internal expect`, KSP metadata build green | Generated `catalog.json` contains `Model3D` and `:shared:jvmTest` passes |
| 1 | `anysdui-compose-3d`, `Model3D`, guards entry, contract catalog, conformance test, playground palette + factory, docs | Android renders a GLB on device; other targets render the placeholder; catalog validates against `catalog_definition.json` |
| 2 | Web leg: `WebElementView` + `sceneview-web` | Model renders in the wasmJs playground preview |
| 3 | iOS leg: `SceneViewSwift` package + `SceneViewerBridge.factory` registration in `iosApp` | Model renders on simulator; USDZ served by the sample server |
| 4 | Desktop leg: JDK 22 toolchain | Model renders in `desktopApp` |
| 5 | `callFunction` camera commands; gesture-end write-back; bounded asset cache | Agent-driven `resetCamera` round-trips; cache respects its cap |

### 8.1 Tracking issues

| Issue | Scope | Priority | Depends on |
|---|---|---|---|
| | Adopt this RFC; amend `CONSTRAINTS.md` C1/C3 — **human gate** | P1 | — |
| | Migrate all modules JVM 11 → JVM 21 | P1 | — |
| | `anysdui-compose-3d` module, `Model3D`, placeholders, catalog | P1 | |
| | Android renderer via `sceneview-compose` — **gated dependency** | P1 | |
| | `src` origin allowlist, size caps, viewport cap — security review | P1 | |
| | Server: GLB + USDZ demo assets, per-client format selection | P2 | |
| | Playground editor: palette, defaults, property editors | P2 | |
| | Web renderer via `WebElementView` + `sceneview-web` | P2 | |
| | iOS renderer via `SceneViewSwift` bridge registration | P2 | |
| | Agent camera commands (`callFunction`) + gesture write-back | P2 | |
| | Desktop renderer via `filament-kmp`; JDK 22 — **gated** | P3 | |

The bounded model cache permitted by the C3 amendment (§6) is deliberately unfiled: it is
an optimisation, and filing it before a real asset exists would be speculative.

Phases 1 and 2 are the ones that deliver the product; 3 and 4 are parity. Phase 2 is
sequenced before iOS and Desktop deliberately: the Playground editor runs on wasmJs, so
without it a designer authors 3D screens blind.

## 9. Risks

| Risk | Severity | Mitigation |
|---|---|---|
| SceneView bus factor: ~95% of commits are one maintainer (two accounts) | High | Apache-2.0; `Model3D` wraps the SDK so a backend swap is one file per platform, not a schema migration |
| Release churn: 13 minor releases in 8 weeks | Medium | Pin exactly; treat bumps as routine maintenance, never a floating range |
| Alpha behavioural divergence across renderers | Medium | §4.7 — contract is the intersection, divergences in catalog `instructions` |
| `filament-kmp` 0.8.0 JNI runtimes in the desktop runtime path (transitive, single maintainer, native binaries; 0.4.0 FFM) | Medium | Desktop is Phase 4; declared `implementation` upstream so it never reaches our compile classpath; security review recorded. The build does not enforce jar hashes, so every `sceneview` bump that changes the filament version repeats that review. Upstream's loader reuses the library it extracted to `~/.filament-kmp/` without re-hashing it, and the `filament.library.path` property redirects the load: both trust the local user account |
| Filament calls `abort()`, or the JVM dies in native code, when its Vulkan backend cannot start on Linux (no loader, no driver, no device for the installed drivers); sceneview's Desktop `SceneViewer` always asks for that backend | High | Desktop Linux checks the loader, the driver manifests and a device before composing `SceneViewer` and shows the placeholder instead. The check is a heuristic: some hosts still crash (a broken driver library, a driver that does not match the GPU), and a loader outside every configured library directory gives a false placeholder. The upstream fix is an exception instead of `abort()` |
| No idle parking: the `SceneViewer` façade exposes no `isRendering`, so every mounted viewport holds a live render loop | Medium | Cap concurrent `Model3D` nodes per surface — enforced in `SurfaceHost` and `PlaygroundScenarioHandler`, not the validator, which cannot see the accumulated tree; file upstream request |
| No `surfaceType` control: cannot select TextureView for scrolling containers, while A2UI `List` templates make 3D-in-a-scroller plausible | Medium | Test early in Phase 1; document the limitation in catalog `instructions` if unresolved |
| wasm gap in every candidate | Medium | Phase 2 uses the JS bundle via interop, which sidesteps it |
| Whole-tree recomposition per `updateDataModel` | Low | Verified non-fatal: `ModelSource.Url` is a `data class`, so structural equality lets Compose skip; no model reload per tick |

## 10. Open questions

1. ~~Do we cap concurrent `Model3D` nodes per surface, and at what number?~~ **Resolved:**
   4, as `ModelSourcePolicy.DEFAULT_MAX_CONCURRENT_MODELS`. Not validator-enforced as proposed —
   `CompositeCatalogValidator.validateTree` never delegates to a child's `validateTree` and
   `SurfaceHost` passes only the current message, so the cap lives in `SurfaceHost.apply` (post-merge,
   client) and `PlaygroundScenarioHandler` (per-message, server, which replaces the tree wholesale).
   See `model3d-concurrent-viewport-cap` in `unassigned.md`.
2. ~~Is the model origin allowlist static configuration or served by the agent at handshake?~~
   **Resolved:** static, as `ModelSourcePolicy.allowedOrigins`, per
   `model3d-origin-allowlist-static`. Hop-by-hop redirect pinning and client-side streaming byte ceilings are resolved (see `model3d-redirect-pinned-client-byte-ceiling` in `unassigned.md`).
3. Does the Playground editor need a 3D preview in Phase 1, or is a placeholder acceptable
   until Phase 2?
4. Does raising `jvmTarget` to 21 apply repo-wide or only to the 3D dependency path?

## 11. Verification

- Unit: catalog generation snapshot for `Model3D`; validator rejects a non-http `src`,
  an over-cap size, and an unknown `environment` token.
- Conformance: generated `catalog.json` validates against `contract/a2ui/catalog_definition.json`
  in `A2uiConformanceTest`.
- Integration: `:shared:jvmTest` for playground factory/palette entries.
- Manual, per phase: a model renders on the phase's target, with a screenshot attached to
  the PR per the Android rules in AGENTS.md.

## 12. Evidence

All third-party claims in this RFC were verified against primary sources on 2026-09-05:

- Published targets — Maven Central Gradle module metadata for
  `io.github.sceneview:sceneview-compose:4.34.0`, `sceneview-core:4.34.0`,
  `de.fabmax.kool:kool-core:0.19.0`, `io.github.erkko68.filament:filament-compose:0.4.0`
- Desktop backend and JDK 22 — `sceneview-compose/build.gradle.kts`,
  `SceneViewer.desktop.kt`, `CHANGELOG.md`
- API surface, behavioural divergences, `ModelSource`/`CameraState` shape —
  `sceneview-compose/src/commonMain/...` and the project's `llms.txt`
- `WebElementView` — Compose Multiplatform 1.9.0 release notes (requires the
  `ComposeViewport` entry point, which `webApp` already uses)

Note: the SceneView README's platform table was found to be stale on two rows (it describes
Desktop as a software renderer and omits Desktop from the Compose Multiplatform row);
the build files, changelog and published artifacts agree against it.
