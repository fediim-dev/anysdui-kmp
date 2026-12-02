package dev.fediim.anysdui.runtime

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.SlideDirection
import kotlin.math.roundToInt

// The modifiers of enter and exit for children (RFC-0006 MD-5, §6.5): how a child looks at a point
// of its progress, and what makes a leaving copy inert. The list logic is in ChildMotion.kt.

/**
 * The look of a child that enters ([entering], [progress] 0 to 1 is out to shown) or leaves (shown
 * to out, from [start]) with [presets]; [vertical] is the axis of its list.
 *
 * [Invariant] Alpha, scale and slide are drawn in the draw and layout phases, so an animating child
 * does not recompose. `Expand`/`Shrink` reveal the child along the list's axis from its top or
 * start edge: the reported size is the measured size times the frame, and the child is clipped to
 * it only while the run is in progress (a draw-phase layer, so nothing recomposes when it ends and
 * a finished child draws unclipped, at its full size). A `slide` direction names where the child
 * comes from (enter) or goes to (exit); `start` and `end` follow the layout direction. A set
 * [dropped] draws nothing.
 */
internal fun Modifier.childMotion(
    presets: List<MotionPreset>,
    vertical: Boolean,
    entering: Boolean,
    start: Float,
    dropped: () -> Boolean,
    progress: () -> Float,
): Modifier {
    val slide = presets.firstOrNull { it is MotionPreset.Slide } as? MotionPreset.Slide
    val sized = presets.any { it == MotionPreset.Expand || it == MotionPreset.Shrink }

    fun visible(): Float {
        val p = progress()
        return if (entering) p else start * (1f - p)
    }

    return (if (sized) graphicsLayer { clip = visible() < 1f } else this)
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val frame = presetFrame(presets, visible())
            val width =
                if (sized && !vertical) (placeable.width * frame.sizeFraction).roundToInt()
                else placeable.width
            val height =
                if (sized && vertical) (placeable.height * frame.sizeFraction).roundToInt()
                else placeable.height
            val rtl = layoutDirection == LayoutDirection.Rtl
            layout(width, height) {
                var dx = if (sized && !vertical && rtl) width - placeable.width else 0
                var dy = 0
                if (slide != null) {
                    val along = frame.offsetFraction
                    when (slide.direction) {
                        SlideDirection.UP -> dy = -(along * placeable.height).roundToInt()
                        SlideDirection.DOWN -> dy = (along * placeable.height).roundToInt()
                        SlideDirection.START ->
                            dx += (if (rtl) 1 else -1) * (along * placeable.width).roundToInt()
                        SlideDirection.END ->
                            dx += (if (rtl) -1 else 1) * (along * placeable.width).roundToInt()
                    }
                }
                placeable.place(dx, dy)
            }
        }
        .graphicsLayer {
            val frame = presetFrame(presets, visible())
            alpha = if (dropped()) 0f else frame.alpha
            scaleX = frame.scale
            scaleY = frame.scale
        }
}

/**
 * Makes everything below inert: pointer input is consumed before it reaches a descendant, no
 * descendant can take focus by request or by traversal, and the subtree has no semantics.
 *
 * [Invariant] The focus group cancels the entry of focus (`onEnter`), which Compose runs for a
 * `requestFocus` of any descendant and for traversal alike; `focusProperties` comes before
 * `focusGroup`, whose focus target it configures.
 */
internal fun Modifier.inertLeaving(): Modifier =
    pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                }
            }
        }
        .focusProperties { onEnter = { cancelFocusChange() } }
        .focusGroup()
        .clearAndSetSemantics {}
