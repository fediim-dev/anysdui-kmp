package dev.fediim.anysdui.agent.schema

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Target payload shape produced by [StrictSchemaBuilder].
 *
 * reversible · confirm at the tag gate
 */
enum class StructureSchemaMode {
    /** Full surface creation with top-level `root` StructureNode. */
    CREATE_SURFACE,

    /**
     * Incremental patch with top-level `upsert` list of StructureNodes and optional `deleteIds`.
     */
    EDIT_PATCH,

    /**
     * Gemini-safe flat-component array schema (`components`, `dataModelEntries`, `requirements`,
     * `explanation`) with at most 4 `$defs` (`<= 10`) and zero recursive `$ref` cycles or depth
     * unrolling.
     */
    SHALLOW_FLAT,
}

/**
 * Alias for [StructureSchemaMode] exposing `StrictSchemaMode.SHALLOW_FLAT` alongside nested IR
 * modes.
 *
 * reversible · confirm at the tag gate
 */
typealias StrictSchemaMode = StructureSchemaMode

/**
 * Pure `commonMain` builder compiling a per-shortlist, acyclic Draft 2020-12 JSON Schema from
 * `<slug>.generation-profile.json` and optional [CompositeRegistry].
 *
 * [Invariant] In [StructureSchemaMode.CREATE_SURFACE] and [StructureSchemaMode.EDIT_PATCH] modes,
 * emits `additionalProperties: false` on every object, strips `x-*`, `returnType`, and `metadata`
 * keys recursively, unrolls `StructureNode` depth `0..maxTreeDepth` (zero recursive `$ref`), closes
 * `$bind`/`$event`/`$role`/`$composite` branches, and models `dataModelEntries` as a typed entry
 * array. In [StructureSchemaMode.SHALLOW_FLAT] mode, emits a flat `components` array schema with at
 * most 4 `$defs` (`<= 10`), zero tree-depth unrolling or `$ref` cycles, `additionalProperties:
 * false` on the envelope, `DataModelEntry`, and `FlatComponent`, and open `{"type": "object"}`
 * schemas for dynamic value, modifier, accessibility, and composite `props`/`slots` maps.
 *
 * reversible · confirm at the tag gate
 */
class StrictSchemaBuilder(private val limits: AgentLimits = AgentLimits()) {

    /**
     * Builds the closed Structure IR schema for [shortlist] against [generationProfile] and
     * [composites], unrolled up to [maxTreeDepth] in [mode].
     *
     * @throws IllegalArgumentException when [shortlist] is empty, exceeds [MAX_SHORTLIST_SIZE],
     *   names an unknown/deprecated entry, [maxTreeDepth] is outside `1..limits.maxJsonDepth`, or
     *   [generationProfile] exceeds [AgentLimits.maxJsonDepth] or has an unclosable required
     *   object.
     *
     * reversible · confirm at the tag gate
     */
    fun build(
        generationProfile: JsonObject,
        shortlist: Collection<String>,
        composites: CompositeRegistry = CompositeRegistry.EMPTY,
        maxTreeDepth: Int = DEFAULT_MAX_TREE_DEPTH,
        mode: StructureSchemaMode = StructureSchemaMode.CREATE_SURFACE,
    ): JsonObject {
        require(maxTreeDepth in 1..limits.maxJsonDepth) {
            "maxTreeDepth must be in 1..${limits.maxJsonDepth}, got $maxTreeDepth"
        }
        require(!exceedsJsonDepth(generationProfile, limits.maxJsonDepth)) {
            "generationProfile exceeds maxJsonDepth (${limits.maxJsonDepth})"
        }
        val trimmed = shortlist.map { it.trim() }
        require(trimmed.isNotEmpty()) { "shortlist must not be empty" }
        require(trimmed.size <= MAX_SHORTLIST_SIZE) {
            "shortlist size must be in 1..$MAX_SHORTLIST_SIZE, got ${trimmed.size}"
        }
        val unique = trimmed.distinct()
        require(unique.all { it.isNotEmpty() }) { "shortlist must not contain blank names" }

        val profileComponents =
            generationProfile["components"] as? JsonObject ?: JsonObject(emptyMap())
        val profileDefs = generationProfile[DEFS] as? JsonObject ?: JsonObject(emptyMap())
        val profileFunctions =
            generationProfile["functions"] as? JsonObject ?: JsonObject(emptyMap())

        val selectedComponents = ArrayList<String>()
        val selectedComposites = ArrayList<String>()
        for (name in unique) {
            val compSchema = profileComponents[name] as? JsonObject
            when {
                compSchema != null && !isDeprecated(compSchema) -> selectedComponents += name
                name in composites.definitions -> selectedComposites += name
                else -> {
                    val safe = sanitizeForPrompt(name, limits.maxEchoedValueChars)
                    throw IllegalArgumentException("Unknown or deprecated shortlist entry: '$safe'")
                }
            }
        }

        if (mode == StructureSchemaMode.SHALLOW_FLAT) {
            return ShallowFlatSchemaLowering(
                    profileComponents = profileComponents,
                    selectedComponents = selectedComponents,
                    selectedComposites = selectedComposites,
                )
                .build()
        }

        return StrictSchemaLowering(
                profileComponents = profileComponents,
                profileDefs = profileDefs,
                profileFunctions = profileFunctions,
                selectedComponents = selectedComponents,
                selectedComposites = selectedComposites,
                composites = composites,
                maxTreeDepth = maxTreeDepth,
                mode = mode,
                limits = limits,
            )
            .build()
    }

    private fun isDeprecated(schema: JsonObject) =
        (schema["deprecated"] as? JsonPrimitive)?.content == "true"

    companion object {
        const val MAX_SHORTLIST_SIZE: Int = 24
        const val DEFAULT_MAX_TREE_DEPTH: Int = 5
        internal const val SCHEMA_DRAFT_2020_12 = "https://json-schema.org/draft/2020-12/schema"
        internal const val DEFS = "\$defs"
        internal const val REF = "\$ref"
    }
}
