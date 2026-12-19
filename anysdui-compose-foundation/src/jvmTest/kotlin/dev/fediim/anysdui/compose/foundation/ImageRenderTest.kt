package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.Image as FoundationImage
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.validation.AnysduiInternalApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Bitmap

/**
 * `Image` drawn in an `ImageComposeScene` (skiko): the picture when its origin is allowed, the
 * placeholder when not.
 */
@OptIn(AnysduiInternalApi::class)
class ImageRenderTest {

    private val green = 0xFF00FF00.toInt()
    private val url = "https://img.example.com/render-test.png"
    private val allowed = ImageSourcePolicy(setOf("https://img.example.com"))
    private val placeholder = "Image is not available on Desktop: image loading is not enabled"

    private class Frame(val pixels: IntArray, val texts: List<String>)

    // getAllSemanticsNodes already lists every node, so this reads one node only; recursing would
    // repeat a text once per ancestor.
    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    /** A loader of its own, so a test's holds never meet another test's. */
    private fun <T> withLoader(
        maxHeldBytes: Long = MAX_HELD_IMAGE_BYTES,
        block: (ImageLoader<ImageKey>) -> T,
    ): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            return block(ImageLoader(MAX_IMAGE_FETCHES, maxHeldBytes, scope))
        } finally {
            scope.cancel()
        }
    }

    /**
     * Renders [content] under [policy] and [loader] until [done] accepts a frame, then closes the
     * scene; returns the last frame. The scene's effects and this render loop run on one thread, as
     * the composition thread does in production. `withTimeout` only stops a hang.
     */
    private fun renderScene(
        policy: ImageSourcePolicy,
        client: HttpClient,
        loader: ImageLoader<ImageKey>,
        content: @Composable () -> Unit,
        done: (Frame) -> Boolean,
    ): Frame {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        try {
            return runBlocking(dispatcher) {
                val scene =
                    ImageComposeScene(64, 64, Density(1f), dispatcher) {
                        CompositionLocalProvider(
                            LocalImageHttpClient provides client,
                            LocalImageSourcePolicy provides policy,
                            LocalImageLoader provides loader,
                        ) {
                            MaterialTheme { content() }
                        }
                    }
                try {
                    withTimeout(30_000) {
                        fun capture(): Frame {
                            val bitmap = Bitmap.makeFromImage(scene.render())
                            val texts =
                                scene.semanticsOwners
                                    .flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
                                    .flatMap { it.texts() }
                            return Frame(
                                IntArray(64 * 64) { bitmap.getColor(it % 64, it / 64) },
                                texts,
                            )
                        }
                        // The fetch and the decode finish off the scene's thread, so a later frame
                        // shows them.
                        var frame = capture()
                        while (!done(frame)) {
                            delay(20)
                            frame = capture()
                        }
                        frame
                    }
                } finally {
                    scene.close()
                }
            }
        } finally {
            dispatcher.close()
        }
    }

    private fun greenClient(requests: AtomicInteger) =
        HttpClient(
            MockEngine {
                requests.incrementAndGet()
                respond(solidPng(0x00FF00))
            }
        ) {
            followRedirects = false
        }

    /**
     * Renders `Image(url)` under [policy] until [done] accepts a frame; returns the last frame and
     * the request count.
     */
    private fun render(
        policy: ImageSourcePolicy,
        url: String = this.url,
        done: (Frame) -> Boolean,
    ): Pair<Frame, Int> {
        val requests = AtomicInteger()
        val client = greenClient(requests)
        try {
            val frame = withLoader { loader ->
                renderScene(
                    policy,
                    client,
                    loader,
                    { IconImage(url = url, description = "A green square") },
                    done,
                )
            }
            return frame to requests.get()
        } finally {
            client.close()
        }
    }

    @Test
    fun anAllowedImageIsDrawn() {
        val (frame, requests) = render(allowed) { green in it.pixels }
        assertEquals(24 * 24, frame.pixels.count { it == green }, "the picture fills the icon box")
        assertEquals(green, frame.pixels[3 * 64 + 3])
        assertFalse(frame.texts.any { "not available" in it }, frame.texts.toString())
        assertEquals(1, requests)
    }

    @Test
    fun aLoadedImageIsDrawnAgainFromTheCacheButOnlyUnderTheSamePolicy() {
        val cached =
            "https://img.example.com/cache-test.png" // the cache is process-wide: a URL no other
        // test loads
        assertEquals(1, render(allowed, cached) { green in it.pixels }.second)
        val (again, requests) = render(allowed, cached) { green in it.pixels }
        assertTrue(green in again.pixels)
        assertEquals(0, requests, "the second surface fetched again")
        val wider =
            allowed.copy(allowedOrigins = allowed.allowedOrigins + "https://other.example.com")
        assertEquals(
            1,
            render(wider, cached) { green in it.pixels }.second,
            "another policy must not read the entry",
        )
        var frames = 0
        val (refused, none) = render(ImageSourcePolicy(), cached) { ++frames == 10 }
        assertFalse(
            green in refused.pixels,
            "a policy that refuses the URL must not read the entry",
        )
        assertEquals(0, none)
    }

    @Test
    fun withTheDefaultPolicyThePlaceholderIsDrawnAndNothingIsRequested() {
        var frames = 0
        val (frame, requests) = render(ImageSourcePolicy()) { ++frames == 10 }
        assertTrue(placeholder in frame.texts, frame.texts.toString())
        assertTrue("A green square" in frame.texts, "the description titles the placeholder")
        assertFalse(green in frame.pixels)
        assertEquals(0, requests)
    }

    @Test
    fun twoImagesWithTheSameUrlFetchOnceAndAreBothDrawn() {
        val twice = "https://img.example.com/twice-test.png"
        val requests = AtomicInteger()
        val client = greenClient(requests)
        var heldWhileComposed = -1L
        try {
            withLoader { loader ->
                assertEquals(0, loader.heldBytes)
                val frame =
                    renderScene(
                        allowed,
                        client,
                        loader,
                        {
                            Column {
                                IconImage(url = twice, description = "first")
                                IconImage(url = twice, description = "second")
                            }
                        },
                    ) { frame ->
                        (frame.pixels.count { it == green } == 2 * 24 * 24).also {
                            if (it) heldWhileComposed = loader.heldBytes
                        }
                    }
                assertFalse(frame.texts.any { "not available" in it }, frame.texts.toString())
                assertEquals(256, heldWhileComposed, "one held bitmap, counted once")
                assertEquals(0, loader.heldBytes, "closing the scene gave it back")
            }
        } finally {
            client.close()
        }
        assertEquals(1, requests.get())
    }

    @Test
    fun anImageOverTheMemoryCapShowsTheFixedReasonAndIsNeitherHeldNorCached() {
        val memory = "Image is not available on Desktop: $IMAGE_MEMORY_LIMIT"
        val urls = List(5) { "https://img.example.com/cap-test-$it.png" }
        val keys = urls.map { ImageSource.Allowlist(allowed) to it }
        val client = greenClient(AtomicInteger())
        var heldWhileComposed = -1L
        var unheld = emptyList<ImageKey>()
        try {
            withLoader(maxHeldBytes = 4 * 256) { loader ->
                assertEquals(0, loader.heldBytes)
                val frame =
                    renderScene(
                        allowed,
                        client,
                        loader,
                        { Column { urls.forEach { IconImage(url = it, description = "image") } } },
                    ) { frame ->
                        (frame.texts.count { it == memory } == 1 &&
                                frame.texts.none { "it is loading" in it })
                            .also {
                                if (it) {
                                    heldWhileComposed = loader.heldBytes
                                    unheld = keys.filter { key ->
                                        val held =
                                            loader.acquireHeld(key)?.also { loader.release(key) }
                                        held == null && imageCache.get(key) == null
                                    }
                                }
                            }
                    }
                assertEquals(1, frame.texts.count { it == memory }, frame.texts.toString())
                assertEquals(1024, heldWhileComposed)
                assertEquals(1, unheld.size, "one image is neither held nor cached")
                assertEquals(0, loader.heldBytes)
            }
        } finally {
            client.close()
        }
    }

    private val redirected = "it redirects to an address that is not allowed"

    private fun routingClient(
        requests: ConcurrentHashMap<String, AtomicInteger>,
        hold: CompletableDeferred<Unit>? = null,
    ) =
        HttpClient(
            MockEngine { request ->
                val target = request.url.toString()
                requests.getOrPut(target) { AtomicInteger() }.incrementAndGet()
                if (
                    request.url.host == "img.example.com" &&
                        request.url.encodedPath.startsWith("/r")
                ) {
                    hold?.await()
                    respond(
                        "",
                        HttpStatusCode.Found,
                        headersOf(HttpHeaders.Location, "https://cdn.other.example/x.png"),
                    )
                } else {
                    respond(solidPng(0x00FF00))
                }
            }
        ) {
            followRedirects = false
        }

    @Composable
    private fun MarkdownPicture(url: String, publicHttps: Boolean = true) {
        val bitmap = rememberMarkdownImageIn(url, publicHttps)
        if (bitmap != null) FoundationImage(bitmap, contentDescription = "md")
    }

    @Test
    fun theSourceModeIsPartOfTheKeySoNoLoadCrossesFromAnyHttpsToAnAllowlist() {
        val requests = ConcurrentHashMap<String, AtomicInteger>()
        val client = routingClient(requests)
        val first = "https://img.example.com/r-first.png"
        try {
            withLoader { loader ->
                val md =
                    renderScene(allowed, client, loader, { MarkdownPicture(first) }) {
                        green in it.pixels
                    }
                assertTrue(green in md.pixels, "any-https follows the redirect")
                val image =
                    renderScene(
                        allowed,
                        client,
                        loader,
                        { IconImage(url = first, description = "A green square") },
                    ) {
                        "Image is not available on Desktop: $redirected" in it.texts
                    }
                assertTrue("Image is not available on Desktop: $redirected" in image.texts)
                assertFalse(green in image.pixels)
            }
            assertEquals(2, requests.getValue(first).get())
            assertEquals(1, requests.getValue("https://cdn.other.example/x.png").get())

            val joined = "https://img.example.com/r-joined.png"
            val hold = CompletableDeferred<Unit>()
            val heldRequests = ConcurrentHashMap<String, AtomicInteger>()
            val heldClient = routingClient(heldRequests, hold)
            try {
                withLoader { loader ->
                    var released = false
                    val frame =
                        renderScene(
                            allowed,
                            heldClient,
                            loader,
                            {
                                Column {
                                    MarkdownPicture(joined)
                                    IconImage(url = joined, description = "A green square")
                                }
                            },
                        ) {
                            if (!released) {
                                released = true
                                hold.complete(Unit)
                            }
                            green in it.pixels &&
                                "Image is not available on Desktop: $redirected" in it.texts
                        }
                    assertTrue(green in frame.pixels)
                }
            } finally {
                heldClient.close()
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun anyHttpsModeIgnoresTheAmbientPolicyAndTheIosWebBranchObeysIt() {
        val wide =
            ImageSourcePolicy(
                setOf("http://localhost", "https://img.example.com"),
                allowInsecureLoopback = true,
                baseOrigin = "https://img.example.com",
            )
        val requests = ConcurrentHashMap<String, AtomicInteger>()
        val client = routingClient(requests)
        try {
            withLoader { loader ->
                renderScene(
                    wide,
                    client,
                    loader,
                    {
                        Column {
                            MarkdownPicture("http://localhost/t17-x.png")
                            MarkdownPicture("/t17-rel.png")
                            MarkdownPicture("https://img.example.com/t17-control.png")
                        }
                    },
                ) {
                    green in it.pixels
                }
                // The listed origin loads, an unlisted one makes no request, on the iOS/Web branch.
                renderScene(
                    allowed,
                    client,
                    loader,
                    {
                        Column {
                            MarkdownPicture("https://img.example.com/t17-listed.png", false)
                            MarkdownPicture("https://unlisted.example/t17-unlisted.png", false)
                        }
                    },
                ) {
                    green in it.pixels
                }
                var frames = 0
                renderScene(
                    ImageSourcePolicy(),
                    client,
                    loader,
                    { MarkdownPicture("https://img.example.com/t17-nopolicy.png", false) },
                ) {
                    ++frames == 10
                }
            }
        } finally {
            client.close()
        }
        val seen = requests.keys.toString()
        assertEquals(0, requests["http://localhost/t17-x.png"]?.get() ?: 0, seen)
        assertEquals(0, requests["https://img.example.com/t17-rel.png"]?.get() ?: 0, seen)
        assertEquals(1, requests.getValue("https://img.example.com/t17-control.png").get())
        assertEquals(1, requests.getValue("https://img.example.com/t17-listed.png").get())
        assertEquals(0, requests["https://unlisted.example/t17-unlisted.png"]?.get() ?: 0, seen)
        assertEquals(0, requests["https://img.example.com/t17-nopolicy.png"]?.get() ?: 0, seen)
    }

    @Test
    fun aLargeImageIsRefusedBeforeDecodingWhenTheHeldBudgetIsNearlyFull() {
        val first = "https://img.example.com/m1-first.png"
        val second = "https://img.example.com/m1-second.png"
        val gate = CompletableDeferred<Unit>()
        // Only the PNG signature and header: the size is readable, but decoding it would fail
        // with IMAGE_BAD_FORMAT, so the reason shows whether a decode was attempted.
        val headerOnly = solidPng(0x00FF00).copyOf(33)
        val client =
            HttpClient(
                MockEngine { request ->
                    if (request.url.toString() == second) {
                        gate.await()
                        respond(headerOnly)
                    } else {
                        respond(solidPng(0x00FF00))
                    }
                }
            ) {
                followRedirects = false
            }
        val memory = "Image is not available on Desktop: $IMAGE_MEMORY_LIMIT"
        try {
            // 8x8x4 = 256 bytes each; 300 holds one.
            withLoader(maxHeldBytes = 300) { loader ->
                var released = false
                val frame =
                    renderScene(
                        allowed,
                        client,
                        loader,
                        {
                            Column {
                                IconImage(url = first, description = "first")
                                IconImage(url = second, description = "second")
                            }
                        },
                    ) {
                        if (!released && green in it.pixels) {
                            released = true
                            gate.complete(Unit)
                        }
                        memory in it.texts
                    }
                assertTrue(memory in frame.texts, frame.texts.toString())
                assertFalse(
                    frame.texts.any { IMAGE_BAD_FORMAT in it },
                    "the second image was decoded: ${frame.texts}",
                )
                assertEquals(0, loader.reservedBytes, "nothing stays reserved")
            }
        } finally {
            client.close()
        }
    }
}
