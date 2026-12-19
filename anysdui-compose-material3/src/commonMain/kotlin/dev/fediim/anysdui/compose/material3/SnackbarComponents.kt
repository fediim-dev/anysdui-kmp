package dev.fediim.anysdui.compose.material3

import androidx.compose.material3.Snackbar as ComposeSnackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost as ComposeSnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text as ComposeText
import androidx.compose.material3.TextButton as ComposeTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.runtime.ValueBinding
import dev.fediim.anysdui.runtime.bindValue
import kotlinx.serialization.json.JsonElement

/** How long an [M3SnackbarHost] shows a message. */
enum class M3SnackbarDuration {
    /** A few seconds. */
    Short,

    /** About ten seconds. */
    Long,

    /** Until the action is tapped or the message path is cleared. */
    Indefinite,
}

private fun M3SnackbarDuration.toCompose(): SnackbarDuration =
    when (this) {
        M3SnackbarDuration.Short -> SnackbarDuration.Short
        M3SnackbarDuration.Long -> SnackbarDuration.Long
        M3SnackbarDuration.Indefinite -> SnackbarDuration.Indefinite
    }

/**
 * Material 3 snackbar: a short message strip with an optional action, drawn where it is placed.
 *
 * [Invariant] Stateless: it never hides itself and has no timeout. To show a message that goes away
 * by itself, use an [M3SnackbarHost].
 *
 * @param message Text of the snackbar.
 * @param actionLabel Label of the action at the end of the strip; omit for no action.
 * @param onAction Action handler executed when the action is tapped.
 * @param containerColor Background of the snackbar; omit for the Material colour.
 * @param contentColor Colour of the message; omit for the Material colour.
 * @param modifier Layout and styling modifiers to apply to the snackbar.
 */
@SduiExample(
    name = "m3-snackbar",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "doc"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "doc", "components": [
    {"id": "root", "component": "M3Snackbar", "message": "Message deleted", "actionLabel": "Undo", "onAction": {"event": {"name": "undo"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.FEEDBACK)
@Composable
fun M3Snackbar(
    message: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"Label of the action; omit for a snackbar without one."}"""
    )
    @SduiDefault("null")
    actionLabel: String? = null,
    @SduiUserGesture @SduiDefault("{}") onAction: () -> Unit = {},
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    ComposeSnackbar(
        modifier = modifier,
        action =
            actionLabel?.let { label ->
                { ComposeTextButton(onClick = onAction) { ComposeText(label) } }
            },
        containerColor = containerColor.takeOrElse { SnackbarDefaults.color },
        contentColor = contentColor.takeOrElse { SnackbarDefaults.contentColor },
    ) {
        ComposeText(message)
    }
}

/**
 * Material 3 snackbar host: shows the message written to its `message` path as a snackbar, and
 * reports how it ended.
 *
 * [Invariant] Place it where snackbars should appear, usually the `snackbarHost` of an
 * [M3Scaffold]. Each host keeps its own state; a second host shows its own messages.
 *
 * [Invariant] A non-empty [message] is shown. When the snackbar ends on its own (the [duration] ran
 * out, or the action was tapped) the host writes an empty string to a bound `message` first, then
 * sends [onAction] or [onDismiss]; write the next message after that. A message written while one
 * is shown replaces it: the replaced one writes and sends nothing. An empty [message] shows nothing
 * and removes a shown one without an event.
 *
 * [Invariant] With [M3SnackbarDuration.Indefinite] the snackbar ends only on its action or when the
 * path is cleared. With an [actionLabel] the action is drawn, and a tap on it ends the snackbar.
 *
 * @param message Text to show: a string, or a `{"@path"}` binding that the host clears when the
 *   snackbar ends.
 * @param actionLabel Label of the action; omit for a snackbar without one.
 * @param duration How long the snackbar stays.
 * @param onAction Action handler executed when the action was tapped, after the path was cleared.
 * @param onDismiss Action handler executed when the snackbar timed out, after the path was cleared.
 * @param modifier Layout and styling modifiers to apply to the host.
 */
@SduiExample(
    name = "m3-snackbar-host",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "doc"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "doc", "components": [
    {"id": "root", "component": "M3SnackbarHost", "message": {"@path": "/snack/message"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "doc", "path": "/snack", "value": {"message": "Saved"}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.FEEDBACK)
@Composable
fun M3SnackbarHost(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","x-twoWay":true,"description":"Text to show. Bind it with a path: the host shows what is written there and clears it when the snackbar ends."}"""
    )
    message: JsonElement?,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"Label of the action; omit for a snackbar without one."}"""
    )
    @SduiDefault("null")
    actionLabel: String? = null,
    @SduiDefault("dev.fediim.anysdui.compose.material3.M3SnackbarDuration.Short")
    duration: M3SnackbarDuration = M3SnackbarDuration.Short,
    @SduiDefault("{}") onAction: () -> Unit = {},
    @SduiDefault("{}") onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val renderScope = LocalRenderScope.current
    val binding: ValueBinding<String> =
        if (renderScope != null) renderScope.bindValue(message, TwoWayCodec.Text)
        else ValueBinding("", null)
    val hostState = remember { SnackbarHostState() }
    val latestBinding = rememberUpdatedState(binding)
    val latestLabel = rememberUpdatedState(actionLabel)
    val latestDuration = rememberUpdatedState(duration)
    val latestAction = rememberUpdatedState(onAction)
    val latestDismiss = rememberUpdatedState(onDismiss)
    LaunchedEffect(binding.value) {
        val text = binding.value
        if (text.isEmpty()) return@LaunchedEffect
        // A new message cancels this call inside showSnackbar, so a replaced one writes nothing.
        val result =
            hostState.showSnackbar(
                message = text,
                actionLabel = latestLabel.value,
                duration = latestDuration.value.toCompose(),
            )
        latestBinding.value.update?.invoke("")
        when (result) {
            SnackbarResult.ActionPerformed -> latestAction.value()
            SnackbarResult.Dismissed -> latestDismiss.value()
        }
    }
    ComposeSnackbarHost(hostState, modifier)
}
