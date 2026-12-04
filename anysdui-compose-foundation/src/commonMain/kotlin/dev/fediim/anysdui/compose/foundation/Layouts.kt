@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.foundation

// Import native ones with alias to avoid naming collision
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box as ComposeBox
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column as ComposeColumn
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowColumn as ComposeFlowColumn
import androidx.compose.foundation.layout.FlowColumnScope
import androidx.compose.foundation.layout.FlowRow as ComposeFlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row as ComposeRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer as ComposeSpacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiAlignment
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiHorizontalAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalArrangement
import dev.fediim.anysdui.annotations.SduiVerticalAlignment
import dev.fediim.anysdui.annotations.SduiVerticalArrangement
import dev.fediim.anysdui.runtime.LocalBoxScope
import dev.fediim.anysdui.runtime.LocalColumnScope
import dev.fediim.anysdui.runtime.LocalRowScope
import dev.fediim.anysdui.runtime.resolveHorizontalArrangement
import dev.fediim.anysdui.runtime.resolveVerticalArrangement
import dev.fediim.anysdui.runtime.toAlignment
import dev.fediim.anysdui.runtime.toHorizontalAlignment
import dev.fediim.anysdui.runtime.toVerticalAlignment
import dev.fediim.anysdui.validation.AnysduiInternalApi

// Row and Column only (#1522): a flow keeps its spacing, which also decides where a line breaks.
private fun SduiVerticalArrangement.spaceArrangement(): Arrangement.Vertical? =
    when (this) {
        SduiVerticalArrangement.SpaceBetween -> Arrangement.SpaceBetween
        SduiVerticalArrangement.SpaceAround -> Arrangement.SpaceAround
        SduiVerticalArrangement.SpaceEvenly -> Arrangement.SpaceEvenly
        else -> null
    }

private fun SduiHorizontalArrangement.spaceArrangement(): Arrangement.Horizontal? =
    when (this) {
        SduiHorizontalArrangement.SpaceBetween -> Arrangement.SpaceBetween
        SduiHorizontalArrangement.SpaceAround -> Arrangement.SpaceAround
        SduiHorizontalArrangement.SpaceEvenly -> Arrangement.SpaceEvenly
        else -> null
    }

/**
 * Layout container that stacks its children on top of each other.
 *
 * @param modifier Layout and styling modifiers to apply to the Box.
 * @param contentAlignment Alignment of children inside the Box.
 * @param propagateMinConstraints Whether the incoming minimum constraints should be passed to the
 *   children.
 * @param content Composable slot for the children elements.
 */
@SduiComponent
@Composable
fun Box(
    modifier: Modifier = Modifier,
    @SduiDefault("SduiAlignment.TopStart") contentAlignment: SduiAlignment = SduiAlignment.TopStart,
    @SduiDefault("false") propagateMinConstraints: Boolean = false,
    @SduiChildren content: @Composable BoxScope.() -> Unit,
) {
    ComposeBox(
        modifier = modifier,
        contentAlignment = contentAlignment.toAlignment(),
        propagateMinConstraints = propagateMinConstraints,
        content = {
            CompositionLocalProvider(
                LocalBoxScope provides this,
                LocalColumnScope provides null,
                LocalRowScope provides null,
            ) {
                content()
            }
        },
    )
}

/**
 * Vertical layout that places its children in a vertical sequence.
 *
 * @param spacing Spacing in dp between adjacent children with `top`, `center` or `bottom`. Ignored
 *   with `spaceBetween`, `spaceAround` and `spaceEvenly`, which share the free space themselves.
 * @param verticalArrangement Arrangement of children along the vertical axis.
 * @param horizontalAlignment Alignment of children along the horizontal axis.
 * @param modifier Layout and styling modifiers to apply to the Column.
 * @param content Composable slot for the children elements.
 */
@SduiComponent
@Composable
fun Column(
    @SduiDefault("0") spacing: Int = 0,
    @SduiDefault("SduiVerticalArrangement.Top")
    verticalArrangement: SduiVerticalArrangement = SduiVerticalArrangement.Top,
    @SduiDefault("SduiHorizontalAlignment.Start")
    horizontalAlignment: SduiHorizontalAlignment = SduiHorizontalAlignment.Start,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable ColumnScope.() -> Unit,
) {
    ComposeColumn(
        modifier = modifier,
        verticalArrangement =
            verticalArrangement.spaceArrangement()
                ?: resolveVerticalArrangement(verticalArrangement, spacing),
        horizontalAlignment = horizontalAlignment.toHorizontalAlignment(),
        content = {
            CompositionLocalProvider(
                LocalColumnScope provides this,
                LocalRowScope provides null,
                LocalBoxScope provides null,
            ) {
                content()
            }
        },
    )
}

