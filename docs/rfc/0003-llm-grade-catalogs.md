# RFC-0003 — LLM-grade catalogs

| | |
|---|---|
| **Status** | **Partially accepted — §13 accepted and binding (operator, 2026-09-21/22; CONSTRAINTS.md Seams); §§4.1–4.5 and §12 accepted (operator, via RFC-0004 RD-6); the rest of §§1–11 proposed.** Independent of RFC-0002: nothing here changes the wire format, so it can land first. |
| **Date** | 2026-09-16 |
| **Affects** | `anysdui-processor` · `contract/catalogs/` · `server` catalog endpoints · `server-ai-*` modules · playground editor channel (`/playground/ws`) · Playground AI helper · CI |
| **Related** | [RFC-0002](0002-theming-styling-and-states.md) (its new vocabulary inherits this documentation contract) · `docs/plans/theming-styling-research.md` |
| **Tracking issues** | AIH-01..09 — see §13.7 |

> **Amended.** C5 now also allows a component catalog declared in code (`CodeFirstCatalog`); KSP stays the preferred path. See [the manual-catalog guide](../guides/catalog/manual-catalog.md).

---

## 1. Summary

A catalog is not only a validation schema. It is the **prompt** that tells a model what it may build and how. Ours is currently a validation schema and nothing else: across all five generated catalogs there are **68 components, 351 properties, and zero descriptions**. Every catalog also refers to A2UI types by absolute URL, so a model cannot resolve the schema it is handed without network access.

This RFC makes catalogs first-class model-facing artifacts:

