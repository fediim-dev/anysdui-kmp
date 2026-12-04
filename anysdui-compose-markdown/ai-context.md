# Module Context: anysdui-compose-markdown
Opt-in GFM Markdown catalog.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
object dev.fediim.anysdui.compose.markdown.ComposeMarkdownCatalog — Catalog metadata for the opt-in Markdown catalog. (anysdui-compose-markdown/src/commonMain/kotlin/dev/fediim/anysdui/compose/markdown/Markdown.kt:37)
object dev.fediim.anysdui.compose.markdown.LocalMarkdownImageLoading — The host's consent for the `loadImages` property of the Markdown component, which text from an agent sets. (anysdui-compose-markdown/src/commonMain/kotlin/dev/fediim/anysdui/compose/markdown/Markdown.kt:52-54)
fun dev.fediim.anysdui.compose.markdown.Markdown — Draws [text] as GitHub-flavoured Markdown: headings, bullet, numbered and task lists, quotes, fenced and indented code, tables, rules, emphasis, strikethrough, code spans and links. (anysdui-compose-markdown/src/commonMain/kotlin/dev/fediim/anysdui/compose/markdown/Markdown.kt:115-124)
fun dev.fediim.anysdui.compose.markdown.MarkdownComponent — Long-form Markdown text: headings, bullet, numbered and task lists, quotes, fenced code, tables, emphasis, strikethrough and links. (anysdui-compose-markdown/src/commonMain/kotlin/dev/fediim/anysdui/compose/markdown/Markdown.kt:155-171)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.markdown

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.ui.Modifier

/**
 * limits agents must keep; input over a limit is shown as plain text rather than refused.
 */
// [Invariant] The `instructions` text, in this module's `catalog-instructions.md`, states the
object ComposeMarkdownCatalog {
    // [Invariant] The `instructions` text, in this module's `catalog-instructions.md`, states the
    constructor()
}

/**
 * The component loads images only when the property is true and this is true, so an agent cannot turn image fetching on alone. Provide `true` around a surface to allow it. The image URL can carry agent-chosen data, including data-model values, to any public host on Android and Desktop, so consent only for agents you trust with that.
 */
val LocalMarkdownImageLoading: ProvidableCompositionLocal<Boolean>

/**
 * Mermaid diagrams and math are shown as code, and raw HTML, reference links and link definitions
 *  as text. Fenced code has a Copy button, and fenced code in a known language is highlighted in
 *  Material 3 theme colours. Input over 64,000 characters, nested deeper than 32 levels, or with
 *  more than 2,000 blocks is shown as plain text.
 * 
 *  Images are shown as their alt text unless [loadImages] is true. With it, up to 20 images per text
 *  are loaded outside tables (an image in a table cell stays its alt text): from any public https
 *  URL on Android and Desktop, and on iOS and Web from whatever `LocalImageSourcePolicy` allows, as
 *  for `Image` (a Web redirect is always refused, and the image host must send CORS headers). An
 *  image is limited to 10 MB and 4096 px, and is drawn no wider than the layout. Each fetch is
 *  visible to the image host, so it learns that the text was shown. The image URL can carry data
 *  chosen by whoever wrote the text, including data-model values, to any public host on Android and
 *  Desktop, so enable it only for text from authors you trust with that.
 * 
 *  A link is clickable only when [onLinkClick] is set and only for an http or https destination with
 *  a host `urlHandOffHost` accepts; any other link is its label as plain text. It never opens
 *  anything itself: [onLinkClick] gets the destination, which comes from untrusted text, and
 *  decides. Show the address and ask before opening it.
 * 
 *  Text of up to 8,000 characters is parsed during composition; longer text is parsed in the
 *  background and the previous content stays until it is ready. Each block recomposes only when it
 *  changes. It reads the Material 3 theme and no surface `CompositionLocal`, so it works outside a
 *  `SduiSurface`.
 */
fun Markdown(text: String, modifier: Modifier, loadImages: Boolean, onLinkClick: Function1<String, Unit>?): Unit

/**
 * A link opens only after the user confirms its host; only http and https links are tappable.
 *  Mermaid diagrams and math are shown as code, and raw HTML as written. Images are shown as their
 *  alt text unless [loadImages] is true and the host also allows it with
 *  [LocalMarkdownImageLoading]; then up to 20 images per text are loaded, each fetch visible to the
 *  image host. Any public https URL works on Android and Desktop; on iOS and Web only origins
 *  `LocalImageSourcePolicy` allows. Input over 64,000 characters, nested deeper than 32 levels, or
 *  with more than 2,000 blocks is shown as plain text.
 * 
 *  @param text The Markdown source.
 *  @param loadImages Whether to load the text's images; the host must also provide
 *    [LocalMarkdownImageLoading] as true.
 *  @param modifier Layout and styling modifiers to apply to the text.
 */
fun MarkdownComponent(text: String, loadImages: Boolean, modifier: Modifier): Unit

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
