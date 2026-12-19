# Module Context: anysdui-compose-foundation
A2UI v1.0 basic catalog, layout extras and theme scope.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
fun dev.fediim.anysdui.compose.foundation.AudioPlayer — An audio player. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Media.kt:52-71)
interface dev.fediim.anysdui.compose.foundation.AudioPlayerRenderer — Plays the `AudioPlayer` component's media. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/MediaHooks.kt:32-40)
object dev.fediim.anysdui.compose.foundation.BasicCatalog — Catalog identity of the A2UI v1.0 basic catalog, rendered in Material 3 style. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:14)
fun dev.fediim.anysdui.compose.foundation.Box — Stacks its children on top of each other, the first at the back. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/LayoutExtras.kt:91-104)
enum dev.fediim.anysdui.compose.foundation.BoxAlign — Where a Box places its children. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/LayoutExtras.kt:25-44)
fun dev.fediim.anysdui.compose.foundation.Button — A button that runs its action when tapped. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Inputs.kt:76-117)
enum dev.fediim.anysdui.compose.foundation.ButtonVariant — Visual weight of a Button. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:131-138)
fun dev.fediim.anysdui.compose.foundation.Card — A Material 3 card around one child. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layout.kt:314-327)
fun dev.fediim.anysdui.compose.foundation.CheckBox — A check box with a label. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Inputs.kt:263-266)
enum dev.fediim.anysdui.compose.foundation.ChoiceDisplayStyle — How a ChoicePicker draws its options. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:161-166)
fun dev.fediim.anysdui.compose.foundation.ChoicePicker — A group of options to choose from. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Choices.kt:90-92)
enum dev.fediim.anysdui.compose.foundation.ChoiceVariant — How many options a ChoicePicker lets the user select. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:153-158)
fun dev.fediim.anysdui.compose.foundation.Column — Lays its children out in a vertical line. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layout.kt:207-226)
enum dev.fediim.anysdui.compose.foundation.ColumnAlign — Horizontal placement of a Column's children. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:103-112)
enum dev.fediim.anysdui.compose.foundation.ColumnJustify — Main-axis placement of a Column's children. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:73-88)
enum dev.fediim.anysdui.compose.foundation.CrossAlign — Cross-axis placement of a Row's or List's children. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:91-100)
fun dev.fediim.anysdui.compose.foundation.DateTimeInput — A field that shows a date, a time or both, with a button that opens a picker for what is enabled. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/DateTime.kt:200-202)
fun dev.fediim.anysdui.compose.foundation.Divider — A thin line that separates content. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layout.kt:336-341)
enum dev.fediim.anysdui.compose.foundation.DividerAxis — Orientation of a Divider line. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:123-128)
fun dev.fediim.anysdui.compose.foundation.FlowColumn — Lays its children out in a column and wraps them into a new column when the column is full. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/LayoutExtras.kt:190)
fun dev.fediim.anysdui.compose.foundation.FlowRow — Lays its children out in a line and wraps them onto a new line when the line is full. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/LayoutExtras.kt:151)
fun dev.fediim.anysdui.compose.foundation.Icon — A 24 dp icon: one of the named icons, or a custom shape given as SVG path data on a 24×24 grid. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Display.kt:180-182)
fun dev.fediim.anysdui.compose.foundation.Image — An image from an https URL. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Display.kt:85-111)
enum dev.fediim.anysdui.compose.foundation.ImageFit — How an image fills its box, as CSS `object-fit`. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:25-36)
class dev.fediim.anysdui.compose.foundation.ImageSourcePolicy — Which image addresses the basic catalog's `Image` may load (RFC-0004 A.7.4). (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/ImageLoading.kt:53)
enum dev.fediim.anysdui.compose.foundation.ImageVariant — Size and shape preset of an image. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:39-52)
fun dev.fediim.anysdui.compose.foundation.List — A scrolling list of children, usually a template over a list in the data model. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layout.kt:262-303)
enum dev.fediim.anysdui.compose.foundation.ListDirection — Direction a List lays its children out in. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:115-120)
object dev.fediim.anysdui.compose.foundation.LocalAudioPlayerRenderer — The [AudioPlayerRenderer] `AudioPlayer` plays through; null (the default) draws a labelled placeholder. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/MediaHooks.kt:51-54)
object dev.fediim.anysdui.compose.foundation.LocalImageHttpClient — Test seam only: the client images are fetched with; null means [imageHttpClient]. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/ImageLoading.kt:77-79)
object dev.fediim.anysdui.compose.foundation.LocalImageSourcePolicy — The [ImageSourcePolicy] `Image` components below it load under. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/ImageLoading.kt:64-67)
object dev.fediim.anysdui.compose.foundation.LocalMediaSourcePolicy — The origins media may be played from, checked like [LocalImageSourcePolicy] but separate from it: allowing an image origin does not allow streaming from it. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/MediaHooks.kt:63-66)
object dev.fediim.anysdui.compose.foundation.LocalVideoRenderer — The [VideoRenderer] `Video` plays through; null (the default) draws a labelled placeholder. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/MediaHooks.kt:43-45)
object dev.fediim.anysdui.compose.foundation.Material3Colors — Material 3 color roles exposed as dynamic SDUI color tokens. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/MaterialThemeTokens.kt:45-201)
object dev.fediim.anysdui.compose.foundation.Material3Icons — Material 3 iconography tokens exposed from Compose Material Icons Core. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/MaterialThemeTokens.kt:296-318)
object dev.fediim.anysdui.compose.foundation.Material3Shapes — Material 3 shape scale tokens exposed as dynamic SDUI shape tokens. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/MaterialThemeTokens.kt:213-228)
object dev.fediim.anysdui.compose.foundation.Material3Typography — Material 3 typography styles exposed as dynamic SDUI typography tokens. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/MaterialThemeTokens.kt:241-286)
fun dev.fediim.anysdui.compose.foundation.Modal — Shows its trigger; tapping the trigger opens the content in a dialog. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layout.kt:424-459)
fun dev.fediim.anysdui.compose.foundation.Row — Lays its children out in a horizontal line. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layout.kt:155-174)
enum dev.fediim.anysdui.compose.foundation.RowJustify — Main-axis placement of a Row's children. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:55-70)
fun dev.fediim.anysdui.compose.foundation.Slider — A slider for a number in a range. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Inputs.kt:355-357)
fun dev.fediim.anysdui.compose.foundation.Spacer — Empty space that separates components. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/LayoutExtras.kt:114-116)
fun dev.fediim.anysdui.compose.foundation.Tabs — A row of tab titles above the selected tab's child; the first tab starts selected. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Layout.kt:372-374)
fun dev.fediim.anysdui.compose.foundation.Text — Text with a Markdown subset: emphasis, strong, strikethrough, inline code, links, headings, bullet, numbered and task lists, quotes, fenced code, paragraphs and line breaks. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Display.kt:54-69)
fun dev.fediim.anysdui.compose.foundation.TextField — A text field. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Inputs.kt:216-219)
enum dev.fediim.anysdui.compose.foundation.TextFieldVariant — Kind of text a TextField takes. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:141-150)
enum dev.fediim.anysdui.compose.foundation.TextVariant — Text size and emphasis. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/BasicCatalog.kt:17-22)
fun dev.fediim.anysdui.compose.foundation.ThemeScope — Themes its children apart from the rest of the surface: [theme] is merged over the enclosing theme for them and everything below them, and nowhere else. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/ThemeScopeComponent.kt:62-64)
fun dev.fediim.anysdui.compose.foundation.Video — A video player. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Media.kt:20-40)
interface dev.fediim.anysdui.compose.foundation.VideoRenderer — Plays the `Video` component's media. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/MediaHooks.kt:19-22)
fun dev.fediim.anysdui.compose.foundation.rememberMarkdown — Parses [text] as the Markdown subset of RFC-0004 A.7.2 and returns it styled for a `Text`: emphasis, strong, strikethrough, inline code, inline links, `<https://...>` autolinks and bare `http(s)://` addresses, headings, bullet, numbered and task lists, quotes, fenced code, paragraphs and hard… (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/Markdown.kt:256-277)
fun dev.fediim.anysdui.compose.foundation.rememberMarkdownImage — The Markdown image rule for [url]: on JVM and Android any public https URL, without reading [LocalImageSourcePolicy]; on iOS, JS and WasmJs only under that policy. (anysdui-compose-foundation/src/commonMain/kotlin/dev/fediim/anysdui/compose/foundation/ImageLoading.kt:476)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import io.ktor.client.HttpClient
import kotlin.enums.EnumEntries
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * It plays only when the app provides a player and allows the origin of [url]; otherwise a labelled placeholder is drawn.
 * 
 *  @param url Address of the audio.
 *  @param description Title of the audio and its screen-reader label.
 */
