# 2. Transport Security & Frame Limits (C6 Conformance)

In accordance with `CONSTRAINTS.md` C6 ("WebSockets enforce strict frame limits (1MB frame, 256KB payload...)"):

> **Open-source client vs. Studio server:** `anysdui-transport-ktor` (`WebSocketTransport`) and `anysdui-a2a` enforce client-side limits in the open-source SDK. Server-side limits and `/playground/ws` or `/a2a` server configuration below describe the protocol contract enforced by AnySDUI's commercial **Hosted Studio** and **Self-Hosted Studio Pro** (`anysdui-server`).

## Inbound Limits
- **Maximum Wire Frame Size (`maxFrameSizeBytes`)**: Default `1,048,576` bytes (1 MB). Configurable on the client via `WebSocketTransport(..., maxFrameSizeBytes = ...)`. On the playground server it is `PLAYGROUND_MAX_FRAME_BYTES` (guides/tools/playground-server.md, Company catalogs folder). Wire frames exceeding this cap are rejected before string decoding or JSON parsing, terminating the connection with close code `1009` (`TOO_BIG`).
- **Maximum Decoded Payload Size (`maxPayloadSizeBytes`)**: Default `262,144` bytes (256 KB). Configurable on the client via `WebSocketTransport(..., maxPayloadSizeBytes = ...)`; on the playground server it is `PLAYGROUND_MAX_PAYLOAD_BYTES` (see guides/tools/playground-server.md). Inbound text frames are inspected via raw wire byte size (`frame.data.size`) before UTF-8 string decoding or JSON parsing. Payloads exceeding this limit:
  1. Emit an immediate synthetic error to the transport outbound channel: `A2uiError.Surface(code = "PAYLOAD_TOO_LARGE", surfaceId = "global", message = "Payload size ... exceeds maximum allowed size of ... bytes")` without JSON parsing.
  2. Count toward `consecutiveDecodeFailures`.
  3. If `consecutiveDecodeFailures > maxConsecutiveDecodeFailures`, the transport opens its circuit breaker, terminates the active WebSocket session with `CloseReason.Codes.VIOLATED_POLICY`, and halts reconnection.
