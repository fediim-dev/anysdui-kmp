package dev.fediim.anysdui.compose.material3

import androidx.compose.material3.AssistChip as ComposeAssistChip
import androidx.compose.material3.Badge as ComposeBadge
import androidx.compose.material3.BadgeDefaults
import androidx.compose.material3.BadgedBox as ComposeBadgedBox
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.FilterChip as ComposeFilterChip
import androidx.compose.material3.InputChip as ComposeInputChip
import androidx.compose.material3.ListItem as ComposeListItem
import androidx.compose.material3.SuggestionChip as ComposeSuggestionChip
import androidx.compose.material3.VerticalDivider as ComposeVerticalDivider
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.runtime.LocalComponentId
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.validation.ComponentNode

/**
 * The effective node of the component being rendered, or null outside a surface.
 *
 * [Invariant] Resolves the node through `resolveEffectiveNode`, so theme-supplied properties count
 * as present.
 */
@Composable
internal fun currentEffectiveNode(): ComponentNode? {
    val scope = LocalRenderScope.current ?: return null
    val id = LocalComponentId.current ?: return null
    val node = scope.state.components[id] ?: return null
    return scope.resolveEffectiveNode(node)
}

/**
 * Whether the current node carries the optional slot [prop].
 *
 * [Invariant] True outside a surface, where there is no node to ask.
 */
@Composable
internal fun slotGiven(prop: String): Boolean {
    val node = currentEffectiveNode() ?: return true
    return node[prop] != null
}

/**
 * Resolves the colours of [M3Badge] as a (container, content) pair.
 *
 * [Invariant] Resolves the container before deriving the content colour, as [m3CardColors] does; an
 * unspecified container is `BadgeDefaults.containerColor`.
 */
@Composable
internal fun m3BadgeColors(containerColor: Color, contentColor: Color): Pair<Color, Color> {
    val container = containerColor.takeOrElse { BadgeDefaults.containerColor }
    return container to contentColor.takeOrElse { contentColorFor(container) }
}

/**
 * Material 3 list item: a headline with optional overline, supporting text, and leading and
 * trailing content.
 *
 * [Invariant] An optional slot that the node does not carry is not passed to Material, so the row
 * keeps the layout of a list item without it.
 *
 * [Invariant] The item has no click handler of its own; make it clickable with a `clickable`
 * modifier op.
 *
 * @param headlineContent Component id of the main text of the item.
 * @param overlineContent Component id of the text above the headline; omit for none.
 * @param supportingContent Component id of the text below the headline; omit for none.
 * @param leadingContent Component id of the content before the headline, such as an icon.
 * @param trailingContent Component id of the content after the headline, such as a meta text.
 * @param modifier Layout and styling modifiers to apply to the item.
 */
