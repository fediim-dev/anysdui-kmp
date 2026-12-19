package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.Column as ComposeColumn
import androidx.compose.foundation.layout.Row as ComposeRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button as M3Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider as M3Slider
import androidx.compose.material3.Text as M3Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiCheckable
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.math.round
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * The first failing check's message under an input, if any: an error, or a warning in the warning
 * colour.
 */
@Composable
internal fun CheckMessage() {
    val (scope, node) = currentNode() ?: return
    scope.RenderErrorMessage(node)
}

/** Whether the component being rendered is in the error state. */
@Composable
internal fun hasError(): Boolean =
    currentNode()?.let { (scope, node) -> scope.isNodeError(node) } == true

/**
 * A button that runs its action when tapped. While one of its checks fails as an error it is
 * disabled and shows the check's message; that excludes a check still waiting for an agent's
 * answer.
 *
 * @param child Id of the component drawn inside the button, usually a Text.
 * @param action What tapping the button does: an event sent to the agent, or a function call.
 * @param variant Visual weight of the button.
 */
@SduiPreferred
@SduiComponent
@SduiCheckable
@SduiRole(SduiSemanticRole.ACTION, "primary_action")
@Composable
fun Button(
    @SduiChild child: @Composable () -> Unit,
    @SduiUserGesture action: () -> Unit,
    @SduiDefault("ButtonVariant.Default") variant: ButtonVariant = ButtonVariant.Default,
) {
    val enabled =
        currentNode()?.let { (scope, node) -> scope.evaluateChecks(node).isNotEmpty() } != true
    val content: @Composable RowScope.() -> Unit = { WithoutLayoutScope(child) }
    // The root is a wrapper for the check message, so the button itself takes the width a
    // stretching parent gives. The message wraps inside the button's width.
    val fill = if (stretchAxis() == StretchAxis.Width) Modifier.fillMaxWidth() else Modifier
    Layout(
        content = {
            when (variant) {
                ButtonVariant.Primary ->
                    M3Button(
                        onClick = action,
                        modifier = fill,
                        enabled = enabled,
                        content = content,
                    )
                ButtonVariant.Default ->
                    FilledTonalButton(
                        onClick = action,
                        modifier = fill,
                        enabled = enabled,
                        content = content,
                    )
                ButtonVariant.Borderless ->
                    TextButton(
                        onClick = action,
                        modifier = fill,
                        enabled = enabled,
                        content = content,
                    )
            }
            CheckMessage()
        },
        modifier = nodeModifier(),
        measurePolicy = ButtonWithMessagePolicy,
    )
}

// The button sets the width; the check message, when present, wraps inside it below the button.
private object ButtonWithMessagePolicy : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        // A height-stretching parent gives the root its height; the button keeps its own.
        val button = measurables.first().measure(constraints.copy(minHeight = 0))
        val message =
            measurables
                .getOrNull(1)
                ?.measure(
                    Constraints(
                        maxWidth = button.width,
                        maxHeight =
                            if (constraints.hasBoundedHeight)
                                (constraints.maxHeight - button.height).coerceAtLeast(0)
                            else Constraints.Infinity,
                    )
                )
        val height =
            (button.height + (message?.height ?: 0)).coerceIn(
                constraints.minHeight,
                constraints.maxHeight,
            )
        return layout(button.width, height) {
            button.placeRelative(0, 0)
            message?.placeRelative(0, button.height)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int = measurables.first().minIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int = measurables.first().maxIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int = heightAt(measurables, width) { minIntrinsicHeight(it) }

    // ponytail: the message is sized at min(button.maxIntrinsicWidth, width), which can
    // overestimate the height of a width-stretched button (extra blank space, never clipping).
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int = heightAt(measurables, width) { maxIntrinsicHeight(it) }

    private inline fun heightAt(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
        height: IntrinsicMeasurable.(Int) -> Int,
    ): Int {
        val button = measurables.first()
        val buttonWidth = minOf(button.maxIntrinsicWidth(Constraints.Infinity), width)
        return button.height(width) + (measurables.getOrNull(1)?.height(buttonWidth) ?: 0)
    }
}

/**
 * A text field. Bind `value` to a path to store what the user types; a value that is not a path, or
 * no value, is shown read-only. In a list template a relative path stores each row's own value; an
 * absolute path (including `/global/...`) is shared by all rows.
 *
 * @param label Label of the field.
 * @param value The text; bind it to a data-model path to store edits.
 * @param placeholder Hint shown while the field is empty.
 * @param variant Kind of text the field takes.
 */
