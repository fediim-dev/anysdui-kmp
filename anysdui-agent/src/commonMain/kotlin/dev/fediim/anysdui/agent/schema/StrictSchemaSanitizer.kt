package dev.fediim.anysdui.agent.schema

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeForPrompt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal class StrictSchemaSanitizer(
    private val limits: AgentLimits,
    private val onEnqueueDef: (String) -> Unit,
    private val onEnqueueFunc: (String) -> Unit,
) {
    private sealed interface LowerFrame {
        class Obj(
            val entries: Iterator<Map.Entry<String, JsonElement>>,
            val out: LinkedHashMap<String, JsonElement>,
            val isSchema: Boolean,
            val requiredKeys: Set<String> = emptySet(),
            var pendingKey: String? = null,
        ) : LowerFrame

        class Arr(
            val items: Iterator<JsonElement>,
            val out: ArrayList<JsonElement>,
            val isBranches: Boolean,
        ) : LowerFrame
    }

    fun stripAndLowerSchema(root: JsonObject, depth: Int?, isOwnId: Boolean): JsonObject {
        val stack = ArrayDeque<LowerFrame>()
        stack.addLast(
            LowerFrame.Obj(
                root.entries.iterator(),
                LinkedHashMap(),
                isSchema = true,
                requiredKeys = requiredKeysOf(root),
            )
        )
        var result = root
        while (stack.isNotEmpty()) {
            when (val top = stack.last()) {
                is LowerFrame.Obj ->
                    if (!top.entries.hasNext()) {
                        val finalized = finalizeObject(top.out, top.isSchema)
                        stack.removeLast()
                        if (stack.isEmpty()) result = finalized
                        else deliverLowered(stack.last(), finalized)
                    } else {
                        val (k, v) = top.entries.next()
                        if (top.isSchema && isForbiddenKey(k)) continue
                        if (top.isSchema && k == "oneOf" && v is JsonArray) {
                            top.pendingKey = "anyOf"
                            stack.addLast(
                                LowerFrame.Arr(v.iterator(), ArrayList(), isBranches = true)
                            )
                        } else if (
                            top.isSchema &&
                                k == StrictSchemaBuilder.REF &&
                                v is JsonPrimitive &&
                                v.isString
                        ) {
                            top.out[StrictSchemaBuilder.REF] =
                                JsonPrimitive(rewriteRef(v.content, depth, isOwnId))
                        } else if (top.isSchema && k == "properties" && v is JsonObject) {
                            top.pendingKey = "properties"
                            stack.addLast(
                                LowerFrame.Obj(
                                    filterProperties(v, top.requiredKeys).entries.iterator(),
                                    LinkedHashMap(),
                                    isSchema = false,
                                )
                            )
                        } else {
                            pushChild(stack, top, k, v)
                        }
                    }
                is LowerFrame.Arr ->
                    if (!top.items.hasNext()) {
                        stack.removeLast()
                        deliverLowered(stack.last(), JsonArray(top.out))
                    } else {
                        val item = top.items.next()
                        if (
                            top.isBranches &&
                                item is JsonObject &&
                                (isUnclosableOpenObject(item) || isEmptyEnumSchema(item))
                        ) {
                            continue
                        }
                        when (item) {
                            is JsonPrimitive -> top.out.add(item)
                            is JsonObject ->
                                stack.addLast(
                                    LowerFrame.Obj(
                                        item.entries.iterator(),
                                        LinkedHashMap(),
                                        isSchema = true,
                                        requiredKeys = requiredKeysOf(item),
                                    )
                                )
                            is JsonArray ->
                                stack.addLast(
                                    LowerFrame.Arr(
                                        item.iterator(),
                                        ArrayList(),
                                        isBranches = false,
                                    )
                                )
                        }
                    }
            }
        }
        return result
    }

    private fun pushChild(
        stack: ArrayDeque<LowerFrame>,
        parent: LowerFrame.Obj,
        key: String,
        value: JsonElement,
    ) {
        when (value) {
            is JsonPrimitive -> parent.out[key] = value
            is JsonObject -> {
                parent.pendingKey = key
                stack.addLast(
                    LowerFrame.Obj(
                        value.entries.iterator(),
                        LinkedHashMap(),
                        isSchema = true,
                        requiredKeys = requiredKeysOf(value),
                    )
                )
            }
            is JsonArray -> {
                parent.pendingKey = key
                stack.addLast(
                    LowerFrame.Arr(value.iterator(), ArrayList(), isBranches = key == "anyOf")
                )
            }
        }
    }

    private fun deliverLowered(parent: LowerFrame, value: JsonElement) {
        when (parent) {
            is LowerFrame.Obj -> {
                parent.out[parent.pendingKey!!] = value
                parent.pendingKey = null
            }
            is LowerFrame.Arr -> parent.out.add(value)
        }
    }

    private fun filterProperties(props: JsonObject, reqSet: Set<String>): JsonObject {
        val kept = LinkedHashMap<String, JsonElement>()
        for ((k, v) in props) {
            if (v is JsonObject && isUnclosableOpenObject(v)) {
                require(k !in reqSet) { "Required property '$k' is an unclosable open object" }
                continue
            }
            kept[k] = v
        }
        return JsonObject(kept)
    }

    private fun finalizeObject(
        out: LinkedHashMap<String, JsonElement>,
        isSchema: Boolean,
    ): JsonObject {
        if (!isSchema) return JsonObject(out)
        val branches = out["anyOf"] as? JsonArray
        if (
            branches != null &&
                branches.isNotEmpty() &&
                branches.all {
                    it is JsonObject &&
                        ("properties" in it || StrictSchemaBuilder.REF in it || "type" in it)
                }
        ) {
            val outerReq = (out["required"] as? JsonArray).orEmpty().mapNotNull(::stringOf)
            if (outerReq.isNotEmpty()) {
                out["anyOf"] =
                    JsonArray(
                        branches.map { branch ->
                            val bObj = branch as JsonObject
                            val bProps = bObj["properties"] as? JsonObject ?: return@map bObj
                            val existingReq =
                                (bObj["required"] as? JsonArray).orEmpty().mapNotNull(::stringOf)
                            val mergedReq =
                                (existingReq + outerReq.filter { it in bProps }).distinct()
                            if (mergedReq.size == existingReq.size) bObj
                            else
                                JsonObject(
                                    bObj + ("required" to JsonArray(mergedReq.map(::JsonPrimitive)))
                                )
                        }
                    )
            }
            out.remove("type")
            out.remove("properties")
            out.remove("required")
            out.remove("additionalProperties")
            return JsonObject(out)
        }
        val typeEl = out["type"]
        val hasProps = "properties" in out
        if (!hasProps && typeEl is JsonArray && includesObjectType(typeEl)) {
            val remaining = typeEl.filter { stringOf(it) != "object" }
            if (remaining.isNotEmpty()) {
                out["type"] = if (remaining.size == 1) remaining.first() else JsonArray(remaining)
                out.remove("additionalProperties")
            }
        }
        if (includesObjectType(out["type"]) || hasProps) {
            out["additionalProperties"] = JsonPrimitive(false)
        }
        return JsonObject(out)
    }

    private fun rewriteRef(ref: String, depth: Int?, isOwnId: Boolean): String =
        when {
            ref == "#/\$defs/Child" -> if (depth != null) "#/\$defs/Child_d$depth" else ref
            ref == "#/\$defs/ChildList" -> if (depth != null) "#/\$defs/ChildList_d$depth" else ref
            ref == "#/\$defs/ComponentId" ->
                if (depth != null && !isOwnId) "#/\$defs/Child_d$depth" else "#/\$defs/ComponentId"
            ref.startsWith("#/\$defs/") -> {
                onEnqueueDef(ref.removePrefix("#/\$defs/"))
                ref
            }
            ref.startsWith("#/functions/") -> {
                val fn = ref.removePrefix("#/functions/")
                onEnqueueFunc(fn)
                "#/\$defs/Func_$fn"
            }
            else ->
                throw IllegalArgumentException(
                    "Unsupported \$ref: '${sanitizeForPrompt(ref, limits.maxEchoedValueChars)}'"
                )
        }

    fun hasSlotReference(root: JsonObject): Boolean {
        val stack = ArrayDeque<Pair<JsonElement, Boolean>>()
        stack.addLast(root to false)
        while (stack.isNotEmpty()) {
            val (el, isOwnId) = stack.removeLast()
            when (el) {
                is JsonObject -> {
                    val ref = (el[StrictSchemaBuilder.REF] as? JsonPrimitive)?.content
                    if (
                        ref == "#/\$defs/Child" ||
                            ref == "#/\$defs/ChildList" ||
                            (ref == "#/\$defs/ComponentId" && !isOwnId)
                    ) {
                        return true
                    }
                    val props = el["properties"] as? JsonObject
                    props?.forEach { (k, v) -> stack.addLast(v to (k == "id" && el === root)) }
                    el.forEach { (k, v) -> if (k != "properties") stack.addLast(v to false) }
                }
                is JsonArray -> el.forEach { stack.addLast(it to false) }
                else -> Unit
            }
        }
        return false
    }

    fun assertAcyclicDefs(defs: Map<String, JsonObject>) {
        val edges = defs.mapValues { (_, schema) ->
            val refs = ArrayList<String>()
            val stack = ArrayDeque<JsonElement>()
            stack.addLast(schema)
            while (stack.isNotEmpty()) {
                when (val el = stack.removeLast()) {
                    is JsonObject -> {
                        (el[StrictSchemaBuilder.REF] as? JsonPrimitive)
                            ?.content
                            ?.takeIf { it.startsWith("#/\$defs/") }
                            ?.let { refs += it.removePrefix("#/\$defs/") }
                        el.values.forEach(stack::addLast)
                    }
                    is JsonArray -> el.forEach(stack::addLast)
                    else -> Unit
                }
            }
            refs
        }
        val state = HashMap<String, Int>()
        for (start in defs.keys) {
            if (state[start] == 2) continue
            val stack = ArrayDeque<Pair<String, Iterator<String>>>()
            state[start] = 1
            stack.addLast(start to edges.getValue(start).iterator())
            while (stack.isNotEmpty()) {
                val (node, iter) = stack.last()
                if (!iter.hasNext()) {
                    state[node] = 2
                    stack.removeLast()
                    continue
                }
                val next = iter.next()
                when (state[next]) {
                    1 ->
                        throw IllegalArgumentException(
                            "Cycle detected in schema \$defs at '$node' -> '$next'"
                        )
                    null -> {
                        state[next] = 1
                        stack.addLast(next to edges[next].orEmpty().iterator())
                    }
                }
            }
        }
    }

    fun isUnclosableOpenObject(obj: JsonObject): Boolean {
        if (StrictSchemaBuilder.REF in obj || "anyOf" in obj || "oneOf" in obj) return false
        val hasProps = "properties" in obj
        val typeEl = obj["type"]
        val hasObjType = includesObjectType(typeEl)
        val hasOnlyObjType =
            when (typeEl) {
                is JsonPrimitive -> typeEl.content == "object"
                is JsonArray -> hasObjType && typeEl.none { stringOf(it) != "object" }
                else -> false
            }
        val additional = obj["additionalProperties"]
        val openAdditional = additional != null && additional != JsonPrimitive(false)
        return (hasOnlyObjType && !hasProps) ||
            (openAdditional && !hasProps && !(typeEl is JsonArray && hasObjType && !hasOnlyObjType))
    }

    private fun isEmptyEnumSchema(obj: JsonObject): Boolean =
        (obj["enum"] as? JsonArray)?.isEmpty() == true &&
            obj.keys.all { it == "enum" || it == "description" || it == "type" }

    private fun includesObjectType(typeEl: JsonElement?): Boolean =
        when (typeEl) {
            is JsonPrimitive -> typeEl.content == "object"
            is JsonArray -> typeEl.any { stringOf(it) == "object" }
            else -> false
        }

    private fun requiredKeysOf(obj: JsonObject): Set<String> =
        (obj["required"] as? JsonArray).orEmpty().mapNotNull(::stringOf).toSet()

    private fun isForbiddenKey(key: String) =
        key.startsWith("x-") || key == "returnType" || key == "metadata"

    private fun stringOf(element: JsonElement?) =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content
}
