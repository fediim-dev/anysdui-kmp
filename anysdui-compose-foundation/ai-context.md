# Module Context: anysdui-compose-foundation
Foundation components and theme scope.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
fun dev.fediim.anysdui.compose.foundation.AudioPlayer — Standard A2UI AudioPlayer media playback component conforming to basic catalog schema. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/A2uiBasicComponents.kt:570-598)
fun dev.fediim.anysdui.compose.foundation.BasicText — Basic text component rendering unstyled or custom styled text without Material defaults. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/TextAndInputs.kt:25)
fun dev.fediim.anysdui.compose.foundation.BasicTextField — Basic text input field providing bare-bones editing functionality without decorations. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/TextAndInputs.kt:70)
fun dev.fediim.anysdui.compose.foundation.Box — Layout container that stacks its children on top of each other. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layouts.kt:70-90)
fun dev.fediim.anysdui.compose.foundation.ChoicePicker — Standard A2UI ChoicePicker single/multi option selector conforming to basic catalog schema. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/A2uiBasicComponents.kt:296-298)
fun dev.fediim.anysdui.compose.foundation.Column — Vertical layout that places its children in a vertical sequence. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layouts.kt:104)
fun dev.fediim.anysdui.compose.foundation.DateTimeInput — Standard A2UI DateTimeInput date/time picker conforming to basic catalog schema. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/A2uiBasicComponents.kt:459)
object dev.fediim.anysdui.compose.foundation.DsTheme — Entry point and metadata for the Compose Foundation SDUI catalog. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Theme.kt:19)
fun dev.fediim.anysdui.compose.foundation.FlowColumn — Vertical layout that wraps items to a new column when vertical space is exhausted. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layouts.kt:236)
fun dev.fediim.anysdui.compose.foundation.FlowRow — Horizontal layout that wraps items to a new line when horizontal space is exhausted. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layouts.kt:201)
object dev.fediim.anysdui.compose.foundation.FoundationColors — Standard colors mapped for the Foundation SDUI. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Theme.kt:23-34)
object dev.fediim.anysdui.compose.foundation.FoundationIcons — Standard vector icons mapped for the Foundation SDUI. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Theme.kt:44-61)
object dev.fediim.anysdui.compose.foundation.FoundationTypography — Standard typography styles mapped for the Foundation SDUI. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Theme.kt:38-40)
fun dev.fediim.anysdui.compose.foundation.Image — Vector image component that displays an icon or vector asset. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Images.kt:35-44)
fun dev.fediim.anysdui.compose.foundation.List — Standard A2UI List component conforming to basic catalog schema. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/A2uiBasicComponents.kt:47-80)
fun dev.fediim.anysdui.compose.foundation.Modal — Standard A2UI Modal dialog container conforming to basic catalog schema. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/A2uiBasicComponents.kt:227-252)
fun dev.fediim.anysdui.compose.foundation.Row — Horizontal layout that places its children in a horizontal sequence. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layouts.kt:143)
fun dev.fediim.anysdui.compose.foundation.Spacer — Empty layout space used to create empty separation between components. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layouts.kt:179-185)
fun dev.fediim.anysdui.compose.foundation.Tabs — Standard A2UI Tabs navigation row conforming to basic catalog schema. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/A2uiBasicComponents.kt:167-169)
fun dev.fediim.anysdui.compose.foundation.ThemeScope — Themes its one child apart from the rest of the surface: [theme] is merged over the enclosing theme for the child and everything below it, and nowhere else. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/ThemeScopeComponent.kt:58-60)
fun dev.fediim.anysdui.compose.foundation.Video — Standard A2UI Video media presentation component conforming to basic catalog schema. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/A2uiBasicComponents.kt:539-558)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowColumnScope
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import dev.fediim.anysdui.annotations.SduiAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalArrangement
import dev.fediim.anysdui.annotations.SduiVerticalAlignment
import dev.fediim.anysdui.annotations.SduiVerticalArrangement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * @param url Remote media URL or stream locator of the audio resource.
 *  @param description Optional descriptive title or caption for the audio track.
 *  @param enabled Whether media playback controls are interactive.
 *  @param modifier Layout and styling modifiers to apply to the audio player container.
 */
fun AudioPlayer(url: String, description: String, enabled: Boolean, modifier: Modifier): Unit

/**
 * @param text The text string to display.
 *  @param style Typography style token to apply.
 *  @param color Color token to apply to the text.
 *  @param modifier Layout and styling modifiers to apply to the text.
 */
fun BasicText(text: String, style: TextStyle, color: Color, modifier: Modifier): Unit

