@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.material3

import androidx.compose.material3.CircularProgressIndicator as ComposeCircularProgress
import androidx.compose.material3.LinearProgressIndicator as ComposeLinearProgress
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.validation.AnysduiInternalApi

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
@SduiExample(
    name = "m3-vertical-divider",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "split"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "split", "components": [
    {"id": "root", "component": "Column", "children": ["panes", "progress"]},
    {"id": "panes", "component": "Row", "align": "center", "children": ["left", "rule", "right"]},
    {"id": "progress", "component": "M3LinearProgressIndicator"},
    {"id": "left", "component": "Text", "text": "Inbox"},
    {"id": "rule", "component": "Divider", "axis": "vertical"},
    {"id": "right", "component": "Text", "text": "Sent"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun M3LinearProgressIndicator(modifier: Modifier = Modifier) {
    ComposeLinearProgress(modifier = modifier)
}
