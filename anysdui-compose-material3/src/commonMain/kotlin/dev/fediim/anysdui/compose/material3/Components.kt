@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.layout.Box as ComposeBox
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column as ComposeColumn
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row as ComposeRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.annotations.SduiAlignment
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiHorizontalAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalArrangement
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiVerticalAlignment
import dev.fediim.anysdui.annotations.SduiVerticalArrangement
import dev.fediim.anysdui.runtime.LocalColumnScope
import dev.fediim.anysdui.runtime.LocalRowScope
import dev.fediim.anysdui.runtime.resolveHorizontalArrangement
import dev.fediim.anysdui.runtime.resolveVerticalArrangement
import dev.fediim.anysdui.runtime.toAlignment
import dev.fediim.anysdui.runtime.toHorizontalAlignment
import dev.fediim.anysdui.runtime.toVerticalAlignment
import dev.fediim.anysdui.validation.AnysduiInternalApi

/**
 * Material 3 box layout container that stacks children on top of each other.
 *
 * A `weight` on its children is ignored, and they appear and leave at once.
 *
 * @param modifier Layout and styling modifiers to apply to the box.
 * @param contentAlignment Alignment of children inside the box.
 * @param propagateMinConstraints Whether the incoming minimum constraints should be passed to the
 *   children.
 * @param content Composable slot for the children elements.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3Box(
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
                LocalColumnScope provides null,
                LocalRowScope provides null,
            ) {
                content()
            }
        },
    )
}

/**
 * Material 3 vertical layout that places children in a vertical sequence.
 *
 * Its children's `weight` applies, and under a theme whose `motion` has an `enter` or `exit` they
 * animate in and out.
 *
 * @param spacing Spacing in dp between adjacent children.
 * @param verticalArrangement Arrangement of children along the vertical axis.
 * @param horizontalAlignment Alignment of children along the horizontal axis.
 * @param modifier Layout and styling modifiers to apply to the column.
 * @param content Composable slot for the children elements.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3Column(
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
        verticalArrangement = resolveVerticalArrangement(verticalArrangement, spacing),
        horizontalAlignment = horizontalAlignment.toHorizontalAlignment(),
        content = {
            CompositionLocalProvider(
                LocalColumnScope provides this,
                LocalRowScope provides null,
            ) {
                content()
            }
        },
    )
}

/**
 * Material 3 horizontal layout that places children in a horizontal sequence.
 *
 * Its children's `weight` applies, and under a theme whose `motion` has an `enter` or `exit` they
 * animate in and out.
 *
 * @param spacing Spacing in dp between adjacent children.
 * @param horizontalArrangement Arrangement of children along the horizontal axis.
 * @param verticalAlignment Alignment of children along the vertical axis.
 * @param modifier Layout and styling modifiers to apply to the row.
 * @param content Composable slot for the children elements.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3Row(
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
        horizontalArrangement = resolveHorizontalArrangement(horizontalArrangement, spacing),
        verticalAlignment = verticalAlignment.toVerticalAlignment(),
        content = {
            CompositionLocalProvider(
                LocalRowScope provides this,
                LocalColumnScope provides null,
            ) {
                content()
            }
        },
    )
}
