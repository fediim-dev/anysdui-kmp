package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Most JSON arrays and objects open at once in a frame the transports decode.
 *
 * Measured, not derived: on a 256 KB JVM stack `toString` of a decoded object chain overflows
 * between 96 and 128 levels. Above what [MAX_COMPONENT_NESTING_DEPTH] lets a message nest (50,
 * counted from the message).
 */
const val MAX_JSON_DEPTH = 64

/**
 * Whether [text] has more than [maxDepth] JSON arrays and objects open at once, counting `[` and
 * `{` outside strings.
 *
 * Run it before handing untrusted text to a decoder: kotlinx.serialization's tree reader, and
 * `toString` and `equals` of the tree it builds, recurse once per level, and Kotlin/Native cannot
 * catch the stack overflow. [Invariant] One pass, no recursion, no allocation; never throws; stops
 * at the first level past [maxDepth]. Says nothing about whether [text] is valid JSON. Surplus
 * closers give no credit. [Anti-Pattern] Do not rely on it in front of a `Json` with `isLenient` or
 * `allowComments`: it reads strings as the strict [dev.fediim.anysdui.protocol.A2uiJson] does, and
 * was compared with that configuration only.
 */
fun exceedsJsonDepth(text: String, maxDepth: Int = MAX_JSON_DEPTH): Boolean {
    var depth = 0
    var inString = false
    var index = 0
    while (index < text.length) {
        val c = text[index]
        if (inString) {
            if (c == '\\') index++ else if (c == '"') inString = false
        } else {
            when (c) {
                '"' -> inString = true
                '[',
                '{' -> if (++depth > maxDepth) return true
                ']',
                '}' -> if (depth > 0) depth--
            }
        }
        index++
    }
    return false
}

/**
 * Whether the decoded [root] has more than [maxDepth] arrays and objects nested, [root] itself
 * counting as the first: the same count [exceedsJsonDepth] makes on the text. Shared with
 * `SurfaceHost`, which asks it before it measures an agent's theme as text.
 *
 * [Invariant] No recursion; never throws; stops at the first element past [maxDepth].
 */
@AnysduiInternalApi
fun exceedsJsonDepth(root: JsonElement, maxDepth: Int = MAX_JSON_DEPTH): Boolean {
    if (root is JsonPrimitive) return false
    val stack = ArrayDeque<Pair<JsonElement, Int>>()
    stack.addLast(root to 1)
    while (stack.isNotEmpty()) {
        val (element, level) = stack.removeLast()
        if (level > maxDepth) return true
        when (element) {
            is JsonObject ->
                element.values.forEach { if (it !is JsonPrimitive) stack.addLast(it to level + 1) }
            is JsonArray ->
                element.forEach { if (it !is JsonPrimitive) stack.addLast(it to level + 1) }
            else -> Unit
        }
    }
    return false
}
