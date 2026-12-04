package dev.fediim.anysdui.validation

/**
 * What a [CatalogRegistration] reads of a renderer: which catalogs it serves. The runtime's
 * `CatalogRenderer` is one; a host that validates without drawing can register any other.
 */
interface CatalogIdentity {
    /**
     * The catalog id this side serves (for example "urn:anysdui:compose-material3:1.12.0-alpha03").
     */
    val catalogId: String

    /**
     * Every catalog id served, in registration order; a single-catalog identity serves [catalogId]
     * only.
     */
    val supportedCatalogIds: List<String>
        get() = listOf(catalogId)
}

/**
 * Binds a renderer [R] and a [CatalogValidator] for a single catalog so both sides hold the same
 * catalogs.
 *
 * An ordered list of [CatalogRegistration] instances is the single source of truth for the catalogs
 * a host validates and renders, making divergence unrepresentable. Both composites resolve each
 * node by `catalogId` (RFC-0004 A.4), so the order no longer decides which catalog serves a name;
 * [checkPrecedence] still requires the two id lists to match. [Invariant] renderer.catalogId ==
 * validator.catalogId. [Anti-Pattern] Do not instantiate CompositeCatalogRenderer and
 * CompositeCatalogValidator with separate lists; use CatalogRegistration. [Invariant] Covariant in
 * [R]: a list of registrations of different renderer classes is a list of
 * `CatalogRegistration<CatalogRenderer>`, which is what the runtime's `toRenderer` and `toPair`
 * take. [Recipe] Bind multiple catalogs:
 * ```
 * val (renderer, validator) = listOf(
 *     CatalogRegistration(foundationRenderer, foundationValidator),
 *     CatalogRegistration(customRenderer, customValidator)
 * ).toPair() // `toPair` and `toRenderer` are in anysdui-runtime; `toValidator` is here
 * ```
 *
 * @throws IllegalArgumentException if [renderer] and [validator] catalog IDs differ.
 */
data class CatalogRegistration<out R : CatalogIdentity>(
    val renderer: R,
    val validator: CatalogValidator,
) {
    init {
        require(renderer.catalogId == validator.catalogId) {
            "CatalogRegistration catalogId mismatch: renderer has '${renderer.catalogId}' but validator has '${validator.catalogId}'"
        }
    }

    val catalogId: String
        get() = renderer.catalogId

    companion object {
        /**
         * Resolves a list of [CatalogRegistration]s into an effective [SduiValidator].
         *
         * Single element collapses directly to [CatalogRegistration.validator]; multiple elements
         * wrap in a [CompositeCatalogValidator] preserving registration order.
         *
         * A registration whose catalog declares another protocol version than `1.0` is not held by
         * the composite (see [CompositeCatalogValidator.otherVersions]), not refused.
         *
         * @throws IllegalArgumentException if [registrations] is empty, or, for two or more, if the
         *   [CompositeCatalogValidator] refuses them because a `catalogId` is blank or two are
         *   equal.
         */
        fun toValidator(registrations: List<CatalogRegistration<*>>): SduiValidator {
            require(registrations.isNotEmpty()) { "registrations must not be empty" }
            val validators = registrations.map { it.validator }
            return if (validators.size == 1) validators.first()
            else CompositeCatalogValidator(validators)
        }

        /**
         * Verifies that [renderer] and [validator] hold the same catalog ids in the same order; a
         * no-op when [validator] is null.
         *
         * @throws IllegalArgumentException if the ordered catalog id lists differ.
         */
        fun checkPrecedence(renderer: CatalogIdentity, validator: SduiValidator?) {
            if (validator == null) return
            val rendererCatalogIds = renderer.supportedCatalogIds
            val validatorCatalogIds = validator.supportedCatalogIds
            if (rendererCatalogIds.size > 1 || validatorCatalogIds.size > 1) {
                require(rendererCatalogIds == validatorCatalogIds) {
                    "Catalog precedence mismatch: renderer has $rendererCatalogIds but validator has $validatorCatalogIds"
                }
            }
        }
    }
}

/**
 * Derives the effective [SduiValidator] from this ordered registration list.
 *
 * @throws IllegalArgumentException if registrations list is empty, or, for two or more, if a
 *   `catalogId` is blank or two are equal.
 */
fun List<CatalogRegistration<*>>.toValidator(): SduiValidator =
    CatalogRegistration.toValidator(this)
