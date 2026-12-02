package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * A rule applied to a catalog before it is shown to the model and used for validation, such as
 * pruning to an allow-list.
 *
 * [Invariant] Returns a new catalog and leaves its argument unchanged, so one registered catalog
 * can serve several configurations. [Anti-Pattern] Do not build the result from untrusted input: a
 * catalog made through the [RcCatalog] constructor has skipped the checks `RcCatalog.fromJson`
 * makes.
 */
fun interface CatalogTransformer {
    fun transform(catalog: RcCatalog): RcCatalog
}