fun AudioPlayer(url: String, description: String?): Unit

/**
 * The app provides one through [LocalAudioPlayerRenderer].
 * 
 *  as the policy normalised it. [description] is the title and the screen-reader label. [onError]
 *  may be called any number of times. The renderer releases its player when it leaves composition.
 */
// [Invariant] Called only for a URL [LocalMediaSourcePolicy] allows, and [url] is the absolute URL
fun interface AudioPlayerRenderer {
    fun AudioPlayer(url: String, description: String?, modifier: Modifier, onError: Function1<Throwable?, Unit>): Unit
}

/**
 * upstream's (`BasicCatalogSchemaTest`); do not add a property upstream does not declare to one.
 *  The catalog also holds five extras upstream does not have: `Box`, `Spacer`, `FlowRow`,
 *  `FlowColumn` and `ThemeScope` (#2014).
 */
// [Invariant] The id is upstream's URL verbatim, and every upstream component's schema equals
object BasicCatalog {
    // [Invariant] The id is upstream's URL verbatim, and every upstream component's schema equals
    constructor()
}

/**
 * @param children Ids of the child components, or a template over a list in the data model.
 *  @param align Where the children sit inside the box.
 */
fun Box(children: @Composable Function0<Unit>, align: BoxAlign): Unit

enum BoxAlign : Enum<BoxAlign> {
    val entries: EnumEntries<BoxAlign>
}

