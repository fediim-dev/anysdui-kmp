package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture

private const val FLOATING_BUTTON_SIZE_DP = 56
private const val CHIP_HEIGHT_DP = 32
private const val CHIP_MARK_DP = 16

/**
 * An iOS-style round action button: a 56 dp circle in the tint colour with a label or an icon.
 *
 * [Invariant] It draws where it is placed and never floats itself; put it in a layout from another
 * catalog to place it at a corner. It draws no shadow. It is 56 dp square. Without [icon] the
 * [label] is drawn; with [icon] only the icon is drawn and the [label] becomes its description for
 * screen readers. It is exposed to screen readers as a button. Which of the two is drawn is read
 * from the server-driven node; called from Kotlin outside a surface, the [icon] slot is drawn
 * (empty by default) and the [label] is only its description.
 *
 * @param label The button text, or the description of [icon].
 * @param onClick Action executed when the user taps the button.
 * @param enabled Whether the button accepts taps.
 * @param modifier Layout and styling modifiers to apply to the button.
 * @param icon Component id drawn instead of the label; omit to draw the label.
 */
@SduiExample(
    name = "cupertino-floating-button-add",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "compose"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "compose", "components": [
    {"id": "root", "component": "CupertinoFloatingButton", "label": "Add", "onClick": {"event": {"name": "add_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.ACTION, "primary_action")
@Composable
fun CupertinoFloatingButton(
    label: String,
    @SduiUserGesture onClick: () -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") icon: @Composable () -> Unit = {},
) {
    val tint = CupertinoColor.Tint.resolved()
    val onTint = CupertinoColor.OnTint.resolved()
    val hasIcon = slotGiven("icon")
    Box(
        modifier
            .size(FLOATING_BUTTON_SIZE_DP.dp)
            .clip(CircleShape)
            .pressAction(enabled, onClick)
            .background(tint, CircleShape)
            .then(if (hasIcon) Modifier.semantics { contentDescription = label } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (hasIcon) icon()
        else
            BasicText(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(6.dp),
                style =
                    TextStyle(
                        color = onTint,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    ),
            )
    }
}

/** How a [CupertinoChip] is drawn; every style is one button with one action. */
enum class CupertinoChipStyle {
    /** A filled capsule with the label in the tint colour. */
    Assist,

    /** A filled capsule with the label in the label colour and a drawn x after it. */
    Input,

    /** An outlined capsule with no fill and the label in the label colour. */
    Suggestion,
}

/**
 * An iOS-style chip: a small capsule button with a label.
 *
 * [Invariant] Every [style] is one button with one action: a tap anywhere on the chip runs
 * [onClick], and the label is its only text. The x of the input style is drawn only; it is not a
 * second target, so the agent sends the removal event from [onClick]. The chip is 32 dp tall; it is
 * narrower than its parent with a short label and no wider than its parent with a long one.
 *
 * @param label The chip text.
 * @param onClick Action executed when the user taps the chip.
 * @param style How the chip is drawn.
 * @param enabled Whether the chip accepts taps.
 * @param modifier Layout and styling modifiers to apply to the chip.
 */
@SduiExample(
    name = "cupertino-chip-reply",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "replies"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "replies", "components": [
    {"id": "root", "component": "CupertinoChip", "label": "Sounds good", "style": "suggestion", "onClick": {"event": {"name": "reply_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.ACTION, "secondary_action")
@Composable
fun CupertinoChip(
    label: String,
    @SduiUserGesture onClick: () -> Unit,
    @SduiDefault("dev.fediim.anysdui.compose.cupertino.CupertinoChipStyle.Assist")
    style: CupertinoChipStyle = CupertinoChipStyle.Assist,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val track = CupertinoColor.Track.resolved()
    val separator = CupertinoColor.Separator.resolved()
    val labelColor =
        if (style == CupertinoChipStyle.Assist) CupertinoColor.Tint.resolved()
        else CupertinoColor.Label.resolved()
    val markColor = CupertinoColor.SecondaryLabel.resolved()
    val surface =
        when (style) {
            CupertinoChipStyle.Suggestion -> Modifier.border(1.dp, separator, CircleShape)
            else -> Modifier.background(track, CircleShape)
        }
    val input = style == CupertinoChipStyle.Input
    Row(
        modifier
            .heightIn(min = CHIP_HEIGHT_DP.dp)
            .clip(CircleShape)
            .pressAction(enabled, onClick)
            .then(surface)
            .padding(start = 12.dp, end = if (input) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
            style = TextStyle(color = labelColor, fontSize = 15.sp),
        )
        if (input)
            Canvas(Modifier.padding(start = 4.dp).size(CHIP_MARK_DP.dp)) {
                val inset = 4.dp.toPx()
                val stroke = 1.5.dp.toPx()
                drawLine(
                    markColor,
                    Offset(inset, inset),
                    Offset(size.width - inset, size.height - inset),
                    stroke,
                    StrokeCap.Round,
                )
                drawLine(
                    markColor,
                    Offset(size.width - inset, inset),
                    Offset(inset, size.height - inset),
                    stroke,
                    StrokeCap.Round,
                )
            }
    }
}
