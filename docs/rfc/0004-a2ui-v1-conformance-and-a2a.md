# RFC-0004 — A2UI v1.0 conformance, A2A and LLM-fast catalogs

| | |
|---|---|
| **Status** | **Accepted — every decision is binding** (operator, 2026-09-29 decision record; the Phase 0 items RD-6, RD-7, RD-17, RD-19 and RD-26 are also noted). Three decisions differ from the draft's recommendation, and the text below states the decided form: RD-19 (a hard break), A.6 (no alias window) and RD-30 (every registered catalog). A stage-2 review round settled four more points with the operator (addendum): the `hello` frame, resolution limited to advertised catalogs, the `setTheme` policy sequencing, and the server-side catalog limits. §13 is the decision record. The §12 amendments are applied in the same PR. |
| **Date** | 2026-09-29 |
| **Affects** | `CONSTRAINTS.md` C2, C7 (and the C1 rationale's module list, updated later by BAS-01 and A2A-01) · `anysdui-protocol` · `anysdui-runtime` · `anysdui-processor` · every catalog module · new modules `anysdui-compose-basic` and `anysdui-a2a` · `server` · [RFC-0002](0002-theming-styling-and-states.md) §5.6, §14.3 · [RFC-0003](0003-llm-grade-catalogs.md) status, §13.6 |
| **Supersedes** | — |
| **Related** | [Roadmap](../roadmap.md) · SPIKE-00 report · [A2UI conformance](../reference/a2ui-conformance.md) · roadmap plan and decision records on the roadmap review |
| **Tracking issues** | This RFC. Implemented by MIG-03, MIG-04, MIG-05, MIG-06, MIG-07, BAS-01..05, A2A-01..06, LLM-01/02/04 |

---

> **Amendment (2026-11-07):** `CONSTRAINTS.md` C2 now names the stable A2UI v1.0 specification, not the release candidate (operator approval 2026-11-07).

## 1. Summary

AnySDUI moves to the A2UI v1.0 release candidate, speaks A2A to third-party agents, and makes its catalogs fast for models to generate against. This RFC collects every decision those three moves force into one document, so that they can be accepted in one operator sitting and then implemented under spec-lock.

- **Chapter A (A2UI v1.0):** the spec pin, the API break policy, the theme carrier, `catalogId` resolution, the function-call messages, the `model3d.*` renames, the basic catalog and the WebSocket binding.
- **Chapter B (A2A and ADK):** wire versions and bindings, the `anysdui-a2a` module, extension handling, the conversation model, the ADK gap, credentials, ingress bounds, the API sketch and the test strategy.
- **Chapter C (LLM-fast catalogs):** where examples and `instructions` come from, which catalogs are advertised by default, the accepted KPIs, and a non-goal.

Each decision carries its tag from the roadmap-review plan:

- **reversible**: the ledger records it and work proceeds;
- **irreversible**: it changes a published contract;
- **gated**: it adds a dependency, auth or CI toolchain.

A decision this RFC adds that the roadmap review did not cover is marked **new**.

### 1.1 Decisions at a glance

| ID | Decision | Section | Tag | Status |
|---|---|---|---|---|
| RD-5 | A2UI target: v1.0 RC, pinned; no 0.9.x | A.1 | — | decided comment |
| RD-17 | Pin `c2d84268ff` and watch upstream for drift | A.1 | reversible | implemented; **ratified** |
| RD-19 | Protocol API break policy: a hard break in one minor bump | A.2 | irreversible | **accepted** |
| RD-18 | Theme carrier in `createSurface.metadata.extensions` | A.3 | irreversible once published | **accepted** (key `anysdui_theme`) |
| — | `catalogId` resolution order | A.4 | reversible, **new** | **accepted** |
| — | Function-call messages replace `actionResponse` | A.5 | follows the RC | **accepted** |
| — | `model3d.*` renamed to UAX #31 names, as a hard break | A.6 | irreversible once published | **accepted** |
| RD-2 | Basic catalog in a new module `anysdui-compose-basic` | A.7 | irreversible | **accepted** |
| RD-3 | `Image.url` loading through Ktor and `decodeToImageBitmap` | A.7.4 | gated | **accepted** |
| — | Markdown subset and `svgPath` bounds | A.7.2–A.7.3 | reversible, **new** | **accepted** |
| RD-25 | WebSocket binding kept and aligned | A.8 | reversible | **accepted** |
| RD-26 | Test-scoped schema/YAML dependency in `jvmTest` | A.8 | gated | implemented; **ratified** |
| RD-21 | A2A 0.3 and 1.0, JSON-RPC + SSE first | B.1 | reversible | **accepted** |
| RD-22 | New published module `anysdui-a2a`, exposing Ktor at `api` scope | B.2 | irreversible, gated (dependency) | **accepted** |
| RD-27 | ADK limited to a spike until the agent SDK ships v1.0 | B.5 | — | decided comment |
| RD-20 | Close the agent gap ourselves (options A, B, C) | B.6 | — | decided comment |
| — | A2A-05 inbound access control and inline-catalog handling | B.6 | gated (auth), **new** | **accepted** |
| RD-23 | A2A credentials supplied by the host | B.7 | gated | **accepted** |
| — | A2UI extension handling and conversation model | B.3–B.4 | reversible, **new** | **accepted** |
| — | A2A ingress bounds | B.8 | reversible, **new** | **accepted** |
| RD-24 | Recorded fixtures per PR; no Python in PR CI | B.10 | gated | **accepted** |
| RD-6, RD-7 | RFC-0003 acceptance; `@SduiExample`/`@SduiUsage` | C.1 | operator (RD-6); irreversible, public API (RD-7) | **accepted** |
| RD-29 | Sources of examples and `instructions` | C.1 | reversible (the sibling Markdown file) | **accepted** |
| RD-30 | Default advertised catalogs: every registered catalog | C.2 | reversible | **accepted** |
| RD-28 | Generation KPIs | C.3 | — | decided in a roadmap-review comment; amended 2026-11-10 |

Two other roadmap-review decisions sit outside this RFC:

- **RD-4** (locale data) is decided in FN-02: platform formatters through `expect`/`actual` for the device locale, with a bundled CLDR plural table only on platforms without a plural API (JVM, iOS).
- **RD-16** (the hop-trust ruling) is decided.

**RD-1** (rolling-wave filing) is not an RFC-0004 topic, and its confirmation stays.

## 2. Motivation

1. **The July draft is gone.** The RC changes the envelope in several ways ([A2UI protocol, "Changes from previous versions"][a2ui-protocol]):
   - It adds bidirectional function-call messages.
   - It removes theme properties ("Decoupled Branding").
   - It closes catalog and wire objects under `additionalProperties: false`.
   - It requires UAX #31 names for every catalog entity.

   `anysdui-protocol` still models the July shapes. `CreateSurface.surfaceProperties` is at `anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:49`, and `Action.wantResponse`/`ActionResponse` are at `:147` and `:205`. MIG-00 vendored the RC and runs its conformance suite, so the gap is now measured rather than guessed ([A2UI conformance](../reference/a2ui-conformance.md)).
2. **Agents speak A2A, not AnySDUI's WebSocket.** The reference agent stack, ADK with `a2ui-agent-sdk`, delivers A2UI inside A2A `DataPart`s. SPIKE-00 recorded that this works over A2A 0.3, with caveats (spike report, "Verdict"). A renderer that only speaks AnySDUI's WebSocket cannot talk to those agents.
3. **Generation speed is a product requirement.** RD-28 set the KPIs (C.3). The hosted-model baseline is p50 1.42–2.15 s (AI helper baseline, latency row). The levers AnySDUI owns are catalog quality and size (Chapter C).

## 3. Sources

Every factual statement in this RFC cites one of these. They are pinned, and none of them is vendored by this RFC.

| Label | Source | Pin |
|---|---|---|
| [a2ui-protocol] | `specification/v1_0/docs/a2ui_protocol.md` | google/A2UI `c2d84268ff41d35e0fba8503ad693c963179ec7f` |
| [a2ui-ext] | `specification/v1_0/extensions/a2a/docs/a2ui_extension_specification.md` | same |
| [a2ui-basic] | `catalogs/basic/v1/basic_catalog_implementation_guide.md` | same |
| Schemas | `contract/a2ui/*.json`, byte-identical to the pin (`contract/a2ui/PROVENANCE.md`) | same |
| [a2a-1.0], [a2a-1.0-proto] | `docs/specification.md`, `specification/a2a.proto` | a2aproject/A2A `v1.0.1` = `3303592588e388e62e0f69f701af531d2f4e3991` |
| [a2a-0.3], [a2a-0.3-ext] | `docs/specification.md`, `docs/topics/extensions.md` | a2aproject/A2A `v0.3.0` = `8d57eba286de756176892518a8fc39b0ac2ccefb` |
| [adk] | `pyproject.toml` | google/adk-python `v2.10.0` (the version SPIKE-00 resolved) |
| [kotlin-sdk] | `kotlin/agent_sdk_legacy/build.gradle.kts` | google/A2UI `c2d84268ff` |
| [cmp-decode] | `components/resources/library/src/commonMain/kotlin/org/jetbrains/compose/resources/ImageDecoders.kt` | JetBrains/compose-multiplatform `v1.12.0` (`gradle/libs.versions.toml:13`) |
| Spike | SPIKE-00 report and `contract/fixtures/a2a/adk-0.3-a2ui-1.0/` | `main` at `a6ee0d2` |

Where the RC's prose and its schemas disagree, this RFC follows the schemas, because they are what the conformance suite checks. Examples are in A.5 and B.3.

---

## 4. Chapter A — A2UI v1.0

### A.1 Pin and update policy (RD-5, RD-17)

**Decided (RD-5):** target the latest v1.0 RC, pinned. There is no 0.9.x support, and interop with Google's renderers is out of scope.

**Implemented; ratified (RD-17):**
- AnySDUI pins google/A2UI `c2d84268ff` (`contract/a2ui/PROVENANCE.md`).
- `tools/check-a2ui-drift.mjs` compares the vendored files with the pin, and with `--upstream --ref main` compares the pin with upstream.
- `.github/workflows/a2ui-drift.yml` runs weekly (`cron: "17 6 * * 1"`) and opens or updates one issue titled "A2UI upstream drift". The watched paths include `python/a2ui_agent`, which is the agent-SDK drift watch RD-27 depends on.
- A re-pin is a PR with the conformance suite green that updates `contract/a2ui/PROVENANCE.md`. The C2 text (§12.1) names the pin through that file, not by SHA, so a re-pin is not a register amendment. AnySDUI moves to stable 1.0 when upstream tags it.
- The ledger entry `a2ui-rc-pin-323` records the ratification (§12.5).

### A.2 Protocol API break policy (RD-19) — accepted: hard break

**Decision (the operator's, over the drafted recommendation):**
- The wire follows the RC now.
- Kotlin renames and removals in the published `anysdui-protocol` and `anysdui-runtime` are a hard break: old names are removed or renamed in one pre-1.0 minor bump, with no `@Deprecated` cycle and no binary bridges. The current version is `0.1.0-SNAPSHOT` (`gradle.properties:14`).

**Why:** the wire has no deprecation path, because the RC schemas are closed. A deprecated Kotlin type with no RC equivalent, such as `ActionResponse`, would still compile but would never arrive. While the artifacts are pre-1.0, a hard break costs less and leaves no dead code.

**Rejected alternative:** one deprecation cycle: old names `@Deprecated` for one minor release, with `@Deprecated(level = DeprecationLevel.HIDDEN)` bridges as in the pairing-mode lesson. It spares callers one compile break, but it keeps names that can no longer carry behaviour.

**Tag:** irreversible (public API). It blocks MIG-03.

### A.3 Theme carrier (RD-18) — accepted

The RC removed `surfaceProperties`. The theme needs another home at surface creation.

**What the RC offers.** `createSurface` accepts `metadata.extensions` (`contract/a2ui/agent_to_renderer.json`, `CreateSurfaceMessage`: the properties are `surfaceId`, `catalogId`, `sendDataModel`, `components`, `dataModel` and `metadata`). The rules in [a2ui-protocol] ("Extensions") are:
- renderers MUST ignore extension keys they do not recognise;
- keys MUST be UAX #31 identifiers, and `a2ui_` is reserved;
- third-party extensions "MUST be prefixed with a distinct organization or product identifier separated by an underscore".

**Counter-evidence.** The RC frames extensions as "non-visual metadata" and lists the surface scope for "surface-level security metadata, access policies, or telemetry session identifiers"; its "Decoupled Branding" change defers visual styling "to the target framework's native theme" ([a2ui-protocol], "Extensions" and "Changes from previous versions"). A theme at surface scope is therefore within the letter of the schema but outside the examples the prose gives. Why it still belongs there:
- it is the only surface-scope container the closed schema leaves;
- the RC itself names component-scope extensions for "component-instance styling overrides", so styling data in `metadata.extensions` is not foreign to it;
- renderers that do not know the key must ignore it, so the payload stays conformant for every other renderer;
- the host keeps the last word through `themePolicy` (RFC-0002 §5.6), whose shipped default is `merge` (ledger `theme-policy-default-merge-215`).

The alternatives (keep `surfaceProperties`, or `setTheme` only) are in §7.

**Correction to the roadmap review's recommendation.** The roadmap review proposed the key `anysduiTheme`. It passes the schema, whose `Extensions` `patternProperties` accept any UAX #31 identifier, but it fails the prose rule, because it has no underscore after the product prefix.

**Decision:**
- The key is `anysdui_theme`: product prefix `anysdui`, underscore, then the name.
- The alternative is the reversed-domain form `com_fediim_anysdui_theme`. The RC encourages reversed domains for public-facing extensions, but it costs tokens on every surface.
- `setTheme` stays for live changes (A.5, RFC-0002 §14.3).

**Validation (C6).** The `anysdui_theme` value is decoded as a `ThemeSpec` against the schema the catalog's extension file declares (`anysdui_types.<catalog-slug>.json`, C2). A value that fails to decode or exceeds the bound is ignored with a surface-scoped `error` to the agent, and the surface renders with the host theme; it never fails the surface.

**Bounds.** The theme keeps today's bound. `SurfaceHost.DEFAULT_MAX_SURFACE_PROPERTIES_CHARS` is 65 536 UTF-16 characters (`anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SurfaceHost.kt:447`), and it moves to the extension value. (Renamed by MIG-06: `DEFAULT_MAX_THEME_CHARS`, `SurfaceHost.kt:426`.)

**Effect on the ledger.** This supersedes `surface-properties-no-strict-schema-check-201`, which was built on `surfaceProperties`. `playground-active-theme-state-260` names `surfaceProperties` only in its `reverse_by`.

**Tag:** irreversible once published. It blocks MIG-06. The RFC-0002 amendment text is in §12.3.

### A.4 `catalogId` resolution and migration — accepted (new)

**What the RC requires ([a2ui-protocol], "Mixable catalogs and component resolution logic"):**
1. An explicit component- or function-level `catalogId` wins.
2. Otherwise the surface default `catalogId` from `createSurface` applies.
3. Otherwise the component is not rendered, or the function call is rejected. There is "no fallback" to the advertised catalogs.

In the RC, `createSurface.catalogId` is optional.

**Decision:** implement exactly that order. The one addition is AnySDUI's own: the resolution error is reported to the agent as a renderer-to-agent `error`. It carries the `surfaceId` for a component, and the `functionCallId` for a `callRendererFunction` (the RC makes the two fields mutually exclusive). AnySDUI's validation errors must stay model-readable ([RFC-0003](0003-llm-grade-catalogs.md) §4.6).

> **Amendment (2026-11-07, operator decision):** a `callRendererFunction` whose `catalogId` the renderer does not hold is answered in `rendererFunctionResponse.error` (`INVALID_FUNCTION_CALL`, "Catalog not found: <id>"), as the stable spec says, and no longer as a top-level `error{functionCallId}`. A `createSurface` naming an unheld catalog is refused with `CATALOG_ERROR` (wire `CATALOG_NOT_FOUND`).

**Order with A.5.** Catalog resolution runs first. A call whose name is registered in the resolved catalog executes locally. A call whose resolved catalog is advertised but whose name is not registered there is routed to the agent as `callAgentFunction` (A.5). A `catalogId` naming a catalog the renderer does not hold is a resolution error.

> **Amendment (2026-11-08, operator decision):** a bound function the renderer does not implement is routed to the agent as `callAgentFunction` whether or not a held catalog declares it; only an `agentOnly` declaration and a missing user activation refuse it. The agent's answer is awaited by actions, event context entries and checks, and a failed or refused call is reported once as `EXPRESSION_ERROR`. See `contract/DEVIATIONS.md` §16.

**Only advertised catalogs resolve** (operator, stage-2 addendum). Resolution, whether of a component, a `callRendererFunction` or a renderer-originated call, succeeds only against the catalogs advertised to that `SurfaceHost` or A2A session (C.2). A `catalogId` that names a catalog the renderer holds but has not advertised to that session is the same resolution error as an unknown one. So narrowing the advertised set also narrows what an agent can reach, not only what the prompt shows.

**Migration:**
- **Catalog ids are unchanged.** They stay derived as recorded in the irreversible ledger entry `compose-catalog-ids-derived` (`urn:anysdui:compose-foundation:1.12.0` and so on; `contract/catalogs/*-catalog.json`). This RFC does not rename them.
- **Composites.** `CompositeCatalogRenderer` dispatches by component name across registered catalogs (`CompositeCatalogRenderer.kt:54-66`). Under the RC it dispatches by the resolved `catalogId` first, and by name only inside that catalog. This triggers the `reverse_by` of `multi-catalog-client-spi-composition`, whose premise, that no component is ever tagged with a catalog, no longer holds.
- **Scenarios.** Shipped scenarios that mix catalogs name the primary catalog on `createSurface`, and add `catalogId` on each component from another catalog. MIG-04 migrates them, and `ShippedPayloadValidationTest` keeps guarding them.
- **The 3D catalog as a supplement.** `catalog-fns-3d-supplemental` records that the server's catalog functions validate a non-3D tree against its catalog plus compose-3d. Under the RC a compose-3d component in such a tree carries its own `catalogId`, and validation resolves it by that id (§12.5).

**Tag:** reversible, **new**. It blocks MIG-04.

### A.5 Function-call messages — accepted

**What the RC defines.**

| Message | Direction | Schema |
|---|---|---|
| `callRendererFunction` | agent → renderer | `agent_to_renderer.json` `CallRendererFunctionMessage` |
| `rendererFunctionResponse` | renderer → agent | `renderer_to_agent.json` |
| `callAgentFunction` | renderer → agent | `renderer_to_agent.json` |
| `agentFunctionResponse` | agent → renderer | `agent_to_renderer.json` `AgentFunctionResponseMessage` |

- Each call carries a `functionCallId`, which the response copies verbatim.
- A response carries `value` or `error`.
- A function's `allowedCallers` is one of `rendererOnly`, `agentOnly` or `rendererOrAgent` (`contract/a2ui/catalog_definition.json`). An agent call to a `rendererOnly` or unregistered function is rejected with `error` `code: "INVALID_FUNCTION_CALL"` ([a2ui-protocol], `callRendererFunction`).
- The RC's prose also mentions a `functionResponse` message, but the schemas define only the two names in the table. This RFC uses the schema names (§3).

**What goes.**
- `ComponentAction.Event.wantResponse` and `responsePath` (`A2uiMessage.kt:121-122`).
- `Action.wantResponse` and `Action.actionId` (`:147-148`).
- `CallFunction.wantResponse` (`:179`).
- `ActionResponse` (`:205`) and the `actionResponse` wire key (`A2uiMessageSerializer.kt:41`).
- The `callFunction` and `functionResponse` wire keys (`A2uiMessageSerializer.kt:42-43`) and the `CallFunction` and `FunctionResponse` types (`A2uiMessage.kt:175`, `:189`). They become `callRendererFunction` and `rendererFunctionResponse`, and the `callAgentFunction`/`agentFunctionResponse` pair is added.

**Old keys are rejected, never dropped.** After MIG-03 and MIG-06, a message carrying `actionResponse`, `callFunction`, `functionResponse`, the `actionId` or `wantResponse` siblings, or `createSurface.surfaceProperties` is rejected with a validation `error`. The decoder keeps `ignoreUnknownKeys = false` (`A2uiJson`), as today's `A2uiMessageSerializer` does, and MIG-03 and MIG-06 each add a test per removed key. An old `anysduiTheme` extension key is ignored under the RC's MUST-ignore rule for extensions, which falls back to the host theme.

The RC's `action` message is fire-and-forget: it requires `name`, `surfaceId`, `sourceComponentId`, `timestamp` and `context`, allows `userMessage` and `metadata.extensions` (`contract/a2ui/renderer_to_agent.json`), and has no response.

**What replaces the pending-action map.** `SurfaceHost.pendingActions` (`SurfaceHost.kt:93`) with `registerPendingAction` (`:103`) awaits an `ActionResponse` by `actionId`. It becomes a pending-call map keyed by `functionCallId` for `callAgentFunction`:
- The map keeps its timeout (the default is 10 s, `:103`).
- It keeps its per-surface cleanup on `deleteSurface` (`:293-295`).
- It resolves on `agentFunctionResponse`. A response whose `functionCallId` is not pending is dropped and logged.
- The map is keyed structurally by (`surfaceId`, `functionCallId`). Today's cleanup matches the string prefix `act_<surfaceId>_` (`SurfaceHost.kt:291-295`), so deleting surface `a` also cancels calls of surface `a_b`; the new map does not carry that over.
- At most 16 calls are in flight per surface, and identical calls (same name, catalog and arguments) that are already in flight are shared rather than re-sent; a call from an action or event is never shared. Over the cap, the call fails locally with the RC's recovery rules.

A function that is not registered locally is routed to the agent as `callAgentFunction` ([a2ui-protocol], "Function Location Resolution & Fallback Routing").

**Execution boundary.** `allowedCallers` is read only from catalogs the renderer holds: its compiled catalogs and the inline catalogs it sent itself, never from anything the agent sent. An `agentOnly` function bound in a component property or action is rejected, as the RC requires. While a call is pending, the bound value keeps its previous value. On failure it follows the RC's recovery rules: a dynamic value resolves to `null`, a check fails, and an action pipeline halts.

*Note, 2026-10-05: routing and the execution boundary were delivered. The rules as built, with their limits, are in [protocol/messages.md](../reference/protocol/messages.md#automatic-routing-of-bound-functions-rfc-0004-a4-a5). Running a renderer function such as `openUrl` from an action is not part of it.*

*Note, 2026-10-07: the work delivered that, for user-activated actions only; see [protocol/actions-and-checks.md](../reference/protocol/actions-and-checks.md#running-a-renderer-function-from-an-action).*

> **Amendment (2026-11-23):** A host may add compiled or host-registered catalogs mid-session via
> `SurfaceHost.addCatalog` (host-supplied only; adding an already-held catalog id returns
> `CATALOG_ERROR` and leaves the host unchanged). `heldCatalog`, `heldFunctions`,
> `holdsFunctionMetadata`, and `callRendererFunction` read that live host catalog set, whereas each
> active surface retains a snapshot of the catalogs held at its `createSurface` for ingress
> validation and `catalogFailure` routing.

**Effect on the ledger.** This supersedes:
- `server-theme-broadcast-callfunction-261`: the server's `CallFunction("setTheme")` becomes `callRendererFunction` with `setTheme` declared `allowedCallers: "agentOnly"`;
- the `CallFunction` routing named in `a2ui-harness-deviations-326`;
- the `callFunction/setPath` write-back named in `ios-model3d-gesture-writeback-scope`.

**AnySDUI's own choices here** (reversible, ledger entries in §12.5): the previous value is kept while a call is pending; the 10 s timeout; the 16-call cap and in-flight sharing.

**Tag:** the message set follows the RC. The Kotlin renames fall under A.2. It blocks MIG-03.

### A.6 UAX #31 names for `model3d.*` — accepted

The RC requires catalog entity names to match `^[\p{XID_Start}_][\p{XID_Continue}]*$` ([a2ui-protocol], "Catalog Entity Naming Rules"). A `.` is `Pattern_Syntax`, so `model3d.resetCamera`, `model3d.frameContent` and `model3d.setCamera` are invalid (`FunctionRegistry.kt:105`, `:122`, `:139`).

**Decision (the operator's, over the drafted recommendation):**
- Rename them `model3d_resetCamera`, `model3d_frameContent` and `model3d_setCamera`, keeping the prefix as the namespace.
- A hard break. The runtime does not accept the old dotted names. A `callRendererFunction` naming one is rejected with `INVALID_FUNCTION_CALL`, as an unregistered function (A.5), and a component tree that binds one fails STRICT validation.

**Rejected alternative:** accepting the dotted names for one minor release, mapped to the new names before STRICT validation and logged as deprecated.

**Migration note for agents.** Agents that call these functions change the name. The generated agent skills (LLM-03) and the 3D catalog regenerate with the new names in the same PR.

**Tag:** irreversible once published: agents will call the new names. It blocks MIG-05.

### A.7 The basic catalog

#### A.7.1 Module and schema identity (RD-2) — accepted

**Decision:** a new module `anysdui-compose-basic`, published under C7 (§12.2).
- Its catalog is **schema-identical** to upstream `contract/a2ui/basic_catalog.json`: `catalogId` `https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json`, the same 18 components and the same 14 functions.
- KSP generates it, and a test compares the generated schema with the vendored file (BAS-01).
- Where AnySDUI adds styling, it goes in `anysdui_types.compose-basic.json` (C2), never into the basic catalog itself.

**Intended import boundary, for BAS-01's `forbiddenImports` guard:** it may import `anysdui-runtime`, `anysdui-protocol` and `anysdui-annotations`. It may not import `anysdui-compose-material`, `anysdui-compose-material3` or `anysdui-compose-3d`.

**Alternative:** put the basic components inside `anysdui-compose-foundation`. That needs no C7 change, but foundation's own components share names with basic ones (for example `Image` in `Images.kt`), and foundation's catalog id is derived and irreversible (A.4). Two catalogs with two ids in one module blurs which one an app advertises.

**Tag:** irreversible (module set).

#### A.7.2 Markdown subset — accepted (new)

[a2ui-basic] says `Text` "should be rendered using a Markdown parser when possible", falls back to the raw text, and strips common markers.

**Decision:**
- Supported: CommonMark emphasis, strong emphasis, inline code, and inline links. Links are rendered as text plus `openUrl`, under the `openUrl` rules below.
- Paragraphs and hard line breaks are supported. There are no images, no HTML, and no tables. Reference links and raw HTML are not links: they render as text. Autolinks (`<https://...>`) and bare http(s) addresses are links (see the note below).
- Anything else is shown as text with its markers stripped, except what the 2026-11-12 note below adds.
- Input is capped at the existing expression output bound, `MAX_OUTPUT_CHARS = 64_000` (`ExpressionEvaluator.kt:49`). Nesting of emphasis and brackets is capped at 32 levels, the runtime's expression depth bound (`ExpressionTemplateParser.kt:34`), and the parser must run in linear time; deeper input renders as plain text.
- A link shows its destination host on activation, before the hand-off, so link text cannot hide the target. The host is shown in punycode unless all its labels are in a single script, so IDN homographs cannot fake it.

[a2ui-basic] makes these rules for `openUrl` mandatory:
- only `http`/`https` schemes;
- relative URLs resolved first (on non-web targets there is no base URL, so a relative URL is rejected);
- `noopener,noreferrer`;
- a user activation is required.

*Note, 2026-10-07: FN-04 delivered these for an action's `openUrl`, with a confirmation prompt that names the destination host. Two deviations: a relative URL is refused on web as well, and a non-ASCII host is refused instead of shown in punycode (the single-script rule is not implemented). Markdown links hand off the same way since FN-05: a link whose destination `openUrl` would refuse is drawn as plain text.*

*Note, 2026-11-12: the basic Text Markdown change, on the operator decision for the GFM module, renders headings, bullet, numbered and task lists, quotes, fenced code and `~~strikethrough~~` inline in the basic `Text`, and amends the autolink line above: `<https://...>` autolinks and bare http(s) addresses are links under the `openUrl` rules, with the GFM trailing-punctuation trim (`?!.,:*_~` and an unbalanced `)` are not part of the address). Reference links and raw HTML stay text. List and quote nesting count toward the 32-level cap.*

**Tag:** reversible, **new**.

#### A.7.3 Icons and `svgPath` bounds — accepted (new)

`Icon.name` is one of 59 enum names, an `svgPath` object, or a data binding (`contract/a2ui/basic_catalog.json`, `Icon`).

**Decision:**
- The 59 names map to bundled Material Symbols vectors, which is the mapping [a2ui-basic] suggests.
- `svgPath` is parsed as SVG path data only, never a document. It is limited to 4 096 characters and 512 commands, where each implicitly repeated coordinate set counts as one command. Non-finite numbers are rejected, and coordinates and arc radii are clamped to ±1 024. The viewport is fixed at 24×24, and it has no stroke or fill beyond the inherited text colour.
- Invalid or oversized path data renders the C1 placeholder.

**Why those limits:**
- The 4 096 characters match the regex input bound `ChecksEvaluator.MAX_REGEX_INPUT_LENGTH`.
- The 512 commands are generous for a 24×24 icon and bound parse time.

**Tag:** reversible, **new**.

#### A.7.4 `Image.url` loading (RD-3) — accepted (gated)

**Decision (as the roadmap states it):** one approved loader behind an origin allowlist, with a bounded cache, and private and link-local addresses blocked. Concretely:
- **Allowlist.** The host app supplies the list of allowed origins (§8.1 defines "origin"). The default is empty, which means images render the C1 placeholder until the app opts in. *(operator decision 2026-11-12, comment 6828091128: on JVM and Android, Markdown images in `anysdui-compose-markdown` are exempt from the allowlist and accept any public https URL; elsewhere they need it.)*
- **Schemes.** Only `https`. `http` is allowed only for loopback (§8.1), behind an explicit development flag that defaults to off.
- **Redirects.** Followed manually, at most 5 hops. Every hop is re-checked against the allowlist and the address rules; `https` → `http` is rejected. `ModelAssetLoader` (`anysdui-compose-3d/src/commonMain/kotlin/dev/fediim/anysdui/compose/threed/ModelAssetLoader.kt` before in `anysdui-runtime`) is the reference for the manual hop loop, loop detection and the streamed byte ceiling only. Its `ModelSourcePolicy` origin check (scheme and host without port, userinfo stripped rather than rejected, `http` allowed by default, 10 hops) does not meet §8.1 and is not reused for `Image.url`.
- **Blocked addresses**, where the engine exposes resolution: `0.0.0.0/8`, `10/8`, `100.64/10`, `127/8`, `169.254/16` (including `169.254.169.254`), `172.16/12`, `192.168/16`, multicast, `::/128`, `::1`, `fc00::/7` (including `fd00:ec2::254`), `fe80::/10`, `192.0.0.0/24`, `198.18.0.0/15`, `240.0.0.0/4`, `255.255.255.255`, IPv4-mapped `::ffff:0:0/96` (checked on the mapped address), NAT64 `64:ff9b::/96` and `64:ff9b:1::/48`, and 6to4 `2002::/16` (checked on the embedded IPv4 address).
- **Where the address check is possible (per target, C1).** On JVM and Android, the OkHttp engine takes a custom `Dns` that filters resolved addresses, and it connects only to the addresses it returns, so the check cannot be raced (no DNS-rebinding window). With a proxy, OkHttp resolves only the proxy host through `Dns`, so the image client sets `Proxy.NO_PROXY`; an app that needs a proxy relies on the allowlist alone. The Darwin, JS and WasmJs engines expose no resolution hook, so there the origin allowlist is the control; in browsers, access to private networks is also mediated by the browser. BAS-03 verifies that each engine honours the manual-redirect setting. *(that exemption relies on this connect-time check, which only JVM and Android have.)*
- **Size.** The response body is capped at 10 MB, enforced while streaming and never trusting `Content-Length`. Before decoding, the image dimensions are read from the header (PNG `IHDR`, JPEG `SOF`, GIF, WebP, BMP) and the image is rejected if the long edge exceeds 4 096 px or the area exceeds 16.7 megapixels (4 096 × 4 096); `decodeToImageBitmap()` takes no size argument and decodes at full resolution ([cmp-decode] lines 15–18), so the header check is the bound. An image whose format is not one of those listed, or whose header does not parse, is rejected before decoding; platform extras the decoder may accept (such as HEIF) never reach it.
- **No ambient credentials.** Image requests use a client separate from the A2A connection and carry no cookies, no A2A credentials and no `Referer`. On web targets they use `credentials: "omit"`.
- **Cache.** The cache is bounded and in memory only: least-recently-used, 32 MB of **decoded** bytes by default. Nothing is persisted, as C3 requires of a stateless client.
- **Totals.** The operator set per-process limits (decision 2026-10-17); they are internal constants, not `ImageSourcePolicy` fields, because a per-policy cap does not bound a process.
  - **Fetches.** At most 6 images are fetched at once; the rest wait in a first-in-first-out queue. A fetch slot is held through redirects and the decode, and a whole load ends within 30 s (every hop included) or fails with the network reason; a decode already under way when the deadline passes runs to completion first (its input is bounded by the 10 MB and 16.7 MP checks), so a slot is held for at most about that long. The queue is shared by every surface in the process, so an agent whose policy allows a slow origin can delay images on other surfaces by up to 30 s per queued load ahead of them; a per-policy share of the slots is the upgrade path. One load in flight is shared per (policy, URL), so one request serves every `Image` of that URL. *(loads under the any-https Markdown mode use at most 4 of the 6 slots, so `Image` loads under an allowlist always find 2 free; the same queue otherwise.)*
  - **Held memory.** At most 256 MiB of decoded pixels (width × height × 4, measured from the decoded bitmap) is held by composed `Image`s, each distinct (policy, URL) counted once. The 32 MB cache of off-screen entries is not counted against it. An image that would pass the limit draws the placeholder with the fixed reason `images on screen already use the memory allowed`, never a URL or host, and does not retry until it leaves composition or its URL or policy changes. *(before a decode starts, its width × height × 4 bytes are reserved against this limit from the header size; if they do not fit the image is refused with the memory reason without decoding.)*
  - **Cancellation.** When the last `Image` waiting on a load leaves, the load is cancelled and its slot freed; a load that ignores cancellation keeps its slot until it unwinds. Time in the queue is not limited by the load deadline, which starts with the fetch.
  - **Figure.** Held and reserved decoded bytes together never pass 256 MiB: before a decode starts, width × height × 4 bytes, from the header size, are reserved against the same 256 MiB as the bytes held by composed `Image`s, and a decode that does not fit is refused with the memory reason without being decoded. The load owns the reservation. It ends when the decode returns without an image, after the image is held, or when the decode returns and no waiter is left to hold it. Beside that, up to 32 MiB of off-screen cache entries, so the peak of live decoded bytes is 288 MiB, plus download buffers of about 6 × 26 MiB in fetch slots (a buffer that doubles up to 16 MiB plus the final 10 MB copy). A decoded bitmap is native memory on Desktop and iOS, and a bitmap that is dropped (refused after the decode, cancelled during it, or neither held nor cached) is freed only when the collector finalizes it, so process memory can pass the figure between collections; explicitly freeing dropped bitmaps is the upgrade path. The header size bounds the decode only while the header check and the decoder agree; the held total does not depend on that, because `hold` counts the decoded bitmap itself, and a decoded size over the bounds is refused.

**The chosen route: no new library (gated, approved).**
- Fetch with the Ktor client already in the build (`ktor = "3.5.2"`, `gradle/libs.versions.toml:25`), and decode with `ByteArray.decodeToImageBitmap()`, which is common code in Compose Multiplatform `components-resources` 1.12.0 ([cmp-decode], line 15).
- The catalog modules already depend on `components-resources` (for example `anysdui-compose-foundation/build.gradle.kts:55`).
- **Dependency edge:** Ktor is `implementation` in `anysdui-runtime` (`anysdui-runtime/build.gradle.kts:49-50`), so `anysdui-compose-basic` would declare its own Ktor client dependency, plus the per-target engines the runtime already uses (okhttp, darwin, js). That is a new direct runtime dependency of a published module on a library the project already ships, so it is **gated** under the human-gates rule on new runtime dependencies, and the operator approved it (§13); C7's `api`/`implementation` rule only decides its scope (`implementation`, because no Ktor type appears on the catalog's public surface). *(the edge from `anysdui-compose-markdown` to `anysdui-compose-basic` is `implementation`, and basic's `ktor-client-core` is now `api`.)*
- A third-party loader library, such as Coil, was the other route and was not chosen. It adds a new library to the published graph, and its per-target support would have to be verified against C1.

**Tag:** gated (runtime dependency). It blocks BAS-03.

#### A.7.5 Media placeholders (C1)

`Video` and `AudioPlayer` render the C1 placeholder that names the platform and the reason on every target without a native player or without an allowed origin (amended by BAS-04: the optional `anysdui-compose-media` module supplies players through renderer hooks). This follows the existing C1 constraint (catalog target coverage), so this RFC decides nothing new here.

### A.8 WebSocket binding (RD-25) and the harness dependency (RD-26)

**RD-25 — accepted.**

**Decision:** keep `/a2ui` over WebSocket as AnySDUI's own transport, and align its payloads with the RC and A2A:
- the frames carry RC messages unchanged (MIG-03);
- the `hello` frame's capability fields take the RC's `a2uiRendererCapabilities` shape, `{"v1.0": {"supportedCatalogIds": […], "inlineCatalogs": […]}}` (`contract/a2ui/renderer_capabilities.json`), in place of today's flat `a2uiVersion` and `supportedCatalogIds` (`WebSocketTransport.kt:278-285`);
- the server accepts only the RC capability shape, from the same minor bump (A.2); a flat `hello` is rejected (operator, stage-2 addendum);
- the C6 frame limits stay as they are: `DEFAULT_MAX_FRAME_SIZE_BYTES = 1024 * 1024L` and `DEFAULT_MAX_PAYLOAD_SIZE_BYTES = 256 * 1024` (`WebSocketTransport.kt:516-517`);
- the RC lists WebSockets among the transports that can carry A2UI ([a2ui-protocol], "Other transports").

**Tag:** reversible. It blocks MIG-03.

**RD-26 — implemented; ratified (gated).**
- `anysdui-runtime/build.gradle.kts:91-96` adds `libs.json.schema.validator` (networknt) to `jvmTest` only.
- Its Jackson YAML parser reads the upstream conformance YAML, so no separate YAML library was added.
- This is a new test-scope dependency edge, so it is gated even though it ships in no artifact.

---

## 5. Chapter B — A2A and ADK

### B.1 Wire versions and bindings (RD-21) — accepted

**Facts:**
- **A2A 1.0** ([a2a-1.0] §3.6):
  - clients MUST send `A2A-Version`, "except for 0.3 Clients - 0.3 will be assumed for empty header", and agents MUST read an empty value as 0.3;
  - JSON-RPC methods are `SendMessage` and `SendStreamingMessage` (§5.3);
  - the agent card lists `supportedInterfaces` (proto `supported_interfaces`), each with a `protocolBinding` (`JSONRPC`, `GRPC`, `HTTP+JSON`) and a `protocolVersion` ([a2a-1.0-proto] `AgentInterface`, `AgentCard`); the first entry is the agent's preferred interface, and clients "select the first supported transport" ([a2a-1.0] §8.3.1–8.3.2).
- **A2A 0.3** ([a2a-0.3]):
  - JSON-RPC methods are `message/send` and `message/stream`;
  - the card declares `preferredTransport` and `additionalInterfaces`.
- **What the agents use:**
  - SPIKE-00's agent speaks 0.3 (`a2a-sdk` 0.3.26; the SDK requires `<0.4`, spike report, "Pinned versions");
  - ADK itself allows `a2a-sdk>=0.3.4,<2` ([adk] `pyproject.toml:59`).

**Decision:**
- Support both 0.3 and 1.0, chosen from the agent card: the client takes the first `supportedInterfaces` entry whose binding and version it supports, as A2A 1.0 requires and as the roadmap review recommended, and sets `tenant` from the selected entry on every request, omitting it when the entry has none ([a2a-1.0] §8.3.2). A 0.3 card (no `supportedInterfaces`) uses `preferredTransport` and `additionalInterfaces`.
- JSON-RPC with SSE first, HTTP+JSON later, and no gRPC.
- End-to-end tests run on 0.3 first, because that is what ADK emits today.

**Tag:** reversible. It blocks A2A-01.

### B.2 Module and publication (RD-22) — accepted

**Decision:** a new published module `anysdui-a2a`, which holds the A2A models (both versions), the A2UI extension, and a session client over Ktor and kotlinx.serialization on every C1 target. It needs the C7 amendment in §12.2.

**Dependencies and scopes (C7).** The public API exposes `A2uiMessage` (from `anysdui-protocol`), `Flow` (coroutines) and Ktor's `HttpClientEngine` (B.9). Under C7 each must be an `api` dependency: `api(project(":anysdui-protocol"))`, `api(libs.kotlinx.coroutines.core)`, `api(libs.ktor.client.core)`; `kotlinx-serialization-json` stays `implementation` (amended by A2A-01: `api`, because the model exposes `JsonElement` and `JsonObject`, C7). `anysdui-a2a` would be the first published library module to expose Ktor at compile scope (today only the unpublished `server-ai-koog` does, `server-ai-koog/build.gradle.kts:15`). That edge is **gated** (runtime dependency), separately from the irreversible module-set decision.

**Intended import boundary, for A2A-01's `forbiddenImports` guard:**
- it may import `anysdui-protocol`, and `anysdui-runtime` only for the transport interface it implements; (Amended: and `detectedAnysduiPlatform`, the runtime's detected platform, as the default of `A2aAgentConnection`'s `platform`. The B.3 remark that B.2 lets it import only `SduiTransport` still holds for its point: the catalogs stay out of `anysdui-a2a`'s reach.)
- it may not import any `anysdui-compose-*` module or `server`.

**Why a client of our own.** Upstream's Kotlin agent SDK is JVM-only: `kotlin("jvm")` ([kotlin-sdk] line 18), depending on `a2a-java-sdk-client:1.0.0.Alpha3` (line 49). a2a-java is a Java library. Neither reaches iOS or Web (C1).

**Alternative:** put the A2A code inside `anysdui-runtime`. That avoids a C7 change, but every consumer of the runtime would then pull in A2A code and its dependencies, even for WebSocket-only apps.

**Tag:** irreversible (module set); gated (the Ktor `api` edge).

### B.3 A2UI extension handling

These facts come from [a2ui-ext] unless marked otherwise.

- **Extension URI:** `https://a2ui.org/a2a-extension/a2ui/v1.0`. Agents advertise it in `capabilities.extensions`, with `params.supportedCatalogIds` and `params.acceptsInlineCatalogs`. Both are optional, and the default for the second is `false`.
- **Activation is optional.** Renderers and agents can negotiate through message metadata instead.
- **Activation header, per A2A version:**
  - A2A 0.3 uses `X-A2A-Extensions` ([a2a-0.3-ext] line 110).
  - A2A 1.0 uses `A2A-Extensions`, comma-separated ([a2a-1.0] §14.2.2).
  - [a2ui-ext] shows only `X-A2A-Extensions` for JSON-RPC and HTTP. This RFC sends the header each negotiated version defines, and lists the mismatch under Open questions (§11).
- **Renderer capabilities** go on **every** message: `message.metadata["a2uiRendererCapabilities"]` = `renderer_capabilities.json`. When it is carried on message metadata, "omitting it on subsequent messages should withdraw A2UI support for those turns" ([a2ui-protocol], "Renderer capabilities").
- **Data model.** `message.metadata["a2uiRendererDataModel"]` = `{version: "v1.0", surfaces: {…}}` is sent on every message while any surface has `sendDataModel: true`.
- **Inline catalogs.** `inlineCatalogs` is sent only when the agent card advertises `acceptsInlineCatalogs: true`, and only for advertised catalog ids that the card's `supportedCatalogIds` does not already list (operator, stage-2 addendum), so fewer catalogs are sent inline; A2A-05 still rejects a request over its inline-catalog caps (B.6). SPIKE-00 finding 6 shows that the agent SDK rejects them otherwise. (Amended by the inlineCatalogs change: the client reads the A2UI extension entry it negotiated, from the extended card when that replaced the public one. It sends, on every message, the advertised ids that the app gave a catalog for and the card does not list, in advertised order, each once. Over 8 catalogs, or over 262 144 bytes (256 KiB) in total, makes `connect` fail with `OUTBOUND_TOO_LARGE` before any message is sent; the bytes are the UTF-8 size of the encoded `inlineCatalogs` array, brackets and commas included, so the client stays inside B.6 under either reading of "256 KB". The server half should measure the same way.) The same finding shows that `a2ui-agent-sdk` 0.6.0 reads capabilities only under the v0.9 key `a2uiClientCapabilities`, so ADK agents ignore `a2uiRendererCapabilities` today (B.5).
- **Detecting A2UI data parts.** A part is A2UI when it carries data with MIME type `application/a2ui+json`, which is the current type, or `application/json+a2ui`, the deprecated type the ADK converter still stamps on v1.0 parts (SPIKE-00 finding 4). The part layout depends on the A2A version:
  - in 0.3, a part has `"kind": "data"`, `data` and `metadata.mimeType` ([a2ui-ext] example);
  - in 1.0, `Part` is a `oneof` over `text`, `raw`, `url` and `data`, with `metadata` and a `mediaType` JSON field (proto `media_type`, [a2a-1.0-proto] `Part`).

  The client reads the MIME type from `mediaType` first, then from `metadata.mimeType`.
- **Both payload shapes.** [a2ui-ext] says `data` "MUST be an array of messages", but the agent SDK emits one message per part: every recorded A2UI data part in `contract/fixtures/a2a/adk-0.3-a2ui-1.0/*.sse.jsonl` has `data` as a single object, under both MIME types (plan §3.4; A2A-01 requires both). The client accepts **one object or an array** and normalises to an array. It **sends** an array over A2A 1.0, but over A2A 0.3 one data part per message, because the 0.3 schema types `DataPart.data` as an object (amended by A2A-01, operator decision).
- **Processing rules.** Each message is applied independently, and a failed message is reported and skipped. The UI repaints once per part, not once per message ([a2ui-ext], "Processing Rules").
- **Same validation as the WebSocket path.** Every A2UI message from A2A goes through the same STRICT catalog validation and C6 bounds as `/a2ui` before it reaches a `SurfaceHost`. (Amended by A2A-02: `anysdui-a2a` cannot see the catalogs, since B.2 lets it import only `SduiTransport`, so STRICT validation is the app's `SurfaceHost`, which `A2aTransport`'s KDoc requires and the companion's A2A mode configures; the per-surface C6 bounds follow.)
- **Amendment (2026-11-08).** The stable A2UI extension spec ([a2ui-ext]) changes three things above.
  - **Card params.** The extension's `params` correspond to the `"1.0"` object, so the card writes `{"supportedCatalogIds": [...], "acceptsInlineCatalogs": true}` flat, with both fields optional. The reader still accepts the `{"1.0": {...}}` form of earlier cards.
  - **Part placement.** The spec's media-type placement is `DataPart.metadata["mimeType"]`; `mediaType` on a 1.0 part is read first and `metadata.mimeType` second, as before, and the SDK sets both on the parts it sends.
  - **Capability scope.** Capabilities ride on message metadata and are scoped to that message's turn. An agent treats a message with no `a2uiRendererCapabilities` entry for its version as a turn in which the renderer offers no A2UI, and sends no `application/a2ui+json` part in reply; `X-A2A-Extensions` alone offers no catalogs, and an entry keyed for another version is ignored. The server reads the first `"1.0"` entry from `message.metadata`, then from each A2UI data part's `metadata` in part order; with none naming a registered catalog, the message's A2UI inputs (actions, function calls) are not run and the reply is text only.
  - The ADK recordings were re-made with `a2ui-agent-sdk` 0.10.0 and `a2ui-adk` 0.2.0 (`adk-0.3-a2ui-1.0-sdk010`): they carry the bare `"1.0"` and stamp `application/a2ui+json`, so the deprecated type is accepted but no longer seen from the ADK converter (SPIKE-00 finding 4).
**Tag:** reversible, **new** (row "A2UI extension handling and conversation model" in §1.1).

### B.4 Conversation model

A session holds the agent card, the negotiated version and binding, and the current `contextId` and `taskId`.
- In A2A 1.0, agents "MAY generate a new `contextId`" and clients "SHOULD NOT provide a client-generated `contextId` to a server unless they understand how the server will process that `contextId`" ([a2a-1.0] §3.4.1). The client never generates one; it echoes the agent's id and treats it as opaque.
- Ids live **in memory only** and die with the session (C3). An app that wants a conversation to survive a restart keeps it itself.
- One A2A session MUST map to its own `SurfaceHost`; a `SurfaceHost` is never shared between agents, so `a2uiRendererDataModel` and function arguments cannot reach the wrong agent. `surfaceId`s are global to the renderer's lifetime ([a2ui-protocol], `createSurface`), and a collision is a surface error, not a reset.
- Streamed updates are progressive. Placeholder rows and truncated text arrive before the final state (SPIKE-00 finding 7). Every message is applied, in order and atomically per message, as `SurfaceHost.apply` does today; none is skipped, because `updateComponents` is incremental ("add or update"). (Amended by A2A-02: ADK sends each part twice, in the `working` status message and again in the final artifact, so within a task, once a part of one kind (A2UI or text) arrived in a status message, that task's artifact parts of the same kind are not applied again; user-role echoes and task `history` are never read. After a resubscribe, the first task snapshot supplies ids and state only. The session keeps the negotiated wire, endpoint and extension, not the card. Details in `346.md` L6, L14.)
- **In-task authorization.** When a task enters `TASK_STATE_AUTH_REQUIRED` ([a2a-1.0] §7.6), the session reports it as a `TaskState` event and keeps its stream subscribed, so it sees the task resume ([a2a-1.0] §7.6.2). The SDK never sends credentials in-band ([a2a-1.0] §7.6.3 prefers an out-of-band channel): the credential provider (B.7) is the only source, and the agent's explanatory message is untrusted text shown to the app.
**Tag:** reversible, **new** (row "A2UI extension handling and conversation model" in §1.1).

### B.5 The ADK v1.0 gap (RD-27, SPIKE-00)

**Decided (RD-27):** ADK compatibility is limited to SPIKE-00 until the upstream agent SDK ships v1.0. There is no 0.9.x ingress adapter.

**What SPIKE-00 found** (spike report):
- `a2ui-agent-sdk` 0.6.0 delivers schema-valid v1.0 over A2A 0.3 only when:
  - the `version_1_0` experiment is on;
  - the catalog reaches the part converter from turn 1;
  - the receiver accepts the deprecated MIME type.
- Its stream parser drops v1.0 `updateComponents` (findings 1–5).
- Activation is not echoed (finding 8).

**Consequences for this RFC:**
- The client accepts both MIME types (B.3).
- It must not depend on an echoed activation header.
- A2A-04b, the live ADK run, is filed when the drift watch (A.1) and a PyPI release meet the conditions in the report's "What unblocks A2A-04b".

### B.6 The server as a v1.0 A2A agent (RD-20)

**Decided (RD-20).**
- **Option B:** the AnySDUI server becomes a v1.0 A2A agent, A2A-05, at P1 in Phase 1. It is the live agent the renderer client is tested against, built on the existing AI pipeline.
- **Option A:** our own v1.0 support in the Python agent SDK, at P1, prepared in SPIKE-00.
- **Option C:** a general Kotlin agent SDK, the P3 spike AGT-00.

**How A2A-05 inherits this RFC.** It speaks 1.0 over JSON-RPC and SSE, advertises the extension with `supportedCatalogIds` from its registered catalogs and `acceptsInlineCatalogs: false` until LLM-02 lands, and applies the B.8 bounds to what it receives. Whether the server uses a2a-java or its own models is decided in A2A-05. It is not an RFC-0004 decision. (Amended by A2A-05: the server uses the `anysdui-a2a` models through a project dependency, with no new artifact (L2), and speaks 1.0 only, so a missing or other `A2A-Version` is -32009 (L3). The binding is in [protocol: A2A 1.0 agent binding](../reference/protocol/transport-security.md#a2a-10-agent-binding).)

**Inbound access control — accepted (gated, auth; new).** A2A-05 opens a new network path into the AI pipeline, which runs on server-held model keys. A2A 1.0 says the server "MUST authenticate every incoming request" ([a2a-1.0] §7.4) and "MUST scope results to the caller's authorized access boundaries" ([a2a-1.0] §13.1). Decision:
- **Authentication is mandatory.** The card declares at least one `securitySchemes` entry, and the server enforces it on every request on any non-loopback interface. The card states exactly what the server enforces; nothing more, nothing less. The only unauthenticated mode is a loopback-only bind (§8.1) behind an explicit development flag that defaults to off; it is decided by the bind address alone. The server refuses to start in that mode when `AI_TRUSTED_PROXY=true`, and the flag's documentation states that fronting it with a reverse proxy exposes it to the network. An unauthenticated A2A-05 would be weaker than today's rule that server keys need a paired room (`AiConfig.requirePairedRoom`, default `true`). (Amended by A2A-05: the scheme is bearer tokens from `A2A_BEARER_TOKENS` as `principal:sha256` pairs, compared in constant time and declared as `httpAuthSecurityScheme{scheme:"bearer"}` (operator decision on L5). The modes are exclusive. BEARER enforces the token on every request, loopback included. The loopback development mode, `A2A_DEV_UNAUTHENTICATED=true`, declares no scheme, because "states exactly what the server enforces" wins over "at least one" (L6). A digest shows nothing about a token's entropy, so entropy rests on the 32-character floor and the documented CSPRNG generator (L24). A failed authentication is HTTP 401 with `WWW-Authenticate` rather than a JSON-RPC error, since the body is unread. An insecure transport is 403. There is no pre-auth rate limit, because a guess costs one SHA-256 of a token of at least 32 characters (L26). `A2A_ALLOW_LOOPBACK_HTTP`, off by default, is §8.1's explicit opt-in for cleartext on loopback in BEARER mode (L34).)
- Every A2A-05 request passes `AiAccessPolicy` (`server/src/main/kotlin/dev/fediim/anysdui/server/ai/AiAccessPolicy.kt`), or a named successor, before any model call. The rate-limit key is the authenticated principal. The global daily spend cap applies, and the server fails closed when it is used up. Rate limit and spend cap are separate rules that must both hold. Where an address is recorded (logs), it is the connection peer (`call.request.local.remoteHost`, `server/src/main/kotlin/dev/fediim/anysdui/server/Main.kt`, the playground route). (Amended by the BYOK loopback check: the playground reads `local.remoteAddress`, never the reverse-resolved `remoteHost`.) No forwarded header is ever used to decide authentication or loopback; `X-Forwarded-For` is not honoured. The only forwarded header trusted today is `X-Forwarded-Proto`, and only when `AI_TRUSTED_PROXY=true` (`AiAccessPolicy.isTrustedProxy`, `isForwardedTls`). (Amended by A2A-05: `checkA2aAccess` applies the enabled flag and the principal's per-minute window. It also applies the daily budget to every pipeline turn without a BYOK key, whatever the writer, because the decision step uses server keys (L29), and a cancelled server-key call runs to its end so its spend is recorded (L55). Correction: `call.request.local.remoteHost` reverse-resolves the peer. A2A-05 reads only `local.remoteAddress` and `local.localAddress`, which are never resolved, and checks them numerically (127/8, `::1`, IPv4-mapped); names never count as loopback (L30).)
- `contextId` and `taskId` are generated with a CSPRNG and bound to the authenticated principal. `GetTask`, `SubscribeToTask` and `CancelTask` for another principal's task fail exactly as an unknown task does, so existence does not leak, and `ListTasks` returns only the principal's own tasks ([a2a-1.0] §13.1). (Amended by A2A-05: an unknown or foreign `contextId` starts a fresh context; the caller's id is never adopted. An unknown or foreign `taskId` is -32001, with bytes identical to an unknown id, and the caller's own task is -32004 (L10, L39). `ListTasks` is -32601, since it is not in A2A-05's tasks (L16).) (Amended by A2A-05b: `ListTasks` is served, scoped to the principal; a cursor never reaches another principal's task; L16 superseded.)
- **No extended card.** The card sets `capabilities.extendedAgentCard: false`, so `GetExtendedAgentCard` returns `UnsupportedOperationError` ([a2a-1.0] §3.3.4).
- **Bring-your-own-key over A2A** follows the existing rule, TLS or loopback only, and travels only in the request header the card's `securitySchemes` names. A key is never accepted from message, part or metadata content, and never stored in task history, artifacts or logs. (Amended by A2A-05: BYOK is accepted in BEARER mode only, in `X-AnySDUI-Writer-Key` with the writer in `X-AnySDUI-Writer`. It uses the LLM decision model and takes no `modelId` or `baseUrl`, since a caller URL would be fetched. It takes no permit and is not charged to the budget (L25). DEV_LOOPBACK refuses the header with -32602, as it does a malformed one (L38). The server terminates no TLS: a secure transport is direct https, a trusted proxy's forwarded https, or loopback with `A2A_ALLOW_LOOPBACK_HTTP`, which needs a loopback http public URL (L27, L34, L57). The header names are confirmed at the release tag.)
- **Server resource bounds.** The `SendMessage` / `SendStreamingMessage` request body is capped at 1 MB, counted while reading. Each principal has a cap on retained tasks, with a TTL and a cap on history length, and a cap on concurrent `SendStreamingMessage` / `SubscribeToTask` streams. A2A-05 refuses to start unless `dailyBudgetUsd` is configured (it is nullable in `AiConfig`, where null means no cap). A cap on concurrent server-key model calls bounds how far spend can overshoot between the budget check and the recorded spend, since spend is recorded after the pipeline runs. (Amended by A2A-05: the values are `A2aServerLimits`, listed in [protocol](../reference/protocol/transport-security.md#a2a-10-agent-binding).
  - Store: 32 tasks and 32 contexts per principal and 1000 of each in all, kept 15 minutes after their last turn.
  - History: 20 messages and 64 KiB per task, oldest first out; a single larger message is not kept (L47).
  - Artifacts: 1 MiB of retained A2UI per task; an emission past it fails the turn (L48).
  - Turns: at most 64 inbound A2UI messages per turn across all parts (L37).
  - Streams and model calls: 4 streams per principal, and 2 server-key model calls at once, 1 per principal.
  - Fan-out: each stream subscriber has a buffer of 64 events and is dropped when it lags, so a task never waits (L31).
  - Slow bodies: a 30 s app-level read deadline (408), at most 8 requests in flight per principal, and 16 body reads server-wide (503). There is no engine read timeout, which would cut silent SSE clients (L32). (Amended by the idle-connection bound: 4 body reads per principal; idle connections close after the longest AI turn + 30 s; an early rejection closes the socket.))
- **No server-side fetches of caller URLs.** The card sets `capabilities.pushNotifications: false`, and push-config operations return `PushNotificationNotSupportedError` ([a2a-1.0] §3.3.4; §13.2 names webhooks as an SSRF risk). The server never dereferences a `Part.url`, a 0.3 `FilePart.uri` or any other caller-supplied URL. Enabling push notifications later is a separate gated decision, with the A.7.4 address block list applied at connect time.

**Catalogs a caller advertises to A2A-05 — accepted (operator, stage-2 addendum).** C.2 makes every registered catalog the default, so a default renderer can advertise many catalogs. The server intersects the caller's `supportedCatalogIds` with its own registered set, reads at most 16 ids, and builds each prompt from the surface's primary catalog plus its declared supplements (as `catalog-fns-3d-supplemental` does for compose-3d), never from everything advertised. The supplements come from the server's configuration, as `catalog-fns-3d-supplemental` does for compose-3d, never from the caller. Ids beyond the 16th are ignored, not an error, and are never loaded into a prompt. This keeps a turn inside RD-28's per-catalog budget on server-held keys.

**Inline catalogs received by A2A-05 — accepted (gated, auth; new).** When LLM-02 turns `acceptsInlineCatalogs` on:
- **Size.** At most 8 catalogs and 256 KB in total, measured in UTF-8 bytes before parsing.
- **No remote references.** Validation resolves no remote `$ref`. Targets are limited to `#/…` inside the catalog and to the vendored pinned A2UI files, looked up by their canonical `https://a2ui.org/specification/v1_0/…` URI. Any other reference rejects the catalog (SSRF).
- **No shadowing.** A catalog whose `catalogId` equals a registered catalog's id (the basic catalog, any `urn:anysdui:*`), or repeats an id within the request, is rejected.
- **Quoted, never instructions.** The same quoting applies to every caller-supplied value that reaches a prompt: `a2uiRendererDataModel`, `action.context` and `action.userMessage`, not only catalogs. Catalog content goes into the user or data turn, never the system turn, as one JSON-encoded string inside a delimiter that carries a per-request random nonce; the system prompt says that content is data. An inline catalog's `instructions` field is dropped. (Amended by A2A-05: until LLM-02, only user text reaches a prompt. The data model, `action.context` and `action.userMessage` never do, so nonce quoting waits for LLM-02 (L13).)
- **Output still bounded.** Generated output is validated STRICT and bounded by C6 (≤ 200 components). The model call for such a request has no tools and no secrets beyond its own prompt.

### B.7 Credentials (RD-23) — accepted (gated)

**Decision:**
- **Who supplies them.** The host app supplies credentials through a provider that is asked per request, so tokens can rotate. The SDK runs no OAuth flow.
- **Scope.** The provider is called only for request URLs that have passed the origin check (§8.1) against the configured agent origin. Credentials never go anywhere else.
- **No redirects.** The connection builds its own Ktor client from an app-supplied `HttpClientEngine`, with `followRedirects = false` and no app plugins. A 3xx on any A2A request, including the card fetch, is an `A2aError`; no redirect is followed, so request bodies (user text, `a2uiRendererDataModel`, inline catalogs) and credentials cannot be re-sent to another origin or downgraded to `http`.
- **The engine is below that guarantee.** Redirect and credential behaviour inside the engine is the engine's: an OkHttp engine built from a `preconfigured` client keeps that client's interceptors, `CookieJar`, `Authenticator` and redirect settings, and a preconfigured `NSURLSession` or the browser's `fetch` can follow redirects or attach credentials below Ktor. The `engine` parameter's KDoc requires an engine with no redirect following, no cookie store, no authenticator and no credential-adding interceptors. On JS and Wasm, requests use `credentials: "omit"` and `redirect: "manual"`, and an `opaqueredirect` response (status 0) is an `A2aError`. A2A-01 and A2A-03 add a per-engine test, as BAS-03 does for images: with each default engine, a 3xx on the card fetch and on `SendMessage` surfaces as `A2aError`, and the redirect target receives no request. (Amended by A2A-02: the OkHttp test ships with A2A-02, for the card fetch and the streaming send of both versions; Darwin and JS/Wasm need device or browser runners and stay with A2A-03. From the Ktor 3.5.2 sources: the JS and Wasm engines map `followRedirects = false` to fetch `redirect: "manual"`, Darwin's session delegate refuses every redirect, and `credentials: "omit"` is set on web now.)
- **SDK-owned headers.** The SDK sets `A2A-Version`, `A2A-Extensions` / `X-A2A-Extensions`, `Content-Type`, `Content-Length` and `Host`; provider headers cannot override them.
- **Header hygiene.** Header names must be RFC 9110 tokens, and a name or value containing CR or LF is **rejected**, not stripped (stricter than the pairing-mode lesson, which strips).
- **Transport.** Credentials are sent only over TLS. The one exception is loopback (§8.1), behind an explicit development flag that defaults to off, never inferred from the build type; this matches the pairing-mode rule for WebSocket secrets. A2A 1.0 requires HTTPS in production ([a2a-1.0] §7.1).
- **Storage and logging.** They are never persisted (C3), and never logged, put in error messages or included in `toString()`.
- **Agent card.** Security schemes are read only to tell the app what the card asks for; their URLs are never dereferenced (B.8). Signed-card verification is out of scope for Phase 1 and listed as a risk (§10).

(Amended by A2A-03: the provider is `A2aCredentials.secretFor(scheme)`, asked per request for each scheme of the first card requirement the app can satisfy, so the choice of bearer or API key is made per request; the SDK builds the header, and an API-key header may not use an SDK-owned, unsafe, connection, hop-by-hop or browser-forbidden header name. A secret must be non-empty visible ASCII. The extended card is fetched once, with a credential, from the selected interface after the origin check, and replaces the public card (its origin is checked again). An agent's echo of the request's secret is redacted from `A2aError.message`. The per-engine Darwin and JS/Wasm redirect tests that A2A-02 left "with A2A-03" are not part of A2A-03 and remain open: they need device or browser runners.)

**Tag:** gated (auth). It blocks A2A-03.

### B.8 Ingress bounds and URL fetch policy — accepted (new)

Everything an agent sends is untrusted input under C6. These are **RFC-level limits under C6's existing untrusted-ingress principle**; `CONSTRAINTS.md` C6 is not amended. If the operator wants them in C6, that is a C6 amendment outside 's scope and is filed separately.

| Bound | Value | Why |
|---|---|---|
| One SSE event (`data:` payload) | ≤ 1 MB | the same as the WebSocket frame bound (`WebSocketTransport.kt:516`); the largest recorded SPIKE-00 event is 1 938 bytes (`contract/fixtures/a2a/adk-0.3-a2ui-1.0/*.sse.jsonl`) |
| SSE line buffer | ≤ 1 MB without a terminating blank line | data without an event boundary cannot grow without limit |
| Non-streaming response body (`SendMessage` result, error bodies) | ≤ 1 MB | the same as one SSE event |
| One A2UI message inside a `DataPart` | ≤ 256 KB | the same as the C6 payload bound (`WebSocketTransport.kt:517`) |
| JSON nesting depth of any A2A payload | ≤ 32 | the runtime's expression depth bound (`ExpressionTemplateParser.kt:34`) |
| Components per surface | ≤ 200 | the existing bound in `CONSTRAINTS.md` C6 (also the server AI pipeline's `MAX_TREE_COMPONENTS`, `server/src/main/kotlin/dev/fediim/anysdui/server/ai/ModelReadableErrors.kt:77`). Amended by the data model limits decision: components are bounded by count, not bytes; the accepted byte bound is 200 × the 256 KB message cap per surface (about 50 MB; × 16 surfaces); no separate limit |
| Parts per A2A message | ≤ 64 | the recordings never exceed 4; the bound caps per-message work without affecting real traffic |
| A2UI messages per stream | ≤ 100 per second, and ≤ 4 MB per second; above either, the stream fails with an `A2aError` | bounds parsing and applying, which recomposition throttling does not |
| Surfaces per A2A session | ≤ 16; a `createSurface` over the cap is a surface `error` | bounds the state an agent can build up; C6 bounds only each surface |
| Data model per surface | ≤ 256 KB, counted as compact JSON without encoding; an `updateDataModel` that would exceed it is rejected with an `error` | bounds memory; the outbound total is bounded separately (next row) |
| Outbound request body | ≤ 1 MB encoded (user text, capabilities, inline catalogs, `a2uiRendererDataModel`); a message over the cap fails locally with an `A2aError` before sending | matches A2A-05's request cap (B.6), so a conforming AnySDUI renderer is never rejected by AnySDUI's own agent |
| Recomposition per surface | at most 10 per second, the C6 rate; every message is still applied in order (B.4), only repaint is throttled: a surface publishes its component tree and data model to Compose at most n times a second (the first change at once, the rest together at the end of the window), so what is shown trails what was applied by at most one window; a component's own (local) write is shown at once; `createSurface` and `deleteSurface` are not throttled, so their churn is bounded by the stream message-rate row above (≤ 100 messages per second), not by this rate | **new semantics**: on the server, the C6 rate rejects excess editor updates on `/playground/ws` before they are broadcast to `/a2ui` (`server/src/main/kotlin/dev/fediim/anysdui/server/PlaygroundScenarioHandler.kt:463`; test `PlaygroundScenarioHandlerTest.kt:268`); on A2A, dropping an incremental `updateComponents` would lose components. Amended by the ingress topology check: the STRICT host that A2A requires accepts an incremental `updateComponents` only when it leaves no dangling child and carries no unreachable component. Amended by the open-turn decision: a host given a turn signal accepts a dangling child while the turn is open and reports it at turn end |
| Agent card | ≤ 64 KB, fetched only from `/.well-known/agent-card.json` under the configured agent origin ([a2a-1.0] §8.2, §14.3) | the recorded card is 939 bytes |
| Timeouts | connect 10 s; read 30 s; SSE idle 60 s | a silent peer cannot hold a session open |

Every byte cap is enforced while reading the stream, never trusting `Content-Length`, as `ModelAssetLoader` does. (Amended by A2A-02: the client enforces every row except components per surface, surfaces per session, data model per surface and recomposition per surface, which need `SurfaceHost` state. Amended by the SurfaceHost bounds: components per surface, surfaces per session and data model per surface are enforced by `SurfaceHostLimits` on a host that sets it (`SurfaceHostLimits.A2A`); recomposition per surface is enforced by `maxRepaintsPerSecond` (`SurfaceHostLimits.A2A` sets 10).) Amended by the data model limits decision: components are bounded by count, not bytes; the accepted byte bound is 200 × the 256 KB message cap per surface (about 50 MB; × 16 surfaces); no separate limit. The server-side bounds on received inline catalogs are in B.6.

**URL fetch policy.** The only URLs the client dereferences are:
- the agent card, and the card's interface URLs (0.3 `url` and `additionalInterfaces`; 1.0 `supportedInterfaces`), each of which must pass the origin check (§8.1) against the configured agent origin, including an extended card and any card re-fetched during a session;
- `Image.url` (A.7.4);
- `openUrl`, which is a user-activated hand-off to the OS, never a fetch (A.7.2).

The SDK never dereferences `iconUrl`, `documentationUrl`, the URLs in `securitySchemes` (OAuth, OIDC), `Part.url` / 0.3 `FilePart.uri`, or push-notification configurations; it hands them to the app as untrusted strings. A cached card lives in memory only (C3; [a2a-1.0] §8.6).

**Tag:** reversible, **new**.

### B.9 API sketch (Kotlin signatures only)

```kotlin
// anysdui-a2a
public class A2aAgentConnection(
    agentOrigin: String,                       // https origin; the card is fetched from here
    credentials: A2aCredentialProvider,        // B.7: asked per request, never stored
    rendererCapabilities: RendererCapabilities, // B.3: sent on every message
    limits: A2aLimits = A2aLimits(),           // B.8
    engine: HttpClientEngine,                  // Ktor engine; the SDK builds its own client (B.7)
) {
    public suspend fun connect(): A2aSession  // fetch card, negotiate version + binding
}

public fun interface A2aCredentialProvider {
    public suspend fun headersFor(requestUrl: String): Map<String, String>
}

public class A2aSession {
    public val negotiatedVersion: A2aVersion  // V0_3 or V1_0
    public fun send(text: String): Flow<A2aSessionEvent>
    public fun sendA2ui(messages: List<A2uiRendererMessage>): Flow<A2aSessionEvent>
    public fun close()
}

public sealed interface A2aSessionEvent {
    public data class A2ui(val messages: List<A2uiMessage>) : A2aSessionEvent
    public data class Text(val text: String) : A2aSessionEvent
    public data class TaskState(val state: A2aTaskState) : A2aSessionEvent
    public data class Failed(val error: A2aError) : A2aSessionEvent
}
```

The session feeds `A2ui` events into a `SurfaceHost`, and `SurfaceHost` sends `action`, `callAgentFunction` and `rendererFunctionResponse` back through `sendA2ui`. The names here are a sketch. A2A-01 fixes them under its own plan review, and the concepts above bind. (Amended by A2A-02, which fixed them: `A2aAgentConnection(agentOrigin, supportedCatalogIds, engine, limits, allowInsecureLoopback)`, whose credential provider comes with A2A-03; an `A2aSession` with one session-wide ordered `events` flow and fire-and-forget `sendText` / `sendA2ui`, because `SduiTransport.send` returns nothing; and `A2aTransport`, the `SduiTransport` a `SurfaceHost` uses. `TaskState` also carries the `taskId`.) (Amended by A2A-03: the credential provider is the last parameter, `A2aAgentConnection(agentOrigin, supportedCatalogIds, engine, limits, allowInsecureLoopback, credentials: A2aCredentials? = null)`, a `fun interface A2aCredentials { suspend fun secretFor(scheme: A2aAuthScheme): String? }` rather than the `headersFor(requestUrl)` sketch; `A2aErrorKind.CREDENTIALS` reports a missing or failing secret.) (Amended by the inlineCatalogs change: `inlineCatalogs: Map<String, JsonObject> = emptyMap()` is the new last parameter, after `credentials`.) (Amended by A2A-06: `A2aSession.a2uiExtensionUri` and `A2aSession.agentCatalogIds` report the extension the session activates and the catalog ids its card advertises.)

### B.10 Test strategy (RD-24) — accepted (gated)

**Decision:**
- Recorded fixtures are replayed on every PR with no Python in the PR job: `contract/fixtures/a2a/adk-0.3-a2ui-1.0/` today, and A2A 1.0 fixtures written from the [a2a-1.0] examples.
- The pinned ADK sample (`samples/adk-a2ui-agent`) stays for manual runs.
- A nightly live job comes with A2A-04b once the agent SDK ships v1.0 (RD-27).
- A2A-05 gives a live Kotlin agent that the client is tested against in the JVM test suite.

(Amended by A2A-04:
- The replay suite is `anysdui-a2a/src/jvmTest/.../replay/`.
- It includes a recorded conversation only when its `validation.json` marks every response `valid` and every request `valid` or `n/a`. From SPIKE-00 that is the variant with no suffix, so no spec-derived 0.3 set is needed.
- The 1.0 fixtures are `contract/fixtures/a2a/spec-derived-1.0/`: a2a v1.0.1 envelopes around SPIKE-00's validated A2UI messages.
- A2A-05's recordings (`anysdui-server-1.0/`, same format) join the suite when A2A-05 lands.
- `make test-ci` now runs `:anysdui-a2a:jvmTest`, matching the PR build.)

(Amended by A2A-05: the recordings are `contract/fixtures/a2a/anysdui-server-1.0/`. `A2aFixtureRecordingTest` makes them against the real server in DEV_LOOPBACK, and fails when a fresh recording differs from the committed files. The replay suite plays the counter, `form` and `layout` conversations against the client. The folder's `methods/` records the other methods, including the BEARER card and a 401 (L22, L49).)

(Amended by A2A-04c: the replay oracle keeps its part-kind state per turn and skips top-level user-role messages, as the session does. `methods/05` (SubscribeToTask) and `methods/04` (CancelTask) replay through the session's resubscribe and `cancel()` paths. `01`, `02`, `03` and `06` stay server-side coverage, because the client never sends a GetTask, a non-streaming SendMessage or a 0.3 version header. A completeness check fails on any recording that is neither replayed nor named server-only.)

(Amended by A2A-04a: the spec-derived 1.0 conversation and the ADK 0.3 conversation are also replayed into a STRICT `SurfaceHost` with the basic catalog and drawn in an `ImageComposeScene` (`A2aReplayRenderTest`). The 0.3 conversation is the a2ui-agent-sdk 0.9.0 re-recording in `contract/fixtures/a2a/adk-0.3-a2ui-1.0-sdk09/`, replaced by the 0.10.0 re-recording in `contract/fixtures/a2a/adk-0.3-a2ui-1.0-sdk010/`. The 0.6.0 recording binds with `{"path": …}`, which the A2UI re-vendor to upstream main replaced with `@path`, so it is not drawn. The `anysdui-server-1.0` recordings stay message-level, because they use `sample-designsystem`'s catalog. The new jvmTest dependencies, `:anysdui-compose-basic` and the skiko / Compose desktop runtime, are test-only (operator decision).)

**Tag:** gated (CI toolchain). It blocks A2A-04.

---

## 6. Chapter C — LLM-fast catalogs

### C.1 Examples and `instructions` (RD-29, with RD-6 and RD-7)

**RD-6 and RD-7 are Phase 0 decisions, and both are accepted.**
- **RD-6:** accept RFC-0003 §§4.1–4.5 and §12, and lift its §13.6 non-goal on the bundle. The bundle is exactly the `inlineCatalogs` payload (RFC-0003 §12.2), which B.3 now needs.
- **RD-7:** accept the `@SduiExample` and `@SduiUsage` annotations. This is a public API.

**RD-29 — accepted (the sibling Markdown file):**
- `@SduiExample` on components emits `x-example`.
- A sibling Markdown file next to the catalog emits its `instructions`. The RC catalog has an `instructions` key, as `contract/a2ui/basic_catalog.json` does. A catalog-level `@SduiCatalog(instructions = …)` annotation was the alternative and was not chosen; it would have added irreversible public API to `anysdui-annotations`, the same class of change as RD-7.
- KSP also writes `examples/*.json` as complete agent-to-renderer message lists that validate against `agent_to_renderer_list.json`.

*Delivered by LLM-01, 2026-10-05:* the file is `<module>/catalog-instructions.md`, and Gradle passes its text to the processor as the `anysdui.instructions` KSP option. `@SduiCatalog(instructions = …)` already existed when this was decided, so it stays as the fallback for a catalog without the file; declaring both fails the build. A component's `x-example` is its first node in its own example, or else its first node across the catalog's examples in name order.

**Tag:** reversible (the sibling Markdown file). It blocks LLM-01.

### C.2 Default advertised catalogs (RD-30) — accepted

**Decision (the operator's, over the drafted recommendation):** by default a renderer advertises every catalog it has registered. Apps can narrow the list, per `SurfaceHost` or A2A session, so a host can give a third-party agent a narrower set than its own agent.
- **Reach follows the list.** Only advertised catalogs resolve (A.4), so the advertised set bounds which components and functions an agent can use, not only the prompt. The KDoc on the narrowing API states that the default exposes every agent-callable function of every registered catalog.
- **Prompt cost.** Every advertised catalog enlarges every agent prompt. RD-28 caps each catalog's prompt at 12k tokens, so the total grows with the number of registered catalogs, and an app that links several catalog modules pays for all of them on every turn unless it narrows the list. LLM-04 measures the KPIs per catalog, and it also reports the total for the default set.
- **Rejected alternative:** the basic catalog plus the app's one design catalog, the smaller default the draft recommended.

**Tag:** reversible. It blocks BAS-05 and A2A-02.

### C.3 KPIs (RD-28) — decided

Amended by the operator on 2026-11-10 (decision record) to the best measured configuration of the live runs: each latency target is the fastest model's slower catalog, rounded up (Claude Haiku 5.5). The pipeline validity and repair-round targets are the best basic-catalog values measured (9/10 and 0.20). Times run from the request to the first validated surface, for answers of at most 12 components.

| Target | Server pipeline | Direct single call |
|---|---|---|
| First-pass STRICT validity | ≥ 90 % | ≥ 95 % |
| p50 | ≤ 5.5 s | ≤ 3.5 s |
| p95 | ≤ 6.5 s | ≤ 5.5 s |
| Average repair rounds | ≤ 0.2 | not applicable |

The prompt size is unchanged: ≤ 12k tokens per catalog on the direct-JSON agent path, envelope and common types included. The operator's gate on the generation profiles is 30 500.

The original targets (decision record) were first-pass STRICT validity ≥ 95 % (Gemini Flash and Claude Sonnet), p50 ≤ 2.0 s and p95 ≤ 4.5 s on the server pipeline, and average repair rounds ≤ 0.1. No model met the latency targets in any run.

LLM-04 measures them on the basic and M3 catalogs.

### C.4 Non-goal: compact output formats

AnySDUI does not adopt a compact generation format such as upstream's "express" format (`conformance/agent/express/` at the pin). The output format is the agent's choice. AnySDUI renders the standard messages that come out of the agent, whatever format the model wrote.

---

## 7. Alternatives considered

**Rendering basic-catalog payloads** (§8 B):
1. Name aliases in M3. Rejected: the required properties differ, so upstream payloads still fail STRICT.
2. Translate ingress into M3 or foundation payloads. Rejected: errors would name properties the agent never sent, and the translation is lossy.
3. A schema-identical basic catalog generated by KSP. **Chosen** (A.7.1).

**How AnySDUI speaks A2A** (§8 C):
1. A server-side bridge only. Rejected as the primary path: every app would need an AnySDUI server between it and the agent, holding the agent's credentials.
2. Official A2A SDKs on the renderer. Rejected: upstream's Kotlin agent SDK is JVM-only ([kotlin-sdk]), and a2a-java is a Java library, so neither reaches iOS or Web.
3. A renderer-side client on Ktor and kotlinx.serialization. **Chosen** (B.2).

**A2A wire versions** (§8 D):
1. 1.0 only. Rejected: ADK agents built with A2UI's SDK speak 0.3 today (`a2a-sdk<0.4`, spike report).
2. 0.3 only. Rejected: 1.0 is the current spec, and ADK allows `a2a-sdk<2` ([adk]).
3. Both, negotiated. **Chosen** (B.1).

**Theme carrier** (§8 E):
1. Keep `surfaceProperties` as a deviation. Rejected: it is non-conformant, because the schemas are closed.
2. `setTheme` only. Rejected as the only path: the first paint would be unthemed.
3. `createSurface.metadata.extensions`. **Chosen**, with the key corrected and the RC's "non-visual metadata" framing weighed in A.3.

**The ADK v1.0 gap** (§8 H): waiting with nothing in between, and a 0.9.1 → 1.0 ingress adapter, were both rejected. A time-boxed spike was chosen (RD-27).

**Making generation fast** (§8 I):
- Token-level streaming on the renderer was rejected: it conflicts with atomic per-message apply, and upstream streams whole messages agent-side.
- A compact output format on the AnySDUI side was rejected as the agent's choice (C.4).
- Catalog quality and size were chosen (Chapter C).

**One RFC or two** (§8 K): two RFCs would carry the same C2/C7 amendments to the same reviewer, one after the other. One RFC with per-chapter status was chosen.

**Closing the agent gap** (§8 L): options A, B and C, as decided in RD-20 (B.6).

**The API break policy** (A.2), **the basic catalog placement** (A.7.1) and **the A2A module placement** (B.2) each list their alternative in place.

---

## 8. Security

This section is for the security-reviewer, who reviews it on the PR (DoD 5).

### 8.1 Definitions

- **Origin.** Scheme, host and port, compared after normalisation: the host lower-cased and converted from IDNA to punycode, and the default port made explicit. A URL with userinfo (`https://agent@evil`) is rejected, as are a trailing-dot host, a percent-encoded host and a non-dotted-quad IPv4 form (`2130706433`, `0x7f.1`). IPv6 literals are compared in canonical form. (Amended by A2A-02: the client has no IDNA or IPv6 normaliser on every target, so it fails closed: a non-ASCII host is rejected (apps pass punycode), and IPv6 literals are compared lower-cased as text, so a non-canonical form is refused, never admitted.) The origin check and the fetch use the same URL parser. Only `https`, except loopback.
- **Loopback.** The literal name `localhost` (not `*.localhost`), `127.0.0.0/8` and `::1`, the set `AiAccessPolicy` already uses. Any loopback exception is an explicit opt-in flag that defaults to off, never inferred from the build type.

### 8.2 Threats and mitigations

| Threat | Where | Mitigation |
|---|---|---|
| Credential leakage through logs, persistence or cleartext | B.7 | host-supplied per-request provider; TLS only, with an opt-in loopback exception; never persisted (C3), logged or in `toString()`; header names must be tokens and CR/LF is rejected |
| Credential or request body sent to another host | B.7, B.8 | the provider is called only for URLs that pass the origin check; no redirect is ever followed (a 3xx is an error); the SDK builds its own client from an engine, so app plugins cannot add credentials; the engine contract (no redirects, cookies, authenticator or credential interceptors; `credentials: "omit"` on web) is documented and tested per engine |
| Card spoofing and SSRF through card URLs | B.8 | cards only from the configured origin's `/.well-known/agent-card.json`; interface and extended-card URLs must pass the origin check; icon, documentation, security-scheme, file and push URLs are never dereferenced |
| Unauthorised use of the server's model keys | B.6 | mandatory authentication off loopback; `AiAccessPolicy` with a principal-keyed rate limit and a required daily spend cap, fail closed; concurrent model-call cap; request-body, task-store and stream caps |
| Cross-caller task access | B.6 | CSPRNG task and context ids bound to the authenticated principal; another principal's task fails as unknown; `ListTasks` scoped to the principal; no extended card |
| Server-side SSRF through caller URLs | B.6 | push notifications off; `Part.url` and `FilePart.uri` never dereferenced |
| BYOK keys leaking into task history | B.6 | keys only in the scheme's header; never read from message content, never stored or logged |
| Unbounded agent-built state | B.8 | ≤ 16 surfaces per session; ≤ 256 KB data model per surface (enforced for agent writes on a host built with `SurfaceHostLimits.A2A`); ≤ 10 repaints per second per surface (`maxRepaintsPerSecond`) |
| Prompt injection through inline catalogs | B.3, B.6 | sent only to agents advertising `acceptsInlineCatalogs`; on A2A-05: bounded in UTF-8 bytes, no shadowing of registered ids, quoted in the data turn inside a nonce delimiter, `instructions` dropped, no tools, STRICT output |
| SSRF through inline-catalog `$ref` | B.6 | no remote reference resolution; only in-document and vendored pinned A2UI files |
| Oversized, deep or flooding streams | B.8 | per-event, line-buffer, body, message, depth, part-list, per-second and timeout bounds, enforced while streaming |
| Outbound call flood through `callAgentFunction` | A.5 | at most 16 in flight per surface; bound values share an identical call in flight and a settled answer (at most 256 cached, each at most 64 KiB), while actions and events never share or cache; any name no held catalog declares is routed, so these bounds, not the catalog, cap it; a caller-chosen `functionCallId` already in flight is `DUPLICATE`; one action runs at most 16 registry functions and never one whose result goes to the agent; unknown `functionCallId` responses dropped |
| Data model or function arguments reaching the wrong agent | B.4 | one `SurfaceHost` per A2A session, never shared |
| SSRF through `Image.url` | A.7.4 | allowlist empty by default; https only (loopback `http` behind an opt-in development flag); manual redirects re-checked per hop, no https → http; full private-range block list enforced at connect time on JVM/Android; allowlist as the control on Darwin and web |
| Decompression bombs | A.7.4 | 10 MB streamed body cap; dimensions read from the header before decoding (≤ 4 096 px long edge, ≤ 16.7 MP); unlisted formats and unparsable headers rejected; cache counts decoded bytes; 6 fetches in flight and 256 MiB decoded on screen, per process; peak 672 MiB of live decoded bytes in the terms of A.7.4; a whole load ends within 30 s |
| Ambient credentials on image requests | A.7.4 | separate client; no cookies, A2A credentials or `Referer`; `credentials: "omit"` on web |
| Script or scheme injection through `openUrl` and Markdown links | A.7.2 | the mandatory rules in [a2ui-basic]: `http`/`https` only, user activation, `noopener,noreferrer`; relative URLs rejected off the web; reference links and raw HTML are not links (autolinks are links); destination host shown |
| Parser blow-up in Markdown or `svgPath` | A.7.2, A.7.3 | linear-time Markdown parser with 32-level nesting cap; `svgPath` 4 096 characters and 512 commands (implicit repeats counted), non-finite rejected, values clamped |
| ReDoS through check `regex` | — (HRD-02) | handled by HRD-02 (closed): `SafeRegex.MAX_PATTERN_LENGTH = 256`, `ChecksEvaluator.MAX_REGEX_INPUT_LENGTH = 4096`; HRD-02b adds a step budget and a per-pattern value limit of 4 096 or 1 024 characters |
| Agent calling renderer-only functions, or binding agent-only ones | A.5 | reject `rendererOnly` and unregistered functions with `INVALID_FUNCTION_CALL`; `allowedCallers` read only from renderer-held catalogs; `agentOnly` functions bound in the UI rejected |
| Credentials requested in-band | B.4 | `TASK_STATE_AUTH_REQUIRED` is reported to the app; the SDK never sends credentials in-band |
| Theme spoofing | A.3 | RFC-0002's `themePolicy` (shipped default `merge`, `SurfaceHost.kt:43`) governs the `createSurface` theme (`surfaceProperties.theme` until MIG-06, then `anysdui_theme`), and `setTheme` and `setThemeMode` sent through `callRendererFunction`; hosts that embed agent surfaces can choose `hostOnly`. Before the `themePolicy` fix, `setTheme` and `setThemeMode` bypassed `themePolicy`; the fix applies it to both (`HOST_ONLY` rejects them with `INVALID_FUNCTION_CALL`), and is a prerequisite of MIG-03, which rewrites that handler (operator, stage-2 addendum) |
| Function exposure through the default catalog advertisement | C.2, A.4 | resolution limited to the catalogs advertised to the session; the advertised set narrowable per `SurfaceHost` or A2A session; `allowedCallers` read only from renderer-held catalogs (A.5); the narrowing API's KDoc states that the default exposes every agent-callable function of every registered catalog |
| Prompt-cost amplification on server-held keys | B.6, C.2 | A2A-05 intersects the advertised ids with its registered set, reads at most 16, and prompts from the primary catalog plus declared supplements; the principal rate limit and the fail-closed spend cap still apply |

## 9. Migration

| Published surface | Change | Path |
|---|---|---|
| `anysdui-protocol` messages | the July envelope becomes the RC envelope (A.5) | the wire and the Kotlin types change at once, as a hard break in one minor bump (A.2); MIG-03 |
| `CreateSurface.surfaceProperties` | replaced by `metadata.extensions.anysdui_theme` (A.3) | removed in the same minor bump (A.2); MIG-06 |
| Catalog files | RC catalog format; UAX #31 names (A.6) | regenerated by KSP; MIG-05 |
| Component resolution | by `catalogId` (A.4) | MIG-04; shipped scenarios migrated in the same PR |
| `hello` frame | RC capability shape (A.8) | the server accepts only the RC shape, in the same minor bump (A.2); MIG-03 |
| Agents calling `model3d.*` | renamed (A.6) | renamed at once; the old names are rejected (A.6); MIG-05 |
| New modules | `anysdui-compose-basic`, `anysdui-a2a` | added to C7 (§12.2); the C1 rationale's list of KMP library modules is a later register edit made by BAS-01 and A2A-01 when the modules exist |

## 10. Risks

- **The RC moves.** The pin plus the drift watch (A.1) turn upstream changes into issues, not surprises. A re-pin reopens only the sections it touches.
- **The RC's prose and schemas disagree** (A.5 `functionResponse`; B.3 activation header). This RFC follows the schemas and the A2A spec, and lists each case in §11 to report upstream.
- **The agent SDK and the extension spec disagree on part shape.** The spec says `data` is an array; the SDK sends one object per part (B.3). The client tolerates both; if upstream enforces the array, nothing breaks on receipt. Over A2A 0.3 the client sends one object per part, which the 0.3 schema requires, so an agent that enforces the array on 0.3 would reject it (B.3, amended).
- **The agent SDK stays on 0.9.** The client works against recordings and A2A-05. The ADK live run waits (B.5).
- **Unsigned agent cards.** A2A 1.0 defines card signatures ([a2a-1.0-proto] `AgentCard.signatures`). Verifying them is out of scope for Phase 1, so a compromised origin can serve a malicious card. The origin pinning in B.8 limits this, but does not remove it.

## 11. Open questions

Answered on 2026-09-29 (§13):
- 1, 5 and 6 are reported upstream; Claude drafts the reports, and the operator posts them;
- 2 needs no decision;
- 3 stays RFC-level;
- 4 is the Ktor route (A.7.4).

1. **Activation header.** [a2ui-ext] shows `X-A2A-Extensions` for JSON-RPC and HTTP, while A2A 1.0 names it `A2A-Extensions` ([a2a-1.0] §14.2.2). The client sends the header of the negotiated version. Should AnySDUI raise the mismatch upstream?
2. **Capabilities placement.** [a2ui-ext] says the capabilities are "attached to every A2A message" as `message.metadata["a2uiRendererCapabilities"]`, but one line writes `sendMessageRequest.message["a2uiRendererCapabilities"]`. The client uses `message.metadata`, as the examples do.
3. **Where the B.8 bounds live.** Should they be written into C6 (a separate issue), or stay RFC-level?
4. **The `Image.url` route.** Which route: the Ktor + `decodeToImageBitmap` route or a loader library (A.7.4)?
5. **Data part shape.** Should AnySDUI report upstream that `a2ui-agent-sdk` sends single-object `data` while [a2ui-ext] requires an array (B.3)?
6. **`functionResponse` naming.** [a2ui-protocol] prose mentions a `functionResponse` message, but the schemas define only `rendererFunctionResponse` and `agentFunctionResponse` (A.5). Should AnySDUI report it upstream?

## 12. Amendments on acceptance

This section quotes the amendments that depend on accepted decisions. Every decision they depend on was accepted (§13), and this PR applies them.

### 12.1 `CONSTRAINTS.md` C2 — depends on RD-17, RD-21 and RD-25

Replace the C2 constraint sentence with:

> **Constraint:** Wire messages strictly adhere to the A2UI v1.0 release candidate at the pin recorded in `contract/a2ui/PROVENANCE.md` (the vendored schemas in `contract/a2ui/`; re-pinned only by a PR with the conformance suite green, which updates that file and does not amend this constraint). A2UI is carried over AnySDUI's WebSocket binding (`/a2ui`) and over A2A 0.3 and 1.0 (JSON-RPC with SSE) as the A2UI A2A extension `https://a2ui.org/a2a-extension/a2ui/v1.0` (RFC-0004). Custom Compose styling and modifier operations are encapsulated as per-catalog extension types in `anysdui_types.<catalog-slug>.json`.

Add to the C2 rationale: "The pin policy, the WebSocket binding and the A2A transport were accepted in RFC-0004 (operator acceptance:)."

(Draft-time condition, now moot: RD-25 and RD-21 were both accepted, so both clauses stay.)

### 12.2 `CONSTRAINTS.md` C7 — depends on RD-2 and RD-22

In the C7 constraint, replace the module list with:

> The libraries `anysdui-annotations`, `anysdui-protocol`, `anysdui-runtime`, `anysdui-processor`, `anysdui-compose-foundation`, `anysdui-compose-material`, `anysdui-compose-material3`, `anysdui-compose-3d`, `anysdui-compose-basic` and `anysdui-a2a` publish as `com.fediim:<module directory name>` …

Add to the C7 rationale: "`anysdui-compose-basic` (the A2UI basic catalog) and `anysdui-a2a` (the A2A client) were added by RFC-0004 (operator acceptance:)."

(Draft-time condition, now moot: RD-2 and RD-22 were both accepted, so both modules are added.)

### 12.3 RFC-0002 §5.6 and §14 — depends on RD-18 (and the A.5 message set)

- **§5.6, the "Agent-supplied" bullet**, becomes: "**Agent-supplied:** `createSurface.metadata.extensions.anysdui_theme` ([RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) A.3), bounded at 65 536 UTF-16 characters, decoded as `ThemeSpec` against the catalog's extension file, and governed by `themePolicy`."
- **A supersession note at the head of §14**, directly under its heading:

  > **Superseded in part by [RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) (A2UI v1.0 release candidate).** The facts in §14.1 describe the July 2026 draft. Under the pinned RC the agent-to-renderer messages are `createSurface`, `updateComponents`, `updateDataModel`, `deleteSurface`, `callRendererFunction` and `agentFunctionResponse`; the renderer-to-agent messages are `action`, `callAgentFunction`, `rendererFunctionResponse` and `error`; `surfaceProperties` no longer exists; a catalog's `$defs` is closed to `anyComponent` and `anyFunction`; functions declare `allowedCallers`. Read §14.1–§14.5 with these substitutions: `callFunction` → `callRendererFunction`, `callableFrom` → `allowedCallers`, `functionResponse` → `rendererFunctionResponse`, `createSurface.surfaceProperties.theme` and `$defs.surfaceProperties` → `createSurface.metadata.extensions.anysdui_theme`, whose `ThemeSpec` schema lives in the catalog's sibling extension file (C2). Checklist item 1 counts the RC's message sets above; item 2 counts the RC's two `$defs` keys; item 4 applies to the `anysdui_theme` value.

- **§14.3, the first cell of the first body row** (Option), becomes: "Catalog **function** invoked with `callRendererFunction` (e.g. `setTheme`, `setThemeMode`, declared `allowedCallers: agentOnly`)". The Compliance and Verdict cells are unchanged.
- **§14.3, the first cell of the third body row**, becomes: "`deleteSurface` + `createSurface` with a new `metadata.extensions.anysdui_theme`". The other cells are unchanged.
- **§14.3, the closing sentence**, becomes: "So §5.6 becomes: the **initial** theme rides `createSurface.metadata.extensions.anysdui_theme`; **subsequent** agent-driven changes are a catalog function call; **mode** follows the host or an explicit call. `themePolicy` still governs whether an agent-supplied theme or `setTheme` call is honoured at all (for `setTheme`, once its `themePolicy` gap is fixed)." The parenthetical is a factual correction added at acceptance: the `themePolicy` issue was filed after this section was drafted.
- **§14.4, the second bullet**, becomes: "The `states` and `stateLayers` blocks live inside `ThemeSpec`, carried in `createSurface.metadata.extensions.anysdui_theme` and declared in the catalog's sibling extension file (RFC-0004 A.3)."

### 12.4 RFC-0003 — depends on RD-6 (and RD-7)

- **Status header:** add "§§4.1–4.5 and §12 accepted (operator)" to the binding parts.
- **§13.6:** remove "Catalog bundle and generation profile (items 4, 5 in §7)", and replace it with "Generation profile (item 5 in §7)". The bundle is LLM-02.
- **§7:** Seq 3, 4 and 11 already point at LLM-01, LLM-02 and LLM-03, so §7 needs no change.

### 12.5 `unassigned.md`

- **Add entries** for every accepted reversible decision: A.4 (resolution order), A.5 (previous value kept while pending; the 10 s timeout; the 16-call cap and sharing), A.7.2, A.7.3, A.8 (RD-25), B.1 (RD-21), B.3 (object-or-array tolerance, the per-version activation header, both MIME types), B.4 (one `SurfaceHost` per session, a `surfaceId` collision as a surface error, `AUTH_REQUIRED` handling), B.8, C.1 (RD-29) and C.2 (RD-30), and from the stage-2 addendum the RC-only `hello` frame (A.8), resolution limited to advertised catalogs (A.4, C.2) and A2A-05's catalog limits (B.6).
- **No decision is left awaiting the operator**, so no partial-acceptance entry is needed.
- **`a2ui-rc-pin-323` is amended** for the RD-17 ratification: the permalink is added to its `rationale` (no ledger entry uses a status or supersession field).
- **Mark as superseded, citing this RFC** (recorded in the entry's `rationale`, citing this RFC and the superseding section, as `kotlin-ksp-pinned-stable-101` records its supersession of `kotlin-ksp-unchanged-158`):
  - `surface-properties-no-strict-schema-check-201` (A.3);
  - `multi-catalog-client-spi-composition` (A.4);
  - `server-theme-broadcast-callfunction-261` (A.5);
  - `ios-model3d-gesture-writeback-scope` (A.5, for its `callFunction` wording);
  - `a2ui-harness-deviations-326` (A.5, for its `CallFunction` routing).
- **Amend `catalog-fns-3d-supplemental`** for A.4's resolution by `catalogId`. It names no `model3d` function, so A.6 changes nothing there.
- **`compose-catalog-ids-derived`** is unchanged (A.4).

## 13. Decision record

Accepted by the operator on 2026-09-29, answering interactively in the Claude Code session. The record is posted on the RFC-0004 issue, and the Phase 0 items are also noted on the roadmap review. Previously decided and unchanged: RD-5, RD-20, RD-27 and RD-28 (§1.1).

| Item | Decision | Tag | Ledger |
|---|---|---|---|
| RD-17 | Pin and drift watch (A.1): ratified | reversible | `a2ui-rc-pin-323` (amended) |
| RD-19 | Hard break in one minor bump, no deprecation cycle (A.2) | irreversible | — |
| RD-18 | Theme in `createSurface.metadata.extensions.anysdui_theme` (A.3) | irreversible once published | — |
| A.4 | `catalogId` resolution order, with errors reported to the agent | reversible | `rfc0004-a4-catalogid-resolution` |
| A.5 | The RC function-call messages; previous value kept while pending, 10 s timeout, 16 in flight per surface, identical calls shared | message set follows the RC; AnySDUI's choices reversible | `rfc0004-a5-function-call-choices` |
| A.6 | `model3d_*` renames as a hard break, with no alias | irreversible once published | — |
| RD-2 | New module `anysdui-compose-basic` (A.7.1) | irreversible | — |
| A.7.2–A.7.3 | Markdown subset, and `svgPath` bounds | reversible | `rfc0004-a7-markdown-svgpath` |
| RD-3 | `Image.url` through Ktor and `decodeToImageBitmap`; the Ktor `implementation` edge in `anysdui-compose-basic` is approved (A.7.4) | gated, approved | — |
| RD-25 | WebSocket binding kept and aligned (A.8) | reversible | `rfc0004-rd25-websocket-binding` |
| RD-26 | The `jvmTest` networknt dependency: ratified (A.8) | gated, approved | — |
| RD-21 | A2A 0.3 and 1.0, JSON-RPC with SSE first (B.1) | reversible | `rfc0004-rd21-a2a-versions` |
| RD-22 | New module `anysdui-a2a`; the Ktor `api` edge is approved (B.2) | irreversible; gated, approved | — |
| B.3–B.4 | A2UI extension handling and the conversation model | reversible | `rfc0004-b3-b4-extension-and-sessions` |
| B.6 | A2A-05 inbound access control and inline-catalog handling | gated (auth), approved | — |
| RD-23 | Credentials from a host provider, asked per request (B.7) | gated, approved | — |
| B.8 | Ingress bounds and URL fetch policy; they stay RFC-level, and C6 is not amended (open question 3) | reversible | `rfc0004-b8-ingress-bounds-accepted`, `rfc0004-ingress-bounds-rfc-level` |
| RD-24 | Recorded fixtures, with no Python in PR CI (B.10) | gated, approved | — |
| RD-6 | RFC-0003 §§4.1–4.5 and §12 accepted; the §13.6 bundle non-goal is lifted (C.1, §12.4) | operator | — |
| RD-7 | `@SduiExample` and `@SduiUsage` accepted (C.1) | irreversible (public API) | — |
| RD-29 | `instructions` from a sibling Markdown file (C.1) | reversible | `rfc0004-rd29-instructions-sibling-file` |
| RD-30 | Every registered catalog advertised by default (C.2) | reversible | `rfc0004-rd30-advertise-all-catalogs` |
| Open questions 1, 5 and 6 | Report upstream to google/A2UI; Claude drafts the reports, and the operator posts them | — | — |
| Open question 4 | The Ktor route (RD-3 above) | — | — |
| Addendum 1 | The server accepts only the RC `hello` shape, with no transition window (A.8, §9) (addendum) | reversible | `rfc0004-rd25-websocket-binding` (amended) |
| Addendum 2 | Only catalogs advertised to a session resolve; the advertised set is per `SurfaceHost` or A2A session (A.4, C.2, §8.2) | reversible | `rfc0004-a4-catalogid-resolution` (amended), `rfc0004-rd30-advertise-all-catalogs` (amended) |
| Addendum 3 | The `themePolicy` fix blocks MIG-03 and also puts `setThemeMode` under `themePolicy` (§8.2) | sequencing | — |
| Addendum 4 | A2A-05 intersects advertised ids with its registered set, reads at most 16, and prompts from the primary catalog plus declared supplements; inline catalogs are sent only for ids the card does not list (B.3, B.6) | reversible | `rfc0004-a2a05-catalog-limits` |

[a2ui-protocol]: https://github.com/google/A2UI/blob/c2d84268ff41d35e0fba8503ad693c963179ec7f/specification/v1_0/docs/a2ui_protocol.md
[a2ui-ext]: https://github.com/google/A2UI/blob/c2d84268ff41d35e0fba8503ad693c963179ec7f/specification/v1_0/extensions/a2a/docs/a2ui_extension_specification.md
[a2ui-basic]: https://github.com/google/A2UI/blob/c2d84268ff41d35e0fba8503ad693c963179ec7f/catalogs/basic/v1/basic_catalog_implementation_guide.md
[a2a-1.0]: https://github.com/a2aproject/A2A/blob/3303592588e388e62e0f69f701af531d2f4e3991/docs/specification.md
[a2a-0.3]: https://github.com/a2aproject/A2A/blob/8d57eba286de756176892518a8fc39b0ac2ccefb/docs/specification.md
[a2a-0.3-ext]: https://github.com/a2aproject/A2A/blob/8d57eba286de756176892518a8fc39b0ac2ccefb/docs/topics/extensions.md
[a2a-1.0-proto]: https://github.com/a2aproject/A2A/blob/3303592588e388e62e0f69f701af531d2f4e3991/specification/a2a.proto
[adk]: https://github.com/google/adk-python/blob/v2.10.0/pyproject.toml
[kotlin-sdk]: https://github.com/google/A2UI/blob/c2d84268ff41d35e0fba8503ad693c963179ec7f/kotlin/agent_sdk_legacy/build.gradle.kts
[cmp-decode]: https://github.com/JetBrains/compose-multiplatform/blob/v1.12.0/components/resources/library/src/commonMain/kotlin/org/jetbrains/compose/resources/ImageDecoders.kt