/**
 * While one of its checks fails as an error it is disabled and shows the check's message; that excludes a check still waiting for an agent's answer.
 * 
 *  @param child Id of the component drawn inside the button, usually a Text.
 *  @param action What tapping the button does: an event sent to the agent, or a function call.
 *  @param variant Visual weight of the button.
 */
fun Button(child: @Composable Function0<Unit>, action: Function0<Unit>, variant: ButtonVariant): Unit

enum ButtonVariant : Enum<ButtonVariant> {
    val entries: EnumEntries<ButtonVariant>
}

/**
 * @param child Id of the component drawn inside the card.
 */
fun Card(child: @Composable Function0<Unit>): Unit

/**
 * Bind `value` to a path to store the choice; a value that is not a path is shown and cannot be changed. In a list template a relative path stores each row's own value; an absolute path (including `/global/...`) is shared by all rows.
 * 
 *  @param label Text shown next to the box.
 *  @param value Whether the box is checked; bind it to a data-model path to store edits.
 */
fun CheckBox(label: String, value: JsonElement?): Unit

enum ChoiceDisplayStyle : Enum<ChoiceDisplayStyle> {
    val entries: EnumEntries<ChoiceDisplayStyle>
}

/**
 * Bind `value` to a string array to store the selection, also for a single choice; a value that is not a path is shown read-only. In a list template a relative path stores each row's own value; an absolute path (including `/global/...`) is shared by all rows.
 * 
 *  @param options The options, each with a label and the value stored when it is selected; at most
 *    200 are drawn.
 *  @param value The selected values; bind it to a string array in the data model.
 *  @param label Text shown above the options.
 *  @param variant Whether one option or several can be selected.
 *  @param displayStyle Whether the options are a list of boxes or a row of chips.
 *  @param filterable Whether a field to filter the options by label is shown.
 */
fun ChoicePicker(options: JsonArray, value: JsonElement?, label: String?, variant: ChoiceVariant, displayStyle: ChoiceDisplayStyle, filterable: Boolean): Unit

enum ChoiceVariant : Enum<ChoiceVariant> {
    val entries: EnumEntries<ChoiceVariant>
}

/**
 * With `align: stretch`, the default, the children are as wide as the column.
 * 
 *  @param children Ids of the child components, or a template over a list in the data model.
 *  @param justify Placement of the children along the column.
 *  @param align Horizontal placement of the children.
 */
fun Column(children: @Composable Function0<Unit>, justify: ColumnJustify, align: ColumnAlign): Unit

enum ColumnAlign : Enum<ColumnAlign> {
    val entries: EnumEntries<ColumnAlign>
}

