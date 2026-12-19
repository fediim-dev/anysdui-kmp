package dev.fediim.anysdui.agent.ontology

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeCheckResult
import dev.fediim.anysdui.agent.composite.CompositeDefinition
import dev.fediim.anysdui.agent.composite.CompositeLimits
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.validation.catalog.ComponentOntology
import kotlinx.serialization.json.JsonObject

/**
 * Thrown when parsing, merging, or loading a static `<slug>.ontology.json` overlay fails
 * validation, path containment, or [AgentLimits] bounds.
 *
 * [Invariant] Sanitized, cause-free diagnostic message suitable for untrusted operator/file inputs.
 *
 * reversible · confirm at the tag gate
 */
class OntologyLoadException(message: String) : IllegalArgumentException(message)

/**
 * Per-component metadata override declared inside an [OntologyOverlay].
 *
 * [role], [valueType], [paramOrder], and [priority] replace existing component values when
 * non-null; [traits] replaces the existing trait set before [addTraits] and [removeTraits] are
 * applied.
 *
 * reversible · confirm at the tag gate
 */
data class ComponentOverride(
    val role: String? = null,
    val traits: Set<String>? = null,
    val addTraits: Set<String> = emptySet(),
    val removeTraits: Set<String> = emptySet(),
    val valueType: String? = null,
    val paramOrder: List<String>? = null,
    val priority: Int? = null,
) {
    init {
        if (role != null) {
            require(role in VALID_OVERLAY_ROLES) { "Invalid override role '$role'" }
        }
        if (valueType != null) {
            require(valueType in VALID_OVERLAY_VALUE_TYPES) {
                "Invalid override valueType '$valueType'"
            }
        }
        require(traits == null || traits.all { it.isNotEmpty() }) {
            "Override traits must contain non-empty strings"
        }
        require(addTraits.all { it.isNotEmpty() }) {
            "Override addTraits must contain non-empty strings"
        }
        require(removeTraits.all { it.isNotEmpty() }) {
            "Override removeTraits must contain non-empty strings"
        }
        require(paramOrder == null || paramOrder.all { it.isNotEmpty() }) {
            "Override paramOrder must contain non-empty strings"
        }
    }

    internal fun applyTo(base: ComponentOntology): ComponentOntology {
        val effectiveRole = role ?: base.role
        val baseTraits = traits ?: base.traits
        val effectiveTraits =
            if (addTraits.isEmpty() && removeTraits.isEmpty()) baseTraits
            else (baseTraits + addTraits) - removeTraits
        val effectiveValueType = valueType ?: base.valueType
        val effectiveOrder = paramOrder ?: base.paramOrder
        return base.copy(
            role = effectiveRole,
            traits = effectiveTraits,
            valueType = effectiveValueType,
            paramOrder = effectiveOrder,
        )
    }

    internal fun mergeOver(earlier: ComponentOverride): ComponentOverride {
        val mergedTraits =
            traits
                ?: if (earlier.traits != null) {
                    (earlier.traits + earlier.addTraits + addTraits) -
                        removeTraits -
                        earlier.removeTraits
                } else null
        return ComponentOverride(
            role = role ?: earlier.role,
            traits = mergedTraits,
            addTraits =
                if (mergedTraits != null) emptySet()
                else (earlier.addTraits + addTraits) - removeTraits,
            removeTraits =
                if (mergedTraits != null) emptySet()
                else (earlier.removeTraits - addTraits) + removeTraits,
            valueType = valueType ?: earlier.valueType,
            paramOrder = paramOrder ?: earlier.paramOrder,
            priority = priority ?: earlier.priority,
        )
    }
}

/**
 * Component overrides scoped to one [catalogId] (or wildcard when [catalogId] is `null`).
 *
 * reversible · confirm at the tag gate
 */
data class CatalogOverlay(
    val catalogId: String? = null,
    val overrides: Map<String, ComponentOverride> = emptyMap(),
)

/**
 * KMP-pure, versioned static ontology overlay (`version == 1`) supporting per-catalog component
 * overrides and declarative bounded Nested Structure IR section [archetypes].
 *
 * [Invariant] Zero runtime reflection, zero dynamic code loading, and strictly bounded by
 * [AgentLimits]. Archetypes validate through [CompositeRegistry.validate] cleanly.
 *
 * reversible · confirm at the tag gate
 */
