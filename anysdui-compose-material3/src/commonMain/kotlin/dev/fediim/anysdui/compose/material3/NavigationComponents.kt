package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.NavigationBar as ComposeNavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem as ComposeNavigationBarItem
import androidx.compose.material3.NavigationRail as ComposeNavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem as ComposeNavigationRailItem
import androidx.compose.material3.Text as ComposeText
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiAllowedChildren
import dev.fediim.anysdui.annotations.SduiAllowedParents
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.runtime.ChildRenderState
import dev.fediim.anysdui.runtime.LocalRenderScope
import kotlinx.serialization.json.JsonPrimitive

/**
 * What an item needs from the selection container that lists it (tab row, navigation bar, rail or
 * drawer sheet).
 *
 * [Invariant] [owner] names the container kind, so an item can refuse a container of another kind.
 * [scope] is the Material scope of the container when its items need one, else null. [onSelect] is
 * null when the container cannot store the selection.
 */
internal class SelectionContainer(
    val owner: String,
    val scope: Any?,
    val isSelected: (String) -> Boolean,
    val onSelect: ((String) -> Unit)?,
)

/** The selection container of the item being composed; null outside one. */
internal val LocalSelectionContainer: ProvidableCompositionLocal<SelectionContainer?> =
    compositionLocalOf {
        null
    }

/**
 * The index of the first key equal to [value], else -1.
 *
 * [Invariant] A null key never matches, and the first of several equal keys wins.
 */
internal fun keyIndex(keys: List<String?>, value: String): Int = keys.indexOf(value)

/**
 * The literal string `key` of each child id in the `content` of the current node.
 *
 * [Invariant] An entry is null for a missing child, a missing `key` or a `key` that is not a
 * literal string; the list follows [rowChildIds].
 */
