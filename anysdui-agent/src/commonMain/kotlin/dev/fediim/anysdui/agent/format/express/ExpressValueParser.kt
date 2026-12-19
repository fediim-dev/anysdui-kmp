package dev.fediim.anysdui.agent.format.express

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.sanitizeEchoed
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Parsed call arguments for one `<id> = <Component>(...)` Express statement. */
internal data class ExpressCallArgs(
    val positional: List<JsonElement>,
    val keyword: LinkedHashMap<String, JsonElement>,
)

/**
 * Bounded, zero-recursion lexer and value parser for A2UI Express expressions.
 *
 * Supports quoted strings (including `\b`, `\f`, `\uXXXX`), numbers (including scientific
 * notation), booleans, `null`, `$/pointer` bindings, `@event(...)` shorthands, bare identifiers,
 * arrays `[...]`, and inline objects `{...}` while enforcing [AgentLimits.maxJsonDepth].
 */
internal class ExpressValueParser(private val limits: AgentLimits) {

    fun parseSingleValue(input: String, lineNumber: Int): JsonElement {
        val scanner = Scanner(input, lineNumber, limits)
        val value = scanner.readValue()
        scanner.skipWhitespace()
        if (!scanner.isAtEnd()) scanner.fail("Unexpected trailing token '${scanner.peekSnippet()}'")
        return value
    }

    fun parseCallArgs(input: String, lineNumber: Int): ExpressCallArgs {
        val scanner = Scanner(input, lineNumber, limits)
        val positional = ArrayList<JsonElement>()
        val keyword = LinkedHashMap<String, JsonElement>()
        scanner.skipWhitespace()
        while (!scanner.isAtEnd()) {
            val savedPos = scanner.pos
            val maybeKey = scanner.tryReadKeyBeforeEquals()
            if (maybeKey != null) {
                if (maybeKey in keyword) scanner.fail("Duplicate argument '$maybeKey'")
                keyword[maybeKey] = scanner.readValue()
            } else {
                scanner.pos = savedPos
                if (keyword.isNotEmpty()) {
                    scanner.fail("Positional argument cannot follow keyword arguments")
                }
                positional.add(scanner.readValue())
            }
            scanner.skipWhitespace()
            if (scanner.isAtEnd()) break
            if (scanner.peek() == ',') {
                scanner.pos++
                scanner.skipWhitespace()
                if (scanner.isAtEnd()) break
            } else {
                scanner.fail("Expected ',' or end of arguments near '${scanner.peekSnippet()}'")
            }
        }
        return ExpressCallArgs(positional, keyword)
    }

    private sealed interface Frame {
        class ArrayFrame(val items: ArrayList<JsonElement> = ArrayList()) : Frame

        class ObjectFrame(
            val entries: LinkedHashMap<String, JsonElement> = LinkedHashMap(),
            var pendingKey: String? = null,
        ) : Frame

        class EventFrame(
            var name: String? = null,
            val context: LinkedHashMap<String, JsonElement> = LinkedHashMap(),
            var pendingKey: String? = null,
        ) : Frame
    }

