# Spec-derived A2A 1.0 conversation (A2A-04, #349)

This is a hand-written A2A 1.0 conversation that the replay suite (`anysdui-a2a/src/jvmTest/.../replay/`) plays against the client on every PR. RFC-0004 B.10 names it as the 1.0 source. It is replayed alongside #348's recordings of the AnySDUI server as an agent ([`../anysdui-server-1.0/`](../anysdui-server-1.0/README.md), same format), where a completeness check fails on any recording the replay does not consume (#437).

The conversation follows SPIKE-00's script ([`../adk-0.3-a2ui-1.0/`](../adk-0.3-a2ui-1.0/README.md)): a text turn that shows a sign-up form, then the renderer's `submit` action. Every A2UI message is copied from those recordings, which `validation.json` there marks valid, except that the bindings in `01-user-text.sse.jsonl` were rewritten from `{"path": …}` to `{"@path": …}` for #1205 (the adk recordings are third-party output and stay as recorded). The A2A envelopes use the shapes of [a2aproject/A2A@v1.0.1](https://github.com/a2aproject/A2A/tree/v1.0.1) (`3303592`), `docs/specification.md`:

| File | Source |
|---|---|
| `00-agent-card.json` | §8.5 sample card. `signatures`, `securitySchemes` and `security` are removed: the signature no longer verifies after an edit, and the fake agent enforces no auth. `capabilities.extensions` gains the A2UI v1.0 extension with the basic catalog. |
| `01-user-text.request.json` | §9.3/§9.4.2 JSON-RPC `SendStreamingMessage`; the §6.2 message shape (`ROLE_USER`, one text part, no `contextId`) |
| `01-user-text.sse.jsonl` | §6.2 stream: `task` (WORKING, with §6.1's `contextId`), `artifactUpdate` with one A2UI part (`data` an array, `metadata.mimeType` and `mediaType` both `application/a2ui+json`, RFC-0004 B.3), then `statusUpdate` COMPLETED with a `ROLE_AGENT` text message (§6.3). The A2UI is SPIKE-00 turn 1's `createSurface`, `updateComponents` and `updateDataModel`. |
| `02-action.request.json` | As turn 1, echoing `contextId` with no `taskId` (the task completed). The part is SPIKE-00's `action`, in the form `a2uiPartV10` sends. |
| `02-action.sse.jsonl` | As turn 1, with SPIKE-00 turn 2's `updateComponents` |

**Format.** Each file is `<NN>-<name>[.<variant>].(request.json|sse.jsonl|response.json)`, plus `00-agent-card.json`. A variant is one conversation. An `.sse.jsonl` file starts with a `_headers` record (the response headers that matter, here `A2A-Extensions`: the agent echoes no activation) and holds one JSON-RPC response per line. Any other file in the folder is ignored. There is no `validation.json`, so the replay includes the folder whole and schema-checks every A2UI message instead.

**Placeholders.** Ids are the spec's placeholders (`task-uuid`, `context-uuid`, `msg-1`) or follow them. When the replay compares requests, it ignores the fresh JSON-RPC `id`, the `messageId` and the message `metadata` (renderer capabilities), and re-envelopes each recorded response for the live request id.

The fixture suites (`A2uiConformanceTest`, `ShippedPayloadValidationTest`) scan only the top level of `contract/fixtures/`, so they do not read these files.
