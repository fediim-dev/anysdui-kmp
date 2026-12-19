# AnySDUI roadmap

**Status:** Living document, last updated 2026-12-02. The detailed plan, including decisions, gates and the issue breakdown, is tracked in the issue tracker.

**Sources of truth:**
- Constraints: `CONSTRAINTS.md`.
- Architecture: [Architecture](get-started/how-it-works.md).
- Protocol coverage: [A2UI Conformance](reference/a2ui-conformance.md).

This page summarizes direction and status. It does not restate those documents.

---

## 1. Priorities

Operator decisions, 2026-09-27 and 2026-09-28 (RD-5, RD-27 and RD-28, closing the agent gap):

1. **Conform to the latest A2UI v1.0.** Upstream declared v1.0 stable on 2026-11-06; AnySDUI vendored it first in July 2026 and re-pinned to the stable text. AnySDUI will:
   - pin a specific upstream commit;
   - prove conformance with upstream's own conformance suite;
   - re-pin deliberately as upstream changes.
2. **Be compatible with A2A.** AnySDUI renderers connect to A2A agents over A2A 0.3 and 1.0 and render their A2UI output on Android, iOS, Desktop and Web. **ADK** is limited to a spike until the upstream A2UI agent SDK ships usable v1.0 (RD-27). Today's SDK (0.6.0) produces v1.0 only behind an experiment flag and cannot stream it (SPIKE-00 report). Because no upstream agent emits v1.0 out of the box yet, AnySDUI closes the gap itself in Phase 1: own v1.0 support in the Python agent SDK, and the AnySDUI server as a v1.0 A2A agent (Pillar 4).
3. **Let LLMs generate layouts very fast from AnySDUI catalogs.** Targets (RD-28, amended 2026-11-10): on the server pipeline, first-pass STRICT validity ≥ 90 %, p50 ≤ 5.5 s and p95 ≤ 6.5 s to the first validated surface for ≤ 12 components, and average repair rounds ≤ 0.2; on the direct single call, first-pass ≥ 95 %, p50 ≤ 3.5 s and p95 ≤ 5.5 s; ≤ 12k prompt tokens per catalog on the direct-JSON agent path. Measured per catalog against the eval baseline.

**Non-goals:**
- interoperating with Google's Android renderer (`androidx.a2ui.compose`);
- supporting A2UI 0.9.x, ingress adapters included;
- compact output formats such as Express on the renderer side.

---

## 2. Where AnySDUI stands

### Shipped

- **Protocol and runtime.**
  - The A2UI v1.0 message set (MIG-03; pin in `contract/a2ui/PROVENANCE.md`), over AnySDUI's own WebSocket binding. It replaced the nine message types of the July 2026 draft snapshot.
  - A reactive `DataModel` with RFC 6901 pointers.
  - A `CatalogValidator` with STRICT and LENIENT modes.
  - Multi-catalog surfaces that resolve each component and function call by `catalogId`, then the surface default, and enforce catalog `allowedParents`/`allowedChildren` (MIG-04).
  - Bounded ingress (`CONSTRAINTS.md` C4, C6).
  - Safe defaults for agent input: `SurfaceHost` validates in STRICT with limits, `Model3D` denies model loads until origins are listed, and agent-supplied shader source runs only behind a host opt-in.
  - Catalogs added to a live surface with `SurfaceHost.addCatalog`.
  - Upstream's v1.0 conformance suite runs at each re-pin; current pass and known-failure counts are in [A2UI Conformance](reference/a2ui-conformance.md#upstream-conformance-suite-v10).
- **Compiler.**
  - KSP generates catalogs and renderers.
  - Component and property descriptions come from KDoc, and CI gates catalog documentation.
  - Eight component-emitting catalogs ship 119 components (`compose-foundation` 23, `compose-material3` 60, `compose-3d` 1, `compose-charts` 4, `compose-cupertino` 28, `compose-markdown` 1, `compose-mcp` 1, `compose-xr` 1), alongside `anysdui-compose-media` (`Video` and `AudioPlayer` extensions). `anysdui-compose-markdown` renders full GFM with code highlighting and opt-in, bounded images; Mermaid and LaTeX rendering were spiked.
