@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box as ComposeBox
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowColumn as ComposeFlowColumn
import androidx.compose.foundation.layout.FlowRow as ComposeFlowRow
import androidx.compose.foundation.layout.Spacer as ComposeSpacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.runtime.LocalBoxScope
import dev.fediim.anysdui.runtime.LocalColumnScope
import dev.fediim.anysdui.runtime.LocalRowScope
import dev.fediim.anysdui.validation.AnysduiInternalApi

/** Where a Box places its children. */
enum class BoxAlign {
    /** The top-start corner. */
    TopStart,
    /** Centred along the top edge. */
    TopCenter,
    /** The top-end corner. */
    TopEnd,
    /** Centred along the start edge. */
    CenterStart,
    /** The centre. */
    Center,
    /** Centred along the end edge. */
    CenterEnd,
    /** The bottom-start corner. */
    BottomStart,
    /** Centred along the bottom edge. */
    BottomCenter,
    /** The bottom-end corner. */
    BottomEnd,
}

private fun BoxAlign.toAlignment(): Alignment =
    when (this) {
        BoxAlign.TopStart -> Alignment.TopStart
        BoxAlign.TopCenter -> Alignment.TopCenter
        BoxAlign.TopEnd -> Alignment.TopEnd
        BoxAlign.CenterStart -> Alignment.CenterStart
        BoxAlign.Center -> Alignment.Center
        BoxAlign.CenterEnd -> Alignment.CenterEnd
        BoxAlign.BottomStart -> Alignment.BottomStart
        BoxAlign.BottomCenter -> Alignment.BottomCenter
        BoxAlign.BottomEnd -> Alignment.BottomEnd
    }

// A flow keeps its spacing, which also decides where a line breaks; only the `space*` values share
// the free space themselves and ignore it.
private fun RowJustify.flowArrangement(spacing: Int): Arrangement.Horizontal =
    when (this) {
        RowJustify.SpaceBetween -> Arrangement.SpaceBetween
        RowJustify.SpaceAround -> Arrangement.SpaceAround
        RowJustify.SpaceEvenly -> Arrangement.SpaceEvenly
        RowJustify.Center -> Arrangement.spacedBy(spacing.dp, Alignment.CenterHorizontally)
        RowJustify.End -> Arrangement.spacedBy(spacing.dp, Alignment.End)
        RowJustify.Start,
        RowJustify.Stretch -> Arrangement.spacedBy(spacing.dp, Alignment.Start)
    }

private fun ColumnJustify.flowArrangement(spacing: Int): Arrangement.Vertical =
    when (this) {
        ColumnJustify.SpaceBetween -> Arrangement.SpaceBetween
        ColumnJustify.SpaceAround -> Arrangement.SpaceAround
        ColumnJustify.SpaceEvenly -> Arrangement.SpaceEvenly
        ColumnJustify.Center -> Arrangement.spacedBy(spacing.dp, Alignment.CenterVertically)
        ColumnJustify.End -> Arrangement.spacedBy(spacing.dp, Alignment.Bottom)
        ColumnJustify.Start,
        ColumnJustify.Stretch -> Arrangement.spacedBy(spacing.dp, Alignment.Top)
    }

/**
 * Stacks its children on top of each other, the first at the back.
 *
 * @param children Ids of the child components, or a template over a list in the data model.
 * @param align Where the children sit inside the box.
 */
@SduiComponent
@Composable
fun Box(
    children: @Composable () -> Unit,
    @SduiDefault("BoxAlign.TopStart") align: BoxAlign = BoxAlign.TopStart,
) {
    ComposeBox(nodeModifier(), contentAlignment = align.toAlignment()) {
        CompositionLocalProvider(
            LocalBoxScope provides this,
            LocalColumnScope provides null,
            LocalRowScope provides null,
        ) {
            children()
        }
    }
}

/**
 * Empty space that separates components.
 *
 * @param width Width in dp of the space.
 * @param height Height in dp of the space.
 */
@SduiComponent
@Composable
fun Spacer(@SduiDefault("0") width: Int = 0, @SduiDefault("0") height: Int = 0) {
    ComposeSpacer(nodeModifier(stretch = false).size(width = width.dp, height = height.dp))
}

