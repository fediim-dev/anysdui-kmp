package dev.fediim.anysdui.compose.markdown

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** #1640: text over 8,000 characters is parsed in the background and never blocks a frame. */
@OptIn(ExperimentalTestApi::class)
class MarkdownAsyncTest {

    private val hasText = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)

    private fun long(marker: String) = marker + " " + "word ".repeat(1_800)

    @Test
    fun theFirstFrameOfALongTextHasNoTextNode() = runComposeUiTest {
        assertTrue(long("first").length > ASYNC_PARSE_CHARS)
        mainClock.autoAdvance = false
        // No frame is advanced: the background parse may be done by then, and a frame shows it.
        setContent { MaterialTheme { Markdown(long("first")) } }
        onAllNodes(hasText).assertCountEquals(0)

        mainClock.autoAdvance = true
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun switchingToAnotherShortTextShowsItInTheNextFrame() = runComposeUiTest {
        var text by mutableStateOf("short A")
        setContent { MaterialTheme { Markdown(text) } }
        waitForIdle()

        mainClock.autoAdvance = false
        text = "short B"
        mainClock.advanceTimeByFrame()
        onAllNodesWithText("short B").assertCountEquals(1)
        onAllNodesWithText("short A").assertCountEquals(0)
    }

    @Test
    fun switchingToALongTextKeepsTheShortOneUntilItIsParsed() = runComposeUiTest {
        var text by mutableStateOf("short A")
        setContent { MaterialTheme { Markdown(text) } }
        waitForIdle()
        onAllNodesWithText("short A").assertCountEquals(1)

        mainClock.autoAdvance = false
        text = long("second")
        mainClock.advanceTimeByFrame()
        onAllNodesWithText("short A").assertCountEquals(1)

        mainClock.autoAdvance = true
        waitUntil(timeoutMillis = 10_000) {
            onAllNodesWithText("short A").fetchSemanticsNodes().isEmpty()
        }
        onAllNodes(hasText).assertCountEquals(1)
    }
}
