package dev.fediim.anysdui.transport.ktor

import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Tests format advertisement via [WebSocketTransport.assetFormats] in the C3 hello frame, where it
 * is a top-level sibling of `a2uiRendererCapabilities`.
 */
class WebSocketTransportAssetFormatsTest {
    private var startedServer: StartedServer? = null
    private var serverPort: Int = 0
    private var receivedHello = CompletableDeferred<String>()

    @BeforeTest
    fun setUp() {
        receivedHello = CompletableDeferred()
        val server = startTestWebSocketServer {
            webSocket("/a2ui") {
                val frame = incoming.receive()
                if (frame is Frame.Text) {
                    receivedHello.complete(frame.readText())
                    val ack = buildJsonObject {
                        put("type", "helloAck")
                        put("catalogId", "urn:anysdui:compose-3d:1.0.0")
                    }
                    send(Frame.Text(ack.toString()))
                }
            }
        }
        startedServer = server
        serverPort = server.port
    }

    @AfterTest
    fun tearDown() {
        startedServer?.close()
        startedServer = null
    }

    @Test
    fun helloFrameContainsAssetFormatsWhenSupplied() = runBlocking {
        val transport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = serverPort,
                supportedCatalogIds = listOf("urn:anysdui:compose-3d:1.0.0"),
                assetFormats = listOf("usdz"),
            )

        val job = launch {
            try {
                transport.incoming.collect {}
            } catch (_: Exception) {}
        }

        val helloJson = withTimeout(5000) { receivedHello.await() }
        val parsed = Json.parseToJsonElement(helloJson).jsonObject

        assertEquals("hello", parsed["type"]?.jsonPrimitive?.content)
        val formats = parsed["assetFormats"]?.jsonArray?.map { it.jsonPrimitive.content }
        assertEquals(listOf("usdz"), formats)
        // assetFormats is an AnySDUI sibling of the v1.0 capabilities object, never inside it.
        val v10 = parsed["a2uiRendererCapabilities"]?.jsonObject?.get("1.0")?.jsonObject
        assertEquals(setOf("supportedCatalogIds"), v10?.keys)

        transport.close()
        job.cancel()
    }

    @Test
    fun helloFrameOmitsAssetFormatsWhenEmpty() = runBlocking {
        val transport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = serverPort,
                supportedCatalogIds = listOf("urn:anysdui:compose-3d:1.0.0"),
                assetFormats = emptyList(),
            )

        val job = launch {
            try {
                transport.incoming.collect {}
            } catch (_: Exception) {}
        }

        val helloJson = withTimeout(5000) { receivedHello.await() }
        val parsed = Json.parseToJsonElement(helloJson).jsonObject

        assertEquals("hello", parsed["type"]?.jsonPrimitive?.content)
        assertNull(parsed["assetFormats"])

        transport.close()
        job.cancel()
    }
}