enum ColumnJustify : Enum<ColumnJustify> {
    val entries: EnumEntries<ColumnJustify>
}

enum CrossAlign : Enum<CrossAlign> {
    val entries: EnumEntries<CrossAlign>
}

/**
 * With neither enabled (the default), or with a `value` that is not bound to a path, it is
 *  read-only. The value is written as ISO 8601 wall-clock text with no zone: `2026-10-05`,
 *  `09:05:00` or `2026-10-05T09:05:00`. Bind `value` to a path to store it; in a list template a
 *  relative path stores each row's own value; an absolute path (including `/global/...`) is shared
 *  by all rows.
 * 
 *  @param value The date and/or time as ISO 8601 text; bind it to a data-model path, starting empty.
 *  @param enableDate Whether the user can pick a date.
 *  @param enableTime Whether the user can pick a time.
 *  @param min Earliest selectable date, as ISO 8601; a time of day is not enforced.
 *  @param max Latest selectable date, as ISO 8601; a time of day is not enforced.
 *  @param label Label of the field.
 */
fun DateTimeInput(value: JsonElement?, enableDate: Boolean, enableTime: Boolean, min: String?, max: String?, label: String?): Unit

/**
 * @param axis Orientation of the line.
 */
fun Divider(axis: DividerAxis): Unit

enum DividerAxis : Enum<DividerAxis> {
    val entries: EnumEntries<DividerAxis>
}

/**
 * @param children Ids of the child components, or a template over a list in the data model.
 *  @param justify Placement of the children along each column; `stretch` is the same as `start`.
 *  @param align Horizontal placement of a child within its column; `stretch` is the same as `start`.
 *  @param horizontalSpacing Horizontal spacing in dp between adjacent columns.
 *  @param verticalSpacing Vertical spacing in dp between adjacent children in a column; ignored with
 *    `spaceBetween`, `spaceAround` and `spaceEvenly`.
 *  @param maxItemsInEachColumn Most children in a column before the next one wraps.
 */
fun FlowColumn(children: @Composable Function0<Unit>, justify: ColumnJustify, align: ColumnAlign, horizontalSpacing: Int, verticalSpacing: Int, maxItemsInEachColumn: Int): Unit

/**
 * @param children Ids of the child components, or a template over a list in the data model.
 *  @param justify Placement of the children along each line; `stretch` is the same as `start`.
 *  @param align Vertical placement of a child within its line; `stretch` is the same as `start`.
 *  @param horizontalSpacing Horizontal spacing in dp between adjacent children in a line; ignored
 *    with `spaceBetween`, `spaceAround` and `spaceEvenly`.
 *  @param verticalSpacing Vertical spacing in dp between adjacent lines.
 *  @param maxItemsInEachRow Most children in a line before the next one wraps.
 */
fun FlowRow(children: @Composable Function0<Unit>, justify: RowJustify, align: CrossAlign, horizontalSpacing: Int, verticalSpacing: Int, maxItemsInEachRow: Int): Unit

/**
 * @param name An icon name, a custom `svgPath`, or a binding to an icon name.
 */
fun Icon(name: JsonElement?): Unit

/**
 * It is drawn only when the app allows the image's origin; otherwise, and while it loads or when it cannot be loaded, a labelled placeholder is drawn.
 * 
 *  Limits: PNG, JPEG, GIF, WebP or BMP; at most 10 MB and 4096 pixels on a side.
 * 
 *  @param url Address of the image.
 *  @param description Text alternative, read by screen readers and shown in the placeholder.
 *  @param fit How the image fills its box.
 *  @param variant Size and shape preset.
 */
fun Image(url: String, description: String?, fit: ImageFit, variant: ImageVariant): Unit

enum ImageFit : Enum<ImageFit> {
    val entries: EnumEntries<ImageFit>
}

/**
 * @property allowedOrigins Origins images may come from, each written as `scheme://host[:port]`. An
 *    entry with a path, query, userinfo or wildcard matches nothing. A redirect is followed only to
 *    an origin listed here.
 *  @property allowInsecureLoopback Development only: also allows a listed loopback origin
 *    (`localhost`, `127.0.0.0/8`, `[::1]`), over `http` or `https`. With it off, loopback is refused
 *    even when listed.
 *  @property baseOrigin The origin a root-relative image URL (`/playground/images/...`) resolves
 *    against, written as `scheme://host[:port]`; the server sends images this way. Null, or an entry
 *    with a path, query, fragment or userinfo, keeps the refusal of every relative URL. The resolved
 *    URL then passes every other check, so [baseOrigin] must also be in [allowedOrigins], and the
 *    address guard (private ranges refused, loopback only with [allowInsecureLoopback]) is
 *    unchanged.
 */