/**
 * @param value Current text value of the input field.
 *  @param onValueChange Callback invoked when the text value changes.
 *  @param enabled Whether the text field accepts user interaction.
 *  @param readOnly Whether the text field is read-only and prevents editing.
 *  @param textStyle Typography style token to apply to the entered text.
 *  @param modifier Layout and styling modifiers to apply to the input field.
 */
fun BasicTextField(value: String, onValueChange: Function1<String, Unit>, enabled: Boolean, readOnly: Boolean, textStyle: TextStyle, modifier: Modifier): Unit

/**
 * @param modifier Layout and styling modifiers to apply to the Box.
 *  @param contentAlignment Alignment of children inside the Box.
 *  @param propagateMinConstraints Whether the incoming minimum constraints should be passed to the
 *    children.
 *  @param content Composable slot for the children elements.
 */
fun Box(modifier: Modifier, contentAlignment: SduiAlignment, propagateMinConstraints: Boolean, content: @Composable Function1<BoxScope, Unit>): Unit

/**
 * Supports structured options array, filterable search query, chips and checkbox display styles.
 * 
 *  @param options Array of selectable option objects each specifying a value and label. At most 200
 *    are drawn.
 *  @param value Currently selected option value or bound data model path reference.
 *  @param label Optional text label displayed above the choice picker.
 *  @param variant Selection behavior variant ("mutuallyExclusive" for single select or
 *    "multipleSelection").
 *  @param displayStyle Visual presentation style ("checkbox" or "chips").
 *  @param filterable Whether to display a search text box to filter available options.
 *  @param enabled Whether the choice picker is interactive; it is also read-only when [value] is not
 *    a bound path reference.
 *  @param modifier Layout and styling modifiers to apply to the container.
 */
fun ChoicePicker(options: JsonArray, value: JsonElement?, label: String, variant: String, displayStyle: String, filterable: Boolean, enabled: Boolean, modifier: Modifier): Unit

/**
 * @param spacing Spacing in dp between adjacent children with `top`, `center` or `bottom`. Ignored
 *    with `spaceBetween`, `spaceAround` and `spaceEvenly`, which share the free space themselves.
 *  @param verticalArrangement Arrangement of children along the vertical axis.
 *  @param horizontalAlignment Alignment of children along the horizontal axis.
 *  @param modifier Layout and styling modifiers to apply to the Column.
 *  @param content Composable slot for the children elements.
 */
fun Column(spacing: Int, verticalArrangement: SduiVerticalArrangement, horizontalAlignment: SduiHorizontalAlignment, modifier: Modifier, content: @Composable Function1<ColumnScope, Unit>): Unit

/**
 * Formats picked timestamp to exact ISO 8601 string and updates the target data model path.
 * 
 *  @param value Current date/time value or bound data model path reference.
 *  @param label Descriptive text label for the date/time input field.
 *  @param enableDate Whether selecting a calendar date is enabled.
 *  @param enableTime Whether selecting a time is enabled.
 *  @param min Minimum allowable date/time in ISO 8601 format.
 *  @param max Maximum allowable date/time in ISO 8601 format.
 *  @param enabled Whether the date/time input is interactive.
 *  @param readOnly Whether the date/time input is read-only and suppresses the picker dialog; a
 *    [value] that is not a bound path reference acts as read-only too.
 *  @param modifier Layout and styling modifiers to apply to the input field.
 */
fun DateTimeInput(value: JsonElement?, label: String, enableDate: Boolean, enableTime: Boolean, min: String, max: String, enabled: Boolean, readOnly: Boolean, modifier: Modifier): Unit

object DsTheme {
    constructor()
}

/**
 * @param horizontalSpacing Horizontal spacing in dp between adjacent columns.
 *  @param verticalSpacing Vertical spacing in dp between adjacent items in a column.
 *  @param horizontalArrangement Arrangement of columns along the horizontal axis.
 *  @param verticalArrangement Arrangement of items along the vertical axis.
 *  @param maxItemsInEachColumn Maximum number of items permitted in each column before wrapping.
 *  @param modifier Layout and styling modifiers to apply to the FlowColumn.
 *  @param content Composable slot for the children elements.
 */
fun FlowColumn(horizontalSpacing: Int, verticalSpacing: Int, horizontalArrangement: SduiHorizontalArrangement, verticalArrangement: SduiVerticalArrangement, maxItemsInEachColumn: Int, modifier: Modifier, content: @Composable Function1<FlowColumnScope, Unit>): Unit

/**
 * @param horizontalSpacing Horizontal spacing in dp between adjacent items in a row.
 *  @param verticalSpacing Vertical spacing in dp between adjacent rows.
 *  @param horizontalArrangement Arrangement of items along the horizontal axis.
 *  @param verticalArrangement Arrangement of rows along the vertical axis.
 *  @param maxItemsInEachRow Maximum number of items permitted in each row before wrapping.
 *  @param modifier Layout and styling modifiers to apply to the FlowRow.
 *  @param content Composable slot for the children elements.
 */
