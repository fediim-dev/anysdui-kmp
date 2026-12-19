@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog as ComposeAlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet as ComposeModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.OpenMode
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.runtime.ValueBinding
import dev.fediim.anysdui.runtime.bindValue
import dev.fediim.anysdui.runtime.openModeOf
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonElement

/**
 * The open state of one overlay, as the three `open` modes resolve it.
 *
 * [Invariant] [close] only changes state; [userDismiss] is [close] followed by the overlay's
 * `onDismissRequest`, so a bound path reads false by the time the event is sent. A literal `open`
 * ignores [show] and [close], and [userDismiss] then only sends the event.
 */
internal class OverlayOpen(
    val shown: Boolean,
    val show: () -> Unit,
    val close: () -> Unit,
    val userDismiss: () -> Unit,
)

/**
 * Resolves the `open` property of the current component into an [OverlayOpen].
 *
 * [Invariant] Local state starts closed. Outside a surface a bound or literal `open` reads false.
 * [Invariant] Never shown inside a child that is leaving its list (RFC-0006 §6.5): the window it
 * would open is outside the copy's inert modifiers. [Anti-Pattern] Never call [OverlayOpen.show] or
 * [OverlayOpen.close] during composition.
 */
@Composable
internal fun rememberOverlayOpen(open: JsonElement?, onDismissRequest: () -> Unit): OverlayOpen {
    val mode = openModeOf(open)
    val renderScope = LocalRenderScope.current
    val binding: ValueBinding<Boolean> =
        if (renderScope != null) renderScope.bindValue(open, TwoWayCodec.Bool)
        else ValueBinding(false, null)
    var local by remember { mutableStateOf(false) }
    val write: (Boolean) -> Unit = { next ->
        when (mode) {
            OpenMode.Local -> local = next
            OpenMode.Bound -> binding.update?.invoke(next)
            OpenMode.Literal -> Unit
        }
    }
    return OverlayOpen(
        shown =
            renderScope?.isLeaving != true &&
                (if (mode == OpenMode.Local) local else binding.value),
        show = { write(true) },
        close = { write(false) },
        userDismiss = {
            write(false)
            onDismissRequest()
        },
    )
}

/**
 * What a clickable child of a trigger or close slot calls when it is activated by any route
 * (pointer, Enter/Space, the accessibility click). Null outside such a slot.
 */
internal val LocalActivationObserver: ProvidableCompositionLocal<(() -> Unit)?> =
    compositionLocalOf {
        null
    }

/**
 * Returns [onClick] wrapped so that it first reports the activation to the enclosing trigger or
 * close slot; returns [onClick] unchanged outside one.
 */
@Composable
internal fun observedClick(onClick: () -> Unit): () -> Unit {
    val observer = LocalActivationObserver.current
    val latestClick = rememberUpdatedState(onClick)
    val observed =
        remember(observer) {
            {
                observer?.invoke()
                latestClick.value()
            }
        }
    return if (observer == null) onClick else observed
}

private class GestureClaim {
    var claimed = false
}

/**
 * Draws [content] and runs [onActivate] once per activation of it, without consuming the input, so
 * a child's own click still runs.
 *
 * [Invariant] A child that reports through [observedClick] (a button tapped, or activated by
 * Enter/Space or the accessibility click) runs [onActivate] from its own click and claims the
 * gesture. A pointer tap no child claimed (a non-clickable child, or a disabled one) runs it after
 * the release, if [armed] was true at the press and the pointer stayed within the touch slop. Each
 * activation also reaches the enclosing observer.
 */
@Composable
private fun ObservesActivation(
    armed: () -> Boolean,
    onActivate: () -> Unit,
    content: @Composable () -> Unit,
) {
    val latestArmed = rememberUpdatedState(armed)
    val latestActivate = rememberUpdatedState(onActivate)
    val latestEnclosing = rememberUpdatedState(LocalActivationObserver.current)
    val gesture = remember { GestureClaim() }
    val observer: () -> Unit = remember {
        {
            gesture.claimed = true
            if (latestArmed.value()) latestActivate.value()
            latestEnclosing.value?.invoke()
        }
    }
    // ponytail: only the seven buttons report through observedClick; another clickable child
    // (card, chip, list item) still activates on a pointer tap only. Upgrade: call observedClick
    // in its wrapper, or generically in the processor's onClick emit (ComponentParameterResolver).
    Box(
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down =
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                gesture.claimed = false
                val wasArmed = latestArmed.value()
                val up = waitForUpOrCancellation(PointerEventPass.Initial)
                if (
                    up != null &&
                        (up.position - down.position).getDistance() <= viewConfiguration.touchSlop
                ) {
                    // The child's click runs in the Main pass of this same event.
                    awaitPointerEvent(PointerEventPass.Final)
                    if (wasArmed && !gesture.claimed) observer()
                }
            }
        }
    ) {
        CompositionLocalProvider(LocalActivationObserver provides observer, content = content)
    }
}

