package dev.fediim.anysdui.compose.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.runtime.SurfaceState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What a container needs to stretch its children across [axis]: the [request] to provide to them
 * and the [modifier] to put after `nodeModifier()` on its own root. Both are empty when [enabled]
 * is false.
 *
 * The children named in the `children` slot of the component being rendered fill the axis, and the
 * container is sized on that axis to what they need: as wide as its widest child, or as tall as its
 * tallest, within what its parent allows. That is CSS flexbox's `align-items: stretch`. The
 * container's size on [axis] is asked of its children (an intrinsic measurement) only when its
 * parent has not already fixed it and at most [MAX_STRETCH_SUBTREE_LEVELS] levels of components
 * hang below it: Compose's rows and columns answer that question in time exponential in their
 * nesting depth. A deeper container that its parent does not stretch draws `stretch` as start. That
 * depth check ([subtreeHeights]) reads the component graph and so can only choose the fallback; the
 * limit itself is enforced where the question recurses, by [BoundedIntrinsics]. The depth answers
 * and the nesting count belong to the surface's [StretchSession]. [Invariant] If a component below
 * cannot report an intrinsic size (a `SubcomposeLayout` such as a lazy list or
 * `BoxWithConstraints`, or a layout that cannot be measured without a width limit), stretching is
 * switched off for this container for as long as it stays composed, and its children keep their own
 * size; nothing throws.
 */
@Composable
internal fun rememberStretch(
    axis: StretchAxis,
    enabled: Boolean,
    session: StretchSession,
): Pair<StretchRequest?, Modifier> {
    val unsupported = remember { mutableStateOf(false) }
    val current = currentNode()
    val fixedByParent = stretchAxis() == axis
    if (!enabled || unsupported.value) return null to Modifier
    // Outside a surface there is no component graph to bound; the caller owns the content.
    val mayAsk =
        if (current == null) true
        else {
            val (_, node) = current
            // Derived, so this container recomposes when the answer flips, not on every change to
            // the graph or theme.
            remember(session, node.id) { derivedStateOf { !session.isDeep(node.id) } }.value
        }
    if (!fixedByParent && !mayAsk) return null to Modifier
    val ids =
        current
            ?.let { (scope, node) -> childIds(scope.resolveEffectiveNode(node)["children"]) }
            .orEmpty()
    val request = remember(axis, ids) { StretchRequest(axis, ids) }
    val sizing =
        remember(axis, mayAsk, session) {
            SizeToChildren(axis, mayAsk, session) {
                if (!unsupported.value) unsupported.value = true
            }
        }
    return request to sizing
}

/**
 * Every place the component [id]'s children can come from: its own properties, and for its
 * component type every layer of the theme (defaults, each variant, each state), whichever of them
 * applies. Null for an unknown id.
 *
 * [Invariant] Reads the component graph and the theme only, never the data model, and does not
 * depend on a template row's scope: a theme layer that applies only in some row, or only while a
 * state is active, is included.
 */
internal fun SurfaceState.childSources(id: String): List<JsonObject>? {
    val node = components[id] ?: return null
    val override = theme?.components?.get(node.component) ?: return listOf(node.props)
    return listOf(node.props) +
        listOfNotNull(override.defaults?.properties) +
        override.variants.values.map { it.properties } +
        override.states.values.map { it.properties }
}

/**
 * The most levels of components below a container for which it may ask its children's intrinsic
 * size.
 */
internal const val MAX_STRETCH_SUBTREE_LEVELS: Int = 8

/**
 * The most values [hasDeepSubtree] visits before it counts the subtree as deep: about 200
 * components of 32 values each, 10 levels deep.
 */
internal const val MAX_STRETCH_VISITS: Int = 65_536

