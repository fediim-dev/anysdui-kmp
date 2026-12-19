package dev.fediim.anysdui.agent.composite

import kotlinx.serialization.json.JsonObject

/**
 * Built-in, geometry-verified composite factories for `compose-foundation` (`BASIC_CATALOG_ID`) and
 * `compose-material3` (`MATERIAL3_CATALOG_ID`), compiled via [SduiTreeBuilder] and validated
 * through [CompositeRegistry.validate].
 *
 * [Invariant] Pure `commonMain` (zero Compose/Ktor/LLM imports). Every definition expands
 * deterministically via [CompositeExpander] into `ValidationMode.STRICT`-valid A2UI 1.0 components.
 *
 * reversible · confirm at the tag gate
 */
object BuiltInComposites {

    /** Canonical catalog ID for `compose-foundation` (A2UI v1.0 basic catalog). */
    const val BASIC_CATALOG_ID: String =
        "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"

    /** Canonical catalog ID for `compose-material3`. */
    const val MATERIAL3_CATALOG_ID: String = "urn:anysdui:compose-material3:1.13.0"

    /** Names of the five built-in composites registered for supported catalogs. */
    val NAMES: Set<String> =
        setOf("FormCard", "ProfileHeader", "MetricCard", "SettingsSwitchRow", "MediaPlayerCard")

    private val basicRegistry: CompositeRegistry by lazy {
        validatedRegistry(BuiltInCompositesDefs.basicDefinitions())
    }

    private val material3Registry: CompositeRegistry by lazy {
        validatedRegistry(BuiltInCompositesDefs.material3Definitions())
    }

    /**
     * Returns the built-in [CompositeRegistry] for [catalogId], or [CompositeRegistry.EMPTY] when
     * [catalogId] has no built-in composites.
     *
     * reversible · confirm at the tag gate
     */
    fun forCatalog(catalogId: String): CompositeRegistry =
        when (catalogId) {
            BASIC_CATALOG_ID -> basicRegistry
            MATERIAL3_CATALOG_ID -> material3Registry
            else -> CompositeRegistry.EMPTY
        }

    /**
     * Merges built-in composites for [catalogId] with [base] without overriding any user-defined
     * composite already present in [base] under the same name.
     *
     * reversible · confirm at the tag gate
     */
    fun mergeWith(base: CompositeRegistry, catalogId: String): CompositeRegistry {
        val builtIns = forCatalog(catalogId)
        if (builtIns.definitions.isEmpty()) return base
        if (base.definitions.isEmpty()) return builtIns
        val merged = LinkedHashMap<String, CompositeDefinition>(builtIns.definitions)
        merged.putAll(base.definitions)
        return CompositeRegistry.fromDefinitions(merged.values)
    }

    private fun validatedRegistry(definitions: List<JsonObject>): CompositeRegistry =
        when (val res = CompositeRegistry.validate(definitions)) {
            is CompositeCheckResult.Ok -> res.registry
            is CompositeCheckResult.Failed ->
                error("Invalid built-in composite definition: ${res.errors.first().message}")
        }
}
