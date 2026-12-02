@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.cupertino

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.runtime.OpenMode
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.runtime.isReducedMotionRequested
import dev.fediim.anysdui.runtime.openModeOf
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

/** The strip of the content a fully open modal leaves uncovered, so the scrim can be tapped. */
private const val SCRIM_STRIP_DP = 56

private const val MODAL_SLIDE_MILLIS = 300

private const val DEFAULT_PANEL_SIZE_DP = 320

/**
 * The open state of a modal and what may change it.
 *
 * [Invariant] [close] and [show] change state only and send no event; on a literal modal they do
 * nothing. [userClose] does nothing unless the modal is [wanted] open, else closes it, then sends
 * the dismiss event once.
 *
 * @property mode How `open` is read.
 * @property wanted Whether the modal is asked to be open now.
 */
internal class ModalOpen(
    val mode: OpenMode,
    val wanted: Boolean,
    val show: () -> Unit,
    val close: () -> Unit,
    val userClose: () -> Unit,
)

/** Reads [open] and [onDismissRequest] into a [ModalOpen]. */
@Composable
internal fun rememberModalOpen(open: JsonElement?, onDismissRequest: () -> Unit): ModalOpen {
    val mode = openModeOf(open)
    val binding = boundValue(open, TwoWayCodec.Bool)
    var localOpen by remember { mutableStateOf(false) }
    val wanted = if (mode == OpenMode.Local) localOpen else binding.value
    val latestWanted by rememberUpdatedState(wanted)
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val write: (Boolean) -> Unit = { next ->
        when (mode) {
            OpenMode.Local -> localOpen = next
            OpenMode.Bound -> binding.update?.invoke(next)
            OpenMode.Literal -> Unit
        }
    }
    // A second close while the first is still sliding finds the modal already wanted closed.
    val userClose = {
        if (latestWanted) {
            write(false)
            latestDismiss()
        }
    }
    return ModalOpen(mode, wanted, { write(true) }, { write(false) }, userClose)
}

/** The edge a modal panel slides in from. */
internal enum class ModalEdge {
    Start,
    Bottom,
}

/**
 * A panel sliding over [content] from [edge], with a scrim between them.
 *
 * [Invariant] The caller checks for a bounded height. Stays inside its own bounds. While the panel
 * is composed the content is inert (no focus, no semantics) and the scrim covers the pointer. The
 * panel takes focus whenever the modal becomes wanted open. Escape and Back close it as a user
 * close, except on a literal modal. A swipe moves the panel with the finger; released at about half
 * or further it settles open, otherwise closed. A swipe can open a [ModalEdge.Start] panel but
 * never a [ModalEdge.Bottom] one.
 *
 * @param swipeable Whether a swipe may move the panel.
 * @param pane The panel's content.
 */
