@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.material

import androidx.compose.foundation.layout.Box as ComposeBox
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column as ComposeColumn
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row as ComposeRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.Button as ComposeButton
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Card as ComposeCard
import androidx.compose.material.Checkbox as ComposeCheckbox
import androidx.compose.material.CircularProgressIndicator as ComposeCircularProgress
import androidx.compose.material.Divider as ComposeDivider
import androidx.compose.material.FloatingActionButton as ComposeFAB
import androidx.compose.material.Icon as ComposeIcon
import androidx.compose.material.IconButton as ComposeIconButton
import androidx.compose.material.LinearProgressIndicator as ComposeLinearProgress
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton as ComposeOutlinedButton
import androidx.compose.material.OutlinedTextField as ComposeOutlinedTextField
import androidx.compose.material.RadioButton as ComposeRadioButton
import androidx.compose.material.Slider as ComposeSlider
import androidx.compose.material.Switch as ComposeSwitch
import androidx.compose.material.Text as ComposeText
import androidx.compose.material.TextButton as ComposeTextButton
import androidx.compose.material.TextField as ComposeTextField
import androidx.compose.material.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiAlignment
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiHorizontalAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalArrangement
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiTextAlign
import dev.fediim.anysdui.annotations.SduiTextOverflow
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.annotations.SduiVerticalAlignment
import dev.fediim.anysdui.annotations.SduiVerticalArrangement
import dev.fediim.anysdui.runtime.LocalColumnScope
import dev.fediim.anysdui.runtime.LocalRowScope
import dev.fediim.anysdui.runtime.resolveHorizontalArrangement
import dev.fediim.anysdui.runtime.resolveVerticalArrangement
import dev.fediim.anysdui.runtime.toAlignment
import dev.fediim.anysdui.runtime.toHorizontalAlignment
import dev.fediim.anysdui.runtime.toTextAlign
import dev.fediim.anysdui.runtime.toTextOverflow
import dev.fediim.anysdui.runtime.toVerticalAlignment
import dev.fediim.anysdui.validation.AnysduiInternalApi

/**
 * Material 2 box layout container that stacks children on top of each other.
 *
 * A `weight` on its children is ignored, and they appear and leave at once.
 *
 * @param modifier Layout and styling modifiers to apply to the box.
 * @param contentAlignment Alignment of children inside the box.
 * @param propagateMinConstraints Whether the incoming minimum constraints should be passed to the
 *   children.
 * @param content Composable slot for the children elements.
 */