@SduiExample(
    name = "m3-list-item",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "inbox"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "inbox", "components": [
    {"id": "root", "component": "M3ListItem", "headlineContent": "title"},
    {"id": "title", "component": "M3Text", "text": "Weekly report"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun M3ListItem(
    @SduiChild headlineContent: @Composable () -> Unit,
    @SduiChild @SduiDefault("{}") overlineContent: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") supportingContent: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") leadingContent: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") trailingContent: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    ComposeListItem(
        headlineContent = headlineContent,
        modifier = modifier,
        overlineContent = if (slotGiven("overlineContent")) overlineContent else null,
        supportingContent = if (slotGiven("supportingContent")) supportingContent else null,
        leadingContent = if (slotGiven("leadingContent")) leadingContent else null,
        trailingContent = if (slotGiven("trailingContent")) trailingContent else null,
    )
}

/**
 * Material 3 assist chip: a compact action related to the current context.
 *
 * [Invariant] An optional icon slot that the node does not carry is not passed to Material.
 *
 * @param onClick Action handler executed when the chip is clicked.
 * @param label Component id of the chip text.
 * @param enabled Whether the chip accepts user clicks.
 * @param leadingIcon Component id of the icon before the label; omit for none.
 * @param trailingIcon Component id of the icon after the label; omit for none.
 * @param modifier Layout and styling modifiers to apply to the chip.
 */
@SduiExample(
    name = "m3-assist-chip",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "assist"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "assist", "components": [
    {"id": "root", "component": "M3AssistChip", "onClick": {"event": {"name": "add_to_calendar"}}, "label": "label"},
    {"id": "label", "component": "M3Text", "text": "Add to calendar"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun M3AssistChip(
    @SduiUserGesture onClick: () -> Unit,
    @SduiChild label: @Composable () -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiChild @SduiDefault("{}") leadingIcon: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") trailingIcon: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    ComposeAssistChip(
        onClick = onClick,
        label = label,
        modifier = modifier,
        enabled = enabled,
        leadingIcon = if (slotGiven("leadingIcon")) leadingIcon else null,
        trailingIcon = if (slotGiven("trailingIcon")) trailingIcon else null,
    )
}

/**
 * Material 3 filter chip: a toggle that narrows or filters content.
 *
 * [Invariant] A click writes the opposite of [value] to the bound path, then runs [onClick]. When
 * [value] is not a `{"@path"}` binding the chip is disabled, so a click writes nothing and sends no
 * action.
 *
 * [Invariant] [value] is a JSON boolean, never the string "true".
 *
 * @param value Whether the chip is selected, a JSON boolean bound with `{"@path"}`.
 * @param onValueChange Callback invoked with the new selected state when the chip is clicked.
 * @param onClick Action handler executed after the selected state was written.
 * @param label Component id of the chip text.
 * @param enabled Whether the chip accepts user clicks.
 * @param leadingIcon Component id of the icon before the label; omit for none.
 * @param trailingIcon Component id of the icon after the label; omit for none.
 * @param modifier Layout and styling modifiers to apply to the chip.
 */
@SduiExample(
    name = "m3-filter-chip",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "filters"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "filters", "components": [
    {"id": "root", "component": "M3FilterChip", "value": {"@path": "/filters/unread"}, "label": "label"},
    {"id": "label", "component": "M3Text", "text": "Unread"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun M3FilterChip(
    value: Boolean,
    onValueChange: (Boolean) -> Unit,
    @SduiUserGesture @SduiDefault("{}") onClick: () -> Unit = {},
    @SduiChild label: @Composable () -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiChild @SduiDefault("{}") leadingIcon: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") trailingIcon: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    ComposeFilterChip(
        selected = value,
        onClick = {
            onValueChange(!value)
            onClick()
        },
        label = label,
        modifier = modifier,
        enabled = enabled,
        leadingIcon = if (slotGiven("leadingIcon")) leadingIcon else null,
        trailingIcon = if (slotGiven("trailingIcon")) trailingIcon else null,
    )
}

/**
 * Material 3 input chip: a removable item the user entered, such as a tag or a recipient.
 *
 * [Invariant] The chip keeps no selection state: [selected] is whatever the node says. An optional
 * slot that the node does not carry is not passed to Material.
 *
 * @param selected Whether the chip is drawn as selected.
 * @param onClick Action handler executed when the chip is clicked.
 * @param label Component id of the chip text.
 * @param enabled Whether the chip accepts user clicks.
 * @param leadingIcon Component id of the icon before the label; omit for none.
 * @param avatar Component id of the avatar before the label; omit for none.
 * @param trailingIcon Component id of the icon after the label, such as a close icon; omit for
 *   none.
 * @param modifier Layout and styling modifiers to apply to the chip.
 */
@SduiExample(
    name = "m3-input-chip",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "recipients"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "recipients", "components": [
    {"id": "root", "component": "M3InputChip", "selected": true, "onClick": {"event": {"name": "remove_recipient", "context": {"id": "ada"}}}, "label": "label"},
    {"id": "label", "component": "M3Text", "text": "Ada"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun M3InputChip(
    @SduiDefault("false") selected: Boolean = false,
    @SduiUserGesture onClick: () -> Unit,
    @SduiChild label: @Composable () -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiChild @SduiDefault("{}") leadingIcon: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") avatar: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") trailingIcon: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    ComposeInputChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier,
        enabled = enabled,
        leadingIcon = if (slotGiven("leadingIcon")) leadingIcon else null,
        avatar = if (slotGiven("avatar")) avatar else null,
        trailingIcon = if (slotGiven("trailingIcon")) trailingIcon else null,
    )
}

/**
 * Material 3 suggestion chip: a dynamically generated hint, such as a quick reply.
 *
 * [Invariant] An optional icon slot that the node does not carry is not passed to Material.
 *
 * @param onClick Action handler executed when the chip is clicked.
 * @param label Component id of the chip text.
 * @param enabled Whether the chip accepts user clicks.
 * @param icon Component id of the icon before the label; omit for none.
 * @param modifier Layout and styling modifiers to apply to the chip.
 */
@SduiExample(
    name = "m3-suggestion-chip",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "replies"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "replies", "components": [
    {"id": "root", "component": "M3SuggestionChip", "onClick": {"event": {"name": "quick_reply"}}, "label": "label"},
    {"id": "label", "component": "M3Text", "text": "Sounds good"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun M3SuggestionChip(
    @SduiUserGesture onClick: () -> Unit,
    @SduiChild label: @Composable () -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiChild @SduiDefault("{}") icon: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    ComposeSuggestionChip(
        onClick = onClick,
        label = label,
        modifier = modifier,
        enabled = enabled,
        icon = if (slotGiven("icon")) icon else null,
    )
}

/**
 * Material 3 badge: a small status dot, or a count label when it has content.
 *
 * [Invariant] Without [content] the badge is the small dot; with it, the larger label badge. The
 * container colour is resolved before the content colour is derived from it, so an explicit
 * [containerColor] gets a readable content colour.
 *
 * @param containerColor Color token for the badge background; omit for the theme error colour.
 * @param contentColor Color token for the content; omit to derive it from the container.
 * @param content Component id of the badge label, such as a count; omit for the small dot.
 * @param modifier Layout and styling modifiers to apply to the badge.
 */
@SduiExample(
    name = "m3-badge",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "unread"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "unread", "components": [
    {"id": "root", "component": "M3Badge", "content": "count"},
    {"id": "count", "component": "M3Text", "text": "3"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun M3Badge(
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiChild @SduiDefault("{}") content: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val (container, onContainer) = m3BadgeColors(containerColor, contentColor)
    ComposeBadge(
        modifier = modifier,
        containerColor = container,
        contentColor = onContainer,
        content = if (slotGiven("content")) ({ content() }) else null,
    )
}

/**
 * Material 3 badged box: an anchor, such as an icon, with a badge pinned to its corner.
 *
 * @param badge Component id of the badge, typically an `M3Badge`.
 * @param content Component id of the anchor the badge is positioned on.
 * @param modifier Layout and styling modifiers to apply to the box.
 */
@SduiExample(
    name = "m3-badged-box",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "inbox_icon"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "inbox_icon", "components": [
    {"id": "root", "component": "M3BadgedBox", "badge": "dot", "content": "icon"},
    {"id": "dot", "component": "M3Badge"},
    {"id": "icon", "component": "M3Text", "text": "Inbox"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun M3BadgedBox(
    @SduiChild badge: @Composable () -> Unit,
    @SduiChild content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    ComposeBadgedBox(badge = { badge() }, modifier = modifier, content = { content() })
}

/**
 * Material 3 vertical divider line separating content side by side.
 *
 * @param thickness Line thickness in dp; the default is the Material divider thickness, 1.
 * @param color Color token to apply to the divider line.
 * @param modifier Layout and styling modifiers to apply to the divider.
 */
@SduiExample(
    name = "m3-vertical-divider",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "split"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "split", "components": [
    {"id": "root", "component": "M3VerticalDivider"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun M3VerticalDivider(
    @SduiDefault("1f") thickness: Float = 1f,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    ComposeVerticalDivider(
        modifier = modifier,
        thickness = thickness.dp,
        color = color.takeOrElse { DividerDefaults.color },
    )
}
