package dev.fediim.anysdui.runtime

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.fediim.anysdui.annotations.SduiTextAlign
import dev.fediim.anysdui.annotations.SduiTextOverflow
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** How an overlay reads its `open` property; see [openModeOf]. */
@AnysduiInternalApi
public enum class OpenMode {
    Local,
    Bound,
    Literal,
}

/**
 * Reads the `open` property of an overlay as an [OpenMode].
 *
 * [Invariant] Absent is [OpenMode.Local], a `{"@path"}` object is [OpenMode.Bound], and anything
 * else, a boolean, a string or an object without a path, is [OpenMode.Literal].
 */
@AnysduiInternalApi
public fun openModeOf(open: JsonElement?): OpenMode =
    when {
        open == null -> OpenMode.Local
        (open as? JsonObject)?.containsKey("@path") == true -> OpenMode.Bound
        else -> OpenMode.Literal
    }

/**
 * [selected] with [key] removed when present, else appended.
 *
 * [Invariant] Keeps the order and drops duplicates from the input.
 */
@AnysduiInternalApi
public fun toggledKeys(selected: List<String>, key: String): List<String> {
    val unique = selected.distinct()
    return if (key in unique) unique - key else unique + key
}

@AnysduiInternalApi
public fun SduiTextAlign.toTextAlign(): TextAlign =
    when (this) {
        SduiTextAlign.Left -> TextAlign.Left
        SduiTextAlign.Right -> TextAlign.Right
        SduiTextAlign.Center -> TextAlign.Center
        SduiTextAlign.Justify -> TextAlign.Justify
        SduiTextAlign.Start -> TextAlign.Start
        SduiTextAlign.End -> TextAlign.End
    }

@AnysduiInternalApi
public fun SduiTextOverflow.toTextOverflow(): TextOverflow =
    when (this) {
        SduiTextOverflow.Clip -> TextOverflow.Clip
        SduiTextOverflow.Ellipsis -> TextOverflow.Ellipsis
        SduiTextOverflow.Visible -> TextOverflow.Visible
    }
