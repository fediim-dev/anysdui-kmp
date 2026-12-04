# Module Context: anysdui-compose-basic
A2UI v1.0 basic catalog.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
fun dev.fediim.anysdui.compose.basic.AudioPlayer — An audio player. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Media.kt:52-71)
interface dev.fediim.anysdui.compose.basic.AudioPlayerRenderer — Plays the `AudioPlayer` component's media. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/MediaHooks.kt:32-40)
object dev.fediim.anysdui.compose.basic.BasicCatalog — Catalog identity of the A2UI v1.0 basic catalog, rendered in Material 3 style. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:12)
fun dev.fediim.anysdui.compose.basic.Button — A button that runs its action when tapped. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Inputs.kt:74-115)
enum dev.fediim.anysdui.compose.basic.ButtonVariant — Visual weight of a Button. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:129-136)
fun dev.fediim.anysdui.compose.basic.Card — A Material 3 card around one child. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Layout.kt:309-322)
fun dev.fediim.anysdui.compose.basic.CheckBox — A check box with a label. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Inputs.kt:259-262)
enum dev.fediim.anysdui.compose.basic.ChoiceDisplayStyle — How a ChoicePicker draws its options. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:159-164)
fun dev.fediim.anysdui.compose.basic.ChoicePicker — A group of options to choose from. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Choices.kt:87-89)
enum dev.fediim.anysdui.compose.basic.ChoiceVariant — How many options a ChoicePicker lets the user select. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:151-156)
fun dev.fediim.anysdui.compose.basic.Column — Lays its children out in a vertical line. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Layout.kt:204-223)
enum dev.fediim.anysdui.compose.basic.ColumnAlign — Horizontal placement of a Column's children. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:101-110)
enum dev.fediim.anysdui.compose.basic.ColumnJustify — Main-axis placement of a Column's children. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:71-86)
enum dev.fediim.anysdui.compose.basic.CrossAlign — Cross-axis placement of a Row's or List's children. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:89-98)
fun dev.fediim.anysdui.compose.basic.DateTimeInput — A field that shows a date, a time or both, with a button that opens a picker for what is enabled. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/DateTime.kt:197-199)
fun dev.fediim.anysdui.compose.basic.Divider — A thin line that separates content. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Layout.kt:331-336)
enum dev.fediim.anysdui.compose.basic.DividerAxis — Orientation of a Divider line. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:121-126)
fun dev.fediim.anysdui.compose.basic.Icon — A 24 dp icon: one of the named icons, or a custom shape given as SVG path data on a 24×24 grid. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Display.kt:177-179)
fun dev.fediim.anysdui.compose.basic.Image — An image from an https URL. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Display.kt:82-108)
enum dev.fediim.anysdui.compose.basic.ImageFit — How an image fills its box, as CSS `object-fit`. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:23-34)
class dev.fediim.anysdui.compose.basic.ImageSourcePolicy — Which image addresses the basic catalog's `Image` may load (RFC-0004 A.7.4). (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/ImageLoading.kt:53)
enum dev.fediim.anysdui.compose.basic.ImageVariant — Size and shape preset of an image. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:37-50)
fun dev.fediim.anysdui.compose.basic.List — A scrolling list of children, usually a template over a list in the data model. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Layout.kt:258-299)
enum dev.fediim.anysdui.compose.basic.ListDirection — Direction a List lays its children out in. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:113-118)
object dev.fediim.anysdui.compose.basic.LocalAudioPlayerRenderer — The [AudioPlayerRenderer] `AudioPlayer` plays through; null (the default) draws a labelled placeholder. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/MediaHooks.kt:51-54)
object dev.fediim.anysdui.compose.basic.LocalImageHttpClient — Test seam only: the client images are fetched with; null means [imageHttpClient]. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/ImageLoading.kt:77-79)
object dev.fediim.anysdui.compose.basic.LocalImageSourcePolicy — The [ImageSourcePolicy] `Image` components below it load under. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/ImageLoading.kt:64-67)
object dev.fediim.anysdui.compose.basic.LocalMediaSourcePolicy — The origins media may be played from, checked like [LocalImageSourcePolicy] but separate from it: allowing an image origin does not allow streaming from it. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/MediaHooks.kt:63-66)
object dev.fediim.anysdui.compose.basic.LocalVideoRenderer — The [VideoRenderer] `Video` plays through; null (the default) draws a labelled placeholder. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/MediaHooks.kt:43-45)
fun dev.fediim.anysdui.compose.basic.Modal — Shows its trigger; tapping the trigger opens the content in a dialog. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Layout.kt:417-452)
fun dev.fediim.anysdui.compose.basic.Row — Lays its children out in a horizontal line. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Layout.kt:152-171)
enum dev.fediim.anysdui.compose.basic.RowJustify — Main-axis placement of a Row's children. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:53-68)
fun dev.fediim.anysdui.compose.basic.Slider — A slider for a number in a range. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Inputs.kt:350-352)
fun dev.fediim.anysdui.compose.basic.Tabs — A row of tab titles above the selected tab's child; the first tab starts selected. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Layout.kt:366-368)
fun dev.fediim.anysdui.compose.basic.Text — Text with a Markdown subset: emphasis, strong, strikethrough, inline code, links, headings, bullet, numbered and task lists, quotes, fenced code, paragraphs and line breaks. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Display.kt:51-66)
fun dev.fediim.anysdui.compose.basic.TextField — A text field. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Inputs.kt:213-216)
enum dev.fediim.anysdui.compose.basic.TextFieldVariant — Kind of text a TextField takes. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:139-148)
enum dev.fediim.anysdui.compose.basic.TextVariant — Text size and emphasis. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/BasicCatalog.kt:15-20)
fun dev.fediim.anysdui.compose.basic.Video — A video player. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Media.kt:20-40)
interface dev.fediim.anysdui.compose.basic.VideoRenderer — Plays the `Video` component's media. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/MediaHooks.kt:19-22)
fun dev.fediim.anysdui.compose.basic.rememberMarkdown — Parses [text] as the Markdown subset of RFC-0004 A.7.2 and returns it styled for a `Text`: emphasis, strong, strikethrough, inline code, inline links, `<https://...>` autolinks and bare `http(s)://` addresses, headings, bullet, numbered and task lists, quotes, fenced code, paragraphs and hard… (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/Markdown.kt:256-277)
fun dev.fediim.anysdui.compose.basic.rememberMarkdownImage — The Markdown image rule for [url]: on JVM and Android any public https URL, without reading [LocalImageSourcePolicy]; on iOS, JS and WasmJs only under that policy. (anysdui-compose-basic/src/commonMain/kotlin/dev/fediim/anysdui/compose/basic/ImageLoading.kt:532)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.basic

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.AnnotatedString
import io.ktor.client.HttpClient
import kotlin.enums.EnumEntries
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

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
 * (`BasicCatalogSchemaTest`); do not add a property upstream does not declare.
 */
// [Invariant] The id is upstream's URL verbatim, and every component schema equals upstream's
object BasicCatalog {
    // [Invariant] The id is upstream's URL verbatim, and every component schema equals upstream's
    constructor()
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
- [Anti-Pattern]: The check covers the first URL only. The platform player follows redirects and
resolves DNS itself, so a redirect from an allowed origin is not re-checked.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
