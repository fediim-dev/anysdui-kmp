# Module Context: anysdui-compose-mcp
Opt-in MCP app catalog.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
fun dev.fediim.anysdui.compose.mcp.McpApp — Renders a sandboxed Model Context Protocol application using double-iframe isolation. (anysdui-compose-mcp/src/commonMain/kotlin/dev/fediim/anysdui/compose/mcp/McpApp.kt:63-65)
object dev.fediim.anysdui.compose.mcp.McpCatalog — Catalog identity of the A2UI v1.0 MCP catalog: the `McpApp` component and the `callMcpTool`, `transformData`, `updateDataModel`, `split` and `regexCapture` functions. (anysdui-compose-mcp/src/commonMain/kotlin/dev/fediim/anysdui/compose/mcp/McpCatalog.kt:15)
fun dev.fediim.anysdui.compose.mcp.registerMcpDataFunctions — Registers the MCP catalog's `split`, `regexCapture` and `updateDataModel` on this registry, so a host runs them locally instead of sending the call to the agent; `transformData` and `callMcpTool` still route to the agent. (anysdui-compose-mcp/src/commonMain/kotlin/dev/fediim/anysdui/compose/mcp/McpDataFunctions.kt:38-51)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.mcp

import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.FunctionRegistry
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The application talks to the host over the MCP Apps JSON-RPC bridge; tool calls it is allowed to make are dispatched as A2UI actions.
 * 
 *  The page runs in a sandbox that blocks every network request unless `csp` lists the origin, and a
 *  platform without a web view (Desktop JVM) draws a labelled placeholder instead. A property over
 *  its bound refuses the component: the app does not run with a policy different from the one sent.
 * 
 *  an action with the tool arguments as a literal context. [Invariant] The app reads and writes the
 *  data model only at the paths in `data.paths`.
 * 
 *  @param htmlContent The HTML content of the app, rendered via srcdoc inside the sandbox. A value
 *    prefixed with `url_encoded:` is decoded with decodeURIComponent before rendering. Required; the
 *    type is nullable only because the generated renderer passes every JsonElement as nullable.
 *  @param title The title of the app, used as the accessible title of the frame.
 *  @param allowedTools The names of the MCP tools the app is allowed to call.
 *  @param allowedFunctions A map of authorized host client function names to JSON Schemas; only an
 *    empty schema is accepted.
 *  @param data Data binding configuration: reserved keys `toolInput`, `toolResult` and
 *    `modelContext` map to the MCP Apps messages.
 *  @param csp Per-resource Content Security Policy domain allowlists.
 *  @param permissions Browser capability permissions delegated to the inner sandboxed iframe.
 */
// [Invariant] A `tools/call` the app sends reaches the agent only for a name in `allowedTools`, as
fun McpApp(htmlContent: JsonElement?, title: JsonElement?, allowedTools: JsonArray?, allowedFunctions: JsonObject?, data: JsonObject?, csp: JsonObject?, permissions: JsonObject?): Unit

/**
 * `split`, `regexCapture` and `updateDataModel` run locally once the host calls [registerMcpDataFunctions]; `callMcpTool` and `transformData` are not implemented, so a bound call routes to the agent.
 * 
 *  (`McpCatalogSchemaTest`); do not add a property upstream does not declare.
 */
// [Invariant] The id is upstream's URL verbatim, and `McpApp` and the functions equal upstream's
object McpCatalog {
    // [Invariant] The id is upstream's URL verbatim, and `McpApp` and the functions equal upstream's
    constructor()
}

/**
 * and an outbound argument. `updateDataModel` runs only from a user-activated action and writes
 *  through the action's scope. Every bound is in `contract/DEVIATIONS.md` §8. Returns this registry.
 *  Throws [IllegalArgumentException] if a name is already an expression function of the renderer.
 */
// [Invariant] `split` and `regexCapture` are expression functions: they run in a binding, an action
fun FunctionRegistry<SurfaceHost>.registerMcpDataFunctions(): FunctionRegistry<SurfaceHost>

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
