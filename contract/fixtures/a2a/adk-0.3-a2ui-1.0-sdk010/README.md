# ADK over A2A 0.3 with A2UI v1.0: re-recording with a2ui-agent-sdk 0.10.0 (#436, #1584)

These files are **recordings** of path S. They were produced by `adk-a2ui-agent/` in [anysdui-samples](https://github.com/fediim-dev/anysdui-samples) (see its README) with `a2ui-agent-sdk` 0.10.0, `a2ui-adk` 0.2.0, `a2ui-a2a` 0.2.0, `google-adk` 2.10.0 and `a2a-sdk` 0.3.26, on Python 3.12.12. Every agent response comes from the scripted model; no LLM was called and no key was set. The script binds with `@path` (#1205) and writes the bare `"1.0"` version (#1567).

The replay suite (`anysdui-a2a/src/jvmTest/.../replay/`) uses this folder only through `A2aReplayRenderTest`, which replays the conversation through the A2A 0.3 client into a STRICT `SurfaceHost` and draws every turn. A variant is replayed only when [`validation.json`](validation.json) marks every response file `valid` and every request `valid` or `n/a`. Both variants qualify.

The tests that read values of these files (`A2aSessionV03Test`, `A2aResubscribeCancelTest`, `A2aSessionV10Test`, `SpikeRecordingsTest`) read them verbatim; none rewrites the recorded version in memory.

| Files | What |
|---|---|
| `00-agent-card.json` | The agent card, advertising `https://a2ui.org/a2a-extension/a2ui/v1.0` |
| `01-user-text.*`, `02-action.*` | A2A `message/stream` requests and verbatim SSE events. `02-action.*.request.json` carries the renderer's v1.0 `action`. |
| no suffix | WIRING=direct: `A2uiEventConverter` is handed one processor. Both turns arrive valid and complete. |
| `.session-state` | WIRING=session-state: the processor is kept per session in an `A2uiProcessorStore` that `A2uiEventConverter` reads. Both turns arrive valid and complete. |
| `validation.json` | Per file: schema verdict against the pinned `contract/a2ui/`, delivery against the script, MIME types and extra messages |

Every A2UI part is stamped `application/a2ui+json` in `metadata.mimeType`, where the A2UI extension spec places it. At 0.9.0 the parts were stamped `application/json+a2ui`, the session-state variant delivered no A2UI part in turn 1, and the messages carried `"v1.0"`; the 0.6.0 report's finding 4 is therefore closed for `a2ui-adk` 0.2.0. The findings are in `docs/plans/spike-adk-a2ui-1.0.md`.
