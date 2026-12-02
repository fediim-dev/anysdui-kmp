package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import dev.fediim.anysdui.annotations.SduiCatalog
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.LocalThemeMode
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.runtime.ValueBinding
import dev.fediim.anysdui.runtime.bindValue
import dev.fediim.anysdui.runtime.resolveThemeColorOrNull
import dev.fediim.anysdui.validation.ThemeMode
import kotlin.math.abs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Catalog metadata for the opt-in Cupertino catalog.
 *
 * [Invariant] The `instructions` text, in this module's `catalog-instructions.md`, states the
 * limits agents must keep; the components cut larger data and report it rather than refuse it.
 */
@SduiCatalog(
    catalogId = "urn:anysdui:compose-cupertino:1.0.0",
    title = "Cupertino",
    description = "iOS-style controls drawn with Compose foundation on every platform.",
)
object ComposeCupertinoCatalog

/** Most segments a CupertinoSegmentedControl draws; the rest are cut with one diagnostic. */
internal const val MAX_SEGMENTS: Int = 6

/** Most characters a segment label keeps. */
internal const val MAX_LABEL_CHARS: Int = 64

/** One drawn segment: the text shown and the value a tap stores. */
internal data class Segment(val label: String, val value: String)

/**
 * Reads the segments of [options]; [resolve] turns a bound label into its value.
 *
 * [Invariant] Reads at most [MAX_SEGMENTS] options (`take` happens before any walk), so the cost
 * does not depend on the size of the data. An option that is not an object, or has no string
 * `value`, is skipped. A label is cut to [MAX_LABEL_CHARS]; a blank one becomes the value, cut the
 * same way. Never throws.
 */
