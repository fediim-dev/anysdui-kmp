package dev.fediim.anysdui.compose.markdown

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.asAwtTransferable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import java.awt.datatransfer.DataFlavor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #1640: the fixture draws every element through the host composable and exposes it to semantics.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class MarkdownRenderTest {

    private val fixture: String =
        checkNotNull(MarkdownRenderTest::class.java.getResource("/gfm-fixture.md")).readText()

    private class RecordingClipboard : Clipboard {
        val entries = mutableListOf<ClipEntry?>()

        override suspend fun getClipEntry(): ClipEntry? = entries.lastOrNull()

        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            entries += clipEntry
        }
    }

    private fun hasKey(key: androidx.compose.ui.semantics.SemanticsPropertyKey<*>) =
        SemanticsMatcher.keyIsDefined(key)

    @Test
    fun everyHeadingIsAHeadingNode() = runComposeUiTest {
        setContent { MaterialTheme { Markdown(fixture) } }
        // Six ATX headings and two setext ones.
        onAllNodes(hasKey(SemanticsProperties.Heading)).assertCountEquals(8)
    }

    @Test
    fun taskItemsAreCheckboxesWithAStateAndNoClickAction() = runComposeUiTest {
        setContent { MaterialTheme { Markdown(fixture) } }
        val nodes = onAllNodes(hasKey(SemanticsProperties.ToggleableState)).fetchSemanticsNodes()
        val states = nodes.map { it.config.getOrNull(SemanticsProperties.ToggleableState) }
        assertTrue(ToggleableState.On in states, "$states")
        assertTrue(ToggleableState.Off in states, "$states")
        assertTrue(nodes.all { it.config.getOrNull(SemanticsActions.OnClick) == null })
    }

    @Test
    fun codeBlocksShowTheirLabelAndACopyButton() = runComposeUiTest {
        setContent { MaterialTheme { Markdown(fixture) } }
        onNodeWithText("kotlin").assertExists()
        onNodeWithText("Mermaid").assertExists()
        // The kotlin, the indented and the mermaid block each have one.
        onAllNodesWithText("Copy").assertCountEquals(3)
    }

    @Test
    fun copyPutsExactlyOnePlainTextEntryOnTheClipboard() = runComposeUiTest {
        val clipboard = RecordingClipboard()
        setContent {
            CompositionLocalProvider(LocalClipboard provides clipboard) {
                MaterialTheme { Markdown(fixture) }
            }
        }
        onAllNodesWithText("Copy")[0].performClick()
        waitForIdle()
        val entry = clipboard.entries.single()
        val copied = entry!!.asAwtTransferable!!.getTransferData(DataFlavor.stringFlavor) as String
        assertEquals("val x = 1", copied)
    }

    @Test
    fun everyTableCellIsATextNode() = runComposeUiTest {
        setContent { MaterialTheme { Markdown(fixture) } }
        val table = parseMarkdownDocument(fixture).blocks.filterIsInstance<MdBlock.Table>().single()
        val cells = table.header + table.rows.flatten()
        assertEquals(9, cells.size)
        for (cell in cells) {
            onAllNodesWithText(cell.joinToString("") { it.text }).assertCountEquals(1)
        }
    }

    @Test
    fun anOrderedListDrawsItsNumbers() = runComposeUiTest {
        setContent { MaterialTheme { Markdown(fixture) } }
        onNodeWithText("3.").assertExists()
        onNodeWithText("4.").assertExists()
    }

    @Test
    fun invisibleCharactersInCodeAreShownTheSameWhenDrawnAndCopied() = runComposeUiTest {
        val clipboard = RecordingClipboard()
        val hidden = 0x202E.toChar()
        setContent {
            CompositionLocalProvider(LocalClipboard provides clipboard) {
                MaterialTheme { Markdown("```\na" + hidden + "b\n```") }
            }
        }
        onNodeWithText("a<U+202E>b").assertExists()
        onAllNodesWithText("Copy")[0].performClick()
        waitForIdle()
        val copied =
            clipboard.entries
                .single()!!
                .asAwtTransferable!!
                .getTransferData(DataFlavor.stringFlavor)
        assertEquals("a<U+202E>b", copied)
        assertEquals("a<U+202E>b", showInvisibleCharacters("a" + hidden + "b"))
    }

    @Test
    fun bidiMarksAndTagCharactersAreShownAndOtherPairsAreKept() {
        for (mark in listOf(0x200E, 0x200F, 0x061C)) {
            val hex = mark.toString(16).uppercase().padStart(4, '0')
            assertEquals("a<U+$hex>b", showInvisibleCharacters("a" + mark.toChar() + "b"))
        }
        // U+E0041 (TAG LATIN CAPITAL LETTER A) is the surrogate pair DB40 DC41.
        val tag = "" + 0xDB40.toChar() + 0xDC41.toChar()
        assertEquals("a<U+E0041>b", showInvisibleCharacters("a" + tag + "b"))
        // U+1F600 is an ordinary pair (D83D DE00) and stays as written.
        val emoji = "" + 0xD83D.toChar() + 0xDE00.toChar()
        assertEquals("a" + emoji + "b", showInvisibleCharacters("a" + emoji + "b"))
    }

    @Test
    fun codeBlocksAndTheTableScrollHorizontally() = runComposeUiTest {
        setContent { MaterialTheme { Markdown(fixture) } }
        // Three code boxes, the math box and the table.
        val scrolling =
            onAllNodes(hasKey(SemanticsProperties.HorizontalScrollAxisRange), true)
                .fetchSemanticsNodes()
        assertEquals(5, scrolling.size)
    }
}
