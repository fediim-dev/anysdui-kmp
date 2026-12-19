@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet as ComposeModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer as ComposeModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem as ComposeNavigationDrawerItem
import androidx.compose.material3.Text as ComposeText
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import dev.fediim.anysdui.annotations.ResType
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
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.OpenMode
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.runtime.ValueBinding
import dev.fediim.anysdui.runtime.bindValue
import dev.fediim.anysdui.runtime.openModeOf
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

/**
 * What a top app bar and a drawer item may do to the enclosing [M3ModalNavigationDrawer].
 *
 * [Invariant] Both actions follow the `open` mode of the drawer: they move a local drawer, write a
 * bound `open`, and do nothing to a literal one. [state] is null for a literal drawer, so that its
 * sheet leaves system back alone.
 */
internal class ModalDrawerControl(
    val state: DrawerState?,
    val open: () -> Unit,
    val close: () -> Unit,
)

/** The control of the drawer being composed; null outside one. */
internal val LocalModalDrawer: ProvidableCompositionLocal<ModalDrawerControl?> =
    compositionLocalOf {
        null
    }

private const val SHEET_OWNER = "drawerSheet"

/**
 * Material 3 modal navigation drawer: a sheet that slides over the content from the start edge.
 *
 * [Invariant] [open] has two modes. Absent, the drawer keeps its own state: it starts closed, opens
 * on an edge swipe or on a tap on the `navigationIcon` of a top app bar in [content], and closes on
 * the scrim, back, a swipe or a click on an [M3NavigationDrawerItem]. A `{"@path"}` binding makes
 * the data model the state: the drawer follows it, and the actions above write it. A literal
 * boolean is shown as given: the drawer refuses to be moved by the user and does not take system
 * back.
 *
 * [Invariant] A close by the user (scrim, back or swipe) on a bound drawer writes false to the
 * path, then sends [onDismissRequest]. On a literal drawer a scrim tap or a swipe only sends
 * [onDismissRequest].
 *
 * [Invariant] Needs a bounded height: in a parent that gives none, such as a vertically scrolling
 * column, it shows an error box instead of the page.
 *
 * @param open Whether the drawer is open: a boolean, or a `{"@path"}` binding that the drawer
 *   writes; omit to let the drawer keep its own state.
 * @param gesturesEnabled Whether swipes move the drawer.
 * @param onDismissRequest Action handler executed when the user asks to close the drawer.
 * @param modifier Layout and styling modifiers to apply to the drawer.
 * @param drawerContent Component id of the sheet, usually an [M3ModalDrawerSheet].
 * @param content Component id of the page behind the drawer.
 */
@SduiExample(
    name = "m3-modal-navigation-drawer",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3ModalNavigationDrawer", "drawerContent": "sheet", "content": "body"},
    {"id": "sheet", "component": "M3ModalDrawerSheet", "value": {"@path": "/nav/page"}, "content": []},
    {"id": "body", "component": "Text", "text": "No mail"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.CONTAINER, "bounded_height")
@Composable
fun M3ModalNavigationDrawer(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicBoolean","x-twoWay":true,"description":"Whether the drawer is open. Omit it for a drawer that keeps its own state; bind it with a path so the drawer follows and writes that boolean."}"""
    )
    @SduiDefault("null")
    open: JsonElement? = null,
    @SduiDefault("true") gesturesEnabled: Boolean = true,
    @SduiDefault("{}") onDismissRequest: () -> Unit = {},
    modifier: Modifier = Modifier,
    @SduiChild drawerContent: @Composable () -> Unit,
    @SduiChild content: @Composable () -> Unit,
) {
    val mode = openModeOf(open)
    val renderScope = LocalRenderScope.current
    val binding: ValueBinding<Boolean> =
        if (renderScope != null) renderScope.bindValue(open, TwoWayCodec.Bool)
        else ValueBinding(false, null)
    val wantOpen = mode != OpenMode.Local && binding.value
    val latestMode = rememberUpdatedState(mode)
    val latestBinding = rememberUpdatedState(binding)
    val latestDismiss = rememberUpdatedState(onDismissRequest)
    val ownMove = remember { booleanArrayOf(false) }
    // The scrim asks the state to confirm a close, then closes it, which asks again, also about the
    // other value: the user's close counts once, until the drawer settles.
    val closeAsked = remember { booleanArrayOf(false) }
    val state =
        rememberDrawerState(if (wantOpen) DrawerValue.Open else DrawerValue.Closed) { next ->
            if (ownMove[0]) return@rememberDrawerState true
            val closing = next == DrawerValue.Closed
            if (closeAsked[0]) return@rememberDrawerState true
            if (closing && latestMode.value != OpenMode.Literal) closeAsked[0] = true
            if (closing && latestMode.value == OpenMode.Bound) {
                latestBinding.value.update?.invoke(false)
            }
            if (closing) latestDismiss.value()
            when (latestMode.value) {
                OpenMode.Local -> true
                OpenMode.Literal -> false
                OpenMode.Bound -> {
                    if (!closing) latestBinding.value.update?.invoke(true)
                    true
                }
            }
        }
    LaunchedEffect(state.currentValue) { closeAsked[0] = false }
    val scope = rememberCoroutineScope()
    suspend fun move(open: Boolean) {
        ownMove[0] = true
        try {
            if (open) state.open() else state.close()
        } finally {
            ownMove[0] = false
        }
    }
    LaunchedEffect(mode, wantOpen) { if (mode != OpenMode.Local) move(wantOpen) }
    val control =
        ModalDrawerControl(
            state = if (mode == OpenMode.Literal) null else state,
            open = {
                when (mode) {
                    OpenMode.Local -> scope.launch { move(true) }
                    OpenMode.Bound -> binding.update?.invoke(true)
                    OpenMode.Literal -> Unit
                }
            },
            close = {
                when (mode) {
                    OpenMode.Local -> scope.launch { move(false) }
                    OpenMode.Bound -> binding.update?.invoke(false)
                    OpenMode.Literal -> Unit
                }
            },
        )
    BoundedHeight("M3ModalNavigationDrawer", modifier) {
        CompositionLocalProvider(LocalModalDrawer provides control) {
            ComposeModalNavigationDrawer(
                drawerContent = drawerContent,
                drawerState = state,
                gesturesEnabled = gesturesEnabled,
                content = content,
            )
        }
    }
}

