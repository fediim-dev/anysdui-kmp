package dev.fediim.anysdui.compose.cupertino

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * An iOS-style text button.
 *
 * @param label The button text.
 * @param onClick Action executed when the user taps the button.
 * @param filled Whether the button has a filled background instead of plain tinted text.
 * @param enabled Whether the button accepts taps.
 * @param modifier Layout and styling modifiers to apply to the button.
 */
@SduiExample(
    name = "cupertino-button-continue",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "onboarding"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "onboarding", "components": [
    {"id": "root", "component": "CupertinoButton", "label": "Continue", "filled": true, "onClick": {"event": {"name": "continue_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.ACTION, "primary_action")
@Composable
fun CupertinoButton(
    label: String,
    @SduiUserGesture onClick: () -> Unit,
    @SduiDefault("false") filled: Boolean = false,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val tint = CupertinoColor.Tint.resolved()
    val onTint = CupertinoColor.OnTint.resolved()
    val fill = if (filled) Modifier.background(tint, RoundedCornerShape(12.dp)) else Modifier
    Box(
        modifier
            .pressAction(enabled, onClick)
            .then(fill)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style =
                TextStyle(
                    color = if (filled) onTint else tint,
                    fontSize = 17.sp,
                    fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                ),
        )
    }
}

/**
 * Makes this a button-role action.
 *
 * [Invariant] Drawn at [DISABLED_ALPHA] and taking no tap or screen reader click while not
 * [enabled]; the click handler checks [enabled] again, so a disabled one never runs [onClick]. The
 * alpha is the first thing applied, so a background placed after it is dimmed too.
 */
@Composable
internal fun Modifier.pressAction(enabled: Boolean, onClick: () -> Unit): Modifier {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    return alpha(if (!enabled) DISABLED_ALPHA else if (pressed) PRESSED_ALPHA else 1f)
        .clickable(
            interactions,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = { if (enabled) onClick() },
        )
}

/** How opaque a pressed button is drawn. */
private const val PRESSED_ALPHA = 0.4f

/** Spokes of the activity indicator. */
private const val SPOKES = 8

/**
 * An iOS-style spinning activity indicator.
 *
 * @param animating Whether the indicator spins; a stopped indicator is hidden.
 * @param modifier Layout and styling modifiers to apply to the indicator.
 */
@SduiExample(
    name = "cupertino-activity-loading",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "loading"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "loading", "components": [
    {"id": "root", "component": "CupertinoActivityIndicator", "animating": {"@path": "/loading/busy"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "loading", "path": "/loading", "value": {"busy": true}}}
]""",
)
@SduiComponent
@Composable
fun CupertinoActivityIndicator(
    @SduiDefault("true") animating: Boolean = true,
    modifier: Modifier = Modifier,
) {
    if (!animating) return
    val spokeColor = CupertinoColor.SecondaryLabel.resolved()
    // A constant one-second turn; nothing the agent sends reaches the animation spec.
    val phase by
        rememberInfiniteTransition()
            .animateFloat(
                0f,
                1f,
                infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
            )
    Canvas(
        modifier.size(INDICATOR_SIZE_DP.dp).semantics {
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        }
    ) {
        val outer = size.minDimension / 2f
        val inner = outer * 0.5f
        val head = (phase * SPOKES).toInt() % SPOKES
        for (spoke in 0 until SPOKES) {
            val behind = (head - spoke + SPOKES) % SPOKES
            val angle = spoke * 2.0 * PI / SPOKES - PI / 2.0
            val dx = cos(angle).toFloat()
            val dy = sin(angle).toFloat()
            drawLine(
                color = spokeColor.copy(alpha = 1f - 0.8f * behind / SPOKES),
                start = center + Offset(dx * inner, dy * inner),
                end = center + Offset(dx * outer, dy * outer),
                strokeWidth = outer * 0.22f,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** How long after it appears the alert's Confirm ignores taps (L7). */
internal val ALERT_CONFIRM_ARMING = 500.milliseconds

/**
 * The clock that measures how long the alert has been shown; a test provides a
 * `kotlin.time.TestTimeSource` around the surface so it need not wait.
 *
 * [Invariant] Read inside the component, so only code that composes the surface can provide it,
 * never anything an agent sends. [Anti-Pattern] Providing anything but a real-time clock outside
 * tests: a source that runs fast shortens the guard against a double tap in real time.
 */
internal val LocalAlertTimeSource = staticCompositionLocalOf<TimeSource> { TimeSource.Monotonic }

/**
 * An iOS-style alert with a title, a message and two buttons, opened by tapping its trigger.
 *
 * @param trigger The component that opens the alert when tapped.
 * @param title The alert title.
 * @param message The alert message.
 * @param confirmLabel The text of the confirming button.
 * @param cancelLabel The text of the cancelling button.
 * @param destructive Whether the confirming button is drawn as destructive (red).
 * @param onConfirm Action executed when the user confirms.
 * @param onCancel Action executed when the user cancels.
 * @param modifier Layout and styling modifiers to apply to the trigger; the alert itself exists
 *   only while it is open.
 */
@SduiExample(
    name = "cupertino-alert-delete",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "notes"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "notes", "components": [
    {"id": "root", "component": "CupertinoAlertDialog", "trigger": "delete_button", "title": "Delete note?", "message": "This cannot be undone.", "confirmLabel": "Delete", "cancelLabel": "Cancel", "destructive": true, "onConfirm": {"event": {"name": "delete_confirmed"}}},
    {"id": "delete_button", "component": "CupertinoButton", "label": "Delete", "onClick": {"event": {"name": "delete_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY, "dialog_overlay")
@Composable
fun CupertinoAlertDialog(
    @SduiChild trigger: @Composable () -> Unit,
    title: String,
    message: String,
    confirmLabel: String,
    @SduiDefault("\"Cancel\"") cancelLabel: String = "Cancel",
    @SduiDefault("false") destructive: Boolean = false,
    @SduiDefault("{}") @SduiUserGesture onConfirm: () -> Unit = {},
    @SduiDefault("{}") onCancel: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val openAlert = { open = true }
    TriggerBox(armed = { true }, onOpen = openAlert, modifier = modifier, trigger = trigger)
    if (open) {
        val cancel = {
            open = false
            onCancel()
        }
        val surface = CupertinoColor.AlertSurface.resolved()
        val labelColor = CupertinoColor.Label.resolved()
        val separator = CupertinoColor.Separator.resolved()
        val tint = CupertinoColor.Tint.resolved()
        val confirmColor = if (destructive) CupertinoColor.Destructive.resolved() else tint
        val timeSource = LocalAlertTimeSource.current
        val shownAt = remember(timeSource) { timeSource.markNow() }
        Dialog(onDismissRequest = cancel) {
            Column(Modifier.width(270.dp).clip(RoundedCornerShape(14.dp)).background(surface)) {
                Column(
                    Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BasicText(
                        title,
                        style =
                            TextStyle(
                                color = labelColor,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            ),
                    )
                    BasicText(
                        message,
                        Modifier.padding(top = 4.dp),
                        style =
                            TextStyle(
                                color = labelColor,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                            ),
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(separator))
                Row(Modifier.fillMaxWidth().height(44.dp)) {
                    AlertButton(cancelLabel, tint, FontWeight.Normal, cancel)
                    Box(Modifier.width(1.dp).fillMaxHeight().background(separator))
                    AlertButton(
                        confirmLabel,
                        confirmColor,
                        FontWeight.SemiBold,
                    ) {
                        // The second tap of a double tap on the trigger lands here: ignored while
                        // unarmed.
                        if (shownAt.elapsedNow() >= ALERT_CONFIRM_ARMING) {
                            open = false
                            onConfirm()
                        }
                    }
                }
            }
        }
    }
}

/**
 * One of the alert's two buttons: [label] centred in half of the row, running [onTap] on a click.
 */
@Composable
private fun RowScope.AlertButton(
    label: String,
    color: Color,
    weight: FontWeight,
    onTap: () -> Unit,
) {
    Box(
        Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button, onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = color, fontSize = 17.sp, fontWeight = weight),
        )
    }
}

/**
 * The box around a surface's trigger: a completed tap on it, or a screen reader's activation, calls
 * [onOpen].
 *
 * [Invariant] [armed] is read at the press, so a tap that closes a surface by landing on the
 * trigger does not also open it. A clickable child's own action still runs. A screen reader's
 * activation runs only a clickable child's own action, not [onOpen].
 */
@Composable
internal fun TriggerBox(
    armed: () -> Boolean,
    onOpen: () -> Unit,
    modifier: Modifier,
    trigger: @Composable () -> Unit,
) {
    val latestArmed by rememberUpdatedState(armed)
    val latestOpen by rememberUpdatedState(onOpen)
    Box(
        modifier
            .opensOnTap({ latestArmed() }) { latestOpen() }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick {
                    latestOpen()
                    true
                }
            }
    ) {
        trigger()
    }
}

/**
 * Runs [onTap] when a press ends as a tap on this element, without consuming anything, so a
 * clickable trigger underneath still runs its own action.
 *
 * [Invariant] Watches one pointer on the Initial pass. It fires on the up only when [armed] was
 * true at the down, every position since the down stayed within the touch slop of it and the up
 * lies inside this element, so a press dragged off, a scroll or slider drag that starts here, a
 * second finger, or a cancelled pointer fires nothing. This is stricter than `clickable`: a press
 * that moves past the slop and ends inside still runs a clickable trigger's own action, but does
 * not fire this.
 */
private fun Modifier.opensOnTap(armed: () -> Boolean, onTap: () -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val wasArmed = armed()
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.singleOrNull { it.id == down.id }
                if (
                    event.changes.size != 1 ||
                        change == null ||
                        (change.position - down.position).getDistance() >
                            viewConfiguration.touchSlop
                ) {
                    return@awaitEachGesture
                }
                if (!change.pressed) {
                    val inside =
                        change.position.x in 0f..size.width.toFloat() &&
                            change.position.y in 0f..size.height.toFloat()
                    if (inside && wasArmed) onTap()
                    return@awaitEachGesture
                }
            }
        }
    }
