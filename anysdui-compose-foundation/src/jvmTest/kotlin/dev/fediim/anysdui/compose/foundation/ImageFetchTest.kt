package dev.fediim.anysdui.compose.foundation

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.writer
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicLong
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** An 8×8 PNG filled with [rgb]. */
internal fun solidPng(rgb: Int, size: Int = 8): ByteArray {
    val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
    for (x in 0 until size) for (y in 0 until size) image.setRGB(x, y, rgb)
    return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
}

/**
 * The fetch loop of `Image.url` (RFC-0004 A.7.4) against a mock engine: redirects, the byte ceiling
 * and the reasons shown.
 */
class ImageFetchTest {

    private val png = solidPng(0x00FF00)
    private val policy = ImageSourcePolicy(setOf("https://img.example.com"))
    private val fixedReasons =
        setOf(
            IMAGE_ORIGIN_REFUSED,
            IMAGE_REDIRECT_REFUSED,
            IMAGE_REDIRECT_LIMIT,
            IMAGE_NOT_SERVED,
            IMAGE_TOO_MANY_BYTES,
            IMAGE_BAD_FORMAT,
            IMAGE_TOO_MANY_PIXELS,
            IMAGE_NETWORK_FAILURE,
        )

    private class Served(val result: ImageFetch, val requests: List<String>)

    private fun fetch(
        url: String,
        policy: ImageSourcePolicy = this.policy,
        source: ImageSource = ImageSource.Allowlist(policy),
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): Served {
        val requests = mutableListOf<String>()
        val ambient = mutableListOf<String>()
        val client =
            HttpClient(
                MockEngine { request ->
                    requests += request.url.toString()
                    ambient +=
                        listOf(HttpHeaders.Cookie, HttpHeaders.Authorization, HttpHeaders.Referrer)
                            .filter { it in request.headers }
                    handler(request)
                }
            ) {
                followRedirects = false
            }
        val served = client.use {
            Served(runBlocking { fetchImage(it, url, source) }, requests)
        }
        // Asserted out here: inside the handler a failure would be caught by fetchImage and become
        // a reason.
        assertEquals(emptyList(), ambient, "fetchImage added a credential or referrer header")
        return served
    }

