# Security Policy

## Supported Versions

Security fixes and advisories apply to the following releases of the AnySDUI Kotlin Multiplatform SDK (`fediim-dev/anysdui-kmp`):

| Version | Supported |
|---|---|
| `1.0.0-alpha03` and newer (`1.0.0-alpha03+`) | Yes |
| `< 1.0.0-alpha03` (pre-public snapshots) | No |

## Reporting a Vulnerability

**Please do not report security vulnerabilities through public GitHub issues, discussions, or pull requests.**

Report potential vulnerabilities privately through one of these channels:

1. **GitHub Security Advisories (Preferred):**
   Submit a private advisory at `https://github.com/fediim-dev/anysdui-kmp/security/advisories/new`.
2. **Email:**
   Send an encrypted or plain-text report to **`hello@anysdui.dev`** with the subject prefix `[SECURITY]`.

### What to Include

- Affected module(s) and version (`anysdui-protocol`, `anysdui-validation`, `anysdui-runtime`, `anysdui-transport-ktor`, `anysdui-a2a`, Compose catalogs, etc.)
- Target platform(s) (`Android`, `iOS`, `Desktop JVM`, `Web/WasmJs`, `Web/JS`)
- Step-by-step reproduction instructions, minimal A2UI JSON payload, or proof-of-concept
- Potential security impact and any suggested remediation

We aim to acknowledge reports within **3 business days**, provide an initial triage assessment within **7 days**, and coordinate public disclosure after a fix is available.

## Wire & Validation Security Boundaries

AnySDUI renders UI driven by remote AI agents and network streams. By design, **every agent- and network-supplied A2UI payload is treated as untrusted input**. Core defensive controls enforced in the SDK include:

### 1. Ingress Validation (`ValidationMode.STRICT`)
- Incoming `createSurface`, `updateComponents`, `updateDataModel`, `catalogId`, bindings, checks, and actions are validated against the registered catalog schema in `ValidationMode.STRICT` before mutating surface state or rendering. `SurfaceHost` defaults to `ValidationMode.STRICT` and `SurfaceHostLimits.DEFAULT`. Schema checks need `registrations` or `validator`; with neither, STRICT checks integrity only (identifier ids, RFC 6901 paths, rootless refusal, duplicate or missing surface, limits). `ValidationMode.LENIENT` and `SurfaceHostLimits()` are explicit opt-ins, unsafe for untrusted agents.
- Malformed or non-conforming component batches are rejected atomically (`SurfaceHost.apply`), leaving prior surface state unchanged and emitting bounded error diagnostics (`MAX_ECHOED_CHARS = 64`, `MAX_ECHOED_CYCLE_IDS = 8`).

### 2. JSON Depth & Recursion Caps
- **Pre-decode JSON depth guard (`JsonDepthGuard.exceedsJsonDepth`):** Scans wire text and decoded JSON trees iteratively with an explicit limit of `MAX_JSON_DEPTH = 64` before recursive processing, preventing call-stack overflow across JVM and Kotlin/Native targets.
- **Component nesting & cycle rejection (`ComponentIntegrity` / `ValidationLimits`):** Rejects component reference cycles (`ComponentIntegrity.graphErrors`) and enforces `MAX_COMPONENT_NESTING_DEPTH = 50`, JSON depth counted from the message (`RECURSION_LIMIT_EXCEEDED`).
- **Data model depth (`DataModel.MAX_TREE_DEPTH = 50`):** Refuses RFC 6901 JSON Pointer paths and nested mutations deeper than 50 levels.

### 3. Catalog Allowlisting & Isolation
- Every component and function invocation resolves strictly by explicit `catalogId` (component-level `catalogId` or `createSurface.catalogId`) via `CatalogValidator` / `CompositeCatalogValidator` and `CompositeCatalogRenderer`.
- There is no cross-catalog name fallback: unheld or mismatched `catalogId` values fail closed with `CATALOG_ERROR` (`Catalog not found`).

