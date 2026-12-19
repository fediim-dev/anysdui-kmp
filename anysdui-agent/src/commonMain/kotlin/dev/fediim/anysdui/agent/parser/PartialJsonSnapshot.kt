package dev.fediim.anysdui.agent.parser

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure, non-recursive KMP parser that closes a truncated JSON object or array prefix into a valid
 * [JsonElement] suitable for incremental compilation during LLM streaming.
 *
 * Complete values are always preserved. Inside an open array, a trailing incomplete object without
 * completed nested containers is dropped so partial leaf components do not break `STRICT`
 * compilation; open ancestor containers that already hold completed children are kept and closed.
 * Enforces `maxDepth` (default [MAX_JSON_DEPTH]) and optional [AgentLimits.maxBlockChars],
 * returning `null` when the prefix exceeds limits, contains invalid JSON syntax, or has not started
 * a JSON object or array.
 *
 * reversible · confirm at the tag gate
 */
object PartialJsonSnapshot {

    /**
     * Closes [prefix] as a partial [JsonObject] within [maxDepth], or returns `null` when not an
     * object prefix, over depth, or syntactically invalid.
     *
     * reversible · confirm at the tag gate
     */
    fun parse(prefix: String, maxDepth: Int = MAX_JSON_DEPTH): JsonObject? =
        parseElement(prefix, maxDepth) as? JsonObject

    /**
     * Closes [prefix] as a partial [JsonObject] bounded by [limits], returning `null` if [prefix]
     * exceeds [AgentLimits.maxBlockChars] or [AgentLimits.maxJsonDepth].
     *
     * reversible · confirm at the tag gate
     */
    fun parse(prefix: String, limits: AgentLimits): JsonObject? =
        parseElement(prefix, limits) as? JsonObject

    /**
     * Closes [prefix] as a partial [JsonArray] within [maxDepth], or returns `null` when not an
     * array prefix, over depth, or syntactically invalid.
     *
     * reversible · confirm at the tag gate
     */
    fun parseArray(prefix: String, maxDepth: Int = MAX_JSON_DEPTH): JsonArray? =
        parseElement(prefix, maxDepth) as? JsonArray

    /**
     * Closes [prefix] as a partial [JsonArray] bounded by [limits], returning `null` if [prefix]
     * exceeds [AgentLimits.maxBlockChars] or [AgentLimits.maxJsonDepth].
     *
     * reversible · confirm at the tag gate
     */
    fun parseArray(prefix: String, limits: AgentLimits): JsonArray? =
        parseElement(prefix, limits) as? JsonArray

    /**
     * Closes a truncated JSON `{...}` or `[...]` [prefix] into a [JsonElement] bounded by
     * [maxDepth].
     *
     * reversible · confirm at the tag gate
     */
    fun parseElement(prefix: String, maxDepth: Int = MAX_JSON_DEPTH): JsonElement? {
        if (maxDepth < 1) return null
        return Scanner(prefix, maxDepth).parseRootElement()
    }

    /**
     * Closes a truncated JSON `{...}` or `[...]` [prefix] bounded by [limits.maxBlockChars] and
     * [limits.maxJsonDepth].
     *
     * reversible · confirm at the tag gate
     */
    fun parseElement(prefix: String, limits: AgentLimits): JsonElement? {
        if (prefix.length > limits.maxBlockChars) return null
        return parseElement(prefix, limits.maxJsonDepth)
    }

    private sealed interface Frame {
        class Obj(
            val entries: LinkedHashMap<String, JsonElement> = LinkedHashMap(),
            var pendingKey: String? = null,
            var expect: ObjExpect = ObjExpect.KEY_OR_END,
        ) : Frame

        class Arr(
            val items: ArrayList<JsonElement> = ArrayList(),
            var expect: ArrExpect = ArrExpect.VALUE_OR_END,
        ) : Frame
    }