/**
 * Lays its children out in a line and wraps them onto a new line when the line is full.
 *
 * @param children Ids of the child components, or a template over a list in the data model.
 * @param justify Placement of the children along each line; `stretch` is the same as `start`.
 * @param align Vertical placement of a child within its line; `stretch` is the same as `start`.
 * @param horizontalSpacing Horizontal spacing in dp between adjacent children in a line; ignored
 *   with `spaceBetween`, `spaceAround` and `spaceEvenly`.
 * @param verticalSpacing Vertical spacing in dp between adjacent lines.
 * @param maxItemsInEachRow Most children in a line before the next one wraps.
 */
@SduiExample(
    name = "layout-extras",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "extras"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "extras", "components": [
    {"id": "root", "component": "Column", "children": ["tags", "gap", "steps"]},
    {"id": "tags", "component": "FlowRow", "justify": "start", "align": "center", "horizontalSpacing": 8, "verticalSpacing": 8, "children": ["tag_a", "tag_b", "tag_c"]},
    {"id": "tag_a", "component": "Text", "text": "Kotlin"},
    {"id": "tag_b", "component": "Text", "text": "Compose"},
    {"id": "tag_c", "component": "Text", "text": "A2UI"},
    {"id": "gap", "component": "Spacer", "height": 16},
    {"id": "steps", "component": "FlowColumn", "verticalSpacing": 4, "maxItemsInEachColumn": 2, "children": ["step_a", "step_b", "step_c"]},
    {"id": "step_a", "component": "Text", "text": "Step one"},
    {"id": "step_b", "component": "Text", "text": "Step two"},
    {"id": "step_c", "component": "Text", "text": "Step three"}
  ]}}
]""",
)
@OptIn(ExperimentalLayoutApi::class)
@SduiComponent
@Composable
fun FlowRow(
    children: @Composable () -> Unit,
    @SduiDefault("RowJustify.Start") justify: RowJustify = RowJustify.Start,
    @SduiDefault("CrossAlign.Start") align: CrossAlign = CrossAlign.Start,
    @SduiDefault("0") horizontalSpacing: Int = 0,
    @SduiDefault("0") verticalSpacing: Int = 0,
    @SduiDefault("2147483647") maxItemsInEachRow: Int = Int.MAX_VALUE,
) {
    ComposeFlowRow(
        modifier = nodeModifier(),
        horizontalArrangement = justify.flowArrangement(horizontalSpacing),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing.dp),
        itemVerticalAlignment = align.toVertical(),
        maxItemsInEachRow = maxItemsInEachRow,
    ) {
        CompositionLocalProvider(
            LocalRowScope provides null,
            LocalColumnScope provides null,
            LocalBoxScope provides null,
        ) {
            children()
        }
    }
}

/**
 * Lays its children out in a column and wraps them into a new column when the column is full.
 *
 * @param children Ids of the child components, or a template over a list in the data model.
 * @param justify Placement of the children along each column; `stretch` is the same as `start`.
 * @param align Horizontal placement of a child within its column; `stretch` is the same as `start`.
 * @param horizontalSpacing Horizontal spacing in dp between adjacent columns.
 * @param verticalSpacing Vertical spacing in dp between adjacent children in a column; ignored with
 *   `spaceBetween`, `spaceAround` and `spaceEvenly`.
 * @param maxItemsInEachColumn Most children in a column before the next one wraps.
 */
@OptIn(ExperimentalLayoutApi::class)
@SduiComponent
@Composable
fun FlowColumn(
    children: @Composable () -> Unit,
    @SduiDefault("ColumnJustify.Start") justify: ColumnJustify = ColumnJustify.Start,
    @SduiDefault("ColumnAlign.Start") align: ColumnAlign = ColumnAlign.Start,
    @SduiDefault("0") horizontalSpacing: Int = 0,
    @SduiDefault("0") verticalSpacing: Int = 0,
    @SduiDefault("2147483647") maxItemsInEachColumn: Int = Int.MAX_VALUE,
) {
    ComposeFlowColumn(
        modifier = nodeModifier(),
        verticalArrangement = justify.flowArrangement(verticalSpacing),
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing.dp),
        itemHorizontalAlignment = align.toHorizontal(),
        maxItemsInEachColumn = maxItemsInEachColumn,
    ) {
        CompositionLocalProvider(
            LocalRowScope provides null,
            LocalColumnScope provides null,
            LocalBoxScope provides null,
        ) {
            children()
        }
    }
}
