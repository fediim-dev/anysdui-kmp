package dev.fediim.anysdui.dokka

import org.jetbrains.dokka.CoreExtensions
import org.jetbrains.dokka.pages.ContentCodeBlock
import org.jetbrains.dokka.pages.ContentCodeInline
import org.jetbrains.dokka.pages.ContentComposite
import org.jetbrains.dokka.pages.ContentNode
import org.jetbrains.dokka.pages.ContentText
import org.jetbrains.dokka.pages.RootPageNode
import org.jetbrains.dokka.plugability.DokkaPlugin
import org.jetbrains.dokka.plugability.DokkaPluginApiPreview
import org.jetbrains.dokka.plugability.PluginApiPreviewAcknowledgement
import org.jetbrains.dokka.transformers.pages.PageTransformer

/**
 * Registers [AiDocMarkersTransformer], so the ai-doc tag markers stay in KDoc source but are absent
 * from the generated API reference.
 */
class AiDocMarkersPlugin : DokkaPlugin() {
    val aiDocMarkersTransformer by extending {
        CoreExtensions.pageTransformer with AiDocMarkersTransformer
    }

    @DokkaPluginApiPreview
    override fun pluginApiPreviewAcknowledgement() = PluginApiPreviewAcknowledgement
}

/**
 * Removes every ai-doc tag marker from the prose text of each page. Dokka renders an unresolved
 * `[Invariant]`-style link as plain text merged into its paragraph's text, so a node reading
 * `…draws. Invariant Never…` becomes `…draws. Never…`. Text inside code blocks and inline code is
 * left unchanged.
 */
object AiDocMarkersTransformer : PageTransformer {
    override fun invoke(input: RootPageNode): RootPageNode =
        input.transformContentPagesTree { page ->
            page.modified(content = stripMarkers(page.content))
        }

    private fun stripMarkers(node: ContentNode): ContentNode =
        when (node) {
            is ContentCodeBlock,
            is ContentCodeInline -> node
            is ContentText -> {
                val stripped = stripAiDocMarkers(node.text)
                if (stripped == node.text) node else node.copy(text = stripped)
            }
            is ContentComposite -> node.transformChildren(::stripMarkers)
            else -> node
        }
}

/**
 * Returns [text] without any whole-word ai-doc KDoc tag marker (`Invariant`, `Recipe`,
 * `SideEffects`, `Anti-Pattern`) or the whitespace after it. Main-source KDoc never uses these
 * words unbracketed as prose.
 */
fun stripAiDocMarkers(text: String): String = AI_DOC_MARKER.replace(text, "")

private val AI_DOC_MARKER = Regex("""\b(?:Invariant|Recipe|SideEffects|Anti-Pattern)\b\s*""")
