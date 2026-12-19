package dev.fediim.anysdui.compose.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.foundation.LocalImageHttpClient
import dev.fediim.anysdui.compose.markdown.anysdui.generated.ComposeMarkdownRenderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jetbrains.skia.Bitmap

/**
 * #1642: opt-in, bounded Markdown images. The parse rule, the count, the render (placeholder,
 * width, content description, wrapped link) and the host's consent for the component prop, against
 * a mock engine in an `ImageComposeScene`. The URLs are unique per test because the image cache is
 * process-wide.
 */
@OptIn(AnysduiInternalApi::class)
class MarkdownImageTest {

    private val green = 0xFF00FF00.toInt()
    private val blue = 0xFF0000FF.toInt()

    private fun png(rgb: Int, width: Int = 8, height: Int = 8): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until width) for (y in 0 until height) image.setRGB(x, y, rgb)
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    /** A mock engine that counts requests per URL and answers with [answer]. */
    private class Mock(
        val answer: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData
    ) {
        val requests = ConcurrentHashMap<String, AtomicInteger>()

        fun count(url: String): Int = requests[url]?.get() ?: 0

        val total: Int
            get() = requests.values.sumOf { it.get() }

        fun client(): HttpClient =
            HttpClient(
                MockEngine { request ->
                    requests.getOrPut(request.url.toString()) { AtomicInteger() }.incrementAndGet()
                    answer(request)
                }
            ) {
                followRedirects = false
            }
    }

    private fun greenMock(blueUrls: Set<String> = emptySet(), body: ByteArray = png(0x00FF00)) =
        Mock { request ->
            if (request.url.toString() in blueUrls) respond(png(0x0000FF)) else respond(body)
        }

    private class Frame(
        val pixels: IntArray,
        val width: Int,
        val texts: List<String>,
        val descriptions: List<String>,
        val clickable: Int,
        val tagTops: Map<String, Float>,
    ) {
        fun count(color: Int) = pixels.count { it == color }

        /** Width of the span of columns holding [color]. */
        fun extent(color: Int): Int {
            val columns = pixels.indices.filter { pixels[it] == color }.map { it % width }
            return if (columns.isEmpty()) 0 else columns.max() - columns.min() + 1
        }
    }

    private class Scene(
        val scene: ImageComposeScene,
        val width: Int,
        val height: Int,
    ) {
        fun capture(): Frame {
            val bitmap = Bitmap.makeFromImage(scene.render())
            val nodes: List<SemanticsNode> =
                scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
            return Frame(
                IntArray(width * height) { bitmap.getColor(it % width, it / width) },
                width,
                nodes.flatMap { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                },
                nodes.flatMap { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                },
                nodes.count { it.config.getOrNull(SemanticsActions.OnClick) != null },
                nodes
                    .mapNotNull { node ->
                        node.config.getOrNull(SemanticsProperties.TestTag)?.let {
                            it to node.boundsInRoot.top
                        }
                    }
                    .toMap(),
            )
        }

        suspend fun until(done: (Frame) -> Boolean): Frame {
            var frame = capture()
            while (!done(frame)) {
                delay(20)
                frame = capture()
            }
            return frame
        }

        /** Renders for [millis], so a request that would be made has been made. */
        suspend fun wait(millis: Long): Frame {
            val end = System.nanoTime() + millis * 1_000_000
            var frame = capture()
            while (System.nanoTime() < end) {
                delay(20)
                frame = capture()
            }
            return frame
        }

        fun click(at: Offset) {
            scene.sendPointerEvent(PointerEventType.Press, at)
            scene.sendPointerEvent(PointerEventType.Release, at)
        }
    }

    /**
     * Runs [block] on the scene's own thread, as the composition thread does in production;
     * `withTimeout` only stops a hang. No `LocalImageSourcePolicy` is provided.
     */
    private fun <T> withScene(
        mock: Mock,
        width: Int = 400,
        height: Int = 300,
        content: @Composable () -> Unit,
        block: suspend Scene.() -> T,
    ): T {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val client = mock.client()
        try {
            return runBlocking(dispatcher) {
                val scene =
                    ImageComposeScene(width, height, Density(1f), dispatcher) {
                        CompositionLocalProvider(LocalImageHttpClient provides client) {
                            MaterialTheme { content() }
                        }
                    }
                try {
                    withTimeout(30_000) { Scene(scene, width, height).block() }
                } finally {
                    scene.close()
                }
            }
        } finally {
            client.close()
            dispatcher.close()
        }
    }

    /**
     * [doc] with `loadImages` on beside a control that must load, so "no request" is not a hang.
     */
    private fun renderBoth(mock: Mock, off: String, control: String, loadOff: Boolean): Frame =
        withScene(
            mock,
            content = {
                Column {
                    Markdown(off, loadImages = loadOff)
                    Markdown(control, loadImages = true)
                }
            },
        ) {
            until { it.count(green) > 0 }
            wait(300)
        }

    // T1
    @Test
    fun withLoadImagesOffNothingIsRequestedAndTheAltTextShows() {
        val offUrl = "https://img.example.com/t1-off.png"
        val controlUrl = "https://img.example.com/t1-control.png"
        val mock = greenMock()
        val frame = renderBoth(mock, "![off]($offUrl)", "![on]($controlUrl)", loadOff = false)
        assertEquals(0, mock.count(offUrl))
        assertEquals(1, mock.count(controlUrl))
        assertTrue("off" in frame.texts, frame.texts.toString())
        assertFalse("off" in frame.descriptions, frame.descriptions.toString())
        assertTrue("on" in frame.descriptions)
    }

    // T2
    @Test
    fun withLoadImagesOnEachDistinctUrlIsRequestedOnceAndDrawn() {
        val a = "https://img.example.com/t2-a.png"
        val b = "https://img.example.com/t2-b.png"
        val mock = greenMock(blueUrls = setOf(b))
        val frame =
            withScene(
                mock,
                content = { Markdown("![a1]($a)\n\n![a2]($a)\n\n![b]($b)", loadImages = true) },
            ) {
                until { it.count(green) > 0 && it.count(blue) > 0 }
            }
        assertEquals(1, mock.count(a))
        assertEquals(1, mock.count(b))
        assertTrue(frame.count(green) > 0 && frame.count(blue) > 0)
    }

    // T3
    @Test
    fun recomposingTheTextDoesNotFetchTheImageAgain() {
        val url = "https://img.example.com/t3.png"
        val mock = greenMock()
        var text by mutableStateOf("![t3]($url)")
        withScene(mock, content = { Markdown(text, loadImages = true) }) {
            until { it.count(green) > 0 }
            for (more in listOf("![t3]($url)\n\nmore", "![t3]($url)\n\nmore\n\nmore")) {
                text = more
                Snapshot.sendApplyNotifications()
                val expected = more.split("\n\n").count { it == "more" }
                until { it.texts.count { t -> t == "more" } == expected && it.count(green) > 0 }
            }
            val frame = wait(300)
            assertEquals(1, mock.count(url))
            assertTrue(frame.count(green) > 0, "the image is still drawn")
        }
    }

    // T4
    @Test
    fun refusedUrlsMakeNoRequestAndShowTheirAltText() {
        val refused =
            listOf(
                "javascript:alert(1)",
                "data:image/png;base64,iVBORw0KGgo=",
                "/rel.png",
                "file:///x.png",
                "http://img.example.com/x.png",
                "https://127.0.0.1/x.png",
                "https://10.0.0.1/x.png",
                "https://a_b.example/x.png",
            )
        val controlUrl = "https://img.example.com/t4-control.png"
        val mock = greenMock()
        val doc =
            refused.mapIndexed { i, url -> "![refused$i]($url)" }.joinToString("\n\n") +
                "\n\n![control]($controlUrl)"
        val frame =
            withScene(mock, content = { Markdown(doc, loadImages = true) }) {
                until { it.count(green) > 0 }
                wait(300)
            }
        assertEquals(1, mock.total, mock.requests.keys.toString())
        assertEquals(1, mock.count(controlUrl))
        for (i in refused.indices) {
            assertTrue("refused$i" in frame.texts, "refused$i: ${frame.texts}")
            assertFalse("refused$i" in frame.descriptions)
        }
    }

    // T5
    @Test
    fun aNotFoundAndATooBigBodyEachMakeOneRequestAndShowTheAltText() {
        val notFound = "https://img.example.com/t5-404.png"
        val big = "https://img.example.com/t5-big.png"
        val controlUrl = "https://img.example.com/t5-control.png"
        val mock = Mock { request ->
            when (request.url.toString()) {
                notFound -> respondError(HttpStatusCode.NotFound)
                big -> respond(ByteArray(10 * 1024 * 1024 + 1))
                else -> respond(png(0x00FF00))
            }
        }
        val doc = "![gone]($notFound)\n\n![big]($big)\n\n![control]($controlUrl)"
        val frame =
            withScene(mock, content = { Markdown(doc, loadImages = true) }) {
                until { it.count(green) > 0 }
                wait(500)
            }
        assertEquals(1, mock.count(notFound))
        assertEquals(1, mock.count(big))
        for (alt in listOf("gone", "big")) {
            assertTrue(alt in frame.texts, frame.texts.toString())
            assertFalse(alt in frame.descriptions)
        }
    }

    // T6
    @Test
    fun atMostTwentyImagesAreRequestedInDocumentOrder() {
        assertEquals(20, MAX_MARKDOWN_IMAGES)
        for (count in listOf(20, 21, 25)) {
            val urls = List(count) { "https://img.example.com/t6-$count-$it.png" }
            val mock = greenMock()
            val doc = urls.mapIndexed { i, u -> "![alt$i]($u)" }.joinToString("\n\n")
            val frame =
                withScene(mock, height = 2000, content = { Markdown(doc, loadImages = true) }) {
                    until { it.descriptions.count { d -> d.startsWith("alt") } == 20 }
                    wait(300)
                }
            assertEquals(20, mock.total, "count $count")
            for (i in 20 until count) {
                assertEquals(0, mock.count(urls[i]))
                assertTrue("alt$i" in frame.texts, "alt$i")
            }
        }
    }

    @Test
    fun refusedImagesDoNotUseUpTheCountAndTheCountSpansBlocks() {
        val bad = List(5) { "![bad$it](javascript:x$it)" }.joinToString("\n\n")
        val good = List(20) { "![g$it](https://img.example.com/t6b-$it.png)" }
        val doc = bad + "\n\n" + good.joinToString("\n\n")
        val document = parseMarkdownDocument(doc)
        assertEquals(20, countImages(document.blocks))
        val mixed =
            parseMarkdownDocument(
                "> ![q](https://a.example/q.png)\n\n- ![l](https://a.example/l.png)\n\n" +
                    "| h |\n|---|\n| ![c](https://a.example/c.png) |\n\n" +
                    "# ![h](https://a.example/h.png)\n\n" +
                    List(17) { "![x$it](https://a.example/x$it.png)" }.joinToString("\n\n") +
                    "\n\n![late](https://a.example/late.png)"
            )
        assertEquals(20, countImages(mixed.blocks))
        val last = flatSpans(mixed.blocks).last { it.text == "late" }
        assertNull(last.image)
    }

    @Test
    fun theCountRunsInDocumentOrderAcrossBlocksAndATableCellNeverLoads() {
        val u = { name: String -> "https://img.example.com/t6c-$name.png" }
        val doc =
            "> ![q](${u("q")})\n\n- ![l](${u("l")})\n\n" +
                "| h |\n|---|\n| ![c](${u("c")}) |\n\n" +
                "# ![h](${u("h")})\n\n" +
                List(17) { "![x$it](${u("x$it")})" }.joinToString("\n\n")
        val mock = greenMock()
        val frame =
            withScene(mock, height = 3000, content = { Markdown(doc, loadImages = true) }) {
                until { it.descriptions.size == 19 }
                wait(300)
            }
        // c takes a slot in the count of 20 but, in a table cell, shows its alt text and loads
        // nothing; x16 is the 21st image.
        val requested = mock.requests.keys.toSet()
        assertEquals(
            (listOf("q", "l", "h") + List(16) { "x$it" }).map(u).toSet(),
            requested,
            requested.toString(),
        )
        assertEquals(0, mock.count(u("c")))
        assertEquals(0, mock.count(u("x16")))
        assertTrue("c" in frame.texts && "x16" in frame.texts, frame.texts.toString())
        assertFalse("c" in frame.descriptions)
    }

    // L16: with loadImages on, a table cell image makes no request and shows its alt text.
    @Test
    fun anImageInATableCellMakesNoRequestAndShowsItsAltText() {
        val cell = "https://img.example.com/t-cell.png"
        val controlUrl = "https://img.example.com/t-cell-control.png"
        val mock = greenMock()
        val doc = "| h |\n|---|\n| ![cellalt]($cell) |\n\n![control]($controlUrl)"
        val frame =
            withScene(mock, content = { Markdown(doc, loadImages = true) }) {
                until { it.count(green) > 0 }
                wait(300)
            }
        assertEquals(0, mock.count(cell))
        assertEquals(1, mock.count(controlUrl))
        assertTrue("cellalt" in frame.texts, frame.texts.toString())
        assertFalse("cellalt" in frame.descriptions)
    }

    private fun flatSpans(blocks: List<MdBlock>): List<MdSpan> = blocks.flatMap { block ->
        when (block) {
            is MdBlock.Heading -> block.spans
            is MdBlock.Paragraph -> block.spans
            is MdBlock.Quote -> flatSpans(block.blocks)
            is MdBlock.ListBlock -> block.items.flatMap { flatSpans(it.blocks) }
            is MdBlock.Table -> (block.header + block.rows.flatten()).flatten()
            else -> emptyList()
        }
    }

    private fun countImages(blocks: List<MdBlock>): Int =
        flatSpans(blocks).count { it.image != null }

    // T7
    @Test
    fun eachDrawnImageHasItsAltTextAsItsContentDescription() {
        val a = "https://img.example.com/t7-a.png"
        val b = "https://img.example.com/t7-b.png"
        val frame =
            withScene(
                greenMock(),
                content = { Markdown("![one]($a)\n\n![a *b*]($b)", loadImages = true) },
            ) {
                until { it.descriptions.size == 2 }
            }
        assertEquals(listOf("a b", "one"), frame.descriptions.sorted())
    }

    // T8
    @Test
    fun aWrappedImageStaysALinkAndOnlyAnAcceptedOneIs() {
        val url = "https://img.example.com/t8.png"
        val clicked = mutableListOf<String>()
        val frame =
            withScene(
                greenMock(),
                content = {
                    Markdown(
                        "[![wrapped]($url)](https://example.com/)",
                        onLinkClick = { clicked += it },
                        loadImages = true,
                    )
                },
            ) {
                until { it.count(green) > 0 }
                click(Offset(4f, 4f))
                capture()
            }
        assertEquals(listOf("https://example.com/"), clicked)
        assertTrue(frame.clickable >= 1)

        val bad =
            withScene(
                greenMock(),
                content = {
                    Markdown(
                        "[![bad]($url)](javascript:alert(1))",
                        onLinkClick = { clicked += it },
                        loadImages = true,
                    )
                },
            ) {
                until { it.count(green) > 0 }
            }
        assertEquals(0, bad.clickable)

        val off =
            withScene(
                greenMock(),
                content = {
                    Markdown(
                        "[![off]($url)](https://example.com/)",
                        onLinkClick = { clicked += it },
                        loadImages = false,
                    )
                },
            ) {
                until { "off" in it.texts }
            }
        assertEquals(1, off.clickable, "the alt text of an unloaded wrapped image is the link")
    }

    // T9
    @Test
    fun theAltTextHoldsA48PixelBoxWhileLoadingAndTheImageIsBoundedByTheWidth() {
        val url = "https://img.example.com/t9-wait.png"
        val release = CompletableDeferred<Unit>()
        val mock = Mock {
            release.await()
            respond(png(0x00FF00))
        }
        withScene(
            mock,
            content = {
                Column {
                    Markdown("![waiting]($url)", loadImages = true)
                    Box(Modifier.size(10.dp).background(Color.Red).testTag("mark"))
                }
            },
        ) {
            val loading = until { "waiting" in it.texts && "mark" in it.tagTops }
            assertEquals(48f, loading.tagTops.getValue("mark"))
            release.complete(Unit)
            until { it.count(green) > 0 }
        }

        val wide = "https://img.example.com/t9-wide.png"
        val small = "https://img.example.com/t9-small.png"
        val sizes = Mock { request ->
            if (request.url.toString() == wide) respond(png(0x00FF00, 800, 10))
            else respond(png(0x00FF00, 8, 8))
        }
        val wideFrame =
            withScene(sizes, content = { Markdown("![w]($wide)", loadImages = true) }) {
                until { it.count(green) > 0 }
            }
        assertTrue(wideFrame.extent(green) in 399..400, "${wideFrame.extent(green)}")
        val smallFrame =
            withScene(sizes, content = { Markdown("![s]($small)", loadImages = true) }) {
                until { it.count(green) > 0 }
            }
        assertEquals(8, smallFrame.extent(green))
    }

    // T10
    @Test
    fun theParseOffersOnlyAcceptedDestinationsOfInlineImages() {
        val rejected =
            listOf(
                "javascript:alert(1)",
                "data:image/png;base64,iVBOR",
                "/rel.png",
                "file:///x.png",
                "https://a_b.example/x.png",
                "https://a.example/" + "x".repeat(8_200),
            )
        for (destination in rejected) {
            val spans = flatSpans(parseMarkdownDocument("![alt]($destination)").blocks)
            assertTrue(spans.isNotEmpty() && spans.all { it.image == null }, destination.take(30))
        }
        for (text in
            listOf("![a][r]\n\n[r]: https://a.example/x.png", "![](https://a.example/x.png)")) {
            assertTrue(flatSpans(parseMarkdownDocument(text).blocks).all { it.image == null }, text)
        }
        val two =
            flatSpans(
                parseMarkdownDocument("![a](https://a.example/u)![b](https://a.example/u)").blocks
            )
        assertEquals(listOf("a", "b"), two.filter { it.image != null }.map { it.text })
        val one =
            flatSpans(parseMarkdownDocument("![alt](https://a.example/x.png)").blocks).single()
        assertEquals("https://a.example/x.png", one.image)
        assertNull(one.link)
    }

    // T11
    @Test
    fun theComponentPropNeedsTheHostsConsent() {
        var runs = 0
        fun run(propInText: Boolean, consent: Boolean): Triple<Mock, Frame, String> {
            // A URL of its own per run, so no cached image is served to another run.
            val url = "https://img.example.com/t11-${runs++}.png"
            val mock = greenMock()
            val host = strictHost()
            host.apply(
                CreateSurface(
                    "s",
                    ComposeMarkdownRenderer.catalogId,
                    components =
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("component", "Markdown")
                                put("text", "![alt]($url)")
                                if (propInText) put("loadImages", true)
                            }
                        ),
                )
            )
            assertEquals(emptyList(), host.emittedErrors.toList())
            val frame =
                withScene(
                    mock,
                    content = {
                        CompositionLocalProvider(LocalMarkdownImageLoading provides consent) {
                            SduiSurface(
                                host = host,
                                surfaceId = "s",
                                renderer = ComposeMarkdownRenderer,
                            )
                        }
                    },
                ) {
                    if (propInText && consent) until { it.count(green) > 0 } else wait(500)
                }
            host.coroutineScope.cancel()
            return Triple(mock, frame, url)
        }
        // The control: with the prop and the consent the image is requested and drawn, so the
        // wait on the runs below is long enough to have shown it.
        val (allowed, allowedFrame, allowedUrl) = run(propInText = true, consent = true)
        assertEquals(1, allowed.count(allowedUrl))
        assertTrue(allowedFrame.count(green) > 0)
        val (denied, deniedFrame, _) = run(propInText = true, consent = false)
        assertEquals(0, denied.total)
        assertTrue("alt" in deniedFrame.texts, deniedFrame.texts.toString())
        assertEquals(0, deniedFrame.count(green), "an image was drawn without the consent")
        val (absent, absentFrame, _) = run(propInText = false, consent = true)
        assertEquals(0, absent.total)
        assertTrue("alt" in absentFrame.texts, absentFrame.texts.toString())
        assertEquals(0, absentFrame.count(green))
    }

    private fun contract(path: String): File =
        listOf(File("../contract/catalogs/$path"), File("contract/catalogs/$path")).first {
            it.exists()
        }

    private fun strictHost(): SurfaceHost =
        SurfaceHost(
            registrations =
                listOf(
                    CatalogRegistration(
                        ComposeMarkdownRenderer,
                        CatalogValidator.fromJsonString(
                            contract("compose-markdown-catalog.json").readText()
                        ),
                    )
                ),
            validationMode = ValidationMode.STRICT,
        )
}