    private fun MockRequestHandleScope.redirect(to: String) =
        respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, to))

    private fun assertRefused(served: Served, reason: String) {
        val refused = assertIs<ImageFetch.Refused>(served.result)
        assertEquals(reason, refused.reason)
        assertTrue(refused.reason in fixedReasons)
        for (word in listOf("example", "http", "169.254", "secret")) assertFalse(
            word in refused.reason,
            refused.reason,
        )
    }

    @Test
    fun anAllowedOriginReturnsTheImageBytes() {
        val served = fetch("https://img.example.com/a.png") { respond(png) }
        val loaded = assertIs<ImageFetch.Loaded>(served.result)
        assertContentEquals(png, loaded.bytes)
        assertEquals(8 to 8, loaded.width to loaded.height)
        assertEquals(listOf("https://img.example.com/a.png"), served.requests)
    }

    @Test
    fun anEmptyAllowlistMakesNoRequest() {
        val served = fetch("https://img.example.com/a.png", ImageSourcePolicy()) { respond(png) }
        assertRefused(served, IMAGE_ORIGIN_REFUSED)
        assertEquals(emptyList(), served.requests)
    }

    @Test
    fun aRedirectToABlockedAddressIsRefusedEvenWhenListed() {
        val listed = ImageSourcePolicy(setOf("https://img.example.com", "https://169.254.169.254"))
        val served =
            fetch("https://img.example.com/a.png", listed) {
                redirect("https://169.254.169.254/latest/meta-data")
            }
        assertRefused(served, IMAGE_REDIRECT_REFUSED)
        assertEquals(1, served.requests.size)
    }

    @Test
    fun anAnyHttpsRedirectToABlockedLiteralOrToHttpIsRefused() {
        for (target in
            listOf("https://169.254.169.254/latest/meta-data", "http://img.example.com/a.png")) {
            val served =
                fetch("https://img.example.com/a.png", source = ImageSource.PublicHttps) {
                    redirect(target)
                }
            assertRefused(served, IMAGE_REDIRECT_REFUSED)
            assertEquals(1, served.requests.size, target)
        }
    }

    @Test
    fun aRedirectOffTheAllowlistOrDownToHttpIsRefused() {
        assertRefused(
            fetch("https://img.example.com/a.png") { redirect("https://other.example.org/a.png") },
            IMAGE_REDIRECT_REFUSED,
        )
        val loopback =
            ImageSourcePolicy(
                setOf("https://img.example.com", "http://localhost:8080"),
                allowInsecureLoopback = true,
            )
        val down =
            fetch("https://img.example.com/a.png", loopback) {
                redirect("http://localhost:8080/a.png")
            }
        assertRefused(down, IMAGE_REDIRECT_REFUSED)
        assertEquals(1, down.requests.size)
        assertRefused(
            fetch("https://img.example.com/a.png") { respond("", HttpStatusCode.Found) },
            IMAGE_REDIRECT_REFUSED,
        )
    }

    @Test
    fun aRedirectLoopIsRefused() {
        val served =
            fetch("https://img.example.com/a") { request ->
                redirect(if (request.url.encodedPath == "/a") "/b" else "/a")
            }
        assertRefused(served, IMAGE_REDIRECT_LIMIT)
        assertEquals(2, served.requests.size)
    }

    private fun chain(redirects: Int) =
        fetch("https://img.example.com/0") { request ->
            val index = request.url.encodedPath.removePrefix("/").toInt()
            if (index < redirects) redirect("/${index + 1}") else respond(png)
        }

    @Test
    fun fiveRedirectsPassAndASixthIsRefused() {
        assertIs<ImageFetch.Loaded>(chain(5).result)
        val six = chain(6)
        assertRefused(six, IMAGE_REDIRECT_LIMIT)
        assertEquals(6, six.requests.size, "the seventh URL is never requested")
    }

    @Test
    fun aBodyAboveTheCeilingIsRefusedWhateverContentLengthSays() {
        // 64 MB offered rather than the 11 MB the ceiling needs, so "was not read to its end"
        // cannot pass by a
        // buffer swallowing the last megabyte.
        val offered = 64L * 1024 * 1024
        val written = AtomicLong()
        val served =
            fetch("https://img.example.com/a.png") {
                val chunk = ByteArray(64 * 1024)
                val body: ByteReadChannel =
                    GlobalScope.writer(Dispatchers.IO) {
                            while (written.get() < offered) {
                                channel.writeFully(chunk)
                                channel.flush()
                                written.addAndGet(chunk.size.toLong())
                            }
                        }
                        .channel
                respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, "100"))
            }
        assertRefused(served, IMAGE_TOO_MANY_BYTES)
        assertTrue(
            written.get() > MAX_IMAGE_BYTES,
            "the ceiling was reached by reading, not by the header",
        )
        assertTrue(written.get() < offered, "the body was read to its end: ${written.get()}")
    }

    @Test
    fun aHeaderDeclaringTooManyPixelsIsRefusedBeforeDecoding() {
        val header = png.copyOf()
        // IHDR width and height are the big-endian ints at 16 and 20: 5000 = 0x1388.
        for (at in listOf(16, 20)) {
            header[at] = 0
            header[at + 1] = 0
            header[at + 2] = 0x13
            header[at + 3] = 0x88.toByte()
        }
        assertRefused(
            fetch("https://img.example.com/a.png") { respond(header) },
            IMAGE_TOO_MANY_PIXELS,
        )
    }

    @Test
    fun otherFailuresMapToFixedReasons() {
        assertRefused(
            fetch("https://img.example.com/a.png") { respond("nope", HttpStatusCode.NotFound) },
            IMAGE_NOT_SERVED,
        )
        assertRefused(
            fetch("https://img.example.com/a.png") { respond("<html>secret</html>") },
            IMAGE_BAD_FORMAT,
        )
        val thrown =
            fetch("https://img.example.com/a.png") {
                error("connect to https://img.example.com/a.png failed: secret")
            }
        assertRefused(thrown, IMAGE_NETWORK_FAILURE)
    }

    @Test
    fun aLoadThatOutlivesItsDeadlineIsANetworkFailure() {
        val stalled = HttpClient(MockEngine { awaitCancellation() }) { followRedirects = false }
        val load = stalled.use {
            runBlocking {
                // Hang guard only: without the deadline the stalled engine never returns.
                withTimeout(5_000) {
                    fetchAndDecode(
                        it,
                        "https://img.example.com/a.png",
                        ImageSource.Allowlist(policy),
                        deadlineMillis = 50,
                    )
                }
            }
        }
        assertEquals(ImageLoad.Unavailable(IMAGE_NETWORK_FAILURE), load)
    }
}
