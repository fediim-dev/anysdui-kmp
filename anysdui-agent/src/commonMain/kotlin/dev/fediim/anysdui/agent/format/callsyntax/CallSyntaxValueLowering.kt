package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.ModelReadableError
import dev.fediim.anysdui.agent.validation.stringOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Iterative scalar, directive (`bind`/`event`), enum/token coercion, and pre-normalization
 * primitive validation helpers for [CallSyntaxToIrCompiler].
 */
internal object CallSyntaxValueLowering {

    fun lowerSchemaTypedValue(
        value: CallValue,
        schema: JsonObject?,
        catalogId: String?,
        pointer: String,
        schemaIndex: CallSyntaxSchemaIndex,
        limits: AgentLimits,
        ownerDoc: JsonObject? = null,
    ): JsonElement {
        val normalizedValue =
            if (value is CallValue.Concat) {
                CallSyntaxConcatLowering.foldStaticOrNull(value)?.let(CallValue::Str) ?: value
            } else {
                value
            }
        if (normalizedValue is CallValue.Ident || normalizedValue is CallValue.Str) {
            when (
                val match =
                    schemaIndex.matchTokenOrEnum(
                        catalogId = catalogId,
                        schema = schema,
                        identParts = (normalizedValue as? CallValue.Ident)?.parts,
                        rawString = (normalizedValue as? CallValue.Str)?.value,
                        ownerDoc = ownerDoc,
                    )
            ) {
                is CallSyntaxSchemaIndex.TokenMatch.Coerced -> return match.element
                is CallSyntaxSchemaIndex.TokenMatch.Rejected ->
                    failValidation(
                        pointer,
                        ModelErrorKind.INVALID_ENUM,
                        "Value does not match allowed enum or token values at $pointer.",
                    )
                is CallSyntaxSchemaIndex.TokenMatch.Direct -> Unit
            }
        }
        val lowered = lowerDirectValue(normalizedValue, pointer, limits)
        validatePrimitiveAgainstSchema(lowered, schema, catalogId, pointer, schemaIndex, ownerDoc)
        return lowered
    }

    fun validatePrimitiveAgainstSchema(
        el: JsonElement,
        schema: JsonObject?,
        catalogId: String?,
        pointer: String,
        schemaIndex: CallSyntaxSchemaIndex,
        ownerDoc: JsonObject? = null,
    ) {
        if (schema == null) return
        val branches = schemaIndex.collectBranches(catalogId, schema, ownerDoc)
        if (branches.isEmpty()) return
        val acceptedTypes = buildSet {
            for (b in branches) {
                stringOf(b["type"])?.let { add(it) }
                if ((b["enum"] as? JsonArray)?.any { stringOf(it) != null } == true) {
                    add("string")
                }
                (b["const"] as? JsonPrimitive)?.let { c ->
                    if (c.isString) add("string")
                    else if (c.booleanOrNull != null) add("boolean")
                    else if (c.longOrNull != null || c.doubleOrNull != null) add("number")
                }
            }
        }
        if (acceptedTypes.isEmpty()) return
        when (el) {
            is JsonPrimitive -> {
                if (el.isString) {
                    if ("string" !in acceptedTypes) {
                        failValidation(
                            pointer,
                            ModelErrorKind.INVALID_VALUE,
                            "Expected ${acceptedTypes.joinToString("/")} but got string at $pointer.",
                        )
                    }
                } else if (el.booleanOrNull != null) {
                    if ("boolean" !in acceptedTypes) {
                        failValidation(
                            pointer,
                            ModelErrorKind.INVALID_VALUE,
                            "Expected ${acceptedTypes.joinToString("/")} but got boolean at $pointer.",
                        )
                    }
                } else if (el.longOrNull != null || el.doubleOrNull != null) {
                    if ("number" !in acceptedTypes && "integer" !in acceptedTypes) {
                        failValidation(
                            pointer,
                            ModelErrorKind.INVALID_VALUE,
                            "Expected ${acceptedTypes.joinToString("/")} but got number at $pointer.",
                        )
                    }
                    if (
                        "integer" in acceptedTypes &&
                            "number" !in acceptedTypes &&
                            el.longOrNull == null
                    ) {
                        failValidation(
                            pointer,
                            ModelErrorKind.INVALID_VALUE,
                            "Expected integer at $pointer.",
                        )
                    }
                }
            }
            is JsonObject -> {
                val isDirective = "@path" in el || "@call" in el || "event" in el || "call" in el
                if (!isDirective && "object" !in acceptedTypes) {
                    failValidation(
                        pointer,
                        ModelErrorKind.INVALID_VALUE,
                        "Expected ${acceptedTypes.joinToString("/")} but got object at $pointer.",
                    )
                }
            }
            is JsonArray ->
                if ("array" !in acceptedTypes) {
                    failValidation(
                        pointer,
                        ModelErrorKind.INVALID_VALUE,
                        "Expected ${acceptedTypes.joinToString("/")} but got array at $pointer.",
                    )
                }
        }
    }

