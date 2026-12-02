package dev.fediim.anysdui.compose.markdown

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.style.TextDecoration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #1640: a link is clickable only with a callback, only for an accepted destination. */
@OptIn(ExperimentalTestApi::class)
class MarkdownLinkTest {

    private val hasText = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)

    private fun SemanticsNode.strings(): List<AnnotatedString> =
        config.getOrNull(SemanticsProperties.Text).orEmpty()

    private fun androidx.compose.ui.test.ComposeUiTest.shown(): List<AnnotatedString> =
        onAllNodes(hasText, useUnmergedTree = true).fetchSemanticsNodes().flatMap { it.strings() }

    @Test
    fun withNoCallbackALinkIsPlainText() = runComposeUiTest {
        setContent {
            MaterialTheme { Markdown("See [pricing](https://example.com/pricing) today") }
        }
        val text = shown().single { it.text == "See pricing today" }
        assertTrue(text.getLinkAnnotations(0, text.length).isEmpty())
        assertTrue(text.spanStyles.none { it.item.textDecoration == TextDecoration.Underline })
        assertTrue(
            onAllNodes(hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun withACallbackAClickPassesTheDestinationAndEveryLinkIsClickable() = runComposeUiTest {
        val clicked = mutableListOf<String>()
        setContent {
            MaterialTheme {
                Markdown("See [pricing](https://example.com/pricing) today") { clicked += it }
            }
        }
        val text = shown().single { it.text == "See pricing today" }
        val links = text.getLinkAnnotations(0, text.length)
        assertEquals(1, links.size)
        assertTrue(links.all { it.item is LinkAnnotation.Clickable })

        onAllNodes(hasClickAction(), useUnmergedTree = true)[0].performClick()
        waitForIdle()
        assertEquals(listOf("https://example.com/pricing"), clicked)
    }

    @Test
    fun refusedDestinationsAndReferenceLinksGetNoAnnotation() = runComposeUiTest {
        val markdown =
            "[a](javascript:alert(1)) [b](/relative) www.example.com [c][r1]\n\n[r1]: https://x.example"
        setContent { MaterialTheme { Markdown(markdown) {} } }
        for (text in shown()) {
            assertTrue(text.getLinkAnnotations(0, text.length).isEmpty(), text.text)
        }
        assertTrue(
            onAllNodes(hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        )
    }
}