fun FlowRow(horizontalSpacing: Int, verticalSpacing: Int, horizontalArrangement: SduiHorizontalArrangement, verticalArrangement: SduiVerticalArrangement, maxItemsInEachRow: Int, modifier: Modifier, content: @Composable Function1<FlowRowScope, Unit>): Unit

object FoundationColors {
    val transparent: Color
    val black: Color
    val white: Color
    val red: Color
    val green: Color
    val blue: Color
    val gray: Color
    val lightGray: Color
    val darkGray: Color
    val unspecified: Color
    constructor()
}

object FoundationIcons {
    val dummy: ImageVector
    constructor()
}

object FoundationTypography {
    val default: TextStyle
    constructor()
}

/**
 * @param image Vector asset resource token to render.
 *  @param modifier Layout and styling modifiers to apply to the image.
 */
fun Image(image: ImageVector, modifier: Modifier): Unit

/**
 * Supports vertical/horizontal orientation, alignment, and dynamic child templates.
 * 
 *  @param children Composable slot for the list children.
 *  @param direction Layout orientation of the list ("vertical" or "horizontal").
 *  @param align Alignment of children perpendicular to the scroll direction ("start", "center",
 *    "end", or "stretch").
 *  @param modifier Layout and styling modifiers to apply to the list.
 */
fun List(children: @Composable Function0<Unit>, direction: String, align: String, modifier: Modifier): Unit

/**
 * Displays interactive trigger element and overlay dialog content on interaction.
 * 
 *  @param trigger Composable slot for the trigger component that opens the modal.
 *  @param content Composable slot for the modal dialog content.
 *  @param enabled Whether the modal trigger is interactive.
 *  @param modifier Layout and styling modifiers to apply to the modal trigger wrapper.
 */
fun Modal(trigger: @Composable Function0<Unit>, content: @Composable Function0<Unit>, enabled: Boolean, modifier: Modifier): Unit

/**
 * @param spacing Spacing in dp between adjacent children with `start`, `center` or `end`. Ignored
 *    with `spaceBetween`, `spaceAround` and `spaceEvenly`, which share the free space themselves.
 *  @param horizontalArrangement Arrangement of children along the horizontal axis.
 *  @param verticalAlignment Alignment of children along the vertical axis.
 *  @param modifier Layout and styling modifiers to apply to the Row.
 *  @param content Composable slot for the children elements.
 */
fun Row(spacing: Int, horizontalArrangement: SduiHorizontalArrangement, verticalAlignment: SduiVerticalAlignment, modifier: Modifier, content: @Composable Function1<RowScope, Unit>): Unit

/**
 * @param width Width in dp of the spacer.
 *  @param height Height in dp of the spacer.
 *  @param modifier Layout and styling modifiers to apply to the spacer.
 */
fun Spacer(width: Int, height: Int, modifier: Modifier): Unit

/**
 * Renders tab headers with dynamic titles and displays the active tab child component.
 * 
 *  @param tabs Array of tab descriptor objects containing title and child component reference. At
 *    most 200 are drawn.
 *  @param enabled Whether tab navigation is enabled.
 *  @param modifier Layout and styling modifiers to apply to the tabs container.
 */
fun Tabs(tabs: JsonArray, enabled: Boolean, modifier: Modifier): Unit

/**
 * and obeys the host's theme policy: under `HOST_ONLY` it changes nothing.
 * 
 *  renderer diagnostic is reported, and the agent gets no error.
 * 
 * 
 *  like a failing [theme].
 * 
 *  component.
 * 
 *  @param theme The theme for the child, in the shape of the `createSurface` theme extension
 *    (`mode`, `colors`, `components`, ...).
 *  @param child Id of the component drawn under [theme].
 */
// [Invariant] [theme] is bounded as the `createSurface` theme is (nesting, size, `checkThemeSpec`)
// [Invariant] A [theme] that fails is not applied: the child renders under the enclosing theme, one
// [Invariant] `motion` in [theme] is ignored; motion stays the surface's.
// [Invariant] Nested ThemeScopes merge, the innermost last; a ThemeScope inside 8 others is refused
// [Invariant] A [theme] is checked once per surface, however many template rows hold this
fun ThemeScope(theme: JsonObject, child: @Composable Function0<Unit>): Unit

/**
 * @param url Remote media URL or stream locator of the video resource.
 *  @param description Optional descriptive title or caption for the video.
 *  @param modifier Layout and styling modifiers to apply to the video player container.
 */
fun Video(url: String, description: String, modifier: Modifier): Unit

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