/**
 * Whether more than [limit] levels of components hang below the component [id]. A component
 * references every component whose id is the content of a primitive anywhere in its [props] (a
 * string, a number, `true`, `false` or `null`, which is how the renderer reads a child id); [props]
 * returns every property object a component's children can come from, and [isComponent] says
 * whether an id names one. A reference cycle counts as deep.
 *
 * [Invariant] Looks at no more than [limit] + 1 levels, each component at most once per level, so
 * its cost is bounded by the number of components however often they reference each other. A
 * property that happens to equal a component id counts as a reference: the answer can only err
 * towards deep. [Invariant] Visits at most [MAX_STRETCH_VISITS] values, counting every property
 * object (an empty one included) and every entry of every property object, array and object it
 * walks, each counted before it is walked; a subtree with more counts as deep.
 *
 * This is the exact per-id answer that [SubtreeHeights.isDeep] falls back to when its shared
 * computation cannot rule the budget out.
 */
internal fun hasDeepSubtree(
    id: String,
    limit: Int,
    isComponent: (String) -> Boolean,
    props: (String) -> List<JsonObject>?,
): Boolean {
    var level = setOf(id)
    var visits = 0
    repeat(limit + 1) {
        val next = mutableSetOf<String>()
        for (parent in level) {
            val pending = ArrayDeque<JsonElement>()
            val sources = props(parent) ?: continue
            // An empty theme style block costs one visit too, so their number is bounded.
            visits += sources.size
            if (visits > MAX_STRETCH_VISITS) return true
            sources.forEach { source ->
                visits += source.size
                if (visits > MAX_STRETCH_VISITS) return true
                source.forEach { (key, value) ->
                    if (key != "id" && key != "component") pending.add(value)
                }
            }
            while (pending.isNotEmpty()) {
                when (val value = pending.removeLast()) {
                    is JsonArray -> {
                        visits += value.size
                        if (visits > MAX_STRETCH_VISITS) return true
                        pending.addAll(value)
                    }
                    is JsonObject -> {
                        visits += value.size
                        if (visits > MAX_STRETCH_VISITS) return true
                        pending.addAll(value.values)
                    }
                    is JsonPrimitive ->
                        if (value.content != parent && isComponent(value.content))
                            next += value.content
                }
            }
        }
        if (next.isEmpty()) return false
        level = next
    }
    return true
}

/**
 * What [subtreeHeights] extracted for one component: the ids its properties link to (self excluded)
 * and the values [hasDeepSubtree] charges for it, saturated at [MAX_STRETCH_VISITS] + 1.
 */
private class ComponentEdges(val children: Set<String>, val cost: Int)

/**
 * Per component id of one [subtreeHeights] run: the height of the graph below it (capped at limit +
 * 1), the saturating path-sum, and the memo of fallback answers.
 */
internal class SubtreeHeights(
    val limit: Int,
    val heights: Map<String, Int>,
    val pathSums: Map<String, Int>,
    val exact: (String) -> Boolean,
) {
    val fallbackAnswers: MutableMap<String, Boolean> = HashMap()
}

/**
 * Whether more than the limit of [subtreeHeights] levels of components hang below [id]; equal to
 * [hasDeepSubtree] for every id. An unknown id is not deep. [Invariant] Runs [hasDeepSubtree] for
 * [id] at most once per [SubtreeHeights], and only when the path-sum passes [MAX_STRETCH_VISITS].
 */
internal fun SubtreeHeights.isDeep(id: String): Boolean {
    val height = heights[id] ?: return false
    if (height > limit) return true
    if ((pathSums[id] ?: 0) <= MAX_STRETCH_VISITS) return false
    return fallbackAnswers.getOrPut(id) { exact(id) }
}

/**
 * Computes the depth answers for every component of [ids] in one pass, instead of one
 * [hasDeepSubtree] walk per container. [ids] must hold every id for which [isComponent] is true.
 *
 * [Invariant] Reads each component's [props] once, and charges a source, array or object by its
 * size before reading its entries, stopping a component's extraction once its cost passes
 * [MAX_STRETCH_VISITS]. A component stopped that way, and every path through it, saturates the
 * path-sum, so [SubtreeHeights.isDeep] hands it to [hasDeepSubtree]; its truncated height can only
 * skip the height shortcut. The path-sum is never below what [hasDeepSubtree] charges. Total work
 * is linear in the surface and bounded per component.
 */
