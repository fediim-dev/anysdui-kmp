package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import kotlinx.serialization.json.JsonElement

private const val SIDEBAR_WIDTH_DP = 320
private const val COMPACT_SIDEBAR_WIDTH_DP = 80

/** A sidebar item is this tall at least, the pill and its 2 dp margin above and below. */
private const val SIDEBAR_PILL_MIN_HEIGHT_DP = 40

/** What a sidebar item reads from the sidebar around it. */
private class SidebarContext(val selection: KeySelection, val compact: Boolean)

private val LocalSidebar = compositionLocalOf<SidebarContext?> { null }

/**
 * An iOS-style sidebar: a column of items down the start edge, one selected.
 *
 * [Invariant] Opaque, with a hairline on its end edge, 320 dp wide, or 80 dp when [compact], and as
 * tall as its parent; in a parent narrower than that it takes the parent's width. It never draws
 * outside its bounds. Under a bounded height the items scroll; under an unbounded height, such as a
 * scrolling parent, they are all shown. A tap on an item stores its key in `value`, then runs the
 * item's action. A literal `value` disables every item. The sidebar takes no `enabled`; input
 * belongs to the items. Its items are exposed to screen readers as one selectable group.
 *
 * @param value The key of the selected item. Bind it to a string in the data model so a tap writes
 *   back.
 * @param compact Whether the sidebar is narrow and each item shows its icon above its label.
 * @param modifier Layout and styling modifiers to apply to the sidebar.
 * @param content The sidebar items, from top to bottom; use CupertinoSidebarItem.
 */
@SduiExample(
    name = "cupertino-sidebar-sections",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "sections_sidebar"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "sections_sidebar", "components": [
    {"id": "root", "component": "CupertinoSidebar", "value": {"@path": "/nav/page"}, "content": ["home", "inbox"]},
    {"id": "home", "component": "CupertinoSidebarItem", "key": "home", "label": "Home"},
    {"id": "inbox", "component": "CupertinoSidebarItem", "key": "inbox", "label": "Inbox"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "sections_sidebar", "path": "/nav", "value": {"page": "home"}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedChildren("CupertinoSidebarItem")
@Composable
fun CupertinoSidebar(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The key of the selected item. Bind it to a string in the data model so a tap writes back."}"""
    )
    value: JsonElement?,
    @SduiDefault("false") compact: Boolean = false,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable () -> Unit,
) {
    val context = SidebarContext(boundKeySelection(value), compact)
    val width = if (compact) COMPACT_SIDEBAR_WIDTH_DP else SIDEBAR_WIDTH_DP
    BoxWithConstraints(
        modifier
            .width(width.dp)
            .fillMaxHeight()
            .clipToBounds()
            .background(CupertinoColor.BarSurface.resolved())
    ) {
        // A scroll in a parent without a height limit throws, so only a bounded sidebar scrolls.
        val scroll =
            if (constraints.hasBoundedHeight) Modifier.verticalScroll(rememberScrollState())
            else Modifier
        CompositionLocalProvider(LocalSidebar provides context) {
            Column(
                Modifier.fillMaxWidth()
                    .selectableGroup()
                    .then(scroll)
                    .windowInsetsPadding(
                        barInsets(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
                    )
                    .padding(end = 1.dp)
            ) {
                content()
            }
        }
        Box(
            Modifier.align(Alignment.CenterEnd)
                .width(1.dp)
                .fillMaxHeight()
                .background(CupertinoColor.Separator.resolved())
        )
    }
}

/**
 * One item of a CupertinoSidebar: an optional icon and a one-line label.
 *
 * [Invariant] Selected when the sidebar's `value` equals [key]; the selected item is drawn on a
 * tint-coloured rounded fill with a contrasting label. A tap stores [key] in the sidebar's `value`,
 * closes the CupertinoModalSidebar around it, if any, then runs [onClick]. At least 44 dp tall and
 * as wide as the sidebar. In a compact sidebar the icon sits above the label; otherwise before it.
 * The item is exposed to screen readers as a tab with its label and its selected state. Outside a
 * CupertinoSidebar it shows an error box. A child from another catalog in [icon] draws its own
 * colour.
 *
 * @param key The value the sidebar's `value` holds while this item is selected.
 * @param label The item text.
 * @param onClick Action executed after a tap stores the key.
 * @param enabled Whether the item accepts input; a literal sidebar `value` disables it whatever
 *   this says.
 * @param modifier Layout and styling modifiers to apply to the item.
 * @param icon Component id drawn before or above the label; omit for a label only item.
 */
@SduiExample(
    name = "cupertino-sidebar-item-inbox",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "inbox_item"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "inbox_item", "components": [
    {"id": "root", "component": "CupertinoSidebar", "value": {"@path": "/nav/page"}, "content": ["inbox"]},
    {"id": "inbox", "component": "CupertinoSidebarItem", "key": "inbox", "label": "Inbox", "icon": "unread", "onClick": {"event": {"name": "inbox_tapped"}}},
    {"id": "unread", "component": "CupertinoBadgedBox", "badge": "dot", "content": "spinner"},
    {"id": "dot", "component": "CupertinoBadge"},
    {"id": "spinner", "component": "CupertinoActivityIndicator"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "inbox_item", "path": "/nav", "value": {"page": "home"}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedParents("CupertinoSidebar")
@Composable
fun CupertinoSidebarItem(
    key: String,
    label: String,
    @SduiUserGesture @SduiDefault("{}") onClick: () -> Unit = {},
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") icon: @Composable () -> Unit = {},
) {
    val sidebar = LocalSidebar.current
    if (sidebar == null) {
        RenderComponentError("CupertinoSidebarItem must be a child of a CupertinoSidebar")
        return
    }
    val closeModal = LocalModalSidebarClose.current
    val selected = sidebar.selection.value == key
    val fill =
        if (selected) Modifier.background(CupertinoColor.Tint.resolved(), RoundedCornerShape(10.dp))
        else Modifier
    val color = if (selected) CupertinoColor.OnTint.resolved() else CupertinoColor.Label.resolved()
    Box(
        modifier
            .fillMaxWidth()
            .keySelectable(sidebar.selection, key, enabled) {
                closeModal?.invoke()
                onClick()
            }
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        if (sidebar.compact) {
            Column(
                Modifier.fillMaxWidth()
                    .heightIn(min = SIDEBAR_PILL_MIN_HEIGHT_DP.dp)
                    .then(fill)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                icon()
                SidebarLabel(label, color, 10, TextAlign.Center, Modifier)
            }
        } else {
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = SIDEBAR_PILL_MIN_HEIGHT_DP.dp)
                    .then(fill)
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icon()
                SidebarLabel(label, color, 17, TextAlign.Start, Modifier.weight(1f, fill = false))
            }
        }
    }
}

@Composable
private fun SidebarLabel(
    label: String,
    color: Color,
    sizeSp: Int,
    align: TextAlign,
    modifier: Modifier,
) {
    BasicText(
        label,
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = color, fontSize = sizeSp.sp, textAlign = align),
    )
}
