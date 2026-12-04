package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.ThemeCheck
import dev.fediim.anysdui.validation.checkThemeSpec
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The steps every agent theme passes before it is read, in this order, stopping at the first that
 * fails: its nesting against [MAX_JSON_DEPTH] (before anything measures it as text), its size
 * against [maxThemeChars], that it is an object, then [checkThemeSpec]. [name] opens each message,
 * [path] is the error path.
 *
 * [Invariant] The messages are those of [agentThemeCheck], whatever [name]. Never throws.
 */
@OptIn(AnysduiInternalApi::class)
internal fun themeObjectCheck(
    theme: JsonElement,
    maxThemeChars: Int,
    surfaceId: String,
    path: String,
    name: String,
): ThemeCheck {
    fun refused(text: String) =
        ThemeCheck(
            listOf(A2uiError.Validation(message = text, surfaceId = surfaceId, path = path)),
            null,
            false,
        )
    // Before the size: measuring the theme as text recurses once per level.
    if (exceedsJsonDepth(theme)) {
        return refused(
            "$name for surface '${echoedId(surfaceId)}' is nested deeper than $MAX_JSON_DEPTH levels"
        )
    }
    // WebSocketTransport bounds whole frames (C6), but other transports may not, and 64 KB is
    // tighter than a 256 KB payload.
    val size = theme.toString().length
    if (size > maxThemeChars) {
        return refused(
            "$name for surface '${echoedId(surfaceId)}' is $size characters, over the " +
                "$maxThemeChars limit"
        )
    }
    if (theme !is JsonObject) return refused("$name must be a JSON object")
    return checkThemeSpec(theme, surfaceId, path)
}
