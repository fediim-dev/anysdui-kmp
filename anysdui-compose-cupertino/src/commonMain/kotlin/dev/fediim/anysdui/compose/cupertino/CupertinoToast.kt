package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.runtime.TwoWayCodec
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement

private const val TOAST_MIN_HEIGHT_DP = 44
private const val TOAST_MARGIN_DP = 16
private const val SHORT_TOAST_MILLIS = 4_000L
private const val LONG_TOAST_MILLIS = 10_000L

/** How long a CupertinoToastHost shows a message. */
enum class CupertinoToastDuration {
    /** Four seconds. */
    Short,

    /** Ten seconds. */
    Long,

    /** Until the action is tapped, the toast is dismissed or the message path is cleared. */
    Indefinite,
}

/**
 * An iOS-style toast: a short message strip with an optional action, drawn where it is placed.
 *
 * [Invariant] Stateless: it never hides itself and has no timeout. To show a message that goes away
 * by itself, use a CupertinoToastHost. The message takes at most two lines. The action is exposed
 * to screen readers as a button with its label; a blank [actionLabel] draws no action. The toast
 * takes no `enabled`; send no toast rather than a disabled one.
 *
 * @param message The text of the toast.
 * @param actionLabel The label of the action at the end of the strip; omit or leave blank for none.
 * @param onAction Action executed when the action is tapped.
 * @param modifier Layout and styling modifiers to apply to the toast.
 */
@SduiExample(
    name = "cupertino-toast-undo",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "undo_toast"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "undo_toast", "components": [
    {"id": "root", "component": "CupertinoToast", "message": "Message deleted", "actionLabel": "Undo", "onAction": {"event": {"name": "undo_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.FEEDBACK)
@Composable
fun CupertinoToast(
    message: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The label of the action; omit or leave blank for a toast without one."}"""
    )
    @SduiDefault("null")
    actionLabel: JsonElement? = null,
    @SduiUserGesture @SduiDefault("{}") onAction: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val action = boundValue(actionLabel, TwoWayCodec.Text).value
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = TOAST_MIN_HEIGHT_DP.dp)
            .clip(shape)
            .background(CupertinoColor.BarSurface.resolved())
            .border(1.dp, CupertinoColor.Separator.resolved(), shape)
            .padding(start = 16.dp, end = if (action.isBlank()) 16.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            message,
            Modifier.weight(1f).padding(vertical = 10.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = CupertinoColor.Label.resolved(), fontSize = 15.sp),
        )
        if (action.isNotBlank()) CupertinoButton(action, onAction)
    }
}

/**
 * An iOS-style toast host: shows the message written to its `message` path as a toast at the bottom
 * of its box, and reports how it ended.
 *
 * [Invariant] Wrap the page with it, usually as the `content` of a CupertinoScaffold, where the
 * toast sits above the bottom bar. With a [content] the host fills a bounded height and takes the
 * page's height in an unbounded one; it can push siblings in a column. Without one it draws where
 * placed and takes space only while a toast shows. One toast at a time, 16 dp from the bottom and
 * sides, over the content without moving it; a tap on the toast's blank area reaches the page
 * behind. It does not pad the home indicator.
 *
 * [Invariant] A non-empty [message] is shown. When the toast ends on its own (the [duration] ran
 * out, the action was tapped or a screen reader dismissed it) the host writes an empty string to a
 * bound `message` first, then sends [onAction] or [onDismiss]; write the next message after that. A
 * different message written while one is shown replaces it, restarts the timer, and writes and
 * sends nothing. An empty [message] shows nothing and removes a shown one without an event. A
 * literal [message] is shown once, then hidden with one [onDismiss] or [onAction]; it can never be
 * cleared, so bind it.
 *
 * [Invariant] [CupertinoToastDuration.Short] is 4 s and Long 10 s, or the platform's recommended
 * timeout where it gives one, so a screen reader user can reach the action. [onAction] is not
 * marked as a user gesture, so a function that needs a user activation does not run from it. The
 * toast is announced politely and has a dismiss action. The host takes no `enabled`.
 *
 * @param message The text to show: a string, or a `{"@path"}` binding that the host clears when the
 *   toast ends.
 * @param actionLabel The label of the action; omit or leave blank for a toast without one.
 * @param duration How long the toast stays.
 * @param onAction Action executed when the action was tapped, after the path was cleared.
 * @param onDismiss Action executed when the toast timed out or was dismissed, after the path was
 *   cleared.
 * @param modifier Layout and styling modifiers to apply to the host.
 * @param content Component id of the page the toast is drawn over; omit for none.
 */
@SduiExample(
    name = "cupertino-toast-host-saved",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "saved_toast"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "saved_toast", "components": [
    {"id": "root", "component": "CupertinoToastHost", "message": {"@path": "/toast/message"}, "content": "save"},
    {"id": "save", "component": "CupertinoButton", "label": "Save", "onClick": {"event": {"name": "save_tapped"}}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "saved_toast", "path": "/toast", "value": {"message": "Saved"}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.FEEDBACK)
@Composable
fun CupertinoToastHost(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","x-twoWay":true,"description":"Text to show. Bind it with a path: the host shows what is written there and clears it when the toast ends."}"""
    )
    message: JsonElement?,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The label of the action; omit or leave blank for a toast without one."}"""
    )
    @SduiDefault("null")
    actionLabel: JsonElement? = null,
    @SduiDefault("dev.fediim.anysdui.compose.cupertino.CupertinoToastDuration.Short")
    duration: CupertinoToastDuration = CupertinoToastDuration.Short,
    @SduiDefault("{}") onAction: () -> Unit = {},
    @SduiDefault("{}") onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") content: @Composable () -> Unit = {},
) {
    val binding = boundValue(message, TwoWayCodec.Text)
    val hasAction = boundValue(actionLabel, TwoWayCodec.Text).value.isNotBlank()
    var shown by remember(binding.value) { mutableStateOf(binding.value) }
    val latestUpdate by rememberUpdatedState(binding.update)
    val latestAction by rememberUpdatedState(onAction)
    val latestDismiss by rememberUpdatedState(onDismiss)
    val manager = LocalAccessibilityManager.current
    // Every end clears the shown text first, so the timer can never fire after an action.
    fun end(event: () -> Unit) {
        shown = ""
        latestUpdate?.invoke("")
        event()
    }
    LaunchedEffect(shown) {
        if (shown.isNotEmpty() && duration != CupertinoToastDuration.Indefinite) {
            val base =
                if (duration == CupertinoToastDuration.Short) SHORT_TOAST_MILLIS
                else LONG_TOAST_MILLIS
            delay(
                manager?.calculateRecommendedTimeoutMillis(
                    base,
                    containsText = true,
                    containsControls = hasAction,
                ) ?: base
            )
            end(latestDismiss)
        }
    }
    Box(if (slotGiven("content")) modifier.fillMaxSize() else modifier) {
        content()
        if (shown.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(TOAST_MARGIN_DP.dp).semantics {
                    liveRegion = LiveRegionMode.Polite
                    dismiss {
                        end(latestDismiss)
                        true
                    }
                }
            ) {
                CupertinoToast(shown, actionLabel, { end(latestAction) })
            }
        }
    }
}