@SduiExample(
    name = "basic-form",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "signup"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "signup", "components": [
    {"id": "root", "component": "Column", "children": ["name", "terms", "plan", "seats", "start", "submit"]},
    {"id": "name", "component": "TextField", "label": "Full name", "value": {"@path": "/form/name"}, "placeholder": "Ada Lovelace"},
    {"id": "terms", "component": "CheckBox", "label": "I accept the terms", "value": {"@path": "/form/accepted"}},
    {"id": "plan", "component": "ChoicePicker", "label": "Plan", "options": [{"label": "Free", "value": "free"}, {"label": "Team", "value": "team"}], "value": {"@path": "/form/plan"}},
    {"id": "seats", "component": "Slider", "label": "Seats", "value": {"@path": "/form/seats"}, "min": 1, "max": 20, "steps": 19},
    {"id": "start", "component": "DateTimeInput", "label": "Start date", "value": {"@path": "/form/start"}, "enableDate": true},
    {"id": "submit", "component": "Button", "child": "submit_label", "variant": "primary", "action": {"event": {"name": "submit_signup", "context": {"name": {"@path": "/form/name"}, "plan": {"@path": "/form/plan"}, "seats": {"@path": "/form/seats"}}}}},
    {"id": "submit_label", "component": "Text", "text": "Create account"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "signup", "path": "/form", "value": {"name": "", "accepted": false, "plan": ["free"], "seats": 3, "start": ""}}}
]""",
)
@SduiPreferred
@SduiComponent
@SduiCheckable
@SduiRole(SduiSemanticRole.INPUT, "two_way")
@Composable
fun TextField(
    label: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The value of the text field."}"""
    )
    value: JsonElement?,
    @SduiDefault("null") placeholder: String? = null,
    @SduiDefault("TextFieldVariant.ShortText")
    variant: TextFieldVariant = TextFieldVariant.ShortText,
) {
    val input = rememberInputValue(value, ::textOf) { JsonPrimitive(it) }
    OutlinedTextField(
        value = input.value,
        onValueChange = { input.update?.invoke(it) },
        modifier = nodeModifier(),
        readOnly = input.update == null,
        label = { M3Text(label) },
        placeholder = placeholder?.let { { M3Text(it) } },
        supportingText = { CheckMessage() },
        isError = hasError(),
        visualTransformation =
            if (variant == TextFieldVariant.Obscured) PasswordVisualTransformation()
            else VisualTransformation.None,
        keyboardOptions =
            when (variant) {
                TextFieldVariant.Number -> KeyboardOptions(keyboardType = KeyboardType.Decimal)
                TextFieldVariant.Obscured -> KeyboardOptions(keyboardType = KeyboardType.Password)
                else -> KeyboardOptions.Default
            },
        singleLine = variant != TextFieldVariant.LongText,
        minLines = if (variant == TextFieldVariant.LongText) 3 else 1,
    )
}

/**
 * A check box with a label. Bind `value` to a path to store the choice; a value that is not a path
 * is shown and cannot be changed. In a list template a relative path stores each row's own value;
 * an absolute path (including `/global/...`) is shared by all rows.
 *
 * @param label Text shown next to the box.
 * @param value Whether the box is checked; bind it to a data-model path to store edits.
 */
@SduiPreferred
@SduiComponent
@SduiCheckable
@SduiRole(SduiSemanticRole.INPUT, "two_way", "checkbox_input")
@Composable
fun CheckBox(
    label: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicBoolean","description":"The current state of the checkbox (true for checked, false for unchecked)."}"""
    )
    value: JsonElement?,
) {
    val input = rememberInputValue(value, ::checkedOf) { JsonPrimitive(it) }
    ComposeColumn(nodeModifier()) {
        ComposeRow(
            Modifier.toggleable(
                value = input.value,
                enabled = input.update != null,
                role = Role.Checkbox,
                onValueChange = { input.update?.invoke(it) },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = input.value, onCheckedChange = null, enabled = input.update != null)
            M3Text(label)
        }
        CheckMessage()
    }
}

/** Most `steps` a Slider draws tick marks for; above it the slider still snaps but draws none. */
internal const val MAX_SLIDER_STEPS = 100

/**
 * A Slider's range and value after correcting what an agent may send; [ticks] is Compose's `steps`.
 */