@SduiComponent
@Composable
fun M2Box(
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
 * Material 2 vertical layout that places children in a vertical sequence.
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
@SduiComponent
@Composable
fun M2Column(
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
 * Material 2 horizontal layout that places children in a horizontal sequence.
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
@SduiComponent
@Composable
fun M2Row(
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

/**
 * Material 2 filled button component that triggers an action on click.
 *
 * @param onClick Action handler executed when the button is clicked.
 * @param modifier Layout and styling modifiers to apply to the button.
 * @param enabled Whether the button responds to user interaction.
 * @param loading Whether the button is in a loading state, suppressing click interactions.
 * @param containerColor Background color token of the button.
 * @param contentColor Color token applied to text and icon children within the button.
 * @param content Composable slot for the button content.
 */
@SduiComponent
@Composable
fun M2Button(
    @SduiUserGesture onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("false") loading: Boolean = false,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    ComposeButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled && !loading,
        colors =
            if (containerColor == Color.Unspecified && contentColor == Color.Unspecified) {
                ButtonDefaults.buttonColors()
            } else {
                ButtonDefaults.buttonColors(
                    backgroundColor =
                        if (containerColor != Color.Unspecified) containerColor
                        else MaterialTheme.colors.primary,
                    contentColor =
                        if (contentColor != Color.Unspecified) contentColor
                        else
                            contentColorFor(
                                if (containerColor != Color.Unspecified) containerColor
                                else MaterialTheme.colors.primary
                            ),
                )
            },
        content = content,
    )
}

/**
 * Material 2 outlined button with a border and transparent background.
 *
 * @param onClick Action handler executed when the button is clicked.
 * @param modifier Layout and styling modifiers to apply to the button.
 * @param enabled Whether the button responds to user interaction.
 * @param loading Whether the button is in a loading state, suppressing click interactions.
 * @param containerColor Background color token of the button.
 * @param contentColor Color token applied to text and icon children within the button.
 * @param content Composable slot for the button content.
 */
@SduiComponent
@Composable
fun M2OutlinedButton(
    @SduiUserGesture onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("false") loading: Boolean = false,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    ComposeOutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled && !loading,
        colors =
            if (containerColor == Color.Unspecified && contentColor == Color.Unspecified) {
                ButtonDefaults.outlinedButtonColors()
            } else {
                ButtonDefaults.outlinedButtonColors(
                    backgroundColor =
                        if (containerColor != Color.Unspecified) containerColor
                        else Color.Transparent,
                    contentColor =
                        if (contentColor != Color.Unspecified) contentColor
                        else MaterialTheme.colors.primary,
                )
            },
        content = content,
    )
}

/**
 * Material 2 text button with no background or border, used for low-emphasis actions.
 *
 * @param onClick Action handler executed when the button is clicked.
 * @param modifier Layout and styling modifiers to apply to the button.
 * @param enabled Whether the button responds to user interaction.
 * @param loading Whether the button is in a loading state, suppressing click interactions.
 * @param containerColor Background color token of the button.
 * @param contentColor Color token applied to text and icon children within the button.
 * @param content Composable slot for the button content.
 */
@SduiComponent
@Composable
fun M2TextButton(
    @SduiUserGesture onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("false") loading: Boolean = false,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    ComposeTextButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled && !loading,
        colors =
            if (containerColor == Color.Unspecified && contentColor == Color.Unspecified) {
                ButtonDefaults.textButtonColors()
            } else {
                ButtonDefaults.textButtonColors(
                    backgroundColor =
                        if (containerColor != Color.Unspecified) containerColor
                        else Color.Transparent,
                    contentColor =
                        if (contentColor != Color.Unspecified) contentColor
                        else MaterialTheme.colors.primary,
                )
            },
        content = content,
    )
}

/**
 * Material 2 clickable icon button container for standard 48dp touch targets.
 *
 * @param onClick Action handler executed when the icon button is clicked.
 * @param modifier Layout and styling modifiers to apply to the icon button.
 * @param enabled Whether the icon button responds to user interaction.
 * @param loading Whether the icon button is in a loading state, suppressing click interactions.
 * @param content Composable slot for the icon content.
 */
@SduiComponent
@Composable
fun M2IconButton(
    @SduiUserGesture onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("false") loading: Boolean = false,
    @SduiChildren content: @Composable () -> Unit,
) {
    ComposeIconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled && !loading,
        content = content,
    )
}

/**
 * Material 2 floating action button representing the primary action of a screen.
 *
 * @param onClick Action handler executed when the FAB is clicked.
 * @param modifier Layout and styling modifiers to apply to the FAB.
 * @param enabled Whether the FAB responds to user interaction.
 * @param loading Whether the FAB is in a loading state, suppressing click interactions.
 * @param content Composable slot for the FAB content.
 */
@SduiComponent
@Composable
fun M2FAB(
    @SduiUserGesture onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("false") loading: Boolean = false,
    @SduiChildren content: @Composable () -> Unit,
) {
    ComposeFAB(
        onClick = { if (enabled && !loading) onClick() },
        modifier = modifier,
        content = content,
    )
}

/**
 * Material 2 surface card with elevation and rounded corners.
 *
 * [Invariant] An unspecified `containerColor` resolves to `MaterialTheme.colors.surface`; an
 * unspecified `contentColor` resolves to the content colour Material maps to the resolved
 * container, so setting only the container keeps text legible.
 *
 * @param modifier Layout and styling modifiers to apply to the card.
 * @param containerColor Background color token of the card surface.
 * @param contentColor Color token for text and icon elements within the card.
 * @param content Composable slot for the card content.
 */