    fun lowerDirectValue(value: CallValue, pointer: String, limits: AgentLimits): JsonElement {
        val stack = ArrayDeque<Pair<CallValue, Boolean>>(8)
        val out = HashMap<CallValue, JsonElement>(8)
        stack.addLast(value to false)
        while (stack.isNotEmpty()) {
            val (cur, done) = stack.removeLast()
            if (!done) {
                when (cur) {
                    is CallValue.ListLit -> {
                        stack.addLast(cur to true)
                        for (i in cur.items.indices.reversed()) stack.addLast(cur.items[i] to false)
                    }
                    is CallValue.MapLit -> {
                        stack.addLast(cur to true)
                        for (i in cur.entries.indices.reversed()) {
                            stack.addLast(cur.entries[i].second to false)
                        }
                    }
                    is CallValue.Call -> {
                        if (cur.expr.name == "event" || cur.expr.name == "bind") {
                            stack.addLast(cur to true)
                            for (a in cur.expr.args.reversed()) stack.addLast(a.value to false)
                        } else {
                            failValidation(
                                pointer,
                                ModelErrorKind.INVALID_VALUE,
                                "Unexpected nested call '${sanitizeEchoed(cur.expr.name, limits.maxEchoedValueChars)}' in scalar position.",
                            )
                        }
                    }
                    is CallValue.Concat ->
                        out[cur] = CallSyntaxConcatLowering.lower(cur, pointer, limits)
                    else -> out[cur] = lowerAtom(cur, pointer, limits)
                }
            } else {
                out[cur] =
                    when (cur) {
                        is CallValue.ListLit -> JsonArray(cur.items.map { out.getValue(it) })
                        is CallValue.MapLit ->
                            JsonObject(cur.entries.associate { (k, v) -> k to out.getValue(v) })
                        is CallValue.Call -> lowerCallDirective(cur.expr, out, pointer)
                        else -> lowerAtom(cur, pointer, limits)
                    }
            }
        }
        return out.getValue(value)
    }

    private fun lowerCallDirective(
        expr: CallExpr,
        out: Map<CallValue, JsonElement>,
        pointer: String,
    ): JsonElement {
        if (expr.name == "bind") {
            val pathEl =
                expr.args
                    .firstOrNull { it.name == null || it.name == "path" }
                    ?.let { out.getValue(it.value) }
                    ?.let(::stringOf)
                    ?.takeIf { it.isNotBlank() }
                    ?: failValidation(
                        pointer,
                        ModelErrorKind.INVALID_VALUE,
                        "bind(...) requires a non-blank pointer string.",
                    )
            return JsonObject(mapOf("@path" to JsonPrimitive(pathEl)))
        }
        val nameEl =
            expr.args
                .firstOrNull { it.name == null || it.name == "name" }
                ?.let { out.getValue(it.value) }
                ?.let(::stringOf)
                ?.takeIf { it.isNotBlank() }
                ?: failValidation(
                    pointer,
                    ModelErrorKind.INVALID_VALUE,
                    "event(...) requires a non-blank action name.",
                )
        val ctxArg =
            expr.args.firstOrNull {
                it.name == "context" ||
                    (it.name == null && expr.args.size > 1 && it !== expr.args.first())
            }
        val eventMap = LinkedHashMap<String, JsonElement>(2)
        eventMap["name"] = JsonPrimitive(nameEl)
        if (ctxArg != null) {
            val ctxObj =
                out.getValue(ctxArg.value) as? JsonObject
                    ?: failValidation(
                        "$pointer/context",
                        ModelErrorKind.INVALID_VALUE,
                        "event context must be an object.",
                    )
            eventMap["context"] = ctxObj
        }
        return JsonObject(mapOf("event" to JsonObject(eventMap)))
    }

