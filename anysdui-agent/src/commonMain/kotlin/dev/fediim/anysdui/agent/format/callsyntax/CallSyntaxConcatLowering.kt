package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Iterative lowering for Call Syntax `+` concatenation: all-literal chains fold to `JsonPrimitive`;
 * mixed `Str`/`bind(...)` chains lower to A2UI v1.0 `{"@call":"formatString","args":{"value":...}}`
 * with escaping for literal `${` and trailing backslashes preceding `bind(...)`.
 */
internal object CallSyntaxConcatLowering {
    private const val ERR_OPERAND =
        "Only string literals and bind(\"/path\") are supported in '+' concatenation."
    private const val ERR_BIND = "bind(...) requires a non-blank pointer string."

    fun foldStaticOrNull(concat: CallValue.Concat): String? {
        val sb = StringBuilder()
        for (part in flatten(concat)) sb.append((part as? CallValue.Str)?.value ?: return null)
        return sb.toString()
    }

    fun lower(concat: CallValue.Concat, pointer: String, limits: AgentLimits): JsonElement {
        val flat = flatten(concat)
        if (flat.isEmpty()) return JsonPrimitive("")
        val segments = ArrayList<Pair<Boolean, String>>(flat.size) // (isBind, textOrPath)
        var hasBind = false
        for (part in flat) {
            when (part) {
                is CallValue.Str -> {
                    val last = segments.lastOrNull()
                    if (last != null && !last.first) {
                        segments[segments.lastIndex] = false to (last.second + part.value)
                    } else segments.add(false to part.value)
                }
                is CallValue.Call -> {
                    if (part.expr.name != "bind" || part.expr.trailingBlock != null) {
                        CallSyntaxValueLowering.failValidation(
                            pointer,
                            ModelErrorKind.INVALID_VALUE,
                            ERR_OPERAND,
                        )
                    }
                    hasBind = true
                    segments.add(true to extractBindPath(part.expr, pointer))
                }
                else ->
                    CallSyntaxValueLowering.failValidation(
                        pointer,
                        ModelErrorKind.INVALID_VALUE,
                        ERR_OPERAND,
                    )
            }
        }
        if (!hasBind) return JsonPrimitive(segments.joinToString("") { it.second })
        val sb = StringBuilder()
        for (idx in segments.indices) {
            val (isBind, text) = segments[idx]
            if (isBind) {
                sb.append("\${").append(text).append('}')
            } else {
                var bs = 0
                if (idx + 1 < segments.size && segments[idx + 1].first) {
                    var k = text.length - 1
                    while (k >= 0 && text[k] == '\\') {
                        bs++
                        k--
                    }
                }
                sb.append(text.substring(0, text.length - bs).replace("\${", "\\\${"))
                repeat(bs) { sb.append("\${'\\\\'}") }
            }
            if (sb.length > limits.maxBlockChars) {
                CallSyntaxValueLowering.failValidation(
                    pointer,
                    ModelErrorKind.INVALID_VALUE,
                    "Concatenated template exceeds maxBlockChars (${limits.maxBlockChars}).",
                )
            }
        }
        return JsonObject(
            mapOf(
                "@call" to JsonPrimitive("formatString"),
                "args" to JsonObject(mapOf("value" to JsonPrimitive(sb.toString()))),
            )
        )
    }

    private fun flatten(root: CallValue.Concat): List<CallValue> {
        val out = ArrayList<CallValue>(root.parts.size)
        val stack = ArrayDeque<CallValue>(root.parts.size)
        for (i in root.parts.indices.reversed()) stack.addLast(root.parts[i])
        while (stack.isNotEmpty()) {
            when (val cur = stack.removeLast()) {
                is CallValue.Concat ->
                    for (i in cur.parts.indices.reversed()) stack.addLast(cur.parts[i])
                else -> out.add(cur)
            }
        }
        return out
    }

    private fun extractBindPath(expr: CallExpr, pointer: String): String {
        val rawArg = expr.args.firstOrNull { it.name == null || it.name == "path" }?.value
        val path =
            when (rawArg) {
                is CallValue.Str -> rawArg.value
                is CallValue.Concat -> foldStaticOrNull(rawArg)
                else -> null
            }?.takeIf { it.isNotBlank() }
        return path
            ?: CallSyntaxValueLowering.failValidation(
                pointer,
                ModelErrorKind.INVALID_VALUE,
                ERR_BIND,
            )
    }
}
