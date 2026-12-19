package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonObject

/**
 * Deterministic, catalog- and ontology-driven pre-validation normalizer for AI-generated Nested
 * Structure IR and flat A2UI surfaces.
 *
 * Applies bounded, non-recursive cleanup before `STRICT` validation without weakening or bypassing
 * `CatalogValidator` or [AgentMessageValidator]: unwraps undeclared `properties` wrappers, remaps
 * body-slot aliases (`child`/`children`/`content`) and single-vs-list shapes, rescues common prop
 * aliases, normalizes Compose `modifier` ops, strips out-of-scope properties and modifier ops using
 * `ComponentOntology` (`x-scope` / `x-requiresScope`), strips remaining undeclared keys on closed
 * component schemas, drops un-coercible optional literal props and malformed optional modifier ops,
 * prunes unresolved primitive child IDs, injects ontology-driven `weight = 1` onto unweighted
 * flexible `Row` children, optionally synthesizes a `"root"` container wrapper for newly created
 * surfaces, and wraps deep non-scrollable vertical root stacks inside a catalog scrollable
 * container.
 *
 * [Invariant] Pure Kotlin Multiplatform, iterative (bounded by `MAX_JSON_DEPTH` and [limits]),
 * idempotent, never throws on valid JSON structures, leaves unknown components and inline
 * `JsonObject` children untouched for `STRICT` validation, and preserves `@path`, `@call`,
 * `@metadata`, `@accessibility`, `@checks`, `$bind`, and `$event` directives.
 *
 * reversible · confirm at the tag gate
 */
class SurfaceNormalizer(
    catalogs: List<RcCatalog>,
    private val limits: AgentLimits = AgentLimits(),
    extensionTypes: Map<String, JsonObject> = emptyMap(),
) {
    private val hasCatalogs: Boolean = catalogs.isNotEmpty()
    private val index: NormalizerCatalogIndex =
        NormalizerCatalogIndex(catalogs, limits, extensionTypes)

    /**
     * Normalizes a Nested Structure IR payload (`root` tree and `upsert` entries) against
     * [defaultCatalogId] and any peer catalogs supplied at construction.
     *
     * reversible · confirm at the tag gate
     */
    fun normalizeIr(irInput: JsonObject, defaultCatalogId: String): JsonObject {
        if (!hasCatalogs) return irInput
        return SurfaceNormalizerTree.normalizeIr(irInput, index, defaultCatalogId, limits)
    }

    /**
     * Normalizes a flat A2UI component list against [defaultCatalogId] (or each component's own
     * `@catalogId`). When [synthesizeRoot] is true and a non-empty list lacks `"root"`, prepends a
     * deterministic container (`Column` preferred) wrapping unreferenced top-level IDs.
     *
     * reversible · confirm at the tag gate
     */
    fun normalizeComponents(
        components: List<JsonObject>,
        defaultCatalogId: String?,
        synthesizeRoot: Boolean = true,
    ): List<JsonObject> {
        if (!hasCatalogs) return components
        return SurfaceNormalizerTree.normalizeComponents(
            components = components,
            index = index,
            defaultCatalogId = defaultCatalogId,
            limits = limits,
            synthesizeRoot = synthesizeRoot,
        )
    }

    /**
     * Normalizes `CreateSurface` and `UpdateComponents` messages in [messages], tracking
     * `catalogId` and creation state per `surfaceId`. When [synthesizeRoot] is true, synthesizes
     * missing `"root"` only for surfaces created by a `CreateSurface` in [messages] whose combined
     * components lack `"root"`; standalone edit `UpdateComponents` messages are never wrapped.
     *
     * reversible · confirm at the tag gate
     */
    fun normalizeMessages(
        messages: List<A2uiMessage>,
        defaultCatalogId: String? = null,
        synthesizeRoot: Boolean = true,
    ): List<A2uiMessage> {
        if (!hasCatalogs) return messages
        return SurfaceNormalizerTree.normalizeMessages(
            messages = messages,
            index = index,
            defaultCatalogId = defaultCatalogId,
            limits = limits,
            synthesizeRoot = synthesizeRoot,
        )
    }
}
