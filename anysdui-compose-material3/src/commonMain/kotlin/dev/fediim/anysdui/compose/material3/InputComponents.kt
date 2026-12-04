package dev.fediim.anysdui.compose.material3

import androidx.compose.material3.Checkbox as ComposeCheckbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField as ComposeOutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton as ComposeRadioButton
import androidx.compose.material3.Slider as ComposeSlider
import androidx.compose.material3.Switch as ComposeSwitch
import androidx.compose.material3.TextField as ComposeTextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiUserGesture

/**
 * Material 3 filled text input field.
 *
 * @param value Current string value of the input field.
 * @param onValueChange Callback invoked when the user updates the input text.
 * @param enabled Whether the text field responds to user typing and focus.
 * @param readOnly Whether the text field is read-only and prevents editing.
 * @param containerColor Background color token of the text field container.
 * @param disabledContainerColor Background color token of the text field container when disabled.
 * @param modifier Layout and styling modifiers to apply to the text field.
 */
@SduiExample(
    name = "m3-preferences-form",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "preferences"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "preferences", "components": [
    {"id": "root", "component": "M3Column", "spacing": 12, "modifier": [{"type": "padding", "all": 16}], "content": ["title", "name_label", "name_field", "email_label", "email_field", "digest_row", "consent_row", "volume_label", "volume_slider", "rule", "data_row", "actions"]},
    {"id": "title", "component": "M3Text", "text": "Preferences", "style": {"type": "typography", "value": "titleLarge"}},
    {"id": "name_label", "component": "M3Text", "text": "Display name", "style": {"type": "typography", "value": "labelMedium"}},
    {"id": "name_field", "component": "M3TextField", "value": {"@path": "/prefs/name"}, "modifier": [{"type": "fillMaxWidth"}]},
    {"id": "email_label", "component": "M3Text", "text": "Email", "style": {"type": "typography", "value": "labelMedium"}},
    {"id": "email_field", "component": "M3OutlinedTextField", "value": {"@path": "/prefs/email"}, "modifier": [{"type": "fillMaxWidth"}]},
    {"id": "digest_row", "component": "M3Row", "spacing": 8, "verticalAlignment": "centerVertically", "content": ["digest_daily", "digest_daily_label", "digest_weekly", "digest_weekly_label"]},
    {"id": "digest_daily", "component": "M3RadioButton", "selected": {"@path": "/prefs/isDaily"}, "onClick": {"event": {"name": "choose_digest", "context": {"digest": "daily"}}}},
    {"id": "digest_daily_label", "component": "M3Text", "text": "Daily digest", "style": {"type": "typography", "value": "bodyMedium"}},
    {"id": "digest_weekly", "component": "M3RadioButton", "selected": {"@path": "/prefs/isWeekly"}, "onClick": {"event": {"name": "choose_digest", "context": {"digest": "weekly"}}}},
    {"id": "digest_weekly_label", "component": "M3Text", "text": "Weekly digest", "style": {"type": "typography", "value": "bodyMedium"}},
    {"id": "consent_row", "component": "M3Row", "spacing": 8, "verticalAlignment": "centerVertically", "content": ["consent_check", "consent_label"]},
    {"id": "consent_check", "component": "M3Checkbox", "value": {"@path": "/prefs/shareUsage"}},
    {"id": "consent_label", "component": "M3Text", "text": "Share anonymous usage data", "style": {"type": "typography", "value": "bodyMedium"}},
    {"id": "volume_label", "component": "M3Text", "text": "Notification volume", "style": {"type": "typography", "value": "labelMedium"}},
    {"id": "volume_slider", "component": "M3Slider", "value": {"@path": "/prefs/volume"}, "modifier": [{"type": "fillMaxWidth"}]},
    {"id": "rule", "component": "M3Divider"},
    {"id": "data_row", "component": "M3Row", "spacing": 8, "content": ["export_button", "preview_button"]},
    {"id": "actions", "component": "M3Row", "spacing": 8, "horizontalArrangement": "end", "modifier": [{"type": "fillMaxWidth"}], "content": ["reset_button", "save_button"]},
    {"id": "reset_button", "component": "M3TextButton", "onClick": {"event": {"name": "reset_preferences"}}, "content": ["reset_label"]},
    {"id": "reset_label", "component": "M3Text", "text": "Reset"},
    {"id": "export_button", "component": "M3OutlinedButton", "onClick": {"event": {"name": "export_preferences"}}, "content": ["export_label"]},
    {"id": "export_label", "component": "M3Text", "text": "Export my data"},
    {"id": "preview_button", "component": "M3FilledTonalButton", "onClick": {"event": {"name": "preview_digest"}}, "content": ["preview_label"]},
    {"id": "preview_label", "component": "M3Text", "text": "Preview digest"},
    {"id": "save_button", "component": "M3ElevatedButton", "onClick": {"event": {"name": "save_preferences", "context": {"name": {"@path": "/prefs/name"}, "email": {"@path": "/prefs/email"}, "isDaily": {"@path": "/prefs/isDaily"}, "isWeekly": {"@path": "/prefs/isWeekly"}, "shareUsage": {"@path": "/prefs/shareUsage"}, "volume": {"@path": "/prefs/volume"}}}}, "content": ["save_label"]},
    {"id": "save_label", "component": "M3Text", "text": "Save"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "preferences", "path": "/prefs", "value": {"name": "Ada Lovelace", "email": "ada@example.com", "isDaily": true, "isWeekly": false, "shareUsage": false, "volume": 0.6}}}
]""",
)
@SduiPreferred
@SduiComponent
@Composable
fun M3TextField(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiPreferred @SduiDefault("true") enabled: Boolean = true,
    @SduiPreferred @SduiDefault("false") readOnly: Boolean = false,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiPreferred modifier: Modifier = Modifier,
) {
    val resolvedDisabled = disabledContainerColor.takeOrElse {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
    }
    val colors =
        if (containerColor != Color.Unspecified) {
            TextFieldDefaults.colors(
                focusedContainerColor = containerColor,
                unfocusedContainerColor = containerColor,
                disabledContainerColor = resolvedDisabled,
            )
        } else {
            TextFieldDefaults.colors(disabledContainerColor = resolvedDisabled)
        }
    ComposeTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        readOnly = readOnly,
        colors = colors,
        modifier = modifier,
    )
}

/**
 * Material 3 outlined text input field with a perimeter border.
 *
 * @param value Current string value of the input field.
 * @param onValueChange Callback invoked when the user updates the input text.
 * @param enabled Whether the text field responds to user typing and focus.
 * @param readOnly Whether the text field is read-only and prevents editing.
 * @param containerColor Background color token of the text field container.
 * @param disabledContainerColor Background color token of the text field container when disabled.
 * @param modifier Layout and styling modifiers to apply to the text field.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiPreferred @SduiDefault("true") enabled: Boolean = true,
    @SduiPreferred @SduiDefault("false") readOnly: Boolean = false,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiPreferred modifier: Modifier = Modifier,
) {
    val resolvedDisabled = disabledContainerColor.takeOrElse {
        Color.Transparent
    }
    val colors =
        if (containerColor != Color.Unspecified) {
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = containerColor,
                unfocusedContainerColor = containerColor,
                disabledContainerColor = resolvedDisabled,
            )
        } else {
            OutlinedTextFieldDefaults.colors(disabledContainerColor = resolvedDisabled)
        }
    ComposeOutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        readOnly = readOnly,
        colors = colors,
        modifier = modifier,
    )
}

/**
 * Material 3 toggle checkbox for binary state selection.
 *
 * @param value Checked state of the checkbox, stored as a JSON boolean.
 * @param onValueChange Callback invoked with the new boolean state when toggled.
 * @param enabled Whether the checkbox accepts user toggles.
 * @param modifier Layout and styling modifiers to apply to the checkbox.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3Checkbox(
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
 * Material 3 radio button for mutually exclusive selection among options.
 *
 * @param selected Whether this radio button is currently selected.
 * @param onClick Action handler executed when the radio button is clicked.
 * @param enabled Whether the radio button accepts user clicks.
 * @param modifier Layout and styling modifiers to apply to the radio button.
 */
@SduiComponent
@Composable
fun M3RadioButton(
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
 * Material 3 toggle switch for toggling a setting on or off.
 *
 * @param value On/off state of the switch, stored as a JSON boolean.
 * @param onValueChange Callback invoked with the new boolean state when toggled.
 * @param enabled Whether the switch accepts user toggles.
 * @param modifier Layout and styling modifiers to apply to the switch.
 */
@SduiExample(
    name = "settings-switch",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "settings"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "settings", "components": [
    {"id": "root", "component": "M3Row", "horizontalArrangement": "spaceBetween", "verticalAlignment": "centerVertically", "modifier": [{"type": "fillMaxWidth"}, {"type": "padding", "horizontal": 16, "vertical": 12}], "content": ["dark_mode_label", "dark_mode_switch"]},
    {"id": "dark_mode_label", "component": "M3Text", "text": "Dark mode", "style": {"type": "typography", "value": "bodyLarge"}},
    {"id": "dark_mode_switch", "component": "M3Switch", "value": {"@path": "/settings/darkMode"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "settings", "path": "/settings", "value": {"darkMode": false}}}
]""",
)
@SduiPreferred
@SduiComponent
@Composable
fun M3Switch(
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
 * Material 3 continuous slider for selecting a numeric value within a range.
 *
 * @param value Slider position between 0.0 and 1.0, stored as a JSON number.
 * @param onValueChange Callback invoked with the new position (a float) when the slider moves.
 * @param enabled Whether the slider responds to user touch interaction.
 * @param modifier Layout and styling modifiers to apply to the slider.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3Slider(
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
