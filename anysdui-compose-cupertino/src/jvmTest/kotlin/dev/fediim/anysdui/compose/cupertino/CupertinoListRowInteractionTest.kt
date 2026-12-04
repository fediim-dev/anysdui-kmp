package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ThemeMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * #1477: a list row draws every slot at exact edges and keeps its children's own roles, and the
 * menu item and the sheet have exact sizes.
 *
 * [Invariant] The test density is 1, so a pixel is a dp. JVM insets are zero (L10).
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoListRowInteractionTest {

    private fun controller(): SduiTestController =
        SduiTestController(
            listOf(
                CatalogRegistration(
                    ComposeCupertinoRenderer,
                    CatalogValidator.fromJsonString(
                        listOf(
                                File("../contract/catalogs/compose-cupertino-catalog.json"),
                                File("contract/catalogs/compose-cupertino-catalog.json"),
                            )
                            .first { it.exists() }
                            .readText()
                    ),
                )
            )
        )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    /** Shows [components] in a box [width] wide, as tall as its content unless [height] is set. */
    private fun ComposeUiTest.show(
        controller: SduiTestController,
        components: List<String>,
        data: String = "{}",
        width: Dp = 400.dp,
        height: Dp? = null,
        host: @Composable (@Composable () -> Unit) -> Unit = { content ->
            val sized = if (height == null) Modifier.width(width) else Modifier.size(width, height)
            Box(sized.testTag("host")) { content() }
        },
    ) {
        controller.createSurface(components.map(::json), json(data))
        setContent { host { SduiTestSurface(controller) } }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)
    }

    private fun ComposeUiTest.bounds(tag: String): DpRect =
        onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()

    private fun ComposeUiTest.textBounds(text: String): DpRect =
        onNodeWithText(text).getBoundsInRoot()

    private fun same(want: Float, got: Dp, what: String) = assertEquals(want, got.value, what)

    private fun stubs(controller: SduiTestController) {
        controller.stubById("lead") { Box(Modifier.size(30.dp, 20.dp).testTag("lead")) }
        controller.stubById("trail") { Box(Modifier.size(40.dp, 20.dp).testTag("trail")) }
    }

    private fun row(extra: String) =
        listOf(
            """{"id":"root","component":"CupertinoListRow","title":"Title"$extra}""",
            """{"id":"lead","component":"CupertinoActivityIndicator"}""",
            """{"id":"trail","component":"CupertinoActivityIndicator"}""",
        )

    // --- T12: the row ----------------------------------------------------------------------------

    @Test
    fun aRowDrawsLeadingTitleSubtitleAndTrailingAtTheirExactEdges() = runComposeUiTest {
        val controller = controller()
        stubs(controller)
        show(controller, row(""","subtitle":"Sub","leading":"lead","trailing":"trail""""))
        same(16f, bounds("lead").left, "leading left")
        same(16f + 30f + 12f, textBounds("Title").left, "title left")
        same(16f + 30f + 12f, textBounds("Sub").left, "subtitle left")
        same(400f - 16f, bounds("trail").right, "trailing right")
        assertTrue(
            textBounds("Sub").top >= textBounds("Title").bottom,
            "the subtitle is under the title",
        )
        controller.close()
    }

    @Test
    fun withoutLeadingTheTitleStartsAt16AndWithoutTrailingItsBoxRunsToTheRightPadding() =
        runComposeUiTest {
            val controller = controller()
            show(controller, row("").take(1).map { it.replace("Title", longText) })
            same(16f, textBounds(longText).left, "title left")
            same(400f - 16f, textBounds(longText).right, "title right")
            controller.close()
        }

    @Test
    fun aTitleOnlyRowIs44DpTallAndATallLeadingGrowsItWithTheOthersCentred() = runComposeUiTest {
        val plain = controller()
        show(plain, row("").take(1))
        same(44f, onNodeWithTag("host").getBoundsInRoot().height, "title only")
        plain.close()

        val tall = controller()
        tall.stubById("lead") { Box(Modifier.size(30.dp, 60.dp).testTag("lead")) }
        tall.stubById("trail") { Box(Modifier.size(40.dp, 20.dp).testTag("trail")) }
        show(tall, row(""","leading":"lead","trailing":"trail""""))
        same(60f, onNodeWithTag("host").getBoundsInRoot().height, "grown to the tall child")
        val title = textBounds("Title")
        same(30f, (title.top + title.bottom) / 2, "title centre")
        val trail = bounds("trail")
        same(30f, (trail.top + trail.bottom) / 2, "trailing centre")
        tall.close()
    }

    @Test
    fun aLongTitleAndSubtitleStayOnOneLineEachAndNeverReachTheTrailingChild() = runComposeUiTest {
        val short = controller()
        stubs(short)
        show(short, row(""","subtitle":"Sub","trailing":"trail""""))
        val shortTitle = textBounds("Title")
        val shortSub = textBounds("Sub")
        short.close()

        val controller = controller()
        stubs(controller)
        show(
            controller,
            row(""","subtitle":"$longSubtitle","trailing":"trail"""").map {
                it.replace("\"Title\"", "\"$longText\"")
            },
        )
        val title = textBounds(longText)
        val sub = textBounds(longSubtitle)
        same(shortTitle.height.value, title.height, "one title line")
        same(shortSub.height.value, sub.height, "one subtitle line")
        assertTrue(title.right <= bounds("trail").left, "title ends before the trailing child")
        assertTrue(sub.right <= bounds("trail").left, "subtitle ends before the trailing child")
        controller.close()
    }

    @Test
    fun aRowInAHorizontalScrollThrowsNothingAndItsTextColumnHasNoWidth() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            row(""","subtitle":"Sub""""),
            host = { content ->
                Box(Modifier.size(40.dp, 20.dp).horizontalScroll(rememberScrollState())) {
                    Box(Modifier.testTag("host")) { content() }
                }
            },
        )
        // The unclipped size: the 40 dp viewport clips the bounds.
        assertEquals(0, onNodeWithText("Title").fetchSemanticsNode().size.width)
        controller.close()
    }

    @Test
    fun aRowWithAScopedLayoutInASlotThrowsNothingInAHorizontalScroll() = runComposeUiTest {
        val controller = controller()
        controller.stubById("lead") {
            BoxWithConstraints(Modifier.size(30.dp, 20.dp).testTag("lead")) {}
        }
        show(
            controller,
            row(""","leading":"lead""""),
            host = { content ->
                Box(Modifier.size(40.dp, 20.dp).horizontalScroll(rememberScrollState())) {
                    Box(Modifier.testTag("host")) { content() }
                }
            },
        )
        onNodeWithTag("lead").assertExists()
        controller.close()
    }

    @Test
    fun aRowWithAMinimumWidthAboveItsIntrinsicWidthInAHorizontalScrollKeepsThatWidth() =
        runComposeUiTest {
            val controller = controller()
            show(
                controller,
                row(""","modifier":[{"type":"sizeIn","minWidth":500}]"""),
                host = { content ->
                    Box(Modifier.size(40.dp, 20.dp).horizontalScroll(rememberScrollState())) {
                        Box(Modifier.testTag("host")) { content() }
                    }
                },
            )
            assertTrue(onNodeWithText("Title").fetchSemanticsNode().size.width > 0, "title width")
            assertTrue(onNodeWithTag("host").fetchSemanticsNode().size.width >= 500, "row width")
            controller.close()
        }

    @Test
    fun aRowGivenAHeightOf80DpDrawsItsLineAtTheBottomEdgeAndCentresItsTitle() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            row(""","modifier":[{"type":"size","height":80}]""").take(1).map(::json),
            json("{}"),
        )
        controller.host.getSurface(controller.surfaceId)!!.updateMode(ThemeMode.LIGHT)
        setContent {
            Box(Modifier.size(400.dp, 80.dp).testTag("host")) { SduiTestSurface(controller) }
        }
        waitForIdle()
        val title = textBounds("Title")
        same(40f, (title.top + title.bottom) / 2, "title centre")
        val image = onNodeWithTag("host").captureToImage().toPixelMap()
        assertEquals(
            CupertinoColor.Separator.light,
            image[100, 79],
            "line pixel at the bottom edge",
        )
        controller.close()
    }

    @Test
    fun aRowUnderAnIntrinsicMaxWidthThrowsNothingAndItsTitleHasAWidth() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            row(""","subtitle":"Sub""""),
            host = { content ->
                Box(Modifier.width(IntrinsicSize.Max).testTag("host")) { content() }
            },
        )
        assertTrue(textBounds("Title").width.value > 0f, "title width")
        controller.close()
    }

    @Test
    fun anUnusableSubtitleDrawsNoSecondLineAndNoNullTextWhileANumberReadsAsItsText() =
        runComposeUiTest {
            val data = """{"obj":{"a":1},"n":5,"z":null}"""
            val without =
                listOf(
                    "",
                    ""","subtitle":""""",
                    ""","subtitle":"   """",
                    ""","subtitle":{"@path":"/none"}""",
                    ""","subtitle":{"@path":"/obj"}""",
                    ""","subtitle":{"@path":"/z"}""",
                )
            for (extra in without) {
                val controller = controller()
                show(controller, row(extra).take(1), data)
                same(44f, onNodeWithTag("host").getBoundsInRoot().height, "height $extra")
                onNodeWithText("null").assertDoesNotExist()
                onNodeWithText("Title").assertExists()
                controller.close()
            }
            val number = controller()
            show(number, row(""","subtitle":{"@path":"/n"}""").take(1), data)
            onNodeWithText("5").assertExists()
            number.close()
        }

    @Test
    fun aTitleBoundToJsonNullIsDrawnAsTheWordNull() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf("""{"id":"root","component":"CupertinoListRow","title":{"@path":"/z"}}"""),
            """{"z":null}""",
        )
        onNodeWithText("null").assertExists()
        controller.close()
    }

    // --- T6: the row's semantics -----------------------------------------------------------------

    @Test
    fun aRowHasReadableTextNoClickActionNoRoleAndItsTrailingButtonKeepsItsOwnRole() =
        runComposeUiTest {
            val controller = controller()
            show(
                controller,
                listOf(
                    """{"id":"root","component":"CupertinoListRow","title":"Title","subtitle":"Sub","trailing":"go"}""",
                    """{"id":"go","component":"CupertinoButton","label":"Go","onClick":{"event":{"name":"go"}}}""",
                ),
            )
            onNodeWithText("Title").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
            val title = onNodeWithText("Title").fetchSemanticsNode()
            assertEquals(listOf("Title"), title.config[SemanticsProperties.Text].map { it.text })
            assertEquals(
                listOf("Sub"),
                onNodeWithText("Sub").fetchSemanticsNode().config[SemanticsProperties.Text].map {
                    it.text
                },
            )
            assertNull(title.config.getOrNull(SemanticsProperties.Role))
            assertNull(title.parent?.config?.getOrNull(SemanticsProperties.Role))
            onNodeWithText("Go")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assertHasClickAction()
            controller.close()
        }

    // --- T8: enabled -----------------------------------------------------------------------------

    @Test
    fun aDisabledTrailingButtonSendsNothingWhileItsLeadingSiblingStillDoes() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"CupertinoListRow","title":"Title","leading":"first","trailing":"second"}""",
                """{"id":"first","component":"CupertinoButton","label":"First","onClick":{"event":{"name":"first"}}}""",
                """{"id":"second","component":"CupertinoButton","label":"Second","enabled":false,"onClick":{"event":{"name":"second"}}}""",
            ),
        )
        onNodeWithText("Second").performTouchInput { click() }
        waitForIdle()
        assertEquals(emptyList(), controller.actions.map { it.name })
        onNodeWithText("First").performTouchInput { click() }
        waitForIdle()
        assertEquals(listOf("first"), controller.actions.map { it.name })
        controller.close()
    }

    // --- T12: the menu item and the sheet --------------------------------------------------------

    private fun menu(extra: String) =
        listOf(
            """{"id":"root","component":"CupertinoPullDownMenu","open":true,"trigger":"trig","content":["item"]}""",
            """{"id":"trig","component":"CupertinoActivityIndicator"}""",
            """{"id":"item","component":"CupertinoPullDownMenuItem","label":"Share","onClick":{"event":{"name":"share"}}$extra}""",
            """{"id":"lead","component":"CupertinoActivityIndicator"}""",
            """{"id":"trail","component":"CupertinoActivityIndicator"}""",
        )

    @Test
    fun aMenuItemIsAtLeast44DpTallExactly250DpWideWithIconsEitherSideOfItsLabel() =
        runComposeUiTest {
            val controller = controller()
            stubs(controller)
            show(
                controller,
                menu(""","leadingIcon":"lead","trailingIcon":"trail""""),
                width = 400.dp,
            )
            val item = onNodeWithText("Share").getBoundsInRoot()
            same(250f, item.width, "item width")
            same(44f, item.height, "item height")
            val lead = bounds("lead")
            val trail = bounds("trail")
            val label = onNodeWithText("Share", useUnmergedTree = true).getBoundsInRoot()
            assertTrue(lead.right <= label.left, "icon before the label")
            assertTrue(trail.left >= label.right, "icon after the label")
            controller.close()
        }

    private fun sheet(sheetChild: String, extra: String = "") =
        listOf(
            """{"id":"root","component":"CupertinoSheet","open":true,"sheet":["body"]$extra}""",
            sheetChild,
        )

    @Test
    fun aShortSheetIsAsWideAsItsBoxAndItsContentSitsOnTheBottomEdge() = runComposeUiTest {
        val controller = controller()
        controller.stubById("body") { Box(Modifier.fillMaxWidth().height(20.dp).testTag("body")) }
        show(
            controller,
            sheet(
                """{"id":"body","component":"CupertinoActivityIndicator"}""",
                ""","showDragHandle":false""",
            ),
            width = 400.dp,
            height = 300.dp,
        )
        same(400f, bounds("body").width, "content width")
        same(300f - 20f, bounds("body").top, "short content top")
        same(300f, bounds("body").bottom, "content bottom")
        controller.close()
    }

    /** The top of a [bodyHeight] tall child of a sheet in a 300 dp box. */
    private fun ComposeUiTest.bodyTop(bodyHeight: Dp, handle: Boolean): Dp {
        val controller = controller()
        controller.stubById("body") { Box(Modifier.size(100.dp, bodyHeight).testTag("body")) }
        show(
            controller,
            sheet(
                """{"id":"body","component":"CupertinoActivityIndicator"}""",
                if (handle) "" else ""","showDragHandle":false""",
            ),
            height = 300.dp,
        )
        val top = bounds("body").top
        controller.close()
        return top
    }

    @Test
    fun aTallSheetWithoutAHandleStopsAt56DpBelowTheTopOfItsBox() = runComposeUiTest {
        same(56f, bodyTop(600.dp, handle = false), "tall content, no handle")
    }

    @Test
    fun aSheetsDragHandleRowIs17DpHigh() = runComposeUiTest {
        same(56f + 17f, bodyTop(600.dp, handle = true), "tall content, handle")
    }
}

private const val longText =
    "A very long text that goes on and on and on and on and on and on and on and on and on and on and on and on and on and on"
private const val longSubtitle =
    "A very long subtitle that goes on and on and on and on and on and on and on and on and on and on and on and on and on"