    private enum class ObjExpect {
        KEY_OR_END,
        KEY,
        COLON,
        VALUE,
        COMMA_OR_END,
    }

    private enum class ArrExpect {
        VALUE_OR_END,
        VALUE,
        COMMA_OR_END,
    }

    private class Scanner(private val src: String, private val maxDepth: Int) {
        private var pos = 0
        private var syntaxError = false
        private val stack = ArrayDeque<Frame>()
        private var rootResult: JsonElement? = null

        fun parseRootElement(): JsonElement? {
            skipWs()
            if (pos >= src.length) return null
            val rootFrame =
                when (src[pos]) {
                    '{' -> {
                        pos++
                        Frame.Obj()
                    }
                    '[' -> {
                        pos++
                        Frame.Arr()
                    }
                    else -> return null
                }
            stack.addLast(rootFrame)

            while (stack.isNotEmpty()) {
                skipWs()
                if (pos >= src.length) {
                    return unwindOpenFrames()
                }
                when (val top = stack.last()) {
                    is Frame.Obj -> if (!stepObject(top)) return null
                    is Frame.Arr -> if (!stepArray(top)) return null
                }
            }
            return rootResult
        }

        private fun stepObject(obj: Frame.Obj): Boolean {
            val c = src[pos]
            when (obj.expect) {
                ObjExpect.KEY_OR_END -> {
                    if (c == '}') {
                        pos++
                        return closeFrame(JsonObject(obj.entries))
                    }
                    if (c != '"') return false
                    val key = readString() ?: return if (syntaxError) false else finishOnTruncated()
                    obj.pendingKey = key
                    obj.expect = ObjExpect.COLON
                    return true
                }
                ObjExpect.KEY -> {
                    if (c != '"') return false
                    val key = readString() ?: return if (syntaxError) false else finishOnTruncated()
                    obj.pendingKey = key
                    obj.expect = ObjExpect.COLON
                    return true
                }
                ObjExpect.COLON -> {
                    if (c != ':') return false
                    pos++
                    obj.expect = ObjExpect.VALUE
                    return true
                }
                ObjExpect.VALUE -> return readValue()
                ObjExpect.COMMA_OR_END -> {
                    when (c) {
                        ',' -> {
                            pos++
                            obj.expect = ObjExpect.KEY
                            return true
                        }
                        '}' -> {
                            pos++
                            return closeFrame(JsonObject(obj.entries))
                        }
                        else -> return false
                    }
                }
            }
        }

        private fun stepArray(arr: Frame.Arr): Boolean {
            val c = src[pos]
            when (arr.expect) {
                ArrExpect.VALUE_OR_END -> {
                    if (c == ']') {
                        pos++
                        return closeFrame(JsonArray(arr.items))
                    }
                    return readValue()
                }
                ArrExpect.VALUE -> return readValue()
                ArrExpect.COMMA_OR_END -> {
                    when (c) {
                        ',' -> {
                            pos++
                            arr.expect = ArrExpect.VALUE
                            return true
                        }
                        ']' -> {
                            pos++
                            return closeFrame(JsonArray(arr.items))
                        }
                        else -> return false
                    }
                }
            }
        }

        private fun readValue(): Boolean {
            val c = src[pos]
            return when (c) {
                '{' -> {
                    if (stack.size >= maxDepth) return false
                    pos++
                    stack.addLast(Frame.Obj())
                    true
                }
                '[' -> {
                    if (stack.size >= maxDepth) return false
                    pos++
                    stack.addLast(Frame.Arr())
                    true
                }
                '"' -> {
                    val str = readString() ?: return if (syntaxError) false else finishOnTruncated()
                    attachValue(JsonPrimitive(str))
                    true
                }
                't' -> readLiteral("true", JsonPrimitive(true))
                'f' -> readLiteral("false", JsonPrimitive(false))
                'n' -> readLiteral("null", JsonNull)
                '-',
                in '0'..'9' -> readNumber()
                else -> false
            }
        }

