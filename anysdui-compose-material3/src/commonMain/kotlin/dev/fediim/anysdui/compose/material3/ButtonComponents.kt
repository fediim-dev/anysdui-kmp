package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button as ComposeButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedButton as ComposeElevatedButton
import androidx.compose.material3.FilledTonalButton as ComposeFilledTonalButton
import androidx.compose.material3.FloatingActionButton as ComposeFAB
import androidx.compose.material3.IconButton as ComposeIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton as ComposeOutlinedButton
import androidx.compose.material3.TextButton as ComposeTextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiUserGesture

/**
 * Material 3 filled button representing the highest-emphasis action.
 *
 * @param onClick Action handler executed when the button is clicked.
 * @param modifier Layout and styling modifiers to apply to the button.
 * @param enabled Whether the button responds to user interaction.
 * @param loading Whether the button is in a loading state, suppressing click interactions.
 * @param containerColor Background color token of the button.
 * @param contentColor Color token applied to text and icon children within the button.
 * @param disabledContainerColor Background color token of the button when disabled.
 * @param disabledContentColor Color token applied to text and icon children when disabled.
 * @param content Composable slot for the button content.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3Button(
    @SduiUserGesture onClick: () -> Unit,
    @SduiPreferred modifier: Modifier = Modifier,
    @SduiPreferred @SduiDefault("true") enabled: Boolean = true,
    @SduiPreferred @SduiDefault("false") loading: Boolean = false,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    ComposeButton(
        onClick = observedClick(onClick),
        modifier = modifier,
        enabled = enabled && !loading,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor =
                    disabledContainerColor.takeOrElse {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    },
                disabledContentColor =
                    disabledContentColor.takeOrElse {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
            ),
        content = content,
    )
}

/**
 * Material 3 elevated button providing separation with subtle shadow and elevation.
 *
 * @param onClick Action handler executed when the button is clicked.
 * @param modifier Layout and styling modifiers to apply to the button.
 * @param enabled Whether the button responds to user interaction.
 * @param loading Whether the button is in a loading state, suppressing click interactions.
 * @param containerColor Background color token of the button.
 * @param contentColor Color token applied to text and icon children within the button.
 * @param disabledContainerColor Background color token of the button when disabled.
 * @param disabledContentColor Color token applied to text and icon children when disabled.
 * @param content Composable slot for the button content.
 */
@SduiComponent
@Composable
fun M3ElevatedButton(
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
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    ComposeElevatedButton(
        onClick = observedClick(onClick),
        modifier = modifier,
        enabled = enabled && !loading,
        colors =
            ButtonDefaults.elevatedButtonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor =
                    disabledContainerColor.takeOrElse {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    },
                disabledContentColor =
                    disabledContentColor.takeOrElse {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
            ),
        content = content,
    )
}

/**
 * Material 3 filled tonal button for medium-emphasis actions on prominent backgrounds.
 *
 * @param onClick Action handler executed when the button is clicked.
 * @param modifier Layout and styling modifiers to apply to the button.
 * @param enabled Whether the button responds to user interaction.
 * @param loading Whether the button is in a loading state, suppressing click interactions.
 * @param containerColor Background color token of the button.
 * @param contentColor Color token applied to text and icon children within the button.
 * @param disabledContainerColor Background color token of the button when disabled.
 * @param disabledContentColor Color token applied to text and icon children when disabled.
 * @param content Composable slot for the button content.
 */
@SduiComponent
@Composable
fun M3FilledTonalButton(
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
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    ComposeFilledTonalButton(
        onClick = observedClick(onClick),
        modifier = modifier,
        enabled = enabled && !loading,
        colors =
            ButtonDefaults.filledTonalButtonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor =
                    disabledContainerColor.takeOrElse {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    },
                disabledContentColor =
                    disabledContentColor.takeOrElse {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
            ),
        content = content,
    )
}