- **Text Frame Only Policy**: The A2UI WebSocket transport strictly requires UTF-8 text frames. Inbound binary frames (`Frame.Binary`) are rejected immediately before decoding with close code `1008` (`VIOLATED_POLICY`) (or `1009` `TOO_BIG` if exceeding `maxFrameSizeBytes`) and count toward `consecutiveDecodeFailures`.
- **Maximum JSON nesting (`MAX_JSON_DEPTH`)**: 64 arrays and objects open at once, counted by `exceedsJsonDepth` in one pass over the frame text (`[` and `{` outside strings) before any decoder runs; the decoder recurses once per level, and a stack overflow cannot be caught on Kotlin/Native. The limit is fixed. It is above what a message may nest (50 levels counted from the message, 47 for a component, its own object included).
  - `WebSocketTransport` sends `A2uiError.Surface(code = "MALFORMED_FRAME", surfaceId = "global", message = "Frame JSON is nested deeper than 64 levels")` without parsing the frame, counts it toward `consecutiveDecodeFailures` and keeps the connection. A `helloAck` nested deeper is treated as no ack.
  - `FixtureTransport` skips the fixture with one diagnostic.
  - The server closes the socket with code `1002` (protocol error) on `/a2ui` (the `hello` and every later frame) and on `/playground/ws`. On `/a2ui` that includes an `action` nested deeper than 64, which a client holding a deeper data model can send.
  - An editor's frame on `/playground/ws` is refused past 60 levels: what it carries reaches paired clients deeper than the editor sent it (the data model and components by one level; the theme by three, or four when a style block's `modifier` is written as a single object), so the deepest frame the server accepts still gives frames a client accepts (at most 64). A stored room file is not loaded when its text is nested deeper than 63 levels (a client is sent the data model and the components one level deeper than the file holds them), or when its `theme` alone is nested deeper than 60 (a client's `createSurface` holds the theme four levels down). A stored room file is not read past 1 MiB (1,048,576 bytes), and its `theme` must pass the editor's own theme check (`checkThemeSpec`, then decode and encode, without the host-theme merge). Only a file saved before these limits, or placed by hand, can break them. The server then logs that a stored room could not be loaded, a client's pairing is answered `helloErr` "Room not found" and closed with 4004, before any `helloAck` (the same answer as for a room that does not exist), and an editor that opens the room is refused as for an unknown code (`roomNotFound`, [); the file is left as it is and is read once per modification time (a changed file is tried again). This also holds for a file that is deep only through a component, which clients were served without (a component nested past 50 levels counted from the message is not relayed).
  - The server's host theme (`PlaygroundScenarioHandler(hostTheme = …)`) is checked once at startup: a host theme whose encoding is nested deeper than 60 levels (the room-theme bound), one that fails the theme check (`checkThemeSpec`), or one the check would change (for example by dropping its `motion`) stops the server with an `IllegalArgumentException` naming the rule, never the theme's text. Every theme the server writes into a room therefore passes the check a stored room gets on load.
  - The editor app's catalog fetch (`/playground/catalog`) does not parse a body nested past 64 levels: it counts as no network result and the app falls back to its bundled catalog. The editor app scans what the server sends it the same way: a frame on `/playground/ws` nested deeper than 64 levels is dropped before it is parsed, with one line in the editor's message log (`refusedDeepFrame`, the frame's length, never its text), and the connection stays open. The drop clears the undo and redo stacks and starts the `syncRequest` resync wait (one `syncRequest` unless one is already pending): ordinary canvas edits and undo/redo steps are held until a `layoutSynced` arrives (or a non-`staleRevision` `error` frame ends the wait and sends the held edits as one `updateLayout`), and `applyAiResult` is refused while the `syncRequest` is pending. An in-flight AI request whose terminal frame was dropped is not asked for again and stays shown as in progress until cancelled.
  - `/playground/ws` is closed with code `1008` ("Origin not allowed") when the upgrade request carries an `Origin` header that `PLAYGROUND_ALLOWED_ORIGINS` does not hold (and the list has no `*`), before the pairing code is read and before any room is made, a new room included. A request with no `Origin` header, which is every client that is not a browser page, is not checked; `/a2ui` does not read `Origin`. The editor's `error` frames `Room not found` and `Malformed layout data` and the `/a2ui` `helloErr` `Room not found` are those words alone: none repeats the pairing code or an exception's text.
  - The A2A agent and client have their own, lower limit (`maxJsonDepth`, 32; see the A2A limits below).
  - **New rooms get server-issued codes.** An editor that opens `/playground/ws` with no `pairingCode` parameter asks for a new room: the server creates one under a 12-character code from its CSPRNG generator (`PairingCodeGenerator`, about 72 bits, C6) and sends that editor alone `{"type": "roomAssigned", "pairingCode": "<code>"}` before the usual `layoutSynced`. The code is in no log line. If three draws all name an existing room the socket closes with `1011`. A `pairingCode` that is present must match `^[a-zA-Z0-9_-]{8,64}$`, or the socket closes with `1008`; a present code joins its room and never creates one. The editor app starts with no code, takes the one in `roomAssigned` as a room change (it reconnects with it, so every retry joins that room), and logs the frame with the code replaced by `[REDACTED]`.
  - **Room bounds (RFC-0011 D4).** On `/playground/ws` a capacity refusal is an `error` frame with a `code`, then close `1013` with the same reason: `roomFull` ("Room full", the room holds 8 editors by default), `tooManyConnections` ("Too many connections from this address"), `tooManyRooms` ("Too many rooms from this address") and `roomLimitReached` ("Room limit reached", every room is occupied, none is evicted). The `1011` for exhausted code draws is now sent by the server handler. The editor app resets its backoff on every upgrade, so it retries a capacity refusal about once a second until a seat frees. On `/a2ui`, a room already holding 16 paired clients (by default) gets `helloErr` "Room full" and close `4029`. The editor payload bound (256 KB by default) counts UTF-8 bytes. Paired-client frames past 10 per second (by default) are dropped silently (no reply, no close, no log). There is no per-room update cap: the ceiling is accepted.
  - **Only the new-room request creates a room (RFC-0011 D6).** An editor that opens `/playground/ws?pairingCode=<code>` for a code that names no room (none in memory, no `playground_<code>.json`) is sent `{"type": "error", "code": "roomNotFound", "message": "Room not found"}` and the socket closes with `1008` ("Room not found"); nothing is created or saved. A room stored under an older `ROOM-########` code stays joinable while its file exists (RFC-0011 §8 item 1). The editor app then stops reconnecting, shows "Room not found" and offers "New room"; Reconnect, a server change or confirming a code tries again.

## Reconnection & Circuit Breaker
- Inbound framing violations (close code `1009 TOO_BIG` or frame size overflow) and payload violations (`PAYLOAD_TOO_LARGE`) increment `consecutiveDecodeFailures`.
- Consecutive failure counters persist across reconnects until successfully receiving and decoding a valid application message (`A2uiMessage`), never on transport handshakes (`helloAck`).
- When `consecutiveDecodeFailures > maxConsecutiveDecodeFailures` (default: 10), the transport sets `shouldReconnect = false`, closes the connection with `CloseReason.Codes.VIOLATED_POLICY`, and ceases reconnection.
- A well-formed `helloErr` first frame (a JSON string `message`) is not a violation and stops reconnection at once: the transport does not retry, `incoming` completes, and `connectionState` stays `Failed` until `close()`, with `Server refused the connection: <message>` (the message trimmed and cut as below), or `Server refused the connection.` when the message is blank. This holds for every refusal, "Room full" (close `4029`) included; the host app reconnects when the user asks. A `helloErr` with no string `message`, and any other first frame that is not a `helloAck`, stays a violation.

## Outbound Queue
`WebSocketTransport` queues up to 256 outbound messages while it waits for a connection or a slow socket. The 257th is refused: it is not logged in `sentMessages`, `onMessageSent` is not called, and `SduiDiagnostics` gets one fixed line (once per process, until the handler is set again). The synthetic `PAYLOAD_TOO_LARGE` and `MALFORMED_FRAME` errors above share the same 256. `sentMessages` on `WebSocketTransport` and `FixtureTransport` keeps the newest 256 messages, oldest first.

## Custom Headers and Failure Texts
For every transport:
- A custom header whose name is not an HTTP token, or whose value holds anything but visible ASCII, spaces and tabs, is not sent (a carriage return or line feed is removed first). Each attempt then fails with a fixed `Failed` text that repeats neither the name nor the value, and the transport keeps retrying until it is closed. A name Ktor reserves for the engine (`Upgrade`, `Transfer-Encoding`) fails with Ktor's own text, which names that header and not its value. Any other failure text it passes on from the client engine, and a `helloErr` message, is cut after 512 characters, with control and format characters, line and paragraph separators, tag characters and lone surrogates replaced.
- A failure text that would be passed on (a server close reason, an ack text, a `helloErr` message, an engine message) and contains a configured header value of 8 or more characters, exactly as sent, is replaced by a fixed text. Shorter values, and partial, case-changed or re-encoded echoes, are not caught; a value longer than a WebSocket close reason can carry (123 bytes) can only come back partially there. The guard covers `Failed` texts only: a `MALFORMED_FRAME`, `INVALID_FUNCTION_CALL` or `VALIDATION_FAILED` error the transport sends back for an undecodable frame quotes the decoder's message, cut to 513 characters on one line, which can repeat the frame's own text.
- `path` must not carry credentials: an engine message passed on can repeat the request URL with its query. Put credentials in `headers`.
- Headers set on an injected client (such as `DefaultRequest` or engine interceptors) are neither pre-checked nor guarded.

## Injected `HttpClient` Semantics
When a host application supplies a custom `HttpClient` via `WebSocketTransport(client = ...)`:
- Injected client instances are immutable once built in Ktor.
- `WebSocketTransport` directly enforces `maxFrameSizeBytes` and `maxPayloadSizeBytes` on all incoming frames prior to decoding across all client engines (OkHttp, Darwin, JS, WasmJS, CIO).
- On engines supporting session-level frame clamping (such as CIO), session frame limits are also clamped dynamically.
- An injected client is used as it is: when `headers` carry credentials, neither the client nor its engine may follow redirects (see the `WebSocketTransport` KDoc). The client the transport builds itself never follows one (`followRedirects = false`), so custom `headers` reach only the configured host and port. A transport given `headers` that are not empty and an injected client that has Ktor's `HttpRedirect` plugin reports a warning through `SduiDiagnostics` and uses the client all the same; a warning the diagnostics still remember is not repeated, and an engine that follows redirects by itself is not detected.


## A2A 1.0 agent binding

Besides `/a2ui`, AnySDUI's commercial Studio server (`anysdui-server`) serves its demo scenarios and AI layout pipeline as an A2A 1.0 agent over JSON-RPC and SSE (RFC-0004 B.6), deployed per the A2A guide. The wire contract matches the recorded fixtures in `contract/fixtures/a2a/anysdui-server-1.0/`, which the open-source `anysdui-a2a` client replays on every PR, and follows the protocol decisions in RFC-0004.

**Modes.** The modes are exclusive. The server refuses to start on a conflicting configuration.

| Mode | Set by | Authentication |
|---|---|---|
| OFF (default) | neither variable | no A2A routes |
| DEV_LOOPBACK | `A2A_DEV_UNAUTHENTICATED=true` | None. The whole server binds 127.0.0.1, and `/a2a` answers 404 unless the socket's local address is a loopback literal and `Host` is `localhost` or a loopback literal. The principal is `loopback`, so `ListTasks` returns every local caller's tasks. |
| BEARER | `A2A_BEARER_TOKENS` | A bearer token on every `/a2a` request, loopback included. The principal is the token's label. |

**Routes.**
- `GET /.well-known/agent-card.json` is public in both serving modes. It advertises:
  - one `JSONRPC` interface at protocol version 1.0: `A2A_PUBLIC_URL` plus `/a2a`, or in DEV_LOOPBACK without it, the socket's local IP literal and port;
  - streaming on; push notifications and the extended card off;
  - the A2UI v1.0 extension with the registered catalog ids.
- BEARER cards declare `bearer` (`httpAuthSecurityScheme`) and the optional `byok` header scheme, required as `[{bearer}, {bearer, byok}]`. DEV_LOOPBACK cards declare none, because that mode enforces none.
- The card is served with `Cache-Control: public, max-age=300` and an `ETag` hashed from its content ([a2a-1.0] §8.6.1).
- `POST /a2a` is the JSON-RPC endpoint; `/a2a/` is the same endpoint, because clients that join a base URL (httpx) add the slash.
- `OPTIONS /a2a` and `OPTIONS /a2a/` (BEARER only) answer the CORS preflight of a browser caller: 204 with no body, before authentication, which it never bypasses.
  - CORS rule: in BEARER, `Vary: Origin` is always sent; `Access-Control-Allow-Origin` echoes the request's `Origin` only when it is an exact entry of `PLAYGROUND_ALLOWED_ORIGINS` (`*` is ignored), on the preflight, on every `POST /a2a` answer (401 and 429 included) and on the card. The preflight adds `Access-Control-Allow-Methods: POST` and `Access-Control-Allow-Headers: Authorization, Content-Type, A2A-Version, A2A-Extensions`.
  - DEV_LOOPBACK sends no CORS header and has no `OPTIONS` handler.
- `POST /a2a` carries every method.

**Admission** on `/a2a` runs in this order. An early rejection is a plain-text HTTP response with `Connection: close`, and the server closes the connection after it; after admission, every error is JSON-RPC, and no response echoes caller input.

| Step | Rejection |
|---|---|
| DEV_LOOPBACK: loopback socket and `Host` | 404 |
| DEV_LOOPBACK: no `Origin` header, so no browser page can drive the unauthenticated agent | 403 |
| BEARER: a secure transport, meaning direct https, `X-Forwarded-Proto: https` from a trusted proxy (`AI_TRUSTED_PROXY=true`), or loopback http with `A2A_ALLOW_LOOPBACK_HTTP=true` | 403 |
| BEARER: exactly one `Authorization: Bearer <token>`, token68, 32–512 characters; its SHA-256 is compared in constant time with every configured digest | 401 with `WWW-Authenticate: Bearer realm="anysdui-a2a"`, plus `error="invalid_token"` when a header was sent |
| Proxy pairing only (`PROXY_PAIRING=true`), for a token that matched no static digest and is exactly one `Bearer asd_` plus 43 base64url characters: the pairing hash sets have loaded once; the token's SHA-256 is in the in-memory set of live device tokens (no database read for an unknown one); the device row decides (expiry, revoked, pairing mode `proxy`, owner still in `PROXY_PAIRING_OWNERS`, owner claim and `AUTH_PROXY_ISSUER` unchanged, used within 5 minutes of approval) ([proxy pairing](#proxy-pairing-routes), RFC-0015 §10.3) | 503 before the first load or on a database outage; otherwise 401 with `error="invalid_token"`, never 429; refusals are counted and audited as `device-pairing` |
| Proxy pairing only: an accepted device token with an `Origin` header | 403 |
| The principal's request rate and requests in flight | 429 |
| A body-read permit: 4 per principal, 16 server-wide | 503 |
| The body, counted while read | 413 over the cap, 408 past the read deadline |
| JSON depth, then the JSON-RPC envelope | -32602, -32700, -32600 |

**Headers.**
- `A2A-Version: 1.0` is required on every request; anything else is -32009.
- `A2A-Extensions` is echoed when the request lists the A2UI extension. Activation is optional (RFC-0004 B.3).
- The caller's catalogs are read from `message.metadata.a2uiRendererCapabilities`: the registered, non-supplemental ids among its first 16 advertised ids.
- Bring-your-own-key: `X-AnySDUI-Writer-Key` (16–512 visible ASCII characters), with the writer (`gemini`, `claude` or `openai`) in `X-AnySDUI-Writer`.
  - These headers are accepted in BEARER mode over a secure transport only. The key is never read from message content, and never stored or logged.
  - `X-AnySDUI-Writer` is required with a key: there is no default writer for a caller's key, and a key without it is malformed.
  - In DEV_LOOPBACK, or when malformed, they are -32602.

**Methods.**

| Method | Answer |
|---|---|
| `SendMessage` | The finished `Task`, as JSON |
| `SendStreamingMessage` | SSE, in order: the `Task` snapshot at `SUBMITTED`; `statusUpdate` `WORKING`; one `artifactUpdate` per A2UI message (`data` an array of one message, `metadata.mimeType` and `mediaType` both `application/a2ui+json`); then a terminal `statusUpdate` whose message carries the agent's text |
| `SubscribeToTask` | SSE: the task's snapshot, then its remaining events. -32004 on a terminal task |
| `GetTask` | The snapshot, with the newest `historyLength` history messages |
| `CancelTask` | The `CANCELED` task. -32002 on a terminal task. A server-key model call already under way runs to its end, so its spend is recorded; until then the context stays busy (-32004) and the call keeps its model permit |
| `GetExtendedAgentCard` | -32004 |
| Push-notification config methods | -32003 |
| `ListTasks` | The caller's own tasks, newest status first, with the filters `contextId`, `status` and `statusTimestampAfter` (greater than or equal, RFC 3339), an opaque `pageToken`, and `nextPageToken` `""` on the last page. -32602 for a `pageSize` outside 1..100, a bad `pageToken` or a bad timestamp |
| Any other method | -32601 |

A2A-specific errors (-32001 to -32009) carry `error.data: [{"@type": "type.googleapis.com/google.rpc.ErrorInfo", "reason": "TASK_NOT_FOUND", "domain": "a2a-protocol.org"}]`, with the reason named after the error ([a2a-1.0] §5.4, §9.5) and no `metadata`, so nothing from the caller is echoed.

Another principal's task answers exactly as an unknown one does (-32001). An idle SSE stream gets a keepalive comment every 15 s.

**Parts and turns.**
- A message may carry text parts and A2UI data parts. Any other part is -32005 and is never dereferenced.
- A context's first text turn binds it. `counter` or `form` (trimmed, any case) starts that demo scenario and needs `compose-material3` among the caller's catalogs. Any other text runs the AI layout pipeline, which draws surface `a2a_layout`.
- A turn offers A2UI only when its capabilities say so. The server takes the first `a2uiRendererCapabilities` entry that has a `"1.0"` object, from `message.metadata` and then from the `metadata` of each A2UI data part in part order, and an entry keyed for another version is skipped. The turn offers A2UI when that entry names a catalog the server registers (`X-A2A-Extensions` alone offers no catalogs). Otherwise the message's A2UI inputs (actions, function calls) are not run, no scenario state changes, and the reply is text only: no A2UI part.
- Actions go to the bound scenario. A `callAgentFunction` gets an `agentFunctionResponse` failure `INVALID_FUNCTION_CALL`. Only user text reaches a prompt; data models, action context and `userMessage` never do.
- An unknown or foreign `contextId`, or one whose context has expired or been evicted, starts a new context. A `taskId` that is unknown or foreign is -32001, and the caller's own is -32004, because there is no `INPUT_REQUIRED` state. A second turn while one runs in the context is -32004. A turn is over when its terminal status is sent, so the context's next message may follow at once; a cancelled turn is over only when its work has ended (see `CancelTask` above).
- The terminal state is:
  - `COMPLETED`;
  - `REJECTED` when AI access is denied (AI off, rate, daily budget, busy, off-topic, or the local writer with a BYOK key);
  - `FAILED` when the pipeline fails, an outgoing message fails the emission gate, the turn times out, or the turn's work dies with an internal error;
  - `CANCELED`.

**Emission gate.** Every outgoing A2UI message passes one gate:
1. A `createSurface` with inline components is split into `createSurface` plus `updateComponents`.
2. At most 200 components.
3. At most 256 KiB.
4. The task's artifacts stay within 1 MiB in all.
5. STRICT validation against the registered catalogs.
6. No duplicate component id, no id that is not an identifier, and no component whose JSON nests past 50 levels counted from the message ([Ingress integrity](messages.md#ingress-integrity), `strictMessageErrors`).

A message that fails ends the turn `FAILED` with a fixed text, and nothing more is sent in that turn.

**What a layout turn guarantees before the gate.** The agent sends the whole canvas in every layout turn, so the pipeline checks it as a STRICT validating renderer would (`PipelineRequest.strictRelay`, on by default). Every component must be reachable from the root the renderer holds: the component with id `root`, else the first component of the first layout. That root must stay on the canvas. No child reference may dangle or form a cycle. A fault goes to the writer as a repair error, as catalog errors do. When the repair rounds run out, the turn ends `FAILED` with the same fixed text as a gate refusal, and no A2UI is sent; this now holds for every validation or patch failure of the pipeline.

A turn the pipeline routes to a new layout on a context that already has the layout surface sends `deleteSurface`, then `createSurface` and `updateComponents`. A renderer without a `root` component keeps the first component it was sent as the surface's root, so a new tree sent as a bare `updateComponents` would be unreachable from it. If the gate then refuses the `createSurface` (the task's artifact cap), the caller has no layout surface until its next layout turn, which creates it again from the canvas the agent kept.

In an edit turn, removing a component also removes the components it named that nothing else names, and theirs in turn (`LayoutPatch.apply`). "Names" is the renderer's reachability edge: any string value, at any depth, equal to a component's id, so a child a tab shows stays. The canvas's root is never removed this way, and a first-component root stays the first component even when a patch removes and re-adds it.

**Bounds.** The values are `A2aServerLimits` (`server/src/main/kotlin/dev/fediim/anysdui/server/a2a/A2aServerConfig.kt`); the RFC's ingress rules are B.6 and B.8. The ones a caller meets:

| Bound | Value | Over it |
|---|---|---|
| Request body | 1 MiB, read within 30 s | 413, 408 |
| Requests per principal | 10 per second, 8 in flight | 429 |
| Body reads at once | 4 per principal, 16 in all | 503 |
| Open streams per principal | 4 | -32602 |
| JSON depth; parts per message and A2UI messages per turn | 32; 64 | -32602 |
| Text per turn; one inbound A2UI message; `messageId` | 8 KiB; 256 KiB; 128 characters | -32602 |
| JSON-RPC `id`, string or number | 128 characters | -32600 |
| Tasks and contexts | 32 per principal, 1000 in all, kept 15 minutes after their last turn | the oldest finished entry is evicted, else -32602 |
| `ListTasks` page | 20 tasks (`maxListPageSize`), 4 with `includeArtifacts: true` (`maxListPageSizeWithArtifacts`); a larger `pageSize` is clamped, and the answer's `pageSize` is the size used. With `includeArtifacts: true` a task without artifacts carries `artifacts: []` (§3.1.4), unlike `GetTask` and `SendMessage`, which leave the key out | clamped |
| Task history | 20 messages and 64 KiB, oldest first out; a larger message is not kept | dropped from history |
| Server-key model calls at once | 1 per principal, 2 in all | `REJECTED` (busy) |
| A lagging stream subscriber | 64 buffered events | its stream is closed; re-subscribe for a snapshot |
| A connection with no traffic either way | the longest AI turn + 30 s, 330 s by default (`connectionIdleTimeout`, Main.kt; every connection on the server) | closed |


### LAN pairing listener

With `LAN_PAIRING=true` (server configuration, RFC-0015 §3.1) the server opens a second listener on one private IPv4 address and `LAN_PAIRING_PORT`. It is its own engine: no route or plugin of the main server is installed on it, so every main route (`/playground/ws`, images, models, and `/a2a/` with the slash) answers 404 there. Its `POST /a2a` and `GET /a2ui` are its own routes for device tokens only.

| Step | Rejection |
|---|---|
| TLS only, with the server's own EC P-256 key; phones check the key's pin, not the certificate | plain http gets no HTTP answer |
| HTTP/1.1 only; `h2` is never chosen over ALPN | — |
| Every handler first checks the connection's local port and scheme: the LAN port over https | 404 |
| Any `Origin` header, so no browser page can drive a LAN route; no CORS header is ever sent | 403 |

Routes: `GET /.well-known/agent-card.json`, `POST /pair/redeem`, `POST /pair/redeem/wait`, `POST /a2a` and `GET /a2ui` (LAN pairing). The card is its own: interface URL `LAN_PAIRING_ORIGIN` plus `/a2a`, never built from `Host`; no `screen-library` skill; the extended card off. The two pairing routes are unauthenticated: each reads at most 1 KB of body within 10 s, from their own pool of 4 body reads (503 when it is taken), releases the read before `/wait` holds (at most 25 s), and refuses an unknown ticket or token from memory. The LAN `POST /a2a` (RFC-0015 K8) accepts only a paired device's token (`Authorization: Bearer asd_…`); a static `A2A_BEARER_TOKENS` token is refused there, and with LAN pairing the main `/a2a` refuses device tokens. Its admission order:

1. The local port and scheme, then no `Origin` header, as above.
2. 503 while the server's shared A2A state is not ready; 404 when no pairing mode is set, so there is no device branch.
3. Exactly one `Authorization: Bearer` header holding `asd_` and 43 base64url characters; otherwise 401.
4. 503 until the pairing hash sets have loaded once.
5. The token's SHA-256 must be in the in-memory set of live device tokens; an unknown token is refused with no database read (401).
6. The device row decides: expiry (the earlier of `expires_at` and creation plus the current `PAIRING_TOKEN_DAYS`), revoked, pairing mode, the issuing static token still configured, and the LAN key's pin unchanged; a token never used within 5 minutes of approval is refused and revoked. Any of these is 401; a database outage is 503, never 401.
7. Refusals (401) are counted per source after the lookup; over `AUTH_REFUSALS_PER_MINUTE` the answer is 429. A valid token is never refused for its source.
8. Then the main `/a2a` admission from the rate step on (per-principal rate, in-flight and read limits).

Both listeners' `/a2a` draw on one body-read pool (the "Body reads at once" bound above), never on a second one; devices together may hold at most half of it, and one server-key model call fewer than the server-wide total at once (one by default). Statuses: 401 with `WWW-Authenticate: Bearer realm="anysdui-a2a", error="invalid_token"` (without `error` when no header was sent), 429 and 503 as above, each with `Connection: close`.

The LAN `GET /a2ui` (WebSocket; RFC-0015 §7) is admitted before the upgrade: the local port and scheme, then no `Origin` header, as above; 503 while the shared state is not ready; 404 without a pairing mode or playground; 400 unless the query is exactly `scenario=playground` (a pairing code or share-link grant is never accepted there); then steps 3 to 7 above, with the same statuses and `WWW-Authenticate`. The room comes only from the issuer's binding (device sessions).

### Proxy pairing routes

With `PROXY_PAIRING=true` (server configuration, RFC-0015 §10.3) the server sits behind an identity proxy, and the operator bypasses the proxy for exactly `/device/`, `/.well-known/agent-card.json`, `/a2a` and `/a2a/`. There is no second listener.

- **Request targets.** Before routing, on every path of the server, a request whose raw path is not already normalised gets 400: a `.` or `..` segment, `%2e`, `%2f` or `%5c` in any case, `\`, `//` or `;`. A proxy that matches a bypass on the raw path therefore never hands the server a target that its router would resolve to a route behind the proxy.
- **`POST /device/pair/redeem` and `POST /device/pair/redeem/wait`** (unauthenticated): an `Origin` header gets 403; a request that did not arrive over TLS (direct https, or `X-Forwarded-Proto: https` with `AI_TRUSTED_PROXY=true`) gets 403. Each then reads at most 1 KB of body within 10 s from the pairing routes' own pool of 4 body reads (503 when it is taken), and `/wait` holds at most 25 s, one call per token hash (409 for a second). A refused ticket or token is 401, or 503 before the pairing hash sets have loaded, never 429: every phone behind the proxy shares its source address. Any other path under `/device/` is 404.
- **`POST /a2a`** takes device tokens after the static tokens, as in the admission table above.

---

