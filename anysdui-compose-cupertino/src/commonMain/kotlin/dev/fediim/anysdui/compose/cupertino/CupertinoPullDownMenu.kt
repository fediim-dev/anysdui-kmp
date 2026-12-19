package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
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
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonElement

private const val DEFAULT_MENU_TITLE = "Menu"
private const val MENU_WIDTH_DP = 250
private const val MENU_ITEM_MIN_HEIGHT_DP = 44
private const val MENU_WINDOW_MARGIN_DP = 8
private const val MENU_TRIGGER_GAP_DP = 4

/**
 * What a menu item may do to the CupertinoPullDownMenu around it: close it.
 *
 * [Invariant] State only, sends no event. Does nothing to a menu whose `open` is literal. Null
 * outside the `content` slot of a menu.
 */
internal val LocalPullDownMenuClose = compositionLocalOf<(() -> Unit)?> { null }

/**
 * Where a pull-down menu panel goes in its window.
 *
 * [Invariant] Below the trigger with a gap of [gapPx], else above it if it fits there, else at
 * [marginPx] from the top. Aligned to the trigger's start edge, kept [marginPx] inside the window
 * when the panel and both margins fit, at 0 when they do not. Never throws, whatever the sizes.
 *
 * @param anchor The trigger's bounds in the window.
 * @param panel The size of the panel.
 */
internal fun pullDownMenuPosition(
    anchor: IntRect,
    window: IntSize,
    direction: LayoutDirection,
    panel: IntSize,
    marginPx: Int,
    gapPx: Int,
): IntOffset {
    val below = anchor.bottom + gapPx
    val above = anchor.top - gapPx - panel.height
    val y =
        when {
            below + panel.height <= window.height -> below
            above >= 0 -> above
            else -> marginPx
        }
    val start = if (direction == LayoutDirection.Ltr) anchor.left else anchor.right - panel.width
    val x =
        if (panel.width + 2 * marginPx <= window.width)
            start.coerceIn(marginPx, window.width - marginPx - panel.width)
        else 0
    return IntOffset(x, y)
}

/**
 * An iOS-style pull-down menu: a panel of items that opens beside its trigger.
 *
 * [Invariant] Closed, it is its trigger and nothing else. Open, the panel overlaps what is around
 * it and stays inside the window. [open] has three modes. Absent, the menu keeps its own state: it
 * starts closed and a tap on the trigger opens it. A `{"@path"}` binding makes the data model the
 * state: a tap on the trigger writes true and a close writes false. A literal boolean is shown as
 * given and never moved by the user.
 *
 * @param open Whether the menu is open: a boolean, or a `{"@path"}` binding the menu writes; omit
 *   to let the menu keep its own state.
 * @param onDismissRequest Action handler executed when the user closes the menu without choosing an
 *   item.
 * @param label The name screen readers announce for the open panel; blank gives "Menu".
 * @param modifier Layout and styling modifiers to apply to the trigger.
 * @param trigger Component id that opens the menu when tapped.
 * @param content The menu items, from top to bottom; use CupertinoPullDownMenuItem.
 */
