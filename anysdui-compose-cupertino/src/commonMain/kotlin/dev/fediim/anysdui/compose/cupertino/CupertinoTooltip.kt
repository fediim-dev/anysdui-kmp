package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.fediim.anysdui.annotations.SduiAllowedParents
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

private const val DEFAULT_TOOLTIP_LABEL = "Show tooltip"
private const val TOOLTIP_MAX_WIDTH_DP = 280
private const val TOOLTIP_WINDOW_MARGIN_DP = 8
private const val TOOLTIP_ANCHOR_GAP_DP = 4

/** How long a tooltip without an action stays after it showed. */
private const val TOOLTIP_VISIBLE_MILLIS = 1_500L

/**
 * Whether the current component sits in the `tooltip` slot of a CupertinoTooltipBox.
 *
 * [Invariant] False outside such a slot, where a CupertinoTooltip shows an error box.
 */
internal val LocalInTooltipBox = compositionLocalOf { false }

/**
 * Where a tooltip panel goes in its window.
 *
 * [Invariant] Above the anchor with a gap of [gapPx] when it fits there inside [marginPx], else
 * where [pullDownMenuPosition] puts it. The x is always that of [pullDownMenuPosition]. Never
 * throws, whatever the sizes.
 *
 * @param anchor The box's bounds in the window.
 * @param panel The size of the panel.
 */
internal fun tooltipPosition(
    anchor: IntRect,
    window: IntSize,
    direction: LayoutDirection,
    panel: IntSize,
    marginPx: Int,
    gapPx: Int,
): IntOffset {
    val fallback = pullDownMenuPosition(anchor, window, direction, panel, marginPx, gapPx)
    val above = anchor.top - gapPx - panel.height
    return if (above >= marginPx) IntOffset(fallback.x, above) else fallback
}

/**
 * Whether the `tooltip` child of the current node is a CupertinoTooltip that carries an `action`.
 *
 * [Invariant] False outside a surface, for a missing child and for a literal that is no id.
 */
@Composable
private fun tooltipHasAction(): Boolean {
    val scope = LocalRenderScope.current ?: return false
    val id = (currentNode()?.get("tooltip") as? JsonPrimitive)?.content ?: return false
    val child = scope.state.components[id] ?: return false
    return child.component == "CupertinoTooltip" && child["action"] != null
}

/**
 * Calls [onLongPress] when a touch or stylus press stays within the touch slop for the long-press
 * time, then consumes the rest of that press so a clickable child does not also run. Keeps
 * `pressed[0]` true from the first press until every pointer is up.
 *
 * [Invariant] Watches the Initial pass and consumes nothing before the long press, so a tap reaches
 * its child unchanged. Mouse presses, a second finger and a press that moves past the slop start no
 * long press.
 */
private fun Modifier.onTouchLongPress(pressed: BooleanArray, onLongPress: () -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            pressed[0] = true
            try {
                if (down.type == PointerType.Touch || down.type == PointerType.Stylus) {
                    val ended =
                        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            var over = false
                            while (!over) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.singleOrNull { it.id == down.id }
                                over =
                                    event.changes.size != 1 ||
                                        change == null ||
                                        !change.pressed ||
                                        (change.position - down.position).getDistance() >
                                            viewConfiguration.touchSlop
                            }
                            true
                        }
                    if (ended == null) {
                        onLongPress()
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                }
                while (currentEvent.changes.any { it.pressed }) {
                    awaitPointerEvent(PointerEventPass.Initial)
                }
            } finally {
                pressed[0] = false
            }
        }
    }

/**
 * An iOS-style tooltip box: wraps [content] and shows [tooltip] beside it on a long press, on mouse
 * hover or on keyboard focus.
 *
 * [Invariant] [tooltip] must be a CupertinoTooltip; one anywhere outside the tooltip slot of a box
 * shows an error box naming it. A tooltip is local to the renderer: it has no `open` property and
 * no event. A tooltip without an `action` hides after a short time, on hover exit and when focus
 * leaves. One with an `action` stays until a tap outside it or its dismiss action, and focus does
 * not show it. It opens above the box when it fits, else below, kept inside the window, and
 * overlaps what is around it. A long press does not run a clickable child's own action. The box
 * itself is exposed to screen readers as a button named [label] with a long-click action that shows
 * the tooltip; a clickable child stays a separate node, so name the tooltip, not the child. A child
 * that takes no focus shows no tooltip by keyboard. A tooltip in a leaving list child is closed.
 * The box takes no `enabled`; input belongs to the children.
 *
 * @param label The name screen readers announce for the box; blank gives "Show tooltip".
 * @param modifier Layout and styling modifiers to apply to the box.
 * @param tooltip Component id of the tooltip, a CupertinoTooltip.
 * @param content Component id that the tooltip points at.
 */
