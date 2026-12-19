package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column as ComposeColumn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row as ComposeRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceHostLimits
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import org.jetbrains.skia.Bitmap

/**
 * `stretch` and the scrolling `List`, drawn through a real surface in an `ImageComposeScene`
 * (skiko).
 */
class LayoutRenderTest {

    private fun node(id: String, component: String, vararg props: Pair<String, JsonElement>) =
        buildJsonObject {
            put("id", JsonPrimitive(id))
            put("component", JsonPrimitive(component))
            props.forEach { (key, value) -> put(key, value) }
        }

    private fun ids(vararg ids: String) =
        "children" to buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }

    private fun text(id: String, value: String = id) =
        node(id, "Text", "text" to JsonPrimitive(value))

    private fun str(value: String) = JsonPrimitive(value)

    private val weightOne = "weight" to JsonPrimitive(1)

    /** A frame of a drawn surface: its semantics nodes and pixels. */
    private class Frame(val nodes: List<SemanticsNode>, val pixels: IntArray, val width: Int) {
        // Read while the scene is live: a closed scene's nodes report empty bounds.
        private val bounds = nodes.associate { it.id to it.boundsInRoot }

        fun text(value: String): SemanticsNode = nodes.single { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == value }
        }

        fun texts(): List<String> = nodes.flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        }

        val SemanticsNode.left
            get() = bounds.getValue(id).left.toInt()

        val SemanticsNode.top
            get() = bounds.getValue(id).top.toInt()

        val SemanticsNode.right
            get() = bounds.getValue(id).right.toInt()

        val SemanticsNode.bottom
            get() = bounds.getValue(id).bottom.toInt()
    }

    private val errorBoxRed = 0xFFFF0000.toInt()

    /**
     * Draws two frames of [content] and returns the second; a throw from measuring fails the test
     * here.
     */
    private fun frame(width: Int, height: Int, content: @Composable () -> Unit): Frame {
        val fallbacks = FallbackLog()
        val scene =
            ImageComposeScene(width, height, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme(content = content)
            }
        try {
            scene.render(0)
            val bitmap = Bitmap.makeFromImage(scene.render(16_000_000))
            val pixels = IntArray(width * height) { bitmap.getColor(it % width, it / width) }
            assertFalse(errorBoxRed in pixels, "a component drew the runtime's error box")
            fallbacks.assertNone()
            return Frame(
                scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = false) },
                pixels,
                width,
            )
        } finally {
            fallbacks.close()
            scene.close()
        }
    }

    /**
     * Records the render fallbacks the runtime logs while it is open, and passes every line on to
     * the handler that was set before.
     */
    private class FallbackLog : AutoCloseable {
        private val lines = mutableListOf<String>()
        private val previous = SduiDiagnostics.handler

        init {
            SduiDiagnostics.handler = {
                lines += it
                previous(it)
            }
        }

        fun assertNone() {
            val fallback = lines.filter {
                "[UNKNOWN_COMPONENT_TYPE]" in it || "[CYCLIC_REFERENCE]" in it
            }
            assertTrue(fallback.isEmpty(), "the runtime logged a render fallback: $fallback")
        }

        override fun close() {
            SduiDiagnostics.handler = previous
        }
    }

    private fun surface(
        width: Int,
        height: Int,
        vararg components: JsonObject,
        renderer: CatalogRenderer = ComposeFoundationRenderer,
        theme: JsonObject? = null,
        host: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ): Frame {
        val surfaces =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        surfaces.apply(
            CreateSurface(
                "s",
                components = components.toList(),
                metadata =
                    theme?.let {
                        A2uiMetadata(buildJsonObject { put(CreateSurface.ANYSDUI_THEME, it) })
                    },
            )
        )
        assertEquals(emptyList(), surfaces.emittedErrors.toList())
        return frame(width, height) {
            host { SduiSurface(host = surfaces, surfaceId = "s", renderer = renderer) }
        }
    }

    @Test
    fun aStretchedColumnsChildrenAreAsWideAsTheColumn() {
        val children =
            arrayOf(
                text("short", "Hi"),
                node(
                    "button",
                    "Button",
                    "child" to str("label"),
                    "action" to
                        buildJsonObject {
                            put("event", buildJsonObject { put("name", str("go")) })
                        },
                ),
                text("label", "Go"),
                node("field", "TextField", "label" to str("Name")),
            )
        with(
            surface(400, 300, node("root", "Column", ids("short", "button", "field")), *children)
        ) {
            assertEquals(400, text("Hi").size.width, "text")
            assertEquals(
                400,
                nodes
                    .single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
                    .size
                    .width,
                "button",
            )
            assertEquals(
                400,
                nodes.single { SemanticsProperties.EditableText in it.config }.size.width,
                "field",
            )
        }
        // The control: with `align: start` the same children keep their own width.
        with(
            surface(
                400,
                300,
                node("root", "Column", ids("short", "button", "field"), "align" to str("start")),
                *children,
            )
        ) {
            assertTrue(text("Hi").size.width < 100, "text is ${text("Hi").size.width} wide")
            assertTrue(
                nodes
                    .single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
                    .size
                    .width < 200
            )
        }
    }

    @Test
    fun theExtrasBoxAndFlowRowRenderTheirChildrenAndJustify() {
        with(
            surface(
                400,
                300,
                node("root", "Box", ids("inside"), "align" to str("bottomEnd")),
                text("inside", "In the box"),
            )
        ) {
            assertEquals(texts().count { it == "In the box" }, 1)
        }
        with(
            surface(
                400,
                300,
                node("root", "FlowRow", ids("a", "b"), "justify" to str("end")),
                text("a"),
                text("b"),
            )
        ) {
            // `end` packs the line against the right edge.
            assertTrue(text("b").right > 300, "b ends at ${text("b").right}")
        }
    }

    private val twoColumns =
        arrayOf(
            text("a1", "a"),
            text("a2", "a much longer line"),
            text("b1", "b"),
            text("b2", "b much longer line"),
        )

    @Test
    fun aColumnInARowIsAsWideAsItsWidestChildAndItsChildrenFillIt() {
        val frame =
            surface(
                400,
                300,
                node("root", "Row", ids("colA", "colB")),
                node("colA", "Column", ids("a1", "a2")),
                node("colB", "Column", ids("b1", "b2")),
                *twoColumns,
            )
        with(frame) {
            assertEquals(
                text("a much longer line").size.width,
                text("a").size.width,
                "the short text fills its column",
            )
            assertEquals(text("b much longer line").size.width, text("b").size.width)
            val used = text("a").size.width + text("b").size.width
            assertTrue(
                text("a").size.width in 1 until 200 && used < 400,
                "the columns take $used of 400: the first must not swallow the row",
            )
            assertEquals(
                text("a").size.width,
                text("b").left,
                "the second column starts where the first ends",
            )
        }
    }

    @Test
    fun weightedColumnsShareTheRowAndTheirChildrenFillThem() {
        val frame =
            surface(
                400,
                300,
                node("root", "Row", ids("colA", "colB")),
                node("colA", "Column", ids("a1", "a2"), weightOne),
                node("colB", "Column", ids("b1", "b2"), weightOne),
                *twoColumns,
            )
        with(frame) {
            for (value in
                listOf("a", "a much longer line", "b", "b much longer line")) assertEquals(
                200,
                text(value).size.width,
                value,
            )
        }
    }

    private fun rowWithATallSibling(vararg rowProps: Pair<String, JsonElement>) =
        arrayOf(
            node("root", "Column", ids("row")),
            node("row", "Row", ids("one", "tall"), *rowProps),
            text("one"),
            node("tall", "Column", ids("x", "y", "z")),
            text("x"),
            text("y"),
            text("z"),
        )

    @Test
    fun aStretchedRowsChildrenAreAsTallAsTheTallestOne() {
        with(surface(400, 300, *rowWithATallSibling())) {
            val tall = text("z").bottom - text("x").top
            assertEquals(tall, text("one").size.height)
            assertTrue(
                tall in 1 until 150,
                "the row is as tall as its content, not as its parent: $tall",
            )
        }
        with(surface(400, 300, *rowWithATallSibling("align" to str("start")))) {
            assertTrue(
                text("one").size.height < text("z").bottom - text("x").top,
                "the control: no stretch with align start",
            )
        }
        with(surface(400, 300, *rowWithATallSibling(weightOne))) {
            assertEquals(
                300,
                text("one").size.height,
                "a weighted row's children fill the height it is given",
            )
        }
    }

    private fun listOf3(id: String, vararg props: Pair<String, JsonElement>) =
        arrayOf(
            node(id, "List", ids("${id}1", "${id}2", "${id}3"), *props),
            text("${id}1"),
            text("${id}2"),
            text("${id}3"),
        )

    @Test
    fun aListUnderAnUnboundedParentRendersAtFullLength() {
        val inColumn =
            surface(200, 200, node("root", "Column", ids("l")), *listOf3("l")) { content ->
                Box(Modifier.verticalScroll(rememberScrollState())) { content() }
            }
        assertTrue(
            inColumn.texts().containsAll(listOf("l1", "l2", "l3")),
            inColumn.texts().toString(),
        )

        val nested =
            surface(
                200,
                200,
                node("root", "List", ids("inner", "after")),
                *listOf3("inner"),
                text("after"),
            )
        assertTrue(
            nested.texts().containsAll(listOf("inner1", "inner2", "inner3", "after")),
            nested.texts().toString(),
        )

        val horizontal =
            surface(
                200,
                200,
                node("root", "Column", ids("h")),
                *listOf3("h", "direction" to str("horizontal")),
            ) { content ->
                Box(Modifier.horizontalScroll(rememberScrollState())) { content() }
            }
        assertTrue(
            horizontal.texts().containsAll(listOf("h1", "h2", "h3")),
            horizontal.texts().toString(),
        )
        val nestedHorizontal =
            surface(
                200,
                200,
                node("root", "List", ids("hi", "after"), "direction" to str("horizontal")),
                *listOf3("hi", "direction" to str("horizontal")),
                text("after"),
            )
        assertTrue(nestedHorizontal.texts().containsAll(listOf("hi1", "hi2", "hi3", "after")))
    }

    private fun longList(rows: Int, vararg props: Pair<String, JsonElement>): Array<JsonObject> {
        val rowIds = (0 until rows).map { "row$it" }
        return arrayOf(node("root", "List", ids(*rowIds.toTypedArray()), *props)) +
            rowIds.map { text(it) }
    }

    private fun Frame.scrollRange(vertical: Boolean): Float {
        val property =
            if (vertical) SemanticsProperties.VerticalScrollAxisRange
            else SemanticsProperties.HorizontalScrollAxisRange
        return nodes.mapNotNull { it.config.getOrNull(property) }.single().maxValue()
    }

    @Test
    fun aListLongerThanItsParentScrollsAndAShortOneDoesNot() {
        with(surface(64, 200, *longList(100))) {
            assertTrue(scrollRange(vertical = true) > 0f)
            assertEquals(64, text("row0").size.width, "a list row fills the list's width")
            val list = nodes.single { SemanticsProperties.VerticalScrollAxisRange in it.config }
            assertEquals(
                200,
                list.size.height,
                "the list is as tall as its parent allows, not as its 100 rows",
            )
        }
        assertEquals(0f, surface(64, 200, *longList(2)).scrollRange(vertical = true))

        val horizontal = "direction" to str("horizontal")
        assertTrue(surface(200, 64, *longList(100, horizontal)).scrollRange(vertical = false) > 0f)
        assertEquals(0f, surface(200, 64, *longList(2, horizontal)).scrollRange(vertical = false))
    }

    @Test
    fun anIconIsNotStretchedAndACardsChildFillsAStretchedCard() {
        val icon =
            surface(
                400,
                100,
                node("root", "Column", ids("icon")),
                node("icon", "Icon", "name" to str("add")),
            )
        val drawn = icon.pixels.indices.filter { icon.pixels[it] ushr 24 != 0 }
        assertTrue(drawn.isNotEmpty(), "the icon drew nothing")
        assertTrue(
            drawn.all { it % icon.width < 24 && it / icon.width < 24 },
            "the icon left its 24 px box",
        )

        val card =
            surface(
                400,
                100,
                node("root", "Column", ids("card")),
                node("card", "Card", "child" to str("inside")),
                text("inside"),
            )
        assertEquals(400, card.text("inside").size.width)
        val ownSize =
            surface(
                400,
                100,
                node("root", "Column", ids("card"), "align" to str("start")),
                node("card", "Card", "child" to str("inside")),
                text("inside"),
            )
        assertTrue(
            ownSize.text("inside").size.width < 100,
            "a card that is not stretched asks nothing of its child",
        )
    }

    /**
     * Draws `Foreign` as a bare box around its children, touching no composition local; everything
     * else is the basic catalog's.
     */
    private object WithForeignContainer : CatalogRenderer {
        override val catalogId = ComposeFoundationRenderer.catalogId
        override val supportedComponentNames =
            ComposeFoundationRenderer.supportedComponentNames + "Foreign"

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            if (node.component == "Foreign") Box { scope.RenderChildren(node, "children") }
            else ComposeFoundationRenderer.Render(node, scope)
        }
    }

    @Test
    fun aComponentBelowAnotherCatalogsContainerIsNotStretched() {
        val frame =
            surface(
                400,
                100,
                node("root", "Column", ids("foreign", "direct")),
                node("foreign", "Foreign", ids("inner")),
                text("inner"),
                text("direct"),
                renderer = WithForeignContainer,
            )
        assertEquals(400, frame.text("direct").size.width)
        assertTrue(
            frame.text("inner").size.width < 100,
            "the request reached a grandchild: ${frame.text("inner").size.width}",
        )
    }

    @Test
    fun aSubtreeWithoutIntrinsicSizesSwitchesStretchOffInsteadOfThrowing() {
        var request: StretchRequest? = StretchRequest(StretchAxis.Height, emptySet())
        frame(200, 100) {
            val session = remember { StretchSession(null) }
            val (stretch, sizing) = rememberStretch(StretchAxis.Height, enabled = true, session)
            request = stretch
            ComposeRow(sizing) { BoxWithConstraints { M3Text("measured $maxWidth") } }
        }
        assertNull(request, "a SubcomposeLayout below must switch the request off")

        frame(200, 100) {
            val session = remember { StretchSession(null) }
            val (stretch, sizing) = rememberStretch(StretchAxis.Height, enabled = true, session)
            request = stretch
            ComposeRow(sizing) { M3Text("plain") }
        }
        assertNotNull(request, "ordinary content keeps it on")
    }

    private val tabs =
        arrayOf(
            node(
                "tabs",
                "Tabs",
                "tabs" to
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("title", str("First"))
                                put("child", str("page"))
                            }
                        )
                        add(
                            buildJsonObject {
                                put("title", str("Second"))
                                put("child", str("other"))
                            }
                        )
                    },
            ),
            node("page", "Column", ids("volume", "slider")),
            text("volume"),
            node("slider", "Slider", "value" to JsonPrimitive(3), "max" to JsonPrimitive(10)),
            text("other"),
            text("side"),
        )

    private fun Frame.tabRowWidth() =
        nodes
            .filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
            .sumOf { it.size.width }

    private fun Frame.slider() = nodes.single {
        SemanticsProperties.ProgressBarRangeInfo in it.config
    }

    /**
     * Material's slider reports a node a thumb wider than its track, so "full width" is the slot or
     * a little more.
     */
    private fun assertFillsWidth(slot: Int, node: SemanticsNode) =
        assertTrue(node.size.width in slot..slot + 24, "width ${node.size.width} for a $slot slot")

    @Test
    fun aTabsPageAndItsSliderAreAsWideAsTheTabRow() {
        with(surface(400, 300, node("root", "Column", ids("tabs", "side")), *tabs)) {
            assertEquals(400, tabRowWidth())
            assertEquals(
                400,
                text("volume").size.width,
                "the page column fills the tab row's width",
            )
            assertFillsWidth(400, slider())
        }
    }

    @Test
    fun aTabsPageFillsTheTabRowWithoutAnythingGreedyInIt() {
        val frame =
            surface(
                400,
                300,
                node("root", "Column", ids("tabs")),
                node(
                    "tabs",
                    "Tabs",
                    "tabs" to
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("title", str("Only"))
                                    put("child", str("page"))
                                }
                            )
                        },
                ),
                node("page", "Column", ids("line")),
                text("line"),
            )
        assertEquals(
            400,
            frame.text("line").size.width,
            "the page is stretched to the tab row's width",
        )
    }

    /**
     * The tree of PR #558's second security review: a theme state layer adds a child only inside
     * the row, above a Button chain.
     */
    @Test
    fun aChildAddedByAThemeStateInsideARowDoesNotEscapeTheLimits() {
        val buttons = 40
        val action =
            "action" to buildJsonObject { put("event", buildJsonObject { put("name", str("go")) }) }
        val components =
            listOf(
                node("root", "Column", ids("c")),
                node("c", "Row", ids("lbl", "lst")),
                text("lbl"),
                node(
                    "lst",
                    "List",
                    "children" to
                        buildJsonObject {
                            put("componentId", str("w"))
                            put("path", str("/items"))
                        },
                ),
                node("w", "Card", "child" to str("x")),
                node(
                    "x",
                    "Button",
                    action,
                    "selected" to buildJsonObject { put("@path", str("sel")) },
                ),
            ) +
                (1..buttons).map {
                    node(
                        "b$it",
                        "Button",
                        action,
                        "child" to str(if (it == buttons) "leaf" else "b${it + 1}"),
                    )
                } +
                text("leaf")
        val theme = buildJsonObject {
            put(
                "components",
                buildJsonObject {
                    put(
                        "Button",
                        buildJsonObject {
                            put(
                                "states",
                                buildJsonObject {
                                    put(
                                        "selected",
                                        buildJsonObject {
                                            put(
                                                "properties",
                                                buildJsonObject { put("child", str("b1")) },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }
        val surfaces =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        surfaces.apply(
            CreateSurface(
                "s",
                components = components,
                dataModel =
                    buildJsonObject {
                        put(
                            "items",
                            buildJsonArray {
                                add(buildJsonObject { put("sel", JsonPrimitive(true)) })
                            },
                        )
                    },
                metadata =
                    A2uiMetadata(buildJsonObject { put(CreateSurface.ANYSDUI_THEME, theme) }),
            )
        )
        assertNotNull(
            surfaces.getSurface("s")?.theme,
            "the theme must be in force: ${surfaces.emittedErrors.toList()}",
        )
        lateinit var drawn: Frame
        // Unbounded this costs about 1.9x per button (3.4 s at 12); 40 would not finish.
        val elapsed = measureTime {
            drawn =
                frame(2000, 2000) {
                    SduiSurface(
                        host = surfaces,
                        surfaceId = "s",
                        renderer = ComposeFoundationRenderer,
                    )
                }
        }
        assertTrue("lbl" in drawn.texts() && "leaf" in drawn.texts(), drawn.texts().toString())
        assertTrue(elapsed < 60.seconds, "took $elapsed")

        // The walk alone: every theme layer of a component's type is a place its children can come
        // from.
        val state = assertNotNull(surfaces.getSurface("s"))
        assertTrue(
            hasDeepSubtree(
                "c",
                MAX_STRETCH_SUBTREE_LEVELS,
                state.components::containsKey,
                state::childSources,
            )
        )
        assertFalse(
            hasDeepSubtree(
                "lbl",
                MAX_STRETCH_SUBTREE_LEVELS,
                state.components::containsKey,
                state::childSources,
            )
        )
    }

    /**
     * A stretched row whose intrinsic height does not fit the constraint encoding, under a parent
     * with no height limit.
     */
    @Test
    fun aRowTallerThanConstraintsCanHoldDoesNotThrow() {
        val frame =
            surface(
                400,
                400,
                node("root", "List", ids("row")),
                node("row", "Row", ids("a", "b")),
                node("a", "Text", "text" to str("x".repeat(15_000)), weightOne),
                node("b", "Text", "text" to str("b"), "weight" to JsonPrimitive(400)),
            )
        assertTrue("b" in frame.texts())
    }

    /**
     * A column that nothing stretches is sized to its children; a tab row and a slider must not
     * collapse in it.
     */
    @Test
    fun tabsAndSliderTakeTheWidthAnUnstretchedColumnCanGet() {
        with(
            surface(
                400,
                300,
                node("root", "Row", ids("col")),
                node("col", "Column", ids("tabs", "side")),
                *tabs,
            )
        ) {
            assertEquals(400, tabRowWidth())
            assertFillsWidth(400, slider())
        }
        val loose =
            surface(
                400,
                300,
                node("root", "Row", ids("col")),
                node("col", "Column", ids("volume", "slider")),
                text("volume"),
                node("slider", "Slider", "value" to JsonPrimitive(3), "max" to JsonPrimitive(10)),
            )
        assertFillsWidth(400, loose.slider()) // not as narrow as its label
        // Under a parent with no width limit there is no width to take: Material's tab row would
        // throw, so it gets 360.
        val unbounded =
            surface(
                400,
                300,
                node("root", "Row", ids("col")),
                node("col", "Column", ids("tabs", "side")),
                *tabs,
            ) { content ->
                Box(Modifier.horizontalScroll(rememberScrollState())) { content() }
            }
        assertEquals(360, unbounded.tabRowWidth())
        val inHorizontalList =
            surface(
                400,
                300,
                node("root", "List", ids("tabs", "side"), "direction" to str("horizontal")),
                *tabs,
            )
        assertEquals(360, inHorizontalList.tabRowWidth())
        assertFillsWidth(360, inHorizontalList.slider())
    }

    @Test
    fun tabsInAStretchedRowGiveTheRowTheirHeight() {
        with(
            surface(
                400,
                300,
                node("root", "Column", ids("row")),
                node("row", "Row", ids("tabs", "side")),
                *tabs,
            )
        ) {
            val lowestTabsContent = slider().let { it.top + it.size.height }
            val rowHeight = text("side").size.height
            assertTrue(lowestTabsContent in 60 until 200, "tabs content ends at $lowestTabsContent")
            assertTrue(
                rowHeight in lowestTabsContent..lowestTabsContent + 8,
                "the sibling is $rowHeight tall; the tabs need $lowestTabsContent",
            )
        }
    }

    @Test
    fun aChildThatThrowsOnAnUnlimitedSizeSwitchesStretchOff() {
        var request: StretchRequest? = StretchRequest(StretchAxis.Height, emptySet())
        frame(200, 100) {
            val session = remember { StretchSession(null) }
            val (stretch, sizing) = rememberStretch(StretchAxis.Height, enabled = true, session)
            request = stretch
            ComposeRow(sizing) {
                Layout(content = { M3Text("needs a limit") }) { measurables, constraints ->
                    require(constraints.hasBoundedWidth) {
                        "cannot be measured without a width limit"
                    }
                    val placeable = measurables.single().measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
            }
        }
        assertNull(request)
    }

    /**
     * Every level asks here and there is no component graph to refuse it: only the session's
     * [BoundedIntrinsics] keeps this fast.
     */
    @Composable
    private fun Nest(level: Int, depth: Int, session: StretchSession) {
        val (_, sizing) =
            rememberStretch(
                if (level % 2 == 0) StretchAxis.Width else StretchAxis.Height,
                enabled = true,
                session,
            )
        val content: @Composable () -> Unit = {
            M3Text("n$level")
            if (level < depth) Nest(level + 1, depth, session)
        }
        if (level % 2 == 0) ComposeColumn(sizing.then(session.bounded)) { content() }
        else ComposeRow(sizing.then(session.bounded)) { content() }
    }

    @Test(timeout = 120_000)
    fun theIntrinsicQuestionStopsAfterEightContainersWhateverAsks() {
        lateinit var drawn: Frame
        // Unbounded, 40 asking levels would take hours; the bound only has to tell that apart from
        // a bounded pass.
        val elapsed = measureTime {
            drawn = frame(4000, 4000) { Nest(0, 40, remember { StretchSession(null) }) }
        }
        assertTrue("n40" in drawn.texts())
        assertTrue(elapsed < 60.seconds, "took $elapsed")
    }

    /** The bound is exact: a leaf under 8 bounded containers is asked, one under 9 is not. */
    @Test
    fun theIntrinsicBoundCutsOffAtTheNinthContainer() {
        @Composable
        fun Wrapped(session: StretchSession, levels: Int) {
            if (levels == 0) Box(Modifier.size(10.dp))
            else Box(Modifier.then(session.bounded)) { Wrapped(session, levels - 1) }
        }
        fun widthUnder(levels: Int): Int {
            var width = -1
            frame(400, 400) {
                val session = remember { StretchSession(null) }
                Box(Modifier.width(IntrinsicSize.Max).onSizeChanged { width = it.width }) {
                    Wrapped(session, levels)
                }
            }
            return width
        }
        assertEquals(10, widthUnder(MAX_STRETCH_SUBTREE_LEVELS), "the eighth container asks")
        assertEquals(0, widthUnder(MAX_STRETCH_SUBTREE_LEVELS + 1), "the ninth answers zero")
    }

    @Test
    fun aStretchSessionIsSharedWithinASurfaceAndNewForAnotherOne() {
        val other =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        other.apply(
            CreateSurface("o", components = listOf(node("root", "Column", ids("t")), text("t")))
        )
        val provided = StretchSession(null)
        val foreign = StretchSession(assertNotNull(other.getSurface("o")))
        lateinit var shared: StretchSession
        lateinit var fresh: StretchSession
        frame(100, 100) {
            CompositionLocalProvider(LocalStretchSession provides provided) {
                shared = rememberStretchSession()
            }
            CompositionLocalProvider(LocalStretchSession provides foreign) {
                fresh = rememberStretchSession()
            }
        }
        assertTrue(shared === provided, "the session of this surface is inherited")
        assertTrue(fresh !== foreign && fresh.state == null, "another surface's session is not")
    }

    /** Chains the security review of PR #558 used: child ids that are not JSON strings. */
    @Test
    fun chainsLinkedByNumbersAndLiteralsAreBoundedToo() {
        fun link(id: String): JsonElement =
            when (id) {
                "null" -> kotlinx.serialization.json.JsonNull
                "true",
                "false" -> JsonPrimitive(id.toBoolean())
                else -> id.toIntOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(id)
            }
        fun oddChain(idOf: (Int) -> String): Array<JsonObject> {
            val depth = 40
            val containers =
                (0 until depth).map { level ->
                    val next = if (level == depth - 1) "leaf" else idOf(level + 1)
                    node(
                        if (level == 0) "root" else idOf(level),
                        if (level % 2 == 0) "Column" else "Row",
                        "children" to
                            buildJsonArray {
                                add(str("t$level"))
                                add(link(next))
                            },
                    )
                }
            return (containers + (0 until depth).map { text("t$it") } + text("leaf")).toTypedArray()
        }
        for (ids in
            listOf<(Int) -> String>(
                { "$it" },
                {
                    when (it) {
                        6 -> "null"
                        12 -> "true"
                        18 -> "false"
                        else -> "c$it"
                    }
                },
            )) {
            lateinit var drawn: Frame
            val elapsed = measureTime { drawn = surface(4000, 4000, *oddChain(ids)) }
            assertTrue("leaf" in drawn.texts(), drawn.texts().takeLast(3).toString())
            assertTrue(elapsed < 60.seconds, "took $elapsed")
        }
    }

    private fun chain(depth: Int): Array<JsonObject> {
        val containers =
            (0 until depth).map { level ->
                node(
                    if (level == 0) "root" else "c$level",
                    if (level % 2 == 0) "Column" else "Row",
                    ids("t$level", if (level == depth - 1) "leaf" else "c${level + 1}"),
                )
            }
        return (containers + (0 until depth).map { text("t$it") } + text("leaf")).toTypedArray()
    }

    /**
     * Compose answers an intrinsic query on alternating rows and columns in time exponential in
     * their depth (measured at about 1.6x per level: 42 s at 28 levels with every container
     * asking), so only a container with a shallow subtree asks.
     */
    @Test(timeout = 120_000)
    fun deeplyNestedContainersRenderWithoutTheExponentialMeasurement() {
        lateinit var drawn: Frame
        // Unbounded, 40 levels would take hours; the bound only has to tell that apart from a
        // bounded pass.
        val elapsed = measureTime { drawn = surface(4000, 4000, *chain(40)) }
        assertTrue("leaf" in drawn.texts())
        assertTrue(elapsed < 60.seconds, "took $elapsed")
        with(drawn) {
            assertEquals(
                4000,
                text("t0").size.width,
                "the root column's width is fixed by the surface, so it stretches at any depth",
            )
        }
    }

    @Test
    fun aRowWithADeepSubtreeKeepsItsChildrenAtTheirOwnHeight() {
        fun rowOver(levels: Int): Frame {
            // root Column -> row -> (label, a chain of `levels` single-child columns ending in
            // three stacked texts)
            val columns =
                (1..levels).map {
                    node(
                        "d$it",
                        "Column",
                        if (it == levels) ids("x", "y", "z") else ids("d${it + 1}"),
                    )
                }
            return surface(
                400,
                300,
                node("root", "Column", ids("row")),
                node("row", "Row", ids("label", "d1")),
                text("label"),
                *columns.toTypedArray(),
                text("x"),
                text("y"),
                text("z"),
            )
        }
        with(rowOver(MAX_STRETCH_SUBTREE_LEVELS - 1)) {
            assertEquals(text("z").bottom - text("x").top, text("label").size.height)
        }
        with(rowOver(MAX_STRETCH_SUBTREE_LEVELS)) {
            assertTrue(
                text("label").size.height < text("z").bottom - text("x").top,
                "a row over the limit must not ask",
            )
            assertTrue(
                text("z").bottom < 150,
                "and its children must not fill the parent's height either",
            )
        }
    }

    @Test
    fun subtreeDepthIsBoundedWorkOnAnyGraph() {
        fun graph(vararg nodes: JsonObject) = nodes.associateBy {
            (it["id"] as JsonPrimitive).content
        }
        val line =
            graph(
                *(0..9).map { node("n$it", "Column", ids("n${it + 1}")) }.toTypedArray(),
                text("n10"),
            )
        assertFalse(
            hasDeepSubtree("n2", 8, line::containsKey) { line[it]?.let(::listOf) },
            "n2 has 8 levels below it",
        )
        assertTrue(
            hasDeepSubtree("n1", 8, line::containsKey) { line[it]?.let(::listOf) },
            "n1 has 9",
        )
        assertFalse(
            hasDeepSubtree("n10", 0, line::containsKey) { line[it]?.let(::listOf) },
            "a leaf",
        )
        assertFalse(hasDeepSubtree("missing", 8, line::containsKey) { line[it]?.let(::listOf) })

        val cycle = graph(node("a", "Column", ids("b")), node("b", "Row", ids("a")))
        assertTrue(
            hasDeepSubtree("a", 8, cycle::containsKey) { cycle[it]?.let(::listOf) },
            "a cycle counts as deep",
        )
        val self = graph(node("a", "Column", ids("a")))
        assertFalse(
            hasDeepSubtree("a", 8, self::containsKey) { self[it]?.let(::listOf) },
            "a component's own id is not a child",
        )

        // 30 components that each list the next one twice hold 2^30 paths; the walk visits each
        // once per level.
        val lattice =
            graph(
                *(0 until 30)
                    .map { node("l$it", "Column", ids("l${it + 1}", "l${it + 1}")) }
                    .toTypedArray(),
                text("l30"),
            )
        var lookups = 0
        assertTrue(
            hasDeepSubtree("l0", 8, lattice::containsKey) {
                lookups++
                lattice[it]?.let(::listOf)
            }
        )
        assertTrue(lookups < 100, "$lookups lookups")

        val slots =
            graph(
                node("card", "Card", "child" to str("tabs")),
                node(
                    "tabs",
                    "Tabs",
                    "tabs" to
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("title", str("leaf"))
                                    put("child", str("leaf"))
                                }
                            )
                        },
                ),
                node(
                    "list",
                    "List",
                    "children" to
                        buildJsonObject {
                            put("componentId", str("card"))
                            put("path", str("/items"))
                        },
                ),
                text("leaf"),
            )
        assertTrue(
            hasDeepSubtree("list", 2, slots::containsKey) { slots[it]?.let(::listOf) },
            "a template, a child and a tab's child are each one level",
        )
        assertFalse(hasDeepSubtree("list", 3, slots::containsKey) { slots[it]?.let(::listOf) })

        // The renderer reads a child id from any primitive, so a number, null, true and false are
        // edges too.
        val odd =
            graph(
                node("top", "Column", "children" to buildJsonArray { add(JsonPrimitive(1)) }),
                node(
                    "1",
                    "Row",
                    "children" to buildJsonArray { add(kotlinx.serialization.json.JsonNull) },
                ),
                node("null", "Column", "children" to buildJsonArray { add(JsonPrimitive(true)) }),
                node("true", "Row", "children" to buildJsonArray { add(JsonPrimitive(false)) }),
                text("false"),
            )
        assertTrue(hasDeepSubtree("top", 3, odd::containsKey) { odd[it]?.let(::listOf) })
        assertFalse(hasDeepSubtree("top", 4, odd::containsKey) { odd[it]?.let(::listOf) })
    }

    /** Draws [content] in a scene that stays open for the caller to render again and to click. */
    private fun liveScene(width: Int, height: Int, content: @Composable () -> Unit) =
        ImageComposeScene(width, height, Density(1f), Dispatchers.Unconfined) {
            MaterialTheme(content = content)
        }

    /** Renders [scene] at [nanos] and reads the frame while the scene is live. */
    private fun frameAt(scene: ImageComposeScene, width: Int, height: Int, nanos: Long): Frame =
        FallbackLog().use { fallbacks ->
            val bitmap = Bitmap.makeFromImage(scene.render(nanos))
            val pixels = IntArray(width * height) { bitmap.getColor(it % width, it / width) }
            assertFalse(errorBoxRed in pixels, "a component drew the runtime's error box")
            fallbacks.assertNone()
            Frame(
                scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = false) },
                pixels,
                width,
            )
        }

    @Test
    fun theSubtreeHeightsAreComputedOncePerUpdateNotPerContainer() {
        val rows = (0 until 20).map { "r$it" }
        val components =
            arrayOf(node("root", "Column", ids(*rows.toTypedArray()))) +
                rows.map { node(it, "Row", ids("t$it")) } +
                rows.map { text("t$it") }
        val surfaces =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        surfaces.apply(CreateSurface("s", components = components.toList()))
        val session = StretchSession(assertNotNull(surfaces.getSurface("s")))
        val scene =
            liveScene(400, 800) {
                CompositionLocalProvider(LocalStretchSession provides session) {
                    SduiSurface(
                        host = surfaces,
                        surfaceId = "s",
                        renderer = ComposeFoundationRenderer,
                    )
                }
            }
        try {
            frameAt(scene, 400, 800, 0)
            frameAt(scene, 400, 800, 16_000_000)
            assertEquals(1, session.subtreeHeightRuns, "21 containers share one computation")

            surfaces.apply(UpdateComponents("s", listOf(text("t0", "changed"))))
            frameAt(scene, 400, 800, 32_000_000)
            frameAt(scene, 400, 800, 48_000_000)
            assertEquals(2, session.subtreeHeightRuns, "a components update adds one")

            surfaces.apply(UpdateDataModel("s", "/x", str("v")))
            frameAt(scene, 400, 800, 64_000_000)
            frameAt(scene, 400, 800, 80_000_000)
            assertEquals(2, session.subtreeHeightRuns, "the data model is never read")

            val state = assertNotNull(surfaces.getSurface("s"))
            state.updateTheme(ThemeSpec(mode = ThemeMode.LIGHT))
            frameAt(scene, 400, 800, 96_000_000)
            frameAt(scene, 400, 800, 112_000_000)
            assertEquals(3, session.subtreeHeightRuns, "a theme update adds one")
        } finally {
            scene.close()
        }
    }

    /**
     * Two surfaces whose containers are added in turn: each keeps its own session, so there is no
     * slot to switch, and an update to one surface costs one computation there and none in the
     * other (the security review of PR #1252: a container that kept its first computation made
     * every later update run once per such computation).
     */
    @Test
    fun interleavedSurfacesDoNotAccumulateComputations() {
        val surfaces =
            SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
        for (s in listOf("a", "b")) {
            surfaces.apply(
                CreateSurface(
                    s,
                    components =
                        listOf(
                            node("root", "Column", ids("r0")),
                            node("r0", "Row", ids("t0")),
                            text("t0"),
                        ),
                )
            )
        }
        val sessionA = StretchSession(assertNotNull(surfaces.getSurface("a")))
        val sessionB = StretchSession(assertNotNull(surfaces.getSurface("b")))
        val scene =
            liveScene(400, 800) {
                ComposeColumn {
                    CompositionLocalProvider(LocalStretchSession provides sessionA) {
                        SduiSurface(
                            host = surfaces,
                            surfaceId = "a",
                            renderer = ComposeFoundationRenderer,
                        )
                    }
                    CompositionLocalProvider(LocalStretchSession provides sessionB) {
                        SduiSurface(
                            host = surfaces,
                            surfaceId = "b",
                            renderer = ComposeFoundationRenderer,
                        )
                    }
                }
            }
        var nanos = 0L
        fun frames() {
            repeat(2) {
                frameAt(scene, 400, 800, nanos)
                nanos += 16_000_000
            }
        }
        try {
            frames()
            for (i in 1..4) {
                for (s in listOf("a", "b")) {
                    val rows = (0..i).map { "r$it" }
                    surfaces.apply(
                        UpdateComponents(
                            s,
                            listOf(
                                node("root", "Column", ids(*rows.toTypedArray())),
                                node("r$i", "Row", ids("t$i")),
                                text("t$i"),
                            ),
                        )
                    )
                    frames()
                }
            }
            surfaces.apply(UpdateComponents("a", listOf(text("t0", "first"))))
            frames()
            val beforeA = sessionA.subtreeHeightRuns
            val beforeB = sessionB.subtreeHeightRuns
            surfaces.apply(UpdateComponents("a", listOf(text("t0", "second"))))
            frames()
            assertEquals(1, sessionA.subtreeHeightRuns - beforeA, "one computation per update of a")
            assertEquals(0, sessionB.subtreeHeightRuns - beforeB, "none in b")
        } finally {
            scene.close()
        }
    }

    /** Counts the entries read from it. */
    private class CountingList(private val entries: List<JsonElement>) :
        AbstractList<JsonElement>() {
        var reads = 0
        override val size: Int
            get() = entries.size

        override fun get(index: Int): JsonElement {
            reads++
            return entries[index]
        }
    }

    /** Counts the entries stepped over by walks of it. */
    private class CountingMap(private val content: Map<String, JsonElement>) :
        AbstractMap<String, JsonElement>() {
        var steps = 0
        override val entries: Set<Map.Entry<String, JsonElement>>
            get() =
                object : AbstractSet<Map.Entry<String, JsonElement>>() {
                    override val size: Int
                        get() = content.size

                    override fun iterator(): Iterator<Map.Entry<String, JsonElement>> {
                        val inner = content.entries.iterator()
                        return object : Iterator<Map.Entry<String, JsonElement>> {
                            override fun hasNext() = inner.hasNext()

                            override fun next(): Map.Entry<String, JsonElement> {
                                steps++
                                return inner.next()
                            }
                        }
                    }
                }
    }

    /** Asserts that the shared computation answers as [hasDeepSubtree] does, for every limit. */
    private fun assertAgrees(graph: Map<String, JsonObject>, name: String) {
        val props: (String) -> List<JsonObject>? = { graph[it]?.let(::listOf) }
        for (limit in 0..9) {
            val shared = subtreeHeights(graph.keys, limit, graph::containsKey, props)
            for (id in graph.keys + "missing") {
                assertEquals(
                    hasDeepSubtree(id, limit, graph::containsKey, props),
                    shared.isDeep(id),
                    "$name: $id at limit $limit",
                )
            }
        }
    }

    private fun graphOf(vararg nodes: JsonObject) = nodes.associateBy {
        (it["id"] as JsonPrimitive).content
    }

    @Test
    fun subtreeHeightsAgreeWithTheWalkForEveryComponent() {
        assertAgrees(
            graphOf(
                *(0..9).map { node("n$it", "Column", ids("n${it + 1}")) }.toTypedArray(),
                text("n10"),
            ),
            "line",
        )
        assertAgrees(graphOf(node("a", "Column", ids("b")), node("b", "Row", ids("a"))), "cycle")
        assertAgrees(graphOf(node("a", "Column", ids("a"))), "self")
        val lattice =
            graphOf(
                *(0 until 30)
                    .map { node("l$it", "Column", ids("l${it + 1}", "l${it + 1}")) }
                    .toTypedArray(),
                text("l30"),
            )
        assertAgrees(lattice, "lattice")
        var lookups = 0
        subtreeHeights(lattice.keys, 8, lattice::containsKey) {
            lookups++
            lattice[it]?.let(::listOf)
        }
        assertTrue(lookups <= 31, "$lookups props calls for 31 components")

        assertAgrees(
            graphOf(
                node("card", "Card", "child" to str("tabs")),
                node(
                    "tabs",
                    "Tabs",
                    "tabs" to
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("title", str("leaf"))
                                    put("child", str("leaf"))
                                }
                            )
                        },
                ),
                node(
                    "list",
                    "List",
                    "children" to
                        buildJsonObject {
                            put("componentId", str("card"))
                            put("path", str("/items"))
                        },
                ),
                text("leaf"),
            ),
            "slots",
        )
        assertAgrees(
            graphOf(
                node("top", "Column", "children" to buildJsonArray { add(JsonPrimitive(1)) }),
                node(
                    "1",
                    "Row",
                    "children" to buildJsonArray { add(kotlinx.serialization.json.JsonNull) },
                ),
                node("null", "Column", "children" to buildJsonArray { add(JsonPrimitive(true)) }),
                node("true", "Row", "children" to buildJsonArray { add(JsonPrimitive(false)) }),
                text("false"),
            ),
            "odd links",
        )

        // 9 components of 10,000 values each: under the budget alone, over it summed.
        val heavy =
            graphOf(
                *(0 until 9)
                    .map { level ->
                        node(
                            "h$level",
                            "Column",
                            "children" to
                                buildJsonArray {
                                    if (level < 8) add(str("h${level + 1}"))
                                    repeat(9_999) { add(str("x")) }
                                },
                        )
                    }
                    .toTypedArray()
            )
        assertAgrees(heavy, "heavy chain")

        // Layers of 20 components, each listing all 20 of the next layer.
        fun layers(count: Int): Map<String, JsonObject> =
            (0 until count * 20).associate { i ->
                val next = (i / 20 + 1) * 20
                "c$i" to
                    node(
                        "c$i",
                        "Column",
                        *(if (next < count * 20)
                            arrayOf(ids(*(next until next + 20).map { "c$it" }.toTypedArray()))
                        else emptyArray()),
                    )
            }
        for (count in listOf(9, 10)) {
            val wide = layers(count)
            assertAgrees(wide, "$count layers of 20")
            val props: (String) -> List<JsonObject>? = { wide[it]?.let(::listOf) }
            val shared = subtreeHeights(wide.keys, 8, wide::containsKey, props)
            for (id in wide.keys) shared.isDeep(id)
            if (count == 9) {
                assertTrue(shared.fallbackAnswers.isNotEmpty(), "9 layers reach the fallback")
            }
            for (id in shared.fallbackAnswers.keys) {
                assertTrue(
                    shared.pathSums.getValue(id) > MAX_STRETCH_VISITS &&
                        shared.heights.getValue(id) <= 8,
                    "$id ran the walk without needing it",
                )
            }
        }

        // One component with more than the budget of values: the shared pass stops reading it.
        val arrays = List(100) { CountingList(List(1_000) { JsonPrimitive("x") }) }
        val nested =
            node(
                "big",
                "Column",
                *arrays.mapIndexed { i, a -> "a$i" to JsonArray(a) }.toTypedArray(),
            )
        val big = mapOf("big" to nested)
        val shared = subtreeHeights(big.keys, 8, big::containsKey) { big[it]?.let(::listOf) }
        assertTrue(arrays.sumOf { it.reads } <= MAX_STRETCH_VISITS, "${arrays.sumOf { it.reads }}")
        assertTrue(shared.isDeep("big"))
        val wideMap = CountingMap((0 until 100_000).associate { "k$it" to JsonPrimitive("x") })
        val wideSources = mapOf("wide" to JsonObject(wideMap))
        val wideShared =
            subtreeHeights(wideSources.keys, 8, wideSources::containsKey) {
                wideSources[it]?.let(::listOf)
            }
        assertEquals(0, wideMap.steps, "a property object past the budget is not stepped over")
        assertTrue(wideShared.isDeep("wide"))

        // The 85,000-entry junk root of ArrayReadBoundTest: charged before any entry is read.
        val junk = CountingList(List(85_000) { JsonObject(emptyMap()) })
        val junkGraph = mapOf("root" to node("root", "Column", "children" to JsonArray(junk)))
        val junkShared =
            subtreeHeights(junkGraph.keys, 8, junkGraph::containsKey) {
                junkGraph[it]?.let(::listOf)
            }
        assertEquals(0, junk.reads, "the shared pass reads no entry of the junk root")
        assertTrue(junkShared.isDeep("root"))
    }

    @Test
    fun aModalsStretchedContentIsAsWideAsTheDialog() {
        fun draw(contentAlign: Array<Pair<String, JsonElement>>): Frame {
            val surfaces =
                SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
            surfaces.apply(
                CreateSurface(
                    "s",
                    components =
                        listOf(
                            node("root", "Column", ids("modal")),
                            node(
                                "modal",
                                "Modal",
                                "trigger" to str("open"),
                                "content" to str("col"),
                            ),
                            text("open"),
                            node("col", "Column", ids("hi", "long"), *contentAlign),
                            text("hi"),
                            text("long", "a longer line"),
                        ),
                )
            )
            val scene =
                liveScene(800, 600) {
                    SduiSurface(
                        host = surfaces,
                        surfaceId = "s",
                        renderer = ComposeFoundationRenderer,
                    )
                }
            try {
                scene.render(0)
                val trigger = frameAt(scene, 800, 600, 16_000_000).text("open")
                val at = trigger.boundsInRoot.center
                scene.sendPointerEvent(PointerEventType.Move, Offset(at.x, at.y))
                scene.sendPointerEvent(PointerEventType.Press, Offset(at.x, at.y))
                scene.render(32_000_000)
                scene.sendPointerEvent(PointerEventType.Release, Offset(at.x, at.y))
                scene.render(48_000_000)
                return frameAt(scene, 800, 600, 64_000_000)
            } finally {
                scene.close()
            }
        }
        with(draw(emptyArray())) {
            assertTrue("Close" in texts(), texts().toString())
            val hi = text("hi").size.width
            assertEquals(text("a longer line").size.width, hi, "stretched content is as wide")
            assertTrue(hi >= 232, "hi is $hi px wide")
        }
        with(draw(arrayOf("align" to str("start")))) {
            assertTrue(text("hi").size.width < 100, "the control: align start")
        }
    }

    /** Draws `Lazy` as a `BoxWithConstraints`, which cannot answer an intrinsic question. */
    private object WithLazyComponent : CatalogRenderer {
        override val catalogId = ComposeFoundationRenderer.catalogId
        override val supportedComponentNames =
            ComposeFoundationRenderer.supportedComponentNames + "Lazy"

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            if (node.component == "Lazy") BoxWithConstraints { M3Text("lazy") }
            else ComposeFoundationRenderer.Render(node, scope)
        }
    }

    @Test
    fun aRowFillsItsSlotForOneFrameBeforeASubtreeWithoutIntrinsicsSwitchesStretchOff() {
        fun heights(lazy: JsonObject): Pair<Int, Int> {
            val surfaces =
                SurfaceHost(validationMode = ValidationMode.LENIENT, limits = SurfaceHostLimits())
            surfaces.apply(
                CreateSurface(
                    "s",
                    components =
                        listOf(
                            node("root", "Column", ids("row")),
                            node("row", "Row", ids("plain", "lazy")),
                            text("plain"),
                            lazy,
                        ),
                )
            )
            val scene =
                liveScene(400, 100) {
                    SduiSurface(host = surfaces, surfaceId = "s", renderer = WithLazyComponent)
                }
            try {
                val first =
                    frameAt(scene, 400, 100, 0).let { with(it) { text("plain").size.height } }
                val second =
                    frameAt(scene, 400, 100, 16_000_000).let {
                        with(it) { text("plain").size.height }
                    }
                return first to second
            } finally {
                scene.close()
            }
        }
        val (first, second) = heights(node("lazy", "Lazy"))
        assertEquals(100, first, "the first frame fills the slot")
        assertTrue(second < 50, "the second frame is $second px tall")
        val (controlFirst, controlSecond) = heights(text("lazy"))
        assertEquals(controlFirst, controlSecond)
        assertTrue(controlSecond < 50, "the control is $controlSecond px tall")
    }

    private val longMessage = "Enter a value here. ".repeat(6).trim()

    // The default error colour is the error box's pure red, which [frame] treats as a render error.
    private val darkRedErrors = buildJsonObject {
        put("colors", buildJsonObject { put("error", str("#B00020")) })
    }

    private fun checkedButton(failing: Boolean): JsonObject =
        node(
            "b",
            "Button",
            "child" to str("label"),
            "action" to
                buildJsonObject { put("event", buildJsonObject { put("name", str("go")) }) },
            *(if (failing)
                arrayOf(
                    "checks" to
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "condition",
                                        buildJsonObject {
                                            put("@call", str("required"))
                                            put(
                                                "args",
                                                buildJsonObject {
                                                    put(
                                                        "value",
                                                        buildJsonObject {
                                                            put("@path", str("/form/name"))
                                                        },
                                                    )
                                                },
                                            )
                                        },
                                    )
                                    put("message", str(longMessage))
                                }
                            )
                        }
                )
            else emptyArray()),
        )

    private fun buttonIn(container: JsonObject, failing: Boolean, vararg more: JsonObject) =
        arrayOf(container, checkedButton(failing), text("label", "Go"), *more)

    private val Frame.button: SemanticsNode
        get() = nodes.single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }

    @Test
    fun aButtonsCheckMessageWrapsWithinTheButtonsWidth() {
        fun draw(failing: Boolean) =
            surface(
                600,
                400,
                theme = darkRedErrors,
                components =
                    *buttonIn(
                        node("root", "Row", ids("b", "after"), "align" to str("start")),
                        failing,
                        text("after"),
                    ),
            )
        val control = with(draw(false)) { text("after").left - (button.size.width + button.left) }
        with(draw(true)) {
            val message = text(longMessage)
            assertTrue(message.size.width <= button.size.width, "message is wider than the button")
            assertTrue(message.top >= button.bottom, "message is above the button's bottom")
            assertEquals(control, text("after").left - (button.size.width + button.left), "root")
        }
    }

    @Test
    fun aStretchedButtonWithAFailingCheckStillFillsTheColumn() {
        with(
            surface(
                400,
                400,
                theme = darkRedErrors,
                components = *buttonIn(node("root", "Column", ids("b")), true),
            )
        ) {
            assertEquals(400, button.size.width)
            assertTrue(text(longMessage).size.width <= 400)
        }
    }

    @Test
    fun aButtonWithAFailingCheckDoesNotWidenItsColumn() {
        fun draw(failing: Boolean) =
            surface(
                600,
                400,
                theme = darkRedErrors,
                components =
                    *buttonIn(
                        node("root", "Row", ids("col"), "align" to str("start")),
                        failing,
                        node("col", "Column", ids("b")),
                    ),
            )
        val control = draw(false).button.size.width
        with(draw(true)) {
            assertEquals(control, button.size.width)
            assertTrue(text(longMessage).size.width <= button.size.width)
        }
    }

    @Test
    fun aButtonsWrappedMessageFitsTheRowsStretchedHeight() {
        with(
            surface(
                600,
                400,
                theme = darkRedErrors,
                components = *buttonIn(node("root", "Row", ids("b", "x")), true, text("x")),
            )
        ) {
            val message = text(longMessage)
            assertTrue(message.top >= button.bottom)
            assertTrue(message.bottom <= text("x").bottom, "message sticks out of the row")
        }
    }
}