@SduiExample(
    name = "cupertino-pull-down-menu-actions",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "actions_menu"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "actions_menu", "components": [
    {"id": "root", "component": "CupertinoPullDownMenu", "trigger": "more", "content": ["copy", "delete"]},
    {"id": "more", "component": "CupertinoButton", "label": "More", "onClick": {"event": {"name": "more_tapped"}}},
    {"id": "copy", "component": "CupertinoPullDownMenuItem", "label": "Copy", "onClick": {"event": {"name": "copy_tapped"}}},
    {"id": "delete", "component": "CupertinoPullDownMenuItem", "label": "Delete", "onClick": {"event": {"name": "delete_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY)
@Composable
fun CupertinoPullDownMenu(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicBoolean","x-twoWay":true,"description":"Whether the menu is open. Omit it for a menu that keeps its own state; bind it with a path so the menu follows and writes that boolean."}"""
    )
    @SduiDefault("null")
    open: JsonElement? = null,
    @SduiDefault("{}") onDismissRequest: () -> Unit = {},
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The name screen readers announce for the open panel; blank gives Menu."}"""
    )
    @SduiDefault("null")
    label: JsonElement? = null,
    modifier: Modifier = Modifier,
    @SduiChild trigger: @Composable () -> Unit,
    @SduiChildren content: @Composable () -> Unit,
) {
    val paneName = boundValue(label, TwoWayCodec.Text).value.ifBlank { DEFAULT_MENU_TITLE }
    val state = rememberModalOpen(open, onDismissRequest)
    @OptIn(AnysduiInternalApi::class)
    val shown = state.wanted && LocalRenderScope.current?.isLeaving != true
    val density = LocalDensity.current
    val provider =
        remember(density) {
            val margin = with(density) { MENU_WINDOW_MARGIN_DP.dp.roundToPx() }
            val gap = with(density) { MENU_TRIGGER_GAP_DP.dp.roundToPx() }
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset =
                    pullDownMenuPosition(
                        anchorBounds,
                        windowSize,
                        layoutDirection,
                        popupContentSize,
                        margin,
                        gap,
                    )
            }
        }
    Box(modifier) {
        TriggerBox(armed = { !shown }, onOpen = state.show, modifier = Modifier, trigger = trigger)
        if (shown) {
            Popup(
                popupPositionProvider = provider,
                onDismissRequest = state.userClose,
                properties = PopupProperties(focusable = true),
            ) {
                MenuPanel(paneName, state, content)
            }
        }
    }
}

@Composable
private fun MenuPanel(paneName: String, state: ModalOpen, content: @Composable () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(14.dp)
    val scroll = rememberScrollState()
    Box(
        Modifier.width(MENU_WIDTH_DP.dp)
            .clip(shape)
            .background(CupertinoColor.BarSurface.resolved())
            .border(1.dp, CupertinoColor.Separator.resolved(), shape)
            .semantics {
                paneTitle = paneName
                dismiss {
                    state.userClose()
                    true
                }
            }
            // The harness' scene does not turn Escape into a back event, a real window does and the
            // popup's own handler would then see it too, so the pane takes it first.
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Escape && event.type == KeyEventType.KeyDown) {
                    state.userClose()
                    true
                } else false
            }
            .focusRequester(focus)
            .focusable()
    ) {
        Column(Modifier.verticalScroll(scroll, enabled = scroll.maxValue > 0)) {
            CompositionLocalProvider(LocalPullDownMenuClose provides state.close) { content() }
        }
    }
}

/**
 * One item of a CupertinoPullDownMenu: an optional icon before and after a one-line label.
 *
 * [Invariant] A tap runs [onClick] and closes the menu without a dismiss event. At least 44 dp tall
 * and as wide as the menu. The item is exposed to screen readers as a button with its label. A
 * disabled item is drawn at half opacity and takes no input. Outside a CupertinoPullDownMenu it
 * shows an error box.
 *
 * @param label The item text.
 * @param onClick Action executed when the user taps the item.
 * @param enabled Whether the item accepts input.
 * @param modifier Layout and styling modifiers to apply to the item.
 * @param leadingIcon Component id drawn before the label.
 * @param trailingIcon Component id drawn after the label.
 */
@SduiExample(
    name = "cupertino-pull-down-menu-item-share",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "share_menu"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "share_menu", "components": [
    {"id": "root", "component": "CupertinoPullDownMenu", "trigger": "more", "content": ["share"]},
    {"id": "more", "component": "CupertinoButton", "label": "More", "onClick": {"event": {"name": "more_tapped"}}},
    {"id": "share", "component": "CupertinoPullDownMenuItem", "label": "Share", "leadingIcon": "busy", "onClick": {"event": {"name": "share"}}},
    {"id": "busy", "component": "CupertinoActivityIndicator"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY)
@SduiAllowedParents("CupertinoPullDownMenu")
@Composable
fun CupertinoPullDownMenuItem(
    label: String,
    @SduiUserGesture onClick: () -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") leadingIcon: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") trailingIcon: @Composable () -> Unit = {},
) {
    val close = LocalPullDownMenuClose.current
    if (close == null) {
        RenderComponentError("CupertinoPullDownMenuItem must be a child of a CupertinoPullDownMenu")
        return
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = MENU_ITEM_MIN_HEIGHT_DP.dp)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clickable(enabled = enabled, role = Role.Button) {
                if (enabled) {
                    close()
                    onClick()
                }
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leadingIcon()
        BasicText(
            label,
            Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = CupertinoColor.Label.resolved(), fontSize = 17.sp),
        )
        trailingIcon()
    }
}
