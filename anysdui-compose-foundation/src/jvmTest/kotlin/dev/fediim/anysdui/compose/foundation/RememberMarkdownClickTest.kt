package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers

/** #1635: a click on a `rememberMarkdown` link calls the callback with the destination. */
class RememberMarkdownClickTest {

    private fun ImageComposeScene.nodes(): List<SemanticsNode> = semanticsOwners.flatMap {
        it.getAllSemanticsNodes(mergingEnabled = false)
    }

    private fun ImageComposeScene.settle(frame: Int) {
        render(frame * 16_000_000L)
        render(frame * 16_000_000L + 8_000_000L)
    }

    private fun ImageComposeScene.pointerClick(at: Offset) {
        sendPointerEvent(PointerEventType.Move, at)
        sendPointerEvent(PointerEventType.Press, at)
        settle(1)
        sendPointerEvent(PointerEventType.Release, at)
        settle(2)
    }

    private fun click(onLinkClick: ((String) -> Unit)?, check: (List<SemanticsNode>) -> Unit) {
        val scene =
            ImageComposeScene(400, 300, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme {
                    M3Text(rememberMarkdown("[go](https://a.example/p)", onLinkClick))
                }
            }
        try {
            scene.render(0)
            val text =
                scene.nodes().single { it.config.getOrNull(SemanticsProperties.Text) != null }
            scene.pointerClick(text.boundsInRoot.center)
            check(scene.nodes())
        } finally {
            scene.close()
        }
    }

    @Test
    fun aClickCallsTheCallbackWithTheDestination() {
        val seen = mutableListOf<String>()
        click({ seen += it }) { nodes ->
            assertTrue(nodes.any { it.config.getOrNull(SemanticsActions.OnClick) != null })
        }
        assertEquals(listOf("https://a.example/p"), seen)
    }

    @Test
    fun withoutACallbackAClickDoesNothingAndNothingIsClickable() {
        click(null) { nodes ->
            assertTrue(nodes.none { it.config.getOrNull(SemanticsActions.OnClick) != null })
        }
    }
}
