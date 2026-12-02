package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.toValidator

/**
 * Resolves a list of [CatalogRegistration]s into an effective [CatalogRenderer].
 *
 * Single element collapses directly to [CatalogRegistration.renderer]; multiple elements wrap in a
 * [CompositeCatalogRenderer] preserving registration order.
 *
 * @throws IllegalArgumentException if [registrations] is empty.
 */
public fun CatalogRegistration.Companion.toRenderer(
    registrations: List<CatalogRegistration<CatalogRenderer>>
): CatalogRenderer {
    require(registrations.isNotEmpty()) { "registrations must not be empty" }
    return resolveRenderer(registrations.map { it.renderer })
}

/**
 * Derives both the effective [CatalogRenderer] and [SduiValidator] from a single ordered
 * registration list.
 *
 * Guarantees `compositeRenderer.supportedCatalogIds == compositeValidator.supportedCatalogIds`.
 *
 * @throws IllegalArgumentException if [registrations] is empty.
 */
public fun CatalogRegistration.Companion.toPair(
    registrations: List<CatalogRegistration<CatalogRenderer>>
): Pair<CatalogRenderer, SduiValidator> {
    return toRenderer(registrations) to toValidator(registrations)
}

/**
 * Derives the effective [CatalogRenderer] from this ordered registration list.
 *
 * @throws IllegalArgumentException if registrations list is empty.
 */
public fun List<CatalogRegistration<CatalogRenderer>>.toRenderer(): CatalogRenderer =
    CatalogRegistration.toRenderer(this)

/**
 * Derives both the effective [CatalogRenderer] and [SduiValidator] from this ordered registration
 * list.
 *
 * @throws IllegalArgumentException if registrations list is empty.
 */
public fun List<CatalogRegistration<CatalogRenderer>>.toPair():
    Pair<CatalogRenderer, SduiValidator> = CatalogRegistration.toPair(this)
