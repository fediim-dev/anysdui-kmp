@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.runtime.toggledKeys
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/**
 * An iOS-style segmented control where any number of segments are selected.
 *
 * [Invariant] A tap adds the segment's value to the list at [value], or removes it when present,
 * keeping the order of the rest and dropping duplicates, then runs [onClick]. Deselecting the last
 * writes an empty list. A [value] that is not a `{"@path"}` binding is shown but disabled, whatever
 * [enabled] says, and writes and sends nothing. Items of the list that are not strings are dropped
 * on a write; a single string reads as a list of one; any other value reads as no selection. A key
 * with no segment stays in the list. Each segment is exposed to screen readers as a checkbox with
 * its on or off state. At most 6 segments are drawn.
 *
 * @param options The segments, each a label and a stable value. At most 6 are drawn.
 * @param value The values of the selected segments. Bind it to a list of strings in the data model
 *   so a tap writes back.
 * @param onClick Action executed after a tap has written the new list.
 * @param enabled Whether the control accepts input; a literal `value` stays disabled whatever this
 *   says.
 * @param modifier Layout and styling modifiers to apply to the control.
 */
@SduiExample(
    name = "cupertino-multi-segments-toppings",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "pizza"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "pizza", "components": [
    {"id": "root", "component": "CupertinoMultiSegmentedControl", "options": [{"label": "Cheese", "value": "cheese"}, {"label": "Ham", "value": "ham"}, {"label": "Olives", "value": "olives"}], "value": {"@path": "/pizza/toppings"}, "onClick": {"event": {"name": "toppings_changed", "context": {"toppings": {"@path": "/pizza/toppings"}}}}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "pizza", "path": "/pizza", "value": {"toppings": ["cheese"]}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.INPUT, "two_way", "choice_input")
@Composable
fun CupertinoMultiSegmentedControl(
    @SduiSchema(
        """{"type":"array","minItems":2,"maxItems":6,"description":"The segments, each a label and a stable value. At most 6 are drawn.","items":{"type":"object","properties":{"label":{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The segment text."},"value":{"type":"string","description":"The stable value of this segment."}},"required":["label","value"],"additionalProperties":false}}"""
    )
    options: JsonArray,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicStringList","x-twoWay":true,"description":"The values of the selected segments. Bind it to a list of strings in the data model so a tap writes back."}"""
    )
    value: JsonElement?,
    @SduiUserGesture @SduiDefault("{}") onClick: () -> Unit = {},
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val input = boundValue(value, TwoWayCodec.StringList)
    val update = input.update.takeIf { enabled }
    val editable = update != null
    SegmentCapsule(
        component = "CupertinoMultiSegmentedControl",
        options = options,
        editable = editable,
        grouped = false,
        modifier = modifier,
        isSelected = { it.value in input.value },
        segmentInput = { segment, selected ->
            Modifier.toggleable(
                value = selected,
                enabled = editable,
                role = Role.Checkbox,
                onValueChange = {
                    if (update != null) {
                        update(toggledKeys(input.value, segment.value))
                        onClick()
                    }
                },
            )
        },
    )
}
