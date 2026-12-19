package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.assembleCompositeNode
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.assembleRoleNode
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.failValidation
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.lowerDirectValue
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.lowerSchemaTypedValue
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.STRUCTURAL_KEYS
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.validation.CatalogValidator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Assembles lowered IR node objects for individual component, composite, and role calls. */
internal class CallSyntaxNodeAssembler(
    private val schemaIndex: CallSyntaxSchemaIndex,
    private val slotLowering: CallSyntaxSlotLowering,
    private val limits: AgentLimits,
) {
    fun assembleExprNode(
        expr: CallExpr,
        catalogId: String?,
        enclosingScopes: Set<String>,
        pointer: String,
        built: Map<CallExpr, JsonObject>,
        componentCounter: IntArray,
    ): JsonObject {
        if (expr.name in schemaIndex.compositeRegistry.definitions)
            return assembleCompositeNode(expr, built, schemaIndex, limits)
        if (expr.name == "role" || expr.name == "Role")
            return assembleRoleNode(expr, limits, pointer)
        val def =
            schemaIndex.definitionOf(catalogId, expr.name)
                ?: failValidation(
                    pointer,
                    ModelErrorKind.UNKNOWN_COMPONENT,
                    "Unknown component '${sanitizeEchoed(expr.name, limits.maxEchoedValueChars)}' in catalog '$catalogId'.",
                    unknownName = expr.name,
                    allowed =
                        schemaIndex.validatorsById[catalogId]?.components?.keys?.toList().orEmpty(),
                )

        val out = LinkedHashMap<String, JsonElement>(expr.args.size + 4)
        out["component"] = JsonPrimitive(expr.name)
        val (named, posArgs) = splitArgs(expr)
        val boundProps = HashSet<String>()
        val bundledTheme = LinkedHashMap<String, JsonElement>()
        val hasThemeProp = "theme" in def.properties

        for ((rawKey, valAst) in named) {
            when (rawKey) {
                "id" -> out["id"] = lowerDirectValue(valAst, "$pointer/id", limits)
                "catalogId",
                "@catalogId" ->
                    out["@catalogId"] = lowerDirectValue(valAst, "$pointer/@catalogId", limits)
                "accessibility",
                "@accessibility" ->
                    out[
                        if ("accessibility" in def.properties) "accessibility"
                        else "@accessibility"] =
                        lowerDirectValue(valAst, "$pointer/@accessibility", limits)
                "checks",
                "@checks" ->
                    out[if ("checks" in def.properties) "checks" else "@checks"] =
                        lowerDirectValue(valAst, "$pointer/@checks", limits)
                "modifier" -> {
                    applyModifierArg(valAst, catalogId, expr.name, enclosingScopes, pointer, out)
                    boundProps.add("modifier")
                }
                else -> {
                    val propDef = def.properties[rawKey]
                    if (propDef != null) {
                        bindPropertyValue(
                            rawKey,
                            valAst,
                            propDef,
                            catalogId,
                            pointer,
                            out,
                            built,
                            componentCounter,
                        )
                        boundProps.add(rawKey)
                    } else if (
                        hasThemeProp &&
                            isThemeSubProp(catalogId, def.properties.getValue("theme"), rawKey)
                    ) {
                        bundledTheme[rawKey] =
                            lowerDirectValue(valAst, "$pointer/theme/$rawKey", limits)
                        boundProps.add("theme")
                    } else {
                        failValidation(
                            "$pointer/${sanitizeEchoed(rawKey, limits.maxEchoedValueChars)}",
                            ModelErrorKind.UNKNOWN_PROPERTY,
                            "Unknown parameter '${sanitizeEchoed(rawKey, limits.maxEchoedValueChars)}' on ${expr.name}.",
                            unknownName = rawKey,
                            allowed = (def.properties.keys - setOf("component", "id")).sorted(),
                        )
                    }
                }
            }
        }
        if (bundledTheme.isNotEmpty() && "theme" !in out) out["theme"] = JsonObject(bundledTheme)

        val reservedTrailing =
            if (expr.trailingBlock != null)
                schemaIndex.trailingBodySlot(catalogId, expr.name, boundProps)?.first
            else null
        if (expr.trailingBlock != null && reservedTrailing == null) {
            failValidation(
                pointer,
                ModelErrorKind.INVALID_VALUE,
                "${expr.name} does not declare a child slot for a trailing '{ ... }' block.",
            )
        }

        val ordered = schemaIndex.orderedParams(catalogId, expr.name)
        var posIdx = 0
        for (pVal in posArgs) {
            if (
                pVal is CallValue.ModifierChain &&
                    "modifier" in def.properties &&
                    "modifier" !in out
            ) {
                applyModifierArg(pVal, catalogId, expr.name, enclosingScopes, pointer, out)
                boundProps.add("modifier")
                continue
            }
            val next =
                nextPositionalKey(ordered, boundProps, reservedTrailing, posIdx)
                    ?: failValidation(
                        pointer,
                        ModelErrorKind.INVALID_VALUE,
                        "Too many positional arguments on ${expr.name}.",
                    )
            posIdx = next.second
            bindPropertyValue(
                next.first,
                pVal,
                def.properties.getValue(next.first),
                catalogId,
                pointer,
                out,
                built,
                componentCounter,
            )
            boundProps.add(next.first)
        }
        if (expr.trailingBlock != null && reservedTrailing != null) {
            bindPropertyValue(
                reservedTrailing,
                expr.trailingBlock,
                def.properties.getValue(reservedTrailing),
                catalogId,
                pointer,
                out,
                built,
                componentCounter,
            )
            boundProps.add(reservedTrailing)
        }
        for (reqKey in def.required) {
            if (reqKey != "component" && reqKey != "id" && reqKey !in out) {
                failValidation(
                    "$pointer/$reqKey",
                    ModelErrorKind.MISSING_REQUIRED,
                    "${expr.name} requires property '$reqKey'.",
                )
            }
        }
        return JsonObject(out)
    }

    private fun bindPropertyValue(
        key: String,
        valAst: CallValue,
        propDef: CatalogValidator.PropertyDefinition,
        catalogId: String?,
        pointer: String,
        out: MutableMap<String, JsonElement>,
        built: Map<CallExpr, JsonObject>,
        componentCounter: IntArray,
    ) {
        val propPtr = "$pointer/$key"
        val compName = stringOf(out["component"]).orEmpty()
        val slotKind = schemaIndex.baseIndex.slotKindOf(catalogId, compName, key)
        if (slotKind != null) {
            out[key] =
                slotLowering.lowerSlotValue(
                    valAst,
                    slotKind,
                    catalogId,
                    propPtr,
                    built,
                    componentCounter,
                )
            return
        }
        val nestedSlots = catalogId?.let {
            schemaIndex.baseIndex.nestedArraySlotKeys(it, compName)[key]
        }
        if (nestedSlots != null && valAst is CallValue.ListLit) {
            out[key] =
                JsonArray(
                    valAst.items.mapIndexed { idx, item ->
                        if (item is CallValue.MapLit) {
                            JsonObject(
                                item.entries.associate { (fk, fv) ->
                                    fk to
                                        if (fk in nestedSlots)
                                            slotLowering.lowerSlotValue(
                                                fv,
                                                "Child",
                                                catalogId,
                                                "$propPtr/$idx/$fk",
                                                built,
                                                componentCounter,
                                            )
                                        else lowerDirectValue(fv, "$propPtr/$idx/$fk", limits)
                                }
                            )
                        } else lowerDirectValue(item, "$propPtr/$idx", limits)
                    }
                )
            return
        }
        val unwrapped = schemaIndex.unwrapPropertySchemaWithDoc(catalogId, propDef)
        out[key] =
            lowerSchemaTypedValue(
                valAst,
                unwrapped?.first,
                catalogId,
                propPtr,
                schemaIndex,
                limits,
                ownerDoc = unwrapped?.second,
            )
    }

    private fun applyModifierArg(
        valAst: CallValue,
        catalogId: String?,
        compName: String,
        scopes: Set<String>,
        pointer: String,
        out: MutableMap<String, JsonElement>,
    ) {
        val chain =
            valAst as? CallValue.ModifierChain
                ?: failValidation(
                    "$pointer/modifier",
                    ModelErrorKind.INVALID_VALUE,
                    "modifier must be a Modifier.op(...) chain.",
                )
        when (
            val res =
                CallSyntaxModifierLowering.lowerChain(
                    chain,
                    schemaIndex,
                    catalogId,
                    compName,
                    scopes,
                    pointer,
                ) { v, schema, ownerDoc, ptr ->
                    lowerSchemaTypedValue(
                        v,
                        schema,
                        catalogId,
                        ptr,
                        schemaIndex,
                        limits,
                        ownerDoc = ownerDoc,
                    )
                }
        ) {
            is CallSyntaxModifierLowering.EitherLowerResult.Err ->
                throw StructureCompileException(listOf(res.error))
            is CallSyntaxModifierLowering.EitherLowerResult.Ok -> {
                if (res.result.modifierArray.isNotEmpty())
                    out["modifier"] = res.result.modifierArray
                res.result.topLevelWeight?.let { if ("weight" !in out) out["weight"] = it }
            }
        }
    }

    private fun isThemeSubProp(
        catalogId: String?,
        themeProp: CatalogValidator.PropertyDefinition,
        key: String,
    ): Boolean =
        (schemaIndex.unwrapPropertySchema(catalogId, themeProp)?.get("properties") as? JsonObject)
            ?.containsKey(key) == true

    companion object {
        fun resolveExprCatalog(
            expr: CallExpr,
            fallbackCatalogId: String?,
            schemaIndex: CallSyntaxSchemaIndex,
        ): String? {
            val explicitStr =
                (expr.args.firstOrNull { it.name == "catalogId" || it.name == "@catalogId" }?.value
                        as? CallValue.Str)
                    ?.value
            return explicitStr ?: schemaIndex.resolveCatalogId(expr.name, fallbackCatalogId)
        }

        fun splitArgs(expr: CallExpr): Pair<Map<String, CallValue>, List<CallValue>> {
            val named = LinkedHashMap<String, CallValue>(expr.args.size)
            val pos = ArrayList<CallValue>(expr.args.size)
            for (arg in expr.args) if (arg.name != null) named[arg.name] = arg.value
            else pos.add(arg.value)
            return named to pos
        }

        fun nextPositionalKey(
            ordered: List<String>,
            bound: Set<String>,
            reservedTrailing: String?,
            startIdx: Int,
        ): Pair<String, Int>? {
            var idx = startIdx
            while (idx < ordered.size) {
                val cand = ordered[idx++]
                if (
                    cand !in bound &&
                        cand != reservedTrailing &&
                        cand !in STRUCTURAL_KEYS &&
                        cand != "modifier"
                )
                    return cand to idx
            }
            return null
        }
    }
}
