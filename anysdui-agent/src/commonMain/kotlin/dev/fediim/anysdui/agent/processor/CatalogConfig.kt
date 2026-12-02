package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.catalog.CatalogTransformer
import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * One catalog an agent supports, with the transformers to apply to it before it is negotiated,
 * shown to the model and used for validation.
 */
class CatalogConfig(
    val catalog: RcCatalog,
    val transformers: List<CatalogTransformer> = emptyList(),
) {
    /** [catalog] after every transformer, applied in order. */
    val transformedCatalog: RcCatalog by lazy {
        transformers.fold(catalog) { current, rule -> rule.transform(current) }
    }
}
