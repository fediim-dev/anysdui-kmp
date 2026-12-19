package dev.fediim.anysdui.agent.composite

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal sealed interface IrNormalizeResult {
    class Normalized(val body: List<JsonObject>, val rootId: String) : IrNormalizeResult

    class Error(val phrase: String) : IrNormalizeResult
}

internal val NON_UI_KEYS =
    setOf(
        PROP_MARKER,
        SLOT_MARKER,
        "\$bind",
        "\$event",
        "event",
        "functionCall",
        "@path",
        "@call",
        "@metadata",
        "@accessibility",
        "\$role",
    )

private sealed interface IrFrame

private class UiObjFrame(
    val entries: Iterator<Map.Entry<String, JsonElement>>,
    val out: LinkedHashMap<String, JsonElement>,
    val bodyIndex: Int,
    val isCompositeInstance: Boolean,
    var pendingKey: String? = null,
) : IrFrame

private class PlainObjFrame(
    val entries: Iterator<Map.Entry<String, JsonElement>>,
    val out: LinkedHashMap<String, JsonElement>,
    var pendingKey: String? = null,
) : IrFrame

private class ArrFrame(val items: Iterator<JsonElement>, val out: MutableList<JsonElement>) :
    IrFrame

internal object CompositeIrNormalizer {

    fun normalize(root: JsonObject, maxEchoedChars: Int): IrNormalizeResult {
        val usedStrings = HashSet<String>()
        val seenIds = HashSet<String>()
        collectStringsAndIds(root, usedStrings, seenIds, maxEchoedChars)?.let {
            return IrNormalizeResult.Error(it)
        }
        val rootId =
            stringOrNull(root["id"])
                ?: run {
                    if (!seenIds.add("root"))
                        return IrNormalizeResult.Error("body id root is used twice")
                    "root"
                }

        var partCounter = 1
        fun nextPartId(): String {
            while (true) {
                val cand = "part_${partCounter++}"
                if (cand !in seenIds && cand !in usedStrings) {
                    seenIds.add(cand)
                    return cand
                }
            }
        }

        val body = mutableListOf<JsonObject>()
        val stack = ArrayDeque<IrFrame>()

        fun pushUiNode(node: JsonObject, id: String) {
            val idx = body.size
            body.add(JsonObject(emptyMap()))
            val out = LinkedHashMap<String, JsonElement>().apply { put("id", JsonPrimitive(id)) }
            val isInst = COMPOSITE_KEY in node || DOLLAR_COMPOSITE_KEY in node
            stack.addLast(UiObjFrame(node.entries.iterator(), out, idx, isInst))
        }

        fun transformValue(v: JsonElement, onInline: (JsonElement) -> Unit, onDescend: () -> Unit) {
            when (v) {
                is JsonPrimitive -> onInline(v)
                is JsonObject ->
                    when {
                        markerOf(v) != null -> onInline(v)
                        isUiNode(v) -> {
                            val childId = stringOrNull(v["id"]) ?: nextPartId()
                            onInline(JsonPrimitive(childId))
                            pushUiNode(v, childId)
                        }
                        else -> {
                            onDescend()
                            stack.addLast(PlainObjFrame(v.entries.iterator(), LinkedHashMap()))
                        }
                    }
                is JsonArray -> {
                    onDescend()
                    stack.addLast(ArrFrame(v.iterator(), mutableListOf()))
                }
            }
        }

        pushUiNode(root, rootId)
        while (stack.isNotEmpty()) {
            when (val frame = stack.last()) {
                is UiObjFrame -> {
                    if (!frame.entries.hasNext()) {
                        body[frame.bodyIndex] = JsonObject(frame.out)
                        stack.removeLast()
                        continue
                    }
                    val (key, value) = frame.entries.next()
                    if (key == "id") continue
                    val outKey = if (key == DOLLAR_COMPOSITE_KEY) COMPOSITE_KEY else key
                    if (key in NON_UI_KEYS || (frame.isCompositeInstance && key == "props")) {
                        frame.out[outKey] = value
                    } else {
                        transformValue(
                            value,
                            { frame.out[outKey] = it },
                            { frame.pendingKey = outKey },
                        )
                    }
                }
                is PlainObjFrame -> {
                    if (!frame.entries.hasNext()) {
                        stack.removeLast()
                        deliverIr(stack.last(), JsonObject(frame.out))
                        continue
                    }
                    val (key, value) = frame.entries.next()
                    if (key in NON_UI_KEYS) {
                        frame.out[key] = value
                    } else {
                        transformValue(value, { frame.out[key] = it }, { frame.pendingKey = key })
                    }
                }
                is ArrFrame -> {
                    if (!frame.items.hasNext()) {
                        stack.removeLast()
                        deliverIr(stack.last(), JsonArray(frame.out))
                        continue
                    }
                    transformValue(frame.items.next(), { frame.out.add(it) }, {})
                }
            }
        }
        return IrNormalizeResult.Normalized(body, rootId)
    }
}

