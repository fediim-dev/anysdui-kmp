package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonObject

/**
 * Loads a catalog from a document the developer already holds in memory.
 *
 * [catalogId] and [protocolVersion] are each a default and an assertion (see [CatalogProvider]).
 * [Anti-Pattern] Do not pass a document received from a renderer: this provider bounds neither its
 * size nor its depth. Inline catalogs go through `resolveCatalogs`, which does.
 *
 * [Invariant] [load] keeps the document's `$id`. A `$ref` that points outside the document is
 * refused, as `RcCatalog.fromJson` does.
 */
class InMemoryCatalogProvider(
    private val catalog: JsonObject,
    private val protocolVersion: String? = null,
    private val catalogId: String? = null,
) : CatalogProvider {
    override fun load(): RcCatalog =
        loadCatalog(
            catalog,
            catalogId,
            protocolVersion,
            MAX_JSON_DEPTH,
            AgentLimits().maxEchoedValueChars,
        )
}
