package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonObject

@AnysduiInternalApi
const val BASIC_CATALOG_ID = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"

/**
 * The A2UI v1.0 basic catalog as typed declarations ([BASIC_COMPONENTS], [BASIC_FUNCTIONS]).
 *
 * [Invariant] [catalogSchema] is structurally equal to upstream's validation schema of the basic
 * catalog at the pin in `contract/a2ui/PROVENANCE.md` (`validationSchema` of the published v1
 * catalog): arrays in upstream's order, key order unspecified. [Invariant] It is a schema document,
 * not a catalog definition a `CatalogValidator` loads; the runtime validates basic surfaces against
 * the published catalog, never against this document.
 */
@AnysduiInternalApi
object TypedBasicCatalog {
    /** Builds the document anew on each call; no I/O. */
    fun catalogSchema(): JsonObject =
        catalogSchema(BASIC_CATALOG_ID, BASIC_COMPONENTS, BASIC_FUNCTIONS)
}

/** The catalog-level keys of the v1.0 basic catalog that are not component or function shapes. */
internal val BASIC_META =
    CatalogMeta("1.0", BASIC_INSTRUCTIONS, BASIC_COMPONENT_DESCRIPTIONS, BASIC_FUNCTION_INFO)
