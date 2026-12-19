package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers

/** #1639: paragraph styles on headings and items must not add an empty line between blocks. */
class MarkdownLayoutTest {

    private fun lineCount(markdown: String): Int {
        var lines = -1
        val scene =
            ImageComposeScene(400, 400, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme {
                    M3Text(rememberMarkdown(markdown), onTextLayout = { lines = it.lineCount })
                }
            }
        try {
            scene.render(0)
        } finally {
            scene.close()
        }
        return lines
    }

    @Test
    fun blocksTakeOneLineEach() {
        assertEquals(2, lineCount("- a\n- b"))
        assertEquals(2, lineCount("# h\nbody"))
        assertEquals(1, lineCount("a"))
        assertEquals(3, lineCount("a\n\n- b"))
        assertEquals(4, lineCount("- a\nb\n\nc"))
    }
}