internal fun segmentsOf(
    options: JsonArray,
    resolve: (JsonElement?) -> JsonElement?,
): List<Segment> =
    options.take(MAX_SEGMENTS).mapNotNull { option ->
        val obj = option as? JsonObject ?: return@mapNotNull null
        val value =
            (obj["value"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: return@mapNotNull null
        val label = TwoWayCodec.Text.decode(resolve(obj["label"]))
        Segment(label.ifBlank { value }.take(MAX_LABEL_CHARS), value)
    }

/**
 * A slider's drawn range and shown value.
 *
 * @property corrected True when the range sent could not be drawn and [low]..[high] is 0..1.
 */
internal data class SliderRange(
    val low: Double,
    val high: Double,
    val value: Double,
    val corrected: Boolean,
)

/**
 * Makes a drawable range and a shown value out of untrusted numbers.
 *
 * [Invariant] The result always has `low < high`, both finite and inside the `Float` range, so the
 * width is finite and the Float conversions of the semantics stay finite. A range that fails this
 * becomes 0..1 and [SliderRange.corrected] is true. A null, NaN or infinite [value] is `low`; any
 * other is clamped into the range, and the clamp runs only after `low < high` holds. Judged on the
 * Double, so every target agrees. Never throws.
 */
internal fun sliderRange(value: Double?, min: Double, max: Double): SliderRange {
    val drawable = min.fitsFloat() && max.fitsFloat() && max > min
    val low = if (drawable) min else 0.0
    val high = if (drawable) max else 1.0
    val shown = if (value == null || !value.isFinite()) low else value.coerceIn(low, high)
    return SliderRange(low, high, shown, corrected = !drawable)
}

private fun Double.fitsFloat(): Boolean = isFinite() && abs(this) <= Float.MAX_VALUE.toDouble()

/**
 * The value at pixel [x] of a track [width] pixels wide, or null when the pointer maps to no value.
 *
 * [Invariant] Null when [width] is not above 0 or either number is not finite; the position is
 * clamped to the track, so 0 gives `low` and a position at or past [width] gives `high`.
 */
internal fun sliderValueAt(x: Float, width: Float, range: SliderRange): Double? {
    if (!x.isFinite() || !width.isFinite() || width <= 0f) return null
    val fraction = (x / width).coerceIn(0f, 1f)
    return when (fraction) {
        0f -> range.low
        1f -> range.high
        else ->
            (range.low + fraction.toDouble() * (range.high - range.low)).coerceIn(
                range.low,
                range.high,
            )
    }
}

/**
 * Binds [raw] two-way as [codec] reads it. Inside a surface this is [bindValue]; outside one (no
 * scope) the value is [raw] decoded and `update` is null.
 *
 * [Invariant] `update` is null unless [raw] is a `{"@path": ...}` binding. [Anti-Pattern] Never
 * call `update` during composition; only from a user event.
 */
@Composable
internal fun <T> boundValue(raw: JsonElement?, codec: TwoWayCodec<T>): ValueBinding<T> {
    val scope = LocalRenderScope.current ?: return ValueBinding(codec.decode(raw), null)
    return scope.bindValue(raw, codec)
}

/**
 * The colours the Cupertino controls draw, with the theme token that may override each and the iOS
 * default for each mode.
 *
 * @property token The surface-theme colour name that decides this role, or null when none does.
 * @property light The iOS light-mode colour.
 * @property dark The iOS dark-mode colour.
 */
internal enum class CupertinoColor(val token: String?, val light: Color, val dark: Color) {
    Tint("primary", Color(0xFF007AFF), Color(0xFF0A84FF)),
    OnTint("onPrimary", Color(0xFFFFFFFF), Color(0xFFFFFFFF)),
    Success("success", Color(0xFF34C759), Color(0xFF30D158)),
    Destructive("error", Color(0xFFFF3B30), Color(0xFFFF453A)),
    OnDestructive("onError", Color(0xFFFFFFFF), Color(0xFFFFFFFF)),
    Label("onSurface", Color(0xFF000000), Color(0xFFFFFFFF)),
    SecondaryLabel("onSurfaceVariant", Color(0xFF8E8E93), Color(0xFFEBEBF5)),
    Track("surfaceVariant", Color(0xFFE9E9EA), Color(0xFF3A3A3C)),
    Separator("outlineVariant", Color(0xFFC6C6C8), Color(0xFF38383A)),
    AlertSurface("surface", Color(0xFFFFFFFF), Color(0xFF2C2C2E)),
    SegmentPill("surface", Color(0xFFFFFFFF), Color(0xFF636366)),
    BarSurface("surface", Color(0xFFF2F2F7), Color(0xFF1C1C1E)),
    PageBackground("background", Color(0xFFFFFFFF), Color(0xFF000000)),
    Thumb(null, Color(0xFFFFFFFF), Color(0xFFFFFFFF)),
    ThumbShadow(null, Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.15f)),
    Scrim("scrim", Color(0xFF000000), Color(0xFF000000)),
}

/**
 * How opaque the modal sidebar scrim is when the sidebar is fully open; a token's own alpha is
 * replaced.
 */
internal const val SCRIM_ALPHA: Float = 0.32f

/**
 * The colour of this role in the current surface theme and mode.
 *
 * [Invariant] The theme's colour for [CupertinoColor.token] when the theme decides it, else the iOS
 * default for the mode. Never throws: a missing token, alias cycle or bad hex gives the default.
 */
@Composable
internal fun CupertinoColor.resolved(): Color {
    val dark = isDarkMode()
    return token?.let { resolveThemeColorOrNull(it) } ?: if (dark) this.dark else light
}

/** Whether the current mode draws dark; SYSTEM follows the platform (L5). */
@Composable
private fun isDarkMode(): Boolean =
    when (LocalThemeMode.current) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

/** How opaque a control that cannot take input is drawn. */
internal const val DISABLED_ALPHA = 0.5f

// iOS sizes.
internal const val SWITCH_WIDTH_DP: Int = 51
internal const val SWITCH_HEIGHT_DP: Int = 31
internal const val SWITCH_THUMB_DP: Int = 27
internal const val SLIDER_HEIGHT_DP: Int = 28
internal const val SLIDER_TRACK_DP: Int = 4
internal const val INDICATOR_SIZE_DP: Int = 20

/**
 * What a selectable item reads from the bar or sidebar around it: the selected key and, when bound,
 * the writer.
 *
 * @property value The key of the selected item.
 * @property onSelect Writes a key to the bound path; null when the value is not a binding.
 */
internal class KeySelection(val value: String, val onSelect: ((String) -> Unit)?)

/**
 * Binds [raw] as the selected key.
 *
 * [Invariant] `onSelect` is null unless [raw] is a `{"@path": ...}` binding. A number or boolean
 * reads as its text; an object, JSON null or absent value reads as the empty key. Never throws.
 */
@Composable
internal fun boundKeySelection(raw: JsonElement?): KeySelection {
    val input = boundValue(raw, TwoWayCodec.Text)
    return KeySelection(input.value, input.update)
}

/**
 * Makes an item selectable by [key] with the tab role.
 *
 * [Invariant] Drawn at half opacity and taking no input unless [enabled] and [selection] is bound.
 * A tap writes [key], then runs [onSelected]; both the semantics and the click handler check the
 * same active flag, so a disabled item never writes or runs anything.
 */
internal fun Modifier.keySelectable(
    selection: KeySelection,
    key: String,
    enabled: Boolean,
    onSelected: () -> Unit,
): Modifier {
    val onSelect = selection.onSelect
    val active = enabled && onSelect != null
    return alpha(if (active) 1f else DISABLED_ALPHA)
        .selectable(
            selected = selection.value == key,
            enabled = active,
            role = Role.Tab,
            onClick = {
                if (active) {
                    onSelect(key)
                    onSelected()
                }
            },
        )
}
