package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.failValidation
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.lowerSchemaTypedValue
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxValueLowering.stringScalar
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Lowers Child / ChildList slot AST values (blocks, `items(...)` templates, and bare literals) into
 * IR nodes.
 */
internal class CallSyntaxSlotLowering(
    private val schemaIndex: CallSyntaxSchemaIndex,
    private val limits: AgentLimits,
) {
    fun lowerSlotValue(
        value: CallValue,
        slotKind: String,
        catalogId: String?,
        pointer: String,
        built: Map<CallExpr, JsonObject>,
        componentCounter: IntArray,
    ): JsonElement {
        if (slotKind == "ChildList") {
            val stmts =
                when (value) {
                    is CallValue.Block -> value.statements.filterIsInstance<CallStatement.Expr>()
                    is CallValue.Call -> listOf(CallStatement.Expr(value.expr))
                    is CallValue.ListLit ->
                        return JsonArray(
                            value.items.mapIndexed { i, it ->
                                lowerSlotValue(
                                    it,
                                    "Child",
                                    catalogId,
                                    "$pointer/$i",
                                    built,
                                    componentCounter,
                                )
                            }
                        )
                    else ->
                        return JsonArray(
                            listOf(
                                synthesizeDisplayChild(value, catalogId, pointer, componentCounter)
                            )
                        )
                }
            val itemsCall = stmts.singleOrNull { it.call.name == "items" }
            if (itemsCall != null) {
                if (stmts.size != 1)
                    failValidation(
                        pointer,
                        ModelErrorKind.INVALID_VALUE,
                        "items(...) cannot be combined with sibling calls in one block.",
                    )
                val path =
                    stringScalar(
                        itemsCall.call.args
                            .firstOrNull { it.name == null || it.name == "path" }
                            ?.value,
                        "$pointer/path",
                    )
                        ?: failValidation(
                            "$pointer/path",
                            ModelErrorKind.MISSING_REQUIRED,
                            "items(...) requires a data path string.",
                        )
                val tpls =
                    itemsCall.call.trailingBlock
                        ?.statements
                        .orEmpty()
                        .filterIsInstance<CallStatement.Expr>()
                        .map { it.call }
                val tplNode =
                    when (tpls.size) {
                        0 ->
                            failValidation(
                                "$pointer/template",
                                ModelErrorKind.MISSING_REQUIRED,
                                "items(...) requires a template body.",
                            )
                        1 -> built.getValue(tpls.single())
                        else ->
                            wrapMultipleChildren(
                                tpls.map { built.getValue(it) },
                                catalogId,
                                pointer,
                                componentCounter,
                            )
                    }
                return JsonObject(mapOf("path" to JsonPrimitive(path), "template" to tplNode))
            }
            if (stmts.any { it.call.name == "items" })
                failValidation(
                    pointer,
                    ModelErrorKind.INVALID_VALUE,
                    "items(...) must be the sole statement in a ChildList block.",
                )
            return JsonArray(
                stmts.mapIndexed { idx, s ->
                    if (s.call.name == "bind" || s.call.name == "event")
                        synthesizeDisplayChild(
                            CallValue.Call(s.call),
                            catalogId,
                            "$pointer/$idx",
                            componentCounter,
                        )
                    else built.getValue(s.call)
                }
            )
        }
        return when (value) {
            is CallValue.Call ->
                if (value.expr.name == "bind" || value.expr.name == "event")
                    synthesizeDisplayChild(value, catalogId, pointer, componentCounter)
                else built.getValue(value.expr)
            is CallValue.Block -> {
                val calls = value.statements.filterIsInstance<CallStatement.Expr>().map { it.call }
                when (calls.size) {
                    0 ->
                        failValidation(
                            pointer,
                            ModelErrorKind.INVALID_VALUE,
                            "Single Child slot cannot be empty.",
                        )
                    1 ->
                        if (calls[0].name == "bind" || calls[0].name == "event")
                            synthesizeDisplayChild(
                                CallValue.Call(calls[0]),
                                catalogId,
                                pointer,
                                componentCounter,
                            )
                        else built.getValue(calls[0])
                    else ->
                        wrapMultipleChildren(
                            calls.map { built.getValue(it) },
                            catalogId,
                            pointer,
                            componentCounter,
                        )
                }
            }
            else -> synthesizeDisplayChild(value, catalogId, pointer, componentCounter)
        }
    }

    private fun wrapMultipleChildren(
        children: List<JsonObject>,
        catalogId: String?,
        pointer: String,
        counter: IntArray,
    ): JsonObject {
        val container =
            schemaIndex.defaultVerticalContainer(catalogId)
                ?: failValidation(
                    pointer,
                    ModelErrorKind.INVALID_VALUE,
                    "Cannot wrap multiple children without a vertical container in catalog '$catalogId'.",
                )
        if (++counter[0] > limits.maxComponentsPerSurface)
            failValidation(
                pointer,
                ModelErrorKind.INVALID_VALUE,
                "Component count exceeds maxComponentsPerSurface (${limits.maxComponentsPerSurface}).",
            )
        val listSlot =
            schemaIndex
                .childSlotsOf(catalogId, container)
                .firstOrNull { it.second == "ChildList" }
                ?.first
                ?: failValidation(
                    pointer,
                    ModelErrorKind.INVALID_VALUE,
                    "Container '$container' has no ChildList slot.",
                )
        return JsonObject(
            mapOf("component" to JsonPrimitive(container), listSlot to JsonArray(children))
        )
    }

    private fun synthesizeDisplayChild(
        value: CallValue,
        catalogId: String?,
        pointer: String,
        counter: IntArray,
    ): JsonObject {
        val display =
            schemaIndex.displayComponent(catalogId)
                ?: failValidation(
                    pointer,
                    ModelErrorKind.INVALID_VALUE,
                    "Catalog '$catalogId' declares no display component to lower bare literal child.",
                )
        if (++counter[0] > limits.maxComponentsPerSurface)
            failValidation(
                pointer,
                ModelErrorKind.INVALID_VALUE,
                "Component count exceeds maxComponentsPerSurface (${limits.maxComponentsPerSurface}).",
            )
        val unwrapped =
            schemaIndex.unwrapPropertySchemaWithDoc(
                catalogId,
                schemaIndex.definitionOf(catalogId, display.first)?.properties?.get(display.second),
            )
        return JsonObject(
            mapOf(
                "component" to JsonPrimitive(display.first),
                display.second to
                    lowerSchemaTypedValue(
                        value,
                        unwrapped?.first,
                        catalogId,
                        pointer,
                        schemaIndex,
                        limits,
                        ownerDoc = unwrapped?.second,
                    ),
            )
        )
    }
}
