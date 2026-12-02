package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart

internal const val OPEN = "<a2ui-json>"
internal const val CLOSE = "</a2ui-json>"

internal fun dataModel(value: String, path: String = "/x") =
    """{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"$path","value":$value}}"""

/** One valid message whose JSON text is exactly [length] characters. */
internal fun messageOfLength(length: Int): String {
    val frame = """{"version":"1.0","deleteSurface":{"surfaceId":""}}"""
    return frame.substring(0, frame.length - 3) +
        "s".repeat(length - frame.length) +
        frame.substring(frame.length - 3)
}

internal fun streaming(keys: Set<String> = emptySet(), limits: AgentLimits = AgentLimits()) =
    DirectJsonParser(emptyList(), keys, limits)

/** What each chunk returns, in order. */
internal fun DirectJsonParser.feed(
    vararg chunks: String,
    wrapped: Boolean = true,
): List<List<ResponsePart>> = chunks.map { parseChunk(it, wrapped) }

/**
 * Parts as a renderer behind the facade would see them: non-final parts dropped, the text of a run
 * joined, a final part as its messages, and the messages of adjacent final parts as one list (a
 * block's messages may come over several parts).
 */
internal fun outcome(parts: List<ResponsePart>): List<Any> {
    val seen = ArrayList<Any>()
    for (part in parts) {
        when (part) {
            is TextPart -> {
                val last = seen.lastOrNull()
                if (last is String) seen[seen.lastIndex] = last + part.text else seen.add(part.text)
            }
            is A2uiPart ->
                if (part.isFinal) {
                    val last = seen.lastOrNull()
                    if (last is List<*>) seen[seen.lastIndex] = last + part.a2ui
                    else seen.add(part.a2ui)
                }
        }
    }
    return seen
}
