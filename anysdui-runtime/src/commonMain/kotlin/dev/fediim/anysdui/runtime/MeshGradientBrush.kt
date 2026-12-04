package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.MeshGradientPainter
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.fediim.anysdui.validation.BrushSpec
import dev.fediim.anysdui.validation.MAX_MESH_PATCHES
import dev.fediim.anysdui.validation.SduiDiagnostics

// ponytail: a fixed bitmap scaled with linear sampling, so a mesh with a sharp fold looks soft on a
// large box. Upgrade path: raise this side, or draw background directly through the painter.
private const val MESH_BITMAP_SIDE = 256

/**
 * A brush that draws a mesh gradient, laid out when the draw size is known.
 *
 * [colors] and [positions] hold one entry per vertex, row-major, `(rows + 1) * (columns + 1)` each;
 * a position is a fraction of the box.
 *
 * [Invariant] Holds plain values only, so two brushes with equal fields are equal and a
 * recomposition that rebuilds one does not invalidate a draw; equality ignores the cached bitmap.
 * [createShader] never throws: it rasterises the mesh once per instance into a bitmap of 256 by 256
 * pixels whatever the draw size, and each call scales that bitmap to the box, so a size change
 * costs no rasterisation. A box that is empty, or a rasterisation that fails (remembered, so it is
 * not retried, with one diagnostic), gets a linear gradient of the first and last color.
 * [Anti-Pattern] Do not build it with a [colors] or [positions] of another size. An out-of-memory
 * failure on Kotlin/Native cannot be caught, so on iOS it ends the process; the 256 KiB bitmap and
 * the per-surface limit of [MAX_MESH_BRUSHES] keep that far from likely.
 */
internal class MeshGradientBrush(
    private val rows: Int,
    private val columns: Int,
    private val colors: List<Color>,
    private val positions: List<Offset>,
    private val bicubic: Boolean,
) : ShaderBrush() {

    private var bitmap: ImageBitmap? = null
    private var failed = false

    /** How many times this instance rasterised its mesh; 0 or 1. */
    internal var rasterCount = 0
        private set

    override fun createShader(size: Size): Shader {
        val image = if (size.isEmpty()) null else rasterised()
        if (image == null) {
            return LinearGradientShader(
                Offset.Zero,
                Offset(size.width, size.height),
                listOf(colors.first(), colors.last()),
            )
        }
        return scaledImageShader(
            image,
            size.width / MESH_BITMAP_SIDE,
            size.height / MESH_BITMAP_SIDE,
        )
    }

    private fun rasterised(): ImageBitmap? {
        bitmap?.let {
            return it
        }
        if (failed) return null
        try {
            val painter =
                MeshGradientPainter(rows, columns, bicubic) {
                    for (row in 0..rows) {
                        for (column in 0..columns) {
                            val index = row * (columns + 1) + column
                            setVertex(row, column, positions[index], colors[index])
                        }
                    }
                }
            val side = MESH_BITMAP_SIDE
            val image = ImageBitmap(side, side)
            val extent = Size(side.toFloat(), side.toFloat())
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), extent) {
                with(painter) { draw(extent) }
            }
            bitmap = image
            rasterCount++
            return image
        } catch (_: Throwable) {
            failed = true
            SduiDiagnostics.reportOnce(
                "AnySDUI: mesh gradient brush could not be rasterised; drawing a linear gradient of its first and last colors."
            )
            return null
        }
    }

    override fun equals(other: Any?): Boolean =
        other is MeshGradientBrush &&
            rows == other.rows &&
            columns == other.columns &&
            colors == other.colors &&
            positions == other.positions &&
            bicubic == other.bicubic

    override fun hashCode(): Int =
        31 * (31 * (31 * (31 * rows + columns) + colors.hashCode()) + positions.hashCode()) +
            bicubic.hashCode()

    override fun toString(): String =
        "MeshGradientBrush(rows=$rows, columns=$columns, bicubic=$bicubic)"
}

/**
 * Resolves [spec] to a brush that draws its mesh, or a linear gradient of its first and last color
 * when this call site is over the surface's limit of [MAX_MESH_BRUSHES].
 *
 * [Invariant] Never throws. A hand-built [spec] is clamped: rows and columns into
 * `1..MAX_MESH_PATCHES`, colors by index over the vertex count, so a missing or unresolved color is
 * [Color.Transparent] at its own vertex and every other vertex keeps its color. A position of
 * [spec] that is missing, or has a coordinate that is not finite, is that vertex's even-grid
 * position. [SideEffects] A refused site reports one diagnostic, takes a unit of the surface's
 * budget while it stays in the composition and asks again when a unit returns.
 */
@Composable
internal fun RenderScope.resolveMeshGradientBrush(spec: BrushSpec.MeshGradient): Brush {
    val rows = spec.rows.coerceIn(1, MAX_MESH_PATCHES)
    val columns = spec.columns.coerceIn(1, MAX_MESH_PATCHES)
    val vertexCount = (rows + 1) * (columns + 1)
    val colors =
        List(vertexCount) { index ->
            spec.colors.getOrNull(index)?.let { resolveColorSpec(it) } ?: Color.Transparent
        }
    val positions =
        List(vertexCount) { index ->
            val given = spec.positions?.getOrNull(index)
            if (given != null && given.first.isFinite() && given.second.isFinite()) {
                Offset(given.first.coerceIn(0f, 1f), given.second.coerceIn(0f, 1f))
            } else {
                Offset(
                    (index % (columns + 1)).toFloat() / columns,
                    (index / (columns + 1)).toFloat() / rows,
                )
            }
        }
    if (state.meshBrushBudget.placementGranted()) {
        return remember(rows, columns, colors, positions, spec.bicubic) {
            MeshGradientBrush(rows, columns, colors, positions, spec.bicubic)
        }
    }
    SduiDiagnostics.reportOnce(
        "AnySDUI: mesh gradient brush is over the limit of $MAX_MESH_BRUSHES per surface; drawing a linear gradient of its first and last colors."
    )
    return Brush.linearGradient(listOf(colors.first(), colors.last()))
}
