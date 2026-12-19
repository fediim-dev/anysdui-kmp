package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.validation.catalog.RcCatalog

/**
 * Single-pass iterative KMP prefix healer for streaming Compose call syntax.
 *
 * Closes open string literals and delimiter stacks (`()`, `{}`, `[]`), progressively strips
 * trailing incomplete call fragments on syntax/compile errors, and gates every candidate snapshot
 * through `STRICT` [AgentMessageValidator] (`D18`).
 */
internal class PartialCallSyntaxSnapshot(
    catalogs: List<RcCatalog>,
    private val compiler: CallSyntaxToIrCompiler,
    private val limits: AgentLimits = AgentLimits(),
) {
    private val validator = AgentMessageValidator(catalogs.toList(), limits)

    fun parsePartial(
        prefix: String,
        options: CallSyntaxOptions = CallSyntaxOptions(),
    ): List<A2uiMessage>? {
        val trimmed = CallSyntaxParser.stripCallSyntaxFence(prefix).trim()
        if (trimmed.isEmpty() || trimmed.length > limits.maxBlockChars) return null

        var candidate = trimmed
        for (attempt in 0 until MAX_HEAL_PEELS) {
            val healed = healOpenDelimiters(candidate) ?: return null
            val compiled =
                try {
                    compiler.compile(healed, options).messages
                } catch (_: RuntimeException) {
                    null
                }
            if (
                compiled != null &&
                    compiled.isNotEmpty() &&
                    validator.freshSession().validate(compiled).isEmpty()
            ) {
                return compiled
            }
            candidate = peelLastIncompleteTail(candidate) ?: return null
        }
        return null
    }

    private fun healOpenDelimiters(source: String): String? {
        val out = StringBuilder(source.length + 16)
        val delims = ArrayDeque<Char>(16)
        var i = 0
        val n = source.length
        var inString = false
        var inTriple = false
        var inLineComment = false
        var inBlockComment = false
        var escaped = false

        while (i < n) {
            val ch = source[i]
            when {
                inLineComment -> {
                    out.append(ch)
                    if (ch == '\n') inLineComment = false
                }
                inBlockComment -> {
                    out.append(ch)
                    if (ch == '*' && i + 1 < n && source[i + 1] == '/') {
                        out.append('/')
                        i++
                        inBlockComment = false
                    }
                }
                inTriple -> {
                    out.append(ch)
                    if (ch == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"') {
                        out.append("\"\"")
                        i += 2
                        inTriple = false
                    }
                }
                inString -> {
                    if (escaped) {
                        out.append(ch)
                        escaped = false
                    } else if (ch == '\\') {
                        if (i + 1 < n) {
                            out.append(ch)
                            escaped = true
                        }
                    } else if (ch == '"') {
                        out.append(ch)
                        inString = false
                    } else if (ch == '\n' || ch == '\r') {
                        out.append('"')
                        inString = false
                        out.append(ch)
                    } else {
                        out.append(ch)
                    }
                }
                else -> {
                    when {
                        ch == '/' && i + 1 < n && source[i + 1] == '/' -> {
                            out.append("//")
                            i++
                            inLineComment = true
                        }
                        ch == '/' && i + 1 < n && source[i + 1] == '*' -> {
                            out.append("/*")
                            i++
                            inBlockComment = true
                        }
                        ch == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"' -> {
                            out.append("\"\"\"")
                            i += 2
                            inTriple = true
                        }
                        ch == '"' -> {
                            out.append(ch)
                            inString = true
                        }
                        ch == '(' -> {
                            delims.addLast(')')
                            out.append(ch)
                        }
                        ch == '{' -> {
                            delims.addLast('}')
                            out.append(ch)
                        }
                        ch == '[' -> {
                            delims.addLast(']')
                            out.append(ch)
                        }
                        ch == ')' || ch == '}' || ch == ']' -> {
                            if (delims.lastOrNull() == ch) delims.removeLast()
                            out.append(ch)
                        }
                        else -> out.append(ch)
                    }
                }
            }
            i++
        }

        if (inBlockComment) out.append("*/")
        if (inTriple) out.append("\"\"\"")
        if (inString) out.append('"')

        var str = out.toString().trimEnd()
        while (
            str.endsWith(',') ||
                str.endsWith('=') ||
                str.endsWith(':') ||
                str.endsWith('.') ||
                str.endsWith('+')
        ) {
            str = str.dropLast(1).trimEnd()
        }
        val healed = StringBuilder(str.length + delims.size)
        healed.append(str)
        while (delims.isNotEmpty()) {
            healed.append(delims.removeLast())
        }
        return healed.toString()
    }

    private fun peelLastIncompleteTail(source: String): String? {
        var cut = -1
        var inString = false
        var escaped = false
        for (i in source.indices) {
            val ch = source[i]
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true else if (ch == '"') inString = false
                continue
            }
            if (ch == '"') {
                inString = true
                continue
            }
            if (ch == '\n' || ch == ';' || ch == ',') {
                cut = i
            }
        }
        if (cut <= 0) return null
        return source.substring(0, cut).trimEnd()
    }

    companion object {
        private const val MAX_HEAL_PEELS = 5
    }
}
