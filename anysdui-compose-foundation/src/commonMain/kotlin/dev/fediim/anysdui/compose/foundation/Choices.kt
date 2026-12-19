package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column as ComposeColumn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row as ComposeRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiCheckable
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Most options a ChoicePicker draws; the rest are dropped with one diagnostic (C6: `options` is
 * agent-sized).
 */
internal const val MAX_CHOICE_OPTIONS = 200

/**
 * The selection after the user picks [option]: replaced for a single choice, toggled for a multiple
 * one. Deselecting removes every occurrence, so a bound array with duplicates cannot stay selected.
 */
internal fun toggleChoice(
    selected: List<String>,
    option: String,
    variant: ChoiceVariant,
): List<String> =
    when {
        variant == ChoiceVariant.MutuallyExclusive -> listOf(option)
        option in selected -> selected.filter { it != option }
        else -> selected + option
    }

/**
 * The (label, value) options whose label contains [query], ignoring case; a blank query keeps all.
 */
internal fun filterChoices(
    options: List<Pair<String, String>>,
    query: String,
): List<Pair<String, String>> =
    if (query.isBlank()) options
    else options.filter { it.first.contains(query.trim(), ignoreCase = true) }

/**
 * A group of options to choose from. Bind `value` to a string array to store the selection, also
 * for a single choice; a value that is not a path is shown read-only. In a list template a relative
 * path stores each row's own value; an absolute path (including `/global/...`) is shared by all
 * rows.
 *
 * @param options The options, each with a label and the value stored when it is selected; at most
 *   200 are drawn.
 * @param value The selected values; bind it to a string array in the data model.
 * @param label Text shown above the options.
 * @param variant Whether one option or several can be selected.
 * @param displayStyle Whether the options are a list of boxes or a row of chips.
 * @param filterable Whether a field to filter the options by label is shown.
 */
@SduiPreferred
@SduiComponent
@SduiCheckable
@SduiRole(SduiSemanticRole.INPUT, "two_way")
@Composable
fun ChoicePicker(
    @SduiSchema(
        """{"type":"array","description":"The list of available options to choose from.","items":{"type":"object","properties":{"label":{"description":"The text to display for this option.","${'$'}ref":"common_types.json#/${'$'}defs/DynamicString"},"value":{"type":"string","description":"The stable value associated with this option."}},"required":["label","value"],"additionalProperties":false}}"""
    )
    options: JsonArray,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicStringList","description":"The list of currently selected values. This should be bound to a string array in the data model."}"""
    )
    value: JsonElement?,
    @SduiDefault("null") label: String? = null,
    @SduiDefault("ChoiceVariant.MutuallyExclusive")
    variant: ChoiceVariant = ChoiceVariant.MutuallyExclusive,
    @SduiDefault("ChoiceDisplayStyle.Checkbox")
    displayStyle: ChoiceDisplayStyle = ChoiceDisplayStyle.Checkbox,
    @SduiSchema(
        """{"type":"boolean","description":"If true, displays a search input to filter the options.","default":false}"""
    )
    @SduiDefault("false")
    filterable: Boolean = false,
) {
    val scope = LocalRenderScope.current
    val input = rememberInputValue(value, ::selectedChoices) { JsonArray(it.map(::JsonPrimitive)) }
    var query by remember { mutableStateOf("") }
    // Once per option count, when the pass is applied.
    SideEffect(options.size) {
        if (options.size > MAX_CHOICE_OPTIONS)
            SduiDiagnostics.report(
                "AnySDUI: ChoicePicker draws the first $MAX_CHOICE_OPTIONS of ${options.size} options."
            )
    }
    // Not remembered on `options`: a bound label must follow the data model.
    // An option without a string value cannot be stored, so it is not offered.
    val all =
        options.take(MAX_CHOICE_OPTIONS).mapNotNull { option ->
            val stored =
                ((option as? JsonObject)?.get("value") as? JsonPrimitive)
                    ?.takeIf { it.isString }
                    ?.content ?: return@mapNotNull null
            val shownLabel =
                option["label"].let { textOf(if (scope != null) scope.resolveValue(it) else it) }
            shownLabel.ifEmpty { stored } to stored
        }
    val editable = input.update != null
    val pick = { stored: String ->
        input.update?.invoke(toggleChoice(input.value, stored, variant))
    }
    val multiple = variant == ChoiceVariant.MultipleSelection
    val selectedValues = remember(input.value) { input.value.toSet() }

    // Exclusive options are announced as one group.
    val groupModifier = if (multiple) Modifier else Modifier.selectableGroup()
    ComposeColumn(nodeModifier().then(groupModifier)) {
        if (!label.isNullOrBlank()) M3Text(label, style = MaterialTheme.typography.labelLarge)
        if (filterable) {
            OutlinedTextField(
                query,
                { query = it },
                placeholder = { M3Text("Filter") },
                singleLine = true,
            )
        }
        val shown = filterChoices(all, query)
        if (displayStyle == ChoiceDisplayStyle.Chips) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((shownLabel, stored) in shown) {
                    FilterChip(
                        selected = stored in selectedValues,
                        onClick = { pick(stored) },
                        label = { M3Text(shownLabel) },
                        enabled = editable,
                    )
                }
            }
        } else {
            for ((shownLabel, stored) in shown) {
                val selected = stored in selectedValues
                // A check box reports a toggle state, a radio button a selection.
                val interaction =
                    if (multiple) {
                        Modifier.toggleable(
                            value = selected,
                            enabled = editable,
                            role = Role.Checkbox,
                            onValueChange = { pick(stored) },
                        )
                    } else {
                        Modifier.selectable(
                            selected = selected,
                            enabled = editable,
                            role = Role.RadioButton,
                            onClick = { pick(stored) },
                        )
                    }
                ComposeRow(interaction, verticalAlignment = Alignment.CenterVertically) {
                    if (multiple)
                        Checkbox(checked = selected, onCheckedChange = null, enabled = editable)
                    else RadioButton(selected = selected, onClick = null, enabled = editable)
                    M3Text(shownLabel)
                }
            }
        }
        CheckMessage()
    }
}