data class OntologyOverlay(
    val version: Int = SUPPORTED_VERSION,
    val catalogs: Map<String, CatalogOverlay> = emptyMap(),
    val archetypes: Map<String, CompositeDefinition> = emptyMap(),
) {
    /** True when neither catalog component overrides nor archetypes are present. */
    val isEmpty: Boolean
        get() = catalogs.values.all { it.overrides.isEmpty() } && archetypes.isEmpty()

    /**
     * Returns merged component overrides applicable to [catalogId], combining wildcard (`null`)
     * defaults with exact-catalog overrides where exact entries take precedence.
     */
    fun overridesFor(catalogId: String): Map<String, ComponentOverride> {
        val wildcard = catalogs[WILDCARD_CATALOG_KEY]?.overrides.orEmpty()
        val specific = catalogs[catalogId]?.overrides.orEmpty()
        if (wildcard.isEmpty()) return specific
        if (specific.isEmpty()) return wildcard
        val merged = LinkedHashMap<String, ComponentOverride>(wildcard.size + specific.size)
        merged.putAll(wildcard)
        for ((comp, ov) in specific) {
            val prev = merged[comp]
            merged[comp] = if (prev != null) ov.mergeOver(prev) else ov
        }
        return merged
    }

    /**
     * Merges [other] into this overlay, rejecting duplicate archetype names across files within
     * [limits].
     */
    fun merge(other: OntologyOverlay, limits: AgentLimits = AgentLimits()): OntologyOverlay {
        if (other.isEmpty) return this
        if (this.isEmpty) return other
        val mergedCatalogs =
            LinkedHashMap<String, CatalogOverlay>(catalogs.size + other.catalogs.size)
        mergedCatalogs.putAll(catalogs)
        for ((key, cat) in other.catalogs) {
            val prev = mergedCatalogs[key]
            if (prev == null) {
                mergedCatalogs[key] = cat
            } else {
                val combined = LinkedHashMap<String, ComponentOverride>(prev.overrides)
                for ((comp, ov) in cat.overrides) {
                    val earlier = combined[comp]
                    combined[comp] = if (earlier != null) ov.mergeOver(earlier) else ov
                }
                mergedCatalogs[key] = CatalogOverlay(prev.catalogId, combined)
            }
        }
        val maxTotalOverrides = limits.maxComponentsPerSurface * 4
        val overrideCount = mergedCatalogs.values.sumOf { it.overrides.size }
        if (overrideCount > maxTotalOverrides) {
            throw OntologyLoadException("Ontology overlay exceeds $maxTotalOverrides overrides")
        }

        val mergedArchetypes =
            LinkedHashMap<String, CompositeDefinition>(archetypes.size + other.archetypes.size)
        mergedArchetypes.putAll(archetypes)
        for ((name, def) in other.archetypes) {
            if (name in mergedArchetypes) {
                throw OntologyLoadException(
                    "Duplicate archetype '${sanitizeEchoed(name, limits.maxEchoedValueChars)}'"
                )
            }
            mergedArchetypes[name] = def
        }
        val compLimits = CompositeLimits.fromAgentLimits(limits)
        if (mergedArchetypes.size > compLimits.maxComposites) {
            throw OntologyLoadException(
                "Too many archetypes in ontology overlay (at most ${compLimits.maxComposites})"
            )
        }
        return OntologyOverlay(SUPPORTED_VERSION, mergedCatalogs, mergedArchetypes)
    }

    /**
     * Combines [base] composites and overlay [archetypes] into a single DAG-validated
     * [CompositeRegistry], failing cleanly with [OntologyLoadException] on name collisions, unknown
     * references, or cycle/depth violations.
     */
    fun toCompositeRegistry(
        base: CompositeRegistry = CompositeRegistry.EMPTY,
        limits: AgentLimits = AgentLimits(),
    ): CompositeRegistry {
        if (archetypes.isEmpty()) return base
        val compLimits = CompositeLimits.fromAgentLimits(limits)
        if (base.definitions.size + archetypes.size > compLimits.maxComposites) {
            throw OntologyLoadException(
                "Combined composites and archetypes exceed max ${compLimits.maxComposites}"
            )
        }
        val rawDefs = ArrayList<JsonObject>(base.definitions.size + archetypes.size)
        for (def in base.definitions.values) rawDefs.add(definitionToJsonObject(def))
        for (def in archetypes.values) rawDefs.add(definitionToJsonObject(def))
        return when (val checked = CompositeRegistry.validate(rawDefs, compLimits)) {
            is CompositeCheckResult.Ok -> checked.registry
            is CompositeCheckResult.Failed ->
                throw OntologyLoadException(checked.errors.first().message)
        }
    }

    companion object {
        /** Schema version supported by [OntologyOverlay.parse]. */
        const val SUPPORTED_VERSION: Int = 1

        /** Map key used in [catalogs] when overrides apply regardless of catalog ID. */
        const val WILDCARD_CATALOG_KEY: String = ""

        /** Empty overlay carrying zero overrides and zero archetypes. */
        val EMPTY: OntologyOverlay = OntologyOverlay()

        /**
         * Parses and validates a static `<slug>.ontology.json` overlay document against [limits].
         *
         * @throws OntologyLoadException with a sanitized, cause-free message on invalid syntax,
         *   unsupported version, unknown fields, invalid role/valueType, or [AgentLimits] overflow.
         */
        fun parse(raw: String, limits: AgentLimits = AgentLimits()): OntologyOverlay =
            parseOverlayJson(raw, limits)
    }
}

internal val VALID_OVERLAY_ROLES =
    setOf("container", "display", "input", "action", "navigation", "overlay", "feedback", "embed")

internal val VALID_OVERLAY_VALUE_TYPES = setOf("string", "boolean", "number", "stringList")
