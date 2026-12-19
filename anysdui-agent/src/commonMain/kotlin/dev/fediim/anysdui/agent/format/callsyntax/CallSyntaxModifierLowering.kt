package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.compile.CatalogSchemaIndex.WeightTarget
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.ModelReadableError
import dev.fediim.anysdui.agent.validation.stringOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Lowers `Modifier.op(...)` chains against schema-driven `ModifierOps` definitions (`$defs`),
 * validating argument names/types and enforcing enclosing slot `x-scope` vs `x-requiresScope`
 * before normalization runs.
 */
internal object CallSyntaxModifierLowering {

    data class OpSpec(
        val opName: String,
        val paramOrder: List<String>,
        val properties: Map<String, JsonObject>,
        val required: Set<String>,
        val requiredScopes: Set<String>?,
        val ownerDoc: JsonObject? = null,
    )

    data class LowerResult(
        val modifierArray: JsonArray,
        val topLevelWeight: JsonElement? = null,
    )

    fun extractOpSpecs(
        schemaIndex: CallSyntaxSchemaIndex,
        catalogId: String?,
        componentName: String,
    ): Map<String, List<OpSpec>> {
        val modProp =
            schemaIndex.definitionOf(catalogId, componentName)?.properties?.get("modifier")
                ?: return emptyMap()
        val (modSchema, modOwnerDoc) =
            schemaIndex.unwrapPropertySchemaWithDoc(catalogId, modProp) ?: return emptyMap()
        val items = modSchema["items"] as? JsonObject ?: return emptyMap()
        val rawPool =
            ((items["anyOf"] as? JsonArray) ?: (items["oneOf"] as? JsonArray))?.mapNotNull {
                it as? JsonObject
            } ?: listOf(items)
        val variants = rawPool.flatMap {
            schemaIndex.collectBranchesWithDocs(catalogId, it, modOwnerDoc)
        }
        val grouped = LinkedHashMap<String, MutableList<OpSpec>>()
        for ((variant, variantDoc) in variants) {
            val props = variant["properties"] as? JsonObject ?: continue
            val opName = stringOf((props["type"] as? JsonObject)?.get("const")) ?: continue
            val paramProps = LinkedHashMap<String, JsonObject>()
            for ((k, v) in props) {
                if (k != "type" && v is JsonObject) paramProps[k] = v
            }
            val req =
                (variant["required"] as? JsonArray)
                    ?.mapNotNull { stringOf(it) }
                    ?.filter { it != "type" }
                    ?.toSet()
                    .orEmpty()
            val primaryAnyOf =
                ((variant["anyOf"] as? JsonArray) ?: (variant["oneOf"] as? JsonArray))
                    ?.firstOrNull()
                    ?.let { (it as? JsonObject)?.get("required") as? JsonArray }
                    ?.mapNotNull { stringOf(it) }
                    ?.toSet()
                    .orEmpty()
            val reqScopes =
                (variant["x-requiresScope"] as? JsonArray)
                    ?.mapNotNull { stringOf(it) }
                    ?.toSet()
                    ?.takeIf { it.isNotEmpty() }
            val ordered =
                paramProps.keys.sortedWith(
                    compareBy<String>({ if (it in req) 0 else if (it in primaryAnyOf) 1 else 2 })
                )
            grouped
                .getOrPut(opName) { ArrayList(2) }
                .add(
                    OpSpec(
                        opName = opName,
                        paramOrder = ordered,
                        properties = paramProps,
                        required = req,
                        requiredScopes = reqScopes,
                        ownerDoc = variantDoc,
                    )
                )
        }
        return grouped
    }

