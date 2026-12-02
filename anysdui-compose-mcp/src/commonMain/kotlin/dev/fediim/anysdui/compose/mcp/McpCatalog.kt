package dev.fediim.anysdui.compose.mcp

import dev.fediim.anysdui.annotations.SduiCatalog

/**
 * Catalog identity of the A2UI v1.0 MCP catalog: the `McpApp` component and the `callMcpTool`,
 * `transformData`, `updateDataModel`, `split` and `regexCapture` functions. `split`, `regexCapture`
 * and `updateDataModel` run locally once the host calls [registerMcpDataFunctions]; `callMcpTool`
 * and `transformData` are not implemented, so a bound call routes to the agent.
 *
 * [Invariant] The id is upstream's URL verbatim, and `McpApp` and the functions equal upstream's
 * (`McpCatalogSchemaTest`); do not add a property upstream does not declare.
 */
@SduiCatalog(catalogId = "https://a2ui.org/specification/v1_0/catalogs/mcp/catalog.json")
object McpCatalog
