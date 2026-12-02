package dev.fediim.anysdui.runtime.search

/**
 * Ranked retrieval of a catalog's components for a free-text request, to shortlist what a layout
 * model is shown.
 *
 * Implementations hold their index in memory and do no I/O. [Recipe] Shortlist for an on-device
 * model
 *
 * ```
 * val catalog = RcCatalog.fromJson(Json.parseToJsonElement(bundledCatalogText).jsonObject)
 * val search: CatalogComponentSearch = LexicalComponentSearch(listOf(catalog))
 * val shortlist = search.search("login form with email and password", catalog.catalogId)
 * // prompt = the component index + the full detail of `shortlist` only
 * ```
 */
public interface CatalogComponentSearch {
    /**
     * Names of the components of [catalogId] that match [query], best first, at most [limit]; empty
     * when nothing matches. `IllegalArgumentException` on a catalog that was not indexed or a
     * [limit] under 1.
     */
    public fun search(query: String, catalogId: String, limit: Int = 8): List<String>
}