@SduiExample(
    name = "cupertino-tooltip-box-save",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "save_tip"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "save_tip", "components": [
    {"id": "root", "component": "CupertinoTooltipBox", "label": "About saving", "tooltip": "tip", "content": "save"},
    {"id": "tip", "component": "CupertinoTooltip", "text": "Save the file"},
    {"id": "save", "component": "CupertinoButton", "label": "Save", "onClick": {"event": {"name": "save_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@Composable
fun CupertinoTooltipBox(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The name screen readers announce for the box; blank gives Show tooltip. It names the tooltip, not the child."}"""
    )
    @SduiDefault("null")
    label: JsonElement? = null,
    modifier: Modifier = Modifier,
    @SduiChild tooltip: @Composable () -> Unit,
    @SduiChild content: @Composable () -> Unit,
) {
    val name = boundValue(label, TwoWayCodec.Text).value.ifBlank { DEFAULT_TOOLTIP_LABEL }
    val persistent = tooltipHasAction()
    val state = rememberModalOpen(null, {})
    @OptIn(AnysduiInternalApi::class)
    val shown = state.wanted && LocalRenderScope.current?.isLeaving != true
    val density = LocalDensity.current
    val provider =
        remember(density) {
            val margin = with(density) { TOOLTIP_WINDOW_MARGIN_DP.dp.roundToPx() }
            val gap = with(density) { TOOLTIP_ANCHOR_GAP_DP.dp.roundToPx() }
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset =
                    tooltipPosition(
                        anchorBounds,
                        windowSize,
                        layoutDirection,
                        popupContentSize,
                        margin,
                        gap,
                    )
            }
        }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    // A press on a focusable child moves focus to it; only focus the keyboard moved shows the tip.
    val pressed = remember { booleanArrayOf(false) }
    val latestPersistent by rememberUpdatedState(persistent)
    LaunchedEffect(hovered) {
        if (hovered) state.show() else if (!latestPersistent) state.close()
    }
    LaunchedEffect(focused) {
        if (!latestPersistent) {
            if (focused) state.show() else state.close()
        }
    }
    LaunchedEffect(shown) {
        if (shown && !latestPersistent) {
            delay(TOOLTIP_VISIBLE_MILLIS)
            state.close()
        }
    }
    Box(
        modifier
            .hoverable(hover)
            .onFocusChanged { focused = it.hasFocus && !pressed[0] }
            .onTouchLongPress(pressed, state.show)
            .semantics(mergeDescendants = true) {
                contentDescription = name
                role = Role.Button
                onLongClick(name) {
                    state.show()
                    true
                }
            }
    ) {
        content()
        if (shown) {
            Popup(
                popupPositionProvider = provider,
                onDismissRequest = state.close,
                properties = PopupProperties(focusable = persistent),
            ) {
                Box(
                    Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                        dismiss {
                            state.close()
                            true
                        }
                    }
                ) {
                    CompositionLocalProvider(LocalInTooltipBox provides true) { tooltip() }
                }
            }
        }
    }
}

/**
 * An iOS-style tooltip panel: an optional heading, a text and an optional action below it.
 *
 * [Invariant] Must be the `tooltip` of a CupertinoTooltipBox; anywhere else it shows an error box
 * naming that box. At most 280 dp wide. With an [action] the box keeps the tooltip until a tap
 * outside it. A blank [title] draws no heading. The tooltip takes no `enabled`; input belongs to
 * the action.
 *
 * @param text The tooltip text.
 * @param title The heading above the text; omit or leave blank for none.
 * @param modifier Layout and styling modifiers to apply to the tooltip.
 * @param action Component id of the action below the text, such as a CupertinoButton; omit for
 *   none.
 */
@SduiExample(
    name = "cupertino-tooltip-sync",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "sync_tip"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "sync_tip", "components": [
    {"id": "root", "component": "CupertinoTooltipBox", "label": "About syncing", "tooltip": "tip", "content": "sync"},
    {"id": "tip", "component": "CupertinoTooltip", "title": "Sync", "text": "Keeps your files up to date on every device.", "action": "learn"},
    {"id": "learn", "component": "CupertinoButton", "label": "Learn more", "onClick": {"event": {"name": "learn_more"}}},
    {"id": "sync", "component": "CupertinoButton", "label": "Sync now", "onClick": {"event": {"name": "sync_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY)
@SduiAllowedParents("CupertinoTooltipBox")
@Composable
fun CupertinoTooltip(
    text: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The heading above the text; omit or leave blank for none."}"""
    )
    @SduiDefault("null")
    title: JsonElement? = null,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") action: @Composable () -> Unit = {},
) {
    if (!LocalInTooltipBox.current) {
        RenderComponentError("CupertinoTooltip must be the tooltip of a CupertinoTooltipBox")
        return
    }
    val heading = boundValue(title, TwoWayCodec.Text).value
    val actionGiven = slotGiven("action")
    val shape = RoundedCornerShape(14.dp)
    val label = CupertinoColor.Label.resolved()
    Column(
        modifier
            .widthIn(max = TOOLTIP_MAX_WIDTH_DP.dp)
            .clip(shape)
            .background(CupertinoColor.BarSurface.resolved())
            .border(1.dp, CupertinoColor.Separator.resolved(), shape)
            .padding(12.dp)
    ) {
        if (heading.isNotBlank()) {
            BasicText(
                heading,
                Modifier.padding(bottom = 2.dp),
                style =
                    TextStyle(color = label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            )
        }
        BasicText(text, style = TextStyle(color = label, fontSize = 13.sp))
        if (actionGiven) Box(Modifier.padding(top = 8.dp)) { action() }
    }
}
