# ADK over A2A 0.3 with A2UI v1.0: spike recordings (#327)

These files are **recordings**, not fixtures AnySDUI must accept. Some are deliberately incomplete or show SDK defects. Do not point a fixture suite at this folder unless it honours the verdict for each file in [`validation.json`](validation.json).

The replay suite (`anysdui-a2a/src/jvmTest/.../replay/`, #349) replays these conversations against the client on every PR. It includes a variant only when `validation.json` marks every response file `valid` and every request `valid` or `n/a`, so today it replays only the variant with no suffix.

The fixture suites (`A2uiConformanceTest`, `ShippedPayloadValidationTest`) scan only the top level of `contract/fixtures/`, so they do not read these files.

They were produced by `adk-a2ui-agent/` in [anysdui-samples](https://github.com/fediim-dev/anysdui-samples) (see its README) with `a2ui-agent-sdk` 0.6.0, `google-adk` 2.10.0 and `a2a-sdk` 0.3.26. Every agent response comes from a scripted model; no LLM was called. The findings are in `docs/plans/spike-adk-a2ui-1.0.md`.

These 0.6.0 recordings predate the A2UI `@path` rename (#1205), so a STRICT host rejects their turn-1 binding. The re-recording with `a2ui-agent-sdk` 0.10.0 is in [`../adk-0.3-a2ui-1.0-sdk010/`](../adk-0.3-a2ui-1.0-sdk010/) (#436, #1584); the sample now produces that folder, and reproduces this one only at commit 9ef1adf5.

| Files | What |
|---|---|
| `00-agent-card.json` | The agent card, advertising `https://a2ui.org/a2a-extension/a2ui/v1.0` |
| `01-user-text.*`, `02-action.*` | Path S: A2A `message/stream` request and verbatim SSE events. `02-action.*.request.json` carries the renderer's v1.0 `action`. |
| no suffix | SDK converter given the catalog directly, `version_1_0` experiment on |
| `.session-state` | Catalog through session state (`A2uiEventConverter` as documented), experiment on |
| `.no-experiment` | As shipped: no experiment flag |
| `03-`, `04-` | Path T: the SDK's stream parser (V09), one parser for the session, fed turn 1 then turn 2 in 16-character chunks |
| `03b-`, `04b-` | Path T with anysdui-samples' `adk-a2ui-agent/parser_v10.py` installed |
| `05-`, `05b-` | Offline check: v1.0 message types the scripted exchanges never send; the sent and yielded messages are both recorded |
| `validation.json` | Per file: `verdict` (schema validity against the pinned `contract/a2ui/`), `delivery` against the script (`complete + extras` when further messages arrived), MIME types, diffs, extra messages |