internal fun subtreeHeights(
    ids: Collection<String>,
    limit: Int,
    isComponent: (String) -> Boolean,
    props: (String) -> List<JsonObject>?,
): SubtreeHeights {
    val edges = HashMap<String, ComponentEdges>()
    for (id in ids) {
        val sources = props(id) ?: continue
        edges[id] = readEdges(id, sources, isComponent)
    }
    var heights: Map<String, Int> = edges.mapValues { 0 }
    repeat(limit + 1) {
        val previous = heights
        heights = edges.mapValues { (_, e) ->
            if (e.children.isEmpty()) 0
            else minOf(limit + 1, 1 + e.children.maxOf { previous[it] ?: 0 })
        }
    }
    var sums: Map<String, Int> = edges.mapValues { it.value.cost }
    repeat(limit) {
        val previous = sums
        sums = edges.mapValues { (_, e) ->
            var sum = e.cost
            for (child in e.children) {
                sum = minOf(sum + (previous[child] ?: 0), MAX_STRETCH_VISITS + 1)
            }
            sum
        }
    }
    return SubtreeHeights(limit, heights, sums) { hasDeepSubtree(it, limit, isComponent, props) }
}

private fun readEdges(
    id: String,
    sources: List<JsonObject>,
    isComponent: (String) -> Boolean,
): ComponentEdges {
    val children = mutableSetOf<String>()
    var cost = sources.size
    if (cost > MAX_STRETCH_VISITS) return ComponentEdges(children, MAX_STRETCH_VISITS + 1)
    val pending = ArrayDeque<JsonElement>()
    for (source in sources) {
        cost += source.size
        if (cost > MAX_STRETCH_VISITS) return ComponentEdges(children, MAX_STRETCH_VISITS + 1)
        source.forEach { (key, value) -> if (key != "id" && key != "component") pending.add(value) }
    }
    while (pending.isNotEmpty()) {
        when (val value = pending.removeLast()) {
            is JsonArray -> {
                cost += value.size
                if (cost > MAX_STRETCH_VISITS) {
                    return ComponentEdges(children, MAX_STRETCH_VISITS + 1)
                }
                pending.addAll(value)
            }
            is JsonObject -> {
                cost += value.size
                if (cost > MAX_STRETCH_VISITS) {
                    return ComponentEdges(children, MAX_STRETCH_VISITS + 1)
                }
                pending.addAll(value.values)
            }
            is JsonPrimitive ->
                if (value.content != id && isComponent(value.content)) children += value.content
        }
    }
    return ComponentEdges(children, cost)
}

/**
 * Fixes the cross size of a row or column to its children's intrinsic size, coerced into the
 * incoming constraints, as `width(IntrinsicSize.Max)` and `height(IntrinsicSize.Min)` do.
 *
 * Nothing is asked when the incoming constraints already fix the size, or when [mayAsk] is false;
 * the content is then measured with the incoming constraints. [Invariant] Its own intrinsic sizes
 * are the child's, asked once. [Invariant] Only the intrinsic query is guarded: when it throws
 * `IllegalStateException` (a `SubcomposeLayout`) or `IllegalArgumentException` (a layout that
 * builds constraints from an unlimited size), the content is measured with the incoming constraints
 * and [onUnsupported] is called.
 */