### 4. ReDoS-Safe Checks & Bounded Expression Evaluation
- **Regex (`SafeRegex`):** Pattern checks run on a pure common-Kotlin linear engine rather than platform regex engines, enforcing `MAX_PATTERN_CODE_POINTS = 256`, `MAX_INPUT_CODE_POINTS = 4096`, `MAX_PROGRAM_WEIGHT = 8192`, `MAX_STEPS = 1L shl 26`, and statically rejecting nested quantifiers, overlapping alternations, and adjacent overlapping atoms.
- **Expression evaluation (`ExpressionEvaluator`):** Caps expression length (`10_000` chars), function call depth (`25`, template calls included; a JSON chain meets the global depth of 50 first), array nesting depth (`32`), output length (`64_000` chars), and evaluation steps (`1_000`).

### 5. URL Hand-Off, 3D Model Sources & Network Transport Bounds
- **`openUrl` hand-off (`urlHandOffHost`):** Permits only absolute `http://` or `https://` URLs up to `8_192` printable ASCII characters, rejecting relative URLs, non-ASCII/punycode spoofing, backslashes, userinfo (`@`), and non-standard numeric/hex IP encodings.
- **3D model loading (`ModelSourcePolicy` in `anysdui-compose-3d` / `anysdui-runtime`):** Defaults to fail-closed: `LocalModelSourcePolicy` defaults to `ModelSourcePolicy()`, whose `allowedOrigins = emptySet()` refuses every model URL at render time until the host app allowlists its hosts, and `allowedSchemes` defaults to `https` only (add `http` for local development). Both `SurfaceHost` constructors also default `modelSourcePolicy` to `ModelSourcePolicy()`: the `registrations` constructor wraps its validator in `ModelSourceGuard` (ingress check plus model cap), while on the primary constructor it sets only the model cap, and ingress checking needs `validator = ModelSourceGuard(...)`. The host policy is not passed on to `LocalModelSourcePolicy`, so a host app provides both. `SurfaceHost(modelSourcePolicy = null)` opts out of the ingress check and its model cap; render-time refusal still applies. It enforces `allowedSchemes`, `maxBytes` (default `32 MiB` / `33_554_432` bytes), `maxConcurrentModels` (default `4`), and optional explicit `sizeManifest` verification.
- **A2A & WebSocket transports (`anysdui-a2a`, `anysdui-transport-ktor`):** `parseAgentUrl` enforces `https://` by default (`allowInsecureLoopback = false`); `WebSocketTransport` enforces bounded frame size (`1 MB` default), payload size (`256 KB` default), outbound channel capacity (`256`), and consecutive decode failures (`10`), alongside `SurfaceHostLimits.DEFAULT` (`200` components per surface, `16` surfaces, `256 KB` data model), which `SurfaceHostLimits.A2A` extends with a `10` repaints/sec cap.
- **Custom shader source (`shader` BrushRef with `source`, #1414):** Off by default; the source is drawn only when the host passes `SurfaceHost(allowCustomShaderSource = true)`, and otherwise the brush draws its `fallback` with one diagnostic. Validation and the renderer cap `source` at `8_192` characters and uniforms at `32`, and the compiled-effect cache is bounded (`64` effects). The caps do not bound the per-pixel cost of an accepted program, which can still slow or stall rendering. With the setting on, the platform shader compiler (Skia SkSL, Android AGSL) is reachable by the agent: a native fault in it cannot be caught and ends the process, and Android compiles each brush's program on the main thread with no cache.

## Host Application Responsibilities

The SDK cannot protect against misconfigured host integrations. Host applications remain responsible for:
- Configuring TLS certificate validation and HTTPS endpoints in production (do not enable `allowInsecureLoopback` outside local development).
- Protecting authentication credentials (`A2aCredentials`) and never forwarding untrusted secrets into `DataModel` or logs.
- Enforcing server-side authentication, authorization, and rate limiting on agent/transport endpoints.
- Enabling `SurfaceHost(allowCustomShaderSource = true)` only for a trusted agent: an accepted shader program runs on the device GPU.
- Auditing and allowlisting any external URLs or `ModelSourcePolicy` origins admitted by the host UI.
