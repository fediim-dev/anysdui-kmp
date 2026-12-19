package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu as ComposeDropdownMenu
import androidx.compose.material3.DropdownMenuItem as ComposeDropdownMenuItem
import androidx.compose.material3.Text as ComposeText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import kotlinx.serialization.json.JsonElement

/**
 * Material 3 dropdown menu: a list of choices on a temporary surface anchored to its [trigger].
 *
 * [Invariant] [open] has three modes, as for [M3AlertDialog]: absent, a tap on the [trigger] opens
 * the menu; a `{"@path"}` binding makes the data model the state and the trigger and the user's
 * close write it; a literal boolean is shown as given and the menu refuses to be closed by the
 * user.
 *
 * [Invariant] The menu opens next to the [trigger]; without one it opens at the place of the menu
 * itself. A tap on the trigger of an open menu closes it, once, and does not open it again.
 *
 * [Invariant] Choosing an [M3DropdownMenuItem] closes the menu without sending [onDismissRequest].
 * A close by the user (a tap outside, back or Escape) on a bound menu writes false to the path,
 * then sends [onDismissRequest]; on a literal menu it only sends [onDismissRequest].
 *
 * @param open Whether the menu is open: a boolean, or a `{"@path"}` binding that the menu writes;
 *   omit to let the [trigger] open it.
 * @param onDismissRequest Action handler executed when the user asks to close the menu.
 * @param modifier Layout and styling modifiers to apply to the anchor of the menu.
 * @param trigger Component id drawn in place that opens the menu when tapped; omit for none.
 * @param content Component ids of the menu, in order, usually [M3DropdownMenuItem]s.
 */
@SduiExample(
    name = "m3-dropdown-menu",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "doc"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "doc", "components": [
    {"id": "root", "component": "M3DropdownMenu", "trigger": "more", "content": ["share"]},
    {"id": "more", "component": "Text", "text": "More"},
    {"id": "share", "component": "M3DropdownMenuItem", "text": "Share", "onClick": {"event": {"name": "share"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY)
@Composable
fun M3DropdownMenu(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicBoolean","x-twoWay":true,"description":"Whether the menu is open. Omit it for a menu that a tap on its trigger opens; bind it with a path so the menu follows and writes that boolean."}"""
    )
    @SduiDefault("null")
    open: JsonElement? = null,
    @SduiDefault("{}") onDismissRequest: () -> Unit = {},
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") trigger: @Composable () -> Unit = {},
    @SduiChildren content: @Composable ColumnScope.() -> Unit,
) {
    val overlay = rememberOverlayOpen(open, onDismissRequest)
    Box(modifier) {
        OverlayTrigger(overlay, trigger)
        ComposeDropdownMenu(expanded = overlay.shown, onDismissRequest = overlay.userDismiss) {
            CompositionLocalProvider(LocalOverlayClose provides overlay.close) { content() }
        }
    }
}

/**
 * Material 3 dropdown menu item: one choice of an [M3DropdownMenu].
 *
 * [Invariant] A click closes the enclosing menu without a dismiss event, then runs [onClick].
 * Outside a menu it renders as an item that closes nothing. A disabled item does nothing.
 *
 * @param text Label of the item.
 * @param enabled Whether the item responds to a click.
 * @param onClick Action handler executed after the menu was closed.
 * @param modifier Layout and styling modifiers to apply to the item.
 * @param leadingIcon Component id of the icon before the label; omit for none.
 * @param trailingIcon Component id of the icon after the label; omit for none.
 */
@SduiExample(
    name = "m3-dropdown-menu-item",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "doc"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "doc", "components": [
    {"id": "root", "component": "M3DropdownMenuItem", "text": "Share", "onClick": {"event": {"name": "share"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY)
@Composable
fun M3DropdownMenuItem(
    text: String,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiUserGesture onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") leadingIcon: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") trailingIcon: @Composable () -> Unit = {},
) {
    val close = LocalOverlayClose.current
    ComposeDropdownMenuItem(
        text = { ComposeText(text) },
        onClick = {
            close?.invoke()
            onClick()
        },
        modifier = modifier,
        leadingIcon = if (slotGiven("leadingIcon")) leadingIcon else null,
        trailingIcon = if (slotGiven("trailingIcon")) trailingIcon else null,
        enabled = enabled,
    )
}