@Composable
internal fun ModalSlideBody(
    edge: ModalEdge,
    state: ModalOpen,
    swipeable: Boolean,
    paneName: String,
    closeName: String,
    pane: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val reduced = isReducedMotionRequested()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val wantOpen = state.wanted
    val position = remember { Animatable(if (wantOpen) 1f else 0f) }
    // The panel's extent along the slide as last measured; 320 dp until the first measure.
    val panelPx = remember { floatArrayOf(DEFAULT_PANEL_SIZE_DP * density.density) }
    val latestWantOpen by rememberUpdatedState(wantOpen)

    suspend fun slideTo(open: Boolean) {
        val target = if (open) 1f else 0f
        if (reduced) position.snapTo(target)
        else position.animateTo(target, tween(MODAL_SLIDE_MILLIS))
    }
    LaunchedEffect(wantOpen) { slideTo(wantOpen) }

    val scrimColor = CupertinoColor.Scrim.resolved()
    val panelShown by remember { derivedStateOf { position.value > 0f } }
    // While the panel is composed the draggable also swallows swipes that may not move it, so that
    // a swipe ending on the scrim is not read as a tap on it. The latch keeps a drag that reached
    // the closed position alive until it is released.
    var moved by remember { mutableStateOf(false) }
    val dragState = rememberDraggableState { delta ->
        if (swipeable) {
            moved = true
            val next = (position.value + delta / panelPx[0]).coerceIn(0f, 1f)
            scope.launch(start = CoroutineStart.UNDISPATCHED) { position.snapTo(next) }
        }
    }
    val swipe =
        Modifier.draggable(
            state = dragState,
            orientation =
                if (edge == ModalEdge.Start) Orientation.Horizontal else Orientation.Vertical,
            enabled = (swipeable && edge == ModalEdge.Start) || panelShown || moved,
            reverseDirection = if (edge == ModalEdge.Start) rtl else true,
            onDragStopped = {
                // A drag that began while swipes were allowed settles even if they were turned off
                // since.
                if (moved) {
                    moved = false
                    val open = position.value >= 0.5f
                    when {
                        !swipeable || open == latestWantOpen -> slideTo(latestWantOpen)
                        // A swipe never opens a bottom panel, also not one that is sliding closed.
                        edge == ModalEdge.Bottom && open -> slideTo(latestWantOpen)
                        open -> state.show()
                        else -> state.userClose()
                    }
                }
            },
        )

    // The content is inert while the panel is composed: no focus, no semantics; the scrim covers
    // the pointer.
    val inert =
        if (panelShown)
            Modifier.focusProperties { onEnter = { cancelFocusChange() } }
                .focusGroup()
                .clearAndSetSemantics {}
        else Modifier

    Layout(
        content = {
            Box(inert) { content() }
            if (panelShown) {
                Box(
                    Modifier.focusProperties { canFocus = false }
                        .drawBehind {
                            drawRect(scrimColor.copy(alpha = SCRIM_ALPHA * position.value))
                        }
                        .semantics { contentDescription = closeName }
                        .clickable(role = Role.Button, onClick = state.userClose)
                )
                ModalPanel(
                    wantOpen,
                    state.mode == OpenMode.Literal,
                    paneName,
                    state.userClose,
                    pane,
                )
            }
        },
        modifier = Modifier.clipToBounds().then(swipe),
    ) { measurables, constraints ->
        val bodyConstraints =
            Constraints(
                minWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else 0,
                maxWidth = constraints.maxWidth,
                minHeight = constraints.maxHeight,
                maxHeight = constraints.maxHeight,
            )
        val body = measurables[0].measure(bodyConstraints)
        val width = body.width
        val height = constraints.maxHeight
        layout(width, height) {
            body.placeRelative(0, 0)
            if (measurables.size > 1) {
                val scrim = measurables[1].measure(Constraints.fixed(width, height))
                val strip = SCRIM_STRIP_DP.dp.roundToPx()
                scrim.placeRelative(0, 0)
                if (edge == ModalEdge.Start) {
                    val panelMax = (width - strip).coerceAtLeast(0)
                    val panel = measurables[2].measure(Constraints(0, panelMax, height, height))
                    panelPx[0] = panel.width.toFloat().coerceAtLeast(1f)
                    panel.placeRelative(
                        -panel.width + (panel.width * position.value).roundToInt(),
                        0,
                    )
                } else {
                    val panelMax = (height - strip).coerceAtLeast(0)
                    val panel = measurables[2].measure(Constraints(width, width, 0, panelMax))
                    panelPx[0] = panel.height.toFloat().coerceAtLeast(1f)
                    panel.place(0, height - (panel.height * position.value).roundToInt())
                }
            }
        }
    }
}

/**
 * The panel: [pane] with the modal's close action, focus and keys.
 *
 * [Invariant] Takes focus whenever the modal becomes wanted open. Escape and Back close it as a
 * user close, except on a [literal] modal, where they are not consumed. A tap on its blank area
 * stops at the panel and never reaches the scrim.
 */
@Composable
private fun ModalPanel(
    wantOpen: Boolean,
    literal: Boolean,
    paneName: String,
    userClose: () -> Unit,
    pane: @Composable () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(wantOpen) { if (wantOpen) focus.requestFocus() }
    Box(
        Modifier.pointerInput(Unit) { detectTapGestures {} }
            .semantics {
                paneTitle = paneName
                dismiss {
                    userClose()
                    true
                }
            }
            .onPreviewKeyEvent { event ->
                val closes = event.key == Key.Escape || event.key == Key.Back
                if (!literal && closes && event.type == KeyEventType.KeyDown) {
                    userClose()
                    true
                } else false
            }
            .focusRequester(focus)
            .focusable()
    ) {
        pane()
    }
}
