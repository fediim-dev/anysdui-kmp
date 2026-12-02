package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * #1522: a Row or Column keeps `spaceBetween` when `spacing` is set, and `start`, `center` and
 * `end` are still spaced by `spacing`.
 */
@OptIn(ExperimentalTestApi::class)
class LayoutArrangementTest {

    // Gradle runs this module's tests from its directory; an IDE may run them from the root.
    private fun foundation() =
        CatalogRegistration(
            ComposeFoundationRenderer,
            CatalogValidator.fromJsonString(
                listOf(
                        File("../contract/catalogs/compose-foundation-catalog.json"),
                        File("contract/catalogs/compose-foundation-catalog.json"),
                    )
                    .first { it.exists() }
                    .readText()
            ),
        )

    private class Bounds(val host: DpRect, val a: DpRect, val b: DpRect)

    /** Renders [root] with two `BasicText` children `A` and `B`, and returns the three bounds. */
    private fun ComposeUiTest.layout(root: String): Bounds {
        val controller = SduiTestController(listOf(foundation()))
        controller.createSurface(
            listOf(
                    root,
                    """{"id":"a","component":"BasicText","text":"A"}""",
                    """{"id":"b","component":"BasicText","text":"B"}""",
                )
                .map { Json.parseToJsonElement(it) as JsonObject }
        )
        setContent { Box(Modifier.testTag("host")) { SduiTestSurface(controller) } }
        waitForIdle()
        return Bounds(
            onNodeWithTag("host").getBoundsInRoot(),
            onNodeWithText("A").getBoundsInRoot(),
            onNodeWithText("B").getBoundsInRoot(),
        )
    }

    /**
     * #1523: the Figma plugin weights every hug child of a fixed row but the last with `fill:
     * false`, so in a row too narrow for both the last text keeps its natural width and the label
     * wraps. The same "Zapnuto" alone in an unconstrained Row gives its one-line height.
     */
    @Test
    fun theLastTextKeepsItsWordWholeWhenTheOtherSharesWithFillFalse() = runComposeUiTest {
        val controller = SduiTestController(listOf(foundation()))
        controller.createSurface(
            listOf(
                    """{"id":"root","component":"Column","content":["narrow","alone"]}""",
                    """{"id":"narrow","component":"Row","modifier":[{"type":"size","width":120}],"content":["label","value"]}""",
                    """{"id":"label","component":"BasicText","text":"Two-factor sign-in confirmation","modifier":[{"type":"weight","weight":1,"fill":false}]}""",
                    """{"id":"value","component":"BasicText","text":"Zapnuto"}""",
                    """{"id":"alone","component":"Row","content":["single"]}""",
                    """{"id":"single","component":"BasicText","text":"Zapnuto"}""",
                )
                .map { Json.parseToJsonElement(it) as JsonObject }
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        val (value, single) =
            onAllNodesWithText("Zapnuto").fetchSemanticsNodes().map { it.boundsInRoot }
        val label = onNodeWithText("Two-factor sign-in confirmation").getBoundsInRoot()
        with(density) {
            near(single.height.toDp(), value.height.toDp(), "the last text is one line high")
            assertTrue(
                label.right <= value.left.toDp() + 1.dp,
                "the label ends before the last text",
            )
        }
    }

    private fun row(arrangement: String) =
        """{"id":"root","component":"Row","spacing":8,"horizontalArrangement":"$arrangement","modifier":[{"type":"size","width":300}],"content":["a","b"]}"""

    // 1 dp of slack, at least one pixel at any test density, for rounding to whole pixels.
    private fun near(expected: Dp, actual: Dp, what: String) =
        assertTrue(
            abs(expected.value - actual.value) <= 1f,
            "$what: expected $expected, was $actual",
        )

    @Test
    fun aRowWithSpaceBetweenAndSpacingPutsItsChildrenAtBothEdges() = runComposeUiTest {
        val bounds = layout(row("spaceBetween"))
        near(300.dp, bounds.host.right - bounds.host.left, "row width")
        near(bounds.host.left, bounds.a.left, "first child at the start edge")
        near(bounds.host.right, bounds.b.right, "last child at the end edge")
    }

    @Test
    fun aColumnWithSpaceBetweenAndSpacingPutsItsChildrenAtBothEdges() = runComposeUiTest {
        val bounds =
            layout(
                """{"id":"root","component":"Column","spacing":8,"verticalArrangement":"spaceBetween","modifier":[{"type":"size","height":300}],"content":["a","b"]}"""
            )
        near(300.dp, bounds.host.bottom - bounds.host.top, "column height")
        near(bounds.host.top, bounds.a.top, "first child at the top edge")
        near(bounds.host.bottom, bounds.b.bottom, "last child at the bottom edge")
    }

    @Test
    fun startIsSpacedBySpacingAtTheStartEdge() = runComposeUiTest {
        val start = layout(row("start"))
        near(300.dp, start.host.right - start.host.left, "row width")
        near(8.dp, start.b.left - start.a.right, "start gap")
        near(start.host.left, start.a.left, "start: first child at the start edge")
    }

    @Test
    fun centerIsSpacedBySpacingAndCentred() = runComposeUiTest {
        val center = layout(row("center"))
        near(300.dp, center.host.right - center.host.left, "row width")
        near(8.dp, center.b.left - center.a.right, "center gap")
        near(center.a.left - center.host.left, center.host.right - center.b.right, "centred")
    }

    @Test
    fun endIsSpacedBySpacingAtTheEndEdge() = runComposeUiTest {
        val end = layout(row("end"))
        near(300.dp, end.host.right - end.host.left, "row width")
        near(8.dp, end.b.left - end.a.right, "end gap")
        near(end.host.right, end.b.right, "end: last child at the end edge")
    }
}