    private fun lowerAtom(value: CallValue, pointer: String, limits: AgentLimits): JsonElement =
        when (value) {
            is CallValue.Str -> JsonPrimitive(value.value)
            is CallValue.Num ->
                when {
                    value.isInteger && value.longValue != null -> JsonPrimitive(value.longValue)
                    value.doubleValue != null -> JsonPrimitive(value.doubleValue)
                    else ->
                        failValidation(
                            pointer,
                            ModelErrorKind.INVALID_VALUE,
                            "Invalid number '${sanitizeEchoed(value.raw, limits.maxEchoedValueChars)}'.",
                        )
                }
            is CallValue.Bool -> JsonPrimitive(value.value)
            CallValue.NullVal -> JsonNull
            is CallValue.Ident -> JsonPrimitive(value.fullName)
            is CallValue.Block ->
                if (value.statements.isEmpty()) JsonObject(emptyMap())
                else
                    failValidation(
                        pointer,
                        ModelErrorKind.INVALID_VALUE,
                        "Unexpected block value in scalar position.",
                    )
            else ->
                failValidation(
                    pointer,
                    ModelErrorKind.INVALID_VALUE,
                    "Unsupported value at $pointer.",
                )
        }

    fun stringScalar(value: CallValue?, pointer: String): String? =
        when (value) {
            is CallValue.Str -> value.value
            is CallValue.Concat ->
                CallSyntaxConcatLowering.foldStaticOrNull(value)
                    ?: failValidation(
                        pointer,
                        ModelErrorKind.INVALID_VALUE,
                        "Expected string literal at $pointer.",
                    )
            null -> null
            else ->
                failValidation(
                    pointer,
                    ModelErrorKind.INVALID_VALUE,
                    "Expected string literal at $pointer.",
                )
        }

    fun assembleCompositeNode(
        expr: CallExpr,
        built: Map<CallExpr, JsonObject>,
        schemaIndex: CallSyntaxSchemaIndex,
        limits: AgentLimits,
    ): JsonObject {
        val out =
            LinkedHashMap<String, JsonElement>(4).apply {
                put("\$composite", JsonPrimitive(expr.name))
            }
        val def = schemaIndex.compositeRegistry.definitions.getValue(expr.name)
        val props = LinkedHashMap<String, JsonElement>()
        val slots = LinkedHashMap<String, JsonElement>()
        for (arg in expr.args) {
            val name = arg.name ?: def.properties.keys.firstOrNull() ?: "children"
            if (name == "id") out["id"] = lowerDirectValue(arg.value, "/$name", limits)
            else if (def.properties[name]?.type?.isSlotType == true) {
                val nodes =
                    when (val v = arg.value) {
                        is CallValue.Block ->
                            v.statements.filterIsInstance<CallStatement.Expr>().map {
                                built.getValue(it.call)
                            }
                        is CallValue.Call -> listOf(built.getValue(v.expr))
                        else -> emptyList()
                    }
                slots[name] = JsonArray(nodes)
            } else props[name] = lowerDirectValue(arg.value, "/$name", limits)
        }
        expr.trailingBlock?.let { blk ->
            val slotName =
                def.properties.values.firstOrNull { it.type.isSlotType }?.name ?: "children"
            slots[slotName] =
                JsonArray(
                    blk.statements.filterIsInstance<CallStatement.Expr>().map {
                        built.getValue(it.call)
                    }
                )
        }
        if (props.isNotEmpty()) out["props"] = JsonObject(props)
        if (slots.isNotEmpty()) out["slots"] = JsonObject(slots)
        return JsonObject(out)
    }