    private class Scanner(
        private val src: String,
        private val line: Int,
        private val limits: AgentLimits,
    ) {
        var pos: Int = 0

        fun isAtEnd(): Boolean = pos >= src.length

        fun peek(): Char = src[pos]

        fun peekSnippet(): String =
            sanitizeEchoed(
                src.substring(pos, minOf(src.length, pos + 24)),
                limits.maxEchoedValueChars,
            )

        fun fail(msg: String): Nothing =
            throw A2uiParseException(
                "Line $line: ${sanitizeEchoed(msg, limits.maxEchoedValueChars)}"
            )

        fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        fun tryReadKeyBeforeEquals(): String? {
            skipWhitespace()
            if (isAtEnd()) return null
            val key =
                if (peek() == '"' || peek() == '\'') readQuotedString()
                else readIdentifierOrNull() ?: return null
            skipWhitespace()
            if (!isAtEnd() && peek() == '=' && (pos + 1 >= src.length || src[pos + 1] != '=')) {
                pos++
                return key
            }
            return null
        }

        fun readValue(): JsonElement {
            val stack = ArrayDeque<Frame>()
            var currentDepth = 0

            fun requireDepth(delta: Int) {
                if (currentDepth + delta > limits.maxJsonDepth) {
                    fail("Express value exceeds maxJsonDepth (${limits.maxJsonDepth})")
                }
            }

            fun deliver(value: JsonElement): JsonElement? {
                var produced = value
                while (stack.isNotEmpty()) {
                    when (val top = stack.last()) {
                        is Frame.ArrayFrame -> {
                            top.items.add(produced)
                            skipWhitespace()
                            if (isAtEnd()) fail("Unclosed '[' array")
                            when (peek()) {
                                ',' -> {
                                    pos++
                                    skipWhitespace()
                                    if (!isAtEnd() && peek() == ']') {
                                        pos++
                                        stack.removeLast()
                                        currentDepth--
                                        produced = JsonArray(top.items)
                                    } else return null
                                }
                                ']' -> {
                                    pos++
                                    stack.removeLast()
                                    currentDepth--
                                    produced = JsonArray(top.items)
                                }
                                else -> fail("Expected ',' or ']' in array near '${peekSnippet()}'")
                            }
                        }
                        is Frame.ObjectFrame -> {
                            val key = top.pendingKey ?: fail("Internal object parser state error")
                            top.entries[key] = produced
                            top.pendingKey = null
                            skipWhitespace()
                            if (isAtEnd()) fail("Unclosed '{' object")
                            when (peek()) {
                                ',' -> {
                                    pos++
                                    skipWhitespace()
                                    if (!isAtEnd() && peek() == '}') {
                                        pos++
                                        stack.removeLast()
                                        currentDepth--
                                        produced = JsonObject(top.entries)
                                    } else {
                                        prepareObjectKey(top)
                                        return null
                                    }
                                }
                                '}' -> {
                                    pos++
                                    stack.removeLast()
                                    currentDepth--
                                    produced = JsonObject(top.entries)
                                }
                                else ->
                                    fail("Expected ',' or '}' in object near '${peekSnippet()}'")
                            }
                        }
                        is Frame.EventFrame -> {
                            val key = top.pendingKey ?: fail("Internal @event parser state error")
                            top.context[key] = produced
                            top.pendingKey = null
                            skipWhitespace()
                            if (isAtEnd()) fail("Unclosed '@event(' action")
                            when (peek()) {
                                ',' -> {
                                    pos++
                                    skipWhitespace()
                                    if (!isAtEnd() && peek() == ')') {
                                        pos++
                                        stack.removeLast()
                                        currentDepth -= 3
                                        produced = finishEvent(top)
                                    } else {
                                        prepareEventContextKey(top)
                                        return null
                                    }
                                }
                                ')' -> {
                                    pos++
                                    stack.removeLast()
                                    currentDepth -= 3
                                    produced = finishEvent(top)
                                }
                                else ->
                                    fail("Expected ',' or ')' in @event near '${peekSnippet()}'")
                            }
                        }
                    }
                }
                return produced
            }

            while (true) {
                skipWhitespace()
                if (isAtEnd()) fail("Expected value")
                val ch = peek()
                when {
                    ch == '[' -> {
                        requireDepth(1)
                        pos++
                        skipWhitespace()
                        if (!isAtEnd() && peek() == ']') {
                            pos++
                            deliver(JsonArray(emptyList()))?.let {
                                return it
                            }
                        } else {
                            currentDepth++
                            stack.addLast(Frame.ArrayFrame())
                        }
                    }
                    ch == '{' -> {
                        requireDepth(1)
                        pos++
                        skipWhitespace()
                        if (!isAtEnd() && peek() == '}') {
                            pos++
                            deliver(JsonObject(emptyMap()))?.let {
                                return it
                            }
                        } else {
                            currentDepth++
                            val frame = Frame.ObjectFrame()
                            prepareObjectKey(frame)
                            stack.addLast(frame)
                        }
                    }
                    ch == '@' && src.startsWith("@event(", pos) -> {
                        pos += "@event(".length
                        skipWhitespace()
                        val eventName =
                            if (!isAtEnd() && (peek() == '"' || peek() == '\'')) readQuotedString()
                            else
                                readIdentifierOrNull() ?: fail("Expected event name in @event(...)")
                        if (eventName.isBlank()) fail("Event name in @event(...) must not be blank")
                        skipWhitespace()
                        if (isAtEnd()) fail("Unclosed '@event(' action")
                        when (peek()) {
                            ')' -> {
                                requireDepth(2) // {"event": {"name": "..."}}
                                pos++
                                val ev = buildJsonObject {
                                    put("event", buildJsonObject { put("name", eventName) })
                                }
                                deliver(ev)?.let {
                                    return it
                                }
                            }
                            ',' -> {
                                pos++
                                skipWhitespace()
                                if (!isAtEnd() && peek() == ')') {
                                    requireDepth(2)
                                    pos++
                                    val ev = buildJsonObject {
                                        put("event", buildJsonObject { put("name", eventName) })
                                    }
                                    deliver(ev)?.let {
                                        return it
                                    }
                                } else {
                                    requireDepth(3) // {"event": {"name": "...", "context": {...}}}
                                    currentDepth += 3
                                    val frame = Frame.EventFrame(name = eventName)
                                    prepareEventContextKey(frame)
                                    stack.addLast(frame)
                                }
                            }
                            else -> fail("Expected ',' or ')' after @event name")
                        }
                    }
                    else -> {
                        val scalar = readScalar(currentDepth)
                        deliver(scalar)?.let {
                            return it
                        }
                    }
                }
            }
        }

        private fun prepareObjectKey(frame: Frame.ObjectFrame) {
            skipWhitespace()
            if (isAtEnd()) fail("Expected object key")
            val key =
                if (peek() == '"' || peek() == '\'') readQuotedString()
                else readIdentifierOrNull() ?: fail("Invalid object key near '${peekSnippet()}'")
            skipWhitespace()
            if (isAtEnd() || peek() != ':') fail("Expected ':' after object key '$key'")
            pos++
            frame.pendingKey = key
        }

        private fun prepareEventContextKey(frame: Frame.EventFrame) {
            skipWhitespace()
            val key = readIdentifierOrNull() ?: fail("Expected context key in @event(...)")
            skipWhitespace()
            if (isAtEnd() || peek() != '=') fail("Expected '=' after @event context key '$key'")
            pos++
            frame.pendingKey = key
        }

        private fun finishEvent(frame: Frame.EventFrame): JsonObject = buildJsonObject {
            put(
                "event",
                buildJsonObject {
                    put("name", frame.name ?: "")
                    if (frame.context.isNotEmpty()) put("context", JsonObject(frame.context))
                },
            )
        }

        private fun readScalar(currentDepth: Int): JsonElement {
            skipWhitespace()
            if (isAtEnd()) fail("Expected scalar value")
            val ch = peek()
            return when {
                ch == '"' || ch == '\'' -> JsonPrimitive(readQuotedString())
                ch == '$' && pos + 1 < src.length && src[pos + 1] == '/' -> {
                    if (currentDepth + 1 > limits.maxJsonDepth) {
                        fail("Express value exceeds maxJsonDepth (${limits.maxJsonDepth})")
                    }
                    pos++ // consume '$'
                    val start = pos
                    while (pos < src.length && !src[pos].isWhitespace() && src[pos] !in ",)]}:") {
                        pos++
                    }
                    val pointer = src.substring(start, pos)
                    if (!isValidJsonPointer(pointer))
                        fail("Invalid JSON Pointer binding '$pointer'")
                    buildJsonObject { put("@path", pointer) }
                }
                ch == '-' || ch.isDigit() -> readNumber()
                else -> {
                    val token =
                        readIdentifierOrNull() ?: fail("Unexpected token near '${peekSnippet()}'")
                    when (token) {
                        "true" -> JsonPrimitive(true)
                        "false" -> JsonPrimitive(false)
                        "null" -> JsonNull
                        else -> JsonPrimitive(token)
                    }
                }
            }
        }

        private fun readQuotedString(): String {
            val quote = src[pos++]
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == quote) return sb.toString()
                if (c == '\\') {
                    if (pos >= src.length) fail("Unterminated escape in string literal")
                    when (val esc = src[pos++]) {
                        '"' -> sb.append('"')
                        '\'' -> sb.append('\'')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > src.length)
                                fail("Incomplete \\u escape in string literal")
                            val hex = src.substring(pos, pos + 4)
                            val code =
                                hex.toIntOrNull(16)
                                    ?: fail("Invalid \\u$hex escape in string literal")
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            fail("Unterminated string literal")
        }

        private fun readNumber(): JsonPrimitive {
            val start = pos
            if (src[pos] == '-') pos++
            var sawDigit = false
            var isFloat = false
            while (pos < src.length && src[pos].isDigit()) {
                sawDigit = true
                pos++
            }
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                var fracDigits = false
                while (pos < src.length && src[pos].isDigit()) {
                    fracDigits = true
                    pos++
                }
                if (!fracDigits) fail("Invalid number near '${peekSnippet()}'")
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                var expDigits = false
                while (pos < src.length && src[pos].isDigit()) {
                    expDigits = true
                    pos++
                }
                if (!expDigits) fail("Invalid exponent in number near '${peekSnippet()}'")
            }
            if (!sawDigit) fail("Invalid number near '${peekSnippet()}'")
            val raw = src.substring(start, pos)
            return if (isFloat) {
                val d =
                    raw.toDoubleOrNull()?.takeIf { it.isFinite() }
                        ?: fail("Invalid floating-point number '$raw'")
                JsonPrimitive(d)
            } else {
                val l = raw.toLongOrNull() ?: fail("Invalid integer '$raw'")
                JsonPrimitive(l)
            }
        }

        private fun readIdentifierOrNull(): String? {
            if (isAtEnd() || !isIdentStart(src[pos])) return null
            val start = pos++
            while (pos < src.length && isIdentPart(src[pos])) pos++
            return src.substring(start, pos)
        }
    }

    companion object {
        internal fun isIdentStart(c: Char): Boolean =
            c.isLetter() || c == '_' || c == '@' || c == '$'

        internal fun isIdentPart(c: Char): Boolean =
            c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' || c == '@'

        internal fun isValidJsonPointer(pointer: String): Boolean {
            if (pointer.isEmpty() || !pointer.startsWith('/')) return false
            for (i in pointer.indices) {
                if (pointer[i] == '~') {
                    val next = pointer.getOrNull(i + 1)
                    if (next != '0' && next != '1') return false
                }
            }
            return true
        }

        internal fun canEmitAsBarePointer(pointer: String): Boolean =
            isValidJsonPointer(pointer) && pointer.none { it.isWhitespace() || it in ",)]}:" }
    }
}