// [Invariant] The default allows nothing: `Image` draws its placeholder and makes no request.
data class ImageSourcePolicy {
    val allowedOrigins: Set<String>
    val allowInsecureLoopback: Boolean
    val baseOrigin: String?
}

enum ImageVariant : Enum<ImageVariant> {
    val entries: EnumEntries<ImageVariant>
}

/**
 * It scrolls in its direction when its items do not fit; inside another scrolling list of the same direction it is laid out at full length. With `align: stretch`, the default, the items fill the list across its direction.
 * 
 *  @param children Ids of the child components, or a template over a list in the data model.
 *  @param direction Whether the items run top to bottom or start to end.
 *  @param align Placement of the items across the list's direction.
 */
fun List(children: @Composable Function0<Unit>, direction: ListDirection, align: CrossAlign): Unit

enum ListDirection : Enum<ListDirection> {
    val entries: EnumEntries<ListDirection>
}

val LocalAudioPlayerRenderer: ProvidableCompositionLocal<AudioPlayerRenderer?>

/**
 * A provided client replaces the default one, so on JVM and Android it must keep the resolved-address check and the no-proxy setting that [ImageSource.PublicHttps] relies on. The provided client also serves the [ImageSource.PublicHttps] (Markdown) loads, so its default headers and credentials go to every image host.
 */
val LocalImageHttpClient: ProvidableCompositionLocal<HttpClient?>

/**
 * Provide it around the surface: `CompositionLocalProvider(LocalImageSourcePolicy provides ImageSourcePolicy(setOf("https://img.example.com")))`.
 */
val LocalImageSourcePolicy: ProvidableCompositionLocal<ImageSourcePolicy>

/**
 * The default allows nothing.
 * 
 *  resolves DNS itself, so a redirect from an allowed origin is not re-checked.
 */
val LocalMediaSourcePolicy: ProvidableCompositionLocal<ImageSourcePolicy>

val LocalVideoRenderer: ProvidableCompositionLocal<VideoRenderer?>

/**
 * Color tokens dynamically resolve at render time against the enclosing
 *  [MaterialTheme.colorScheme], after the surface's `ThemeSpec` colour of the same name.
 * 
 *  values adapt automatically to light and dark theme mode transitions without catalog recreation.
 */
// [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
object Material3Colors {
    val background: Color
    val error: Color
    val errorContainer: Color
    val inverseOnSurface: Color
    val inversePrimary: Color
    val inverseSurface: Color
    val onBackground: Color
    val onError: Color
    val onErrorContainer: Color
    val onPrimary: Color
    val onPrimaryContainer: Color
    val onPrimaryFixed: Color
    val onPrimaryFixedVariant: Color
    val onSecondary: Color
    val onSecondaryContainer: Color
    val onSecondaryFixed: Color
    val onSecondaryFixedVariant: Color
    val onSurface: Color
    val onSurfaceVariant: Color
    val onTertiary: Color
    val onTertiaryContainer: Color
    val onTertiaryFixed: Color
    val onTertiaryFixedVariant: Color
    val outline: Color
    val outlineVariant: Color
    val primary: Color
    val primaryContainer: Color
    val primaryFixed: Color
    val primaryFixedDim: Color
    val scrim: Color
    val secondary: Color
    val secondaryContainer: Color
    val secondaryFixed: Color
    val secondaryFixedDim: Color
    val surface: Color
    val surfaceBright: Color
    val surfaceContainer: Color
    val surfaceContainerHigh: Color
    val surfaceContainerHighest: Color
    val surfaceContainerLow: Color
    val surfaceContainerLowest: Color
    val surfaceDim: Color
    val surfaceTint: Color
    val surfaceVariant: Color
    val tertiary: Color
    val tertiaryContainer: Color
    val tertiaryFixed: Color
    val tertiaryFixedDim: Color
    val buttonDisabledContainer: Color
    val cardDisabledContainer: Color
    val textFieldDisabledContainer: Color
    val disabledContent: Color
    // [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
    constructor()
}

