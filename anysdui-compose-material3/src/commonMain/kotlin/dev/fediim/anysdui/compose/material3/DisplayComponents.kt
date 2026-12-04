@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.material3

import androidx.compose.material3.CircularProgressIndicator as ComposeCircularProgress
import androidx.compose.material3.HorizontalDivider as ComposeHorizontalDivider
import androidx.compose.material3.Icon as ComposeIcon
import androidx.compose.material3.LinearProgressIndicator as ComposeLinearProgress
import androidx.compose.material3.Text as ComposeText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiTextAlign
import dev.fediim.anysdui.annotations.SduiTextOverflow
import dev.fediim.anysdui.runtime.toTextAlign
import dev.fediim.anysdui.runtime.toTextOverflow
import dev.fediim.anysdui.validation.AnysduiInternalApi

/**
 * Material 3 text component displaying styled text using theme typography and colors.
 *
 * @param text The text string to display.
 * @param color Color token to apply to the text.
 * @param textAlign Horizontal alignment of the text within its bounding box.
 * @param overflow Visual overflow handling strategy when text exceeds line bounds.
 * @param softWrap Whether text should break at soft line breaks.
 * @param maxLines Maximum number of lines permitted before truncation or overflow.
 * @param minLines Minimum height of the text layout in line count.
 * @param style Typography style token to apply to the text.
 * @param modifier Layout and styling modifiers to apply to the text.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3Text(
    text: String,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    color: Color = Color.Unspecified,
    @SduiDefault("SduiTextAlign.Start") textAlign: SduiTextAlign = SduiTextAlign.Start,
    @SduiDefault("SduiTextOverflow.Clip") overflow: SduiTextOverflow = SduiTextOverflow.Clip,
    @SduiDefault("true") softWrap: Boolean = true,
    @SduiDefault("2147483647") maxLines: Int = Int.MAX_VALUE,
    @SduiDefault("1") minLines: Int = 1,
    @SduiRes(ResType.TYPOGRAPHY)
    @SduiDefault("androidx.compose.ui.text.TextStyle.Default")
    style: TextStyle = TextStyle.Default,
    modifier: Modifier = Modifier,
) {
    ComposeText(
        text = text,
        color = color,
        textAlign = textAlign.toTextAlign(),
        overflow = overflow.toTextOverflow(),
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        style = style,
        modifier = modifier,
    )
}

/**
 * Material 3 indeterminate circular progress indicator spinner.
 *
 * @param modifier Layout and styling modifiers to apply to the indicator.
 */
@SduiComponent
@Composable
fun M3CircularProgressIndicator(modifier: Modifier = Modifier) {
    ComposeCircularProgress(modifier = modifier)
}

/**
 * Material 3 indeterminate linear progress bar indicator.
 *
 * @param modifier Layout and styling modifiers to apply to the indicator.
 */
@SduiComponent
@Composable
fun M3LinearProgressIndicator(modifier: Modifier = Modifier) {
    ComposeLinearProgress(modifier = modifier)
}

/**
 * Material 3 thin horizontal divider line separating content blocks.
 *
 * @param color Color token to apply to the divider line.
 * @param modifier Layout and styling modifiers to apply to the divider.
 */
@SduiComponent
@Composable
fun M3Divider(
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    ComposeHorizontalDivider(color = color, modifier = modifier)
}

/**
 * Material 3 vector icon component rendering vector image assets.
 *
 * @param image Vector asset resource token to render.
 * @param tint Color token applied as tint to the icon.
 * @param modifier Layout and styling modifiers to apply to the icon.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3Icon(
    @SduiRes(ResType.ICON) image: ImageVector,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    tint: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    ComposeIcon(
        imageVector = image,
        contentDescription = null,
        tint = tint,
        modifier = modifier,
    )
}
