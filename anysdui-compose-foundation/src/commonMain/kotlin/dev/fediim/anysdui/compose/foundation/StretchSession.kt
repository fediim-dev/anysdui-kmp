package dev.fediim.anysdui.compose.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.SurfaceState

/**
 * The stretch state of one surface: the depth answers its containers share, and the count of
 * components an intrinsic question has passed through. Held by `remember`, so it lives as long as
 * the surface is composed and nothing outlives it.
 *
 * [state] is null outside a surface; there is then no component graph, and [isDeep] is false.
 * [Invariant] Written during composition and layout on one thread; a count disturbed by a second
 * thread does not persist, as each question resets it.
 */
internal class StretchSession(val state: SurfaceState?) {
    /** Counts runs of [subtreeHeights], so a test can see that containers share one computation. */
    var subtreeHeightRuns: Int = 0

    /** How many components deep the intrinsic question being answered right now has gone. */
    var intrinsicNesting: Int = 0

    // One derivation per session: containers recompose when their own answer flips, not on every
    // change to the graph or theme.
    private val heights: State<SubtreeHeights>? = state?.let { s ->
        derivedStateOf {
            subtreeHeightRuns++
            subtreeHeights(
                s.components.keys,
                MAX_STRETCH_SUBTREE_LEVELS,
                s.components::containsKey,
                s::childSources,
            )
        }
    }

    /** Whether more than [MAX_STRETCH_SUBTREE_LEVELS] levels of components hang below [id]. */
    fun isDeep(id: String): Boolean = heights?.value?.isDeep(id) ?: false

    /**
     * The modifier for the root of every component of this surface (through `nodeModifier`).
     * ponytail: a surface nested inside a basic surface counts nesting on its own session; no basic
     * component hosts a surface.
     */
    val bounded: LayoutModifier = BoundedIntrinsics(this)
}

/** The session of the surface being composed; null above the first container. */
internal val LocalStretchSession = compositionLocalOf<StretchSession?> { null }

/**
 * The session of the surface being composed: the inherited one when it belongs to the current
 * render scope's surface, else a new one kept for as long as this call stays composed.
 */
@Composable
internal fun rememberStretchSession(): StretchSession {
    val state = LocalRenderScope.current?.state
    val inherited = LocalStretchSession.current
    return if (inherited != null && inherited.state === state) inherited
    else remember(state) { StretchSession(state) }
}

/**
 * On the root of every basic-catalog component (through `nodeModifier`): answers an intrinsic
 * question with zero, without asking its content, once the question has passed through
 * [MAX_STRETCH_SUBTREE_LEVELS] components of [session].
 *
 * This is the limit on the exponential cost of nested rows and columns, placed where the recursion
 * happens, so it holds whatever the component graph looks like to [subtreeHeights]. A component cut
 * off this way is sized by its parent without regard to its content; [SubtreeHeights.isDeep] exists
 * so that honest layouts never reach it. [Invariant] Counts basic-catalog components only:
 * components of another catalog nested below are not limited.
 */
internal class BoundedIntrinsics(private val session: StretchSession) : LayoutModifier {
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    private inline fun bounded(ask: () -> Int): Int {
        if (session.intrinsicNesting >= MAX_STRETCH_SUBTREE_LEVELS) return 0
        session.intrinsicNesting++
        try {
            return ask()
        } finally {
            session.intrinsicNesting--
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ) = bounded { measurable.minIntrinsicWidth(height) }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ) = bounded { measurable.maxIntrinsicWidth(height) }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ) = bounded { measurable.minIntrinsicHeight(width) }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ) = bounded { measurable.maxIntrinsicHeight(width) }
}
