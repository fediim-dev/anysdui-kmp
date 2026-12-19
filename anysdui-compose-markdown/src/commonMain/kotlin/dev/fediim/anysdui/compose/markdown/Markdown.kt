package dev.fediim.anysdui.compose.markdown

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.annotations.SduiCatalog
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.LocalComponentId
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.openUrlFromLink
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Catalog metadata for the opt-in Markdown catalog.
 *
 * [Invariant] The `instructions` text, in this module's `catalog-instructions.md`, states the
 * limits agents must keep; input over a limit is shown as plain text rather than refused.
 */
@SduiCatalog(
    catalogId = "urn:anysdui:compose-markdown:1.0.0",
    title = "Markdown",
    description = "Long-form Markdown text: headings, lists, quotes, code, tables and links.",
)
object ComposeMarkdownCatalog

/**
 * Test-only seam: when set, [Block] calls it with its index on every composition, so a test can
 * count which blocks recompose.
 */
internal val LocalMarkdownBlockObserver = staticCompositionLocalOf<((Int) -> Unit)?> { null }

/**
 * The host's consent for the `loadImages` property of the Markdown component, which text from an
 * agent sets. The component loads images only when the property is true and this is true, so an
 * agent cannot turn image fetching on alone. Provide `true` around a surface to allow it. The image
 * URL can carry agent-chosen data, including data-model values, to any public host on Android and
 * Desktop, so consent only for agents you trust with that.
 */
val LocalMarkdownImageLoading: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf {
    false
}

private val EMPTY_DOCUMENT = MarkdownDocument(emptyList())

/** The last document [rememberMarkdownDocument] returned, kept across texts. */
private class LastDocument(var value: MarkdownDocument = EMPTY_DOCUMENT)

/**
 * Parses [text] for the current composition.
 *
 * A text of at most [ASYNC_PARSE_CHARS] characters is parsed synchronously, once per text. A longer
 * one is parsed on `Dispatchers.Default`, and until that finishes this returns the last document it
 * returned (empty on first load). A new text cancels the parse in flight.
 *
 * [Invariant] Never throws; see [parseMarkdownDocument] for the bounds.
 */
@Composable
internal fun rememberMarkdownDocument(text: String): MarkdownDocument {
    val last = remember { LastDocument() }
    if (text.length <= ASYNC_PARSE_CHARS) {
        return remember(text) { parseMarkdownDocument(text) }.also { last.value = it }
    }
    var parsed by remember(text) { mutableStateOf<MarkdownDocument?>(null) }
    LaunchedEffect(text) {
        parsed =
            withContext(Dispatchers.Default) {
                parseMarkdownDocument(text, isActive = { isActive })
            }
    }
    return (parsed ?: last.value).also { last.value = it }
}

/**
 * Draws [text] as GitHub-flavoured Markdown: headings, bullet, numbered and task lists, quotes,
 * fenced and indented code, tables, rules, emphasis, strikethrough, code spans and links.
 *
 * Mermaid diagrams and math are shown as code, and raw HTML, reference links and link definitions
 * as text. Fenced code has a Copy button, and fenced code in a known language is highlighted in
 * Material 3 theme colours. Input over 64,000 characters, nested deeper than 32 levels, or with
 * more than 2,000 blocks is shown as plain text.
 *
 * Images are shown as their alt text unless [loadImages] is true. With it, up to 20 images per text
 * are loaded outside tables (an image in a table cell stays its alt text): from any public https
 * URL on Android and Desktop, and on iOS and Web from whatever `LocalImageSourcePolicy` allows, as
 * for `Image` (a Web redirect is always refused, and the image host must send CORS headers). An
 * image is limited to 10 MB and 4096 px, and is drawn no wider than the layout. Each fetch is
 * visible to the image host, so it learns that the text was shown. The image URL can carry data
 * chosen by whoever wrote the text, including data-model values, to any public host on Android and
 * Desktop, so enable it only for text from authors you trust with that.
 *
 * A link is clickable only when [onLinkClick] is set and only for an http or https destination with
 * a host `urlHandOffHost` accepts; any other link is its label as plain text. It never opens
 * anything itself: [onLinkClick] gets the destination, which comes from untrusted text, and
 * decides. Show the address and ask before opening it.
 *
 * Text of up to 8,000 characters is parsed during composition; longer text is parsed in the
 * background and the previous content stays until it is ready. Each block recomposes only when it
 * changes. It reads the Material 3 theme and no surface `CompositionLocal`, so it works outside a
 * `SduiSurface`.
 */
@Composable
fun Markdown(
    text: String,
    modifier: Modifier = Modifier,
    loadImages: Boolean = false,
    onLinkClick: ((String) -> Unit)? = null,
) {
    CompositionLocalProvider(LocalLoadMarkdownImages provides loadImages) {
        MarkdownContent(rememberMarkdownDocument(text), modifier, onLinkClick)
    }
}

/**
 * Long-form Markdown text: headings, bullet, numbered and task lists, quotes, fenced code, tables,
 * emphasis, strikethrough and links.
 *
 * A link opens only after the user confirms its host; only http and https links are tappable.
 * Mermaid diagrams and math are shown as code, and raw HTML as written. Images are shown as their
 * alt text unless [loadImages] is true and the host also allows it with
 * [LocalMarkdownImageLoading]; then up to 20 images per text are loaded, each fetch visible to the
 * image host. Any public https URL works on Android and Desktop; on iOS and Web only origins
 * `LocalImageSourcePolicy` allows. Input over 64,000 characters, nested deeper than 32 levels, or
 * with more than 2,000 blocks is shown as plain text.
 *
 * @param text The Markdown source.
 * @param loadImages Whether to load the text's images; the host must also provide
 *   [LocalMarkdownImageLoading] as true.
 * @param modifier Layout and styling modifiers to apply to the text.
 */
@SduiExample(
    name = "markdown-release-notes",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "notes"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "notes", "components": [
    {"id": "root", "component": "Markdown", "text": "# Release 2.1\n\nWhat changed:\n\n- **Faster** sync\n- [x] Dark mode\n- [ ] Offline mode\n\n> Upgrade before Friday.\n\n```kotlin\nval version = 2\n```\n\n| Plan | Seats |\n| :-- | --: |\n| Team | 10 |\n\nFull notes: [changelog](https://example.com/changelog)"}
  ]}}
]""",
)
@SduiComponent(name = "Markdown")
@SduiRole(SduiSemanticRole.DISPLAY, "markdown")
@Composable
fun MarkdownComponent(
    text: String,
    @SduiDefault("false") loadImages: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val scope = LocalRenderScope.current
    val id = LocalComponentId.current
    // Read at click time, so a new scope or node does not rebuild the text.
    val current by rememberUpdatedState(scope to id)
    @OptIn(AnysduiInternalApi::class)
    val onLinkClick: (String) -> Unit = { destination ->
        val (renderScope, componentId) = current
        val node = componentId?.let { renderScope?.state?.components?.get(it) }
        if (renderScope != null && node != null) renderScope.openUrlFromLink(node, destination)
    }
    Markdown(text, modifier, loadImages && LocalMarkdownImageLoading.current, onLinkClick)
}