/**
 * Material 3 outlined button with a border and transparent background.
 *
 * @param onClick Action handler executed when the button is clicked.
 * @param modifier Layout and styling modifiers to apply to the button.
 * @param enabled Whether the button responds to user interaction.
 * @param loading Whether the button is in a loading state, suppressing click interactions.
 * @param containerColor Background color token of the button.
 * @param contentColor Color token applied to text and icon children within the button.
 * @param disabledContainerColor Background color token of the button when disabled.
 * @param disabledContentColor Color token applied to text and icon children when disabled.
 * @param content Composable slot for the button content.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3OutlinedButton(
    @SduiUserGesture onClick: () -> Unit,
    @SduiPreferred modifier: Modifier = Modifier,
    @SduiPreferred @SduiDefault("true") enabled: Boolean = true,
    @SduiPreferred @SduiDefault("false") loading: Boolean = false,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    ComposeOutlinedButton(
        onClick = observedClick(onClick),
        modifier = modifier,
        enabled = enabled && !loading,
        colors =
            ButtonDefaults.outlinedButtonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor = disabledContainerColor.takeOrElse { Color.Transparent },
                disabledContentColor =
                    disabledContentColor.takeOrElse {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
            ),
        content = content,
    )
}

/**
 * Material 3 text button with no container fill or outline for lowest-emphasis actions.
 *
 * @param onClick Action handler executed when the button is clicked.
 * @param modifier Layout and styling modifiers to apply to the button.
 * @param enabled Whether the button responds to user interaction.
 * @param loading Whether the button is in a loading state, suppressing click interactions.
 * @param containerColor Background color token of the button.
 * @param contentColor Color token applied to text and icon children within the button.
 * @param disabledContainerColor Background color token of the button when disabled.
 * @param disabledContentColor Color token applied to text and icon children when disabled.
 * @param content Composable slot for the button content.
 */
@SduiPreferred
@SduiComponent
@Composable
fun M3TextButton(
    @SduiUserGesture onClick: () -> Unit,
    @SduiPreferred modifier: Modifier = Modifier,
    @SduiPreferred @SduiDefault("true") enabled: Boolean = true,
    @SduiPreferred @SduiDefault("false") loading: Boolean = false,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    ComposeTextButton(
        onClick = observedClick(onClick),
        modifier = modifier,
        enabled = enabled && !loading,
        colors =
            ButtonDefaults.textButtonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor = disabledContainerColor.takeOrElse { Color.Transparent },
                disabledContentColor =
                    disabledContentColor.takeOrElse {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
            ),
        content = content,
    )
}

/**
 * Material 3 clickable icon button container for standard touch targets.
 *
 * @param onClick Action handler executed when the icon button is clicked.
 * @param modifier Layout and styling modifiers to apply to the icon button.
 * @param enabled Whether the icon button responds to user interaction.
 * @param loading Whether the icon button is in a loading state, suppressing click interactions.
 * @param containerColor Background color token of the icon button.
 * @param contentColor Color token applied to icon content.
 * @param disabledContainerColor Background color token of the icon button when disabled.
 * @param disabledContentColor Color token applied to icon content when disabled.
 * @param content Composable slot for the icon content.
 */
@SduiComponent
@Composable
fun M3IconButton(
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
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable () -> Unit,
) {
    ComposeIconButton(
        onClick = observedClick(onClick),
        modifier = modifier,
        enabled = enabled && !loading,
        colors =
            IconButtonDefaults.iconButtonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor = disabledContainerColor.takeOrElse { Color.Transparent },
                disabledContentColor =
                    disabledContentColor.takeOrElse {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
            ),
        content = content,
    )
}

/**
 * Material 3 floating action button representing the primary action of a screen.
 *
 * @param onClick Action handler executed when the FAB is clicked.
 * @param modifier Layout and styling modifiers to apply to the FAB.
 * @param enabled Whether the FAB responds to user interaction.
 * @param loading Whether the FAB is in a loading state, suppressing click interactions.
 * @param content Composable slot for the FAB content.
 */
@SduiExample(
    name = "fab-action",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "tasks"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "tasks", "components": [
    {"id": "root", "component": "M3Box", "contentAlignment": "bottomEnd", "modifier": [{"type": "fillMaxSize"}, {"type": "padding", "all": 16}], "content": ["task_column", "add_fab"]},
    {"id": "task_column", "component": "M3Column", "modifier": [{"type": "fillMaxSize"}], "content": ["task_title"]},
    {"id": "task_title", "component": "M3Text", "text": "Tasks", "style": {"type": "typography", "value": "titleLarge"}},
    {"id": "add_fab", "component": "M3FAB", "onClick": {"event": {"name": "add_task"}}, "content": ["add_icon"]},
    {"id": "add_icon", "component": "M3Icon", "image": {"type": "icon", "value": "add"}}
  ]}}
]""",
)
@SduiPreferred
@SduiComponent
@Composable
fun M3FAB(
    @SduiUserGesture onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("false") loading: Boolean = false,
    @SduiChildren content: @Composable () -> Unit,
) {
    val click = observedClick(onClick)
    ComposeFAB(
        onClick = { if (enabled && !loading) click() },
        modifier = modifier,
        content = content,
    )
}
