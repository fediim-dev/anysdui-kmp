package dev.fediim.anysdui.agent.guide

import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonObject

// The agent-side Kotlin block of docs/guides/catalog/manual-catalog.md, compiled here (the agent
// SDK never depends on the runtime, so it cannot sit next to the client blocks).
// ManualCatalogGuideTest fails when a block of the guide is not in this file or in
// ManualCatalogGuideSnippets.kt line for line, so edit both together.

// document is CodeFirstCatalog.document, sent or stored as JSON text.
fun agentCatalog(document: JsonObject): RcCatalog = InMemoryCatalogProvider(document).load()
