package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import dev.fediim.anysdui.validation.BrushSpec

/**
 * Resolves [spec] to a sweep-gradient brush.
 *
 * [Invariant] Never throws. No resolved color gives null and one gives a solid color.
 */
@Composable
internal fun RenderScope.resolveSweepGradientBrush(spec: BrushSpec.SweepGradient): Brush? {
    val colors = spec.colors.mapNotNull { resolveColorSpec(it) }
    return if (colors.isEmpty()) null
    else if (colors.size == 1) SolidColor(colors.first())
    else {
        val center =
            if (spec.centerX != null || spec.centerY != null) {
                androidx.compose.ui.geometry.Offset(
                    spec.centerX ?: 0f,
                    spec.centerY ?: 0f,
                )
            } else {
                androidx.compose.ui.geometry.Offset.Unspecified
            }
        val stops = spec.stops
        if (stops != null && stops.size == colors.size) {
            val colorStops = stops.zip(colors).toTypedArray()
            Brush.sweepGradient(colorStops = colorStops, center = center)
        } else {
            Brush.sweepGradient(colors = colors, center = center)
        }
    }
}
