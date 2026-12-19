package dev.fediim.anysdui.compose.threed

import dev.fediim.anysdui.validation.ModelSourcePolicy
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.BeforeClass

class ModelAssetLoaderTest {

    private lateinit var loader: ModelAssetLoader

    /**
     * One server for the whole class.
     *
     * [Invariant] Started once rather than per test. Every route here is a pure responder with no
     * per-test state, so sharing is safe - and cycling a CIO engine per test is what produced the
     * instances that answered 400 to every request.
     */
    companion object {
        private var startedServer: StartedServer? = null
        private var serverPort: Int = 0

        @JvmStatic
        @BeforeClass
        fun startServer() {
            val server = startTestServerWithRetry {
                routing {
                    get("/direct/box.glb") {
                        call.respondBytes(
                            bytes = byteArrayOf(0x67, 0x6c, 0x54, 0x46, 0x02, 0x00, 0x00, 0x00),
                            contentType = ContentType.Application.OctetStream,
                        )
                    }
                    get("/redirect-allowed") {
                        call.respondRedirect("/direct/box.glb", permanent = false)
                    }
                    get("/redirect-evil") {
                        call.respondRedirect(
                            "https://evil.example.com/malicious.glb",
                            permanent = false,
                        )
                    }
                    get("/redirect-loop-a") {
                        call.respondRedirect("/redirect-loop-b", permanent = false)
                    }
                    get("/redirect-loop-b") {
                        call.respondRedirect("/redirect-loop-a", permanent = false)
                    }
                    get("/too-large-content-length") {
                        call.response.header(HttpHeaders.ContentLength, "100000000")
                        call.respondBytes(
                            bytes = ByteArray(100),
                            contentType = ContentType.Application.OctetStream,
                        )
                    }
                    get("/too-large-streaming") {
                        // Send 40 KB chunked without Content-Length
                        call.respondBytesWriter(contentType = ContentType.Application.OctetStream) {
                            val chunk = ByteArray(4 * 1024) { 0x42 }
                            repeat(10) {
                                writeFully(chunk)
                                flush()
                            }
                        }
                    }
                }
            }
            startedServer = server
            serverPort = server.port
        }

        @JvmStatic
        @AfterClass
        fun stopServer() {
            startedServer?.close()
            startedServer = null
        }
    }

    @BeforeTest
    fun setUp() {
        loader = ModelAssetLoader()
    }

    @AfterTest
    fun tearDown() {
        loader.close()
    }

    @Test
    fun testDirectAllowedModelSucceeds() = runBlocking {
        val policy =
            ModelSourcePolicy(
                allowedOrigins = setOf("127.0.0.1", "localhost"),
                allowedSchemes = setOf("http", "https"),
                maxBytes = 64 * 1024L,
            )
        val url = "http://127.0.0.1:$serverPort/direct/box.glb"
        val result = loader.loadModelAsset(url, policy)

        assertIs<ModelAssetResult.Success>(result)
        assertEquals(url, result.finalUrl)
        assertContentEquals(
            byteArrayOf(0x67, 0x6c, 0x54, 0x46, 0x02, 0x00, 0x00, 0x00),
            result.bytes,
        )
    }

    @Test
    fun testRedirectToNonAllowlistedHostIsRejected() = runBlocking {
        val policy =
            ModelSourcePolicy(
                allowedOrigins = setOf("127.0.0.1", "localhost"),
                allowedSchemes = setOf("http", "https"),
                maxBytes = 64 * 1024L,
            )
        val redirectUrl = "http://127.0.0.1:$serverPort/redirect-evil"
        val result = loader.loadModelAsset(redirectUrl, policy)

        assertIs<ModelAssetResult.Rejected>(result)
        assertTrue(
            result.reason.contains("evil.example.com") || result.reason.contains("allowlisted")
        )
    }

    @Test
    fun testRedirectEndingOnAllowlistedOriginSucceeds() = runBlocking {
        val policy =
            ModelSourcePolicy(
                allowedOrigins = setOf("127.0.0.1", "localhost"),
                allowedSchemes = setOf("http", "https"),
                maxBytes = 64 * 1024L,
            )
        val redirectUrl = "http://127.0.0.1:$serverPort/redirect-allowed"
        val result = loader.loadModelAsset(redirectUrl, policy)

        assertIs<ModelAssetResult.Success>(result)
        assertEquals("http://127.0.0.1:$serverPort/direct/box.glb", result.finalUrl)
        assertContentEquals(
            byteArrayOf(0x67, 0x6c, 0x54, 0x46, 0x02, 0x00, 0x00, 0x00),
            result.bytes,
        )
    }

    @Test
    fun testRedirectLoopIsRejected() = runBlocking {
        val policy =
            ModelSourcePolicy(
                allowedOrigins = setOf("127.0.0.1", "localhost"),
                allowedSchemes = setOf("http", "https"),
                maxBytes = 64 * 1024L,
            )
        val redirectUrl = "http://127.0.0.1:$serverPort/redirect-loop-a"
        val result = loader.loadModelAsset(redirectUrl, policy)

        assertIs<ModelAssetResult.Rejected>(result)
        assertTrue(result.reason.contains("loop"))
    }

    @Test
    fun testResponseExceedingContentLengthCeilingIsAborted() = runBlocking {
        val policy =
            ModelSourcePolicy(
                allowedOrigins = setOf("127.0.0.1", "localhost"),
                allowedSchemes = setOf("http", "https"),
                maxBytes = 10 * 1024L, // 10 KB cap
            )
        val url = "http://127.0.0.1:$serverPort/too-large-content-length"
        val result = loader.loadModelAsset(url, policy)

        assertIs<ModelAssetResult.Rejected>(result)
        assertTrue(result.reason.contains("byte ceiling") || result.reason.contains("exceeds"))
    }

    @Test
    fun testResponseExceedingStreamingByteCeilingIsAborted() = runBlocking {
        val policy =
            ModelSourcePolicy(
                allowedOrigins = setOf("127.0.0.1", "localhost"),
                allowedSchemes = setOf("http", "https"),
                maxBytes = 16 * 1024L, // 16 KB cap (endpoint sends 40 KB)
            )
        val url = "http://127.0.0.1:$serverPort/too-large-streaming"
        val result = loader.loadModelAsset(url, policy)

        assertIs<ModelAssetResult.Rejected>(result)
        assertTrue(result.reason.contains("byte ceiling") || result.reason.contains("exceeds"))
    }
}