        private fun readLiteral(expected: String, value: JsonElement): Boolean {
            val remaining = src.length - pos
            if (remaining < expected.length) {
                return if (expected.startsWith(src.substring(pos))) finishOnTruncated() else false
            }
            if (!src.startsWith(expected, pos)) return false
            pos += expected.length
            if (pos < src.length && src[pos].isLetterOrDigit()) return false
            attachValue(value)
            return true
        }

        private fun readNumber(): Boolean {
            val start = pos
            if (src[pos] == '-') pos++
            if (pos >= src.length) return finishOnTruncated()
            if (src[pos] == '0') {
                pos++
            } else if (src[pos] in '1'..'9') {
                while (pos < src.length && src[pos] in '0'..'9') pos++
            } else {
                return false
            }
            if (pos < src.length && src[pos] == '.') {
                pos++
                if (pos >= src.length) return finishOnTruncated()
                if (src[pos] !in '0'..'9') return false
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                if (pos >= src.length) return finishOnTruncated()
                if (src[pos] !in '0'..'9') return false
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            // Drop trailing numbers at EOF since more digits may still arrive.
            if (pos >= src.length) return finishOnTruncated()
            val delim = src[pos]
            if (delim != ',' && delim != '}' && delim != ']' && !delim.isWhitespace()) {
                return false
            }
            val token = src.substring(start, pos)
            val primitive =
                token.toLongOrNull()?.let { JsonPrimitive(it) }
                    ?: token.toDoubleOrNull()?.let { JsonPrimitive(it) }
                    ?: return false
            attachValue(primitive)
            return true
        }

        private fun readString(): String? {
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (pos >= src.length) return null
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) return null
                                val code =
                                    src.substring(pos, pos + 4).toIntOrNull(16)
                                        ?: run {
                                            syntaxError = true
                                            return null
                                        }
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> {
                                syntaxError = true
                                return null
                            }
                        }
                    }
                    c.code < 0x20 -> {
                        syntaxError = true
                        return null
                    }
                    else -> sb.append(c)
                }
            }
            return null
        }

        private fun finishOnTruncated(): Boolean {
            pos = src.length
            return true
        }

        private fun closeFrame(value: JsonElement): Boolean {
            stack.removeLast()
            if (stack.isEmpty()) {
                rootResult = value
                return true
            }
            attachValue(value)
            return true
        }

        private fun attachValue(value: JsonElement) {
            when (val parent = stack.last()) {
                is Frame.Obj -> {
                    val key = parent.pendingKey
                    if (key != null) {
                        parent.entries[key] = value
                        parent.pendingKey = null
                    }
                    parent.expect = ObjExpect.COMMA_OR_END
                }
                is Frame.Arr -> {
                    parent.items.add(value)
                    parent.expect = ArrExpect.COMMA_OR_END
                }
            }
        }

        private fun unwindOpenFrames(): JsonElement? {
            while (stack.size > 1) {
                val top = stack.removeLast()
                val parent = stack.last()
                when (top) {
                    is Frame.Obj -> {
                        val closed = JsonObject(top.entries)
                        val keep =
                            when (parent) {
                                is Frame.Arr -> hasCompletedContainerChild(closed)
                                is Frame.Obj -> closed.isNotEmpty()
                            }
                        if (keep) attachValue(closed)
                    }
                    is Frame.Arr -> {
                        val closed = JsonArray(top.items)
                        if (parent is Frame.Obj || closed.isNotEmpty()) {
                            attachValue(closed)
                        }
                    }
                }
            }
            return when (val root = stack.removeLastOrNull()) {
                is Frame.Obj -> JsonObject(root.entries)
                is Frame.Arr -> JsonArray(root.items)
                null -> null
            }
        }

        private fun hasCompletedContainerChild(obj: JsonObject): Boolean =
            obj.values.any { v ->
                (v is JsonArray && v.isNotEmpty()) || (v is JsonObject && v.isNotEmpty())
            }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
