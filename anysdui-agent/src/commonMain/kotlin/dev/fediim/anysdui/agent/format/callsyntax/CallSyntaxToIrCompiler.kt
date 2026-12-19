package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileMode
import dev.fediim.anysdui.agent.compile.StructureCompileOptions
import dev.fediim.anysdui.agent.compile.StructureCompileResult
import dev.fediim.anysdui.agent.compile.StructureCompiler
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxNodeAssembler.Companion.nextPositionalKey
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxNodeAssembler.Companion.resolveExprCatalog
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxNodeAssembler.Companion.splitArgs
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.collectFromSlotValue
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.collectNestedArrayChildren
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.failValidation
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.lowerDirectValue
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.mergeDataCall
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.stringScalar
import dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.SurfaceNormalizer
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Iterative compiler lowering Compose-style call syntax ASTs through schema/ontology argument
 * resolution, pre-normalization validation, [SurfaceNormalizer.normalizeIr], and
 * [StructureCompiler] into `STRICT`-validated A2UI wire messages.
 */
internal class CallSyntaxToIrCompiler(
    catalogs: List<RcCatalog>,
    compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    private val limits: AgentLimits = AgentLimits(),
    ontologyOverlays: List<OntologyOverlay> = emptyList(),
    referencedDocuments: Map<String, JsonObject> = protocolReferencedDocuments,
) {
    private val catalogList: List<RcCatalog> = catalogs.toList()
    val schemaIndex: CallSyntaxSchemaIndex =
        CallSyntaxSchemaIndex(
            catalogs = catalogList,
            baseComposites = compositeRegistry,
            limits = limits,
            ontologyOverlays = ontologyOverlays,
            referencedDocuments = referencedDocuments,
        )
    private val structureCompiler: StructureCompiler =
        StructureCompiler(
            catalogs = catalogList,
            compositeRegistry = schemaIndex.compositeRegistry,
            limits = limits,
            ontologyOverlay = schemaIndex.mergedOverlay,
        )
    private val normalizer: SurfaceNormalizer =
        SurfaceNormalizer(catalogList, limits, referencedDocuments)
    private val nodeAssembler: CallSyntaxNodeAssembler =
        CallSyntaxNodeAssembler(schemaIndex, CallSyntaxSlotLowering(schemaIndex, limits), limits)

    fun compile(
        source: String,
        options: CallSyntaxOptions = CallSyntaxOptions(),
        mode: StructureCompileMode = StructureCompileMode.CREATE,
        deleteIds: List<String> = emptyList(),
    ): StructureCompileResult {
        val (ir, resolvedCatalogId) = toStructureIrWithCatalog(source, options, mode, deleteIds)
        val normalized =
            if (resolvedCatalogId != null) normalizer.normalizeIr(ir, resolvedCatalogId) else ir
        val effectiveMode =
            if ("upsert" in normalized && mode == StructureCompileMode.CREATE)
                StructureCompileMode.EDIT
            else mode
        val compileOptions =
            StructureCompileOptions(
                mode = effectiveMode,
                surfaceId = options.surfaceId ?: stringOf(normalized["surfaceId"]),
                catalogId = resolvedCatalogId,
            )
        val compiled =
            structureCompiler.compileInternal(
                normalized,
                compileOptions,
                skipBoundsCheck = false,
            )
        val explicitTheme = ir["theme"] as? JsonObject ?: return compiled
        val updatedMessages =
            compiled.messages.map { msg ->
                if (msg is dev.fediim.anysdui.protocol.CreateSurface) {
                    val prevExt = msg.metadata?.extensions ?: JsonObject(emptyMap())
                    val mergedExt =
                        JsonObject(
                            prevExt +
                                (dev.fediim.anysdui.protocol.CreateSurface.ANYSDUI_THEME to
                                    explicitTheme)
                        )
                    val meta =
                        (msg.metadata ?: dev.fediim.anysdui.protocol.A2uiMetadata()).copy(
                            extensions = mergedExt
                        )
                    msg.copy(metadata = meta)
                } else msg
            }
        val themeErrors =
            dev.fediim.anysdui.agent.validation
                .AgentMessageValidator(catalogList, limits)
                .validateReadable(updatedMessages)
        if (themeErrors.isNotEmpty()) {
            throw dev.fediim.anysdui.agent.compile.StructureCompileException(themeErrors)
        }
        return compiled.copy(messages = updatedMessages)
    }

    internal fun toStructureIrWithCatalog(
        source: String,
        options: CallSyntaxOptions = CallSyntaxOptions(),
        mode: StructureCompileMode = StructureCompileMode.CREATE,
        deleteIds: List<String> = emptyList(),
    ): Pair<JsonObject, String?> {
        val file = CallSyntaxAstParser(limits).parse(source)
        return lowerFile(file, options, mode, deleteIds)
    }

    private data class NodeTask(
        val expr: CallExpr,
        val catalogId: String?,
        val enclosingScopes: Set<String>,
        val pointer: String,
        var expanded: Boolean = false,
    )

    private fun lowerFile(
        file: CallFile,
        options: CallSyntaxOptions,
        mode: StructureCompileMode,
        deleteIds: List<String>,
    ): Pair<JsonObject, String?> {
        val stmts = file.statements.filterIsInstance<CallStatement.Expr>().map { it.call }
        if (stmts.isEmpty())
            failValidation(
                "/",
                ModelErrorKind.MISSING_REQUIRED,
                "Call syntax body contains no UI calls.",
            )
        val surfaceCall = stmts.singleOrNull { it.name == "Surface" }
        val editCall = stmts.singleOrNull { it.name == "Edit" }
        val dataStatements = stmts.filter { it.name == "data" || it.name == "dataModel" }
        val rootCalls = stmts.filter {
            it !== surfaceCall && it !== editCall && it.name != "data" && it.name != "dataModel"
        }

        val ir = LinkedHashMap<String, JsonElement>(6)
        val wrapper = surfaceCall ?: editCall
        var resolvedCatalogId =
            options.catalogId ?: file.headerCatalogId ?: schemaIndex.defaultCatalogId
        var resolvedSurfaceId = options.surfaceId ?: file.headerSurfaceId ?: "main"
        val mergedDataModel = LinkedHashMap<String, JsonElement>()

        wrapper?.args?.forEach { arg ->
            when (arg.name) {
                "surfaceId",
                "id" ->
                    if (options.surfaceId == null)
                        stringScalar(arg.value, "/surfaceId")?.let { resolvedSurfaceId = it }
                "catalogId" ->
                    if (options.catalogId == null)
                        stringScalar(arg.value, "/catalogId")?.let { resolvedCatalogId = it }
                "dataModel",
                "data" -> {
                    val obj =
                        lowerDirectValue(arg.value, "/dataModel", limits) as? JsonObject
                            ?: failValidation(
                                "/dataModel",
                                ModelErrorKind.INVALID_VALUE,
                                "dataModel must be an object.",
                            )
                    mergedDataModel.putAll(obj)
                }
                "deleteIds" ->
                    ir["deleteIds"] =
                        lowerDirectValue(arg.value, "/deleteIds", limits) as? JsonArray
                            ?: failValidation(
                                "/deleteIds",
                                ModelErrorKind.INVALID_VALUE,
                                "deleteIds must be a list of strings.",
                            )
                "theme" ->
                    ir["theme"] =
                        lowerDirectValue(arg.value, "/theme", limits) as? JsonObject
                            ?: failValidation(
                                "/theme",
                                ModelErrorKind.INVALID_VALUE,
                                "theme must be an object.",
                            )
                else ->
                    failValidation(
                        "/${sanitizeEchoed(arg.name.orEmpty(), limits.maxEchoedValueChars)}",
                        ModelErrorKind.UNKNOWN_PROPERTY,
                        "Unknown argument '${sanitizeEchoed(arg.name.orEmpty(), limits.maxEchoedValueChars)}' on ${wrapper.name}.",
                    )
            }
        }
        for (dataCall in dataStatements) mergeDataCall(dataCall, mergedDataModel, limits)

        val allDecls =
            if (wrapper != null) {
                if (rootCalls.isNotEmpty())
                    failValidation(
                        "/",
                        ModelErrorKind.INVALID_VALUE,
                        "Top-level calls cannot appear alongside ${wrapper.name}.",
                    )
                wrapper.trailingBlock
                    ?.statements
                    ?.filterIsInstance<CallStatement.Expr>()
                    ?.map { it.call }
                    .orEmpty()
            } else rootCalls
        val nestedDataStatements = allDecls.filter { it.name == "data" || it.name == "dataModel" }
        for (dataCall in nestedDataStatements) mergeDataCall(dataCall, mergedDataModel, limits)
        val effectiveCalls = allDecls.filter { it.name != "data" && it.name != "dataModel" }

        ir["surfaceId"] = JsonPrimitive(resolvedSurfaceId)
        if (resolvedCatalogId != null) ir["catalogId"] = JsonPrimitive(resolvedCatalogId)
        if (mergedDataModel.isNotEmpty()) ir["dataModel"] = JsonObject(mergedDataModel)
        if (deleteIds.isNotEmpty() && "deleteIds" !in ir)
            ir["deleteIds"] = JsonArray(deleteIds.map(::JsonPrimitive))

        val count = IntArray(1)
        if (editCall != null || mode == StructureCompileMode.EDIT) {
            if (effectiveCalls.isEmpty() && deleteIds.isEmpty() && "deleteIds" !in ir) {
                failValidation(
                    "/upsert",
                    ModelErrorKind.MISSING_REQUIRED,
                    "Edit block requires upserts or deleteIds.",
                )
            }
            ir["upsert"] =
                JsonArray(
                    effectiveCalls.mapIndexed { i, c ->
                        lowerTreeIterative(c, resolvedCatalogId, "/upsert/$i", count)
                    }
                )
        } else {
            val rootExpr =
                when (effectiveCalls.size) {
                    0 ->
                        failValidation(
                            "/root",
                            ModelErrorKind.MISSING_REQUIRED,
                            "Surface requires a root component call.",
                        )
                    1 -> effectiveCalls.single()
                    else -> {
                        val container =
                            schemaIndex.defaultVerticalContainer(resolvedCatalogId)
                                ?: failValidation(
                                    "/root",
                                    ModelErrorKind.INVALID_VALUE,
                                    "Multiple root components require a vertical container in catalog '$resolvedCatalogId'.",
                                )
                        CallExpr(
                            container,
                            emptyList(),
                            CallValue.Block(effectiveCalls.map { CallStatement.Expr(it) }),
                        )
                    }
                }
            ir["root"] = lowerTreeIterative(rootExpr, resolvedCatalogId, "/root", count)
        }
        return JsonObject(ir) to resolvedCatalogId
    }

    private fun lowerTreeIterative(
        rootExpr: CallExpr,
        surfaceCatalogId: String?,
        rootPointer: String,
        componentCounter: IntArray,
    ): JsonObject {
        val stack = ArrayDeque<NodeTask>(16)
        val built = HashMap<CallExpr, JsonObject>(32)
        stack.addLast(
            NodeTask(
                rootExpr,
                resolveExprCatalog(rootExpr, surfaceCatalogId, schemaIndex),
                emptySet(),
                rootPointer,
            )
        )

        while (stack.isNotEmpty()) {
            val task = stack.last()
            if (!task.expanded) {
                task.expanded = true
                if (++componentCounter[0] > limits.maxComponentsPerSurface) {
                    failValidation(
                        task.pointer,
                        ModelErrorKind.INVALID_VALUE,
                        "Component count exceeds maxComponentsPerSurface (${limits.maxComponentsPerSurface}).",
                    )
                }
                val childrenToBuild =
                    collectDirectChildCalls(task.expr, task.catalogId, task.enclosingScopes)
                for (idx in childrenToBuild.indices.reversed()) {
                    val (childExpr, childCat, childScopes) = childrenToBuild[idx]
                    stack.addLast(
                        NodeTask(childExpr, childCat, childScopes, "${task.pointer}/$idx")
                    )
                }
            } else {
                stack.removeLast()
                built[task.expr] =
                    nodeAssembler.assembleExprNode(
                        task.expr,
                        task.catalogId,
                        task.enclosingScopes,
                        task.pointer,
                        built,
                        componentCounter,
                    )
            }
        }
        return built.getValue(rootExpr)
    }

    private fun collectDirectChildCalls(
        expr: CallExpr,
        catalogId: String?,
        enclosingScopes: Set<String>,
    ): List<Triple<CallExpr, String?, Set<String>>> {
        val resolveCatalog: (CallExpr, String?) -> String? = { child, fallback ->
            resolveExprCatalog(child, fallback, schemaIndex)
        }
        val out = ArrayList<Triple<CallExpr, String?, Set<String>>>()
        if (expr.name in schemaIndex.compositeRegistry.definitions) {
            val compDef = schemaIndex.compositeRegistry.definitions.getValue(expr.name)
            for (arg in expr.args) {
                if (compDef.properties[arg.name]?.type?.isSlotType == true) {
                    collectFromSlotValue(
                        arg.value,
                        catalogId,
                        emptySet(),
                        resolveCatalog,
                        out,
                    )
                }
            }
            expr.trailingBlock?.let {
                collectFromSlotValue(it, catalogId, emptySet(), resolveCatalog, out)
            }
            return out
        }

        val def = schemaIndex.definitionOf(catalogId, expr.name)
        val ontology = schemaIndex.ontologyOf(catalogId, expr.name)
        val nestedSlots =
            catalogId?.let { schemaIndex.baseIndex.nestedArraySlotKeys(it, expr.name) }.orEmpty()
        val (named, posArgs) = splitArgs(expr)
        val boundKeys = HashSet<String>(named.keys)
        fun collectProp(key: String, value: CallValue) {
            val nextScopes = ontology.propertyScopes[key]?.let(::setOf) ?: emptySet()
            if (schemaIndex.baseIndex.slotKindOf(catalogId, expr.name, key) != null) {
                collectFromSlotValue(value, catalogId, nextScopes, resolveCatalog, out)
            } else {
                collectNestedArrayChildren(
                    key,
                    value,
                    nestedSlots,
                    nextScopes,
                    catalogId,
                    resolveCatalog,
                    out,
                )
            }
        }

        for ((k, v) in named) collectProp(k, v)
        val reservedTrailing =
            if (expr.trailingBlock != null)
                schemaIndex.trailingBodySlot(catalogId, expr.name, boundKeys)?.first
            else null
        val ordered = schemaIndex.orderedParams(catalogId, expr.name)
        var posIdx = 0
        for (pVal in posArgs) {
            if (pVal is CallValue.ModifierChain && def != null && "modifier" in def.properties)
                continue
            val target = nextPositionalKey(ordered, boundKeys, reservedTrailing, posIdx) ?: break
            posIdx = target.second
            collectProp(target.first, pVal)
        }
        if (expr.trailingBlock != null && reservedTrailing != null)
            collectProp(reservedTrailing, expr.trailingBlock)
        return out
    }
}