private class SizeToChildren(
    private val axis: StretchAxis,
    private val mayAsk: Boolean,
    private val session: StretchSession,
    private val onUnsupported: () -> Unit,
) : LayoutModifier {
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val fixed =
            if (axis == StretchAxis.Width) constraints.hasFixedWidth else constraints.hasFixedHeight
        val asked =
            if (fixed || !mayAsk) null
            else
                try {
                    // A question always starts here, never inside another one, so a count left over
                    // by anything is dropped.
                    session.intrinsicNesting = 0
                    when (axis) {
                        StretchAxis.Width -> measurable.maxIntrinsicWidth(constraints.maxHeight)
                        StretchAxis.Height -> measurable.minIntrinsicHeight(constraints.maxWidth)
                    }
                } catch (e: IllegalStateException) {
                    onUnsupported()
                    null
                } catch (e: IllegalArgumentException) {
                    onUnsupported()
                    null
                }
        // A child that takes any width it is given, under a parent that gives no limit: there is no
        // width to fix.
        val wanted = asked?.takeUnless {
            axis == StretchAxis.Width && it >= ANY_WIDTH_PX && !constraints.hasBoundedWidth
        }
        val sized =
            when {
                wanted == null -> constraints
                // Built so that a size too large for the constraint encoding is cut down instead of
                // throwing.
                axis == StretchAxis.Width ->
                    wanted.coerceIn(constraints.minWidth, constraints.maxWidth).let {
                        Constraints.fitPrioritizingHeight(
                            it,
                            it,
                            constraints.minHeight,
                            constraints.maxHeight,
                        )
                    }
                else ->
                    wanted.coerceIn(constraints.minHeight, constraints.maxHeight).let {
                        Constraints.fitPrioritizingWidth(
                            constraints.minWidth,
                            constraints.maxWidth,
                            it,
                            it,
                        )
                    }
            }
        val placeable = measurable.measure(sized)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ) = measurable.minIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ) = measurable.maxIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ) = measurable.minIntrinsicHeight(width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ) = measurable.maxIntrinsicHeight(width)
}

/** How wide a component that takes any width is drawn where its parent sets no limit. */
internal val WIDTH_WITHOUT_A_LIMIT = 360.dp

/**
 * The intrinsic width [TakesGivenWidth] reports: more than any slot, so a container sized to it
 * takes what its parent allows.
 */
internal const val ANY_WIDTH_PX: Int = 32_767

/**
 * For a component that takes whatever width it is given (a tab row, a slider): its widest intrinsic
 * width is [ANY_WIDTH_PX] and its narrowest zero, without asking the content. Material's tab row
 * cannot answer that question without a width limit, and its slider answers with the thumb's width;
 * a column sized to its children would otherwise collapse them.
 *
 * Under a parent that gives no width limit (a horizontal list, a host's horizontal scroll) the
 * content is measured [WIDTH_WITHOUT_A_LIMIT] wide: Material's tab row throws when measured without
 * one.
 */
internal object TakesGivenWidth : LayoutModifier {
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val limited =
            if (constraints.hasBoundedWidth) constraints
            else {
                val width = WIDTH_WITHOUT_A_LIMIT.roundToPx().coerceAtLeast(constraints.minWidth)
                Constraints.fitPrioritizingWidth(
                    constraints.minWidth,
                    width,
                    constraints.minHeight,
                    constraints.maxHeight,
                )
            }
        val placeable = measurable.measure(limited)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ) = 0

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ) = ANY_WIDTH_PX

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ) = measurable.minIntrinsicHeight(width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ) = measurable.maxIntrinsicHeight(width)
}

/**
 * The length a scrolling list is laid out at when its parent gives it no limit on its scroll axis.
 */
internal const val UNBOUNDED_LIST_LENGTH_PX: Int = 32_767

/**
 * Replaces an infinite maximum on the scroll axis with [UNBOUNDED_LIST_LENGTH_PX]; put it before a
 * scroll modifier, which throws when measured without a limit (inside a host's scroll, or another
 * list on the same axis).
 */
internal fun Modifier.boundedForScroll(vertical: Boolean): Modifier =
    layout { measurable, constraints ->
        val bounded =
            when {
                vertical && !constraints.hasBoundedHeight ->
                    Constraints.fitPrioritizingWidth(
                        constraints.minWidth,
                        constraints.maxWidth,
                        constraints.minHeight.coerceAtMost(UNBOUNDED_LIST_LENGTH_PX),
                        UNBOUNDED_LIST_LENGTH_PX,
                    )
                !vertical && !constraints.hasBoundedWidth ->
                    Constraints.fitPrioritizingHeight(
                        constraints.minWidth.coerceAtMost(UNBOUNDED_LIST_LENGTH_PX),
                        UNBOUNDED_LIST_LENGTH_PX,
                        constraints.minHeight,
                        constraints.maxHeight,
                    )
                else -> constraints
            }
        val placeable = measurable.measure(bounded)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