    fun assembleRoleNode(expr: CallExpr, limits: AgentLimits, pointer: String): JsonObject {
        val roleStr =
            expr.args
                .firstOrNull { it.name == null || it.name == "role" || it.name == "\$role" }
                ?.let { stringScalar(it.value, pointer) }
                ?: failValidation(
                    pointer,
                    ModelErrorKind.MISSING_REQUIRED,
                    "role(...) requires a string role name.",
                )
        val out =
            LinkedHashMap<String, JsonElement>(4).apply { put("\$role", JsonPrimitive(roleStr)) }
        for (arg in expr.args) {
            val k = arg.name ?: continue
            if (k != "role" && k != "\$role")
                out[k] = lowerDirectValue(arg.value, "$pointer/$k", limits)
        }
        return JsonObject(out)
    }

    fun mergeDataCall(call: CallExpr, out: MutableMap<String, JsonElement>, limits: AgentLimits) {
        if (call.name == "dataModel") {
            val obj =
                call.args.firstOrNull()?.value?.let {
                    lowerDirectValue(it, "/dataModel", limits) as? JsonObject
                }
                    ?: failValidation(
                        "/dataModel",
                        ModelErrorKind.INVALID_VALUE,
                        "dataModel(...) requires an object literal.",
                    )
            out.putAll(obj)
            return
        }
        val path =
            stringScalar(call.args.getOrNull(0)?.value, "/dataModel")
                ?: failValidation(
                    "/dataModel",
                    ModelErrorKind.MISSING_REQUIRED,
                    "data(path, value) requires a pointer path.",
                )
        val valAst =
            call.args.getOrNull(1)?.value
                ?: failValidation(
                    "/dataModel",
                    ModelErrorKind.MISSING_REQUIRED,
                    "data(path, value) requires a value argument.",
                )
        val lowered = lowerDirectValue(valAst, "/dataModel", limits)
        val segs = path.trimStart('/').split('/').filter { it.isNotEmpty() }
        if (segs.isEmpty()) {
            val obj =
                lowered as? JsonObject
                    ?: failValidation(
                        "/dataModel",
                        ModelErrorKind.INVALID_VALUE,
                        "Root dataModel update must be an object.",
                    )
            out.putAll(obj)
        } else out[segs.singleOrNull() ?: path.trimStart('/')] = lowered
    }

    fun collectNestedArrayChildren(
        key: String,
        value: CallValue,
        nestedSlots: Map<String, Set<String>>,
        nextScopes: Set<String>,
        fallbackCatalog: String?,
        resolveCatalog: (CallExpr, String?) -> String?,
        out: MutableList<Triple<CallExpr, String?, Set<String>>>,
    ) {
        val itemSlots = nestedSlots[key] ?: return
        val listLit = value as? CallValue.ListLit ?: return
        for (item in listLit.items) {
            val mapLit = item as? CallValue.MapLit ?: continue
            for ((fk, fv) in mapLit.entries) {
                if (fk in itemSlots) {
                    collectFromSlotValue(fv, fallbackCatalog, nextScopes, resolveCatalog, out)
                }
            }
        }
    }

    fun collectFromSlotValue(
        value: CallValue,
        parentCatalog: String?,
        childScopes: Set<String>,
        resolveCatalog: (CallExpr, String?) -> String?,
        out: MutableList<Triple<CallExpr, String?, Set<String>>>,
    ) {
        val calls =
            when (value) {
                is CallValue.Call -> listOf(value.expr)
                is CallValue.Block ->
                    value.statements.filterIsInstance<CallStatement.Expr>().map { it.call }
                else -> return
            }
        for (c in calls) {
            if (c.name == "items") {
                c.trailingBlock
                    ?.statements
                    .orEmpty()
                    .filterIsInstance<CallStatement.Expr>()
                    .forEach {
                        out.add(
                            Triple(it.call, resolveCatalog(it.call, parentCatalog), childScopes)
                        )
                    }
            } else if (c.name != "bind" && c.name != "event") {
                out.add(Triple(c, resolveCatalog(c, parentCatalog), childScopes))
            }
        }
    }

    fun failValidation(
        path: String,
        kind: ModelErrorKind,
        message: String,
        unknownName: String? = null,
        allowed: List<String> = emptyList(),
    ): Nothing {
        throw StructureCompileException(
            listOf(
                ModelReadableError(
                    path = path,
                    kind = kind,
                    expected = message,
                    unknownName = unknownName,
                    allowed = allowed,
                )
            )
        )
    }
}
