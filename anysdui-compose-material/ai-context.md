# Module Context: anysdui-compose-material
Material (M2) catalog.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
object dev.fediim.anysdui.compose.material.DsTheme — Anchor for Material 2 design system tokens and theme integration in AnySDUI. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Theme.kt:43)
fun dev.fediim.anysdui.compose.material.M2Box — Material 2 box layout container that stacks children on top of each other. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:76-95)
fun dev.fediim.anysdui.compose.material.M2Button — Material 2 filled button component that triggers an action on click. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:186)
fun dev.fediim.anysdui.compose.material.M2Card — Material 2 surface card with elevation and rounded corners. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:407)
fun dev.fediim.anysdui.compose.material.M2Checkbox — Material 2 toggle checkbox for binary state selection. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:570-582)
fun dev.fediim.anysdui.compose.material.M2CircularProgressIndicator — Material 2 indeterminate circular progress indicator spinner. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:663-665)
fun dev.fediim.anysdui.compose.material.M2Column — Material 2 vertical layout that places children in a vertical sequence. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:111)
fun dev.fediim.anysdui.compose.material.M2Divider — Material 2 thin horizontal divider line separating content blocks. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:686-693)
fun dev.fediim.anysdui.compose.material.M2FAB — Material 2 floating action button representing the primary action of a screen. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:355)
fun dev.fediim.anysdui.compose.material.M2Icon — Material 2 vector icon component rendering vector image assets. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:704)
fun dev.fediim.anysdui.compose.material.M2IconButton — Material 2 clickable icon button container for standard 48dp touch targets. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:329)
fun dev.fediim.anysdui.compose.material.M2LinearProgressIndicator — Material 2 indeterminate linear progress bar indicator. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:674-676)
fun dev.fediim.anysdui.compose.material.M2OutlinedButton — Material 2 outlined button with a border and transparent background. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:237)
fun dev.fediim.anysdui.compose.material.M2OutlinedTextField — Material 2 outlined text input field with a perimeter border. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:544)
fun dev.fediim.anysdui.compose.material.M2RadioButton — Material 2 radio button for mutually exclusive selection among options. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:594-606)
fun dev.fediim.anysdui.compose.material.M2Row — Material 2 horizontal layout that places children in a horizontal sequence. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:149)
fun dev.fediim.anysdui.compose.material.M2Slider — Material 2 continuous slider for selecting a numeric value within a range. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:642-654)
fun dev.fediim.anysdui.compose.material.M2Switch — Material 2 toggle switch for toggling a setting on or off. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:618-630)
fun dev.fediim.anysdui.compose.material.M2Text — Material 2 text component displaying styled text using theme typography and colors. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:441)
fun dev.fediim.anysdui.compose.material.M2TextButton — Material 2 text button with no background or border, used for low-emphasis actions. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:284)
fun dev.fediim.anysdui.compose.material.M2TextField — Material 2 filled text input field. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Components.kt:517)
object dev.fediim.anysdui.compose.material.MaterialColors — Material 2 color roles exposed as dynamic SDUI color tokens. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Theme.kt:56-92)
object dev.fediim.anysdui.compose.material.MaterialIcons — Material 2 iconography tokens exposed from Compose Material Icons Core. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Theme.kt:154-176)
object dev.fediim.anysdui.compose.material.MaterialTypography — Material 2 typography styles exposed as dynamic SDUI typography tokens. (anysdui-compose-material/src/commonMain/kotlin/dev/fediim/anysdui/compose/material/Theme.kt:105-144)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.material

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import dev.fediim.anysdui.annotations.SduiAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalArrangement
import dev.fediim.anysdui.annotations.SduiTextAlign
import dev.fediim.anysdui.annotations.SduiTextOverflow
import dev.fediim.anysdui.annotations.SduiVerticalAlignment
import dev.fediim.anysdui.annotations.SduiVerticalArrangement

object DsTheme {
    constructor()
}

/**
 * A `weight` on its children is ignored, and they appear and leave at once.
 * 
 *  @param modifier Layout and styling modifiers to apply to the box.
 *  @param contentAlignment Alignment of children inside the box.
 *  @param propagateMinConstraints Whether the incoming minimum constraints should be passed to the
 *    children.
 *  @param content Composable slot for the children elements.
 */