- **3D models** (RFC-0001): `Model3D` on Android, iOS, Web and Desktop. Desktop renders through sceneview's Filament JNI path on JDK 21, except on macOS x64, which draws the placeholder.
- **Theming and states** (RFC-0002):
  - Shipped, rollout Seq 1–15: extended modifier operations, a runtime `ThemeSpec`, component states, `Checkable.checks`, DTCG and AGenUI token import (`anysdui-theme-import`), and the runtime theming docs.
- **AI helper** (RFC-0003 §13):
  - AIH-01 to AIH-08, AIH-10 and AIH-11 shipped, measured against the golden-prompt eval baseline.
  - AIH-09 is backlog.
  - BYOK behind an HTTPS reverse proxy: the first `X-Forwarded-Proto` value counts as TLS only with `AI_TRUSTED_PROXY=true` (security ruling in the consult); see the `AI_TRUSTED_PROXY` row in Server configuration.
  - RFC-0003 §§1–11 are still proposed.
  - Platform design guides: renderers send an untrusted `anysduiPlatform` hint, and the server and `anysdui-agent` add a core guide plus a per-platform overlay to the prompt.
- **Tooling.** Commercial AnySDUI Studio web workspace ([Hosted BYOK Demo](https://studio.anysdui.dev) and [Self-Hosted Studio Pro](https://anysdui.dev/pricing.html)), adaptive companion apps, device pairing, and Arize Phoenix tracing. The Studio apps moved out of this repository into their own private repository on 2026-11-29.
- **Publishing.**
  - `dev.fediim` artifacts (`1.0.0-alpha04`, 2026-11-29, the first release on Maven Central) publish to **Maven Central** (`mavenCentral()`, plus `mavenLocal()` and optional GitHub Packages `-SNAPSHOT` builds; `CONSTRAINTS.md` C7, [Publishing](guides/release/publishing.md)). The release publish waits for tests and a human approval.
  - Every published code module has an ABI dump and a Dokka API reference; `anysdui-runtime` uses explicit API mode. Releases follow `CHANGELOG.md` and the compatibility policy in `COMPATIBILITY.md`.

### Open issues on the roadmap

| Issue | Status |
|---|---|
| Catalog component search for LLM generation | Phase 2, only if the Phase 1 KPI numbers show the server pipeline needs it |
| LangChain4j writer backend | Backlog |

---

## 3. Pillars

Pillars keep their original numbers. Pillar 4 is the top priority.

### Pillar 4: A2UI v1.0 conformance and A2A compatibility (top priority)

*Replaces the former "Google A2UI interoperability" pillar.*

**Why.** Standard A2UI agents and prompts target the upstream spec and its basic catalog. AnySDUI's message envelope follows v1.0 since MIG-03, its component resolution since MIG-04 and its theme carrier since MIG-06. Its generated catalogs follow v1.0 since MIG-05, but `CatalogValidator` still loads catalogs in the older shape (a v1.0 loader exists since MIG-05b and is not wired in), it had no basic catalog and spoke only its own transport (both since added: `compose-foundation` and the A2A client). Upstream publishes a language-neutral conformance suite (281 core cases at the pin, 195 applicable to a v1.0 renderer). AnySDUI runs it since MIG-00, and every case it fails is listed with its fixing issue; see [A2UI Conformance](reference/a2ui-conformance.md).

**What changes.**

- **Spec migration.** Since the July snapshot, the v1.0 draft has made these changes (the upstream [evolution guide](https://github.com/google/A2UI/blob/main/specification/v1_0/docs/evolution_guide.md) has the full list):
  - replaced `callFunction` with `callRendererFunction` and `callAgentFunction` and their responses, and removed `actionResponse` (done in MIG-03);
  - removed `surfaceProperties`, which carried AnySDUI's theme. The theme now rides `createSurface.metadata.extensions.anysdui_theme` (done in MIG-06); a host that holds the catalog's extension file also checks the theme against its `$defs.ThemeSpec`;
  - resolves each component through its own `catalogId`, then the surface default (done in MIG-04);
  - requires `protocolVersion` in catalogs;
  - returns `ValidationResult` objects from checks;
  - added `live` and `hidden` accessibility attributes.
- **Basic catalog.** A new catalog whose 18 components match the upstream basic catalog's schemas exactly. Renaming Material 3 components isn't enough, because the upstream components take different properties. For example, `Button` takes `child` and `action`, while `M3ElevatedButton` takes `content` and `onClick`.
- **Expressions and functions.**
  - A synchronous expression engine for `formatString`, supporting nested calls and escapes, plus `and`, `or` and `not`.
  - `formatNumber`, `formatCurrency`, `formatDate` and `pluralize`, en-US first; locale-aware output shipped.
- **A2A.** A Kotlin Multiplatform A2A client for renderers:
  - It speaks A2A 1.0, the stable spec, and A2A 0.3, which agents built with the A2UI agent SDK still use.
  - It carries A2UI messages in `application/a2ui+json` data parts, one message per part or a list, as the spec and the SDK differ. It also accepts the deprecated `application/json+a2ui`, which the shipping SDK's ADK converter still stamps on v1.0 parts (spike report, finding 4).
  - It sends the renderer's supported catalogs with every message, and its catalog bundles as `inlineCatalogs` when the agent accepts them (Pillar 3).
- **ADK.** The shipping A2UI agent SDK (0.6.0) emits valid v1.0 only behind an experiment flag and only on its payload-fixer path, not through its stream parser. Its stream parser drops every v1.0 `updateComponents`, and it has no 1.0 basic catalog. The upstream ADK samples run 0.8 and 0.9. The SPIKE-00 report records the details and a prepared v1.0 parser fix. The live end-to-end run is filed once a released SDK meets the report's trigger conditions (RD-27).
- **Closing the agent gap ourselves** (operator, 2026-09-28):
  - **A. Own v1.0 support in the Python agent SDK — P1, Phase 1.** A v1.0 streaming parser and a 1.0 basic-catalog path on top of `a2ui-agent-sdk`. The ADK spike delivered the parser as a sample (`adk-a2ui-agent/parser_v10.py` in [anysdui-samples](https://github.com/fediim-dev/anysdui-samples)). The basic-catalog path and the upstream pull request are prepared in `adk-a2ui-agent/UPSTREAM_PR.md` there and wait for operator approval to be opened. About 2–4 agent-hours.
  - **B. The AnySDUI server as a v1.0 A2A agent — P1, Phase 1.** Agent card, JSON-RPC and SSE, task store, A2UI data parts, capability negotiation and the action round trip, on top of the existing AI layout pipeline. It is the live v1.0 agent the renderer client is tested against, and it makes AnySDUI's scenarios and pipeline reachable from any A2A client, ADK orchestrators included. About 25–40 agent-hours across the envelope migration, the A2A model and the server binding. Shipped with bearer-token authentication; push notifications are not served (`ListTasks`).
  - **C. A general Kotlin agent SDK for third-party agents — P3, Phase 5 spike.** Prompt generation, parsing, validation and skills for any catalog at v1.0. Spiked in AGT-00, whose report recommended parking it; the operator ordered the build on 2026-10-10, and it is in progress under RFC-0008 (issues labelled `kotlin-agent-sdk`). `dev.fediim:anysdui-agent` publishes since `1.0.0-alpha04` with Direct JSON repair, streaming, skill export and design guides; `anysdui-agent-a2a` is exported but not yet published (RFC-0008 AD-11). Estimated at about 40–70 agent-hours on 2026-09-28; the spike sizes it at 52–88 without the Express format.
- **Evidence.**
  - Upstream's conformance suite runs in CI with a known-failures list that may only shrink.
  - Recorded and spec-derived A2A conversations are replayed against the client in CI on every PR.
  - The AnySDUI server, as a v1.0 A2A agent, drives the renderer end to end.

**Gates.**
- RFC-0004 (A2UI v1.0 conformance, A2A/ADK and LLM-fast catalogs, one RFC): accepted.
- Amendments to C2, and to C7 for `anysdui-compose-foundation` and `anysdui-a2a`: applied with RFC-0004.

### Pillar 1: Figma-to-AnySDUI pipeline

**Why.** Connect designers' Figma libraries to AnySDUI catalogs and themes.

**Plan.**
1. Start with the DTCG token importer (RFC-0002 Seq 14): Figma → DTCG → `ThemeSpec`. Shipped as `anysdui-theme-import`.
2. Then a Figma variables exporter, a token drift gate in CI, a KotlinPoet scaffold generator for `@SduiComponent` stubs, and visual regression checks.
3. Then send Figma screens straight to devices: a plugin pushes a frame and the frames its prototype links reach to a company's own server, which expands uncoded components, validates the flow and shows it in a playground room, on share-link viewers and in a screen library for agents (RFC-0012).

**Constraints.**
- Figma's Variables REST API is limited to full members of Enterprise organizations. A development plugin runs on every plan; a private plugin needs Organization or Enterprise (RFC-0007 §3).
- Only tokens and layouts update without an app release. New or changed components are compiled code (C5).
- The pipeline is a clean-room implementation, and its tooling module doesn't publish.

**Gate.** RFC-0007 (Figma pipeline, accepted) and RFC-0012 (Figma screens to devices, accepted).

### Pillar 2: Visual Studio 2.0

**Shipped:**
- palette drag-and-drop;
- AI edits applied as patches to a selected component;
- previewed results applied against a revision;
- playground source files split by responsibility;
- a command model with undo/redo;
- click-to-select on the canvas, a "Bind to State" toggle per property, and a Mobile/Tablet/Responsive preview switch;
- a data-binding builder that picks paths from the data model, marks unresolved or mistyped paths and creates a missing one;
- a side-by-side multi-device preview ("All": mobile and tablet frames at once).

The Studio lives in its own repository since 2026-11-28; this pillar is tracked there.

**Next:** drop zones, sizing handles, an in-context AI prompt and a catalog-driven gallery (needs component examples, Pillar 3).

Multiplayer editing needs user identity, which RFC-0003 §13.6 lists as a non-goal, so it gets its own RFC.

### Pillar 3: LLM-fast catalogs (Phase 1, track 1E)

**Why.** Agents prompt from the catalog. Upstream's agent SDK renders the whole envelope, common types and catalog schema into the system prompt, about 12.5k tokens in upstream's own evals, and relies on few-shot examples per catalog. Before LLM-01 AnySDUI catalogs carried descriptions but no examples and a one-line `instructions`. Catalog size and quality are the levers AnySDUI owns; they serve both external agents and AnySDUI's own server pipeline.

**Shipped:** KDoc harvesting, the CI documentation gate, and generated agent skills per catalog in `contract/skills/`, produced with upstream's skill generator. LLM-01 added `@SduiExample` and `@SduiUsage`, `x-example` per component, `examples/*.json` for the Material 3 and foundation catalogs, checked in the build and validated in STRICT in the server tests, and 600–1,200-character `instructions` for every catalog. The server pipeline already sends a component index plus per-component detail rather than the whole schema, which is why its p50 sits at 1.4–2.2 s.

**Phase 1** (RFC-0003 rollout Seq 4 and 11; Seq 3 already shipped):
- a self-contained catalog bundle that is itself a valid catalog definition and doubles as the A2A `inlineCatalogs` payload;
- a KPI harness in aiEval that reports the RD-28 targets per catalog and writer, with an offline prompt-size check in CI.

**Phase 2** (Seq 5 and 9): the generation profile for structured output, and catalog endpoints. Component search only if the KPI numbers show the pipeline needs it.

**Gate.** The operator accepts RFC-0003 §§4.1–4.5 and §12 and lifts the §13.6 non-goal on the bundle. Every change must improve the eval baseline.

### Pillar 5: Performance and streaming

- **State.** Benchmark `DataModel` bindings under high-frequency writes before changing the state architecture. Benchmarked in PRF-00 (results): the RD-9 trigger was met once in three runs, so PRF-01 was filed. Its re-runs met no criterion in five runs, two idle and three near-idle (results), so no sharding RFC is drafted; PRF-01 was closed as completed on 2026-10-18 after its idle-host re-runs were recorded. Per-path invalidation on write makes a write recompose only its readers: 1.00 compositions per write, down from 199. A per-path `derivedStateOf` attempt was measured slower and not adopted. Template lists recompose only the changed row since template rows: 1.00 compositions per write in `template-500`, down from 499 after per-path invalidation. C4 still names `derivedStateOf`; the amendment proposed with per-path invalidation awaits the operator.
- **Rendering.** `updateComponents` costs scale with the batch, an update recomposes only the component it changes, scrolling template lists are keyed by item id and drawn lazily, and unchanged render, decode and reconnect work is skipped. Streaming, themed, template-list and large-surface benchmarks guard them.
- **Streaming.** A2A streams whole A2UI messages as the agent produces them, which gives progressive rendering. Parsing partial tokens on the client isn't planned: it conflicts with the AI helper's all-or-nothing preview and apply, and with C6.

### Pillar 6: Motion and micro-interactions

Motion is a non-goal of RFC-0002, so it has its own RFC-0006, accepted on MOT-00, covering:
- duration, easing and spring tokens in `ThemeSpec`;
- state transitions, and enter and exit for list children;
- the platforms' reduce-motion settings (shipped);
- bounded durations.

### Pillar 7: Spatial computing and XR

- **Android XR.** An opt-in catalog (`anysdui-compose-xr`) built on Jetpack XR Compose (`1.0.0-rc01`), specified in RFC-0013. Spiked in XR-00 (report, verdict: proceed with an RFC; closed at the three-day timebox by operator decision, with the emulator run moved to implementation). Other targets draw a 2D fallback or a placeholder that names the platform and the reason (C1).
- **Surface settings.** XR panel settings (`anysdui_xr_panel`) travel in `createSurface.metadata.extensions` and are retained on `SurfaceState.extensions` (RFC-0013 §3–§4), now that `surfaceProperties` is gone.
- **visionOS.** No Compose Multiplatform visionOS target was found, and C1 doesn't include visionOS. A native SwiftUI renderer of the A2UI wire was spiked in XR-01 (report, verdict: park). Upstream A2UI's official Swift renderer can draw basic-catalog surfaces from AnySDUI over C2. Since 2026-11-09 it has tagged Swift releases (`v0.13.0+swift` on 2026-12-01), but it declares and builds iOS and macOS only, not visionOS. Reopen when an upstream Swift release builds visionOS in its CI, and an AnySDUI-specific catalog is needed in Swift.

**Gate.** A spike first, then RFC-0013.

### Pillar 8: Domain catalogs, edge AI and distribution

- **Charts and Cupertino catalogs.** Charts: Vico decided and delivered. Cupertino: hand-built on Compose foundation and delivered. Scope: plans/charts-and-cupertino-catalogs.md.
- **On-device generation.** Spike v1 ran on 2026-10-12 (EDG-00 report, verdict: park) with free-form Direct JSON at `0%` first-pass validity. **Spike v2 ran on 2026-12-17** on a Pixel 11 (Tensor G6, Android 17) with `litertlm-android:0.20.1`, `litert-npu-runtime-google-tensor:2.4.1`, and `gemma-4-E2B-it_Google_Tensor_G6.litertlm` across `38` scenarios (report, results CSV, verdict: **iterate**): constrained `semantic` (`SemanticSpecSchema` + `SemanticLayoutSynthesizer` + `RepetitionPenaltyConfig(1.15f)` + whitespace-stall guard) reached **`100.0%` (`19/19`) first-pass `STRICT` validity** on `golden_new` and **`100.0%` (`5/5`)** on `edge_specific`, **`0` Skiko hard geometry defects**, steady `30.5–31.3 tok/s` at thermal status `0–1` (`~650–723 MB` PSS) with `0` crashes over a sustained 20-prompt sweep, and verified live on-device Material 3 rendering via `EdgeAiInspectorActivity`. Latency (`p50` `7.27 s`, `TTFP` `1.93 s`) is the only remaining gap to the `5.0 s` / `1.5 s` GO bar; Tensor G6 GPU remains corrupt on `0.20.1`. Offline mode remains an RFC-0003 §13.6 non-goal.
- **Public release.** Open-core split separating the 25-module Apache-2.0 SDK (`fediim-dev/anysdui-kmp`) from commercial Studio:
  - packages renamed to `dev.fediim.anysdui` (shipped);
  - KGP ABI validation baselines on every published code module;
  - a public export of the SDK, checked by its own `make verify` and CI, into a freshly created public repository;
  - `1.0.0-alpha04` published to Maven Central alongside the Hosted BYOK Studio Demo (`https://studio.anysdui.dev`) and Self-Hosted Studio Pro (`https://anysdui.dev/pricing.html`).
- **Brownfield embedding.** Compose and SwiftUI only: Android hosts call the `SduiSurface` composable, and iOS hosts add a Swift package with a SwiftUI view, which needs macOS CI. `View` and `Fragment` wrappers are not supported.

---

## 4. Phases

Phases close on exit criteria, not on dates. Sizing for agent execution (2026-09-28): Phase 1 is about 100–150 agent-hours; calendar time is set by the RFC sitting and the merge cadence, not by coding. Per-issue sizing is kept in the issue tracker.

| Phase | Theme | Exit criteria |
|---|---|---|
| 0 | Correct the baseline | This roadmap corrected. RD-5, RD-27 and RD-28 recorded; the remaining Phase 1 decisions made there. GitHub Actions billing restored. |
| **1** | **A2UI v1.0 + A2A + LLM-fast catalogs** | (1) Every applicable upstream core conformance case passes in CI (the applicable cases defined in [A2UI Conformance](reference/a2ui-conformance.md#upstream-conformance-suite-v10); cases that test a v0.8 or v0.9 format are skipped), with an empty or operator-waived known-failures list. (2) Generated catalogs validate against the pinned v1.0 catalog schema, and the basic catalog matches upstream. (3) AnySDUI's A2A client renders a basic-catalog form on Android, iOS, Desktop and Web from a v1.0 A2A agent over both A2A 0.3 and A2A 1.0, and user actions round-trip, proven by recorded and spec-derived fixtures replayed in CI and end to end against the AnySDUI server acting as a v1.0 A2A agent; ADK is covered by the spike report only. (4) The RD-28 KPIs are met for the basic and M3 catalogs. (5) Security reviews pass for regex checks and A2A credentials. |
| 2 | Studio foundations, tokens, the rest of RFC-0003, live ADK | Undo/redo and DTCG import work. Generation profile and catalog endpoints shipped. Locale-aware formatting functions pass their conformance cases. The playground connects to A2A agents. The live ADK end-to-end run lands once a released agent SDK meets the SPIKE-00 trigger conditions. Benchmark numbers are recorded. |
| 3 | Design pipeline, measured performance, M3 parity | Figma token drift gate in CI. Material 3 content and navigation components shipped. Motion RFC decided. |
| 4 | Distribution and platform reach | Public-release decision made. Packages renamed (shipped) and ABI-checked (shipped) before the first external release. iOS Swift package with a SwiftUI view shipped. |
| 5 | Frontier | Spike reports for Android XR, edge AI and collaboration, each ending in "proceed with an RFC" or "park". |

```mermaid
flowchart LR
  PH0["Phase 0 · Correct the baseline"] --> PH1
  subgraph PH1["Phase 1 · A2UI v1.0 + A2A + LLM-fast catalogs"]
    T1A["1A · A2UI v1.0 migration"]
    T1B["1B · Basic catalog"]
    T1C["1C · A2A client + server (ADK: spike only)"]
    T1D["1D · Hardening"]
    T1E["1E · LLM-fast catalogs"]
    T1A --> T1B
    T1A --> T1C
    T1A --> T1E
    T1B --> T1E
  end
  PH1 --> PH2["Phase 2 · Studio, tokens, live ADK"]
  PH2 --> PH3["Phase 3 · Design pipeline, performance, M3"]
  PH3 --> PH4["Phase 4 · Distribution and reach"]
  PH4 --> PH5["Phase 5 · XR, edge AI, collaboration"]
```

---

## 5. Decisions needed

Every decision is tracked in the issue tracker.

**Decided (2026-09-27 and 2026-09-28):** the A2UI version target; ADK limited to a spike until the agent SDK ships v1.0; the generation KPIs; closing the agent gap ourselves, with own v1.0 support in the Python agent SDK and the server as a v1.0 A2A agent at P1, and a general Kotlin agent SDK at P3.

**Decided on 2026-09-29 through RFC-0004 (decision record):** every RFC-0004 decision, including the Phase 0 items tracked here:
- RFC-0003 acceptance for examples and the bundle;
- ratifying the spec pin and update policy that MIG-00 implemented;
- the protocol API break policy, a hard break.

RFC-0004 §13 lists the rest.

**Open, gating Phase 1 (to be decided):**
- the deconstruction strategy.

---

## 6. Summary

Every item links its issues. Phase 1 items are filed with implementation plans awaiting review. Later phases have one gate, RFC, spike or scoping issue each; their implementation issues are filed when that gate closes.

| Initiative | Priority | Phase | Gate | Issues |
|---|---|---|---|---|
| A2UI v1.0 migration (pinned stable spec) | P1 | 1 | RFC-0004 | |
| Basic catalog and expression engine | P1 | 1 | RFC-0004 | |
| A2A compatibility for renderers (ADK: spike only) | P1 | 1 | RFC-0004 | |
| Own A2UI v1.0 support in the Python agent SDK (option A) | P1 | 1 | Parser delivered as a sample in the ADK spike; upstream PR prepared, awaiting operator approval | |
| AnySDUI server as a v1.0 A2A agent (option B) | P1 | 1 | RFC-0004 | |
| LLM-fast catalogs (examples, bundle, skills, KPIs) | P1 | 1 | RFC-0004, RFC-0003 acceptance | |
| Security hardening (regex checks) | P1 | 1 | Security review | |
| Hardening: split oversized modules | P1 | 1 | — | |
| Docs build and register hygiene | P2 | 1 | — | |
| Live ADK end-to-end run | P1 | When a released SDK meets the SPIKE-00 trigger conditions | RD-27 | Filed when a released SDK meets the SPIKE-00 trigger conditions |
| Playground A2A connect mode | P2 | 2 | — | |
| Locale-aware formatting functions (shipped) | P2 | 2 | — | |
| Generation profile and catalog endpoints | P2 | 2 | RFC-0003 acceptance | |
| BYOK behind a reverse proxy | P2 | 2 | Security review | |
| Studio 2.0 foundations (file split, undo/redo) | P2 | 2 | — | |
| DTCG and AGenUI token importers | P2 | 2 | — | |
| Runtime theming docs (RFC-0002 Seq 15) (shipped) | P2 | 2 | — | |
| Component search | P2 | 2, only if the KPIs show a need | — | |
| Figma exporter, drift gate, scaffold generator | P2 | 3 | RFC-0007 | (RFC, accepted; FIG-02 filed; FIG-03 to FIG-06 to be filed) |
| Figma screens to devices | P1 | 3 | RFC-0012 | (RFC, accepted) |
| State benchmark, then a sharding RFC if needed | P2 | 2–3 | C4 amendment | (shipped) (PRF-01: five re-runs, two idle and three near-idle, met no criterion, so no RFC) (per-path recomposition isolation, shipped) (template lists, shipped) |
| Material 3 parity (content, navigation, overlays) | P2 | 3 | — | (scoping, scope) (M3P-01 content tier, delivered) (M3P-02 navigation tier, delivered) (M3P-03 overlay tier, delivered) |
| Motion and transitions | P3 | 3 | RFC-0006 | (RFC, accepted; MOT-01 to MOT-05 (state transitions, enter and exit for children, reduce motion, Playground editor) filed, the rest to be filed; the `setTheme` themePolicy prerequisite is fixed) |
| Public release, package rename, Maven Central | P2 | 4 | Open-core SDK split & Maven Central `1.0.0-alpha04` release (C7) | (decision) (`1.0.0-alpha04` on Maven Central, shipped) |
| Brownfield Android and iOS embedding | P3 | 4 | Public-release decision | (scoping) (SDK-02, SwiftUI) |
| Charts and Cupertino catalogs | P3 | 4 | Per-catalog decision | (scoping, scope) (charts, Vico, delivered) (Cupertino, hand-built, delivered) |
| Android XR, edge AI, collaboration | P3 | 5 | Spikes, then RFCs; Android XR: RFC-0013; collaboration: RFC-0011 | (Android XR spike, proceed with an RFC) (visionOS SwiftUI spike, parked) (Edge AI Spike v2 Pixel 11 NPU, iterate — 100% STRICT, 3/4 GO bars) (RFC-0013)– (`XR-03`–`XR-05`) |
| General Kotlin agent SDK for third-party agents (option C) | P3 | 5 | In progress under RFC-0008; spike report | (spike) (RFC) (`anysdui-agent` published in `1.0.0-alpha04`) |
| A2UI v1.0 MCP topologies, bug fixes, and extensible rendering | P2 | 4–5 | RFC-0014 (proposed) | (RFC-0014) |
