package dev.fediim.anysdui.agent.compile

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.checkedValidator
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.ontology.OntologyReasoner
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Atomic, iterative compiler lowering Nested Structure IR into canonical `STRICT`-validated A2UI
 * v1.0 wire messages.
 *
 * [Invariant] Traversal is strictly iterative (zero recursion) and enforces [AgentLimits] depth,
 * component count, and character budgets before returning. All failures throw a cause-free
 * [StructureCompileException] with `EchoedText`-sanitized diagnostics.
 *
 * reversible · confirm at the tag gate
 */
class StructureCompiler(
    catalogs: List<RcCatalog>,
    compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    private val limits: AgentLimits = AgentLimits(),
    ontologyOverlay: OntologyOverlay = OntologyOverlay.EMPTY,
) {
    /** 3-arg compatibility constructor without an overlay. reversible · confirm at the tag gate */
    constructor(
        catalogs: List<RcCatalog>,
        compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
        limits: AgentLimits = AgentLimits(),
    ) : this(catalogs, compositeRegistry, limits, OntologyOverlay.EMPTY)

    private val catalogList: List<RcCatalog> = catalogs.toList()
    private val effectiveComposites: CompositeRegistry =
        ontologyOverlay.toCompositeRegistry(compositeRegistry, limits)
    private val validators: List<CatalogValidator>
    private val schemaIndex: CatalogSchemaIndex
    private val baseValidator: AgentMessageValidator

    init {
        // Validates catalog list non-emptiness, duplicate ids, and $ref chain bounds upfront.
        baseValidator = AgentMessageValidator(catalogList, limits)
        validators = catalogList.map { checkedValidator(it, limits) }
        val validatorsById = validators.associateBy { it.catalogId }
        schemaIndex =
            CatalogSchemaIndex(
                validatorsById = validatorsById,
                defaultCatalogId = catalogList.first().catalogId,
                reasoner = OntologyReasoner.fromValidators(validators, limits, ontologyOverlay),
                limits = limits,
            )
    }

    /**
     * Compiles [input] Structure IR in [StructureCompileOptions.mode] and validates the resulting
     * wire messages in `STRICT` mode.
     *
     * @throws StructureCompileException when IR syntax, slot/composite bounds, `deleteIds`
     *   invariants, or `STRICT` catalog/graph validation fail.
     */
    fun compile(
        input: JsonObject,
        options: StructureCompileOptions = StructureCompileOptions(),
    ): StructureCompileResult = compileInternal(input, options, skipBoundsCheck = false)

    internal fun compileInternal(
        input: JsonObject,
        options: StructureCompileOptions = StructureCompileOptions(),
        skipBoundsCheck: Boolean = false,
    ): StructureCompileResult {
        if (!skipBoundsCheck) checkInputBounds(input)
        val surfaceId =
            (options.surfaceId ?: stringOf(input["surfaceId"]))?.takeIf { it.isNotBlank() }
                ?: compileError(
                    "/surfaceId",
                    "surfaceId must be a non-blank string",
                    limits,
                    ModelErrorKind.MISSING_REQUIRED,
                )

        return when (options.mode) {
            StructureCompileMode.CREATE -> compileCreate(input, options, surfaceId)
            StructureCompileMode.EDIT -> compileEdit(input, options, surfaceId)
        }
    }

    private fun compileCreate(
        input: JsonObject,
        options: StructureCompileOptions,
        surfaceId: String,
    ): StructureCompileResult {
        val surfaceCatalogId =
            (options.catalogId ?: stringOf(input["catalogId"]))?.takeIf { it.isNotBlank() }
                ?: catalogList.first().catalogId

        val rootNode =
            input["root"] as? JsonObject
                ?: compileError(
                    "/root",
                    "CREATE mode requires a root StructureNode object",
                    limits,
                    ModelErrorKind.MISSING_REQUIRED,
                )

        val walker =
            StructureSlotWalker(
                index = schemaIndex,
                composites = effectiveComposites,
                limits = limits,
                preserveExplicitIds = options.preserveExplicitIds,
                surfaceCatalogId = surfaceCatalogId,
            )
        val walked = walker.walkAndExpand(listOf(rootNode), isCreateMode = true)
        val lowering = StructureDataModelLowering(schemaIndex, limits, surfaceId, surfaceCatalogId)
        val lowered =
            lowering.lower(
                input = input,
                walkedComponents = walked.components,
                baseComponents = emptyMap(),
                baseDataModel = JsonObject(emptyMap()),
                deleteIds = emptySet(),
                isCreateMode = true,
            )

        val messages = buildList {
            add(CreateSurface(surfaceId = surfaceId, catalogId = surfaceCatalogId))
            add(UpdateComponents(surfaceId = surfaceId, components = lowered.components))
            addAll(lowered.dataUpdates)
        }
        validateStrictly(messages)
        return StructureCompileResult(messages, lowered.finalDataModel, walked.synthesizedIds)
    }

    private fun compileEdit(
        input: JsonObject,
        options: StructureCompileOptions,
        surfaceId: String,
    ): StructureCompileResult {
        val base = extractBaseState(options.baseMessages, surfaceId)
        val surfaceCatalogId =
            (options.catalogId ?: stringOf(input["catalogId"]))?.takeIf { it.isNotBlank() }
                ?: base.catalogId
                ?: catalogList.first().catalogId

        val deleteIds = parseDeleteIds(input["deleteIds"])
        if ("root" in deleteIds) {
            compileError(
                "/deleteIds",
                "cannot delete root component",
                limits,
                unknownName = "root",
            )
        }

        val upsertNodes = parseUpsertNodes(input)
        val remainingBase = base.components.filterKeys { it !in deleteIds }
        val existingBytes = remainingBase.values.sumOf { it.toString().encodeToByteArray().size }

        val walker =
            StructureSlotWalker(
                index = schemaIndex,
                composites = effectiveComposites,
                limits = limits,
                preserveExplicitIds = options.preserveExplicitIds,
                surfaceCatalogId = surfaceCatalogId,
                reservedIds = remainingBase.keys,
            )
        val walked =
            walker.walkAndExpand(
                roots = upsertNodes,
                isCreateMode = false,
                existingComponentBytes = existingBytes,
            )

        val lowering = StructureDataModelLowering(schemaIndex, limits, surfaceId, surfaceCatalogId)
        val lowered =
            lowering.lower(
                input = input,
                walkedComponents = walked.components,
                baseComponents = base.components,
                baseDataModel = base.dataModel,
                deleteIds = deleteIds,
                isCreateMode = false,
            )

        val upsertedById = LinkedHashMap<String, JsonObject>(lowered.components.size)
        for (comp in lowered.components) {
            val id = stringOf(comp["id"]) ?: continue
            if (upsertedById.put(id, comp) != null) {
                val safeId = sanitizeEchoed(id, limits.maxEchoedValueChars)
                compileError(
                    "/upsert",
                    "duplicate component id '$safeId' in upsert",
                    limits,
                    unknownName = id,
                )
            }
        }

        checkDanglingDeletes(base.components, deleteIds, upsertedById, surfaceCatalogId)

        val mergedComponents =
            LinkedHashMap<String, JsonObject>(remainingBase.size + upsertedById.size)
        mergedComponents.putAll(remainingBase)
        mergedComponents.putAll(upsertedById)

        if (mergedComponents.size > limits.maxComponentsPerSurface) {
            compileError(
                "/upsert",
                "merged surface exceeds maxComponentsPerSurface (${limits.maxComponentsPerSurface})",
                limits,
            )
        }

        if (mergedComponents.isNotEmpty()) {
            val mergedCheckMessages =
                listOf(
                    CreateSurface(surfaceId = surfaceId, catalogId = surfaceCatalogId),
                    UpdateComponents(
                        surfaceId = surfaceId,
                        components = mergedComponents.values.toList(),
                    ),
                    UpdateDataModel(surfaceId, UpdateDataModel.ROOT_PATH, lowered.finalDataModel),
                )
            validateStrictly(mergedCheckMessages)
            if (lowered.dataUpdates.isNotEmpty()) {
                validateStrictly(lowered.dataUpdates)
            }
        }

        val incrementalMessages = buildList {
            if (lowered.components.isNotEmpty()) {
                add(UpdateComponents(surfaceId = surfaceId, components = lowered.components))
            }
            addAll(lowered.dataUpdates)
        }
        if (incrementalMessages.size > limits.maxMessagesPerResponse) {
            compileError(
                "/",
                "EDIT output exceeds maxMessagesPerResponse (${limits.maxMessagesPerResponse})",
                limits,
            )
        }
        if (mergedComponents.isEmpty() && incrementalMessages.isNotEmpty()) {
            validateStrictly(incrementalMessages)
        }

        return StructureCompileResult(
            messages = incrementalMessages,
            dataModel = lowered.finalDataModel,
            synthesizedIds = walked.synthesizedIds,
        )
    }

    private fun checkDanglingDeletes(
        baseComponents: Map<String, JsonObject>,
        deleteIds: Set<String>,
        upsertedById: Map<String, JsonObject>,
        surfaceCatalogId: String?,
    ) {
        if (deleteIds.isEmpty()) return
        for ((id, comp) in baseComponents) {
            if (id in deleteIds || id in upsertedById) continue
            val compCatalog =
                schemaIndex.resolveComponentCatalog(
                    comp,
                    stringOf(comp["component"]),
                    surfaceCatalogId,
                )
            for (edge in schemaIndex.reasoner.slotEdgesOf(comp, compCatalog)) {
                if (edge.targetId in deleteIds) {
                    val safeDel = sanitizeEchoed(edge.targetId, limits.maxEchoedValueChars)
                    val safeParent = sanitizeEchoed(id, limits.maxEchoedValueChars)
                    compileError(
                        "/deleteIds",
                        "cannot delete '$safeDel' referenced by unpatched component '$safeParent'",
                        limits,
                        unknownName = edge.targetId,
                    )
                }
            }
        }
    }

    private fun validateStrictly(messages: List<A2uiMessage>) {
        val errors = baseValidator.freshSession().validateReadable(messages)
        if (errors.isNotEmpty()) {
            throw StructureCompileException(errors)
        }
    }

    private fun parseDeleteIds(raw: JsonElement?): Set<String> {
        if (raw == null || raw is JsonNull) return emptySet()
        val arr =
            raw as? JsonArray
                ?: compileError("/deleteIds", "deleteIds must be an array of strings", limits)
        val out = LinkedHashSet<String>(arr.size)
        for (i in arr.indices) {
            val id =
                stringOf(arr[i])?.takeIf { it.isNotBlank() }
                    ?: compileError(
                        "/deleteIds/$i",
                        "deleteIds entries must be non-blank strings",
                        limits,
                    )
            out += id
        }
        return out
    }

    private fun parseUpsertNodes(input: JsonObject): List<JsonObject> {
        val rawUpsert = input["upsert"]
        if (rawUpsert != null && rawUpsert !is JsonNull) {
            val arr =
                rawUpsert as? JsonArray
                    ?: compileError(
                        "/upsert",
                        "upsert must be an array of StructureNode objects",
                        limits,
                    )
            val nodes = ArrayList<JsonObject>(arr.size)
            for (i in arr.indices) {
                nodes +=
                    arr[i] as? JsonObject
                        ?: compileError("/upsert/$i", "upsert entry must be an object", limits)
            }
            return nodes
        }
        val rawRoot = input["root"] as? JsonObject
        if (rawRoot != null) return listOf(rawRoot)
        compileError(
            "/upsert",
            "EDIT mode requires an upsert array",
            limits,
            ModelErrorKind.MISSING_REQUIRED,
        )
    }

    private class BaseSurfaceState(
        val catalogId: String?,
        val components: LinkedHashMap<String, JsonObject>,
        val dataModel: JsonObject,
    )

    private fun extractBaseState(
        baseMessages: List<A2uiMessage>,
        surfaceId: String,
    ): BaseSurfaceState {
        var catalogId: String? = null
        val comps = LinkedHashMap<String, JsonObject>()
        var dataModel = JsonObject(emptyMap())
        val dataUpdates = ArrayList<UpdateDataModel>()

        for (msg in baseMessages) {
            when (msg) {
                is CreateSurface -> {
                    if (msg.surfaceId == surfaceId) {
                        catalogId = msg.catalogId
                        comps.clear()
                        msg.components.orEmpty().forEach { comp ->
                            stringOf(comp["id"])?.let { comps[it] = comp }
                        }
                        dataModel = msg.dataModel ?: JsonObject(emptyMap())
                        dataUpdates.clear()
                    }
                }
                is UpdateComponents -> {
                    if (msg.surfaceId == surfaceId) {
                        msg.components.forEach { comp ->
                            stringOf(comp["id"])?.let { comps[it] = comp }
                        }
                    }
                }
                is UpdateDataModel -> {
                    if (msg.surfaceId == surfaceId) {
                        dataUpdates += msg
                    }
                }
                is DeleteSurface -> {
                    if (msg.surfaceId == surfaceId) {
                        catalogId = null
                        comps.clear()
                        dataModel = JsonObject(emptyMap())
                        dataUpdates.clear()
                    }
                }
                else -> Unit
            }
        }
        if (dataUpdates.isNotEmpty()) {
            dataModel = applyDataModelMessages(dataModel, dataUpdates, limits)
        }
        return BaseSurfaceState(catalogId, comps, dataModel)
    }

    private fun checkInputBounds(input: JsonObject) {
        var approxChars = 0L
        fun addChars(delta: Int) {
            approxChars += delta.toLong()
            if (approxChars > limits.maxBlockChars.toLong()) {
                compileError(
                    "/",
                    "Structure IR input exceeds maxBlockChars (${limits.maxBlockChars})",
                    limits,
                )
            }
        }

        val stack = ArrayDeque<Pair<JsonElement, Int>>()
        stack.addLast(input to 1)
        while (stack.isNotEmpty()) {
            val (el, depth) = stack.removeLast()
            if (depth > limits.maxJsonDepth) {
                compileError(
                    "/",
                    "Structure IR nesting exceeds maxJsonDepth (${limits.maxJsonDepth})",
                    limits,
                )
            }
            when (el) {
                is JsonObject -> {
                    addChars(2 + (el.size - 1).coerceAtLeast(0))
                    for ((key, value) in el) {
                        addChars(key.length + 3)
                        if (value is JsonPrimitive) {
                            addChars(value.toString().length)
                        } else {
                            stack.addLast(value to depth + 1)
                        }
                    }
                }
                is JsonArray -> {
                    addChars(2 + (el.size - 1).coerceAtLeast(0))
                    for (item in el) {
                        if (item is JsonPrimitive) {
                            addChars(item.toString().length)
                        } else {
                            stack.addLast(item to depth + 1)
                        }
                    }
                }
                is JsonPrimitive -> addChars(el.toString().length)
            }
        }
    }
}