@SduiExample(
    name = "m2-task-card",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "task"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "task", "components": [
    {"id": "root", "component": "M2Box", "contentAlignment": "bottomEnd", "modifier": [{"type": "fillMaxSize"}, {"type": "padding", "all": 16}], "content": ["task_card", "add_fab"]},
    {"id": "task_card", "component": "M2Card", "modifier": [{"type": "fillMaxWidth"}, {"type": "align", "alignment": "TopCenter"}], "content": ["task_column"]},
    {"id": "task_column", "component": "M2Column", "spacing": 8, "modifier": [{"type": "padding", "all": 16}], "content": ["task_header", "task_progress", "task_status"]},
    {"id": "task_header", "component": "M2Row", "spacing": 8, "verticalAlignment": "centerVertically", "content": ["task_icon", "task_title", "task_edit"]},
    {"id": "task_icon", "component": "M2Icon", "image": {"type": "icon", "value": "star"}, "tint": {"type": "color", "value": "primary"}},
    {"id": "task_title", "component": "M2Text", "text": {"@path": "/task/title"}, "style": {"type": "typography", "value": "h6"}},
    {"id": "task_edit", "component": "M2IconButton", "onClick": {"event": {"name": "edit_task", "context": {"taskId": {"@path": "/task/id"}}}}, "content": ["task_edit_icon"]},
    {"id": "task_edit_icon", "component": "M2Icon", "image": {"type": "icon", "value": "edit"}},
    {"id": "task_progress", "component": "M2LinearProgressIndicator", "modifier": [{"type": "fillMaxWidth"}]},
    {"id": "task_status", "component": "M2Row", "spacing": 8, "verticalAlignment": "centerVertically", "content": ["task_spinner", "task_status_text"]},
    {"id": "task_spinner", "component": "M2CircularProgressIndicator"},
    {"id": "task_status_text", "component": "M2Text", "text": {"@path": "/task/status"}, "style": {"type": "typography", "value": "caption"}, "color": {"type": "color", "value": "onSurface"}},
    {"id": "add_fab", "component": "M2FAB", "onClick": {"event": {"name": "add_task"}}, "content": ["add_icon"]},
    {"id": "add_icon", "component": "M2Icon", "image": {"type": "icon", "value": "add"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "task", "path": "/task", "value": {"id": "t_7", "title": "Publish the release notes", "status": "Uploading the attachments"}}}
]""",
)
@SduiComponent
@Composable
fun M2Card(
    modifier: Modifier = Modifier,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable () -> Unit,
) {
    val resolvedContainer = containerColor.takeOrElse { MaterialTheme.colors.surface }
    ComposeCard(
        modifier = modifier,
        backgroundColor = resolvedContainer,
        contentColor = contentColor.takeOrElse { contentColorFor(resolvedContainer) },
        content = content,
    )
}

/**
 * Material 2 text component displaying styled text using theme typography and colors.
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
@SduiComponent
@Composable
fun M2Text(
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
 * Material 2 filled text input field.
 *
 * @param value Current string value of the input field.
 * @param onValueChange Callback invoked when the user updates the input text.
 * @param enabled Whether the text field responds to user typing and focus.
 * @param readOnly Whether the text field is read-only and prevents editing.
 * @param modifier Layout and styling modifiers to apply to the text field.
 */
@SduiExample(
    name = "m2-signup-form",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "signup"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "signup", "components": [
    {"id": "root", "component": "M2Column", "spacing": 12, "modifier": [{"type": "padding", "all": 16}], "content": ["title", "name_label", "name_field", "email_label", "email_field", "plan_row", "terms_row", "updates_row", "size_label", "size_slider", "rule", "actions"]},
    {"id": "title", "component": "M2Text", "text": "Create account", "style": {"type": "typography", "value": "h5"}},
    {"id": "name_label", "component": "M2Text", "text": "Full name", "style": {"type": "typography", "value": "caption"}},
    {"id": "name_field", "component": "M2TextField", "value": {"@path": "/signup/name"}, "modifier": [{"type": "fillMaxWidth"}]},
    {"id": "email_label", "component": "M2Text", "text": "Email", "style": {"type": "typography", "value": "caption"}},
    {"id": "email_field", "component": "M2OutlinedTextField", "value": {"@path": "/signup/email"}, "modifier": [{"type": "fillMaxWidth"}]},
    {"id": "plan_row", "component": "M2Row", "spacing": 8, "verticalAlignment": "centerVertically", "content": ["plan_free", "plan_free_label", "plan_team", "plan_team_label"]},
    {"id": "plan_free", "component": "M2RadioButton", "selected": {"@path": "/signup/isFree"}, "onClick": {"event": {"name": "choose_plan", "context": {"plan": "free"}}}},
    {"id": "plan_free_label", "component": "M2Text", "text": "Free", "style": {"type": "typography", "value": "body2"}},
    {"id": "plan_team", "component": "M2RadioButton", "selected": {"@path": "/signup/isTeam"}, "onClick": {"event": {"name": "choose_plan", "context": {"plan": "team"}}}},
    {"id": "plan_team_label", "component": "M2Text", "text": "Team", "style": {"type": "typography", "value": "body2"}},
    {"id": "terms_row", "component": "M2Row", "spacing": 8, "verticalAlignment": "centerVertically", "content": ["terms_check", "terms_label"]},
    {"id": "terms_check", "component": "M2Checkbox", "value": {"@path": "/signup/accepted"}},
    {"id": "terms_label", "component": "M2Text", "text": "I accept the terms", "style": {"type": "typography", "value": "body2"}},
    {"id": "updates_row", "component": "M2Row", "horizontalArrangement": "spaceBetween", "verticalAlignment": "centerVertically", "modifier": [{"type": "fillMaxWidth"}], "content": ["updates_label", "updates_switch"]},
    {"id": "updates_label", "component": "M2Text", "text": "Email me product updates", "style": {"type": "typography", "value": "body2"}},
    {"id": "updates_switch", "component": "M2Switch", "value": {"@path": "/signup/updates"}},
    {"id": "size_label", "component": "M2Text", "text": "Text size", "style": {"type": "typography", "value": "caption"}},
    {"id": "size_slider", "component": "M2Slider", "value": {"@path": "/signup/textSize"}, "modifier": [{"type": "fillMaxWidth"}]},
    {"id": "rule", "component": "M2Divider"},
    {"id": "actions", "component": "M2Row", "spacing": 8, "horizontalArrangement": "end", "modifier": [{"type": "fillMaxWidth"}], "content": ["cancel_button", "draft_button", "submit_button"]},
    {"id": "cancel_button", "component": "M2TextButton", "onClick": {"event": {"name": "cancel_signup"}}, "content": ["cancel_label"]},
    {"id": "cancel_label", "component": "M2Text", "text": "Cancel"},
    {"id": "draft_button", "component": "M2OutlinedButton", "onClick": {"event": {"name": "save_draft"}}, "content": ["draft_label"]},
    {"id": "draft_label", "component": "M2Text", "text": "Save draft"},
    {"id": "submit_button", "component": "M2Button", "onClick": {"event": {"name": "submit_signup", "context": {"name": {"@path": "/signup/name"}, "email": {"@path": "/signup/email"}, "isFree": {"@path": "/signup/isFree"}, "isTeam": {"@path": "/signup/isTeam"}, "accepted": {"@path": "/signup/accepted"}, "updates": {"@path": "/signup/updates"}, "textSize": {"@path": "/signup/textSize"}}}}, "content": ["submit_label"]},
    {"id": "submit_label", "component": "M2Text", "text": "Create account"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "signup", "path": "/signup", "value": {"name": "", "email": "", "isFree": true, "isTeam": false, "accepted": false, "updates": true, "textSize": 0.5}}}
]""",
)
@SduiComponent
@Composable
fun M2TextField(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("false") readOnly: Boolean = false,
    modifier: Modifier = Modifier,
) {
    ComposeTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        readOnly = readOnly,
        modifier = modifier,
    )
}

