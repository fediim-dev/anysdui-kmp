package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * Keeps only the components named in the allow-list, in the catalog's own order.
 *
 * The allow-list is read literally: an empty one keeps no component, and a name the catalog does
 * not declare is ignored. Functions, theme, definitions, catalog metadata and identity are
 * unchanged.
 */
class ComponentPruningTransformer(allowedComponents: Collection<String>) : CatalogTransformer {
    private val allowed = allowedComponents.toSet()

    override fun transform(catalog: RcCatalog): RcCatalog =
        RcCatalog(
            catalog.catalogId,
            catalog.protocolVersion,
            catalog.components.filterKeys { it in allowed },
            catalog.functions,
            catalog.theme,
            catalog.definitions,
            catalog.instructions,
            schemaId = catalog.schemaId,
            metadata = catalog.metadata,
        )
}

/**
 * Keeps only the functions named in the allow-list, in the catalog's own order.
 *
 * The allow-list is read literally: an empty one keeps no function, and a name the catalog does not
 * declare is ignored. Components, theme, definitions, catalog metadata and identity are unchanged.
 */
class FunctionPruningTransformer(allowedFunctions: Collection<String>) : CatalogTransformer {
    private val allowed = allowedFunctions.toSet()

    override fun transform(catalog: RcCatalog): RcCatalog =
        RcCatalog(
            catalog.catalogId,
            catalog.protocolVersion,
            catalog.components,
            catalog.functions.filterKeys { it in allowed },
            catalog.theme,
            catalog.definitions,
            catalog.instructions,
            schemaId = catalog.schemaId,
            metadata = catalog.metadata,
        )
}
