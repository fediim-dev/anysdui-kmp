package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.catalog.checkedValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog

internal class AgentValidatorSharedState(
    val validator: CompositeCatalogValidator,
    val checker: SduiValidator,
    val linter: SurfaceLinter,
    val catalogsById: Map<String, RcCatalog>,
    val limits: AgentLimits,
)

internal fun buildAgentValidatorState(
    catalogs: List<RcCatalog>,
    limits: AgentLimits,
    treeValidator: SduiValidator?,
): AgentValidatorSharedState {
    if (catalogs.isEmpty()) throw A2uiCatalogException("A validator needs at least one catalog.")
    val validators = catalogs.map { checkedValidator(it, limits) }
    val composite =
        try {
            CompositeCatalogValidator(validators)
        } catch (_: IllegalArgumentException) {
            throw A2uiCatalogException(
                "The catalogs cannot be validated together: two have the same catalog id, one has a blank catalog id, or one is not for protocol 1.0."
            )
        }
    return AgentValidatorSharedState(
        validator = composite,
        checker = treeValidator ?: composite,
        linter = SurfaceLinter(composite.validators, limits),
        catalogsById = catalogs.associateBy { it.catalogId },
        limits = limits,
    )
}