    fun lowerChain(
        chain: CallValue.ModifierChain,
        schemaIndex: CallSyntaxSchemaIndex,
        catalogId: String?,
        componentName: String,
        enclosingScopes: Set<String>,
        pointer: String,
        lowerScalar: (CallValue, JsonObject?, JsonObject?, String) -> JsonElement?,
    ): EitherLowerResult {
        if (chain.ops.isEmpty()) return EitherLowerResult.Ok(LowerResult(JsonArray(emptyList())))
        val specsByOp = extractOpSpecs(schemaIndex, catalogId, componentName)
        if (specsByOp.isEmpty()) {
            return EitherLowerResult.Err(
                ModelReadableError(
                    path = "$pointer/modifier",
                    kind = ModelErrorKind.UNKNOWN_PROPERTY,
                    expected =
                        "Component '$componentName' does not declare a ModifierOps 'modifier' property.",
                )
            )
        }

        val items = ArrayList<JsonObject>(chain.ops.size)
        var topLevelWeight: JsonElement? = null
        val limitEcho = schemaIndex.limits.maxEchoedValueChars

        for ((idx, op) in chain.ops.withIndex()) {
            val opPointer = "$pointer/modifier/$idx"
            if (op.name == "weight" && "weight" !in specsByOp) {
                val weightTarget =
                    schemaIndex.baseIndex.weightApplicationTarget(catalogId, componentName)
                if (weightTarget == WeightTarget.TOP_LEVEL_PROP) {
                    val weightArg =
                        op.args.firstOrNull { it.name == "weight" || it.name == null }?.value
                    val weightEl = weightArg?.let {
                        lowerScalar(it, null, null, "$opPointer/weight")
                    }
                    if (
                        weightEl == null ||
                            (weightEl as? JsonPrimitive)?.content?.toDoubleOrNull() == null
                    ) {
                        return EitherLowerResult.Err(
                            ModelReadableError(
                                path = "$opPointer/weight",
                                kind = ModelErrorKind.INVALID_VALUE,
                                expected = "Modifier.weight expects a numeric weight value.",
                            )
                        )
                    }
                    val propScopes =
                        schemaIndex
                            .ontologyOf(catalogId, componentName)
                            .propertyRequiredScopes["weight"]
                    if (propScopes != null && enclosingScopes.none { it in propScopes }) {
                        return EitherLowerResult.Err(
                            ModelReadableError(
                                path = opPointer,
                                kind = ModelErrorKind.INVALID_VALUE,
                                expected =
                                    "Modifier.weight requires one of scopes $propScopes, but enclosing scopes are $enclosingScopes.",
                            )
                        )
                    }
                    topLevelWeight = weightEl
                    continue
                }
            }

            val spec =
                selectOpSpec(op, specsByOp, enclosingScopes)
                    ?: return EitherLowerResult.Err(
                        buildOpError(op, specsByOp, enclosingScopes, opPointer, limitEcho)
                    )

            val opObj = LinkedHashMap<String, JsonElement>(op.args.size + 1)
            opObj["type"] = JsonPrimitive(spec.opName)
            var positionalIndex = 0
            for (arg in op.args) {
                val targetName =
                    if (arg.name != null) arg.name
                    else
                        resolvePositionalOpParam(spec, op.args.size, positionalIndex++)
                            ?: return EitherLowerResult.Err(
                                ModelReadableError(
                                    path = opPointer,
                                    kind = ModelErrorKind.INVALID_VALUE,
                                    expected =
                                        "Too many positional arguments for Modifier.${op.name} (expected at most ${spec.paramOrder.size}).",
                                )
                            )
                val argSchema = spec.properties[targetName]
                if (argSchema == null) {
                    return EitherLowerResult.Err(
                        ModelReadableError(
                            path = "$opPointer/${sanitizeEchoed(targetName, limitEcho)}",
                            kind = ModelErrorKind.UNKNOWN_PROPERTY,
                            expected =
                                "Unknown argument '${sanitizeEchoed(targetName, limitEcho)}' on Modifier.${spec.opName}; allowed: ${spec.properties.keys}.",
                        )
                    )
                }
                val resolved =
                    lowerScalar(arg.value, argSchema, spec.ownerDoc, "$opPointer/$targetName")
                        ?: return EitherLowerResult.Err(
                            ModelReadableError(
                                path = "$opPointer/$targetName",
                                kind = ModelErrorKind.INVALID_VALUE,
                                expected =
                                    "Invalid value for '$targetName' on Modifier.${spec.opName}.",
                            )
                        )
                opObj[targetName] = resolved
            }

            for (reqKey in spec.required) {
                if (reqKey !in opObj) {
                    return EitherLowerResult.Err(
                        ModelReadableError(
                            path = "$opPointer/$reqKey",
                            kind = ModelErrorKind.MISSING_REQUIRED,
                            expected = "Modifier.${spec.opName} requires '$reqKey'.",
                        )
                    )
                }
            }
            items.add(JsonObject(opObj))
        }

        return EitherLowerResult.Ok(LowerResult(JsonArray(items), topLevelWeight))
    }