/**
 * Material 3 drawer sheet: the panel of an [M3ModalNavigationDrawer], listing its destinations, of
 * which exactly one is selected.
 *
 * [Invariant] [value] holds the key of the selected item and must be a `{"@path"}` binding; a click
 * on an item writes that item's `key` to it, closes the drawer, then runs the item's own `onClick`.
 * With a literal [value] the items do nothing. A [value] that matches no item key selects none.
 *
 * [Invariant] List the items, and any text or divider between them, by id in `content`.
 *
 * @param value The key of the selected item, bound with `{"@path"}`.
 * @param onValueChange Callback invoked with the key of the clicked item.
 * @param containerColor Background of the sheet; omit for the Material colour.
 * @param modifier Layout and styling modifiers to apply to the sheet.
 * @param content Component ids of the sheet, in order.
 */
@SduiExample(
    name = "m3-modal-drawer-sheet",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3ModalDrawerSheet", "value": {"@path": "/nav/page"}, "content": ["inbox"]},
    {"id": "inbox", "component": "M3NavigationDrawerItem", "key": "inbox", "label": "Inbox"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@Composable
fun M3ModalDrawerSheet(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable ColumnScope.() -> Unit,
) {
    val bound = valueIsBound()
    val drawerState = LocalModalDrawer.current?.state
    val color = containerColor.takeOrElse { DrawerDefaults.modalContainerColor }
    val sheet: @Composable ColumnScope.() -> Unit = {
        val selection =
            SelectionContainer(
                owner = SHEET_OWNER,
                scope = this,
                isSelected = { it == value },
                onSelect = if (bound) onValueChange else null,
            )
        CompositionLocalProvider(LocalSelectionContainer provides selection) { content() }
    }
    // Only the overload with a drawer state handles system back.
    if (drawerState != null) {
        ComposeModalDrawerSheet(
            drawerState = drawerState,
            modifier = modifier,
            drawerContainerColor = color,
            content = sheet,
        )
    } else {
        ComposeModalDrawerSheet(modifier = modifier, drawerContainerColor = color, content = sheet)
    }
}

/**
 * Material 3 navigation drawer item: one destination of an [M3ModalDrawerSheet].
 *
 * [Invariant] Must be listed in the `content` of an [M3ModalDrawerSheet]; anywhere else it shows an
 * error box naming it.
 *
 * [Invariant] The item has no selected flag: the sheet owns the selection, and the item is selected
 * when the sheet's value matches [key]. A click updates the sheet's value, closes the enclosing
 * [M3ModalNavigationDrawer], then runs [onClick]. While the sheet's value is not a `{"@path"}`
 * binding a click does nothing.
 *
 * @param key The identity of this item in the sheet's value.
 * @param label Text of the item.
 * @param onClick Action handler executed after the sheet's value was updated.
 * @param modifier Layout and styling modifiers to apply to the item.
 * @param icon Component id of the icon before the label; omit for none.
 * @param badge Component id after the label, such as a count; omit for none.
 */
@SduiExample(
    name = "m3-navigation-drawer-item",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3ModalDrawerSheet", "value": {"@path": "/nav/page"}, "content": ["inbox"]},
    {"id": "inbox", "component": "M3NavigationDrawerItem", "key": "inbox", "label": "Inbox"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@SduiAllowedParents("M3ModalDrawerSheet")
@Composable
fun M3NavigationDrawerItem(
    key: String,
    label: String,
    @SduiUserGesture @SduiDefault("{}") onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") icon: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") badge: @Composable () -> Unit = {},
) {
    val selection = LocalSelectionContainer.current
    if (selection == null || selection.owner != SHEET_OWNER) {
        RenderMisplaced(
            "M3NavigationDrawerItem must be listed in the content of an M3ModalDrawerSheet"
        )
        return
    }
    val drawer = LocalModalDrawer.current
    ComposeNavigationDrawerItem(
        label = { ComposeText(label) },
        selected = selection.isSelected(key),
        onClick = {
            val onSelect = selection.onSelect
            if (onSelect != null) {
                onSelect(key)
                drawer?.close?.invoke()
                onClick()
            }
        },
        modifier = modifier,
        icon = if (slotGiven("icon")) icon else null,
        badge = if (slotGiven("badge")) badge else null,
    )
}