private fun deliverIr(parent: IrFrame, element: JsonElement) {
    when (parent) {
        is UiObjFrame -> {
            parent.out[parent.pendingKey!!] = element
            parent.pendingKey = null
        }
        is PlainObjFrame -> {
            parent.out[parent.pendingKey!!] = element
            parent.pendingKey = null
        }
        is ArrFrame -> parent.out.add(element)
    }
}

private fun collectStringsAndIds(
    root: JsonObject,
    usedStrings: MutableSet<String>,
    seenIds: MutableSet<String>,
    maxEchoedChars: Int,
): String? {
    val stack = ArrayDeque<Pair<JsonElement, Boolean>>()
    stack.addLast(root to true)
    while (stack.isNotEmpty()) {
        val (element, collectIds) = stack.removeLast()
        when (element) {
            is JsonPrimitive -> if (element.isString) usedStrings.add(element.content)
            is JsonArray -> for (item in element) stack.addLast(item to collectIds)
            is JsonObject -> {
                if (collectIds && (element === root || isUiNode(element))) {
                    validateUiNode(element, seenIds, maxEchoedChars)?.let {
                        return it
                    }
                }
                val walkUi = collectIds && markerOf(element) == null
                val isInst = COMPOSITE_KEY in element || DOLLAR_COMPOSITE_KEY in element
                for ((key, value) in element) {
                    stack.addLast(
                        value to (walkUi && key !in NON_UI_KEYS && !(isInst && key == "props"))
                    )
                }
            }
        }
    }
    return null
}

private fun validateUiNode(
    node: JsonObject,
    seenIds: MutableSet<String>,
    maxEchoedChars: Int,
): String? {
    val hasComp = "component" in node
    val hasCompo = COMPOSITE_KEY in node
    val hasDollar = DOLLAR_COMPOSITE_KEY in node
    if (hasCompo && hasDollar) return "a root node cannot declare both composite and \$composite"
    if (hasComp && (hasCompo || hasDollar))
        return "a root node cannot declare both component and composite"
    if (!hasComp && !hasCompo && !hasDollar) return "root node must declare component or composite"
    if (hasComp && stringOrNull(node["component"])?.isNotBlank() != true) {
        return "a root node component must be a non-blank string"
    }
    if (hasCompo && stringOrNull(node[COMPOSITE_KEY])?.isNotBlank() != true) {
        return "a root node composite must be a non-blank string"
    }
    if (hasDollar && stringOrNull(node[DOLLAR_COMPOSITE_KEY])?.isNotBlank() != true) {
        return "a root node \$composite must be a non-blank string"
    }
    if ("id" in node) {
        val id =
            stringOrNull(node["id"])?.takeIf { it.isNotBlank() }
                ?: return "a body node needs a non-blank string id"
        if (!seenIds.add(id)) return "body id ${echo(id, maxEchoedChars)} is used twice"
    }
    return null
}

private fun isUiNode(o: JsonObject): Boolean =
    "component" in o || COMPOSITE_KEY in o || DOLLAR_COMPOSITE_KEY in o
