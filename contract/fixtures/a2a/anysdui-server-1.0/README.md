# AnySDUI server as an A2A 1.0 agent (A2A-05, #348)

These are recordings of the AnySDUI server serving A2A 1.0 (#348; the binding is in [`docs/reference/protocol/transport-security.md`](../../../../docs/reference/protocol/transport-security.md#a2a-10-agent-binding-348)). `A2aFixtureRecordingTest` (`server/src/test/.../a2a/`) makes them against the real server on Netty. Without a property it records them again and fails on any difference.

The top level uses [`../spec-derived-1.0/`](../spec-derived-1.0/README.md)'s format and placeholders. The replay suite (`anysdui-a2a/src/jvmTest/.../replay/`) plays it against the A2A-02 client. It is recorded in DEV_LOOPBACK, so the client needs no credential. Each request advertises sample-designsystem in `a2uiRendererCapabilities` and sends `A2A-Extensions`, which the agent echoes in each `_headers` record.

| Variant | Conversation |
|---|---|
| (none) | `counter` renders the counter; the `increment` action returns `updateDataModel` of `/counter/value` = 1 |
| `form` | `form` renders the form; `submitForm` with a valid email sets `/form/status` |
| `layout` | `a greeting` runs the layout pipeline with the test fakes (`FakeDecisionModel`, `FakeLayoutWriter`): `createSurface` `a2a_layout`, then `updateComponents` |

`methods/` holds the other methods. The replay suite plays `05` and `04` through the client's resubscribe and `cancel()` paths, with the top-level card, because the replay connects with no credentials and `methods/`' card is BEARER. `01`, `02`, `03`, `06` and `07` are server-side only, because the client never sends those requests. A file here or in `methods/` that is neither replayed nor named server-only fails the suite (#437).

| File | Exchange |
|---|---|
| `00-agent-card.json` | The BEARER card, with `A2A_PUBLIC_URL=https://agent.example.com`: `securitySchemes` and `securityRequirements` |
| `01-unauthorized` | BEARER: a `GetTask` with an unknown token and a BYOK key header gets 401. The body is unread, so the response file holds the status, the `WWW-Authenticate` header and the text body under `_status`, `_headers` and `_body` instead of a JSON-RPC response |
| `02-send-message` | `SendMessage` `counter` returns the finished task |
| `03-get-task` | `GetTask` on that task: its snapshot with the history |
| `04-cancel-task` | `CancelTask` on that terminal task: -32002 |
| `05-subscribe-to-task` | `SubscribeToTask` on a running layout turn, held in its first model call: the snapshot (`WORKING`), then the remaining events |
| `06-version-error` | `SendMessage` with `A2A-Version: 0.3`: -32009 |
| `07-list-tasks` | `ListTasks` with `contextId` of that task: one task, no `artifacts` key (no `includeArtifacts`), `nextPageToken` `""` |

**Normalised values.** Task and context ids become `task-uuid` and `context-uuid`, numbered `-2`, `-3` … by first appearance in each conversation (the `methods/` folder counts as one conversation). Timestamps come from a fixed clock at `2026-09-28T12:00:00Z`. The DEV_LOOPBACK card's URL port becomes `8081`, `main()`'s default. The recording test fails if any recorded file carries the bearer token, its digest or the BYOK key, and checks every A2UI message against `contract/a2ui/`.