/**
 * Horizontal layout that places its children in a horizontal sequence.
 *
 * @param spacing Spacing in dp between adjacent children with `start`, `center` or `end`. Ignored
 *   with `spaceBetween`, `spaceAround` and `spaceEvenly`, which share the free space themselves.
 * @param horizontalArrangement Arrangement of children along the horizontal axis.
 * @param verticalAlignment Alignment of children along the vertical axis.
 * @param modifier Layout and styling modifiers to apply to the Row.
 * @param content Composable slot for the children elements.
 */
@SduiComponent
@Composable
fun Row(
    @SduiDefault("0") spacing: Int = 0,
    @SduiDefault("SduiHorizontalArrangement.Start")
    horizontalArrangement: SduiHorizontalArrangement = SduiHorizontalArrangement.Start,
    @SduiDefault("SduiVerticalAlignment.Top")
    verticalAlignment: SduiVerticalAlignment = SduiVerticalAlignment.Top,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    ComposeRow(
        modifier = modifier,
        horizontalArrangement =
            horizontalArrangement.spaceArrangement()
                ?: resolveHorizontalArrangement(horizontalArrangement, spacing),
        verticalAlignment = verticalAlignment.toVerticalAlignment(),
        content = {
            CompositionLocalProvider(
                LocalRowScope provides this,
                LocalColumnScope provides null,
                LocalBoxScope provides null,
            ) {
                content()
            }
        },
    )
}

/**
 * Empty layout space used to create empty separation between components.
 *
 * @param width Width in dp of the spacer.
 * @param height Height in dp of the spacer.
 * @param modifier Layout and styling modifiers to apply to the spacer.
 */
@SduiComponent
@Composable
fun Spacer(
    @SduiDefault("0") width: Int = 0,
    @SduiDefault("0") height: Int = 0,
    modifier: Modifier = Modifier,
) {
    ComposeSpacer(modifier = modifier.size(width = width.dp, height = height.dp))
}

/**
 * Horizontal layout that wraps items to a new line when horizontal space is exhausted.
 *
 * @param horizontalSpacing Horizontal spacing in dp between adjacent items in a row.
 * @param verticalSpacing Vertical spacing in dp between adjacent rows.
 * @param horizontalArrangement Arrangement of items along the horizontal axis.
 * @param verticalArrangement Arrangement of rows along the vertical axis.
 * @param maxItemsInEachRow Maximum number of items permitted in each row before wrapping.
 * @param modifier Layout and styling modifiers to apply to the FlowRow.
 * @param content Composable slot for the children elements.
 */
@OptIn(ExperimentalLayoutApi::class)
@SduiComponent
@Composable
fun FlowRow(
    @SduiDefault("0") horizontalSpacing: Int = 0,
    @SduiDefault("0") verticalSpacing: Int = 0,
    @SduiDefault("SduiHorizontalArrangement.Start")
    horizontalArrangement: SduiHorizontalArrangement = SduiHorizontalArrangement.Start,
    @SduiDefault("SduiVerticalArrangement.Top")
    verticalArrangement: SduiVerticalArrangement = SduiVerticalArrangement.Top,
    @SduiDefault("2147483647") maxItemsInEachRow: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable FlowRowScope.() -> Unit,
) {
    ComposeFlowRow(
        modifier = modifier,
        horizontalArrangement =
            resolveHorizontalArrangement(horizontalArrangement, horizontalSpacing),
        verticalArrangement = resolveVerticalArrangement(verticalArrangement, verticalSpacing),
        maxItemsInEachRow = maxItemsInEachRow,
        content = content,
    )
}

/**
 * Vertical layout that wraps items to a new column when vertical space is exhausted.
 *
 * @param horizontalSpacing Horizontal spacing in dp between adjacent columns.
 * @param verticalSpacing Vertical spacing in dp between adjacent items in a column.
 * @param horizontalArrangement Arrangement of columns along the horizontal axis.
 * @param verticalArrangement Arrangement of items along the vertical axis.
 * @param maxItemsInEachColumn Maximum number of items permitted in each column before wrapping.
 * @param modifier Layout and styling modifiers to apply to the FlowColumn.
 * @param content Composable slot for the children elements.
 */
@OptIn(ExperimentalLayoutApi::class)
@SduiComponent
@Composable
fun FlowColumn(
    @SduiDefault("0") horizontalSpacing: Int = 0,
    @SduiDefault("0") verticalSpacing: Int = 0,
    @SduiDefault("SduiHorizontalArrangement.Start")
    horizontalArrangement: SduiHorizontalArrangement = SduiHorizontalArrangement.Start,
    @SduiDefault("SduiVerticalArrangement.Top")
    verticalArrangement: SduiVerticalArrangement = SduiVerticalArrangement.Top,
    @SduiDefault("2147483647") maxItemsInEachColumn: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable FlowColumnScope.() -> Unit,
) {
    ComposeFlowColumn(
        modifier = modifier,
        horizontalArrangement =
            resolveHorizontalArrangement(horizontalArrangement, horizontalSpacing),
        verticalArrangement = resolveVerticalArrangement(verticalArrangement, verticalSpacing),
        maxItemsInEachColumn = maxItemsInEachColumn,
        content = content,
    )
}
