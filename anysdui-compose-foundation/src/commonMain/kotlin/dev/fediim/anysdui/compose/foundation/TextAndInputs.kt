package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.text.BasicText as ComposeBasicText
import androidx.compose.foundation.text.BasicTextField as ComposeBasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRes

/**
 * Basic text component rendering unstyled or custom styled text without Material defaults.
 *
 * @param text The text string to display.
 * @param style Typography style token to apply.
 * @param color Color token to apply to the text.
 * @param modifier Layout and styling modifiers to apply to the text.
 */
@SduiComponent
@Composable
fun BasicText(
    text: String,
    @SduiRes(ResType.TYPOGRAPHY)
    @SduiDefault("androidx.compose.ui.text.TextStyle.Default")
    style: TextStyle = TextStyle.Default,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    ComposeBasicText(
        text = text,
        modifier = modifier,
        style = if (color != Color.Unspecified) style.copy(color = color) else style,
    )
}

/**
 * Basic text input field providing bare-bones editing functionality without decorations.
 *
 * @param value Current text value of the input field.
 * @param onValueChange Callback invoked when the text value changes.
 * @param enabled Whether the text field accepts user interaction.
 * @param readOnly Whether the text field is read-only and prevents editing.
 * @param textStyle Typography style token to apply to the entered text.
 * @param modifier Layout and styling modifiers to apply to the input field.
 */
@SduiExample(
    name = "login-form",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "login"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "login", "components": [
    {"id": "root", "component": "Column", "spacing": 12, "modifier": [{"type": "padding", "all": 16}], "content": ["username_label", "username_field", "password_label", "password_field", "login_text"]},
    {"id": "username_label", "component": "BasicText", "text": "Username"},
    {"id": "username_field", "component": "BasicTextField", "value": {"@path": "/login/username"}},
    {"id": "password_label", "component": "BasicText", "text": "Password"},
    {"id": "password_field", "component": "BasicTextField", "value": {"@path": "/login/password"}},
    {"id": "login_text", "component": "BasicText", "text": "Log in", "color": {"type": "color", "value": "blue"}, "modifier": [{"type": "clickable", "action": {"event": {"name": "login"}}}]}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "login", "path": "/login", "value": {"username": "", "password": ""}}}
]""",
)
@SduiComponent
@Composable
fun BasicTextField(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("false") readOnly: Boolean = false,
    @SduiRes(ResType.TYPOGRAPHY)
    @SduiDefault("androidx.compose.ui.text.TextStyle.Default")
    textStyle: TextStyle = TextStyle.Default,
    modifier: Modifier = Modifier,
) {
    ComposeBasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        modifier = modifier,
    )
}