fun M2Box(modifier: Modifier, contentAlignment: SduiAlignment, propagateMinConstraints: Boolean, content: @Composable Function1<BoxScope, Unit>): Unit

/**
 * @param onClick Action handler executed when the button is clicked.
 *  @param modifier Layout and styling modifiers to apply to the button.
 *  @param enabled Whether the button responds to user interaction.
 *  @param loading Whether the button is in a loading state, suppressing click interactions.
 *  @param containerColor Background color token of the button.
 *  @param contentColor Color token applied to text and icon children within the button.
 *  @param content Composable slot for the button content.
 */
fun M2Button(onClick: Function0<Unit>, modifier: Modifier, enabled: Boolean, loading: Boolean, containerColor: Color, contentColor: Color, content: @Composable Function1<RowScope, Unit>): Unit

/**
 * unspecified `contentColor` resolves to the content colour Material maps to the resolved
 *  container, so setting only the container keeps text legible.
 * 
 *  @param modifier Layout and styling modifiers to apply to the card.
 *  @param containerColor Background color token of the card surface.
 *  @param contentColor Color token for text and icon elements within the card.
 *  @param content Composable slot for the card content.
 */
// [Invariant] An unspecified `containerColor` resolves to `MaterialTheme.colors.surface`; an
fun M2Card(modifier: Modifier, containerColor: Color, contentColor: Color, content: @Composable Function0<Unit>): Unit

/**
 * @param value Checked state of the checkbox, stored as a JSON boolean.
 *  @param onValueChange Callback invoked with the new boolean state when toggled.
 *  @param enabled Whether the checkbox accepts user toggles.
 *  @param modifier Layout and styling modifiers to apply to the checkbox.
 */
fun M2Checkbox(value: Boolean, onValueChange: Function1<Boolean, Unit>, enabled: Boolean, modifier: Modifier): Unit

/**
 * @param modifier Layout and styling modifiers to apply to the indicator.
 */
fun M2CircularProgressIndicator(modifier: Modifier): Unit

/**
 * Its children's `weight` applies, and under a theme whose `motion` has an `enter` or `exit` they
 *  animate in and out.
 * 
 *  @param spacing Spacing in dp between adjacent children.
 *  @param verticalArrangement Arrangement of children along the vertical axis.
 *  @param horizontalAlignment Alignment of children along the horizontal axis.
 *  @param modifier Layout and styling modifiers to apply to the column.
 *  @param content Composable slot for the children elements.
 */
fun M2Column(spacing: Int, verticalArrangement: SduiVerticalArrangement, horizontalAlignment: SduiHorizontalAlignment, modifier: Modifier, content: @Composable Function1<ColumnScope, Unit>): Unit

/**
 * @param color Color token to apply to the divider line.
 *  @param modifier Layout and styling modifiers to apply to the divider.
 */
fun M2Divider(color: Color, modifier: Modifier): Unit

/**
 * @param onClick Action handler executed when the FAB is clicked.
 *  @param modifier Layout and styling modifiers to apply to the FAB.
 *  @param enabled Whether the FAB responds to user interaction.
 *  @param loading Whether the FAB is in a loading state, suppressing click interactions.
 *  @param content Composable slot for the FAB content.
 */
fun M2FAB(onClick: Function0<Unit>, modifier: Modifier, enabled: Boolean, loading: Boolean, content: @Composable Function0<Unit>): Unit

/**
 * @param image Vector asset resource token to render.
 *  @param tint Color token applied as tint to the icon.
 *  @param modifier Layout and styling modifiers to apply to the icon.
 */
fun M2Icon(image: ImageVector, tint: Color, modifier: Modifier): Unit

/**
 * @param onClick Action handler executed when the icon button is clicked.
 *  @param modifier Layout and styling modifiers to apply to the icon button.
 *  @param enabled Whether the icon button responds to user interaction.
 *  @param loading Whether the icon button is in a loading state, suppressing click interactions.
 *  @param content Composable slot for the icon content.
 */