/** What an item inside an overlay may do to it: close it. Null outside an overlay. */
internal val LocalOverlayClose: ProvidableCompositionLocal<(() -> Unit)?> = compositionLocalOf {
    null
}

/**
 * Draws the optional `trigger` slot in place; a tap, Enter/Space or the accessibility click on it
 * opens [overlay].
 *
 * [Invariant] Draws nothing when the node carries no `trigger`.
 */
@Composable
internal fun OverlayTrigger(overlay: OverlayOpen, trigger: @Composable () -> Unit) {
    if (!slotGiven("trigger")) return
    ObservesActivation(armed = { !overlay.shown }, onActivate = overlay.show, content = trigger)
}

/**
 * Draws [content] so that a tap, Enter/Space or the accessibility click on it closes the overlay by
 * [close], without a dismiss event.
 */
@Composable
private fun ClosesOverlay(close: () -> Unit, content: @Composable () -> Unit) {
    ObservesActivation(armed = { true }, onActivate = close, content = content)
}

/**
 * Material 3 alert dialog: a modal panel over a dimmed page that asks the user to decide.
 *
 * [Invariant] [open] has three modes. Absent, the dialog keeps its own state: it starts closed and
 * a tap, Enter/Space or the accessibility click on the [trigger] opens it. A `{"@path"}` binding
 * makes the data model the state: the dialog follows it, and the trigger and the user's close write
 * it. A literal boolean is shown as given: the dialog refuses to be closed by the user.
 *
 * [Invariant] The [trigger] is drawn in place and opens the dialog on a tap, Enter/Space or the
 * accessibility click, also when it has a click of its own, which still runs. Without a trigger
 * nothing is drawn in place.
 *
 * [Invariant] A tap, Enter/Space or the accessibility click on [confirmButton] or [dismissButton]
 * closes the dialog and sends no [onDismissRequest]; the child's own click still runs. A close by
 * the user (the scrim, back or Escape) on a bound dialog writes false to the path, then sends
 * [onDismissRequest]. On a literal dialog it only sends [onDismissRequest].
 *
 * @param open Whether the dialog is open: a boolean, or a `{"@path"}` binding that the dialog
 *   writes; omit to let the [trigger] open it.
 * @param onDismissRequest Action handler executed when the user asks to close the dialog by the
 *   scrim, back or Escape.
 * @param containerColor Background of the dialog; omit for the Material colour.
 * @param modifier Layout and styling modifiers to apply to the dialog.
 * @param trigger Component id drawn in place that opens the dialog when tapped; omit for none.
 * @param confirmButton Component id of the action that confirms.
 * @param dismissButton Component id of the action that declines; omit for none.
 * @param icon Component id of the icon above the heading; omit for none.
 * @param title Component id of the heading; omit for none.
 * @param text Component id of the message; omit for none.
 */
@SduiExample(
    name = "m3-alert-dialog",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "draft"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "draft", "components": [
    {"id": "root", "component": "M3AlertDialog", "trigger": "ask", "text": "body", "confirmButton": "confirm"},
    {"id": "ask", "component": "Text", "text": "Discard draft"},
    {"id": "body", "component": "Text", "text": "The draft is lost."},
    {"id": "confirm", "component": "M3TextButton", "onClick": {"event": {"name": "confirm_dialog"}}, "content": ["confirm_label"]},
    {"id": "confirm_label", "component": "Text", "text": "Discard"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY, "dialog_overlay")
@Composable
fun M3AlertDialog(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicBoolean","x-twoWay":true,"description":"Whether the dialog is open. Omit it for a dialog that a tap on its trigger opens; bind it with a path so the dialog follows and writes that boolean."}"""
    )
    @SduiDefault("null")
    open: JsonElement? = null,
    @SduiDefault("{}") onDismissRequest: () -> Unit = {},
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") trigger: @Composable () -> Unit = {},
    @SduiChild confirmButton: @Composable () -> Unit,
    @SduiChild @SduiDefault("{}") dismissButton: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") icon: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") title: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") text: @Composable () -> Unit = {},
) {
    val overlay = rememberOverlayOpen(open, onDismissRequest)
    val hasDismissButton = slotGiven("dismissButton")
    val hasIcon = slotGiven("icon")
    val hasTitle = slotGiven("title")
    val hasText = slotGiven("text")
    OverlayTrigger(overlay, trigger)
    if (overlay.shown) {
        ComposeAlertDialog(
            onDismissRequest = overlay.userDismiss,
            confirmButton = { ClosesOverlay(overlay.close, confirmButton) },
            modifier = modifier,
            dismissButton =
                if (hasDismissButton) ({ ClosesOverlay(overlay.close, dismissButton) }) else null,
            icon = if (hasIcon) icon else null,
            title = if (hasTitle) title else null,
            text = if (hasText) text else null,
            containerColor = containerColor.takeOrElse { AlertDialogDefaults.containerColor },
        )
    }
}

