# AnySDUI PoC Deviations from A2UI v1.0 Specification

This document lists design decisions and differences between this implementation and the full A2UI v1.0 message specification.

> **Authoritative v1.0 gap list:** [`contract/a2ui-conformance/known-failures.json`](a2ui-conformance/known-failures.json)
> maps every upstream conformance case AnySDUI fails today to the issue that fixes it (#326). The
> sections below record older, deliberate PoC decisions against the July 2026 draft.

## 1. Intentionally Skipped Messages
Resolved: agent-to-renderer function calls, skipped in the initial PoC phase, were
implemented in #61 and are
`callRendererFunction` and `rendererFunctionResponse` since MIG-03
(#332), which also added
`callAgentFunction` and `agentFunctionResponse`.

## 2. Reserved keys `@path` and `@call` (#1205)

Since the re-pin to upstream `ba4c47ba` (#1205),
a binding is `{"@path": "/x"}` and a function call is `{"@call": "name", "args": {...}}`, as in
`common_types.json` and `reserved_keys.yaml`. A bare `{"path": "/x"}` or `{"call": "x"}` is
literal data, never a binding or a call; a STRICT host rejects an object with any other
single-`@` key (`^@([^@]|$)`), a `@path` object with other keys, `@path` with `@call` together, and a `@call` object with a key beyond `args` and `catalogId`.
`{"@@path": ...}` unescapes to the literal key `@path`, at the top level of a literal object only.
The `path` of a `ChildList` template, of `updateDataModel` and of an `error` is unchanged.
Migration notes for agents are in [protocol/messages.md](../docs/reference/protocol/messages.md#migration-notes-1205).

### Cases the harness skips (rule 7)

[`docs/reference/a2ui-conformance.md`](../docs/reference/a2ui-conformance.md#skipped-cases) lists the skip rules. Rule 7
skips what AnySDUI has no counterpart for, with the reason printed in the report:

| Case | Reason |
|---|---|
| `common_types.yaml#test_v10_common_types_schema_matches_specification`, `agent_to_renderer.yaml#test_v10_agent_to_renderer_schema_matches_specification` | AnySDUI has no generator of schemas from its models; the serializer is hand-written. The envelope suites check it against the vendored schemas instead. |
| `catalog.yaml#test_v10_basic_catalog_to_json` | AnySDUI's basic catalog is the bundled typed catalog or the KSP-generated one, neither an unbundled `toJson` of the published document. |
| `catalog.yaml#test_v10_basic_catalog_round_trip`, `catalog.yaml#test_v10_custom_catalog_round_trip_function_metadata`, `catalog.yaml#test_v10_custom_catalog_round_trip_leaf_defs`, `catalog.yaml#test_v10_mcp_catalog_round_trip`, `catalog.yaml#test_v10_component_metadata_catalog_round_trip` | `RcCatalog` has `fromJson` and `toSchema` only, no `toJson`. |
| `message_processor_scaling.yaml#test_scaling_process_single_component_messages_v10`, `…_relaxed_v10`, `…_composition_v10` | No timing runner; upstream lets a harness without one skip (`measure_growth`). |
| `common_types.yaml#test_v10_surface_component_is_surface`, `common_types.yaml#test_v10_surface_rejects_explicit_null` | AnySDUI holds no `Surface` object; the container is implicit and never on the wire. |

### Cases that fail by design

`actions.yaml#test_action_event_with_data_binding` and `actions.yaml#test_action_event_with_relative_scope`
write a bare `{"path"}` value where a binding is expected, and have no `protocolVersion`. At the
same pin `reserved_keys.yaml`, `common_types.json` DataBinding and `actions.yaml` make a bare
`{"path"}` literal at 1.0, and require `@path` for a binding. The contradiction stands only under
AnySDUI's reading that a case with no version is a 1.0 case (applicability rule 2,
`CaseApplicability.kt`): upstream's harness defaults such a case to v0.9, where a bare `path`
binds. AnySDUI follows the 1.0 rules and keeps the cases in `known-failures.json` (issue 1205);
changing rule 2 would change the applicable count the whole programme reports against, so it is
out of scope (plan #1580 L10).

`accessibility.yaml#test_accessibility_dynamic_label_and_hidden_binding` binds with `@path` and
passes: only its `accessibilityTree` assertion states a binding as `{path}`, which is upstream's
assertion vocabulary, not a value the runtime reads. The adapter takes that as the expectation
that the component's own attribute is `{"@path": p}`.

## 3. callRendererFunction on a surface that does not share its data model (#1206)

Upstream evaluates a surface-scoped call against the surface's data model. AnySDUI refuses a call
whose arguments read a path of a surface created with `sendDataModel: false` (the default) and
answers `INVALID_FUNCTION_CALL`: a handler's answer or failure text can repeat an argument, so the
read would send data the host chose not to share back to the agent. A call that reads no path, such
as the literal-only "Valid with surfaceId" case of upstream's `call_function_message.json`, runs.

## 5. MCP catalog (#1209)

`anysdui-compose-mcp` follows [`mcp_app_specification.md`](a2ui/mcp_app_specification.md) at `ba4c47ba`
with these deviations.

**Per-platform limits.** Android, iOS, js and wasm draw a web view. Desktop (JVM) draws a labelled
placeholder: no web view ships without a new dependency (operator decision, #1209). The web view
of each platform enforces the same CSP and the same `sandbox="allow-scripts"` on the inner frame;
Android also refuses requests to hosts outside the `csp` domains, denies every permission request and
blocks navigation, and iOS uses a non-persistent data store, cancels navigation after the first
load and denies media capture. Android's request interception does not see WebSockets, which the
`connect-src` of the CSP covers.

**§5.2, the parent-origin check.** The spec has the proxy match the parent's origin with
`document.referrer`. Here the host pins the sender instead: on the web `event.source` must be the
proxy's window, on Android the bridge is a message port posted to one fixed origin, and on iOS the
script message handler accepts only the main frame. The proxy accepts the inner frame's messages
only when `event.source` is the inner window. Strings are the only data that reach the host: a
string from the app is passed on, an object is stringified, and anything else is dropped.

**§3.3.C.** `ui/notifications/host-context-changed` is never sent: the host has no theme or
dimension to report that the app could use. `ui/initialize` answers with the inline display mode.

**`tools/call` (L7).** The call is answered at once with an empty `CallToolResult`; the agent's
result comes back through the bound `toolResult` path. No MCP `callTool` executor is configured.

**`ui/requests/function-call` (L8).** A function runs only when it is in `allowedFunctions` with an
empty schema `{}` and is one of the pure functions the renderer implements (`formatNumber`,
`formatCurrency`, `formatDate`, `pluralize`, `required`, `regex`, `length`, `numeric`, `email`,
`and`, `or`, `not`). A non-empty schema is refused instead of validated, so no schema parser reads
the app's input; `openUrl` and `@index` never run.

**`ui/open-link` (L9) and permissions (L10).** `ui/open-link` is refused, because there is no user
activation. Native web views deny permission requests; on the web the `allow` attribute follows
`permissions`, and a `permissions` value that is an object counts as granted.

**Sandbox tokens (L11).** The inner frame has `allow-scripts` only, not the spec's example
`allow-forms allow-popups allow-modals`, which §5.3 itself advises against.

**`toolResult` (L16).** A bound value is sent as a `CallToolResult`
`{content: [{type: "text", text}], structuredContent}`, with `structuredContent` for an object only.

**Bounds (L12).** The spec's payload rules apply to `tools/call`, `data-model-change` and
`function-call`; here every message from the app is bounded (65,536 characters and bytes, depth 10,
50 messages a second) and so are the properties of the component. A property over its bound refuses
the component instead of truncating it.

**Echo suppression.** It covers only writes without a `subpath`. A write with a `subpath` may be
pushed back to the app as a `data-model-update`.

**Reload.** Any change to the `McpApp` properties rebuilds the policy and the sandbox and reloads the
app through the same proxy; §3.3.D reloads only when the HTML changes.

**`sandbox-resource-ready`.** Its params carry `html`, `sandbox`, `allow`, `title` and `frameSrc`,
where the spec has `html`, `sandbox` and `permissions: [string]`. `allow` is the finished
Permissions Policy string. A native web view ignores it and denies every feature.

**Proxy frame.** On the web the proxy iframe has `sandbox="allow-scripts"` (an opaque origin), so
nothing in it can reach the host page; the handshake works under the browser tests, and no test
grants a feature through `allow`. The proxy sets `frame-src 'none'` (its origin check admits no
`frameDomains` entry, so it fails closed) and drops the inner frame when it loads a second page. The frame is a DOM overlay above
the Compose canvas and covers any host UI under its rectangle.

**Residuals.**
- The app can navigate itself away. CSP does not govern navigation. The click guard, the proxy's
  `frame-src`, the drop on a second load and the native blocks narrow it, but a page that navigates
  to a `frameDomains` origin, or navigates while it is still loading (that replaces the first load),
  can put the data bound to it into that one request.
- The app's own CPU loop is not bounded.
- WebRTC and `dns-prefetch` are not covered by CSP; upstream has the same gap. The inner document
  deletes `RTCPeerConnection` and `webkitRTCPeerConnection` before the app runs, which is best effort
  (a frame the app creates is its own page).

## 6. Check conditions: the five built-in functions and the arguments (#743)

Upstream types a check `condition` as a `FunctionCall`, which must be one of the catalog's
functions, with arguments that fit its declaration (`common_types.json`). A STRICT host validates
the condition's name against the catalog it resolves to, but accepts the five functions
`ChecksEvaluator` runs whatever the catalog (`required`, `regex`, `length`, `numeric`, `email`)
without a declaration, and does not check the condition's arguments against the declaration: the
evaluator fills `value` from the node, so `required` without `value` is valid here. The arguments
are checked as untyped function arguments, as before. A function that returns `void` is refused.
See [protocol/data-binding.md](../docs/reference/protocol/data-binding.md#function-calls-in-dynamic-values) for the full rule.

## 7. `anysdui_types.<slug>.json` is an allowed external `$ref` (#1433)

Upstream accepts an external `$ref` in a v1.0 catalog only when its document is `common_types.json`
(relative or absolute) or the bare `catalog.json`; any other is a catalog error ("Unsupported
external $ref"), and there is no `$ref` across catalogs. AnySDUI follows that and also accepts a
document named `anysdui_types.<slug>.json`, the per-catalog extension profile (CONSTRAINTS C2, C5);
the pointer after `#` is not checked, as upstream does not check it for `common_types.json`.
`RcCatalog.fromJson` (v1.0 and later) and `CatalogValidator.fromJsonObject` (every version) refuse
the rest.

## 8. Stable A2UI 1.0 pin (#1567)

The pin moved from the release candidate to the stable v1.0 specification, whose version string is the bare
`"1.0"`. The deviations below stand until the issues named here close.

- **`"v1.0"` is refused.** Every envelope and `a2uiRendererCapabilities` key reads `"1.0"`; `"v1.0"` fails to
  decode with `Unsupported protocol version 'v1.0'. Only '1.0' is supported.` The extension URI
  `https://a2ui.org/a2a-extension/a2ui/v1.0` is unchanged (plan #1567 L2).
- **Agent card params are flat.** The card's A2UI extension `params` are the `"1.0"` object itself
  (`{"supportedCatalogIds": [...], "acceptsInlineCatalogs": true}`), as the A2UI extension spec says it
  corresponds to; the card reader still accepts the `{"1.0": {...}}` form that cards written before #1584 carry
  (plan #1584 L7).
- **MCP data functions (#1585).** `split`, `regexCapture` and `updateDataModel` run in the renderer once the host
  calls `registerMcpDataFunctions()` on its `FunctionRegistry` (the A2A sample and the app do); `split` and
  `regexCapture` are expression functions (binding, action, outbound argument), `updateDataModel` runs only from a
  user-activated action and writes through the action's scope. `transformData` stays declared, equal to upstream,
  and routes to the agent as `callMcpTool` does: implementing it needs a JMESPath dependency (a human gate).
  Deviations, each a proposed default: an array `value` yields one result per element (L1); `regexCapture` returns
  groups 1..k, `[]` for a pattern with no group, `""` for a group that did not match and `null` for no match (L2);
  `split("", "")` is `[]` and `split("", ",")` is `[""]` (L3); a capture inside a lookahead is reported as `""` and
  a repeated group keeps its last iteration (L5). Bounds: a `split` returns at most 100,000 parts over all elements,
  `regexCapture` reads at most 4,096 code points per value and spends the surface's regex step budget, one call
  writes at most 256 `updateDataModel` entries, and one gesture runs at most 16 registry functions. A refused
  call is an `EXPRESSION` failure (`split`, `regexCapture`) or the fixed `EXECUTION_ERROR` text of any handler
  failure (`updateDataModel`).

## 9. Renderer error codes (#1574)

- **Spec codes on the wire.** The renderer keeps its fine in-process codes (`SURFACE_NOT_FOUND`,
  `DUPLICATE_COMPONENT_ID`, `CIRCULAR_REFERENCE`, `CATALOG_ERROR`, ...) and `A2uiMessageSerializer` writes the
  stable spec's code for each (`INTEGRITY_ERROR`, `RECURSION_LIMIT_EXCEEDED`, `CATALOG_NOT_FOUND`, `DATA_ERROR`).
  A catalog or data-write refusal goes out without a `path`, as `renderer_to_agent.json` requires. This changes
  the wire for every agent (operator decision, 2026-11-07, L2).
- **One cycle case stays listed.** `error_responses.yaml#test_error_response_update_components_circular_reference`
  expects `RecursionError` and `message_processor_v1_0.yaml#test_batch_atomic_rollback_on_candidate_topology_cycle`
  expects `IntegrityError` for the same code, phase and check. The guide (`:98`) and the blueprint's method
  contract (`:1361`, a back edge is a `RecursionError`) side with the first; the blueprint's matrix row (`:988`)
  with the second. AnySDUI answers `RECURSION_LIMIT_EXCEEDED` and lists the second case (L3).
- **An unheld callRendererFunction catalog** is answered in `rendererFunctionResponse.error`
  (`INVALID_FUNCTION_CALL`, "Catalog not found: ..."), as the stable spec says (operator decision, 2026-11-07,
  L7c). RFC-0004 A.4 is amended. A handler that throws is answered `EXECUTION_ERROR`.
- **`requires_user_activation` stays listed (#520).** The case (`rpc_functions.yaml:87-90`) has the agent call a
  function with `requiresUserActivation`, which `catalog_definition.json:160-169` and the spec (`:327-328`) reject
  (L7b).
- **A summary error per faulty component.** A component with two or more validation errors also gets one
  `VALIDATION_FAILED` at `/components/<i>` ("Component 'id' (Type) has n validation errors") on the renderer
  channel; the validator's own output is unchanged (L13).
- **A DynamicString literal must be a string.** Every validating host reports a number, a boolean or null as
  `type_mismatch` at the property; LENIENT, an explicit opt-in, replaces the component with its placeholder and STRICT
  refuses the message. A call into another catalog is judged by that catalog (`catalog.yaml#test_v10_published_basic_catalog_validates_nested_calls`,
  L17, L20).
- **Only STRICT refuses a rootless `updateComponents`;** a LENIENT host, an explicit opt-in, holds it until `root`
  arrives (L18).

## 10. A2UI regex dialect (#1575)

AnySDUI implements the stable spec's `regex` dialect and safety check (`a2ui_protocol.md` "The `regex` function")
in common Kotlin, without the platform regex engine. It keeps these differences:

- **A bare-boolean `regex` result is not produced.** `regex` returns the `ValidationResult` `{"valid": <bool>}`
  (`a2ui_protocol.md` :1130; `basic_catalog.json` `returnType: "validationResult"`). The two unversioned cases
  `functions.yaml#test_evaluate_function_regex_match` and `…_mismatch` expect a bare `true` or `false`, which
  contradicts the 17 `regex_v10_*` cases that expect `{"valid": …}`. The harness reports them as SKIP (rule 8 of
  `CaseApplicability`, matched by properties, never by name): "pre-1.0 semantics". It does not coerce a result
  (operator decision, 2026-11-07, "Follow the a2ui spec as source of truth").
- **`PATTERN_TOO_COMPLEX` is not a spec token.** A valid pattern whose compiled program would exceed 8,192
  instructions (the forward program plus one reverse program per distinct lookahead; a repeat of a single code-point
  set counts as one instruction plus its bitset words) is refused with this token. The spec gives no maximum count,
  so these are spec-valid yet refused: `(?:a|bc){4096}` and `(?:a?){8000}b`. Counted repeats are otherwise exact for
  a value of at most 4,096 code points: `a{99999999999}` and `(?:ab){99999999999}` are accepted and never match.
  Operator decision, 2026-11-07 (weight cap 8,192, step backstop 2^26).
- **An unparseable pattern is `UNSUPPORTED_SYNTAX`**, not a separate token (spec :1349: a pattern that does not
  parse in the dialect fails with `EXPRESSION_ERROR`).
- **`email` keeps its platform pattern**, at a fixed limit of 1,024 characters.
- **A per-host regex step budget (not in the spec).** Every `regex` check and call on a surface takes the
  steps its run needs (and the cost of building the program and setting the run up) from a token bucket that only
  time refills: 2^23 steps per second, up to a burst of 2^26 (`MAX_STEPS`), so any pattern under the weight cap
  can run once on a full bucket. A full burst costs about 1.7 s on Kotlin/JS, the slowest target, the accepted
  ceiling; the sustained rate is about a fifth of a CPU-second per second there. A run is started only when its
  upper bound fits in the bucket (and, until the program is built, the build's node visits, which are not
  bounded by the weight); a pattern that is not cached pays 32 steps a UTF-16 unit for its analysis first, so a
  rotation of more than 64 patterns cannot re-analyse and rebuild for free; and one that cannot be paid for fails closed: a check fails and a `regex` call raises `EXPRESSION_ERROR`, so `not(regex(…))` fails too, with
  one diagnostic a second at most. A value over 4,096 code points stays `{"valid": false}` with no error, as the
  spec says, so `not(regex(…))` passes on it. The bucket belongs to the `SurfaceHost` and is shared by all its surfaces, so deleting and creating
  a surface refills nothing and many surfaces spend one bucket; a surface shown without a host has a bucket of its own. Operator decisions, 2026-11-07: "Per-surface budget", and "Burst = MAX_STEPS (2^26)"; the bucket
  form came from the security review. The spec bounds one match only. Leaf `pattern` tests at host ingress
  (§18, #1577) also draw on the bucket, at most 2^25 steps per message.
- **A worst-case match takes about 1 s on Kotlin/JS.** A pattern at the weight cap (8,192 instructions) on a
  4,096 code point value takes about 0.45 s on the JVM, 0.7 s on Kotlin/Wasm and 0.8 to 1 s on Kotlin/JS (Chrome)
  on a loaded host, on the UI thread, once the surface bucket allows it (a full burst, then one run every 4 s).
  The timing test bounds these cases at 2 s on the JVM, JS and Wasm, and 1 s on native. Operator decision, 2026-11-07
  ("Keep cap, JS bound 2 s", over lowering the cap to 4,096 or keeping the 1 s bound). The JVM bound followed
  on 2026-12-02 (#1946): on an Intel i9 the JVM takes 0.85 to 0.95 s at load 13 to 18 and up to 1.7 s at load 40.

## 11. DynamicBoolean, formatDate, agentOnly (#1576)

- **A number's theme-state `value` is never CHECKED.** Every component's `value` feeds the CHECKED state, and a
  Slider's or TextField's `value` is not a DynamicBoolean, so a JSON number there reads false and anything else
  goes through the rule-3 table (L2).
- **An `ISO` year outside 0000-9999 is an empty string**, and so is an offset outside ±23:59 (L4).
- **The action path was #1582's.** An action `functionCall` to an `agentOnly` function is not refused with
  `EXPRESSION_ERROR` here (`agent_function_routing.yaml:1081-1087`); W4 (#1582) decided it, see §16.
- **The five built-in check names are not refused** when a catalog declares them `agentOnly`: they run as checks
  (`ChecksEvaluator.kt`), against `functions.yaml:1360-1363`, which counts a check as a renderer call (L9).
- **`1e-400` reads as 0**, so it is false in a DynamicBoolean (`Double` underflow).

## 12. Framework adapter suites (#1578)

The `render_surface` cases and the `messages` and `steps` cases of `accessibility_check` run through a
Compose render adapter on the JVM desktop host (`RenderSurfaceAdapter`, `RenderedSurface`). What it
reads, and where it differs from the guide (`harness_guide.md`):

- **Host mode (L4).** `strictMode: true` is a STRICT host with the full validator; an absent `strictMode` is a
  STRICT host that checks catalog resolution only, as `process_messages` does; `strictMode: false` is a LENIENT
  host and decodes the envelopes with the shipped serializer under a `Json` that drops undefined body keys. The
  serializer's top-level and function-body key checks still refuse. AnySDUI ships no named permissive
  configuration. Accessibility mounts use a STRICT host with the full validator.
- **View identity (L5).** A view's identity is the remembered instance of its placement, kept while the
  component type stays the same, as the generated renderers dispatch by type. A node that changes type under
  the same id gets a new instance. A placement is not keyed by id, so two ids that take turns at the same place
  in a container share an instance.
- **Accessibility mapping (L6).** A component's node is the first merged child of its tagged box. `label` is
  the content description without the description suffix, else the merged text; `description` is the resolved
  `accessibility.description`; `live` and `hidden` come from the live region and the hide flag. `role` and
  `checked` come from the first node below it that sets a `Role`, a text field, a selectable group or a toggle
  state: a text field (settable or read-only, since a literal `value` is shown read-only) is `textbox`, a
  selectable group `radiogroup`. ARIA names are mapped from Compose's roles and semantics, which have no
  `textbox` or `radiogroup` of their own. A `mutuallyExclusive` `ChoicePicker` is a selectable group; a
  multiple selection is not.
- **`incrementCounter` (L8).** It is registered as a handler and also declared in the held basic catalog, because
  a local handler runs only when a held catalog declares the function. `openUrl` gets an opener that opens
  nothing; the confirmation prompt it raises is the evidence of a pass.
- **Validation keys (L9).** `validationErrors` are the failing ERROR messages; `validationResults` are every
  failing result; `hints` are the WARNING and INFO messages; `isValid` means no failing ERROR.
- **Subscriptions (L10).** AnySDUI keeps no listener registry of its own: its reads are Compose snapshot
  observations scoped to the composition. `expectActiveSubscriptions` counts the live placements instead.
- **Fallbacks (L11).** An unknown component type and a reference cycle draw a zero-size node and are reported
  to the agent as `UNKNOWN_COMPONENT_TYPE` and `CYCLIC_REFERENCE`, whether or not a host hook draws the node.
  The playground and `CompositeCatalogRenderer` lose their red box with it. This is a breaking change to the
  default placeholders.
- **The send-once ledger (I4).** The reports of unknown types, cycles and activation refusals share one ledger
  per host, apart from the evaluation failures'. It holds at most 64 distinct sends and then one notice per
  surface, for the host's lifetime. A flood of unknown components can use it up, and a long-lived host then sends
  no new report of these kinds. The cycle and activation-refusal diagnostics still log; the unknown-type line
  shares the send bound (it is logged only when the ledger admits a send). It never silences an evaluation failure.
- **Activation refusal (L18).** A function that requires a user activation, called from a programmatic action,
  sends one `EXPRESSION_ERROR` per surface and function name. The guide (:331) says each blocked invocation
  reports an error; the cap bounds an agent that triggers a flood.
- **`surface` is not read (L12).** With `messages` or `steps`, the `surface` shorthand is input for headless
  runners only.
- **`axeCore` is not run.** It needs a DOM; the rules are listed in each pass as not run, and a case that
  asserts only `axeCore` fails.

## 13. Metadata accessors (#1579)

`SurfaceState` exposes the surface and component `metadata` of A2UI 1.0 (spec :1668-1679, blueprint
:1231-1246, :1398-1407), and `RenderScope.action` takes dispatch metadata. Where AnySDUI differs from, or
decides beyond, the spec:

- **Component metadata is the envelope, never a property (L3).** The runtime always reads a component's
  `metadata` as `ComponentCommon.metadata`: it is kept out of `ComponentNode.props` and stored under the
  component's id (`SurfaceState.componentMetadata`). A metadata-only `updateComponents` keeps the node object,
  so nothing that reads the node recomposes. The catalog validator still treats `metadata` as a property when
  a catalog declares one of that name (`TreeValidation.kt:162`), so a catalog that declares a `metadata`
  property sees it validated as that property while the runtime stores it as the envelope. The host's
  component-metadata rule runs first on every host, so the validator's own check of the envelope is reached
  only by a caller that skips the host, and a catalog-declared `metadata` property can only ever hold an
  envelope-shaped value: anything else is refused (STRICT) or stripped (LENIENT) before the validator.
- **A refusal is an `IllegalArgumentException` (L6).** The spec's `A2uiValidationError` is mapped to that
  type for `setMetadata`, `setExtension`, `setComponentMetadata`, `setComponentExtension`,
  `removeComponentExtension` (an unknown component id) and `RenderScope.action(metadata =)`. The message echoes the key through `echoedId`. On the wire, the same faults
  are one `VALIDATION_FAILED` per message at `/components/<i>/metadata…`; STRICT drops the message, LENIENT
  applies the faulty components without their `metadata`.
- **Surface `metadata` keeps what `extensions` drops (L7).** `SurfaceState.metadata` is the received
  `createSurface.metadata` minus refused entries: non-object values are kept, one cap of 16 applies to all
  non-theme entries (it counted only objects before), and the applied agent theme is kept. `extensions` is
  unchanged (the object-valued, non-theme subset), and local writes change `metadata` only. A surface with no
  extensions has `metadata == null`.
- **One snapshot map for component metadata (L8).** A change to any component's metadata re-runs every reader
  of `componentMetadata`, never a reader of a node's props. Per-id cells are the upgrade path if that matters.
- **Catalog definition metadata is out of scope (L13).** Spec :1676 (metadata on a catalog definition) is not
  implemented.
- **`strictMessageErrors` does not predict the component-metadata rule (L15).** A sender that runs
  `strictMessageErrors` before sending sees no error for a faulty component `metadata`, though a host refuses
  it. Adding the rule there would widen refusals on the server, agent and Playground paths.

## 14. Action dispatch (#1580)

- **`INVALID_ACTION` is a new `Surface` error code (L2).** The spec lists error codes as examples
  (:1559), and the blueprint (:1099) and the cases name this one. It goes on the wire unmapped. It was
  never released.
- **A missing name is not defaulted (L3).** An `event` with no `name`, `name: null`, a JSON-null action
  or an array action sends no `Action` and one `INVALID_ACTION` for the surface, where the prop's name,
  or "null", was sent before. A number or boolean name or action keeps its text as the name. A
  `userMessage` that resolves to anything but a string, or nothing, is refused the same way; an empty
  string is still sent (L13).
- **One error per invocation, outside the ledger (L4).** Unlike the render ledger's once per surface and
  name, each invocation of such an action sends its own error. An action invoked repeatedly by code sends
  one each time; `emittedErrors` keeps 256.
- **The agent gets no part of the handler's text (L5, L19).** A local function that throws in an action
  sends `EXECUTION_ERROR` "Action function '<name>' failed.", the name through `echoedId`. The handler's
  message, cut at 64 characters, is only in the local diagnostic line, because a renderer-only or
  user-activated function can hold data the agent cannot call for. `callRendererFunction` still sends the
  handler's text (W5 S23).
- **Every throw is `EXECUTION_ERROR` (L15).** `openUrl` checks its URL and opener inside its handler, so a
  bad URL, a missing opener or a link already waiting are throws of a function that ran. They send
  `EXECUTION_ERROR` with a fixed text and no part of the URL. The blueprint's `EXPRESSION_ERROR` stays for a
  refusal before the function runs (no user activation).

## 15. Per-call validationConfig (#1581)

- **Two flags are supported (L3).** `ValidationConfig` has `allowOrphanComponents` and
  `allowDanglingReferences`, the only two flags any case sets. The schema's `allowMissingRoot` and
  `allowUnknownElements` are not fields. In the harness, `false` is accepted, because that is what STRICT
  already does; `true` fails the case as unverifiable.
- **The config is per call (L4).** `SurfaceHost.apply(message, config)` runs that one message STRICT,
  whatever the host's mode, with the graph rules its flags relax; a flag left out is strict. Catalog and
  schema validation stay STRICT under any config. The config is never read from the wire and is passed as
  a parameter, so a throwing call leaves nothing behind. C6 holds.
- **Reachability covers the whole surface under a config (L5).** Without one, a STRICT host judges only
  the components of the message, and a component an update detaches stays on the surface. With one, every
  component of the surface that the root does not reach is `ORPHANED_COMPONENT`, as upstream's
  topology check does. The text follows upstream: "Component '<id>' is not reachable from '<root>'".
- **No turn rule under a config (L6).** An open turn does not defer a dangling child of a message applied
  with a config; its flags decide. `endTurn` reports per the host's own mode.

## 16. Agent-function routing (#1582)

- **A name no catalog declares is routed too (L2).** A bound function the renderer does not implement goes to
  the agent as `callAgentFunction` unless a held catalog declares it `agentOnly`, or, for a binding, declares
  it `requiresUserActivation` and no activation is on hand. RFC-0004 A.5 routed only declared names.
- **The agent's answer is awaited (L4).** An action, an event context entry and a check wait for the calls
  they hold. A check that waits passes, a check whose call failed or was refused fails (L6). A bound value
  keeps its previous answer while a new call is pending.
- **Readers are per binding (L5).** Two placements of one binding hold their own call and their own answer.
  An action's calls never share an in-flight call (`share=false`).
- **Argument parsing is strict for routed calls (L7).** A declared `args` schema is checked for JSON type,
  `required`, `additionalProperties: false` and nested defaults. A refusal repeats no value. Keywords other
  than `type`, `properties`, `required`, `additionalProperties`, `default` and `items` constrain nothing.
- **Local failures are not agent answers (L10).** `CANCELLED`, `DISPOSED`, `NO_LISTENER` and `DUPLICATE` are
  returned by `SurfaceHost.callAgentFunction` and are never sent. A caller-chosen `functionCallId` is unique
  host-wide.
- **A routed failure is reported once (L13).** It is sent as one `EXPRESSION_ERROR`; the text echoed to the
  agent is cut at 512 characters. A local handler's exception text is never sent (W9 keeps "Action function
  '<name>' failed.").
- **The reactive ledger holds 64 failures (L12).** Its key includes the reader's numeric id. Past 64 distinct
  failures per host lifetime a notice replaces further reports.
- **Settled answers are cached (I7).** At most 256 entries, oldest evicted first, kept only when the encoded
  arguments plus the answer are at most 64 KiB.
- **`@index` outside a loop is an `EXPRESSION` failure,** where it read a value before. An unknown `@` name
  is one too.
- **An expression function in an action is evaluated in place** after its arguments parse against the held
  declaration; before, nothing ran (W9).
- **A host-registered expression function is local (#1585).** `FunctionRegistry.registerExpression` adds a
  synchronous expression function to the host's table; it is evaluated in a binding, an action and a
  `callRendererFunction` argument and is never routed to the agent.
- **A local function never feeds the agent (L33).** A registry function is refused, with nothing run, inside
  the arguments of a call routed to the agent and inside an event's `context` or `userMessage`; one action
  runs at most 16 of them (`ImperativeRun.MAX_HANDLER_RUNS`). An agent failure whose code is a local
  cancellation code (`CANCELLED`, `DISPOSED`, `SURFACE_DELETED`, `SURFACE_NOT_FOUND`) is taken as
  `EXECUTION_ERROR`, so it is reported and not resent.
- **One case stays listed.** `agent_function_routing.yaml#test_agent_routing_cancelled_call_is_sent_again_when_its_value_is_rewritten`
  asks for a new call when a binding's argument is replaced by an equal value. `DataModel` notifies no
  reader for a structurally equal write (`DataModel.kt`, pinned by `BindingIsolationTest`), so none re-reads.
  The case's own description (`agent_function_routing.yaml:1248`) names `…_on_unrelated_change` for such a core, and it passes (L25).
- **Harness.** `RpcUiScenarios.kt` places the ui scenarios' components directly on `SurfaceState`, as
  upstream does (L15). `echoArgs` echoes its arguments (L16).

## 17. Message processing details (#1583)

- **Template grammar follows upstream (L4).** `true`, `false` and `null` end at a code point that is not
  `XID_Continue`. A name after `@` is ASCII `[A-Za-z_][A-Za-z0-9_]*` and needs `(`. A path is `XID_Continue` or
  `/ . -`; `~` and other punctuation end it, so a key that needs `~1` is reached through `{"@path"}`. An
  argument name is `XID_Continue*`. An empty argument name is still refused, which is stricter than upstream.
  A bare `${@index}` is refused like any bare `@name` (L13, superseding #337/L6): write `${@index()}`.
- **A `@call` check shows the rule's message (L5).** `a2ui_protocol.md` :1139 says the function result's own
  message wins; `harness_guide.md` :207, the reference binder (`generic_binder.py:730-736`) and
  `validation_result.yaml#…multiple_rules_preserve_order` have the rule's `message` win. AnySDUI follows the
  latter for a `@call` condition or shorthand rule. A `@path` or `valid` result keeps its own message. `code`
  and `severity` come from the result. Supersedes #336/L8.
- **`mutate_input` cannot reach the model (L7).** `JsonElement` is immutable, so the harness op edits only a
  record of the last `set` value and the case passes unless the path does not fit it.
- **`process_messages` settles after each envelope (L10).** The Compose form of upstream's synchronous
  per-message reaction, so a node created by an earlier message sees a later one as a change.
- **Component depth is 50 levels below the root (L2).** A chain of 51 components is accepted and drawn; 52 is
  `RECURSION_LIMIT_EXCEEDED`. JSON depth is 50 container levels counted from the message, as upstream's global
  limit counts them: 47 levels for a component, its own object included (#1917).
- **Function-call depth is a recursion error in process (L3).** Calls have no nesting limit of their own (upstream
  `6f15ebe7c6`, #1917): the global depth bounds a JSON chain, 23 in a component's top-level property. Calls
  inside a `formatString` template take no JSON depth, and there AnySDUI keeps a limit upstream does not: 25
  calls in all, the template's own `formatString` included, where upstream allows 100 nested call arguments in
  a template. Validation and evaluation both count it. Past it, a `Validation` tagged `recursion_limit`: a
  `RecursionError` to the harness, `VALIDATION_FAILED` with its `path` on the wire.
- **Component ids follow UAX #31 (L11).** `_` or an `XID_Start` character first, then `XID_Continue`
  characters, judged by code point on every platform.

## 18. Catalog loading (#1577)

- **Catalog-level extension keys are not checked (L3).** Upstream's own `leaf_defs` case loads a catalog with
  `displayName` and `x-vendor` although `catalog_definition.json:48-57` is `additionalProperties: false`, so
  upstream's loader does not validate catalog-level metadata either. `RcCatalog.fromJson` matches that
  behaviour and keeps the `metadata` object as written (`RcCatalog.metadata`); it departs only from the
  wording of `a2ui_protocol.md` :1652. The keys of a component definition's `metadata.extensions` are
  checked: a bad key, or a `metadata` or `extensions` that is not an object, is a `ValidationError`
  (`RcCatalogMetadataException`).
- **Leaf `$defs` are checked on instances (L6, L7).** A property value that reaches a local `#/$defs/<Name>`
  object definition through `items` and `properties` is judged against it: `type`, `enum`, `const`,
  `pattern`, `minimum`/`maximum`/`exclusiveMinimum`/`exclusiveMaximum`, `required`, `properties`, `items`,
  `allOf`, `anyOf`, `oneOf`, `additionalProperties: false` and `unevaluatedProperties: false`; other keywords
  are ignored. Inline combinators outside a leaf are not followed. A reference to a definition the validator
  has its own shape rule for (the names `validateRefShape` handles, plus `DynamicStringList`, `DataBinding` and
  `FunctionCall`), to another document or to a missing definition matches and evaluates no names. An object
  with a string `@call` or `@path` is not judged. Numbers are equal when their canonical decimal forms are
  (`1` equals `1.0`). A definition that never ends on one value, or a chain deeper than 512 steps, fails the
  value closed.
- **A per-message allowance (not in the spec).** All the leaf checks of one validated message (a
  `validateTree`, or a lone `validateComponent`) share 2^16 schema units plus 8 per JSON node of each
  leaf-checked property value (plus `key.length / 64` per object key), credited before the value is judged, with a number literal read charged `1 + its length`, a key, `$ref` or pattern lookup `1 + length / 64` (`pattern`: `length / 64`), and 2^25 regex steps for `pattern`
  (the analysis of an uncached pattern, the code-point scan of the value, then the run's step bound). On a
  `SurfaceHost` whose validator is a built-in one or a `ModelSourceGuard` (nested ones included) every regex
  charge also needs the host's bucket to hold it, and the bucket spends the analysis and scan charges as
  charged and a run's steps as taken; a custom `SduiValidator` wrapper gets the 2^25 alone. A value whose
  charge does not fit fails closed with one error (`invalid_value`, "does not match its catalog definition"),
  and what is left stays for later values. Operator decisions, 2026-11-08: the factor of 8 units per node
  (over 64, which breaks the bound below) and the bound per 256 KB.
- **The leaf checks' worst case per 256 KB message (L22).** The leaf `$defs` checks take about 0.72 s on the JVM, 1.26 s on Kotlin/Wasm and 1.43 s on
  Kotlin/JS (2^25 steps at 13, 21 and 26 ns, plus 1.11 million units at the measured rate of 250 ns on the
  JVM and a planned 500 ns elsewhere), growing linearly above 256 KB. This bounds the leaf checks only, not the whole
  message: the other validation walks are bounded separately.
- **The call walk's step bound per message (#1613).** The function-call schema walk (`validateCallsBySchema`) of
  one message may take 2^16 steps plus 8 for each JSON node of each property value it walks: a schema step, an
  object key or an array item is one step. A spent walk adds one error at the property path ("takes more steps to
  check than the message allows", echoing no agent content), which LENIENT handles as any other property error; the
  leaf checks of that property still run. The worst call walk measured at 256 KB (128,000 items under 5,000 `anyOf`
  branches) takes 0.32 s on the JVM, 0.30 s on Kotlin/Wasm and 0.87 s on Kotlin/JS; with the leaf checks' worst case
  above in the same message, 0.44 s, 0.55 s and 1.26 s.
- **No rate across messages without a host.** An agent or a server that validates with no `SurfaceHost` has
  the per-message allowance only. On a host, ingress leaf patterns and render-time `regex` share one bucket
  (L26), so either can spend what the other would use; ingress then fails closed, with one diagnostic a second.
- **Limits.** A string over 4,096 code points never matches a `pattern` (as for `regex`, §10). Adversarial
  schema widths fail valid values closed: 5,000 `anyOf` branches, a 5,000-copy `required`, an enum whose set
  costs more than a message's credit (about 5,000 fifteen-character tokens). Shipped catalogs are not
  affected: their token references are names the validator has a shape rule for.
- **`derive` keeps what describes the catalog's contents (L9).** `RcCatalog.derive` keeps the source's
  `metadata`, `$defs` and declared protocol version, and drops its `$id` and instructions; an added entry runs
  the checks `fromJson` makes when the source is v1.0 or later, as upstream builds it through `from_json`.
- **The activation rule is the schema's literal rule (L5).** `requiresUserActivation: true` on a function
  whose `allowedCallers` is present and not `rendererOnly` is refused at load, for every declared function of a
  v1.0 catalog, including one `$defs.anyFunction` leaves out. The identifier and argument checks keep the
  union-cut scope.

## 19. Mid-session catalog registration (#1841)

`SurfaceHost.addCatalog` supports mid-session catalog registration on both validator-only
(`CatalogValidator`) and registration-backed (`CatalogRegistration<CatalogRenderer>`, including
`CatalogRegistration.checkPrecedence`) hosts. Adding an already-held catalog id leaves the host
unchanged and returns `A2uiError.Surface(A2uiError.CATALOG_ERROR)` without emitting to `transport`.
Surfaces created before an add retain the catalog snapshot held at their `createSurface` across
ingress validation, graph checks, and `catalogFailure` routing, while new `createSurface` and
`callRendererFunction` calls read the live set and `ModelSourceGuard.supportedCatalogIds` delegates
dynamically. `MessageScenarioAdapter` handles `addCatalogPaths` (including message-less steps), and
all three `add_catalog.yaml` conformance cases pass.

## 20. `anysduiPlatform` extension key (#1892)

`anysduiPlatform` is an AnySDUI extension key outside the A2UI schemas: a JSON string, one of
`android`, `ios`, `desktop` or `web`, naming the renderer platform. The runtime sends it as a key
of the A2A `message.metadata`, next to `a2uiRendererCapabilities`, and as a top-level key of the
WebSocket `hello`, next to `assetFormats`. Both transports send the platform they were compiled for
by default and send no key when the app passes `platform = null`. `a2uiRendererCapabilities` keeps
its upstream shape, and no file under `contract/a2ui/` changes. See
[handshake.md](../docs/reference/protocol/handshake.md).