@Composable
internal fun childKeys(): List<String?> {
    val scope = LocalRenderScope.current ?: return emptyList()
    return rowChildIds().map { id ->
        (scope.state.components[id]?.get("key") as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}

/**
 * The position of the child whose literal `key` equals [value] among the listed ids, else -1.
 *
 * [Invariant] Also -1 unless every id from the first to that one is [ChildRenderState.READY], since
 * a child that composes nothing shifts the positions a tab row measures.
 */
@Composable
internal fun selectedChildIndex(value: String): Int {
    val scope = LocalRenderScope.current ?: return -1
    val index = keyIndex(childKeys(), value)
    if (index < 0) return -1
    val ids = rowChildIds()
    return if ((0..index).all { scope.childState(ids[it]) == ChildRenderState.READY }) index else -1
}

/**
 * Draws an error box with [message] in place of the current component.
 *
 * [Invariant] Draws nothing outside a surface, where there is no node to report.
 */
@Composable
internal fun RenderMisplaced(message: String) {
    val scope = LocalRenderScope.current
    val node = currentEffectiveNode()
    if (scope != null && node != null) {
        scope.RenderErrorComponent(node, IllegalStateException(message))
    }
}

private const val BAR_OWNER = "navigationBar"
private const val RAIL_OWNER = "navigationRail"

/**
 * Material 3 navigation bar: a bottom bar of destinations, of which exactly one is selected.
 *
 * [Invariant] [value] holds the key of the selected item and must be a `{"@path"}` binding; a click
 * on an item writes that item's `key` to it, then runs the item's own `onClick`. With a literal
 * [value] the items are disabled, so nothing is written and no action is sent. A [value] that
 * matches no item key selects none.
 *
 * [Invariant] List the items by id in `content`. A bar cannot hold anything but
 * [M3NavigationBarItem].
 *
 * @param value The key of the selected item, bound with `{"@path"}`.
 * @param onValueChange Callback invoked with the key of the clicked item.
 * @param containerColor Background of the bar; omit for the Material colour.
 * @param contentColor Colour of the content; omit to derive it from the background.
 * @param modifier Layout and styling modifiers to apply to the bar.
 * @param content Component ids of the `M3NavigationBarItem` children.
 */
@SduiExample(
    name = "m3-navigation-bar",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "tabs"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "tabs", "components": [
    {"id": "root", "component": "M3NavigationBar", "value": {"@path": "/nav/page"}, "content": ["home"]},
    {"id": "home", "component": "M3NavigationBarItem", "key": "home", "icon": "i"},
    {"id": "i", "component": "Icon", "name": "home"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedChildren("M3NavigationBarItem")
@Composable
fun M3NavigationBar(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    val bound = valueIsBound()
    val container = containerColor.takeOrElse { NavigationBarDefaults.containerColor }
    ComposeNavigationBar(
        modifier = modifier,
        containerColor = container,
        contentColor = contentColor.takeOrElse { contentColorFor(container) },
    ) {
        val selection =
            SelectionContainer(
                owner = BAR_OWNER,
                scope = this,
                isSelected = { it == value },
                onSelect = if (bound) onValueChange else null,
            )
        CompositionLocalProvider(LocalSelectionContainer provides selection) { content() }
    }
}

/**
 * Material 3 navigation bar item: one destination of an [M3NavigationBar].
 *
 * [Invariant] Must be listed in the `content` of an [M3NavigationBar]; anywhere else it shows an
 * error box naming it.
 *
 * [Invariant] The item has no selected flag: the bar owns the selection, and the item is selected
 * when the bar's value matches [key]. A click updates the bar's value, then runs [onClick]. The
 * item is disabled while the bar's value is not a `{"@path"}` binding.
 *
 * @param key The identity of this item in the bar's value.
 * @param label Text under the icon; omit for an icon only item.
 * @param alwaysShowLabel Whether the label shows while the item is not selected.
 * @param enabled Whether the item accepts user clicks.
 * @param onClick Action handler executed after the bar's value was updated.
 * @param modifier Layout and styling modifiers to apply to the item.
 * @param icon Component id of the icon.
 */
@SduiExample(
    name = "m3-navigation-bar-item",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "tabs"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "tabs", "components": [
    {"id": "root", "component": "M3NavigationBar", "value": {"@path": "/nav/page"}, "content": ["inbox"]},
    {"id": "inbox", "component": "M3NavigationBarItem", "key": "inbox", "label": "Inbox", "icon": "i"},
    {"id": "i", "component": "Text", "text": "@"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedParents("M3NavigationBar")
@Composable
fun M3NavigationBarItem(
    key: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"Text under the icon; omit for an icon only item."}"""
    )
    @SduiDefault("null")
    label: String? = null,
    @SduiDefault("true") alwaysShowLabel: Boolean = true,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiUserGesture @SduiDefault("{}") onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    @SduiChild icon: @Composable () -> Unit,
) {
    val selection = LocalSelectionContainer.current
    val rowScope = selection?.scope as? RowScope
    if (selection == null || selection.owner != BAR_OWNER || rowScope == null) {
        RenderMisplaced("M3NavigationBarItem must be listed in the content of an M3NavigationBar")
        return
    }
    with(rowScope) {
        ComposeNavigationBarItem(
            selected = selection.isSelected(key),
            onClick = {
                selection.onSelect?.invoke(key)
                onClick()
            },
            icon = icon,
            modifier = modifier,
            enabled = enabled && selection.onSelect != null,
            label = label?.let { { ComposeText(it) } },
            alwaysShowLabel = alwaysShowLabel,
        )
    }
}

/**
 * Material 3 navigation rail: a side bar of destinations, of which exactly one is selected.
 *
 * [Invariant] [value] holds the key of the selected item and must be a `{"@path"}` binding; a click
 * on an item writes that item's `key` to it, then runs the item's own `onClick`. With a literal
 * [value] the items are disabled, so nothing is written and no action is sent. A [value] that
 * matches no item key selects none.
 *
 * [Invariant] List the items by id in `content`. A rail cannot hold anything but
 * [M3NavigationRailItem].
 *
 * @param value The key of the selected item, bound with `{"@path"}`.
 * @param onValueChange Callback invoked with the key of the clicked item.
 * @param containerColor Background of the rail; omit for the Material colour.
 * @param contentColor Colour of the content; omit to derive it from the background.
 * @param modifier Layout and styling modifiers to apply to the rail.
 * @param header Component id drawn above the items, such as an action or a logo; omit for none.
 * @param content Component ids of the `M3NavigationRailItem` children.
 */
@SduiExample(
    name = "m3-navigation-rail",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "side"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "side", "components": [
    {"id": "root", "component": "M3NavigationRail", "value": {"@path": "/nav/page"}, "content": ["home"]},
    {"id": "home", "component": "M3NavigationRailItem", "key": "home", "icon": "i"},
    {"id": "i", "component": "Icon", "name": "home"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@Composable
fun M3NavigationRail(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") header: @Composable () -> Unit = {},
    @SduiChildren content: @Composable ColumnScope.() -> Unit,
) {
    val bound = valueIsBound()
    val container = containerColor.takeOrElse { NavigationRailDefaults.ContainerColor }
    val headerSlot: (@Composable ColumnScope.() -> Unit)? =
        if (slotGiven("header")) ({ header() }) else null
    ComposeNavigationRail(
        modifier = modifier,
        containerColor = container,
        contentColor = contentColor.takeOrElse { contentColorFor(container) },
        header = headerSlot,
    ) {
        val selection =
            SelectionContainer(
                owner = RAIL_OWNER,
                scope = this,
                isSelected = { it == value },
                onSelect = if (bound) onValueChange else null,
            )
        CompositionLocalProvider(LocalSelectionContainer provides selection) { content() }
    }
}

/**
 * Material 3 navigation rail item: one destination of an [M3NavigationRail].
 *
 * [Invariant] Must be listed in the `content` of an [M3NavigationRail]; anywhere else it shows an
 * error box naming it.
 *
 * [Invariant] The item has no selected flag: the rail owns the selection, and the item is selected
 * when the rail's value matches [key]. A click updates the rail's value, then runs [onClick]. The
 * item is disabled while the rail's value is not a `{"@path"}` binding.
 *
 * @param key The identity of this item in the rail's value.
 * @param label Text under the icon; omit for an icon only item.
 * @param alwaysShowLabel Whether the label shows while the item is not selected.
 * @param enabled Whether the item accepts user clicks.
 * @param onClick Action handler executed after the rail's value was updated.
 * @param modifier Layout and styling modifiers to apply to the item.
 * @param icon Component id of the icon.
 */
@SduiExample(
    name = "m3-navigation-rail-item",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "side"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "side", "components": [
    {"id": "root", "component": "M3NavigationRail", "value": {"@path": "/nav/page"}, "content": ["inbox"]},
    {"id": "inbox", "component": "M3NavigationRailItem", "key": "inbox", "label": "Inbox", "icon": "i"},
    {"id": "i", "component": "Text", "text": "@"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedParents("M3NavigationRail")
@Composable
fun M3NavigationRailItem(
    key: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"Text under the icon; omit for an icon only item."}"""
    )
    @SduiDefault("null")
    label: String? = null,
    @SduiDefault("true") alwaysShowLabel: Boolean = true,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiUserGesture @SduiDefault("{}") onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    @SduiChild icon: @Composable () -> Unit,
) {
    val selection = LocalSelectionContainer.current
    if (selection == null || selection.owner != RAIL_OWNER) {
        RenderMisplaced("M3NavigationRailItem must be listed in the content of an M3NavigationRail")
        return
    }
    ComposeNavigationRailItem(
        selected = selection.isSelected(key),
        onClick = {
            selection.onSelect?.invoke(key)
            onClick()
        },
        icon = icon,
        modifier = modifier,
        enabled = enabled && selection.onSelect != null,
        label = label?.let { { ComposeText(it) } },
        alwaysShowLabel = alwaysShowLabel,
    )
}