fun M2IconButton(onClick: Function0<Unit>, modifier: Modifier, enabled: Boolean, loading: Boolean, content: @Composable Function0<Unit>): Unit

/**
 * @param modifier Layout and styling modifiers to apply to the indicator.
 */
fun M2LinearProgressIndicator(modifier: Modifier): Unit

/**
 * @param onClick Action handler executed when the button is clicked.
 *  @param modifier Layout and styling modifiers to apply to the button.
 *  @param enabled Whether the button responds to user interaction.
 *  @param loading Whether the button is in a loading state, suppressing click interactions.
 *  @param containerColor Background color token of the button.
 *  @param contentColor Color token applied to text and icon children within the button.
 *  @param content Composable slot for the button content.
 */
fun M2OutlinedButton(onClick: Function0<Unit>, modifier: Modifier, enabled: Boolean, loading: Boolean, containerColor: Color, contentColor: Color, content: @Composable Function1<RowScope, Unit>): Unit

/**
 * @param value Current string value of the input field.
 *  @param onValueChange Callback invoked when the user updates the input text.
 *  @param enabled Whether the text field responds to user typing and focus.
 *  @param readOnly Whether the text field is read-only and prevents editing.
 *  @param modifier Layout and styling modifiers to apply to the text field.
 */
fun M2OutlinedTextField(value: String, onValueChange: Function1<String, Unit>, enabled: Boolean, readOnly: Boolean, modifier: Modifier): Unit

/**
 * @param selected Whether this radio button is currently selected.
 *  @param onClick Action handler executed when the radio button is clicked.
 *  @param enabled Whether the radio button accepts user clicks.
 *  @param modifier Layout and styling modifiers to apply to the radio button.
 */
fun M2RadioButton(selected: Boolean, onClick: Function0<Unit>, enabled: Boolean, modifier: Modifier): Unit

/**
 * Its children's `weight` applies, and under a theme whose `motion` has an `enter` or `exit` they
 *  animate in and out.
 * 
 *  @param spacing Spacing in dp between adjacent children.
 *  @param horizontalArrangement Arrangement of children along the horizontal axis.
 *  @param verticalAlignment Alignment of children along the vertical axis.
 *  @param modifier Layout and styling modifiers to apply to the row.
 *  @param content Composable slot for the children elements.
 */
fun M2Row(spacing: Int, horizontalArrangement: SduiHorizontalArrangement, verticalAlignment: SduiVerticalAlignment, modifier: Modifier, content: @Composable Function1<RowScope, Unit>): Unit

/**
 * @param value Slider position between 0.0 and 1.0, stored as a JSON number.
 *  @param onValueChange Callback invoked with the new position (a float) when the slider moves.
 *  @param enabled Whether the slider responds to user touch interaction.
 *  @param modifier Layout and styling modifiers to apply to the slider.
 */
fun M2Slider(value: Float, onValueChange: Function1<Float, Unit>, enabled: Boolean, modifier: Modifier): Unit

/**
 * @param value On/off state of the switch, stored as a JSON boolean.
 *  @param onValueChange Callback invoked with the new boolean state when toggled.
 *  @param enabled Whether the switch accepts user toggles.
 *  @param modifier Layout and styling modifiers to apply to the switch.
 */
fun M2Switch(value: Boolean, onValueChange: Function1<Boolean, Unit>, enabled: Boolean, modifier: Modifier): Unit

/**
 * @param text The text string to display.
 *  @param color Color token to apply to the text.
 *  @param textAlign Horizontal alignment of the text within its bounding box.
 *  @param overflow Visual overflow handling strategy when text exceeds line bounds.
 *  @param softWrap Whether text should break at soft line breaks.
 *  @param maxLines Maximum number of lines permitted before truncation or overflow.
 *  @param minLines Minimum height of the text layout in line count.
 *  @param style Typography style token to apply to the text.
 *  @param modifier Layout and styling modifiers to apply to the text.
 */
fun M2Text(text: String, color: Color, textAlign: SduiTextAlign, overflow: SduiTextOverflow, softWrap: Boolean, maxLines: Int, minLines: Int, style: TextStyle, modifier: Modifier): Unit

