package dev.fediim.anysdui.agent.decision

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.ComponentPruningTransformer
import dev.fediim.anysdui.agent.composite.CompositeDefinition
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.validation.catalog.ComponentOntology
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Pure `commonMain` System-1 decision helper constructing bounded, prompt-sanitized question
 * batches from [RcCatalog], [ComponentOntology], and [CompositeRegistry], and interpreting
 * probabilities deterministically into [ShortlistResult] and [FindComponentResult].
 *
 * [Invariant] Zero network/HTTP I/O and zero unbounded recursion; echoed strings are sanitized via
 * `sanitizeForPrompt` and bounded by [limits].
 *
 * reversible · confirm at the tag gate
 */
class DecisionCatalogHelper(private val limits: AgentLimits = AgentLimits()) {

    /**
     * Builds the ingress batch (`off_topic`, `mode`, and optional `catalog` when > 1 catalog ID).
     *
     * @throws IllegalArgumentException when [prompt] is blank after sanitization.
     *
     * reversible · confirm at the tag gate
     */
    fun buildIngressBatch(
        prompt: String,
        hasExistingSurface: Boolean = false,
        catalogIds: List<String> = emptyList(),
        maxPromptChars: Int = limits.maxRepairHintChars,
    ): DecisionBatchSpec {
        val cleanPrompt =
            sanitizeBounded(prompt, maxPromptChars.coerceAtMost(limits.maxPromptChars)).trim()
        require(cleanPrompt.isNotEmpty()) { "prompt must not be blank" }
        val cleanCatalogs =
            catalogIds
                .asSequence()
                .map { sanitizeForPrompt(it, limits.maxEchoedValueChars).trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(DecisionQuestionSpec.MAX_CHOICE_OPTIONS)
                .toList()

        val state = buildJsonObject {
            put("prompt", cleanPrompt)
            put("hasExistingSurface", hasExistingSurface)
            if (cleanCatalogs.isNotEmpty()) {
                put("catalogIds", JsonArray(cleanCatalogs.map(::JsonPrimitive)))
            }
        }
        val questions = LinkedHashMap<String, DecisionQuestionSpec>()
        questions["off_topic"] =
            DecisionQuestionSpec.Noul(
                instructions =
                    "Is the user `prompt` unrelated to creating, updating, or styling a UI layout?",
                whenTrue = "Off-topic request",
                whenFalse = "UI generation or editing request",
            )
        questions["mode"] =
            DecisionQuestionSpec.Choice(
                instructions =
                    "Which layout mode best matches `prompt` given `hasExistingSurface`?",
                options =
                    mapOf(
                        "new" to "Create a completely new UI surface from scratch",
                        "append" to "Add new components or sections to the existing surface",
                        "edit" to "Modify, update, rearrange, or delete existing components",
                    ),
            )
        if (cleanCatalogs.size > 1) {
            questions["catalog"] =
                DecisionQuestionSpec.Choice(
                    instructions =
                        JsonPrimitive("Which catalog in `catalogIds` best fits `prompt`?"),
                    options =
                        cleanCatalogs.take(DecisionQuestionSpec.MAX_CHOICE_OPTIONS).associateWith {
                            null
                        },
                )
        }
        return DecisionBatchSpec(state = state, questions = questions)
    }

    /**
     * Builds a shortlist batch over live non-deprecated [catalog] components (with `description`,
     * `x-usage`, and [ComponentOntology]) and registered [composites].
     *
     * @throws IllegalArgumentException when [prompt] is blank or no live entries exist.
     *
     * reversible · confirm at the tag gate
     */
    fun buildShortlistBatch(
        prompt: String,
        catalog: RcCatalog,
        composites: CompositeRegistry = CompositeRegistry.EMPTY,
        includeModeAndIngress: Boolean = false,
    ): DecisionBatchSpec {
        val cleanPrompt = sanitizeBounded(prompt, limits.maxRepairHintChars).trim()
        require(cleanPrompt.isNotEmpty()) { "prompt must not be blank" }

        val questions = LinkedHashMap<String, DecisionQuestionSpec>()
        if (includeModeAndIngress) questions.putAll(buildIngressBatch(cleanPrompt).questions)
        for ((name, schema) in catalog.components) {
            if (isDeprecated(schema)) continue
            val cleanName = sanitizeForPrompt(name, limits.maxEchoedValueChars)
            questions["$COMPONENT_PREFIX$name"] =
                DecisionQuestionSpec.Noul(
                    buildComponentInstruction(cleanName, schema, catalog.ontologyOf(name))
                )
        }
        for ((name, def) in composites.definitions) {
            val cleanName = sanitizeForPrompt(name, limits.maxEchoedValueChars)
            questions["$COMPOSITE_PREFIX$name"] =
                DecisionQuestionSpec.Noul(buildCompositeInstruction(cleanName, def))
        }
        require(questions.isNotEmpty()) {
            "Catalog has no live components or composites to shortlist"
        }

        val state = buildJsonObject {
            put("prompt", cleanPrompt)
            put("catalogId", sanitizeForPrompt(catalog.catalogId, limits.maxEchoedValueChars))
        }
        return DecisionBatchSpec(state = state, questions = questions)
    }

    /**
     * Deterministically selects shortlisted components (between [minCount] and [maxCount], obeying
     * [threshold] after [minCount], preserving [alwaysInclude], excluding deprecated) and
     * composites, returning a [ComponentPruningTransformer] over the selected components.
     *
     * @throws IllegalArgumentException when bounds or [threshold] are invalid.
     *
     * reversible · confirm at the tag gate
     */
    fun selectShortlist(
        catalog: RcCatalog,
        componentProbabilities: Map<String, Double>,
        composites: CompositeRegistry = CompositeRegistry.EMPTY,
        compositeProbabilities: Map<String, Double> = emptyMap(),
        threshold: Double = DEFAULT_SHORTLIST_THRESHOLD,
        minCount: Int = DEFAULT_MIN_SHORTLIST,
        maxCount: Int = DEFAULT_MAX_SHORTLIST,
        alwaysInclude: Set<String> = emptySet(),
        maxComposites: Int = DEFAULT_MAX_COMPOSITES,
    ): ShortlistResult {
        require(threshold in 0.0..1.0) { "threshold must be in [0, 1], got $threshold" }
        require(minCount >= 0) { "minCount must be non-negative, got $minCount" }
        require(maxCount in minCount..MAX_SHORTLIST_LIMIT) {
            "maxCount must be in $minCount..$MAX_SHORTLIST_LIMIT, got $maxCount"
        }
        require(maxComposites >= 0) { "maxComposites must be non-negative, got $maxComposites" }

        val liveComponents =
            catalog.components.entries.filterNot { isDeprecated(it.value) }.map { it.key }
        val catalogOrder = liveComponents.withIndex().associate { (i, n) -> n to i }
        fun compProb(name: String): Double =
            sanitizeProbability(
                componentProbabilities[name] ?: componentProbabilities["$COMPONENT_PREFIX$name"]
            )

        val ranked =
            liveComponents.sortedWith(
                compareByDescending<String> { compProb(it) }.thenBy { catalogOrder.getValue(it) }
            )
        val selected = LinkedHashSet<String>()
        for (name in ranked) if (name in alwaysInclude && selected.size < maxCount) selected += name
        for (name in ranked) {
            if (selected.size >= maxCount) break
            if (name !in selected && (selected.size < minCount || compProb(name) >= threshold)) {
                selected += name
            }
        }
        val selectedComponents =
            selected.sortedWith(
                compareByDescending<String> { compProb(it) }.thenBy { catalogOrder.getValue(it) }
            )

        val compositeNames = composites.definitions.keys.toList()
        val regOrder = compositeNames.withIndex().associate { (i, n) -> n to i }
        fun compositeProb(name: String): Double =
            sanitizeProbability(
                compositeProbabilities[name] ?: compositeProbabilities["$COMPOSITE_PREFIX$name"]
            )
        val selectedComposites =
            compositeNames
                .filter { compositeProb(it) >= threshold }
                .sortedWith(
                    compareByDescending<String> { compositeProb(it) }
                        .thenBy { regOrder.getValue(it) }
                )
                .take(maxComposites)

        return ShortlistResult(
            selectedComponents,
            selectedComposites,
            ComponentPruningTransformer(selectedComponents),
        )
    }

    /**
     * Builds a two-question `findComponent` batch (`match` Choice and `fits` Noul) for [concept].
     *
     * @throws IllegalArgumentException when [concept] is blank or [catalog] has no live components.
     *
     * reversible · confirm at the tag gate
     */
    fun buildFindComponentBatch(concept: String, catalog: RcCatalog): DecisionBatchSpec {
        val cleanConcept = sanitizeForPrompt(concept, MAX_CONCEPT_CHARS).trim()
        require(cleanConcept.isNotEmpty()) { "concept must not be blank" }
        val live =
            catalog.components.entries
                .filterNot { isDeprecated(it.value) }
                .take(DecisionQuestionSpec.MAX_CHOICE_OPTIONS)
        require(live.isNotEmpty()) { "Catalog has no live components for findComponent" }

        val descriptions = live.associate { (name, schema) ->
            name to componentSummaryText(name, schema, catalog.ontologyOf(name))
        }
        val state = buildJsonObject {
            put("concept", cleanConcept)
            put("components", buildJsonObject { descriptions.forEach { (k, v) -> put(k, v) } })
        }
        val questions =
            mapOf(
                MATCH_QUESTION to
                    DecisionQuestionSpec.Choice(
                        "Which component in `components` best implements the UI element described by `concept`?",
                        descriptions,
                    ),
                FITS_QUESTION to
                    DecisionQuestionSpec.Noul(
                        "Does any component in `components` implement the UI element described by `concept`?"
                    ),
            )
        return DecisionBatchSpec(state = state, questions = questions)
    }

    /**
     * Interprets `findComponent` probabilities deterministically against [threshold]; non-finite
     * [fitProbability] fails closed as `noFit = true` with `bestMatch = null`.
     *
     * @throws IllegalArgumentException when [threshold] is outside `[0.0, 1.0]` or [maxCandidates]
     *   < 1.
     *
     * reversible · confirm at the tag gate
     */
    fun interpretFindComponent(
        catalog: RcCatalog,
        probabilities: Map<String, Double>,
        fitProbability: Double,
        threshold: Double = DEFAULT_FIND_COMPONENT_THRESHOLD,
        maxCandidates: Int = DEFAULT_FIND_CANDIDATES,
    ): FindComponentResult {
        require(threshold in 0.0..1.0) { "threshold must be in [0, 1], got $threshold" }
        require(maxCandidates >= 1) { "maxCandidates must be positive, got $maxCandidates" }

        val liveOrder = LinkedHashMap<String, Int>()
        var idx = 0
        for ((name, schema) in catalog.components) if (!isDeprecated(schema))
            liveOrder[name] = idx++

        val candidates =
            probabilities.entries
                .mapNotNull { (n, p) ->
                    if (n in liveOrder) RepairCandidate(n, sanitizeProbability(p)) else null
                }
                .sortedWith(
                    compareByDescending<RepairCandidate> { it.probability }
                        .thenBy { liveOrder.getValue(it.name) }
                )
                .take(maxCandidates)

        val cleanFit = sanitizeProbability(fitProbability)
        val noFit = candidates.isEmpty() || cleanFit < threshold
        return FindComponentResult(
            if (noFit) null else candidates.first().name,
            cleanFit,
            noFit,
            candidates,
        )
    }

    /**
     * Builds a sanitized post-compile requirement fidelity batch (`fidelity_0..fidelity_<n-1>`).
     *
     * @throws IllegalArgumentException when [prompt] is blank, no non-blank requirements remain, or
     *   [dataModel] exceeds [AgentLimits.maxJsonDepth].
     *
     * reversible · confirm at the tag gate
     */
    fun buildFidelityBatch(
        prompt: String,
        requirements: List<String>,
        treeOutline: String,
        dataModel: JsonObject = JsonObject(emptyMap()),
    ): DecisionBatchSpec {
        val cleanPrompt = sanitizeBounded(prompt, limits.maxRepairHintChars).trim()
        require(cleanPrompt.isNotEmpty()) { "prompt must not be blank" }
        require(!exceedsJsonDepth(dataModel, limits.maxJsonDepth)) {
            "dataModel exceeds maxJsonDepth (${limits.maxJsonDepth})"
        }

        val cleanOutline = sanitizeBounded(treeOutline, limits.maxRepairHintChars)
        val cleanReqs =
            requirements
                .asSequence()
                .map { sanitizeBounded(it, limits.maxRepairHintChars).trim() }
                .filter { it.isNotEmpty() }
                .take(limits.maxReportedErrors)
                .toList()
        require(cleanReqs.isNotEmpty()) { "At least one non-blank requirement is required" }

        val state = buildJsonObject {
            put("prompt", cleanPrompt)
            put("outline", cleanOutline)
            put(
                "dataModel",
                sanitizePromptJsonObject(
                    dataModel,
                    limits.maxRepairHintChars,
                    limits.maxEchoedValueChars,
                ),
            )
        }
        val questions =
            cleanReqs.withIndex().associate { (i, req) ->
                "fidelity_$i" to
                    DecisionQuestionSpec.Noul(
                        "Does the UI tree outlined in `outline`, with its data in `dataModel`, satisfy the requirement: \"$req\"?"
                    )
            }
        return DecisionBatchSpec(state = state, questions = questions)
    }

    private fun buildComponentInstruction(
        cleanName: String,
        schema: JsonObject,
        ontology: ComponentOntology,
    ): JsonObject = buildJsonObject {
        put(
            "question",
            "Should UI component `$cleanName` be included in the candidate shortlist for `prompt`?",
        )
        put("component", cleanName)
        stringOf(schema["description"])?.let {
            put("description", sanitizeBounded(it, limits.maxRepairHintChars))
        }
        stringOf(schema["x-usage"])?.let {
            put("usage", sanitizeBounded(it, limits.maxRepairHintChars))
        }
        ontology.role?.let { put("role", sanitizeForPrompt(it, limits.maxEchoedValueChars)) }
        if (ontology.traits.isNotEmpty()) {
            put(
                "traits",
                buildJsonArray {
                    ontology.traits.forEach {
                        add(JsonPrimitive(sanitizeForPrompt(it, limits.maxEchoedValueChars)))
                    }
                },
            )
        }
        ontology.valueType?.let {
            put("valueType", sanitizeForPrompt(it, limits.maxEchoedValueChars))
        }
    }

    private fun buildCompositeInstruction(
        cleanName: String,
        def: CompositeDefinition,
    ): JsonObject = buildJsonObject {
        put(
            "question",
            "Should reusable composite `$cleanName` be included in the candidate shortlist for `prompt`?",
        )
        put("composite", cleanName)
        def.description?.let { put("description", sanitizeBounded(it, limits.maxRepairHintChars)) }
        def.ontology?.role?.let { put("role", sanitizeForPrompt(it, limits.maxEchoedValueChars)) }
        val traits = def.ontology?.traits.orEmpty()
        if (traits.isNotEmpty()) {
            put(
                "traits",
                buildJsonArray {
                    traits.forEach {
                        add(JsonPrimitive(sanitizeForPrompt(it, limits.maxEchoedValueChars)))
                    }
                },
            )
        }
    }

    private fun componentSummaryText(
        name: String,
        schema: JsonObject,
        ontology: ComponentOntology,
    ): String = buildList {
        stringOf(schema["description"])?.let {
            add(sanitizeBounded(it, limits.maxRepairHintChars))
        }
        stringOf(schema["x-usage"])?.let {
            add("Usage: ${sanitizeBounded(it, limits.maxRepairHintChars)}")
        }
        ontology.role?.let { add("role=${sanitizeForPrompt(it, limits.maxEchoedValueChars)}") }
        if (ontology.traits.isNotEmpty()) {
            add(
                "traits=[${ontology.traits.joinToString(",") { sanitizeForPrompt(it, limits.maxEchoedValueChars) }}]"
            )
        }
    }
        .ifEmpty { listOf(sanitizeForPrompt(name, limits.maxEchoedValueChars)) }
        .joinToString(" | ")

    private fun sanitizeBounded(text: String, maxChars: Int) =
        sanitizeForPrompt(text, maxChars.coerceAtLeast(1))

    private fun sanitizeProbability(value: Double?) =
        if (value == null || !value.isFinite()) 0.0 else value.coerceIn(0.0, 1.0)

    private fun isDeprecated(schema: JsonObject) =
        (schema["deprecated"] as? JsonPrimitive)?.content == "true"

    private fun stringOf(element: JsonElement?) =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content

    companion object {
        const val MATCH_QUESTION: String = "match"
        const val FITS_QUESTION: String = "fits"
        const val MAX_CONCEPT_CHARS: Int = 200
        const val MAX_SHORTLIST_LIMIT: Int = 24
        const val DEFAULT_SHORTLIST_THRESHOLD: Double = 0.5
        const val DEFAULT_MIN_SHORTLIST: Int = 4
        const val DEFAULT_MAX_SHORTLIST: Int = 8
        const val DEFAULT_MAX_COMPOSITES: Int = 4
        const val DEFAULT_FIND_COMPONENT_THRESHOLD: Double = 0.5
        const val DEFAULT_FIND_CANDIDATES: Int = 5
        private const val COMPONENT_PREFIX = "component:"
        private const val COMPOSITE_PREFIX = "composite:"
    }
}