/**
 * ([Icons.AutoMirrored.Filled.ArrowBack], [Icons.AutoMirrored.Filled.ArrowForward]) to support RTL
 *  layouts natively.
 */
// [Invariant] Bi-directional navigation icons use auto-mirrored variants
object Material3Icons {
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
 * Shape tokens dynamically resolve at render time against the enclosing [MaterialTheme.shapes].
 * 
 *  shapes reflect host corner customizations dynamically. [Anti-Pattern] Do not cache resolved shape
 *  instances across composition boundaries.
 */
// [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
object Material3Shapes {
    val extraSmall: CornerBasedShape
    val small: CornerBasedShape
    val medium: CornerBasedShape
    val large: CornerBasedShape
    val extraLarge: CornerBasedShape
    // [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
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
object Material3Typography {
    val bodyLarge: TextStyle
    val bodyMedium: TextStyle
    val bodySmall: TextStyle
    val displayLarge: TextStyle
    val displayMedium: TextStyle
    val displaySmall: TextStyle
    val headlineLarge: TextStyle
    val headlineMedium: TextStyle
    val headlineSmall: TextStyle
    val labelLarge: TextStyle
    val labelMedium: TextStyle
    val labelSmall: TextStyle
    val titleLarge: TextStyle
    val titleMedium: TextStyle
    val titleSmall: TextStyle
    // [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
    constructor()
}

/**
 * @param trigger Id of the component that opens the dialog when tapped.
 *  @param content Id of the component shown inside the dialog.
 */
fun Modal(trigger: @Composable Function0<Unit>, content: @Composable Function0<Unit>): Unit

/**
 * With `align: stretch`, the default, the children are as tall as the tallest one.
 * 
 *  @param children Ids of the child components, or a template over a list in the data model.
 *  @param justify Placement of the children along the row.
 *  @param align Vertical placement of the children.
 */
fun Row(children: @Composable Function0<Unit>, justify: RowJustify, align: CrossAlign): Unit

enum RowJustify : Enum<RowJustify> {
    val entries: EnumEntries<RowJustify>
}

/**
 * Bind `value` to a path to store it; a value that is not a path is shown and cannot be changed. In a list template a relative path stores each row's own value; an absolute path (including `/global/...`) is shared by all rows.
 * 
 *  @param value The number; bind it to a data-model path to store edits.
 *  @param max Upper end of the range; must be above `min`, or the slider is drawn from 0 to 1.
 *  @param label Text shown above the slider.
 *  @param min Lower end of the range.
 *  @param steps Number of equal divisions the slider snaps to; omit for a continuous slider.
 */
fun Slider(value: JsonElement?, max: Float, label: String?, min: Float, steps: Int?): Unit

/**
 * @param width Width in dp of the space.
 *  @param height Height in dp of the space.
 */
fun Spacer(width: Int, height: Int): Unit

/**
 * @param tabs The tabs, each with a title and the id of the component it shows; at most 200 are
 *    drawn.
 */
fun Tabs(tabs: JsonArray): Unit

/**
 * A link, `<https://...>` or bare http(s) address whose host is a name or a dotted IPv4 address,
 *  with no user name or password and no invalid port, shows that host and opens only after the user
 *  confirms; any other link is shown as its label. A link address ends at its first `)`, and styling
 *  inside a link's label is not applied. Tables, images (alt text), reference links and HTML stay
 *  text.
 * 
 *  @param text The text to show; simple Markdown is styled.
 *  @param variant Size and emphasis of the text.
 */
fun Text(text: String, variant: TextVariant): Unit

/**
 * Bind `value` to a path to store what the user types; a value that is not a path, or no value, is shown read-only. In a list template a relative path stores each row's own value; an absolute path (including `/global/...`) is shared by all rows.
 * 
 *  @param label Label of the field.
 *  @param value The text; bind it to a data-model path to store edits.
 *  @param placeholder Hint shown while the field is empty.
 *  @param variant Kind of text the field takes.
 */
fun TextField(label: String, value: JsonElement?, placeholder: String?, variant: TextFieldVariant): Unit

enum TextFieldVariant : Enum<TextFieldVariant> {
    val entries: EnumEntries<TextFieldVariant>
}

enum TextVariant : Enum<TextVariant> {
    val entries: EnumEntries<TextVariant>
}

/**
 * and obeys the host's theme policy: under `HOST_ONLY` it changes nothing.
 * 
 *  one renderer diagnostic is reported, and the agent gets no error.
 * 
 * 
 *  `weight`, `modifier` and `@accessibility` every component of this catalog declares are ignored
 *  here; put them on the children.
 * 
 *  like a failing [theme].
 * 
 *  component.
 * 
 *  @param theme The theme for the children, in the shape of the `createSurface` theme extension
 *    (`mode`, `colors`, `components`, ...).
 *  @param children Ids of the components drawn under [theme]; `weight` has no effect on a ThemeScope
 *    itself, which adds no layout of its own.
 */
// [Invariant] [theme] is bounded as the `createSurface` theme is (nesting, size, `checkThemeSpec`)
// [Invariant] A [theme] that fails is not applied: the children render under the enclosing theme,
// [Invariant] `motion` in [theme] is ignored; motion stays the surface's.
// [Invariant] Draws no element of its own, so its children are laid out as the parent's own: the
// [Invariant] Nested ThemeScopes merge, the innermost last; a ThemeScope inside 8 others is refused
// [Invariant] A [theme] is checked once per surface, however many template rows hold this
fun ThemeScope(theme: JsonObject, children: @Composable Function0<Unit>): Unit

/**
 * It plays only when the app provides a player and allows the origin of [url]; otherwise a labelled placeholder is drawn.
 * 
 *  @param url Address of the video.
 *  @param posterUrl Address of an image shown before playback where the player supports it.
 */
fun Video(url: String, posterUrl: String?): Unit

/**
 * The app provides one through [LocalVideoRenderer]; the optional `anysdui-compose-media` module has ready-made ones.
 * 
 *  as the policy normalised it. [posterUrl] is null when the poster was refused or absent. [onError]
 *  may be called any number of times. The renderer releases its player when it leaves composition.
 */
// [Invariant] Called only for a URL [LocalMediaSourcePolicy] allows, and [url] is the absolute URL
fun interface VideoRenderer {
    fun Video(url: String, posterUrl: String?, modifier: Modifier, onError: Function1<Throwable?, Unit>): Unit
}

/**
 * Parses [text] as the Markdown subset of RFC-0004 A.7.2 and returns it styled for a `Text`:
 *  emphasis, strong, strikethrough, inline code, inline links, `<https://...>` autolinks and bare
 *  `http(s)://` addresses, headings, bullet, numbered and task lists, quotes, fenced code,
 *  paragraphs and hard breaks. An image shows its alt text; tables, reference links and raw HTML
 *  stay text.
 * 
 *  1024 spans plus styled blocks return the raw text as one plain span.
 * 
 *  `urlHandOffHost` accepts; any other link is its label as plain text. It never opens anything
 *  itself: the callback decides, and gets the destination. That destination comes from the untrusted
 *  text: http or https to any host, and the label may differ from it. Show the address to the user
 *  and ask before opening it, as the basic `Text` does through `openUrl`.
 * 
 *  Colors and heading sizes come from the theme (links primary, quotes `onSurfaceVariant`, fences
 *  `surfaceVariant`, headings the title styles). It reads no surface `CompositionLocal`, so it works
 *  outside any `SduiSurface`.
 * 
 *  With more than one block, every block (heading, item, quote, fence or paragraph) is its own
 *  paragraph, so the returned text has no "\n" where one block ends and the next begins (a blank
 *  line keeps one): the paragraph boundary breaks the line.
 */
// [Invariant] Input over 64 000 characters, brackets, quotes or list nesting over 32, or more than
// [Invariant] A link is clickable only when [onLinkClick] is set and only for a destination
fun rememberMarkdown(text: String, onLinkClick: Function1<String, Unit>?): AnnotatedString

/**
 * Null until loaded, and when the URL is refused or the load fails.
 */
fun rememberMarkdownImage(url: String): ImageBitmap?

```

## L3 — Guardrails
- [Anti-Pattern]: Do not cache resolved color values statically or outside composition.
- [Anti-Pattern]: The check covers the first URL only. The platform player follows redirects and
resolves DNS itself, so a redirect from an allowed origin is not re-checked.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
