package dev.fediim.anysdui.runtime

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The start and end of the gradient line for [angleDegrees] over a box of [size], following CSS
 * `linear-gradient(<angle>)`.
 *
 * [Invariant] 0 degrees points up, 90 points right, and angles grow clockwise; any finite angle is
 * accepted, so -270 is 90 and 180 is 0 reversed. The line passes through the centre of the box and
 * is long enough that the first and last stops fall on the two corners the angle points between.
 * Never throws; a zero-size box gives two equal points.
 */
internal fun angleGradientEndpoints(angleDegrees: Float, size: Size): Pair<Offset, Offset> {
    val radians = angleDegrees.toDouble() * PI / 180.0
    val dx = sin(radians)
    val dy = -cos(radians)
    val halfLength = (abs(size.width * dx) + abs(size.height * dy)) / 2.0
    val centreX = size.width / 2.0
    val centreY = size.height / 2.0
    return Pair(
        Offset((centreX - dx * halfLength).toFloat(), (centreY - dy * halfLength).toFloat()),
        Offset((centreX + dx * halfLength).toFloat(), (centreY + dy * halfLength).toFloat()),
    )
}

/**
 * A linear gradient over [colors] whose direction is [angleDegrees], laid out when the draw size is
 * known.
 *
 * [Invariant] Direction follows [angleGradientEndpoints]. [stops] is null for evenly spaced
 * colours, or holds one position per colour. Two brushes with equal fields are equal, so a
 * recomposition that rebuilds one does not invalidate a draw.
 */
internal class AngleLinearGradientBrush(
    private val colors: List<Color>,
    private val stops: List<Float>?,
    private val angleDegrees: Float,
) : ShaderBrush() {

    override fun createShader(size: Size): Shader {
        val (start, end) = angleGradientEndpoints(angleDegrees, size)
        return LinearGradientShader(start, end, colors, stops)
    }

    override fun equals(other: Any?): Boolean =
        other is AngleLinearGradientBrush &&
            colors == other.colors &&
            stops == other.stops &&
            angleDegrees == other.angleDegrees

    override fun hashCode(): Int =
        31 * (31 * colors.hashCode() + (stops?.hashCode() ?: 0)) + angleDegrees.hashCode()

    override fun toString(): String =
        "AngleLinearGradientBrush(colors=$colors, stops=$stops, angleDegrees=$angleDegrees)"
}