/**
 * Material 2 outlined text input field with a perimeter border.
 *
 * @param value Current string value of the input field.
 * @param onValueChange Callback invoked when the user updates the input text.
 * @param enabled Whether the text field responds to user typing and focus.
 * @param readOnly Whether the text field is read-only and prevents editing.
 * @param modifier Layout and styling modifiers to apply to the text field.
 */
@SduiComponent
@Composable
fun M2OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("false") readOnly: Boolean = false,
    modifier: Modifier = Modifier,
) {
    ComposeOutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        readOnly = readOnly,
        modifier = modifier,
    )
}

/**
 * Material 2 toggle checkbox for binary state selection.
 *
 * @param value Checked state of the checkbox, stored as a JSON boolean.
 * @param onValueChange Callback invoked with the new boolean state when toggled.
 * @param enabled Whether the checkbox accepts user toggles.
 * @param modifier Layout and styling modifiers to apply to the checkbox.
 */
@SduiComponent
@Composable
fun M2Checkbox(
    value: Boolean,
    onValueChange: (Boolean) -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    ComposeCheckbox(
        checked = value,
        onCheckedChange = onValueChange,
        enabled = enabled,
        modifier = modifier,
    )
}

/**
 * Material 2 radio button for mutually exclusive selection among options.
 *
 * @param selected Whether this radio button is currently selected.
 * @param onClick Action handler executed when the radio button is clicked.
 * @param enabled Whether the radio button accepts user clicks.
 * @param modifier Layout and styling modifiers to apply to the radio button.
 */
