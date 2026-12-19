@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.material3

import androidx.compose.material3.MultiChoiceSegmentedButtonRow as ComposeMultiChoiceRow
import androidx.compose.material3.MultiChoiceSegmentedButtonRowScope
import androidx.compose.material3.SegmentedButton as ComposeSegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow as ComposeSingleChoiceRow
import androidx.compose.material3.SingleChoiceSegmentedButtonRowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiAllowedChildren
import dev.fediim.anysdui.annotations.SduiAllowedParents
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.runtime.LocalComponentId
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.toggledKeys
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What a segmented button needs from the row that contains it.
 *
 * [Invariant] [scope] is the Material row scope of the row, [childIds] are the ids its `content`
 * lists in order (empty for a template), and [onSelect] is null when the row cannot store the
 * selection.
 */
internal class SegmentedRowContext(
    val scope: Any,
    val childIds: List<String>,
    val isSelected: (String) -> Boolean,
    val onSelect: ((String) -> Unit)?,
)

/** The row of the segmented button being composed; null outside a segmented row. */
internal val LocalSegmentedRow: ProvidableCompositionLocal<SegmentedRowContext?> =
    compositionLocalOf {
        null
    }

/**
 * Whether the current node's `value` is a `{"@path"}` binding, so a write can be stored.
 *
 * [Invariant] True outside a surface, where there is no node to ask.
 */
@Composable
internal fun valueIsBound(): Boolean {
    val node = currentEffectiveNode() ?: return true
    return (node["value"] as? JsonObject)?.containsKey("@path") == true
}

@Composable
internal fun rowChildIds(): List<String> {
    val content = currentEffectiveNode()?.get("content") as? JsonArray ?: return emptyList()
    return content.take(SurfaceHost.MAX_RENDERED_COMPONENTS + 1).mapNotNull {
        (it as? JsonPrimitive)?.takeIf { id -> id.isString }?.content
    }
}

/**
 * Material 3 single-choice segmented button row: exactly one of its [M3SegmentedButton] children is
 * selected.
 *
 * [Invariant] [value] holds the key of the selected button and must be a `{"@path"}` binding; a
 * click on a button writes that button's `key` to it, then runs the button's own `onClick`. With a
 * literal [value] the buttons are disabled, so nothing is written and no action is sent.
 *
 * [Invariant] List the buttons by id in `content`; their order is the segment order. A row cannot
 * hold anything but [M3SegmentedButton].
 *
 * @param value The key of the selected button, bound with `{"@path"}`.
 * @param onValueChange Callback invoked with the key of the clicked button.
 * @param space Overlap between neighbouring buttons in dp; keep the default, the Material border
 *   width, 1.
 * @param modifier Layout and styling modifiers to apply to the row.
 * @param content Component ids of the `M3SegmentedButton` children.
 */