    private fun selectOpSpec(
        op: ModifierOpCall,
        specsByOp: Map<String, List<OpSpec>>,
        enclosingScopes: Set<String>,
    ): OpSpec? {
        val candidates =
            if (op.name in ALIGN_FAMILY) ALIGN_FAMILY.flatMap { specsByOp[it].orEmpty() }
            else specsByOp[op.name].orEmpty()
        if (candidates.isEmpty()) return null
        val scopeCompatible = candidates.filter { spec ->
            val req = spec.requiredScopes
            req == null || enclosingScopes.any { it in req }
        }
        val pool = scopeCompatible.ifEmpty {
            return null
        }
        val argVal =
            (op.args.firstOrNull()?.value as? CallValue.Ident)?.leafName
                ?: (op.args.firstOrNull()?.value as? CallValue.Str)?.value
        if (argVal != null) {
            pool
                .firstOrNull { spec ->
                    val alignEnum =
                        (spec.properties["alignment"]?.get("enum") as? JsonArray)
                            ?.mapNotNull { stringOf(it) }
                            .orEmpty()
                    alignEnum.any { it.equals(argVal, ignoreCase = true) }
                }
                ?.let {
                    return it
                }
        }
        return pool.first()
    }

    private fun buildOpError(
        op: ModifierOpCall,
        specsByOp: Map<String, List<OpSpec>>,
        enclosingScopes: Set<String>,
        opPointer: String,
        limitEcho: Int,
    ): ModelReadableError {
        val candidates =
            specsByOp[op.name]
                ?: if (op.name == "align") ALIGN_FAMILY.flatMap { specsByOp[it].orEmpty() }
                else emptyList()
        val safeName = sanitizeEchoed(op.name, limitEcho)
        return if (candidates.isNotEmpty()) {
            val expectedScopes = candidates.mapNotNull { it.requiredScopes }.flatten().distinct()
            ModelReadableError(
                path = opPointer,
                kind = ModelErrorKind.INVALID_VALUE,
                expected =
                    "Modifier.$safeName requires one of scopes $expectedScopes, but enclosing scopes are $enclosingScopes.",
            )
        } else {
            ModelReadableError(
                path = opPointer,
                kind = ModelErrorKind.UNKNOWN_PROPERTY,
                expected = "Unknown Modifier operation '$safeName'.",
            )
        }
    }

    private fun resolvePositionalOpParam(
        spec: OpSpec,
        totalArgs: Int,
        positionalIndex: Int,
    ): String? {
        if (
            spec.opName == "padding" &&
                totalArgs == 2 &&
                "horizontal" in spec.properties &&
                "vertical" in spec.properties
        ) {
            return if (positionalIndex == 0) "horizontal"
            else if (positionalIndex == 1) "vertical" else null
        }
        return spec.paramOrder.getOrNull(positionalIndex)
    }

    sealed interface EitherLowerResult {
        data class Ok(val result: LowerResult) : EitherLowerResult

        data class Err(val error: ModelReadableError) : EitherLowerResult
    }

    private val ALIGN_FAMILY = listOf("align", "alignHorizontally", "alignVertically")
}