@SduiComponent
@Composable
fun M2RadioButton(
    @SduiDefault("false") selected: Boolean = false,
    @SduiUserGesture onClick: () -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    ComposeRadioButton(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
    )
}

/**
 * Material 2 toggle switch for toggling a setting on or off.
 *
 * @param value On/off state of the switch, stored as a JSON boolean.
 * @param onValueChange Callback invoked with the new boolean state when toggled.
 * @param enabled Whether the switch accepts user toggles.
 * @param modifier Layout and styling modifiers to apply to the switch.
 */
@SduiComponent
@Composable
fun M2Switch(
    value: Boolean,
    onValueChange: (Boolean) -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    ComposeSwitch(
        checked = value,
        onCheckedChange = onValueChange,
        enabled = enabled,
        modifier = modifier,
    )
}

/**
 * Material 2 continuous slider for selecting a numeric value within a range.
 *
 * @param value Slider position between 0.0 and 1.0, stored as a JSON number.
 * @param onValueChange Callback invoked with the new position (a float) when the slider moves.
 * @param enabled Whether the slider responds to user touch interaction.
 * @param modifier Layout and styling modifiers to apply to the slider.
 */
@SduiComponent
@Composable
fun M2Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    ComposeSlider(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        modifier = modifier,
    )
}

/**
 * Material 2 indeterminate circular progress indicator spinner.
 *
 * @param modifier Layout and styling modifiers to apply to the indicator.
 */
@SduiComponent
@Composable
fun M2CircularProgressIndicator(modifier: Modifier = Modifier) {
    ComposeCircularProgress(modifier = modifier)
}

/**
 * Material 2 indeterminate linear progress bar indicator.
 *
 * @param modifier Layout and styling modifiers to apply to the indicator.
 */
@SduiComponent
@Composable
fun M2LinearProgressIndicator(modifier: Modifier = Modifier) {
    ComposeLinearProgress(modifier = modifier)
}

/**
 * Material 2 thin horizontal divider line separating content blocks.
 *
 * @param color Color token to apply to the divider line.
 * @param modifier Layout and styling modifiers to apply to the divider.
 */
@SduiComponent
@Composable
fun M2Divider(
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    ComposeDivider(color = color, modifier = modifier)
}

/**
 * Material 2 vector icon component rendering vector image assets.
 *
 * @param image Vector asset resource token to render.
 * @param tint Color token applied as tint to the icon.
 * @param modifier Layout and styling modifiers to apply to the icon.
 */
@SduiComponent
@Composable
fun M2Icon(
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
