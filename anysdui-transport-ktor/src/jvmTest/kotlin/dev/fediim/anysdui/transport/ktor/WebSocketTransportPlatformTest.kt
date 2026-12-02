package dev.fediim.anysdui.transport.ktor

import dev.fediim.anysdui.protocol.AnysduiPlatform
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * #1892: the C3 hello carries the `anysduiPlatform` hint as a top-level sibling of an unchanged
 * `a2uiRendererCapabilities`; `platform = null` sends none.
 */
class WebSocketTransportPlatformTest {
    private var startedServer: StartedServer? = null
    private var serverPort: Int = 0
    private var receivedHello = CompletableDeferred<String>()

    /** What `a2uiRendererCapabilities` serialised to before #1892, for [catalogIds]. */
    private val capabilitiesBefore =
        """{"1.0":{"supportedCatalogIds":["urn:anysdui:compose-3d:1.0.0"]}}"""
    private val catalogIds = listOf("urn:anysdui:compose-3d:1.0.0")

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

    private fun hello(transport: WebSocketTransport): JsonObject = runBlocking {
        val job = launch {
            try {
                transport.incoming.collect {}
            } catch (_: Exception) {}
        }
        val helloJson = withTimeout(5000) { receivedHello.await() }
        transport.close()
        job.cancel()
        Json.parseToJsonElement(helloJson).jsonObject
    }

    private fun assertCapabilitiesUnchanged(parsed: JsonObject) {
        val capabilities = parsed.getValue("a2uiRendererCapabilities").jsonObject
        assertEquals(capabilitiesBefore, capabilities.toString())
        assertEquals(setOf("supportedCatalogIds"), capabilities.getValue("1.0").jsonObject.keys)
    }

    @Test
    fun defaultSendsDesktop() {
        val parsed =
            hello(
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = serverPort,
                    supportedCatalogIds = catalogIds,
                )
            )
        assertEquals("desktop", parsed.getValue(AnysduiPlatform.KEY).jsonPrimitive.content)
        assertCapabilitiesUnchanged(parsed)
    }

    @Test
    fun overrideSendsTheGivenPlatform() {
        val parsed =
            hello(
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = serverPort,
                    supportedCatalogIds = catalogIds,
                    platform = AnysduiPlatform.WEB,
                )
            )
        assertEquals("web", parsed.getValue(AnysduiPlatform.KEY).jsonPrimitive.content)
        assertCapabilitiesUnchanged(parsed)
    }

    @Test
    fun nullPlatformOmitsTheKey() {
        val parsed =
            hello(
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = serverPort,
                    supportedCatalogIds = catalogIds,
                    platform = null,
                )
            )
        assertNull(parsed[AnysduiPlatform.KEY])
        assertCapabilitiesUnchanged(parsed)
    }

    @Test
    fun assetFormatsAndPlatformAreBothSiblings() {
        val parsed =
            hello(
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = serverPort,
                    supportedCatalogIds = catalogIds,
                    assetFormats = listOf("usdz"),
                )
            )
        assertEquals(
            listOf("usdz"),
            parsed.getValue("assetFormats").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("desktop", parsed.getValue(AnysduiPlatform.KEY).jsonPrimitive.content)
        assertCapabilitiesUnchanged(parsed)
    }
}