/**
 * @param onClick Action handler executed when the button is clicked.
 *  @param modifier Layout and styling modifiers to apply to the button.
 *  @param enabled Whether the button responds to user interaction.
 *  @param loading Whether the button is in a loading state, suppressing click interactions.
 *  @param containerColor Background color token of the button.
 *  @param contentColor Color token applied to text and icon children within the button.
 *  @param content Composable slot for the button content.
 */
fun M2TextButton(onClick: Function0<Unit>, modifier: Modifier, enabled: Boolean, loading: Boolean, containerColor: Color, contentColor: Color, content: @Composable Function1<RowScope, Unit>): Unit

/**
 * @param value Current string value of the input field.
 *  @param onValueChange Callback invoked when the user updates the input text.
 *  @param enabled Whether the text field responds to user typing and focus.
 *  @param readOnly Whether the text field is read-only and prevents editing.
 *  @param modifier Layout and styling modifiers to apply to the text field.
 */
fun M2TextField(value: String, onValueChange: Function1<String, Unit>, enabled: Boolean, readOnly: Boolean, modifier: Modifier): Unit

/**
 * Color tokens dynamically resolve at render time against the enclosing [MaterialTheme.colors],
 *  after the surface's `ThemeSpec` colour of the same name.
 * 
 *  values adapt automatically to light and dark theme mode transitions without catalog recreation.
 */
// [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
object MaterialColors {
    val background: Color
    val error: Color
    val onBackground: Color
    val onError: Color
    val onPrimary: Color
    val onSecondary: Color
    val onSurface: Color
    val primary: Color
    val primaryVariant: Color
    val secondary: Color
    val secondaryVariant: Color
    val surface: Color
    // [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
    constructor()
}

/**
 * ([Icons.AutoMirrored.Filled.ArrowBack], [Icons.AutoMirrored.Filled.ArrowForward]) to support RTL
 *  layouts natively.
 */
// [Invariant] Bi-directional navigation icons use auto-mirrored variants
object MaterialIcons {
    val add: ImageVector
    val arrowBack: ImageVector
    val arrowDropDown: ImageVector
    val arrowForward: ImageVector
    val check: ImageVector
    val close: ImageVector
    val delete: ImageVector
    val edit: ImageVector
    val email: ImageVector
    val favorite: ImageVector
    val home: ImageVector
    val info: ImageVector
    val menu: ImageVector
    val notifications: ImageVector
    val person: ImageVector
    val refresh: ImageVector
    val search: ImageVector
    val settings: ImageVector
    val share: ImageVector
    val star: ImageVector
    val warning: ImageVector
    // [Invariant] Bi-directional navigation icons use auto-mirrored variants
    constructor()
}

/**
 * Typography tokens dynamically resolve at render time against the enclosing
 *  [MaterialTheme.typography].
 * 
 *  styles track user font scaling and theme typography overrides dynamically. [Anti-Pattern] Do not
 *  cache resolved styles across compositions.
 */
// [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
object MaterialTypography {
    val body1: TextStyle
    val body2: TextStyle
    val button: TextStyle
    val caption: TextStyle
    val h1: TextStyle
    val h2: TextStyle
    val h3: TextStyle
    val h4: TextStyle
    val h5: TextStyle
    val h6: TextStyle
    val overline: TextStyle
    val subtitle1: TextStyle
    val subtitle2: TextStyle
    // [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
    constructor()
}

```

## L3 — Guardrails
- [Anti-Pattern]: Do not cache resolved color values statically or outside composition.

## L3 — Design Tokens
None.

## L3 — Recipes
### Providing Material 2 theme context for SDUI rendering:
```kotlin
androidx.compose.material.MaterialTheme(colors = if (dark) darkColors() else lightColors()) {
SduiSurface(state = state, renderer = ComposeMaterialRenderer)
}
```

### Providing Material 2 theme context for SDUI rendering:
```kotlin
androidx.compose.material.MaterialTheme(colors = if (dark) darkColors() else lightColors()) {
SduiSurface(state = state, renderer = ComposeMaterialRenderer)
}
```