/**
 * Material 3 modal bottom sheet: a panel that slides up over a dimmed page and holds a list of
 * children.
 *
 * [Invariant] [open] has three modes, as for [M3AlertDialog]: absent, a tap, Enter/Space or the
 * accessibility click on the [trigger] opens the sheet; a `{"@path"}` binding makes the data model
 * the state and the trigger and the user's close write it; a literal boolean is shown as given and
 * the sheet refuses to be closed by the user.
 *
 * [Invariant] The sheet has no half-open position: it is either shown fully or hidden. A close by
 * the user (the scrim, a swipe down, back or Escape) on a bound sheet writes false to the path,
 * then sends [onDismissRequest], once. On a literal sheet it only sends [onDismissRequest], once
 * per attempt, and the sheet stays where it is.
 *
 * @param open Whether the sheet is open: a boolean, or a `{"@path"}` binding that the sheet writes;
 *   omit to let the [trigger] open it.
 * @param onDismissRequest Action handler executed when the user asks to close the sheet.
 * @param showDragHandle Whether the bar at the top edge of the sheet is drawn.
 * @param containerColor Background of the sheet; omit for the Material colour.
 * @param modifier Layout and styling modifiers to apply to the sheet.
 * @param trigger Component id drawn in place that opens the sheet when tapped; omit for none.
 * @param content Component ids of the sheet, in order.
 */
@SduiExample(
    name = "m3-modal-bottom-sheet",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "share"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "share", "components": [
    {"id": "root", "component": "M3ModalBottomSheet", "trigger": "ask", "content": ["body"]},
    {"id": "ask", "component": "Text", "text": "Share"},
    {"id": "body", "component": "Text", "text": "Share with a link"}
  ]}}
]""",
)
@OptIn(ExperimentalMaterial3Api::class)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY, "sheet_overlay")
@Composable
fun M3ModalBottomSheet(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicBoolean","x-twoWay":true,"description":"Whether the sheet is open. Omit it for a sheet that a tap on its trigger opens; bind it with a path so the sheet follows and writes that boolean."}"""
    )
    @SduiDefault("null")
    open: JsonElement? = null,
    @SduiDefault("{}") onDismissRequest: () -> Unit = {},
    @SduiDefault("true") showDragHandle: Boolean = true,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") trigger: @Composable () -> Unit = {},
    @SduiChildren content: @Composable ColumnScope.() -> Unit,
) {
    val overlay = rememberOverlayOpen(open, onDismissRequest)
    val latestOverlay = rememberUpdatedState(overlay)
    val latestMode = rememberUpdatedState(openModeOf(open))
    val ownMove = remember { booleanArrayOf(false) }
    // A literal sheet vetoes every hide and is told of it here: scrim, Escape, back and a swipe all
    // ask once, and the sheet's own dismiss call that follows a vetoed hide is ignored below.
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ) { next ->
            if (ownMove[0] || next != SheetValue.Hidden || latestMode.value != OpenMode.Literal) {
                true
            } else {
                latestOverlay.value.userDismiss()
                false
            }
        }
    var composed by remember { mutableStateOf(false) }
    // A data close hides the sheet first, then stops composing it.
    LaunchedEffect(overlay.shown) {
        ownMove[0] = true
        try {
            if (overlay.shown) {
                if (composed) sheetState.show()
                composed = true
            } else if (composed) {
                sheetState.hide()
                composed = false
            }
        } finally {
            ownMove[0] = false
        }
    }
    OverlayTrigger(overlay, trigger)
    if (overlay.shown || composed) {
        ComposeModalBottomSheet(
            onDismissRequest = {
                if (latestMode.value != OpenMode.Literal) latestOverlay.value.userDismiss()
            },
            modifier = modifier,
            sheetState = sheetState,
            containerColor = containerColor.takeOrElse { BottomSheetDefaults.ContainerColor },
            dragHandle = if (showDragHandle) ({ BottomSheetDefaults.DragHandle() }) else null,
            content = content,
        )
    }
}
