package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.validation.STRUCTURAL_KEYS
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Iterative schema-driven decompiler rendering A2UI v1.0 wire messages back to concise
 * Compose-style call syntax via [CallSyntaxSchemaIndex].
 */
internal class CallSyntaxDecompiler(
    private val schemaIndex: CallSyntaxSchemaIndex,
    private val limits: AgentLimits = AgentLimits(),
) {
    private sealed interface RenderStep {
        data class Node(val id: String, val indent: Int) : RenderStep

        data class Raw(val text: String) : RenderStep
    }

    fun decompile(messages: List<A2uiMessage>, includeSurfaceWrapper: Boolean = false): String {
        val create = messages.filterIsInstance<CreateSurface>().firstOrNull()
        val components = LinkedHashMap<String, JsonObject>()
        val dataUpdates = messages.filterIsInstance<UpdateDataModel>()
        for (update in messages.filterIsInstance<UpdateComponents>()) {
            for (comp in update.components) {
                val id = stringOf(comp["id"]) ?: continue
                components[id] = comp
            }
        }
        if (components.isEmpty()) return ""

        val catalogId = create?.catalogId ?: schemaIndex.defaultCatalogId
        val sb = StringBuilder()

        val rootId = if ("root" in components) "root" else components.keys.first()
        val createTheme =
            create?.metadata?.extensions?.get(CreateSurface.ANYSDUI_THEME) as? JsonObject
        val hasTheme = createTheme != null && createTheme.isNotEmpty()
        val needsSurface =
            includeSurfaceWrapper ||
                dataUpdates.isNotEmpty() ||
                hasTheme ||
                (create != null &&
                    (create.surfaceId != "main" ||
                        (catalogId != null && catalogId != schemaIndex.defaultCatalogId)))

        val baseIndent: Int
        if (needsSurface) {
            sb.append("Surface(")
            val surfaceArgs = ArrayList<String>()
            create?.surfaceId?.let { surfaceArgs.add("surfaceId = ${quoteString(it)}") }
            catalogId?.let { surfaceArgs.add("catalogId = ${quoteString(it)}") }
            createTheme
                ?.takeIf { it.isNotEmpty() }
                ?.let {
                    surfaceArgs.add("theme = ${renderMapLiteral(it)}")
                }
            if (dataUpdates.size == 1 && dataUpdates[0].path == "/") {
                surfaceArgs.add("dataModel = ${renderPlainValue(dataUpdates[0].value)}")
            }
            sb.append(surfaceArgs.joinToString(", "))
            sb.appendLine(") {")
            if (dataUpdates.size > 1 || (dataUpdates.size == 1 && dataUpdates[0].path != "/")) {
                for (upd in dataUpdates) {
                    sb.appendLine(
                        "  data(${quoteString(upd.path)}, ${renderPlainValue(upd.value)})"
                    )
                }
            }
            baseIndent = 1
        } else {
            baseIndent = 0
        }

        val visited = HashSet<String>(components.size)
        val emitted = renderNodeIterative(rootId, baseIndent, catalogId, components, visited)
        sb.append(emitted)
        if (needsSurface) {
            if (!emitted.endsWith('\n')) sb.append('\n')
            sb.append('}')
        }
        return sb.toString().trimEnd()
    }

    private fun renderNodeIterative(
        rootId: String,
        baseIndent: Int,
        surfaceCatalogId: String?,
        components: Map<String, JsonObject>,
        visited: MutableSet<String> = HashSet(components.size),
    ): String {
        val sb = StringBuilder()
        val stack = ArrayDeque<RenderStep>(32)
        stack.addLast(RenderStep.Node(rootId, baseIndent))

        while (stack.isNotEmpty()) {
            when (val step = stack.removeLast()) {
                is RenderStep.Raw -> sb.append(step.text)
                is RenderStep.Node -> {
                    val comp = components[step.id]
                    if (comp == null || !visited.add(step.id)) {
                        if (comp == null) {
                            sb.append("  ".repeat(step.indent))
                            sb.appendLine("/* unresolved '${step.id}' */")
                        }
                        continue
                    }
                    val compName = stringOf(comp["component"]) ?: "Unknown"
                    val explicitCatalog =
                        stringOf(comp["@catalogId"]) ?: stringOf(comp["catalogId"])
                    val compCatalog =
                        explicitCatalog ?: schemaIndex.resolveCatalogId(compName, surfaceCatalogId)
                    val ordered = schemaIndex.orderedParams(compCatalog, compName)
                    val allSlots = schemaIndex.childSlotsOf(compCatalog, compName).toMap()
                    val trailingSlot = selectTrailingSlotForDecompile(comp, allSlots.keys)
                    val nestedSlots =
                        compCatalog
                            ?.let { schemaIndex.baseIndex.nestedArraySlotKeys(it, compName) }
                            .orEmpty()

                    val args = ArrayList<String>()
                    val consumed = HashSet<String>()
                    consumed.addAll(STRUCTURAL_KEYS)
                    consumed.add("component")
                    trailingSlot?.let { consumed.add(it) }

                    var allowPositional = true
                    for (param in ordered) {
                        if (param in consumed || param == "modifier") continue
                        if (param !in comp) {
                            allowPositional = false
                            continue
                        }
                        val v = comp.getValue(param)
                        if (param in allSlots) {
                            val renderedSlot =
                                if (
                                    v is JsonObject &&
                                        "path" in v &&
                                        ("componentId" in v || "template" in v)
                                ) {
                                    allowPositional = false
                                    val pathStr = stringOf(v["path"]).orEmpty()
                                    val tplId = stringOf(v["componentId"])
                                    if (tplId != null && tplId in components) {
                                        val inner =
                                            renderNodeIterative(
                                                    tplId,
                                                    step.indent + 1,
                                                    surfaceCatalogId,
                                                    components,
                                                    visited,
                                                )
                                                .trimEnd()
                                        "$param = { items(${quoteString(pathStr)}) {\n$inner\n${"  ".repeat(step.indent)}} }"
                                    } else {
                                        "$param = ${renderValue(v)}"
                                    }
                                } else {
                                    allowPositional = false
                                    renderNamedSlotArg(
                                        param,
                                        v,
                                        step.indent,
                                        surfaceCatalogId,
                                        components,
                                        visited,
                                    )
                                }
                            args.add(renderedSlot)
                            consumed.add(param)
                            continue
                        }
                        val formattedVal =
                            if (param in nestedSlots && v is JsonArray) {
                                renderNestedSlotArray(
                                    v,
                                    nestedSlots.getValue(param),
                                    step.indent,
                                    surfaceCatalogId,
                                    components,
                                    visited,
                                )
                            } else {
                                renderValue(v)
                            }
                        if (allowPositional) {
                            args.add(formattedVal)
                        } else {
                            args.add("$param = $formattedVal")
                        }
                        consumed.add(param)
                    }

                    for ((k, v) in comp) {
                        if (k == "@catalogId") {
                            args.add("catalogId = ${renderValue(v)}")
                            continue
                        }
                        if (k in consumed || k in STRUCTURAL_KEYS || k == "modifier") continue
                        val argName =
                            when (k) {
                                "@accessibility" -> "accessibility"
                                "@checks" -> "checks"
                                else -> if (k.startsWith("@")) continue else k
                            }
                        val rendered =
                            if (k in nestedSlots && v is JsonArray) {
                                renderNestedSlotArray(
                                    v,
                                    nestedSlots.getValue(k),
                                    step.indent,
                                    surfaceCatalogId,
                                    components,
                                    visited,
                                )
                            } else renderValue(v)
                        args.add("$argName = $rendered")
                    }

                    (comp["modifier"] as? JsonArray)
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { modArr ->
                            args.add("modifier = ${renderModifierChain(modArr)}")
                        }

                    val indentStr = "  ".repeat(step.indent)
                    sb.append(indentStr).append(compName)
                    if (args.isNotEmpty() || trailingSlot == null) {
                        sb.append('(').append(args.joinToString(", ")).append(')')
                    }

                    if (trailingSlot != null) {
                        val slotVal = comp.getValue(trailingSlot)
                        emitTrailingBlock(
                            sb = sb,
                            slotVal = slotVal,
                            indent = step.indent,
                            stack = stack,
                            surfaceCatalogId = surfaceCatalogId,
                            components = components,
                        )
                    } else {
                        sb.append('\n')
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun emitTrailingBlock(
        sb: StringBuilder,
        slotVal: JsonElement,
        indent: Int,
        stack: ArrayDeque<RenderStep>,
        surfaceCatalogId: String?,
        components: Map<String, JsonObject>,
    ) {
        val indentStr = "  ".repeat(indent)
        when {
            slotVal is JsonObject &&
                "path" in slotVal &&
                ("componentId" in slotVal || "template" in slotVal) -> {
                val pathStr = stringOf(slotVal["path"]).orEmpty()
                val tplId = stringOf(slotVal["componentId"])
                sb.appendLine(" {")
                val childIndent = "  ".repeat(indent + 1)
                sb.appendLine("${childIndent}items(${quoteString(pathStr)}) {")
                stack.addLast(RenderStep.Raw("$indentStr}\n"))
                stack.addLast(RenderStep.Raw("$childIndent}\n"))
                if (tplId != null && tplId in components) {
                    stack.addLast(RenderStep.Node(tplId, indent + 2))
                }
            }
            slotVal is JsonArray -> {
                if (slotVal.isEmpty()) {
                    sb.appendLine(" {}")
                } else {
                    sb.appendLine(" {")
                    stack.addLast(RenderStep.Raw("$indentStr}\n"))
                    for (i in slotVal.indices.reversed()) {
                        val cid = stringOf(slotVal[i]) ?: continue
                        stack.addLast(RenderStep.Node(cid, indent + 1))
                    }
                }
            }
            slotVal is JsonPrimitive && slotVal.isString -> {
                sb.appendLine(" {")
                stack.addLast(RenderStep.Raw("$indentStr}\n"))
                stack.addLast(RenderStep.Node(slotVal.content, indent + 1))
            }
            else -> sb.append('\n')
        }
        @Suppress("UNUSED_VARIABLE") val unused = surfaceCatalogId to components
    }

    private fun selectTrailingSlotForDecompile(
        comp: JsonObject,
        slotNames: Set<String>,
    ): String? {
        val present = slotNames.filter { it in comp }
        if (present.isEmpty()) return null
        for (pref in BODY_SLOT_PRIORITY) {
            if (pref in present) return pref
        }
        return present.last()
    }

    private fun renderNamedSlotArg(
        param: String,
        v: JsonElement,
        indent: Int,
        surfaceCatalogId: String?,
        components: Map<String, JsonObject>,
        visited: MutableSet<String>,
    ): String {
        val ids =
            when (v) {
                is JsonPrimitive -> if (v.isString) listOf(v.content) else emptyList()
                is JsonArray -> v.mapNotNull { stringOf(it) }
                else -> emptyList()
            }
        if (ids.isEmpty()) return "$param = {}"
        val inner =
            ids.joinToString("\n") { id ->
                renderNodeIterative(id, indent + 1, surfaceCatalogId, components, visited).trimEnd()
            }
        return "$param = {\n$inner\n${"  ".repeat(indent)}}"
    }

    private fun renderNestedSlotArray(
        arr: JsonArray,
        slotFields: Set<String>,
        indent: Int,
        surfaceCatalogId: String?,
        components: Map<String, JsonObject>,
        visited: MutableSet<String>,
    ): String {
        val rendered = arr.map { el ->
            val obj = el as? JsonObject ?: return@map renderValue(el)
            val fields =
                obj.entries.joinToString(", ") { (k, fv) ->
                    if (
                        k in slotFields &&
                            fv is JsonPrimitive &&
                            fv.isString &&
                            fv.content in components
                    ) {
                        val inline =
                            renderNodeIterative(
                                    fv.content,
                                    0,
                                    surfaceCatalogId,
                                    components,
                                    visited,
                                )
                                .trim()
                        "$k = { $inline }"
                    } else {
                        "$k = ${renderValue(fv)}"
                    }
                }
            "{ $fields }"
        }
        return "[${rendered.joinToString(", ")}]"
    }

    private fun renderModifierChain(modArr: JsonArray): String {
        val parts = ArrayList<String>(modArr.size + 1)
        parts.add("Modifier")
        for (el in modArr) {
            val obj = el as? JsonObject ?: continue
            val opName = stringOf(obj["type"]) ?: continue
            val args =
                obj.entries
                    .filter { it.key != "type" }
                    .joinToString(", ") { (k, v) -> "$k = ${renderPlainValue(v)}" }
            parts.add("$opName($args)")
        }
        return parts.joinToString(".")
    }

    private fun renderValue(el: JsonElement): String {
        if (el is JsonObject) {
            val pathStr = stringOf(el["@path"])
            if (pathStr != null && el.size == 1) return "bind(${quoteString(pathStr)})"
            val evObj = el["event"] as? JsonObject
            if (evObj != null && el.size == 1) {
                val evName = stringOf(evObj["name"]).orEmpty()
                val ctxObj = evObj["context"] as? JsonObject
                return if (ctxObj != null && ctxObj.isNotEmpty()) {
                    "event(${quoteString(evName)}, ${renderMapLiteral(ctxObj)})"
                } else {
                    "event(${quoteString(evName)})"
                }
            }
            val tokenType = stringOf(el["type"])
            val tokenVal = el["value"]
            if (tokenType != null && tokenVal is JsonPrimitive && el.size == 2) {
                return renderPlainValue(tokenVal)
            }
            return renderMapLiteral(el)
        }
        return renderPlainValue(el)
    }

    private fun renderPlainValue(el: JsonElement): String =
        when (el) {
            is JsonPrimitive ->
                when {
                    el.isString -> quoteString(el.content)
                    el.booleanOrNull != null -> el.content
                    else -> el.content
                }
            JsonNull -> "null"
            is JsonArray -> "[${el.joinToString(", ") { renderValue(it) }}]"
            is JsonObject -> renderMapLiteral(el)
        }

    private fun renderMapLiteral(obj: JsonObject): String =
        "{ ${obj.entries.joinToString(", ") { (k, v) -> "$k = ${renderValue(v)}" }} }"

    private fun quoteString(value: String): String =
        buildString(value.length + 2) {
            append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
            append('"')
        }

    companion object {
        private val BODY_SLOT_PRIORITY = listOf("children", "content", "child", "body", "items")
    }
}