@SduiExample(
    name = "m3-single-choice-segmented-row",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "range"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "range", "components": [
    {"id": "root", "component": "M3SingleChoiceSegmentedButtonRow", "value": {"@path": "/view/mode"}, "content": ["day", "week"]},
    {"id": "day", "component": "M3SegmentedButton", "key": "day", "label": "day_label"},
    {"id": "day_label", "component": "Text", "text": "Day"},
    {"id": "week", "component": "M3SegmentedButton", "key": "week", "label": "week_label"},
    {"id": "week_label", "component": "Text", "text": "Week"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.INPUT, "choice_input")
@SduiAllowedChildren("M3SegmentedButton")
@Composable
fun M3SingleChoiceSegmentedButtonRow(
    value: String,
    onValueChange: (String) -> Unit,
    @SduiDefault("1f") space: Float = 1f,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable SingleChoiceSegmentedButtonRowScope.() -> Unit,
) {
    val bound = valueIsBound()
    val childIds = rowChildIds()
    ComposeSingleChoiceRow(modifier = modifier, space = space.dp) {
        val row =
            SegmentedRowContext(
                scope = this,
                childIds = childIds,
                isSelected = { it == value },
                onSelect = if (bound) onValueChange else null,
            )
        CompositionLocalProvider(LocalSegmentedRow provides row) { content() }
    }
}

/**
 * Material 3 multi-choice segmented button row: any number of its [M3SegmentedButton] children are
 * selected.
 *
 * [Invariant] [value] holds the keys of the selected buttons and must be a `{"@path"}` binding; a
 * click on a button adds its `key` to the list, or removes it when present, keeping the order, then
 * runs the button's own `onClick`. With a literal [value] the buttons are disabled, so nothing is
 * written and no action is sent.
 *
 * [Invariant] List the buttons by id in `content`; their order is the segment order. A row cannot
 * hold anything but [M3SegmentedButton].
 *
 * @param value The keys of the selected buttons, a list of strings bound with `{"@path"}`.
 * @param onValueChange Callback invoked with the new list of selected keys.
 * @param space Overlap between neighbouring buttons in dp; keep the default, the Material border
 *   width, 1.
 * @param modifier Layout and styling modifiers to apply to the row.
 * @param content Component ids of the `M3SegmentedButton` children.
 */
@SduiExample(
    name = "m3-multi-choice-segmented-row",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "toppings"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "toppings", "components": [
    {"id": "root", "component": "M3MultiChoiceSegmentedButtonRow", "value": {"@path": "/pizza/toppings"}, "content": ["cheese"]},
    {"id": "cheese", "component": "M3SegmentedButton", "key": "cheese", "label": "cheese_label"},
    {"id": "cheese_label", "component": "Text", "text": "Cheese"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.INPUT, "choice_input")
@SduiAllowedChildren("M3SegmentedButton")
@Composable
fun M3MultiChoiceSegmentedButtonRow(
    value: List<String>,
    onValueChange: (List<String>) -> Unit,
    @SduiDefault("1f") space: Float = 1f,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable MultiChoiceSegmentedButtonRowScope.() -> Unit,
) {
    val bound = valueIsBound()
    val childIds = rowChildIds()
    ComposeMultiChoiceRow(modifier = modifier, space = space.dp) {
        val row =
            SegmentedRowContext(
                scope = this,
                childIds = childIds,
                isSelected = { it in value },
                onSelect = if (bound) ({ key -> onValueChange(toggledKeys(value, key)) }) else null,
            )
        CompositionLocalProvider(LocalSegmentedRow provides row) { content() }
    }
}

/**
 * Material 3 segmented button: one segment of an [M3SingleChoiceSegmentedButtonRow] or an
 * [M3MultiChoiceSegmentedButtonRow].
 *
 * [Invariant] Must be listed in the `content` of one of those two rows; anywhere else it shows an
 * error box naming them.
 *
 * [Invariant] The button has no `value`: the row owns the selection, and a button is selected when
 * the row's value matches [key]. A click updates the row's value, then runs [onClick].
 *
 * [Invariant] The button is disabled while the row's value is not a `{"@path"}` binding.
 *
 * @param key The identity of this segment in the row's value.
 * @param enabled Whether the button accepts user clicks.
 * @param onClick Action handler executed after the row's value was updated.
 * @param modifier Layout and styling modifiers to apply to the button.
 * @param label Component id of the button text.
 * @param icon Component id of the button icon; omit for the Material check mark icon of a selected
 *   button.
 */
@SduiExample(
    name = "m3-segmented-button",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "sort"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "sort", "components": [
    {"id": "root", "component": "M3SingleChoiceSegmentedButtonRow", "value": {"@path": "/sort/by"}, "content": ["by_name"]},
    {"id": "by_name", "component": "M3SegmentedButton", "key": "name", "onClick": {"event": {"name": "sort_changed"}}, "label": "name_label"},
    {"id": "name_label", "component": "Text", "text": "Name"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.INPUT)
@SduiAllowedParents("M3SingleChoiceSegmentedButtonRow", "M3MultiChoiceSegmentedButtonRow")
@Composable
fun M3SegmentedButton(
    key: String,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiUserGesture @SduiDefault("{}") onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    @SduiChild label: @Composable () -> Unit,
    @SduiChild @SduiDefault("{}") icon: @Composable () -> Unit = {},
) {
    val row = LocalSegmentedRow.current
    val id = LocalComponentId.current
    val listed = row != null && (row.childIds.isEmpty() || id in row.childIds)
    if (row == null || !listed) {
        val scope = LocalRenderScope.current
        val node = currentEffectiveNode()
        if (scope != null && node != null) {
            scope.RenderErrorComponent(
                node,
                IllegalStateException(
                    "M3SegmentedButton must be listed in the content of an " +
                        "M3SingleChoiceSegmentedButtonRow or M3MultiChoiceSegmentedButtonRow"
                ),
            )
        }
        return
    }
    val selected = row.isSelected(key)
    val count = row.childIds.size.coerceAtLeast(1)
    val index = row.childIds.indexOf(id).coerceAtLeast(0)
    val shape = SegmentedButtonDefaults.itemShape(index, count)
    val active = enabled && row.onSelect != null
    val click = {
        row.onSelect?.invoke(key)
        onClick()
    }
    val iconSlot: @Composable () -> Unit =
        if (slotGiven("icon")) icon else ({ SegmentedButtonDefaults.Icon(selected) })
    when (val scope = row.scope) {
        is SingleChoiceSegmentedButtonRowScope ->
            with(scope) {
                ComposeSegmentedButton(
                    selected = selected,
                    onClick = click,
                    shape = shape,
                    modifier = modifier,
                    enabled = active,
                    icon = iconSlot,
                    label = label,
                )
            }
        is MultiChoiceSegmentedButtonRowScope ->
            with(scope) {
                ComposeSegmentedButton(
                    checked = selected,
                    onCheckedChange = { click() },
                    shape = shape,
                    modifier = modifier,
                    enabled = active,
                    icon = iconSlot,
                    label = label,
                )
            }
        else -> Unit
    }
}