internal data class SliderSpec(
    val value: Float,
    val min: Float,
    val max: Float,
    val ticks: Int,
    val corrected: Boolean,
)

/**
 * Makes a drawable range out of untrusted numbers.
 *
 * [Invariant] The result always has `min < max` with a finite, non-zero width and a finite value
 * inside it, so neither [snap] nor Compose's slider can divide by zero or round a NaN. A range that
 * is not finite, not ascending, or wider than a Float can hold becomes `0..1`
 * ([SliderSpec.corrected] is true). [Invariant] A missing or NaN value is `min`. The value is
 * clamped, then snapped to the nearest of `steps + 1` evenly spaced stops when `steps` is at
 * least 1.
 */
internal fun sliderSpec(value: Float?, min: Float, max: Float, steps: Int?): SliderSpec {
    // Judged as 32-bit floats: on Kotlin/JS a Float is a JS number, so neither an end of 1e39 nor
    // the width would
    // ever overflow there (#1029, #1067).
    fun Float.fits() = Float.fromBits(toRawBits()).isFinite()
    val drawable = min.fits() && max.fits() && max > min && (max - min).fits()
    val low = if (drawable) min else 0f
    val high = if (drawable) max else 1f
    val ticks = if (steps != null && steps in 1..MAX_SLIDER_STEPS) steps - 1 else 0
    return SliderSpec(snap(value ?: low, low, high, steps), low, high, ticks, corrected = !drawable)
}

/** A dragged value, clamped and snapped as [sliderSpec] does. */
internal fun snapSlider(value: Float, spec: SliderSpec, steps: Int?): Float =
    snap(value, spec.min, spec.max, steps)

private fun snap(value: Float, low: Float, high: Float, steps: Int?): Float {
    val clamped = if (value.isNaN()) low else value.coerceIn(low, high)
    if (steps == null || steps < 1) return clamped
    // In Double, and only when the stride is usable: a tiny range over many steps underflows to
    // zero.
    val stride = (high.toDouble() - low) / steps
    if (!stride.isFinite() || stride <= 0.0) return clamped
    val snapped = (low + round((clamped - low) / stride) * stride).toFloat()
    return if (snapped.isFinite()) snapped.coerceIn(low, high) else clamped
}

/**
 * A slider for a number in a range. Bind `value` to a path to store it; a value that is not a path
 * is shown and cannot be changed. In a list template a relative path stores each row's own value;
 * an absolute path (including `/global/...`) is shared by all rows.
 *
 * @param value The number; bind it to a data-model path to store edits.
 * @param max Upper end of the range; must be above `min`, or the slider is drawn from 0 to 1.
 * @param label Text shown above the slider.
 * @param min Lower end of the range.
 * @param steps Number of equal divisions the slider snaps to; omit for a continuous slider.
 */
@SduiPreferred
@SduiComponent
@SduiCheckable
@SduiRole(SduiSemanticRole.INPUT, "two_way")
@Composable
fun Slider(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicNumber","description":"The current value of the slider."}"""
    )
    value: JsonElement?,
    @SduiSchema("""{"type":"number","description":"The maximum value of the slider."}""")
    max: Float,
    @SduiDefault("null") label: String? = null,
    @SduiSchema(
        """{"type":"number","description":"The minimum value of the slider.","default":0}"""
    )
    @SduiDefault("0f")
    min: Float = 0f,
    @SduiSchema(
        """{"type":"integer","minimum":1,"description":"The number of discrete divisions in the slider range. If specified, the slider will snap to discrete values."}"""
    )
    @SduiDefault("null")
    steps: Int? = null,
) {
    val input = rememberInputValue(value, ::numberOf) { JsonPrimitive(it ?: 0f) }
    val spec = sliderSpec(input.value, min, max, steps)
    // Once per range, when the pass is applied.
    SideEffect(min, max) {
        if (spec.corrected)
            SduiDiagnostics.report(
                "AnySDUI: Slider range min=$min max=$max is not drawable; using ${spec.min}..${spec.max}."
            )
    }
    ComposeColumn(nodeModifier().then(TakesGivenWidth)) {
        if (!label.isNullOrBlank()) M3Text(label, style = MaterialTheme.typography.labelLarge)
        M3Slider(
            value = spec.value,
            onValueChange = { input.update?.invoke(snapSlider(it, spec, steps)) },
            enabled = input.update != null,
            valueRange = spec.min..spec.max,
            steps = spec.ticks,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
        )
        CheckMessage()
    }
}
