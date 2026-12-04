package dev.fediim.anysdui.compose.markdown

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** #1640: a change to the last block recomposes that block and no other. */
@OptIn(ExperimentalTestApi::class)
class MarkdownRecompositionTest {

    private fun paragraphs(count: Int) = List(count) { "paragraph $it" }.joinToString("\n\n")

    @Test
    fun appendingToTheLastParagraphRecomposesOnlyThatBlock() = runComposeUiTest {
        var text by mutableStateOf(paragraphs(50))
        val counts = IntArray(60)
        setContent {
            CompositionLocalProvider(LocalMarkdownBlockObserver provides { counts[it]++ }) {
                MaterialTheme { Markdown(text) }
            }
        }
        waitForIdle()
        val before = counts.copyOf()
        assertEquals(List(50) { 1 }, before.take(50))

        text += " more"
        waitForIdle()

        for (index in 0 until 49) assertEquals(before[index], counts[index], "block $index")
        assertEquals(before[49] + 1, counts[49], "block 49")
    }

    @Test
    fun addingAParagraphComposesOnlyTheNewBlock() = runComposeUiTest {
        var text by mutableStateOf(paragraphs(50))
        val counts = IntArray(60)
        setContent {
            CompositionLocalProvider(LocalMarkdownBlockObserver provides { counts[it]++ }) {
                MaterialTheme { Markdown(text) }
            }
        }
        waitForIdle()
        val before = counts.copyOf()

        text += "\n\nparagraph 50"
        waitForIdle()

        for (index in 0 until 50) assertEquals(before[index], counts[index], "block $index")
        assertEquals(1, counts[50])
    }
}
