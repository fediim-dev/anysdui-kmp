# 1. Handshake Phase (Custom Transport Binding)

> [!NOTE]
> The `hello` and `helloAck` messages below are a **custom WebSocket transport binding, not part of the A2UI v1.0 standard**. In full A2UI v1.0, capability negotiation occurs via transport metadata (`agent_capabilities.json` / `renderer_capabilities.json` over A2A, MCP, or custom transports) rather than in-band payload messages.

## Client Hello
The client initiates the WebSocket session with its renderer capabilities in the A2UI v1.0 shape (`renderer_capabilities.json`), optional asset format preferences and an optional platform hint:
```json
{
  "type": "hello",
  "a2uiRendererCapabilities": {
    "1.0": {
      "supportedCatalogIds": ["urn:anysdui:compose-material3:1.12.0-alpha03", "urn:anysdui:compose-3d:1.0.0"]
    }
  },
  "assetFormats": ["usdz", "glb"],
  "anysduiPlatform": "desktop"
}
```
- `a2uiRendererCapabilities`: (Required) The v1.0 capabilities object, keyed by protocol version. The `1.0` entry's `supportedCatalogIds` (required) lists the catalog IDs the client supports. `inlineCatalogs` is accepted and ignored.
- `assetFormats`: (Optional) String array of 3D/media format preferences in priority order (e.g. `["usdz"]` on iOS, or `["glb"]` on Android/Web/Desktop). An AnySDUI extension, so it stays a top-level sibling of the capabilities object. When absent or empty, the server defaults to `"glb"`.
- `anysduiPlatform`: (Optional) The renderer platform, one of `android`, `ios`, `desktop` or `web`. An AnySDUI extension, so it stays a top-level sibling of the capabilities object. `WebSocketTransport` sends the platform it was compiled for (`detectedAnysduiPlatform()` in `anysdui-runtime`) by default, to every server it connects to; pass `platform = AnysduiPlatform.IOS` (any value) to send another, or `platform = null` to send no key. The server treats it as an untrusted hint: any other value counts as no platform and is never answered with `helloErr` ([agent SDK](../../agent-sdk/index.md)).

The server parses the frame with `parseHello` (`server/.../HelloFrame.kt`), which never throws on untrusted input (C6). It rejects, with `helloErr` and close code 4000:
- the flat pre-1.0 shape (a top-level `a2uiVersion` or `supportedCatalogIds`), even beside valid capabilities: there is no transition window;
- a missing or non-object `a2uiRendererCapabilities`;
- capabilities without a `1.0` entry, for example `{"v2.0": {...}}` ("Unsupported protocol version");
- a `supportedCatalogIds` or `assetFormats` that is not an array of strings.

## Server Acknowledge / Rejection
If the client advertises all catalog IDs required by the active scenario (or default catalog), the server confirms with `helloAck`:
```json
{
  "type": "helloAck",
  "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03"
}
```

If the `hello` is rejected (above) or the client is missing required catalogs, the server sends a `helloErr` frame and closes the WebSocket with close code 4000:
```json
{
  "type": "helloErr",
  "message": "Missing required catalog IDs: [urn:...]. Advertised: [...]. Expected: [...]"
}
```

`WebSocketTransport` reports the `message` in its `Failed` state and does not reconnect; see [Reconnection & Circuit Breaker](transport-security.md#reconnection-circuit-breaker).

---