1. **Harvest the KDoc we already write** — the project mandates AI-first docstrings on every public symbol and has them checked in PR review (there is no separate `doc-auditor` gate), then the processor throws all of it away. Emitting it is the single highest-value change here.
2. **Publish three artifacts per catalog** instead of one: the modular schema (today's, for validation), a **freestanding bundle** with every `$ref` inlined, and a **generation profile** restricted to the JSON Schema subset that strict structured outputs and tool schemas actually accept.
3. **Serve the catalog as a tool surface, not one blob**: an index plus per-component detail plus a validate-and-repair tool, so a model spends tokens only on the components it is using.
4. **Gate documentation quality in CI** the way we gate Kotlin docstrings, and **measure** generation quality with a golden-prompt eval.

## 2. Motivation — the measured gap

Generated from the vendored catalogs on `origin/main` 94725d9:

| Catalog | Bytes | Components | With description | Properties | With description | External `$ref`s | `instructions` |
|---|---|---|---|---|---|---|---|
| `compose-foundation` | 30,663 | 16 | **0** | 86 | **0** | 55 | 2 sentences (119 ch) |
| `compose-material` | 34,516 | 20 | **0** | 96 | **0** | 58 | 2 sentences (119 ch) |
| `compose-material3` | 42,224 | 24 | **0** | 118 | **0** | 70 | 2 sentences (119 ch) |
| `sample-designsystem` | 14,352 | 7 | **0** | 37 | **0** | 21 | 3 sentences (155 ch) |
| `compose-3d` | 6,546 | 1 | **0** | 14 | **0** | 13 | 9 sentences (925 ch) |
| **AGenUI, for comparison** | 152,004 | 25 | **25** | 455 | **290** | 2 | rich, per component |

`compose-3d` is the one catalog that already argues this RFC's case from inside the tree. Its 925-character `instructions` block names the per-platform model formats, the bounds on `cameraDistance`, the semantics of `onTap` and the origin allowlist — exactly the *Guided* quality §3 asks for, hand-written because the generator offers nowhere to put it. The gap is not that authors will not write guidance; it is that every component-level and property-level place to put it is unreachable from Kotlin today.

What a model sees for `DsButton` today, in full:

```json
{"allOf":[{"$ref":"https://a2ui.org/…/common_types.json#/$defs/ComponentCommon"},
 {"properties":{"component":{"const":"DsButton"},
  "content":{"$ref":"https://a2ui.org/…#/$defs/ChildList","x-scope":"RowScope"},
  "enabled":{"$ref":"https://a2ui.org/…#/$defs/DynamicBoolean","default":true,"x-default":"true"},
  "modifier":{"$ref":"anysdui_types.json#/$defs/ModifierOps"},
  "onClick":{"$ref":"https://a2ui.org/…#/$defs/Action"},
  "variant":{"default":"primary","enum":["primary","secondary","ghost"],
             "x-default":"DsButtonVariant.Primary"}},
  "required":["component","content","onClick"]}],"type":"object"}
```

Nothing says what a `DsButton` is, when to use it rather than `DsText` with a click action, what `ghost` means, that `content` must reference a component by id rather than inline it, or that `variant` values map to filled/filled-accent/transparent. Upstream A2UI documents exactly these things for its own `Button` — *"Use a 'Text' component for a labeled button. Only use an 'Icon' if the requirements explicitly ask for an icon-only button. Do NOT define the child component inline."* — and our generated catalogs carry none of it.

Meanwhile the source **already has the answers**. `DsButtonVariant` documents all three entries (`Primary` = "Filled button using the primary theme color", and so on) and `DsButton` has a KDoc summary. The processor never reads `KSDeclaration.docString`; a grep for `docString` in `AnySduiProcessor.kt` returns nothing.

Three consequences visible in the repository:

- **The Playground AI helper is keyword matching, not schema reasoning.** `PlaygroundAiHelper.kt` branches on `prompt.contains("remember")` and similar, because the catalog cannot tell a model what to build.
- **Catalog knowledge lives in a plan document.** `docs/plans/ai-helper-catalog-mapping.md` (since deleted) hand-writes facts like "the foundation catalog contains no `Button`; map the concept to a clickable `Box`" and per-catalog icon component names. That is catalog content maintained by hand, in prose, outside the catalog — exactly the drift C5 exists to prevent (catalog content comes from compiled component code: KSP, or code-first declarations).
- **Token cost is paid for schema, not for meaning.** The material3 catalog is ~10.5k tokens of mostly-`$ref` JSON; resolving A2UI `common_types.json` adds ~2.4k more, and `basic_catalog.json` another ~13k. An agent pays a five-figure token bill to learn less than a one-page prose summary would tell it.

## 3. What "LLM-grade" means

Eight properties, each independently testable:

1. **Self-contained.** No network fetch required to resolve a type. AGenUI inlined every `$ref` for exactly this reason.
2. **Semantically described.** Every component and every property carries a sentence saying what it is and when to use it — not a restatement of its type.
3. **Constrained.** Enums, defaults, required lists, and closed objects, so invalid output is unrepresentable rather than merely detectable.
4. **Guided.** Catalog-level instructions: composition rules, the spacing and elevation scale, which component to reach for, and what not to do.
5. **Exemplified.** At least one minimal valid payload per component, and one composed example per catalog.
6. **Budget-tiered.** An index cheap enough to always include, with detail fetched per component on demand.
7. **Machine-checked.** A CI gate that fails when a component or property ships undocumented, mirroring the `doc-auditor` gate on Kotlin symbols.
8. **Repairable and measured.** Validation errors a model can act on, and an eval that reports first-pass validity so "we improved the catalog" is a measurement rather than a feeling.

## 4. Proposal

### 4.1 Harvest the KDoc (the big one)

The processor reads `KSDeclaration.docString` for the annotated composable, each value parameter, each enum class and each enum entry, and emits:

| Source | Target in `catalog.json` |
|---|---|
| Composable KDoc summary (first sentence) | `components.<Name>.description` |
| Remaining KDoc prose, minus tags | appended to the same `description` |
| `@param x …` | `properties.x.description` |
| Enum entry KDoc | `properties.<p>.x-enumDescriptions.<value>` |
| `[Recipe]` block from `inline-ai-doc-encoder` | `x-recipe` — a minimal valid payload (§4.5) |
| `[Invariant]` / `[Anti-Pattern]` / `[Banned]` tags | `x-invariants` / `x-antiPatterns` (arrays of strings) |
| `@SduiCatalog(instructions = …)` + the catalog class KDoc | `instructions` (amended by LLM-01, 2026-10-05: the primary source is the module's `catalog-instructions.md`, passed as the `anysdui.instructions` KSP option; the annotation value is the fallback) |

This costs the catalog author nothing: the docs are already mandatory, already checked in PR review, and already written in an AI-first style. The processor's job is to stop discarding them.

Two additions to `anysdui-annotations` where KDoc cannot carry the meaning:

- `@SduiExample("""{ … }""")` on a composable — one canonical payload, compiled into `x-example`.
- `@SduiUsage(prefer = "…", avoid = "…")` — short, structured guidance that belongs in the catalog rather than in prose docs (for instance "prefer `M3Text` over `BasicText` inside Material surfaces").

*Amended by LLM-01, 2026-10-05:* the shipped shapes are `@SduiExample(name, json)` and `@SduiUsage(text)`. `json` is a complete agent-to-renderer message list, written to `examples/<name>.json`; a component's `x-example` is its first node in its own example, or else its first node across the catalog's examples. `@SduiUsage` is emitted as `x-usage`.

*Amended by LLM-05, 2026-10-17:* `@SduiPreferred` marks preferred components and the properties agents should set; it is emitted as `x-preferred: true` and selects the generation profile only.

### 4.2 Three artifacts per catalog

| Artifact | Consumer | Shape |
|---|---|---|
| `catalog.json` (today) | runtime validation, tooling | modular, external `$ref`s, unchanged |
| `catalog.bundle.json` | agents, prompts, third-party renderers | every `$ref` inlined, including A2UI common types; self-contained |
| `<slug>.generation-profile.json` | strict structured outputs and tool schemas | the restricted subset in §4.3 |

All three are generated by the same KSP pass, deterministically ordered (C5), and vendored under `contract/catalogs/` with the existing drift check. A code-first catalog builds only the `catalog.json` shape, with no bundle or generation profile.

### 4.3 The generation profile

Structured outputs and strict tool use accept only a subset of JSON Schema. Per the current Claude API documentation: `object`, `array`, `string`, `integer`, `number`, `boolean`, `null`, plus `enum`, `const`, `anyOf`, `allOf`, `$ref`/`$defs` and the standard string formats; **`additionalProperties: false` is required on every object**; and **recursive schemas, numeric constraints (`minimum`, `maximum`, `multipleOf`), string constraints (`minLength`, `maxLength`, and patterns) and complex array constraints are not supported**.

Three consequences for us:

1. **A2UI's flat component list is a gift.** Components are a flat array whose children are referenced *by id*, never inlined, so a component tree is **not a recursive schema**. Our catalogs are therefore expressible in the strict subset, where a nested-children design would not be. This is worth stating explicitly, because it is an argument against ever "simplifying" the wire to inline children.
2. **Patterns move to the validator.** The hex-colour `pattern` and similar constraints are stripped from the generation profile and enforced by `CatalogValidator` and by the repair loop (§4.6). The profile documents them in prose in the property description instead, where a model can actually act on them.
3. **`unevaluatedProperties` cannot be used.** AGenUI's catalog leans on it; ours must close objects with `additionalProperties: false` instead, which the generation profile does per component.

The profile is emitted per catalog and per component, so a caller can constrain generation to one component when repairing a single node.

### 4.4 Tool surface instead of one blob

The Playground already has the right idea — `PlaygroundCatalogMapper` exposes `get_available_catalogs` and `map_semantic_concept` — but the answers are hand-written. Generate them instead, and expose a small, stable tool set usable by the Playground helper, by a published skill, and by an MCP server:

| Tool | Returns |
|---|---|
| `list_catalogs` | catalog ids, titles, one-line descriptions, component counts |
| `list_components(catalogId)` | component names with one-line descriptions — the index, small enough to always include |
| `get_component(catalogId, name)` | full description, properties with descriptions, enum meanings, example, invariants, anti-patterns |
| `find_component(concept, catalogId)` | ranked matches for a concept ("button", "list", "input"), generated from descriptions and `@SduiUsage`, replacing the hand-written mapping table. On the server this is a decision-model call (§13.2 D2); a lexical ranking for on-device use is described below |
| `validate_tree(components, catalogId)` | STRICT validation result with model-readable errors (§4.6) |
| `get_generation_schema(catalogId, name?)` | the §4.3 profile, for structured output |

Budget: the index for material3 is on the order of a few hundred tokens against ~10.5k for the whole catalog, so a generation loop pays for detail only on the handful of components it actually uses.

**Lexical search.** `anysdui-runtime` ships a ranked, in-memory search over a catalog's own text: `CatalogComponentSearch`, implemented by `LexicalComponentSearch` (BM25 over names, descriptions, property text, `x-usage`, `x-invariants` and `x-antiPatterns`), and `EmbeddingComponentSearch` for vectors computed elsewhere. `SemanticComponentSearch` in `server` uses it over the committed `embeddinggemma` vectors of the basic and Material 3 catalogs, embedding each query through a local Ollama. It is not wired to the pipeline, and a change to either catalog needs a re-record. The pipeline does not use either search, under any `AI_DECISION_MODEL` value: its `find_component` and its shortlist stay with the decision model, or are dropped under `none` (§13.2 D2). Figures are in the component search report.

On-device shortlisting, for a model with a small context (the model side was measured; see the on-device spike report):

1. Parse the catalog the app bundles with `RcCatalog.fromJson` and build one `LexicalComponentSearch` at start.
2. For a request, take `search(prompt, catalogId)`: at most 8 names.
3. Send the model the component index and the full detail of those names only.
4. When the search returns nothing, send the index with every component's detail, or the details of a fixed default set.

### 4.5 Examples that are tests

`x-example` and `x-recipe` payloads are extracted at build time and **validated in the processor's own test suite** against the catalog they belong to. An example that stops being valid fails the build. Documentation that can rot into a lie is worse than none, and this is the cheapest possible guard.

*Amended by LLM-01, 2026-10-05:* the processor and its tests cannot import the runtime validator (CONSTRAINTS seam 3), so the guard has two layers. The processor checks each example's structure at build time and fails the build with a JSON Pointer and the expected value. STRICT validation runs in `:server:test` (`ShippedPayloadValidationTest`) over the vendored first-party examples, which `:anysdui-protocol:jvmTest` ties to the processor's output byte for byte. A third-party catalog gets the first layer and validates in STRICT in its own tests.

### 4.6 Errors a model can repair

`A2uiError.Validation` gains a model-facing shape: the JSON Pointer path, what was expected, the allowed values where the set is closed, and the nearest match when a name is close (`"DsButon" → did you mean "DsButton"?`). The repair contract is then: generate → `validate_tree` → on failure feed back only the errors and the relevant `get_component` entries → regenerate the failing nodes. Most of this machinery exists; what is missing is that errors are written for developers reading a console, not for a model editing JSON.

### 4.7 A documentation gate for catalogs

A CI check — the catalog analogue of `doc-auditor` — fails the build when a generated catalog contains a component or property without a description, an enum without per-value descriptions, or a component without an example. It runs on the vendored artifacts, so it also catches drift between source and vendored copy. Existing gaps are grandfathered through an explicit allowlist that must shrink, never grow.

### 4.8 Ship a generation skill

Package what the model needs to use AnySDUI well as an Agent Skill, the way AGenUI ships `skills/a2ui-generation`: composition rules, the data-binding model (JSON Pointer), the spacing and elevation scale from the active theme (RFC-0002), the action model, and a validator script that calls `validate_tree`. Unlike AGenUI's hand-written skill, most of its content is generated from the catalogs, so it cannot drift.

*Status (2026-09-28):* LLM-03 delivers the schema part of Seq 11 (§7) without Seq 11's dependencies: the skills are generated from the vendored catalogs and use neither the catalog tool surface (Seq 7) nor the eval harness (Seq 10, delivered). `contract/skills/` holds one skill per catalog plus `a2ui-core`, generated by upstream's skill generator with the extension types inlined. The composition rules, theme scales, action model and `validate_tree` validator script are still open. The skills stay in-repo for now (open question 4).

### 4.9 Measure it

A golden-prompt eval, run in CI on a schedule rather than per commit because it costs money:

- ~30 prompts across the catalogs ("a login form", "a product card with a price and a CTA", "a settings list with switches").
- Metrics: **first-pass STRICT validity**, repair rounds to green, tokens consumed, and renderability (the tree composes without an error component).
- Reported per catalog, with the pre-change numbers as the baseline. Any claim that a catalog change "helps agents" must move this number.

## 5. Security

- **Catalog text reaches the model as instructions.** A hostile or careless catalog description is a prompt-injection vector. First-party catalogs are compiled code reviewed like code, KSP output or code-first declarations (C5), which is the control; if AnySDUI ever loads a third-party catalog, its descriptions must be treated as untrusted data, length-capped, stripped of control characters, and never merged into the system prompt.
- **`x-example` payloads are data, not licence.** Examples are validated against the catalog and never bypass STRICT validation at runtime.
- **The tool surface is read-only.** `validate_tree` must not render, dispatch actions, or fetch anything; it is a pure function over JSON and the catalog.
- **No secrets in descriptions.** The doc gate rejects anything resembling a credential, reusing the `block-secrets` patterns.

## 6. Alternatives considered

- **Hand-write catalog descriptions in JSON** — rejected: C5 requires the catalog to come from compiled component code, KSP preferred, and hand-edited generated files drift the moment a parameter is renamed. The KDoc is already the source of truth.
- **Keep the prose mapping document** (`docs/plans/ai-helper-catalog-mapping.md`, since deleted) — rejected as the mechanism: it is unversioned relative to the catalogs, invisible to external agents, and already partly stale by construction. Its content becomes `@SduiUsage` and generated descriptions.
- **Rely on the model's Compose priors** — rejected: it is why the AI helper produces `Button` when the foundation catalog has none, and priors cannot know a private design system at all.
- **One giant freestanding catalog, AGenUI-style, in every prompt** — rejected as the default: 152 KB of JSON is a large fixed cost per request. The bundle is generated and available for callers who want it; the tool surface is the recommended path.
- **Runtime reflection to build richer schemas** — rejected outright: C5 forbids it on both paths, and it cannot work on the ahead-of-time targets.

## 7. Rollout

| Seq | Work | Depends on | Gate | Status |
|---|---|---|---|---|
| 1 | Processor: harvest KDoc into component, property and enum-value descriptions | — | — | delivered |
| 2 | Catalog doc gate in CI, with a shrinking allowlist | 1 | — | delivered |
| 3 | `@SduiExample` / `@SduiUsage` annotations; examples validated in the processor test suite | 1 | public API | delivered by LLM-01, 2026-10-05; validation as amended in §4.5 |
| 4 | `catalog.bundle.json` (inlined refs) generated and vendored | 1 | — | delivered by LLM-02, 2026-10-15; layout as in §12.2 |
| 5 | `<slug>.generation-profile.json` (strict subset) generated and vendored | 4 | — | delivered by LLM-05; the writer and A2A prompts are built from it (§13.6) |
| 6 | Model-readable validation errors (path, expected, allowed, nearest match) | | — | path, expected, allowed and unknown name delivered server-side by AIH-04; the nearest match is the pipeline's `findComponent` call, AIH-05 |
| 7 | Catalog tool surface (`list_*`, `get_component`, `find_component`, `validate_tree`, `get_generation_schema`), replacing the hand-written mapper tables | 1, 6 | — | partly delivered server-side by AIH-04: `list_components` / `get_component` as `componentIndex` / `componentDetail`, plus `find_component` and `validate_tree`; `list_catalogs` only as `catalogIds`; `get_generation_schema` is served as the `generation-profile.json` endpoint of LLM-05; the mapper tables are deleted by AIH-07 |
| 8 | Playground AI helper switched from keyword heuristics to the tool surface + generation profile | 5, 7 | — | superseded by AIH-05 – AIH-07 |
| 9 | Server endpoints serving all three artifacts, with cache headers | 4, 5 | — | delivered by LLM-05: `GET /catalogs/{artifact}?id=<catalogId>` for the catalog, bundle, generation profile and generated skill |
| 10 | Golden-prompt eval harness + baseline numbers | 7 | cost approval | delivered by AIH-08 |
| 11 | AnySDUI generation skill, generated from catalogs | 7, 10 | — | partly delivered by LLM-03: the per-catalog schema skills; the composition rules, theme scales, action model and `validate_tree` validator script are open (§4.8) |
| 12 | Retire `docs/plans/ai-helper-catalog-mapping.md` (since deleted) into `@SduiUsage` and descriptions | 3, 8 | — | delivered by AIH-07, which deletes the mapping doc |

The `Status` column records the issue that delivers, plans or replaces each item, including how the online AI helper pipeline (§13) delivers or replaces it.

Items 1–2 are the highest value per unit of work and depend on nothing. RFC-0002's new vocabulary inherits this contract: every op, value ref and state ships with a description and an example, or the doc gate fails it.

## 8. Risks

| Risk | Mitigation |
|---|---|
| Catalogs grow large enough to hurt the prompts they are meant to help | The index/detail split; measure tokens in the eval and treat the index size as a budget |
| KDoc written for humans reads poorly as model guidance | `inline-ai-doc-encoder` already targets this style; the eval is the feedback loop |
| Examples rot | Examples are validated in the build (§4.5) |
| The generation profile drifts from what providers accept | Pin the subset in one generator function with a comment citing the source, and re-check on provider updates; the eval catches breakage empirically |
| The doc gate becomes a rubber stamp via the allowlist | The allowlist is append-forbidden: CI fails if it grows |
| Eval costs money and stalls CI | Scheduled, not per-commit; cost approved before the first run |

## 9. Open questions

1. Do bundle and generation artifacts ship inside the published Maven artifacts (C7), or only in the repository and from the server?
2. Does `find_component` rank with a generated keyword index, or is that a model call in itself? The former is cheap and deterministic and is what this RFC assumes. *Resolved by §13.2 D2: a single Jev call, implemented by AIH-04.*
3. Who owns the eval budget, and what first-pass validity would we consider a release gate rather than a report?
4. Should the skill be published to the marketplace (as AGenUI does with `npx skills add`), or stay in-repo?
5. Does the generation profile need a per-provider variant, or is one conservative subset enough?

## 10. Verification

- A processor test asserting that every component and property in each generated catalog has a non-empty description, and that enum values carry per-value descriptions.
- A test asserting every `x-example` validates against its own catalog in STRICT mode (LLM-01 delivered `ShippedPayloadValidationTest` over `contract/catalogs/<slug>/examples/`).
- A test asserting `catalog.bundle.json` contains no `http` `$ref` and resolves standalone.
- A test asserting `<slug>.generation-profile.json` satisfies the §4.3 subset: no `pattern`, no numeric bounds, `additionalProperties: false` on every object, no recursive `$ref` cycle.
- Determinism: the existing byte-for-byte test extended to the two new artifacts.
- The eval baseline recorded in the PR that introduces it, and re-run after items 1, 7 and 8.

## 11. Evidence

- Counts and byte sizes: computed from `contract/catalogs/*.json` at `origin/main` 94725d9 on 2026-09-16.
- Discarded docs: `AnySduiProcessor.kt` contains no `docString` reference; `DsButton.kt` and `DsButtonVariant` carry the KDoc that would populate the catalog.
- Keyword-based helper: `PlaygroundAiHelper.kt` (`prompt.contains(...)` branches); hand-written catalog knowledge: `docs/plans/ai-helper-catalog-mapping.md` (since deleted).
- Upstream description quality: `contract/a2ui/basic_catalog.json`, `Button.child`.
- AGenUI comparison: `agenui_catalog.json` at v1.5.0 (25/25 components and 290/455 properties described, 2 external references).
- Structured-output subset: Claude API documentation on structured outputs and strict tool use, retrieved 2026-09-16 (supported keywords, `additionalProperties: false` requirement, unsupported recursion/patterns/numeric bounds).

---

## 12. A2UI v1.0 compliance audit

> **Superseded in part by [RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) (A2UI v1.0 release candidate) and MIG-05.** Under the pinned RC a catalog also declares `protocolVersion` and its `$defs` is closed to `anyComponent` and `anyFunction` (§12.1), and catalogs ship the 14 upstream basic-catalog functions plus `setTheme` and `setThemeMode`, with `allowedCallers` in place of `callableFrom` (§12.4 item 2); see [architecture.md](../get-started/how-it-works.md#2-anysdui-processor).

Operator requirement, 2026-09-16: **strict A2UI v1.0 compliance.** Audited against `contract/a2ui/catalog_definition.json` and `renderer_capabilities.json`. Two proposals above needed reshaping; the rules below govern.

### 12.1 The catalog file is a closed object

`catalog_definition.json` sets `additionalProperties: false` on the catalog object. The only legal top-level keys are `$schema`, `$id`, `$defs`, `title`, `description`, `catalogId`, `instructions`, `components`, `functions`. Its `$defs` is closed too, to exactly `surfaceProperties`, `anyComponent` and `anyFunction`.

Consequences for §4.1 and §4.2:

| Proposed artefact | Compliant home |
|---|---|
| Component and property descriptions | `components.<Name>.description` and each property's `description` — component schemas are arbitrary JSON Schema, so this is native |
| `x-example`, `x-recipe`, `x-invariants`, `x-antiPatterns`, `x-enumDescriptions` | **inside a component's schema only.** JSON Schema 2020-12 permits unknown keywords, so annotations on a component validate; the same keys at catalog top level would not |
| Catalog-level guidance (composition rules, scales, what to prefer) | `instructions` — a standard key, explicitly Markdown-formatted, which is exactly what it is for |
| Shared extension types (`ModifierOps`, `ColorRef`, token enums, …) | the sibling extension file, referenced from component schemas. They **cannot** become catalog `$defs` entries — see RFC-0002 §14.2, which supersedes the recommendation in the `$id` collision issue |

So the rule for §4.1 is: **everything model-facing goes either into `instructions` or inside a component schema.** Nothing else is legal.

### 12.2 The bundle is not a bespoke artefact — it is `inlineCatalogs`

`renderer_capabilities.json` defines `inlineCatalogs`, an array whose items `$ref` `catalog_definition.json`, sent by the renderer when the agent advertises `acceptsInlineCatalogs: true`. That is precisely the "hand the agent a self-contained catalog" use case of §4.2, and it is already standard.

Therefore `catalog.bundle.json` **must itself be a valid catalog definition**: no external `$ref`, no extra top-level key, no extra `$defs` entry. Inlining is done *into component schemas* (each component may carry its own internal `$defs` and local `$ref`s), never by adding a shared top-level definitions block. The bundle then doubles as the `inlineCatalogs` payload, and our `hello`/capability exchange gains a standard meaning it does not have today.

**Layout as built (LLM-02).** `common_types.json` closes a cycle (`FunctionCall` → `catalog.json#/$defs/anyFunction` → a function's arguments → `DynamicValue` → `FunctionCall`), so definitions stay named and referenced rather than substituted. Each definition a catalog reaches is stored once, in the `$defs` of its owner component: the first component by name that reaches it, or the catalog's first component for a definition only functions reach, because the RC's `FunctionDefinition` closes its properties and a function cannot carry `$defs`. References become `#/components/<owner>/$defs/<Name>`, and `catalog.json#/$defs/anyFunction` becomes `#/$defs/anyFunction`. A copy of the closure in every component measured 475 KB compact for compose-material3, over the 256 KB RFC-0004 B.6 accepts for a request's inline catalogs; the owner layout measures about 66 KB. Its cost: a component's schema can point into another's, so a consumer that keeps only some components must keep their owners. Upstream's `a2ui-agent-sdk` 0.7.0 parses `inlineCatalogs` in the v0.9 shape and refuses a v1.0 bundle as is; with `functions` removed it merges the bundle's components into its base catalog and renders the prompt, without validating against the bundle's definitions (`tools/catalog-skills/test_catalog_bundle_smoke.py`).

### 12.3 The generation profile is not a catalog

`<slug>.generation-profile.json` is a derived, non-normative artefact for constraining model output (§4.3). To keep that unambiguous it:

- is **never** served as a catalog, never advertised in `supportedCatalogIds`, and never used for validation — `CatalogValidator` keeps using the real catalog. It is served only as its own artifact (`generation-profile.json`), never in place of a catalog (LLM-05);
- is named so it cannot be mistaken for one (`<catalog>.generation-profile.json`), and carries `"x-nonNormative": true` plus a comment describing the subset;
- is regenerated from the real catalog, so it cannot describe a component the catalog does not.

### 12.4 Two conformance improvements this work should carry

1. **Close component schemas.** Upstream `basic_catalog.json` sets `unevaluatedProperties: false` on its components; ours set nothing, so a payload with an invented property validates. Closing them is both a conformance fix and a prerequisite for the strict generation profile.
2. **Use `functions` for renderer behaviour.** We ship exactly one function, `formatString`, in every catalog. `callFunction` with `callableFrom` is the standard route for agent-invoked renderer behaviour (RFC-0002 §14.3 uses it for `setTheme`), and validation helpers for `checks` belong there too.

### 12.5 Checklist for every issue from this RFC

1. The generated catalog still validates against `catalog_definition.json` (already asserted by `CatalogTest`; extend it to the bundle).
2. No top-level key and no `$defs` entry beyond the standard ones.
3. Annotations live inside component schemas; prose guidance lives in `instructions`.
4. The bundle validates as a catalog definition and resolves with no network access.
5. The generation profile is excluded from every path that serves or validates catalogs, with a test proving it.

---

## 13. Online AI helper pipeline

**Status: Accepted — binding (operator, 2026-09-21/22); §§1–11 of this RFC remain proposed.** The operator's record is the register comment for D1–D14, rev 2 (Koog), confirmed during intake on 2026-09-21, and the D15 addendum of 2026-09-22. CONSTRAINTS.md Seams & Boundaries #5 and #6 bind to this section.

The Playground AI helper becomes online-only: a server-side pipeline where Jev (TypeSafe) makes the decisions and one writer model produces the layout. It replaces the offline-first dual engine of the first playground AI helper (ledger entry `playground-ai-helper-dual-engine`, superseded).

### 13.1 Pipeline

```
aiRequest ─▶ [Jev call 1]  off-topic? · mode new/append/edit · shortlist (1 Noul per component)
         ─▶ [Writer call]   Koog → Claude | Gemini | OpenAI | Ollama; one forced output tool (by outcome, §13.2 note)
                            emit_layout {components, dataModel, requirements[]}
                            emit_patch  {upsert[], remove[], dataModelChanges, requirements[]}
         ─▶ [STRICT]        CatalogValidator; unknown names ─▶ [Jev find_component] suggestions
         ─▶ [Jev call 2]    fidelity: 1 Noul per requirement against a code-built outline and the data model
         ─▶ repair (writer call with errors + suggestions), ≤ 2 rounds in total
         ─▶ aiResult (preview) ─▶ user Apply (baseRevision) ─▶ updateLayout
```

Any stage failure fails the request and leaves the canvas untouched (D1). With `AI_DECISION_MODEL=none` there are no Jev calls: the diagram reduces to one writer call that can refuse, then validation and repair, with no `deciding` and no `checking_fidelity` stage (§13.2). The AI messages ride the playground editor channel, never the A2UI renderer path (D10, CONSTRAINTS.md Seams #5).

### 13.2 Decision register

Transcribed from the operator's register comments (D1–D14, D15), which are the gate record for the `irreversible` rows D2–D6 and the D10 operator pick.

| # | Decision | Tag |
|---|---|---|
| D1 | AI helper is online-only and always model-connected; the keyword/template engine, `AiLlmProvider` and the hand-written concept table are deleted. Any stage failure fails the request and leaves the canvas untouched. | reversible (operator) |
| D2 | Jev (`jev-1.13.0`, TypeSafe) decides: off-topic gate, mode routing (new / append / edit), component shortlist, `find_component` (repair step), fidelity check. Raw Ktor HTTP. | **irreversible** (vendor) |
| D3 | **rev 2:** the writer is Koog 1.2.0: `ai.koog:prompt-executor-anthropic-client`, `ai.koog:prompt-executor-ollama-client`, `ai.koog:http-client-ktor` (all 1.2.0 stable) and `ai.koog:prompt-executor-google-client` **1.2.0-beta** (Koog publishes its Google client only with a `-beta` suffix; it depends on the same 1.2.0 core). Models are custom `LLModel` definitions, ids from env. Koog uses the server's own Ktor `HttpClient` via `KtorKoogHttpClient.Factory(baseClient)`. | **irreversible** (vendors, gated deps) — confirm the beta Google module |
| D4 | Server-held keys (env) are off unless configured; usable only from a paired playground room (or editor sessions when `AI_REQUIRE_PAIRED_ROOM=false`, amended per operator ruling); 10 requests/min/room; daily USD spend cap; counters in memory. (Amended by RFC-0004 B.6 / A2A-05: authenticated A2A principals also use server keys, under their own window and the global budget.) | **irreversible** (auth) |
| D5 | Bring-your-own-key: user supplies both a Jev key and a Claude or Gemini key per request; routed through the server; accepted only over wss:// or from loopback; never logged, stored, placed in session history, or echoed. Not applicable to the local model. | **irreversible** (auth) |
| D6 | Prompts and canvas JSON are sent to TypeSafe and, depending on the chosen writer, Anthropic or Google. A local writer keeps the writer step on your hardware; Jev still runs at TypeSafe. | **irreversible** (data egress) |
| D7 | v1 = generate + edit. Edits are patches: `upsert` (whole components by id, A2UI `updateComponents` semantics) + `remove` (ids). | reversible |
| D8 | Results are previewed; Apply carries `baseRevision`; the server rejects a stale apply; the client re-validates STRICT on apply. | reversible |
| D9 | Session history per editor connection: last 10 turns, memory only, cleared on disconnect or room eviction. | reversible |
| D10 | AI messages ride the editor channel (`/playground/ws`, like `updateLayout`), outside `anysdui-protocol`; CONSTRAINTS Seams #5 amended accordingly. No published module changes (C7). | operator pick |
| D11 | Budgets: ≤ 2 repair rounds; request timeout 90 s for hosted writers, separately configurable for the local writer. Jev thresholds are config values tuned by the eval. | reversible |
| D12 | Success = eval harness + recorded baseline; release gate set later from data. | reversible |
| D13 | **new:** local writer via Ollama. `AI_LOCAL_BASE_URL` and `AI_LOCAL_MODEL` (default `gemma4`) are operator-configured only — never taken from a client. No key, no spend cap; the per-room rate limit applies. (Amended by the local-writer spend-cap change: the local writer takes no key, but its turns count against the daily spend cap, because under JEV decisions the decision step spends the server Jev key.) | reversible |
| D14 | **new:** single-call writer. No model-driven tool loop: the pipeline puts the shortlisted component details in the prompt and forces one output tool (`ToolChoice.Named`). A repair is another single call. *(Amended by AIH-02: forced by outcome, see the note below.)* | reversible |
| D15 | Writer backend abstraction. The writer API lives in a new library-free module `server-ai-api` (kotlinx-serialization-json + coroutines only), with `LayoutWriterContract` and fake Anthropic / Gemini / Ollama servers as test fixtures. Each writer library lives in its own `server-ai-<backend>` module as an `implementation` dependency, so it never reaches `server`'s compile classpath. `server` binds exactly one backend in `AiWiring.kt`. Swapping = add a backend module passing the unchanged contract, then change one Gradle line and one binding line. **Only Koog is implemented now**; the LangChain4j backend is backlog, but the architecture ships complete. Guards in `.fediim/guards.json` forbid `ai.koog` / `dev.langchain4j` imports outside their backend module. | reversible (operator) |

The reversible defaults D7, D8, D9, D11, D13 and D14 are also recorded in `unassigned.md` (former ids `ai-helper-*`, issue 265).

**Amendments from AIH-02 (2026-09-22).** The rows above transcribe the operator's register and stay as written.

- **D14, forced output tool.** The writer contract defines "forced" by outcome:
  - the output tool is the only tool offered;
  - the result is that tool's call or a `LayoutWriterError`;
  - a text-only answer or a call to any other tool is `MalformedOutput`.

  A named `ToolChoice` stays the mechanism wherever the model accepts it. The contract is worded by outcome because some Claude models (Opus 5.5, Fable 5.1, Mythos 5.1) reject `tool_choice` `tool` and `any` with a 400 ([Anthropic errors doc](https://platform.claude.com/docs/en/api/errors#forced-tool-use-not-supported)), and the writer model is operator-configurable. This is a reversible default (ledger `ai-writer-output-tool-by-outcome`) that the operator may overrule.
- **Default writer models (operator, in chat):**
  - Layout JSON is written by default by a low-cost Gemini model, `gemini-3.8-flash`. Gemini comes first in the default writer order.
  - The Claude writer defaults to `claude-sonnet-5`, because the writer does not need thinking.
  - Ids stay env-configurable (D3). The ledger entry is `ai-writer-default-models`.

**Outcome of AIH-04 (2026-09-23).** This records how the catalog functions shipped. It changes no decision above. The reversible choices are in `unassigned.md` (former ids `catalog-fns-*`, issue 268).

- **Where they live.** The functions are in `server`, not in a published module (D10, C7). `CatalogFunctions` (`server/.../ai/CatalogFunctions.kt`) is built from the vendored `contract/catalogs/*-catalog.json` and provides `componentIndex`, `componentDetail`, `findComponent` and `validateTree`. They are Kotlin functions the pipeline calls. They are not model-called tools (D14).
- **Purity.** `componentIndex`, `componentDetail` and `validateTree` do no I/O. `findComponent` does one I/O operation: a single call on the injected `DecisionModel` (D2). That call asks a Choice question and a Noul question. The Choice options are the component names, each paired with its catalog description. The Noul asks whether any component fits. `noFit` is set when the fit probability is below `AI_JEV_FIND_COMPONENT_THRESHOLD`.
- **Model-readable errors (§4.6).** `A2uiError.Validation` is unchanged (D10). The runtime `CatalogValidator` still decides pass or fail. `server` then classifies each of its errors from the path and the catalog, recording four things:
  - the JSON Pointer to the error;
  - what was expected;
  - the allowed values, for enums, component names, property names and colour, typography and icon tokens;
  - the unknown name, for a misspelt component or property.

  Text echoed from the tree is sanitised and capped (§5). A tree with more than 200 components is rejected before any node is validated (C6).
- **Supplemental catalog.** `validateTree` checks a tree against the target catalog plus compose-3d. The nearest-name suggestion of §4.6 is the pipeline's `findComponent` call, not an edit-distance match.
- **Partly delivered.** `get_generation_schema` is not a tool; the generation profile is served as the `generation-profile.json` endpoint (LLM-05). `list_catalogs` exists only as `catalogIds`, without titles, descriptions or counts; the pipeline works on one known catalog per room. The hand-written mapper tables stay until AIH-07 deletes them.

**Outcome of AIH-05 (2026-09-23).** This records how the layout generation and edit pipeline shipped. It changes no decision above. The reversible choices are in `unassigned.md` (former ids `pipeline-*`, issue 269).

- **Where it lives.** The orchestration components live in `server` under `org.example.anysdui.server.ai`: `LayoutPipeline`, `LayoutPatch`, `TreeOutline`, and `AiSessionStore`. They import only `server-ai-api` writer interfaces and data types, never a concrete backend module (`server-ai-koog` or `ai.koog`) (D15).
- **Execution stages.**
  - **Stage 1 (Jev Decisions):** Batched into a single `DecisionModel.ask` call: evaluates `off_topic` (Noul), routes `mode` (Choice: new, append, edit, with confidence check against `AI_JEV_MODE_CONFIDENCE_THRESHOLD`), and shortlists components (Noul per catalog component). Off-topic requests are refused; ambiguous mode requests return `NeedsModeConfirmation`.
  - **Stage 2 (Single-Call Writer):** Executes one forced writer call using `emit_layout` (for `NEW` mode) or `emit_patch` (for `APPEND`/`EDIT` mode) (D14). The prompt includes catalog instructions, RFC 6901 pointer rules, catalog component index, shortlisted component details, session history, and base canvas with selection hint when applicable.
  - **Unified Repair Loop (Stages 3 & 4):** Bounded by `config.maxRepairRounds` (≤ 2 rounds total, D11). Stage 3 validates the full resulting tree with `validateTree` (STRICT, C6). Unknown components receive `findComponent` suggestions. On errors, a repair call runs with validation feedback; in `NEW` mode the draft tree is included in the assistant turn. Stage 4 flattens the tree into a deterministic hierarchical outline via `TreeOutline.flatten` (which includes each component's accessibility label and description; also a single-child property such as `Button.child` nested under its parent, an event's context keys with their bindings and literals, and the `min`, `max`, `step`, `steps` numbers and `options` of a component) and evaluates `requirements[]` via Jev Nouls against that outline and the data model, cut at `MAX_FIDELITY_DATA_MODEL_CHARS` (16,384 characters) and marked `…[truncated]`; unfulfilled requirements trigger a repair within the same shared budget.
- **Incremental patching & state.** `LayoutPatch.apply` executes upsert in-place, removes deleted nodes, detaches them from both array and template child slots, merges `dataModelChanges` (where `JsonNull` deletes a key), and asserts no dangling child references remain. `LayoutPatch.diff` synthesizes the net patch between base and target canvas.
- **Session management.** `AiSessionStore` tracks up to 10 safe conversation turns per connection (keyed by opaque `ConnectionId`), evicting on client disconnect and room eviction. No API keys or credentials are ever stored (D9).
- **Fail-closed & verification.** Any unrecoverable failure fails closed leaving the canvas untouched (D1). Secret redaction sanitizes all error messages against configured and request-supplied keys. Every successful result asserts STRICT catalog validation before leaving the pipeline (C6).

**Outcome of AIH-06 (2026-09-23).** This records how the editor-channel AI messages, access policy, spend caps, and optimistic concurrency shipped.

- **Wire protocol on `/playground/ws`.** Outside `anysdui-protocol` (D10). Multiplexed on the existing editor WebSocket.
  - Client-to-server: `aiRequest` (carries `requestId`, `prompt`, optional `modeOverride`, `selectionId`, `canvasRevision`, `writer`, `byok`), `aiCancel` (stops a BYOK job cooperatively; a cancelled server-key run continues to its end under the pipeline timeout so its spend is recorded, and sends no new frames), `aiClearSession` (evicts conversation history for the connection).
  - Server-to-client: `aiStatus` (emitted on connect; indicates `enabled`, `writers[]`, `defaultWriter`, `disabledReason`, `byokAllowed`, and `decisionModel`, the server's decision model, `jev`, `llm` or `none`, added so that the editor offers Jev decisions to a bring-your-own-key user only where the server runs them), `aiProgress` (per pipeline stage: `deciding`, `writing`, `validating`, `repairing`, `checking_fidelity`), `aiResult` (emits full canvas or incremental patch, `requirements[]`, `baseRevision`, `explanation`, and `usageSummary`), `aiNeedsMode` (probabilities for mode confirmation), `aiError` (structured code and message). Ordering: the `aiProgress` frames of a request arrive in the order the pipeline enters its stages (`validating`, `repairing` and `checking_fidelity` can repeat, once per repair round) and before the request's terminal frame (`aiResult`, `aiNeedsMode` or `aiError`). As shipped, the editor also ignores an `aiProgress` for a request it is not waiting on.
- **Access governor (`AiAccessPolicy`).** Enforces paired room constraint (`room.clients.isNotEmpty()` when `AI_REQUIRE_PAIRED_ROOM=true`; permits editor sessions when `false`, amended per operator ruling), per-room sliding-window rate limiting (`requestsPerMinute`), daily UTC token spend ledger against `dailyBudgetUsd` (priced per configured model, see Provider accounting below) for every non-BYOK turn, the local writer included (Amended by the paired-room change: the paired-room rule covers a local-writer turn under JEV decisions, which spends the server Jev key; a local-writer turn under LLM decisions uses no server key and stays exempt: the pipeline takes the decision step's key and model from the writer that runs the step, and gives a local decision call no key; the writer module also drops any key for the local writer, as defence in depth. D4 itself is unchanged.), and transport security for BYOK (`wss://` direct, or when the first comma-separated value of `X-Forwarded-Proto` is `https` and `AI_TRUSTED_PROXY=true` (deployment conditions in Server configuration (the table moved from the README to Server configuration) `AI_TRUSTED_PROXY` row), or loopback). BYOK for `local` writer is rejected. (Clarified 2026-10-01 by the BYOK loopback check: "loopback" means the socket peer address is a numeric loopback literal, `127.0.0.0/8`, `::1` or IPv4-mapped; a name never counts, and the peer is never reverse-resolved. D5 itself is unchanged.)
- **Optimistic concurrency (`room.revision`).** `PlaygroundRoom` tracks a monotonically increasing `revision: Long`. The room initializes at 0 and increments on each accepted `updateLayout` or `updateTheme`. `updateLayout` carrying a stale `baseRevision` is rejected before broadcast with `{ "type": "error", "code": "staleRevision" }` (D8). STU-01, the server acknowledges an accepted `updateLayout` or `updateTheme` to its sender with `revisionAck`, and an editor can resync with `syncRequest`. See Playground editor revisions, acks and resync.
- **Session safety & secret hygiene.** One active request per connection; cancelled on disconnect, `aiCancel` or a newer `aiRequest` (a cancelled server-key run finishes under `NonCancellable`, records its spend and sends no new frames, bounded by the pipeline timeout). Runs without BYOK in flight (local-writer turns included) are capped per room and server-wide (`AI_MAX_EDITOR_RUNS_PER_ROOM`, `AI_MAX_EDITOR_RUNS`): a request beyond a cap is answered `aiError` `busy` and leaves the connection's running turn as it is, and a cancelled run holds its slot until it ends. Chosen bound against one client holding every server-wide slot through several rooms: a third cap per source, `AI_MAX_EDITOR_RUNS_PER_SOURCE` (default 2, half the server-wide default), where a source is the address of the socket peer. A per-connection share was rejected (a client opens one connection per room) and so was raising the server-wide default (it only raises the number of rooms needed). Behind `AI_TRUSTED_PROXY=true`, which a deployment behind a TLS proxy sets and the `docker-compose.yml` default leaves off, the peer is the proxy for every editor, so no source is counted and the bound is off there; which forwarded value identifies an editor is an open decision. Each cap is at most 64, and a room's rate window is dropped when the room is evicted. User-supplied BYOK keys are dropped after the request finishes and never stored in session history or logs. All outgoing server frames and logged exceptions pass through `config.redactSecrets`. So does everything the pipeline hands the tracing backend (trace input, span inputs and outputs, metadata, status messages), with that request's bring-your-own keys included and value by value before serialization, so a key a user types into the prompt is not stored there.

**Outcome of AIH-07 (2026-09-23).** This records how the server-backed AI panel shipped and the legacy offline engine was retired.

- **Compose UI reactive panel (`PlaygroundAiPanel`).** The playground IDE left-rail creation tab 3 ("AI") and top-bar AI action button mount the reactive Compose UI panel driving the online pipeline over `/playground/ws`:
  - **Connection awareness:** Shows a disconnected banner ("AI helper needs a server connection") when offline or connecting; disabled when `aiServerEnabled = false`.
  - **Writer selection:** Multi-provider picker dynamically populated from `aiStatus.writers` (Claude, Gemini, Local) with default writer preselection.
  - **BYOK security:** Masked API key inputs displayed only when permitted by `aiStatus.byokAllowed` and a non-local writer is selected. Keys are held in client memory only, never written to disk/localStorage, and wiped immediately upon disconnect or reconnect (C3, D5). The communication log shows `[REDACTED]` in place of the keys of an `aiRequest`. The editor has no base URL field and `byok` carries none; the server reads no `byok.baseUrl`, so one sent by an older editor is ignored.
  - **Progress indicator:** Animated status displaying active pipeline stage names (`deciding`, `writing`, `validating`, `repairing`, `checking_fidelity`).
  - **Staging preview & patch diffs:** Renders staging preview of candidate components/dataModel without mutating canvas. For edit operations, visual diff badges summarize added, updated, and removed component IDs.
  - **Apply with optimistic concurrency:** "Apply" triggers `updateLayout` carrying `baseRevision` from the AI result. Stale revision errors (`code == "staleRevision"`) preserve candidate results and prompt the user to "Regenerate on current canvas".
  - **Session history:** Maintains last 10 conversation turns in client state with clear conversation control (`aiClearSession`).
- **Client-side STRICT re-validation (Constraint C6, D8).** Candidate layouts are strictly validated against active schemas via `CatalogValidator` / `CompositeCatalogValidator` directly before applying to canvas; schema failures block application and report actionable errors.
- **Retirement of offline prototype.** Deleted `PlaygroundAiHelper.kt`, `PlaygroundCatalogMapper.kt`, `PlaygroundAiHelperTest.kt`, `PlaygroundCatalogMapperTest.kt`, `PlaygroundRealCatalogAiConformanceTest.kt`, and `docs/plans/ai-helper-catalog-mapping.md`. Codebase contains zero remaining references to `PlaygroundAiTransformer`, `AiLlmProvider`, or `PlaygroundCatalogMapper`.

**Outcome of AIH-08 (2026-09-23).** This records how the golden-prompt evaluation harness and v1 baseline benchmarks shipped.

- **Dedicated evaluation source set & task:** An isolated `eval` source set (`server/src/eval/kotlin`, `server/src/eval/resources`) and Gradle execution task (`:server:aiEval`, type `AiEvalTask`) decouple evaluation code and datasets from the production runtime and unit test suites.
- **CI safety & non-blocking execution:** `:server:aiEval` is decoupled from the `:server:check` and `:server:test` lifecycle tasks. Running `./gradlew :server:check` never invokes hosted models.
- **Gated spend confirmation:** Running `./gradlew :server:aiEval` without explicit confirmation outputs a breakdown of estimated token spend (Jev decisions + writer tokens across Claude, Gemini, Local) and exits cleanly with code 0 without executing any network calls. Execution requires `--confirm-spend`. Specific writers can be evaluated in isolation via `--writer=<claude|gemini|local>`.
- **Dataset invariants & hermetic tests:** 38 synthetic golden prompts across all 5 catalogs (`sample-designsystem`, `compose-foundation`, `compose-material`, `compose-material3`, `compose-3d`), including 13 creation (`NEW`), 10 edits (`EDIT`), 5 appends (`APPEND`), 5 off-topic refusals, and 5 mode-routing checks. Tested hermetically under `GoldenPromptEvalTest` using `FakeDecisionModel` and `FakeLayoutWriter`.
- **Committed baseline report:** Initial V1 baseline metrics (first-pass STRICT validity, validity after repair, repair rounds, fidelity pass rate, off-topic accuracy, mode accuracy, latencies, and costs) are published in `docs/eval/ai-helper-baseline.md`.

**Outcome of AIH-11 (2026-09-23).** This records how the LLM-backed `DecisionModel` shipped alongside Jev. The reversible choices are in `unassigned.md` (former ids `ai-decision-*`, issue 280).

- **Amendments to register (operator confirmation):**
  - **D2 (irreversible, vendor):** "Jev decides" becomes "a `DecisionModel` decides; Jev is the default and the LLM model can be selected by configuration (`AI_DECISION_MODEL=llm`)".
  - **D5 (irreversible, auth):** When `AI_DECISION_MODEL=llm`, a bring-your-own-key request needs only the writer key (`byok.writerKey`) and no Jev key.
  - **D6 / §13.6 (data egress):** With `llm` plus the local writer (`AI_DECISION_WRITER=local`), no prompt leaves the operator's hardware. "Fully local operation" stops being a non-goal for that combination. (Amended by the decision-key change: a request's own writer runs its decision step, so a local-writer request decides on the local writer whatever `AI_DECISION_WRITER` is. The editor and A2A paths give a request with no writer the default writer, so under LLM decisions the decision step there runs on the request's or the default writer, never on `AI_DECISION_WRITER` as such: for fully local operation the request's writer, or the default writer, must be `local`. D6 itself is unchanged.)
- **DecisionModel API & Implementation:** `DecisionModel.ask` takes a nullable `key: ApiKey?` and returns `DecisionAnswers` carrying `provider: AiProvider`. `LlmDecisionModel` implements `DecisionModel` over `LayoutWriterFactory` using a single forced `answer_decisions` output tool with explicit properties for Noul, Choice, and Score questions. Choice probabilities sum to 1.0.
- **Provider accounting:** Decision token usage is tracked by answering provider, charging Claude, Gemini, or Local instead of always Jev in `UsageLedger`. Amended (operator decision, option b; D4 itself is unchanged): the ledger prices each part of a turn by the configured model it ran on (`AiConfig.priceFor`). `AI_PRICE_<PROVIDER>_*` is the price of that provider's writer model; `AI_PRICE_DECISION_LLM_{INPUT,OUTPUT,CACHE_WRITE,CACHE_READ}_USD_PER_MTOK` is the price of `AI_DECISION_LLM_MODEL` on the decision writer, each kind defaulting to the provider's price. When `AI_DECISION_LLM_MODEL` is the decision writer's own model, a different decision price is ignored and the server logs that once at startup; the same holds when `AI_DECISION_MODEL` is not `llm` or the decision writer is local. Nothing is logged when no kind is set, when there is no decision writer whose provider has a price, or when every kind that is set equals the provider's price under LLM decisions on a hosted writer. The price key is the model id the pipeline asked for, not the id the provider reports (the issue named the reported id): a provider reports dated aliases of a configured id, which a table of configured ids would miss. A call on a model with no configured price is not counted towards the daily budget and the server logs it once per model, with no key or prompt text (the operator's choice: no startup failure, no refusal); no request on the server's keys runs on such a model, so this is reached only by a caller of the ledger itself. A decision call that runs on a request's own writer, not on `AI_DECISION_WRITER`, runs on that writer's configured model and is priced as it.
- **Configuration & Wiring:** `AI_DECISION_MODEL=jev|llm|none`, `AI_DECISION_WRITER` (defaulting to default writer), and optional `AI_DECISION_LLM_MODEL`. Under LLM decisions the request's writer takes precedence for the decision step. `AI_DECISION_WRITER` selects the decision writer only for a pipeline request that names no writer; the editor and A2A paths always name one (`AI_DEFAULT_WRITER` when the request has none), so for them it only has to be usable at startup and names the writer `AI_DECISION_LLM_MODEL` belongs to. `AI_DECISION_LLM_MODEL` applies only when the step runs on `AI_DECISION_WRITER` and that writer is hosted; on any other writer the step uses that writer's server key (the caller's key on a BYOK request, none on local) and its configured model. On a hosted writer a request's own model id comes first, before `AI_DECISION_LLM_MODEL` or the writer's configured model. (Amended by the server-keys model change: for a bring-your-own-key request only; a request on the server's keys passes no model id, see the bullet below.) A local decision step always uses `AI_LOCAL_MODEL` (D13), so the pipeline never applies `AI_DECISION_LLM_MODEL` to it. Independent `AI_LLM_*_THRESHOLD` values default to 0.5. `createDecisionModel` in `AiWiring.kt` wires a model only for `AI_DECISION_MODEL=jev` (the Jev model); under `llm` and `none` it wires none, and the pipeline builds the decision model for each request from the writer that runs the step, so `AI_DECISION_WRITER` and `AI_DECISION_LLM_MODEL` select nothing at startup beyond what this paragraph says.
- **Jev decisions asked of an `llm` server:** a clarification; D2 and D5 are unchanged. Under D2 as amended a server with `AI_DECISION_MODEL=llm` wires no Jev decision model, and under D5 as amended a bring-your-own-key request there needs only the writer key. So a request that asks for Jev decisions (`byok.decisionModel` `jev`) is refused by the pipeline (`INVALID_REQUEST`: "Jev decisions are not available on this server") before any model call; the editor channel answers it first, as `aiError` `invalid_byok` with the same message beside its other bring-your-own-key refusals, so the pipeline's refusal is what any other caller gets, and the caller's Jev key is passed only to a Jev decision model. Before the Jev-key fix, the pipeline passed that key as the key of the decision call on the `AI_DECISION_WRITER` writer, and with `AI_DECISION_WRITER=local` the decision ran on the operator's local model; both requests are now refused.
- **A request's model on the server's keys:** a clarification; D2, D3 and D5 are unchanged. Model ids come from env (D3), so the editor channel honours a request's `model` only on a bring-your-own-key request, where it runs on the caller's key. Without `byok`, a root `model` that is not blank and is not exactly the requested writer's configured model (the local writer's `AI_LOCAL_MODEL` included) is refused with `aiError` `invalid_model_id` before the room lookup and the access check, so it uses no rate-limit slot, and the refusal does not repeat the model text. A request without `byok` passes no model id to the pipeline, so naming the writer's configured model changes neither the writer call nor the decision call. The A2A path passes no model id on either key path. Before the server-keys model change, a request on the server's keys ran the writer call, and under LLM decisions the decision call, on any well-formed model id, which the daily spend ledger prices per provider and not per model; each such id also added a cached client in the writer module. The refusal is not rate-limited, by decision: the id is not a secret, and the server-keys model change asked for this order.
- **What a pipeline request may bring:** a hardening of `LayoutPipeline.run` for any caller; D4 and D5 are unchanged. A request without `byok` that names a model is refused (`INVALID_REQUEST`) before any model call, so the rule above no longer rests on the editor channel alone. A request with `byok` is refused the same way when it names no writer, or lacks the key of a model that would run (the writer key for a hosted writer, the Jev key under Jev decisions): a bring-your-own-key request never falls back to a server key, and its writer key reaches only the writer it names. A request with `byok` that names the local writer is refused as well: the local writer takes no key, and before this the turn ran on the operator's local model with the caller's key dropped. The editor and A2A callers never sent such requests.
- **Component search in the runtime:** a clarification; D1 and D2 are unchanged. The lexical search of §4.4 lives in `anysdui-runtime` for on-device use and carries a hand-written table of ten UI archetype words (operator decision, 2026-10-12). The server's AI helper stays model-connected and has no such table (D1), and the decision model still decides the shortlist and `find_component` (D2). Using the search in the pipeline was task 4 of the issue; it is answered by the next bullet, which does not use the search.
- **D2 amendment, single-call mode:** operator decision of 2026-10-17: "Decision model can be completely skipped if one model call is fast and reliable". `AI_DECISION_MODEL=none` runs no decision model. The five roles of D2 map as follows:
  - off-topic gate: the writer's optional `refusal` field on its first call (a non-blank value ends the turn as a refusal; a repair call has no such field);
  - mode routing: the request's override, else `NEW` for a null or empty canvas, else `EDIT`; `APPEND` comes only from an override, and an A2A turn on a canvas is always a patch (a structural rule like the one A2A already applies, not the keyword routing rejected in §13.4, which matched concepts to component names, not a mode to a request's shape);
  - shortlist: the generation profile, whole (it fits the 24 000-token gate of the helper v2 report);
  - `find_component`: none; the validation errors of a repair name the allowed components (§4.6);
  - fidelity: none; the writer's `requirements` are returned unchecked.

  Effects: D5, a bring-your-own-key request needs only the writer key, as `llm` did, and a request that asks for Jev decisions, or for `none` on a server not configured `none`, is refused before any model call (operator confirmation, 2026-10-17); D6, nothing goes to TypeSafe. D1 is unchanged: any stage failure fails the request, with the same two repair rounds. The default stays `jev`; the operator sets `none` where the criteria of the helper v2 report hold.

### 13.3 Writer backend abstraction (D15)

**Module layout.** New modules do not publish (C7).

| Module | Role | Dependencies |
|---|---|---|
| `server-ai-api` | The writer API: `LayoutWriter`, `LayoutWriterFactory`, `WriterRequest`, `WriterResult`, `LayoutWriterError`, `WriterCapabilities`, `WriterSettings`, `ApiKey`. Test fixtures: `LayoutWriterContract`, `FakeLayoutWriter`, `FakeProviderServers` (Anthropic, Gemini, OpenAI, Ollama wire formats), `ProviderScript` (the scripted replies both fakes serve). `TextEmbedder` (one text to one vector). | kotlinx-serialization-json and kotlinx-coroutines only — no LLM library, no Ktor |
| `server-ai-koog` | The Koog backend. Public surface: `KoogBackend.factory(settings: WriterSettings, httpClient: HttpClient): LayoutWriterFactory` and `KoogBackend.embedder(baseUrl, model, httpClient): TextEmbedder` (Ollama) plus `server-ai-api` types. | `api(server-ai-api)` and `api(ktor-client-core)` (the factory takes an `HttpClient`); the Koog 1.2.0 artifacts (Anthropic, Google, Ollama, OpenAI) as `implementation` |
| `server-ai-langchain4j` | The LangChain4j backend — backlog, AIH-09 (amended by BENCH-07: the module exists as a benchmark-only backend that `server` never binds; operator approval of the LangChain4j artifacts:). | `api(server-ai-api)`; LangChain4j as `implementation` |
| `server` | Pipeline, Jev client, config. Binds exactly one backend in `AiWiring.kt`; nothing else references backend types. | `implementation` of `server-ai-api` and of exactly one `server-ai-<backend>` |

The boundary is `CONSTRAINTS.md` Seams & Boundaries, enforced by `forbiddenImports` guards in `.fediim/guards.json` that land with the modules.

**Writer contract.** Every backend passes the unchanged `LayoutWriterContract` from the `server-ai-api` test fixtures.

| Aspect | Rule |
|---|---|
| Input | `WriterRequest(writer: WriterId, modelId, system, turns, outputTool: OutputTool, key: ApiKey?, timeout)`. `WriterId` is `claude`, `gemini`, `openai` or `local`; `OutputTool` is a name, a description and a JSON Schema object. |
| Behaviour | One call per request, no tool loop (D14). A repair is another single call. Only the output tool is offered, and the result is that tool's call or an error: text only, or another tool, is `MalformedOutput`. Forcing is by outcome. Where the model accepts it, a backend sends a named tool choice; where the model rejects it (Claude Opus 5.5), it sends `auto` with the single tool, or uses the structured-output fallback in §13.4. |
| Output | `WriterResult(arguments: JsonObject, usage, stopReason, provider, modelIdUsed, backend)`. `arguments` always matches the output tool's schema shape; a backend that has to wrap the output (for example as one `layoutJson` string) unwraps it internally. |
| Errors | Sealed `LayoutWriterError`: `Auth`, `RateLimited(retryAfter)`, `Refused`, `Timeout`, `MalformedOutput`, `Unavailable`, `Unsupported(writer)`. No library exception escapes; messages carry no key material. `MalformedOutput` carries an optional bounded raw output, tool name and usage, for tracing only. |
| Model rules | Model ids come from `WriterSettings`, which the server builds from env (D3). The defaults are `gemini-3.8-flash` (the default writer), `claude-sonnet-5`, `gpt-4o-mini` (OpenAI) and `gemma4` (local). The writer needs no thinking; whether the backend disables it is settled. (2026-11-10: `AI_WRITER_EFFORT` and `AI_DECISION_EFFORT` may now set an effort on the server's own models; unset, nothing is sent.) Claude is sent no `temperature` / `top_p` / `top_k` and uses prompt caching. The local base URL and model are operator-configured only, never taken from a client (D13). Model ids are operator values, validated as safe ids because they can become URL path segments, and a local request must use the endpoint's model. (Amended by the server-keys model change: or the model id of a bring-your-own-key request, which runs on the caller's key and passes the same validation; a request on the server's key never chooses it, §13.2.) |
| Cancellation | Cancelling the calling coroutine aborts the HTTP call. |
| Capabilities | `WriterCapabilities(promptCaching, refusalFallback, structuredOutputFallback)` is informational only; the pipeline does not branch on it for correctness. |
| Keys | Server keys come from env (D4); a bring-your-own key is used for one request and dropped after the call (D5). `ApiKey.toString()` is redacted; keys are never logged, stored or echoed. The local writer takes no key. |

**Outcome of the AIH-03 verifications (2026-09-22).** These record verification results and change no decision above. The reversible choices are in `unassigned.md` (former ids `koog-*`, issue 267).

- **Versions.** With `server-ai-koog` bound, `server`'s runtime classpath resolves Kotlin 2.4.0, kotlinx-serialization 1.11.0, kotlinx-coroutines 1.11.0 and Ktor 3.5.2, and the writer contract passes on them.
- **HTTP client.** Koog runs on the server's `HttpClient` engine through a derived client (`httpClient.config { … }`) that adds a response observer, rather than on the client itself.
- **Refusal fallback.** Not used. The request side is expressible (`fallbacks` through `LLMParams.additionalProperties`, a beta header on the injected client), but Koog 1.2.0 cannot decode the `fallback` content block that fallback-served and fully refused responses carry. Its `AnthropicContent` is a closed sealed type, so such a response would surface as `MalformedOutput`. Per the AIH-03 spec, the Claude writer ships without it and reports `refusalFallback = false`; a refusal maps to `Refused`.
- **Forcing.** Claude and Gemini receive a named tool choice. Ollama's API has no tool-choice field, so the local writer is forced by outcome (one tool offered). No provider uses the structured-output fallback. Claude models that reject forcing (Opus 5.5, Fable 5.1, Mythos 5.1) get `auto` with the single tool.
- **Output tool shape.** Koog can express free-form objects for Claude and Ollama. Koog 1.2.0 sends Gemini only the legacy `parameters` field, which rejects objects with empty `properties`, so a Gemini output tool with free-form parts travels as one `layoutJson` string and is unwrapped in the backend.
- **Thinking.** The backend sends no thinking parameter to any provider; each model keeps its default. (2026-11-10: it sends one when `AI_WRITER_EFFORT` or `AI_DECISION_EFFORT` is set, as it does for a bring-your-own-key effort.) Thinking tokens are billed through `Usage.outputTokens`, and AIH-08 measures the cost.
- **What Koog does not surface.** Koog 1.2.0 drops `retry-after`, the provider's model id, Gemini's cached and thought token counts and `promptFeedback`. The backend reads them from the raw response below Koog. See `server-ai-koog/README.md`.

**Outcome of AIH-10 (2026-09-23).** This records how OpenAI was added as a 4th hosted writer on the Koog backend. It changes no decision above. The reversible choices are in `unassigned.md` (former ids `openai-*`, issue 279).

- **Dependency.** Added `ai.koog:prompt-executor-openai-client:1.2.0` to `server-ai-koog`.
- **API & Wire.** Added `WriterId.OPENAI("openai")` to `server-ai-api`. Extended `FakeProviderServers` to simulate OpenAI Chat Completions endpoint (`/v1/chat/completions`).
- **Koog Integration.** Added `OpenAILLMClient` with `OPENAI_CAPABILITIES` (including `LLMCapability.OpenAIEndpoint.Completions`). In `KoogLayoutWriter`, `OpenAIChatParams` enforces named tool choice (`LLMParams.ToolChoice.Named(toolName)`).
- **Outcomes & Usage.** `ProviderWire` detects `finish_reason` in `{"content_filter", "refusal"}` and message `refusal` fields, mapping them to `LayoutWriterError.Refused`. Input tokens exclude cached prompt tokens by subtracting `prompt_tokens_details.cached_tokens`.
- **Server Config & BYOK.** Server reads `OPENAI_API_KEY`, `AI_OPENAI_MODEL` (default `gpt-4o-mini`), and `OPENAI_BASE_URL`. Token prices cited from openai.com on 2026-09-23. Secret redaction strips `sk-` and `sk-proj-` patterns.

**Swap procedure.** Prerequisite: a `server-ai-<backend>` module whose writer passes the unchanged `LayoutWriterContract`. The swap itself is two lines:

1. The `server` dependency line in `server/build.gradle.kts` points at that module.
2. The binding line in `AiWiring.kt` calls that module's factory.

**Backlog.** The LangChain4j backend is AIH-09; only Koog is implemented now. (Amended by BENCH-07: a LangChain4j backend now exists in `server-ai-langchain4j` for the AI benchmark only; production still binds Koog in `AiWiring.kt`, and the production decision stays open.)

### 13.4 Alternatives considered

Writer library (D3):
- **Official vendor SDKs** (`anthropic-java`, `google-genai`) — the rev 1 plan. Rejected: two adapters with two tool formats, two HTTP stacks, and no path to local models.
- **LangChain4j 1.20.0** — stable modules for Anthropic, Gemini and Ollama, and wider Claude-specific settings. Rejected by the operator in favour of Koog: Koog is Kotlin-first with suspend APIs that match the server code, and it runs on the server's existing Ktor client, so there is one HTTP stack instead of a second one plus Jackson. (Amended by BENCH-07: the rejection stands for production; the operator approved LangChain4j 1.22.0 for a benchmark-only backend.)
- **OpenAI-compatible endpoints / hosted gateways** (OpenRouter, LiteLLM) — rejected: Anthropic's compatibility layer drops thinking, caching and the refusal fallback; a gateway adds a data processor beyond D6 or a separate Python service to operate.

Writer shape (D14):
- **Model-driven tool loop** (rev 1: writer calls `get_component` / `find_component`) — rejected: needs a multi-turn loop per provider and gains little, because the Jev shortlist already supplies the relevant components up front, and repair covers a component the shortlist missed.
- **Structured output (JSON schema response format)** instead of a forced output tool — rejected as the default: a component tree is free-form JSON that strict schema subsets cannot express, and support differs per provider. Kept as the fallback if forced tool choice fails on a provider.

Writer backend seam (D15):
- **A package-level seam inside `server`** — rejected: guards are path-prefix scoped and can't exempt one package; Koog would be on the server compile classpath.
- **Both backends on the classpath with runtime selection** — rejected: two gated dependency sets in production.
- **`ServiceLoader` discovery** — rejected: hidden binding; against C5's no-dynamic-loading spirit.
- **Koog's `PromptExecutor` as the seam** — rejected: a library type.
- **A same-FQCN entry object selected by a Gradle property** — rejected: too implicit.

Decision model implementation (AIH-11):
- **Deterministic keyword/regex routing** instead of LLM decisions — rejected: cannot semantically match user concepts to catalog component names/descriptions (e.g. "a screen with a button" -> `DsButton`).
- **Multi-turn tool-calling loop for decisions** — rejected per D14: batching all decisions into a single forced `answer_decisions` output tool call avoids latency and token overhead.
- **Direct JSON generation via free-form text prompt** — rejected: model schema enforcement via forced output tool guarantees type structure and confidence metrics.

### 13.5 Risks

| Risk | Mitigation |
|---|---|
| Koog 1.2.0 is compiled against Kotlin 2.3.10, kotlinx-serialization 1.10.0 and Ktor 3.3.3; the project runs 2.4.0, 1.11.0 and 3.5.2 | AIH-03 asserts the resolved versions and runs the adapter contract tests on the project's versions before anything else builds on it |
| Google client is beta-labelled | Pinned version; contract test; Gemini can be switched off by config without code changes |
| `ToolParameterType` may not express free-form objects (component trees) | AIH-03 verifies first; fallback is an output tool with one `layoutJson: String` parameter parsed in code |
| Koog does not expose every Claude setting (refusal fallback beta, effort) | Use `LLMParams.additionalProperties` and a beta header on the injected Ktor client; if not expressible, record it in the PR and ship without |
| Local model quality and speed | Measured per writer in AIH-08 before anyone relies on it; separate timeout |

### 13.6 Non-goals (v1)

- Offline mode.
- Fully local operation (Jev is hosted; note: fully local operation is supported when `AI_DECISION_MODEL=llm` or `none` with the local writer).
- History surviving restart.
- Image input.
- Non-English quality guarantee.
- User accounts.
- MCP server (the catalog endpoints serve the generated skills:, item 9 in §7).
- Using the generation profile for validation. The writer and A2A prompts are built from it and validation stays on the catalog (operator decision of 2026-10-17).
- Koog agents/strategies (only the prompt executor clients are used).
- An Ollama service in `docker-compose.yml`.
- Live eval in PR CI.

### 13.7 Tracking issues

| Id | Issue |
|---|---|
| AIH-01 | Record AI helper decisions; amend Seams |
| AIH-02 | Server AI foundation: writer API module, config, Jev client |
| AIH-03 | Koog writer backend module for Claude, Gemini, local models |
| AIH-04 | Catalog functions, Jev find_component, model-readable errors |
| AIH-05 | Layout generation and edit pipeline |
| AIH-06 | Editor-channel AI messages, access policy and spend caps |
| AIH-07 | Server-backed AI panel; delete the offline engine |
| AIH-08 | Golden-prompt eval harness and baseline (report at `docs/eval/ai-helper-baseline.md`) |
| AIH-09 | LangChain4j writer backend (backlog) (amended by BENCH-07: benchmark-only backend delivered, production stays Koog stays open) |
| AIH-10 | OpenAI writer on the Koog backend |
| AIH-11 | LLM-backed DecisionModel alongside Jev |
