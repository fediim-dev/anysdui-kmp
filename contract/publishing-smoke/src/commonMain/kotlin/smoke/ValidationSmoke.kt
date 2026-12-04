package smoke

import dev.fediim.anysdui.validation.CatalogValidator

// Compiles only if the published dev.fediim:anysdui-validation resolves for this target and its
// public API is
// usable from a consumer build (RFC-0009). That none of its publications lists Compose or Ktor is
// checked in
// verify-publication.sh: the foundation catalog already brings both here.
internal fun catalogValidator(catalogJson: String): CatalogValidator =
    CatalogValidator.fromJsonString(catalogJson)
