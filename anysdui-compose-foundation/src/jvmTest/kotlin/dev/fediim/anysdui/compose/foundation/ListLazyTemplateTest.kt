package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** A basic `List` with a template child composes only the rows in view. */
@OptIn(ExperimentalTestApi::class)
class ListLazyTemplateTest {

    private val listHeight = 200
    private val listWidth = 300

    private fun host(components: String, rows: Int): SurfaceHost {
        val host = SurfaceHost()
        host.apply(
            CreateSurface(
                "s",
                components = Json.parseToJsonElement(components).jsonArray.map { it.jsonObject },
                dataModel =
                    buildJsonObject {
                        put(
                            "items",
                            kotlinx.serialization.json.JsonArray(
                                List(rows) {
                                    buildJsonObject { put("name", "item $it") }
                                }
                            ),
                        )
                    },
            )
        )
        return host
    }

    private fun androidx.compose.ui.test.ComposeUiTest.show(host: SurfaceHost) {
        setContent {
            Box(Modifier.height(listHeight.dp).width(listWidth.dp)) {
                SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
            }
        }
        waitForIdle()
    }

    private fun list(direction: String) =
        """[
          {"id": "root", "component": "List", "direction": "$direction",
           "children": {"componentId": "row", "path": "/items"}},
          {"id": "row", "component": "Text", "text": {"@path": "name"}}
        ]"""

    private fun checkOnlyVisibleRows(direction: String) = runComposeUiTest {
        show(host(list(direction), 1000))
        val rows = onAllNodesWithText("item ", substring = true)
        val nodes = rows.fetchSemanticsNodes()
        val extent =
            nodes.first().boundsInRoot.let {
                if (direction == "horizontal") it.width else it.height
            }
        val viewport = (if (direction == "horizontal") listWidth else listHeight).toFloat()
        // dp equals px at density 1 in this test host
        assertTrue(
            nodes.size <= ceil(viewport / extent).toInt() + 1,
            "${nodes.size} rows composed, row extent $extent",
        )
        onNodeWithText("item 999").assertDoesNotExist()
        // control: the lazy list has a scroll-to-index action and reaches the last row
        onNode(hasScrollToIndexAction()).performScrollToIndex(999)
        onNodeWithText("item 999").assertExists()
    }

    @Test fun aVerticalListComposesOnlyTheRowsInView() = checkOnlyVisibleRows("vertical")

    @Test fun aHorizontalListComposesOnlyTheRowsInView() = checkOnlyVisibleRows("horizontal")

    @Test
    fun aRowButtonIsAsWideAsTheList() = runComposeUiTest {
        val components =
            """[
              {"id": "root", "component": "Column", "children": ["list"]},
              {"id": "list", "component": "List",
               "children": {"componentId": "row", "path": "/items"}},
              {"id": "row", "component": "Button", "child": "label",
               "action": {"event": {"name": "go"}}},
              {"id": "label", "component": "Text", "text": {"@path": "name"}}
            ]"""
        show(host(components, 5))
        val listWidthPx = onNode(hasScrollToIndexAction()).fetchSemanticsNode().boundsInRoot.width
        val button =
            onAllNodes(hasText("item 0"), useUnmergedTree = false).fetchSemanticsNodes().first()
        assertEquals(listWidthPx, button.boundsInRoot.width, 1f)
    }

    @Test
    fun aTemplateListInAVerticalListIsBoundedWithoutACrash() = runComposeUiTest {
        val components =
            """[
              {"id": "root", "component": "List",
               "children": {"componentId": "inner", "path": "/items"}},
              {"id": "inner", "component": "List",
               "children": {"componentId": "row", "path": "/items"}},
              {"id": "row", "component": "Text", "text": {"@path": "name"}}
            ]"""
        show(host(components, 3))
        onAllNodesWithText("item ", substring = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty())
        }
    }
}

private fun assertEquals(expected: Float, actual: Float, tolerance: Float) =
    assertTrue(kotlin.math.abs(expected - actual) <= tolerance, "$expected vs $actual")
