package dev.fediim.anysdui.compose.material3

import androidx.compose.material3.PrimaryTabRow as ComposePrimaryTabRow
import androidx.compose.material3.SecondaryTabRow as ComposeSecondaryTabRow
import androidx.compose.material3.Tab as ComposeTab
import androidx.compose.material3.TabIndicatorScope
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.PrimaryIndicator
import androidx.compose.material3.TabRowDefaults.SecondaryIndicator
import androidx.compose.material3.Text as ComposeText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.unit.Dp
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

private const val TAB_ROW_OWNER = "tabRow"

/**
 * Material 3 primary tab row: a row of [M3Tab] children, of which exactly one is selected, with an
 * indicator under the selected tab.
 *
 * [Invariant] [value] holds the key of the selected tab and must be a `{"@path"}` binding; a click
 * on a tab writes that tab's `key` to it, then runs the tab's own `onClick`. With a literal [value]
 * the tabs are disabled, so nothing is written and no action is sent. A [value] that matches no tab
 * key selects none and shows no indicator. The indicator follows only a literal `key` of a listed
 * id that has rendered, with every id before it rendered too; otherwise it is not shown.
 *
 * [Invariant] List the tabs by id in `content`; their order is the tab order. A row cannot hold
 * anything but [M3Tab].
 *
 * @param value The key of the selected tab, bound with `{"@path"}`.
 * @param onValueChange Callback invoked with the key of the clicked tab.
 * @param containerColor Background of the row; omit for the Material colour.
 * @param contentColor Colour of the tabs; omit for the Material colour.
 * @param modifier Layout and styling modifiers to apply to the row.
 * @param content Component ids of the `M3Tab` children.
 */
@SduiExample(
    name = "m3-primary-tab-row",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3PrimaryTabRow", "value": {"@path": "/view/tab"}, "content": ["inbox"]},
    {"id": "inbox", "component": "M3Tab", "key": "inbox", "text": "Inbox"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedChildren("M3Tab")
@Composable
fun M3PrimaryTabRow(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable () -> Unit,
) {
    val bound = valueIsBound()
    val index = selectedChildIndex(value)
    val indicator: @Composable TabIndicatorScope.() -> Unit =
        if (index < 0) ({})
        else
            ({
                PrimaryIndicator(
                    Modifier.tabIndicatorOffset(index, matchContentSize = true),
                    width = Dp.Unspecified,
                )
            })
    ComposePrimaryTabRow(
        selectedTabIndex = index.coerceAtLeast(0),
        modifier = modifier,
        containerColor = containerColor.takeOrElse { TabRowDefaults.primaryContainerColor },
        contentColor = contentColor.takeOrElse { TabRowDefaults.primaryContentColor },
        indicator = indicator,
    ) {
        val selection =
            SelectionContainer(
                owner = TAB_ROW_OWNER,
                scope = null,
                isSelected = { it == value },
                onSelect = if (bound) onValueChange else null,
            )
        CompositionLocalProvider(LocalSelectionContainer provides selection) { content() }
    }
}

/**
 * Material 3 secondary tab row: a row of [M3Tab] children, of which exactly one is selected, with a
 * full width indicator under the selected tab.
 *
 * [Invariant] [value] holds the key of the selected tab and must be a `{"@path"}` binding; a click
 * on a tab writes that tab's `key` to it, then runs the tab's own `onClick`. With a literal [value]
 * the tabs are disabled, so nothing is written and no action is sent. A [value] that matches no tab
 * key selects none and shows no indicator. The indicator follows only a literal `key` of a listed
 * id that has rendered, with every id before it rendered too; otherwise it is not shown.
 *
 * [Invariant] List the tabs by id in `content`; their order is the tab order. A row cannot hold
 * anything but [M3Tab].
 *
 * @param value The key of the selected tab, bound with `{"@path"}`.
 * @param onValueChange Callback invoked with the key of the clicked tab.
 * @param containerColor Background of the row; omit for the Material colour.
 * @param contentColor Colour of the tabs; omit for the Material colour.
 * @param modifier Layout and styling modifiers to apply to the row.
 * @param content Component ids of the `M3Tab` children.
 */
@SduiExample(
    name = "m3-secondary-tab-row",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3SecondaryTabRow", "value": {"@path": "/view/tab"}, "content": ["sent"]},
    {"id": "sent", "component": "M3Tab", "key": "sent", "text": "Sent"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedChildren("M3Tab")
@Composable
fun M3SecondaryTabRow(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable () -> Unit,
) {
    val bound = valueIsBound()
    val index = selectedChildIndex(value)
    val indicator: @Composable TabIndicatorScope.() -> Unit =
        if (index < 0) ({})
        else ({ SecondaryIndicator(Modifier.tabIndicatorOffset(index, matchContentSize = false)) })
    ComposeSecondaryTabRow(
        selectedTabIndex = index.coerceAtLeast(0),
        modifier = modifier,
        containerColor = containerColor.takeOrElse { TabRowDefaults.secondaryContainerColor },
        contentColor = contentColor.takeOrElse { TabRowDefaults.secondaryContentColor },
        indicator = indicator,
    ) {
        val selection =
            SelectionContainer(
                owner = TAB_ROW_OWNER,
                scope = null,
                isSelected = { it == value },
                onSelect = if (bound) onValueChange else null,
            )
        CompositionLocalProvider(LocalSelectionContainer provides selection) { content() }
    }
}

/**
 * Material 3 tab: one tab of an [M3PrimaryTabRow] or an [M3SecondaryTabRow].
 *
 * [Invariant] Must be listed in the `content` of one of those two rows; anywhere else it shows an
 * error box naming them.
 *
 * [Invariant] The tab has no selected flag: the row owns the selection, and the tab is selected
 * when the row's value matches [key]. A click updates the row's value, then runs [onClick]. The tab
 * is disabled while the row's value is not a `{"@path"}` binding.
 *
 * @param key The identity of this tab in the row's value.
 * @param text Label of the tab; omit for an icon only tab.
 * @param enabled Whether the tab accepts user clicks.
 * @param onClick Action handler executed after the row's value was updated.
 * @param modifier Layout and styling modifiers to apply to the tab.
 * @param icon Component id of the icon above the label; omit for none.
 */
@SduiExample(
    name = "m3-tab",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3PrimaryTabRow", "value": {"@path": "/view/tab"}, "content": ["inbox"]},
    {"id": "inbox", "component": "M3Tab", "key": "inbox", "text": "Inbox"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedParents("M3PrimaryTabRow", "M3SecondaryTabRow")
@Composable
fun M3Tab(
    key: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"Label of the tab; omit for an icon only tab."}"""
    )
    @SduiDefault("null")
    text: String? = null,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiUserGesture @SduiDefault("{}") onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") icon: @Composable () -> Unit = {},
) {
    val selection = LocalSelectionContainer.current
    if (selection == null || selection.owner != TAB_ROW_OWNER) {
        RenderMisplaced(
            "M3Tab must be listed in the content of an M3PrimaryTabRow or M3SecondaryTabRow"
        )
        return
    }
    ComposeTab(
        selected = selection.isSelected(key),
        onClick = {
            selection.onSelect?.invoke(key)
            onClick()
        },
        modifier = modifier,
        enabled = enabled && selection.onSelect != null,
        text = text?.let { { ComposeText(it) } },
        icon = if (slotGiven("icon")) icon else null,
    )
}
