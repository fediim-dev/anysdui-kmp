package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import dev.fediim.anysdui.annotations.SduiAllowedChildren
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
import dev.fediim.anysdui.runtime.TwoWayCodec
import kotlinx.serialization.json.JsonElement

/** Most characters a badge keeps; the rest are cut. */
internal const val MAX_BADGE_CHARS: Int = 8

private const val TAB_BAR_HEIGHT_DP = 49

private val LocalTabSelection = compositionLocalOf<KeySelection?> { null }

/**
 * An iOS-style tab bar at the bottom of a screen: tab items in equal cells, one selected.
 *
 * [Invariant] Opaque, draws its own system-bar inset inside its background, and never draws outside
 * its bounds. Items get equal cells that meet exactly, so none overlaps another; many items get
 * narrow cells and ellipsised labels. A tap on an item stores its key in `value`, then runs the
 * item's action. A literal `value` disables every item. The bar takes no `enabled`; input belongs
 * to the items.
 *
 * @param value The key of the selected item. Bind it to a string in the data model so a tap writes
 *   back.
 * @param modifier Layout and styling modifiers to apply to the bar.
 * @param content The tab items, from start to end; use CupertinoTabBarItem.
 */
@SduiExample(
    name = "cupertino-tab-bar-sections",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "sections_bar"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "sections_bar", "components": [
    {"id": "root", "component": "CupertinoTabBar", "value": {"@path": "/nav/page"}, "content": ["home", "inbox"]},
    {"id": "home", "component": "CupertinoTabBarItem", "key": "home", "label": "Home"},
    {"id": "inbox", "component": "CupertinoTabBarItem", "key": "inbox", "label": "Inbox"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "sections_bar", "path": "/nav", "value": {"page": "home"}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedChildren("CupertinoTabBarItem")
@Composable
fun CupertinoTabBar(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The key of the selected item. Bind it to a string in the data model so a tap writes back."}"""
    )
    value: JsonElement?,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable () -> Unit,
) {
    val selection = boundKeySelection(value)
    BottomBarFrame(modifier) {
        CompositionLocalProvider(LocalTabSelection provides selection) {
            Layout(
                content = content,
                modifier =
                    Modifier.fillMaxWidth()
                        .heightIn(min = TAB_BAR_HEIGHT_DP.dp)
                        .clipToBounds()
                        .selectableGroup(),
            ) { measurables, constraints ->
                val count = measurables.size
                val bounded = constraints.hasBoundedWidth
                val width = constraints.maxWidth
                val placeables = measurables.mapIndexed { index, measurable ->
                    if (bounded) {
                        val cell = (index + 1) * width / count - index * width / count
                        measurable.measure(
                            Constraints(cell, cell, constraints.minHeight, constraints.maxHeight)
                        )
                    } else {
                        measurable.measure(
                            Constraints(
                                minHeight = constraints.minHeight,
                                maxHeight = constraints.maxHeight,
                            )
                        )
                    }
                }
                val barWidth = if (bounded) width else placeables.sumOf { it.width }
                val barHeight =
                    constraints.constrainHeight(
                        placeables.maxOfOrNull { it.height } ?: constraints.minHeight
                    )
                layout(barWidth, barHeight) {
                    var next = 0
                    placeables.forEachIndexed { index, placeable ->
                        val x = if (bounded) index * width / count else next
                        placeable.placeRelative(x, (barHeight - placeable.height) / 2)
                        next += placeable.width
                    }
                }
            }
        }
    }
}

/**
 * One tab of a CupertinoTabBar: an optional icon above a one-line label.
 *
 * [Invariant] Selected when the bar's `value` equals [key]; the label is drawn in the tint colour
 * when selected and in the secondary label colour otherwise. A tap stores [key] in the bar's
 * `value` and then runs [onClick]. The item is exposed to screen readers as a tab with its label
 * and its selected state. Outside a CupertinoTabBar it shows an error box. A child from another
 * catalog in [icon] draws its own colour; the selection is shown by the label only.
 *
 * @param key The value the bar's `value` holds while this item is selected.
 * @param label The text under the icon.
 * @param onClick Action executed after a tap stores the key.
 * @param enabled Whether the item accepts input; a literal bar `value` disables it whatever this
 *   says.
 * @param modifier Layout and styling modifiers to apply to the item.
 * @param icon Component id drawn above the label; omit for a label only item.
 */
@SduiExample(
    name = "cupertino-tab-bar-item-inbox",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "inbox_tab"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "inbox_tab", "components": [
    {"id": "root", "component": "CupertinoTabBar", "value": {"@path": "/nav/page"}, "content": ["inbox"]},
    {"id": "inbox", "component": "CupertinoTabBarItem", "key": "inbox", "label": "Inbox", "icon": "unread", "onClick": {"event": {"name": "inbox_tapped"}}},
    {"id": "unread", "component": "CupertinoBadgedBox", "badge": "dot", "content": "spinner"},
    {"id": "dot", "component": "CupertinoBadge"},
    {"id": "spinner", "component": "CupertinoActivityIndicator"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "inbox_tab", "path": "/nav", "value": {"page": "home"}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedParents("CupertinoTabBar")
@Composable
fun CupertinoTabBarItem(
    key: String,
    label: String,
    @SduiUserGesture @SduiDefault("{}") onClick: () -> Unit = {},
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") icon: @Composable () -> Unit = {},
) {
    val selection = LocalTabSelection.current
    if (selection == null) {
        RenderComponentError("CupertinoTabBarItem must be a child of a CupertinoTabBar")
        return
    }
    val selected = selection.value == key
    val color =
        if (selected) CupertinoColor.Tint.resolved() else CupertinoColor.SecondaryLabel.resolved()
    Column(
        modifier
            .fillMaxWidth()
            .keySelectable(selection, key, enabled, onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        icon()
        BasicText(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = color, fontSize = 10.sp, textAlign = TextAlign.Center),
        )
    }
}

/**
 * An iOS-style badge: a red dot, or a short text on a red capsule.
 *
 * [Invariant] Never draws outside its own bounds. Absent, blank or unreadable [text] gives the dot;
 * longer text is cut to 8 characters. The text is readable by screen readers; the dot has none. The
 * badge takes no `enabled`; it has no input.
 *
 * @param text The badge text, such as a count; omit for a dot.
 * @param modifier Layout and styling modifiers to apply to the badge.
 */
@SduiExample(
    name = "cupertino-badge-count",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "unread_count"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "unread_count", "components": [
    {"id": "root", "component": "CupertinoBadge", "text": "3"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun CupertinoBadge(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The badge text, such as a count; omit for a dot."}"""
    )
    @SduiDefault("null")
    text: JsonElement? = null,
    modifier: Modifier = Modifier,
) {
    val fill = CupertinoColor.Destructive.resolved()
    val shown =
        boundValue(text, TwoWayCodec.Text).value.takeIf { it.isNotBlank() }?.take(MAX_BADGE_CHARS)
    if (shown == null) {
        Box(modifier.size(10.dp).background(fill, CircleShape))
    } else {
        val onFill = CupertinoColor.OnDestructive.resolved()
        Box(
            modifier
                .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                .background(fill, CircleShape)
                .padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                shown,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = onFill, fontSize = 12.sp, textAlign = TextAlign.Center),
            )
        }
    }
}

/**
 * A component with a badge on its top-end corner.
 *
 * [Invariant] Never draws outside its bounds, and clips a content that does. The box is the content
 * plus half the badge on the top and end sides, so the badge is centred on the content's top-end
 * corner and drawn on top of it. Neither slot reacts to pointers beyond its own content, so the
 * content stays tappable. The box takes no `enabled`; input belongs to the content.
 *
 * @param badge Component id of the badge, usually a CupertinoBadge.
 * @param content Component id of the component the badge sits on.
 * @param modifier Layout and styling modifiers to apply to the box.
 */
@SduiExample(
    name = "cupertino-badged-box-inbox",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "inbox_badge"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "inbox_badge", "components": [
    {"id": "root", "component": "CupertinoBadgedBox", "badge": "dot", "content": "inbox"},
    {"id": "dot", "component": "CupertinoBadge"},
    {"id": "inbox", "component": "CupertinoButton", "label": "Inbox", "onClick": {"event": {"name": "inbox_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@Composable
fun CupertinoBadgedBox(
    @SduiChild badge: @Composable () -> Unit,
    @SduiChild content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        content = {
            Box { badge() }
            Box { content() }
        },
        modifier = modifier.clipToBounds(),
    ) { measurables, constraints ->
        val badgePlaceable =
            measurables[0].measure(
                Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight)
            )
        val halfWidth = badgePlaceable.width / 2
        val halfHeight = badgePlaceable.height / 2
        val child = measurables[1].measure(constraints.offset(-halfWidth, -halfHeight))
        val width = constraints.constrainWidth(child.width + halfWidth)
        val height = constraints.constrainHeight(child.height + halfHeight)
        layout(width, height) {
            child.placeRelative(0, halfHeight)
            badgePlaceable.placeRelative(width - badgePlaceable.width, 0)
        }
    }
}
