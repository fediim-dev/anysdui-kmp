package dev.fediim.anysdui.transport.ktor

import com.networknt.schema.InputFormat
import com.networknt.schema.SchemaLocation
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.runtime.MAX_DIAGNOSTIC_ERROR_CHARS
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.SduiDiagnostics
import io.ktor.client.*
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.plugins.websocket.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class WebSocketTransportTest {

    @Test
    fun testQueryParamsAppendedToPath() = runBlocking {
        var requestedUri = ""
        val closeReasonDeferred = CompletableDeferred<CloseReason>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui") {
                requestedUri = call.request.uri
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }
                } catch (e: Exception) {}
            }
        }
        val customPort = customServer.port

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customPort,
                    path = "/a2ui?scenario=playground&pairingCode=123",
                    supportedCatalogIds = emptyList(),
                )

            withTimeoutOrNull(2000) {
                val job = launch {
                    transport.incoming.collect {}
                }
                delay(500)
                job.cancel()
            }
        } finally {
            customServer.close()
        }

        assertTrue(
            requestedUri.contains("scenario=playground&pairingCode=123"),
            "Expected query params in URI, got: $requestedUri",
        )
    }

    @Test
    fun testWssSecureConnectionThrowsAppropriateException() = runBlocking {
        // Just verify that setting isSecure = true attempts a wss connection (which will fail with
        // no TLS server)
        val transport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = 1, // unused port
                path = "/a2ui",
                supportedCatalogIds = emptyList(),
                isSecure = true,
            )

        try {
            withTimeout(1000) {
                transport.incoming.collect {}
            }
        } catch (e: Exception) {
            // Expected to fail, we just want to ensure it compiles and runs without crashing the
            // JVM
        }
    }

    private var server: StartedServer? = null
    private var serverPort: Int = 0

    /** [Invariant] Called only by the one test that uses this server. */
    private fun startSharedServer() {
        val s = startTestWebSocketServer {
            webSocket("/a2ui") {
                try {
                    // Receive Hello
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            // Send HelloAck
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // Await Action and respond with CreateSurface
                    for (incomingFrame in incoming) {
                        if (incomingFrame is Frame.Text) {
                            val text = incomingFrame.readText()
                            if (text.contains("action")) {
                                // Send back a mock CreateSurface message
                                val surfaceMsg =
                                    """
                                    {
                                      "version": "1.0",
                                      "createSurface": {
                                        "surfaceId": "surf_test",
                                        "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
                                        "components": []
                                      }
                                    }
                                    """
                                        .trimIndent()
                                send(Frame.Text(surfaceMsg))
                            }
                        }
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // Client closed the connection, ignore
                }
            }
        }
        server = s
        serverPort = s.port
    }

    @AfterTest
    fun tearDown() {
        server?.close()
        server = null
    }

    @Test
    fun testHandshakeAndCommunication() = runBlocking {
        startSharedServer()
        val httpClient =
            HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                install(io.ktor.client.plugins.websocket.WebSockets)
            }

        val transport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = serverPort,
                path = "/a2ui",
                supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                client = httpClient,
            )

        // Waits for the reply rather than sleeping a fixed amount. Fixed delays made this test
        // load-sensitive: under a full parallel build, connect + handshake could exceed the
        // budget and the assertion saw zero messages. Sending before the handshake completes is
        // safe because WebSocketTransport buffers outbound messages in an UNLIMITED channel and
        // drains them once the sender job starts.
        withTimeout(10_000) {
            val firstMessage = CompletableDeferred<dev.fediim.anysdui.protocol.A2uiMessage>()
            val job = launch {
                transport.incoming.collect { msg ->
                    firstMessage.complete(msg)
                }
            }

            transport.send(
                Action(
                    name = "testAction",
                    surfaceId = "surf_test",
                    sourceComponentId = "btn_1",
                    timestamp = "2026-07-13T12:00:00Z",
                )
            )

            val first = firstMessage.await()
            job.cancel()

            assertTrue(
                first is CreateSurface,
                "Expected a CreateSurface reply, got ${first::class.simpleName}",
            )
            assertEquals("surf_test", first.surfaceId)
        }
    }

    @Test
    fun testMalformedFrameRecoversAndEmitsErrorWithoutReconnecting() = runBlocking {
        var connectionCount = 0
        val errorReceived = CompletableDeferred<String>()
        val surfaceReceived = CompletableDeferred<dev.fediim.anysdui.protocol.A2uiMessage>()

        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_recovery") {
                connectionCount++
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // 1. Send an unparseable malformed frame
                    send(Frame.Text("""{"version":"1.0","garbage":{}}"""))

                    // 2. Follow with a valid createSurface frame
                    val validSurface =
                        """
                        {
                          "version": "1.0",
                          "createSurface": {
                            "surfaceId": "surf_recovery",
                            "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
                            "components": []
                          }
                        }
                        """
                            .trimIndent()
                    send(Frame.Text(validSurface))

                    // Await client's emitted A2uiError
                    for (incomingFrame in incoming) {
                        if (incomingFrame is Frame.Text) {
                            val text = incomingFrame.readText()
                            if (text.contains("MALFORMED_FRAME") || text.contains("error")) {
                                errorReceived.complete(text)
                                break
                            }
                        }
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }
        val customPort = customServer.port

        try {
            val httpClient =
                HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                    install(io.ktor.client.plugins.websocket.WebSockets)
                }

            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customPort,
                    path = "/a2ui_recovery",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    client = httpClient,
                )

            withTimeout(10_000) {
                val job = launch {
                    transport.incoming.collect { msg ->
                        surfaceReceived.complete(msg)
                    }
                }

                val surfaceMsg = surfaceReceived.await()
                val clientErrorJson = errorReceived.await()
                job.cancel()

                assertTrue(
                    surfaceMsg is CreateSurface,
                    "Expected valid CreateSurface, got ${surfaceMsg::class.simpleName}",
                )
                assertEquals("surf_recovery", surfaceMsg.surfaceId)
                assertTrue(
                    clientErrorJson.contains("MALFORMED_FRAME"),
                    "Expected MALFORMED_FRAME error, got: $clientErrorJson",
                )
                assertEquals(
                    1,
                    connectionCount,
                    "Expected exactly 1 connection (no reconnect loop on malformed frame)",
                )
            }
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testRemovedCallFunctionFrameIsRejectedWithFunctionCallError() = runBlocking {
        var connectionCount = 0
        val errorReceived = CompletableDeferred<String>()
        val surfaceReceived = CompletableDeferred<dev.fediim.anysdui.protocol.A2uiMessage>()

        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_callfunction") {
                connectionCount++
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // The removed July callFunction envelope: rejected at decode, attributed by its
                    // top-level functionCallId
                    val callFunctionMsg =
                        """
                        {
                          "version": "1.0",
                          "functionCallId": "fn_call_99",
                          "callFunction": {
                            "@call": "getCurrentLocation",
                            "args": {}
                          }
                        }
                        """
                            .trimIndent()
                    send(Frame.Text(callFunctionMsg))

                    // Follow with valid createSurface
                    val validSurface =
                        """
                        {
                          "version": "1.0",
                          "createSurface": {
                            "surfaceId": "surf_after_fn",
                            "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
                            "components": []
                          }
                        }
                        """
                            .trimIndent()
                    send(Frame.Text(validSurface))

                    // Await client error response
                    for (incomingFrame in incoming) {
                        if (incomingFrame is Frame.Text) {
                            val text = incomingFrame.readText()
                            if (text.contains("error") && text.contains("fn_call_99")) {
                                errorReceived.complete(text)
                                break
                            }
                        }
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }
        val customPort = customServer.port

        try {
            val httpClient =
                HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                    install(io.ktor.client.plugins.websocket.WebSockets)
                }

            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customPort,
                    path = "/a2ui_callfunction",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    client = httpClient,
                )

            val host = SurfaceHost(transport = transport)

            withTimeout(10_000) {
                val job = launch {
                    transport.incoming.collect { msg ->
                        host.apply(msg)
                        if (msg is CreateSurface) {
                            surfaceReceived.complete(msg)
                        }
                    }
                }

                val surfaceMsg = surfaceReceived.await()
                val clientErrorJson = errorReceived.await()
                job.cancel()

                assertTrue(
                    surfaceMsg is CreateSurface,
                    "Expected valid CreateSurface, got ${surfaceMsg::class.simpleName}",
                )
                assertEquals("surf_after_fn", surfaceMsg.surfaceId)
                val error = Json.parseToJsonElement(clientErrorJson).jsonObject["error"]?.jsonObject
                assertEquals(
                    "MALFORMED_FRAME",
                    error?.get("code")?.jsonPrimitive?.content,
                    clientErrorJson,
                )
                assertEquals(
                    "fn_call_99",
                    error?.get("functionCallId")?.jsonPrimitive?.content,
                    clientErrorJson,
                )
                assertTrue(host.emittedErrors.isEmpty(), "the frame never reaches the host")
                assertEquals(1, connectionCount, "Expected exactly 1 connection")
            }
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testHelloFrameUsesRcRendererCapabilities() = runBlocking {
        val receivedHello = CompletableDeferred<String>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_rc_hello") {
                val frame = incoming.receive()
                if (frame is Frame.Text) {
                    receivedHello.complete(frame.readText())
                    send(Frame.Text(buildJsonObject { put("type", "helloAck") }.toString()))
                }
            }
        }

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_rc_hello",
                    supportedCatalogIds =
                        listOf(
                            "urn:anysdui:compose-material3:1.12.0-alpha03",
                            "urn:anysdui:compose-3d:1.0.0",
                        ),
                )
            val job = launch {
                try {
                    transport.incoming.collect {}
                } catch (_: Exception) {}
            }
            val hello =
                Json.parseToJsonElement(withTimeout(5_000) { receivedHello.await() }).jsonObject
            transport.close()
            job.cancel()

            assertEquals("hello", hello["type"]?.jsonPrimitive?.content)
            assertNull(hello["a2uiVersion"], "the flat pre-v1.0 key must be gone")
            assertNull(
                hello["supportedCatalogIds"],
                "catalog ids move into a2uiRendererCapabilities",
            )
            val capabilities = assertNotNull(hello["a2uiRendererCapabilities"]?.jsonObject)
            assertEquals(
                listOf(
                    "urn:anysdui:compose-material3:1.12.0-alpha03",
                    "urn:anysdui:compose-3d:1.0.0",
                ),
                capabilities["1.0"]?.jsonObject?.get("supportedCatalogIds")?.jsonArray?.map {
                    it.jsonPrimitive.content
                },
            )
            val violations =
                rendererCapabilitiesSchema().validate(capabilities.toString(), InputFormat.JSON)
            assertTrue(violations.isEmpty(), "renderer_capabilities.json violations: $violations")
        } finally {
            customServer.close()
        }
    }

    /**
     * The vendored v1.0 `renderer_capabilities.json`, served hermetically with the schemas it
     * references.
     */
    private fun rendererCapabilitiesSchema(): com.networknt.schema.Schema {
        val specDir =
            generateSequence(java.io.File(System.getProperty("user.dir")).absoluteFile) {
                    it.parentFile
                }
                .map { java.io.File(it, "contract/a2ui") }
                .first { it.isDirectory }
        val iri = "https://a2ui.org/specification/v1_0"
        val schemas =
            specDir
                .listFiles { f -> f.extension == "json" }!!
                .associate { "$iri/${it.name}" to it.readText() }
        val registry =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12) { builder ->
                builder.resourceLoaders { loaders -> loaders.resources(schemas) }
            }
        return registry.getSchema(SchemaLocation.of("$iri/renderer_capabilities.json"))
    }

    @Test
    fun testMalformedCallRendererFunctionFrameReportsFunctionCallId() = runBlocking {
        val errorReceived = CompletableDeferred<String>()
        val surfaceReceived = CompletableDeferred<dev.fediim.anysdui.protocol.A2uiMessage>()

        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_bad_rpc") {
                try {
                    val frame = incoming.receive()
                    if (
                        frame is Frame.Text &&
                            Json.parseToJsonElement(frame.readText())
                                .jsonObject["type"]
                                ?.jsonPrimitive
                                ?.content == "hello"
                    ) {
                        send(Frame.Text(buildJsonObject { put("type", "helloAck") }.toString()))
                    }

                    // callRendererFunction without its required callFunction cannot be decoded or
                    // answered.
                    send(
                        Frame.Text(
                            """{"version":"1.0","callRendererFunction":{"functionCallId":"fc_bad_7"}}"""
                        )
                    )
                    send(
                        Frame.Text(
                            """{"version":"1.0","createSurface":{"surfaceId":"surf_after_rpc","catalogId":"urn:anysdui:compose-material3:1.12.0-alpha03"}}"""
                        )
                    )

                    for (incomingFrame in incoming) {
                        if (incomingFrame is Frame.Text) {
                            val text = incomingFrame.readText()
                            if (text.contains("\"error\"")) {
                                errorReceived.complete(text)
                                break
                            }
                        }
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }

        try {
            val httpClient =
                HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                    install(io.ktor.client.plugins.websocket.WebSockets)
                }
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_bad_rpc",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    client = httpClient,
                )

            withTimeout(10_000) {
                val job = launch {
                    transport.incoming.collect { msg -> surfaceReceived.complete(msg) }
                }
                val surfaceMsg = surfaceReceived.await()
                val error =
                    Json.parseToJsonElement(errorReceived.await()).jsonObject["error"]?.jsonObject
                job.cancel()

                assertTrue(
                    surfaceMsg is CreateSurface,
                    "the session must survive the malformed call",
                )
                assertEquals("INVALID_FUNCTION_CALL", error?.get("code")?.jsonPrimitive?.content)
                assertEquals("fc_bad_7", error?.get("functionCallId")?.jsonPrimitive?.content)
            }
        } finally {
            customServer.close()
        }
    }

    /**
     * #423 part 3: the client's `MALFORMED_FRAME` message is cut and on one line, whatever the
     * decoder wrote; the agent's `functionCallId` comes back unchanged.
     */
    private fun malformedFrameError(frames: List<String>): kotlinx.serialization.json.JsonObject =
        runBlocking {
            val errorReceived = CompletableDeferred<String>()
            val customServer = startTestWebSocketServer {
                webSocket("/a2ui_long_bad") {
                    try {
                        val frame = incoming.receive()
                        if (frame is Frame.Text) {
                            send(Frame.Text(buildJsonObject { put("type", "helloAck") }.toString()))
                        }
                        frames.forEach { send(Frame.Text(it)) }
                        for (incomingFrame in incoming) {
                            if (incomingFrame is Frame.Text) {
                                val text = incomingFrame.readText()
                                if (text.contains("\"error\"")) {
                                    errorReceived.complete(text)
                                    break
                                }
                            }
                        }
                    } catch (e: ClosedReceiveChannelException) {
                        // ignore
                    }
                }
            }
            try {
                val transport =
                    WebSocketTransport(
                        host = "127.0.0.1",
                        port = customServer.port,
                        path = "/a2ui_long_bad",
                        supportedCatalogIds =
                            listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                        client =
                            HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                                install(io.ktor.client.plugins.websocket.WebSockets)
                            },
                    )
                withTimeout(10_000) {
                    val job = launch { transport.incoming.collect {} }
                    val error =
                        Json.parseToJsonElement(errorReceived.await())
                            .jsonObject["error"]!!
                            .jsonObject
                    job.cancel()
                    error
                }
            } finally {
                customServer.close()
            }
        }

    @Test
    fun testMalformedFrameMessageIsCutAndTheFunctionCallIdComesBackUnchanged() {
        val key = "k".repeat(100_000)
        val error =
            malformedFrameError(
                listOf(
                    """{"version":"1.0","callRendererFunction":{"functionCallId":"fc_bad_8","$key":1}}"""
                )
            )
        val message = error["message"]!!.jsonPrimitive.content
        assertTrue(message.length <= 513 && '\n' !in message, "${message.length} characters")
        assertEquals("fc_bad_8", error["functionCallId"]?.jsonPrimitive?.content)
    }

    @Test
    fun testMalformedFrameMessageOfUndecodableJsonIsCut() {
        val key = "k".repeat(100_000)
        val error =
            malformedFrameError(
                listOf("""{"version":"1.0","deleteSurface":{"surfaceId":"s"},"$key":}""")
            )
        val message = error["message"]!!.jsonPrimitive.content
        assertTrue(message.length <= 513 && '\n' !in message, "${message.length} characters")
    }

    @Test
    fun testConsecutiveDecodeFailuresCloseConnectionWithPolicyViolation() = runBlocking {
        val closeReasonDeferred = CompletableDeferred<CloseReason>()

        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_circuit_breaker") {
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // Send 4 (N+1 where N=3) consecutive malformed frames
                    for (i in 1..4) {
                        send(Frame.Text("""{"version":"1.0","bad_frame_$i":{}}"""))
                        delay(20)
                    }

                    // Wait for client to close connection
                    val close = closeReason.await()
                    if (close != null) {
                        closeReasonDeferred.complete(close)
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }
        val customPort = customServer.port

        try {
            val httpClient =
                HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                    install(io.ktor.client.plugins.websocket.WebSockets)
                }

            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customPort,
                    path = "/a2ui_circuit_breaker",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    maxConsecutiveDecodeFailures = 3,
                    client = httpClient,
                )

            withTimeout(10_000) {
                val job = launch {
                    transport.incoming.collect {}
                }

                val closeReason = closeReasonDeferred.await()
                job.cancel()

                assertEquals(
                    CloseReason.Codes.VIOLATED_POLICY.code,
                    closeReason.code,
                    "Expected VIOLATED_POLICY (1008) close code, got: ${closeReason.code}",
                )
            }
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testOwnedVsInjectedHttpClientLifecycle() {
        // 1. Injected client remains active after transport.close()
        val injectedClient =
            HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                install(io.ktor.client.plugins.websocket.WebSockets)
            }
        val injectedTransport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = 8081,
                supportedCatalogIds = listOf("urn:anysdui:catalog:1.0.0"),
                client = injectedClient,
            )
        injectedTransport.close()
        assertTrue(
            injectedClient.coroutineContext.isActive,
            "Injected client must remain open after transport close",
        )
        injectedClient.close()

        // 2. Owned client is closed on transport.close()
        val ownedTransport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = 8081,
                supportedCatalogIds = listOf("urn:anysdui:catalog:1.0.0"),
                client = null,
            )
        val ownedClient = ownedTransport.client
        assertTrue(ownedClient.coroutineContext.isActive, "Owned client should be active initially")
        ownedTransport.close()
        assertFalse(
            ownedClient.coroutineContext.isActive,
            "Owned client must be closed when transport is closed",
        )
    }

    @Test
    fun testConstructorValidationOnFrameAndPayloadLimits() {
        assertFailsWith<IllegalArgumentException> {
            WebSocketTransport(
                host = "127.0.0.1",
                port = 8081,
                supportedCatalogIds = listOf("urn:anysdui:catalog:1.0.0"),
                maxFrameSizeBytes = 0,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            WebSocketTransport(
                host = "127.0.0.1",
                port = 8081,
                supportedCatalogIds = listOf("urn:anysdui:catalog:1.0.0"),
                maxPayloadSizeBytes = 0,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            WebSocketTransport(
                host = "127.0.0.1",
                port = 8081,
                supportedCatalogIds = listOf("urn:anysdui:catalog:1.0.0"),
                maxFrameSizeBytes = 100,
                maxPayloadSizeBytes = 200,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            WebSocketTransport(
                host = "127.0.0.1",
                port = 8081,
                supportedCatalogIds = listOf("urn:anysdui:catalog:1.0.0"),
                maxConsecutiveDecodeFailures = -1,
            )
        }
    }

    @Test
    fun testInboundFrameExceedingMaxFrameSizeIsRejected() = runBlocking {
        val closeReasonDeferred = CompletableDeferred<CloseReason>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_oversized_frame") {
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // Send an oversized frame: 2048 bytes of text (cap is 1024)
                    val largeData = "x".repeat(2048)
                    send(Frame.Text(largeData))

                    val close = closeReason.await()
                    if (close != null) {
                        closeReasonDeferred.complete(close)
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }
        val customPort = customServer.port

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customPort,
                    path = "/a2ui_oversized_frame",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    maxFrameSizeBytes = 1024L,
                    maxPayloadSizeBytes = 1024,
                    maxConsecutiveDecodeFailures = 1,
                )

            withTimeout(10_000) {
                var receivedAny = false
                val job = launch {
                    transport.incoming.collect {
                        receivedAny = true
                    }
                }

                val close = closeReasonDeferred.await()
                job.cancel()

                assertEquals(
                    CloseReason.Codes.TOO_BIG.code,
                    close.code,
                    "Expected 1009 TOO_BIG close code, got: ${close.code}",
                )
                assertFalse(receivedAny, "Oversized frame must not be emitted to incoming flow")
            }
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testInboundPayloadExceedingPayloadCapEmitsErrorWithoutDecoding() = runBlocking {
        val errorReceived = CompletableDeferred<String>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_payload_cap") {
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // Send 384-byte payload (maxFrameSizeBytes = 1024L, maxPayloadSizeBytes = 256)
                    val oversizedPayload = """{"version":"1.0","padding":"${"a".repeat(300)}"}"""
                    send(Frame.Text(oversizedPayload))

                    for (incomingFrame in incoming) {
                        if (incomingFrame is Frame.Text) {
                            val text = incomingFrame.readText()
                            if (text.contains("PAYLOAD_TOO_LARGE")) {
                                errorReceived.complete(text)
                                break
                            }
                        }
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_payload_cap",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    maxFrameSizeBytes = 1024L,
                    maxPayloadSizeBytes = 256,
                )

            withTimeout(10_000) {
                var receivedAny = false
                val job = launch {
                    transport.incoming.collect {
                        receivedAny = true
                    }
                }

                val errorJson = errorReceived.await()
                job.cancel()

                assertFalse(receivedAny, "Oversized payload must not be emitted to incoming flow")
                assertTrue(
                    errorJson.contains("PAYLOAD_TOO_LARGE"),
                    "Expected PAYLOAD_TOO_LARGE in error, got: $errorJson",
                )
                assertTrue(
                    errorJson.contains("global"),
                    "Expected global surfaceId, got: $errorJson",
                )
            }
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testHandshakeRejectsOversizedHelloAck() = runBlocking {
        val closeReasonDeferred = CompletableDeferred<CloseReason>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_handshake_cap") {
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            // helloAck with 300 bytes of padding (> 256 cap)
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                                put("padding", "x".repeat(300))
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    val close = closeReason.await()
                    if (close != null) {
                        closeReasonDeferred.complete(close)
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_handshake_cap",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    maxFrameSizeBytes = 1024L,
                    maxPayloadSizeBytes = 256,
                    maxConsecutiveDecodeFailures = 1,
                )

            withTimeout(10_000) {
                val job = launch {
                    transport.incoming.collect {}
                }

                val close = closeReasonDeferred.await()
                job.cancel()

                assertEquals(
                    CloseReason.Codes.VIOLATED_POLICY.code,
                    close.code,
                    "Expected VIOLATED_POLICY close code, got: ${close.code}",
                )
            }
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testInjectedHttpClientEnforcesSessionFrameLimit() = runBlocking {
        val closeReasonDeferred = CompletableDeferred<CloseReason>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_injected_cap") {
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // Send 2048 bytes
                    send(Frame.Text("y".repeat(2048)))

                    val close = closeReason.await()
                    if (close != null) {
                        closeReasonDeferred.complete(close)
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }

        val injectedClient =
            HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                install(io.ktor.client.plugins.websocket.WebSockets) // unbounded default
            }

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_injected_cap",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    maxFrameSizeBytes = 1024L,
                    client = injectedClient,
                    maxConsecutiveDecodeFailures = 1,
                )

            withTimeout(10_000) {
                val job = launch {
                    transport.incoming.collect {}
                }

                val close = closeReasonDeferred.await()
                job.cancel()

                assertEquals(
                    CloseReason.Codes.TOO_BIG.code,
                    close.code,
                    "Session layer must enforce 1009 TOO_BIG on injected client",
                )
            }
        } finally {
            injectedClient.close()
            customServer.close()
        }
    }

    @Test
    fun testValidPayloadBelowLimitsPasses() = runBlocking {
        val surfaceReceived = CompletableDeferred<dev.fediim.anysdui.protocol.A2uiMessage>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_valid_below_limits") {
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // Send valid small payload (150 bytes < 256 cap)
                    val validMsg =
                        """{"version":"1.0","createSurface":{"surfaceId":"surf_ok","catalogId":"urn:anysdui:compose-material3:1.12.0-alpha03","components":[]}}"""
                    send(Frame.Text(validMsg))
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_valid_below_limits",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    maxFrameSizeBytes = 1024L,
                    maxPayloadSizeBytes = 256,
                )

            withTimeout(10_000) {
                val job = launch {
                    transport.incoming.collect { msg ->
                        surfaceReceived.complete(msg)
                    }
                }

                val msg = surfaceReceived.await()
                job.cancel()

                assertTrue(msg is CreateSurface)
                assertEquals("surf_ok", msg.surfaceId)
            }
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testInboundBinaryFrameIsRejected() = runBlocking {
        val closeReasonDeferred = CompletableDeferred<CloseReason>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_binary_frame") {
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // Send binary frame
                    send(Frame.Binary(true, byteArrayOf(1, 2, 3, 4)))

                    val close = closeReason.await()
                    if (close != null) {
                        closeReasonDeferred.complete(close)
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_binary_frame",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    maxFrameSizeBytes = 1024L,
                    maxPayloadSizeBytes = 256,
                )

            withTimeout(10_000) {
                val job = launch {
                    transport.incoming.collect {}
                }

                val close = closeReasonDeferred.await()
                job.cancel()

                assertEquals(
                    CloseReason.Codes.VIOLATED_POLICY.code,
                    close.code,
                    "Expected VIOLATED_POLICY close code for binary frame, got: ${close.code}",
                )
            }
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testInboundOversizedBinaryFrameIsRejectedWithTooBig() = runBlocking {
        val closeReasonDeferred = CompletableDeferred<CloseReason>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_oversized_binary") {
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // Send 2048 bytes of binary data (cap is 1024L)
                    send(Frame.Binary(true, ByteArray(2048)))

                    val close = closeReason.await()
                    if (close != null) {
                        closeReasonDeferred.complete(close)
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_oversized_binary",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    maxFrameSizeBytes = 1024L,
                    maxPayloadSizeBytes = 256,
                )

            withTimeout(10_000) {
                val job = launch {
                    transport.incoming.collect {}
                }

                val close = closeReasonDeferred.await()
                job.cancel()

                assertEquals(
                    CloseReason.Codes.TOO_BIG.code,
                    close.code,
                    "Expected TOO_BIG close code for oversized binary frame, got: ${close.code}",
                )
            }
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testInboundMalformedUtf8IsReportedAsMalformedFrameError() = runBlocking {
        val errorReceived = CompletableDeferred<String>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_malformed_utf8") {
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                                put("catalogId", "urn:anysdui:compose-material3:1.12.0-alpha03")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }

                    // Send invalid UTF-8 byte sequence as Frame.Text
                    send(Frame.Text(true, byteArrayOf(0xC0.toByte(), 0xAF.toByte())))

                    for (incomingFrame in incoming) {
                        if (incomingFrame is Frame.Text) {
                            val text = incomingFrame.readText()
                            if (text.contains("MALFORMED_FRAME")) {
                                errorReceived.complete(text)
                                break
                            }
                        }
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_malformed_utf8",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                )

            withTimeout(10_000) {
                val job = launch {
                    transport.incoming.collect {}
                }

                val errorJson = errorReceived.await()
                job.cancel()

                assertTrue(errorJson.contains("MALFORMED_FRAME"))
            }
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testConnectionStateTransitionsOnSuccessfulHandshake() = runBlocking {
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_state_success") {
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }
                    // Keep open until cancelled
                    for (f in incoming) {}
                } catch (e: Exception) {}
            }
        }

        try {
            val observedStates = mutableListOf<WebSocketConnectionState>()
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_state_success",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    onStateChanged = { observedStates.add(it) },
                )

            assertEquals(WebSocketConnectionState.Disconnected, transport.connectionState.value)

            val job = launch {
                transport.incoming.collect {}
            }

            // Wait until Connected
            val deadline = System.currentTimeMillis() + 5000L
            while (
                System.currentTimeMillis() < deadline &&
                    transport.connectionState.value !is WebSocketConnectionState.Connected
            ) {
                delay(50)
            }

            assertEquals(WebSocketConnectionState.Connected, transport.connectionState.value)
            assertTrue(observedStates.any { it is WebSocketConnectionState.Connecting })
            assertTrue(observedStates.any { it is WebSocketConnectionState.Connected })

            transport.close()
            job.cancel()

            assertEquals(WebSocketConnectionState.Disconnected, transport.connectionState.value)
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testConnectionStateTransitionsOnUnreachableServer() = runBlocking {
        val observedStates = mutableListOf<WebSocketConnectionState>()
        val transport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = 65431, // Unreachable port
                path = "/a2ui",
                supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                onStateChanged = { observedStates.add(it) },
            )

        val job = launch {
            transport.incoming.collect {}
        }

        // Wait until Failed is observed
        val deadline = System.currentTimeMillis() + 5000L
        while (
            System.currentTimeMillis() < deadline &&
                observedStates.none { it is WebSocketConnectionState.Failed }
        ) {
            delay(50)
        }

        job.cancel()
        transport.close()

        assertTrue(observedStates.any { it is WebSocketConnectionState.Connecting })
        val failedState =
            observedStates.firstOrNull { it is WebSocketConnectionState.Failed }
                as? WebSocketConnectionState.Failed
        assertTrue(failedState != null, "Expected Failed state transition, got: $observedStates")
        assertTrue(
            failedState.error.isNotBlank(),
            "Expected non-blank error message in Failed state",
        )
    }

    @Test
    fun testConnectionStateTransitionsOnServerHandshakeRejection() = runBlocking {
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_state_reject") {
                // Close with custom reason on connect
                close(CloseReason(4004, "Room not found: ABC-123"))
            }
        }

        try {
            val observedStates = mutableListOf<WebSocketConnectionState>()
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_state_reject",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                    onStateChanged = { observedStates.add(it) },
                )

            val job = launch {
                transport.incoming.collect {}
            }

            val deadline = System.currentTimeMillis() + 5000L
            while (
                System.currentTimeMillis() < deadline &&
                    observedStates.none { it is WebSocketConnectionState.Failed }
            ) {
                delay(50)
            }

            job.cancel()
            transport.close()

            val failedState =
                observedStates.firstOrNull { it is WebSocketConnectionState.Failed }
                    as? WebSocketConnectionState.Failed
            assertTrue(
                failedState != null,
                "Expected Failed state transition, got: $observedStates",
            )
            assertTrue(
                failedState.error.contains("Room not found") ||
                    failedState.error.contains("closed"),
                "Expected error detailing room failure, got: ${failedState.error}",
            )
        } finally {
            customServer.close()
        }
    }

    @Test
    fun testRedirectFailureDiagnostic() = runBlocking {
        val customServer = startTestServerWithRetry {
            routing {
                get("/a2ui") {
                    call.respondRedirect(
                        "https://example.cloudflareaccess.com/login",
                        permanent = false,
                    )
                }
            }
        }

        try {
            val observedStates = mutableListOf<WebSocketConnectionState>()
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui",
                    supportedCatalogIds = emptyList(),
                    onStateChanged = { observedStates.add(it) },
                )

            val job = launch {
                transport.incoming.collect {}
            }

            val deadline = System.currentTimeMillis() + 5000L
            while (
                System.currentTimeMillis() < deadline &&
                    observedStates.none { it is WebSocketConnectionState.Failed }
            ) {
                delay(50)
            }

            job.cancel()
            transport.close()

            val failedState =
                observedStates.firstOrNull { it is WebSocketConnectionState.Failed }
                    as? WebSocketConnectionState.Failed
            assertTrue(
                failedState != null,
                "Expected Failed state transition, got: $observedStates",
            )
            assertTrue(
                failedState.error.contains("HTTP 302 redirect") &&
                    failedState.error.contains("Cloudflare Access"),
                "Expected diagnostic error message mentioning HTTP 302 and Cloudflare Access, got: ${failedState.error}",
            )
        } finally {
            customServer.close()
        }
    }

    /**
     * The first Failed text of a transport whose only header is [name] to [value]; nothing listens
     * on the port.
     */
    private suspend fun failureTextWithHeader(name: String, value: String): String? =
        coroutineScope {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = 1,
                    path = "/a2ui",
                    supportedCatalogIds = emptyList(),
                    headers = mapOf(name to value),
                )
            val failed = async {
                withTimeoutOrNull(5000) {
                    transport.connectionState.first { it is WebSocketConnectionState.Failed }
                }
            }
            val job = launch { transport.incoming.collect {} }
            val state = failed.await() as? WebSocketConnectionState.Failed
            job.cancel()
            transport.close()
            state?.error
        }

    /**
     * #783: a header no engine can send fails with a fixed text; Ktor and OkHttp would each quote
     * its name or value.
     */
    @Test
    fun testARefusedHeaderFailsWithATextThatRepeatsNeitherItsNameNorItsValue() = runBlocking {
        val refused =
            listOf(
                "X-Token" to
                    "sec\u0001ret-value", // Ktor: "Header value '...' contains illegal character"
                "X-Token" to
                    "s\u00e9cret-value", // OkHttp: "Unexpected char 0xe9 at 1 in X-Token value"
                "X-Token" to "sec\u007fret-value",
                "Bad Name" to
                    "secret-value", // Ktor: "Header name 'Bad Name' contains illegal character"
                "X-T\u00f6ken" to
                    "secret-value", // OkHttp: "Unexpected char 0xf6 at 3 in header name: ..."
                "X:Token" to "secret-value",
            )
        for ((name, value) in refused) {
            assertEquals(REFUSED_HEADER, failureTextWithHeader(name, value), "header [$name]")
        }
        assertTrue("secret" !in REFUSED_HEADER && "Token" !in REFUSED_HEADER)

        // Controls: a tab, a space and the punctuation of a bearer or base64 value are sendable, so
        // the attempt
        // goes on to the connection and fails there.
        for (value in listOf("secret\tvalue", "Bearer secret+/=.~_-\"q\"")) {
            val sendable = failureTextWithHeader("Authorization", value)
            assertTrue(
                sendable != null && sendable != REFUSED_HEADER && "secret" !in sendable,
                "[$value] -> $sendable",
            )
        }
        assertTrue(
            isSendableHeader("CF-Access-Client-Id", "0123abcd.access") &&
                isSendableHeader("X_a.b~c!#$%&'*+^`|", " ")
        )
    }

    /**
     * #783: a raw failure message that is passed on is cut and cleaned (a server's close reason
     * reaches it too).
     */
    @Test
    fun testAPassedOnFailureMessageIsCutAndCleaned() {
        val text =
            connectFailureMessage(
                "boom\nforged\u202E line " + "x".repeat(100_000),
                "IOException",
                "127.0.0.1",
                1,
                hasCloudflareClientId = false,
            )
        assertTrue(text.startsWith("boom\uFFFDforged\uFFFD line xxx"), text.take(40))
        assertEquals(MAX_DIAGNOSTIC_ERROR_CHARS + 1, text.length)
    }

    @Test
    fun testCustomHeadersPassedToWebSocketHandshake() = runBlocking {
        var receivedClientId: String? = null
        var receivedClientSecret: String? = null

        val customServer = startTestWebSocketServer {
            webSocket("/a2ui") {
                receivedClientId = call.request.headers["CF-Access-Client-Id"]
                receivedClientSecret = call.request.headers["CF-Access-Client-Secret"]
                try {
                    val frame = incoming.receive()
                    if (frame is Frame.Text) {
                        val text = frame.readText()
                        val json = Json.parseToJsonElement(text).jsonObject
                        if (json["type"]?.jsonPrimitive?.content == "hello") {
                            val ack = buildJsonObject {
                                put("type", "helloAck")
                            }
                            send(Frame.Text(ack.toString()))
                        }
                    }
                } catch (e: Exception) {}
            }
        }

        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui",
                    supportedCatalogIds = emptyList(),
                    headers =
                        mapOf(
                            "CF-Access-Client-Id\r\n" to "test-client-id-123\r\n",
                            "CF-Access-Client-Secret" to "test-client-secret-456",
                            "   " to "should-be-ignored",
                        ),
                )

            withTimeoutOrNull(2000) {
                val job = launch {
                    transport.incoming.collect {}
                }
                delay(500)
                job.cancel()
                transport.close()
            }
        } finally {
            customServer.close()
        }

        assertEquals(
            "test-client-id-123",
            receivedClientId,
            "Expected CF-Access-Client-Id header to be received with CRLF stripped",
        )
        assertEquals(
            "test-client-secret-456",
            receivedClientSecret,
            "Expected CF-Access-Client-Secret header to be received",
        )
    }

    @Test
    fun testDefaultClientNeverInstallsHttpRedirect() {
        val transport =
            WebSocketTransport(host = "127.0.0.1", port = 8081, supportedCatalogIds = emptyList())
        val plainClient =
            HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                install(io.ktor.client.plugins.websocket.WebSockets)
            }
        try {
            // Positive control: a client built without the setting has the plugin, so the null
            // below is not vacuous.
            assertNotNull(
                plainClient.pluginOrNull(HttpRedirect),
                "a default Ktor client follows redirects",
            )
            assertNull(
                transport.client.pluginOrNull(HttpRedirect),
                "the transport's own client must not follow redirects",
            )
        } finally {
            plainClient.close()
            transport.close()
        }
    }

    @Test
    fun testHandshakeRedirectIsNotFollowedAndHeadersStayOnTheFirstHost() = runBlocking {
        // One recorder for both servers: the first server's assertion proves it works, so an empty
        // target list is real.
        fun Application.recordCloudflareHeaders(
            seen: MutableList<Pair<String?, String?>>,
            redirectTo: String?,
        ) {
            routing {
                get("/a2ui") {
                    seen.add(
                        call.request.headers["CF-Access-Client-Id"] to
                            call.request.headers["CF-Access-Client-Secret"]
                    )
                    if (redirectTo != null) call.respondRedirect(redirectTo, permanent = false)
                    else call.respondText("target")
                }
            }
        }
        val firstSeen = java.util.concurrent.CopyOnWriteArrayList<Pair<String?, String?>>()
        val targetSeen = java.util.concurrent.CopyOnWriteArrayList<Pair<String?, String?>>()
        val target = startTestServerWithRetry {
            recordCloudflareHeaders(targetSeen, redirectTo = null)
        }
        val first = startTestServerWithRetry {
            recordCloudflareHeaders(firstSeen, redirectTo = "http://127.0.0.1:${target.port}/a2ui")
        }

        try {
            val observedStates =
                java.util.concurrent.CopyOnWriteArrayList<WebSocketConnectionState>()
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = first.port,
                    path = "/a2ui",
                    supportedCatalogIds = emptyList(),
                    headers =
                        mapOf(
                            "CF-Access-Client-Id" to "id.access",
                            "CF-Access-Client-Secret" to "not-real",
                        ),
                    onStateChanged = { observedStates.add(it) },
                )

            val job = launch {
                transport.incoming.collect {}
            }

            // A followed redirect would reach the target inside the same call, so before the Failed
            // state.
            val deadline = System.currentTimeMillis() + 5000L
            while (
                System.currentTimeMillis() < deadline &&
                    observedStates.none { it is WebSocketConnectionState.Failed }
            ) {
                delay(50)
            }

            job.cancel()
            transport.close()

            val failedState =
                observedStates.firstOrNull { it is WebSocketConnectionState.Failed }
                    as? WebSocketConnectionState.Failed
            assertNotNull(failedState, "Expected Failed state transition, got: $observedStates")
            assertTrue(
                failedState.error.contains("HTTP 302 redirect"),
                "Expected the 302 diagnostic, got: ${failedState.error}",
            )
            assertEquals(
                "id.access" to "not-real",
                firstSeen.firstOrNull(),
                "The first host must receive both headers",
            )
            assertTrue(
                targetSeen.isEmpty(),
                "The redirect target must receive no request, got: $targetSeen",
            )
        } finally {
            first.close()
            target.close()
        }
    }

    /**
     * #497: only a handshake status of 302 gives the redirect diagnostic; a 302 inside a port
     * number does not.
     */
    @Test
    fun testOnlyAHandshakeStatusOf302GivesTheRedirectDiagnostic() {
        fun message(raw: String?) =
            connectFailureMessage(
                raw,
                "ConnectException",
                "127.0.0.1",
                53021,
                hasCloudflareClientId = false,
            )

        val portOnly = "Failed to connect to /127.0.0.1:53021"
        assertEquals(portOnly, message(portOnly))
        assertEquals("unexpected redirect loop", message("unexpected redirect loop"))
        assertEquals(
            "Handshake exception, expected status code 101 but was 3021",
            message("Handshake exception, expected status code 101 but was 3021"),
        )
        assertEquals("ConnectException", message(null))

        // Positive control, the two wordings a 302 handshake has: OkHttp's and Ktor's own.
        assertTrue(
            message("Expected HTTP 101 response but was '302 Found'")
                .startsWith("HTTP 302 redirect")
        )
        assertTrue(
            message("Handshake exception, expected status code 101 but was 302")
                .startsWith("HTTP 302 redirect")
        )
    }

    /**
     * #497: custom headers with an injected client that has the redirect plugin are reported, once;
     * nothing else is.
     */
    @Test
    fun testAnInjectedRedirectingClientWithHeadersIsReportedOnce() {
        val diagnostics = java.util.concurrent.CopyOnWriteArrayList<String>()
        val originalHandler = SduiDiagnostics.handler
        val redirecting =
            HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                install(io.ktor.client.plugins.websocket.WebSockets)
            }
        val notRedirecting =
            HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                followRedirects = false
                install(io.ktor.client.plugins.websocket.WebSockets)
            }
        val headers = mapOf("CF-Access-Client-Secret" to "not-real")
        fun transport(headers: Map<String, String>, client: HttpClient?) =
            WebSocketTransport(
                host = "127.0.0.1",
                port = 8081,
                supportedCatalogIds = emptyList(),
                headers = headers,
                client = client,
            )
        try {
            SduiDiagnostics.handler = { diagnostics.add(it) }

            transport(emptyMap(), redirecting).close()
            transport(headers, notRedirecting).close()
            transport(headers, null).close()
            assertTrue(
                diagnostics.isEmpty(),
                "no warning without headers, without the plugin, or for the transport's own client: $diagnostics",
            )

            transport(headers, redirecting).close()
            transport(headers, redirecting).close()
            assertEquals(listOf(REDIRECTING_CLIENT_WARNING), diagnostics.toList())
            assertTrue(
                "not-real" !in diagnostics.single(),
                "the warning must not carry a header value",
            )
        } finally {
            SduiDiagnostics.handler = originalHandler
            redirecting.close()
            notRedirecting.close()
        }
    }

    /**
     * #387: a frame nested deeper than the cap is refused before the decoder runs; the connection
     * and the next frame are unaffected.
     */
    @Test
    fun testFrameNestedTooDeepIsRefusedWithoutDecodingAndTheSessionGoesOn() = runBlocking {
        var connectionCount = 0
        val errorReceived = CompletableDeferred<String>()
        val surfaceReceived = CompletableDeferred<dev.fediim.anysdui.protocol.A2uiMessage>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui_depth") {
                connectionCount++
                try {
                    incoming.receive() // hello
                    send(
                        Frame.Text(
                            """{"type":"helloAck","catalogId":"urn:anysdui:compose-material3:1.12.0-alpha03"}"""
                        )
                    )
                    send(Frame.Text("[".repeat(50_000)))
                    send(
                        Frame.Text(
                            """{"version":"1.0","createSurface":{"surfaceId":"surf_after","catalogId":"urn:anysdui:compose-material3:1.12.0-alpha03","components":[]}}"""
                        )
                    )
                    for (incomingFrame in incoming) {
                        if (incomingFrame is Frame.Text) {
                            errorReceived.complete(incomingFrame.readText())
                            break
                        }
                    }
                } catch (e: ClosedReceiveChannelException) {
                    // ignore
                }
            }
        }
        try {
            val transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    path = "/a2ui_depth",
                    supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
                )
            val outcome =
                withTimeoutOrNull(10_000) {
                    val job = launch { transport.incoming.collect { surfaceReceived.complete(it) } }
                    val surface = surfaceReceived.await()
                    val error = errorReceived.await()
                    job.cancel()
                    surface to error
                }
            assertNotNull(
                outcome,
                "the frame after the deep one arrives and an error is sent; connections: $connectionCount, state: ${transport.connectionState.value}",
            )
            val (surface, error) = outcome
            assertEquals("surf_after", (surface as CreateSurface).surfaceId)
            assertTrue("MALFORMED_FRAME" in error && "nested deeper than 64" in error, error)
            assertEquals(1, connectionCount, "no reconnect")
        } finally {
            customServer.close()
        }
    }

    /**
     * #768: an unconnected transport queues 256 messages and refuses the rest; the 256 are sent in
     * order once it connects.
     */
    @Test
    fun testAnUnconnectedTransportQueuesAtMost256AndRefusesTheRest() = runBlocking {
        val received = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val full = CompletableDeferred<Unit>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui") {
                for (frame in incoming) {
                    val text = (frame as? Frame.Text)?.readText() ?: continue
                    if ("\"hello\"" in text) {
                        send(Frame.Text("""{"type":"helloAck"}"""))
                    } else {
                        received.add(text)
                        if (received.size == 256) {
                            full.complete(Unit)
                            close()
                        }
                    }
                }
            }
        }
        val diagnostics = java.util.concurrent.CopyOnWriteArrayList<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        val notified = mutableListOf<A2uiMessage>()
        val transport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = customServer.port,
                supportedCatalogIds = emptyList(),
                onMessageSent = { notified.add(it) },
            )
        try {
            for (n in 0 until 300) transport.send(DeleteSurface("q$n"))
            val expected = (0 until 256).map { DeleteSurface("q$it") }
            assertEquals(expected, transport.sentMessages)
            assertEquals(expected, notified.toList())
            assertEquals(listOf(OUTBOUND_QUEUE_FULL), diagnostics.toList())
            assertTrue("q2" !in OUTBOUND_QUEUE_FULL)

            val job = launch { transport.incoming.collect {} }
            withTimeout(5000) { full.await() }
            delay(200)
            job.cancel()
            val ids = received.map { Regex("\"(q\\d+)\"").find(it)!!.groupValues[1] }
            assertEquals((0 until 256).map { "q$it" }, ids)
            assertTrue(transport.sentMessages.size <= 256)
        } finally {
            SduiDiagnostics.handler = originalHandler
            transport.close()
            customServer.close()
        }
    }

    /**
     * #768: a close() between the loop's check and the connect (here inside onStateChanged on
     * Connecting) starts no session: no hello, no queued message, no Connected.
     */
    @Test
    fun testACloseWhileConnectingStartsNoSession() = runBlocking {
        val frames = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val ended = CompletableDeferred<Unit>()
        val customServer = startTestWebSocketServer {
            webSocket("/a2ui") {
                try {
                    for (frame in incoming) {
                        val text = (frame as? Frame.Text)?.readText() ?: continue
                        frames.add(text)
                        if ("\"hello\"" in text) {
                            send(Frame.Text("""{"type":"helloAck"}"""))
                        } else {
                            close()
                            break
                        }
                    }
                } finally {
                    ended.complete(Unit)
                }
            }
        }
        val client =
            HttpClient(io.ktor.client.engine.okhttp.OkHttp) {
                install(io.ktor.client.plugins.websocket.WebSockets)
            }
        val states = java.util.concurrent.CopyOnWriteArrayList<WebSocketConnectionState>()
        var transport: WebSocketTransport? = null
        var closed = false
        try {
            transport =
                WebSocketTransport(
                    host = "127.0.0.1",
                    port = customServer.port,
                    supportedCatalogIds = emptyList(),
                    client = client,
                    onStateChanged = {
                        states.add(it)
                        if (it is WebSocketConnectionState.Connecting && !closed) {
                            closed = true
                            transport?.close()
                        }
                    },
                )
            transport.send(DeleteSurface("late"))
            withTimeout(5000) { transport.incoming.collect {} }
            withTimeout(5000) { ended.await() }
            assertTrue(frames.isEmpty(), "the server saw: $frames")
            assertTrue(states.none { it is WebSocketConnectionState.Connected }, "$states")
        } finally {
            client.close()
            customServer.close()
        }
    }

    /**
     * #768: the pre-check refuses every character Ktor 3.5.2 or OkHttp 5.3.2 refuses; the
     * references are asked at test time.
     */
    @Test
    fun testThePreCheckRefusesEveryCharacterKtorOrOkHttpRefuses() {
        fun ktorRefuses(name: String, value: String) = runCatching {
            io.ktor.http.HeadersBuilder().append(name, value)
        }
            .isFailure
        fun okHttpRefuses(name: String, value: String) = runCatching {
            okhttp3.Headers.Builder().add(name, value)
        }
            .isFailure
        fun refused(name: String, value: String) =
            ktorRefuses(name, value) || okHttpRefuses(name, value)

        // The references must refuse what #783 saw, or the table below proves nothing.
        assertTrue(ktorRefuses("X-A", "a\u0001b"))
        assertTrue(ktorRefuses("X A", "v"))
        assertTrue(okHttpRefuses("X-A", "a\u00e9b"))
        assertTrue(okHttpRefuses("X-\u00f6", "v"))

        val codePoints = (0..0xFF) + listOf(0x100, 0x2028, 0xFEFF, 0xFFFD, 0x1F600)
        for (cp in codePoints) {
            val c = String(Character.toChars(cp))
            val asName = "X-A${c}B"
            val asValue = "a${c}b"
            if (refused(asName, "v")) {
                assertFalse(isSendableHeader(asName, "v"), "name with U+${cp.toString(16)}")
            } else {
                assertTrue(isSendableHeader(asName, "v"), "name with U+${cp.toString(16)}")
            }
            if (refused("X-A", asValue)) {
                assertFalse(isSendableHeader("X-A", asValue), "value with U+${cp.toString(16)}")
            } else {
                assertTrue(isSendableHeader("X-A", asValue), "value with U+${cp.toString(16)}")
            }
        }
        for (c in "\"(),/:;<=>?@[\\]{}") {
            assertFalse(isSendableHeader("X-A${c}B", "v"), "separator $c")
        }
        assertFalse(isSendableHeader("X-A\u007fB", "v"))
    }

    /** #768: a passed-on failure text holding a configured header value is replaced. */
    @Test
    fun testAFailureTextHoldingAHeaderValueIsReplaced() {
        fun text(raw: String, vararg values: String) =
            connectFailureMessage(
                raw,
                "IOException",
                "127.0.0.1",
                1,
                hasCloudflareClientId = false,
                headerValues = values.toList(),
            )
        assertEquals(HEADER_VALUE_IN_FAILURE, text("bad fake1234 here", "fake1234"))
        assertEquals("bad fake123 here", text("bad fake123 here", "fake123"))
        val long = "x".repeat(600) + "fake1234" + "y".repeat(100_000 - 608)
        assertEquals(HEADER_VALUE_IN_FAILURE, text(long, "fake1234"))
        assertEquals(
            HEADER_VALUE_IN_FAILURE,
            text("bad fake-token-0001 here", "fake-token-0001"),
        )
        assertEquals(
            "Connection refused (server not reachable on 127.0.0.1:1)",
            text("Connection refused fake1234", "fake1234"),
        )
        assertTrue(
            text("Expected 'but was 302 fake1234'", "fake1234").startsWith("HTTP 302 redirect")
        )
    }

    /**
     * The first Failed text of a transport with `X-Token: [value]` against a server that answers
     * with [behave], which gets the hello result.
     */
    private suspend fun failureTextFromServer(
        value: String,
        behave: suspend DefaultWebSocketServerSession.() -> Unit,
    ): String? = coroutineScope {
        val customServer = startTestWebSocketServer { webSocket("/a2ui") { behave() } }
        val transport =
            WebSocketTransport(
                host = "127.0.0.1",
                port = customServer.port,
                supportedCatalogIds = emptyList(),
                headers = mapOf("X-Token" to value),
            )
        try {
            val failed = async {
                withTimeoutOrNull(5000) {
                    transport.connectionState.first { it is WebSocketConnectionState.Failed }
                }
            }
            val job = launch { transport.incoming.collect {} }
            val state = failed.await() as? WebSocketConnectionState.Failed
            job.cancel()
            state?.error
        } finally {
            transport.close()
            customServer.close()
        }
    }

    /** #768: a server text that repeats a header value never reaches `Failed`. */
    @Test
    fun testAServerTextRepeatingAHeaderValueIsNotShown() = runBlocking {
        val headerValue = "not-a-real-token-01"
        val nope = """{"type":"nope","echo":"$headerValue"}"""
        val a =
            failureTextFromServer(headerValue) {
                close(CloseReason(4004, "bad token $headerValue"))
            }
        assertEquals(HEADER_VALUE_IN_FAILURE, a)

        val b =
            failureTextFromServer(headerValue) {
                incoming.receive()
                send(Frame.Text(nope))
                close(CloseReason(4004, "rejected $headerValue"))
            }
        assertEquals(HEADER_VALUE_IN_FAILURE, b)

        val c =
            failureTextFromServer(headerValue) {
                incoming.receive()
                send(Frame.Text(nope))
                close()
            }
        assertTrue(c != null && headerValue !in c, "$c")

        val control =
            failureTextFromServer("other-value-02") {
                close(CloseReason(4004, "bad token $headerValue"))
            }
        assertTrue(control != null && "bad token" in control, "$control")
    }

    /** #768: a URL query in an engine message is passed on (documented residual, L4). */
    @Test
    fun testAnEngineMessageMayRepeatThePathQuery() {
        val text =
            connectFailureMessage(
                "Request timeout has expired [url=ws://h:1/a2ui?room=abc]",
                "HttpRequestTimeoutException",
                "h",
                1,
                hasCloudflareClientId = false,
                headerValues = listOf("fake-token-0001"),
            )
        assertTrue("?room=abc" in text, text)
    }

    private fun helloErrServer(
        frame: String,
        connections: AtomicInteger,
        closeFirst: Boolean,
    ): StartedServer = startTestWebSocketServer {
        webSocket("/a2ui") {
            incoming.receive()
            connections.incrementAndGet()
            send(Frame.Text(frame))
            if (closeFirst) {
                close(CloseReason(4000, "Catalog ID mismatch"))
            } else {
                // Waits for the client's close; the server never closes itself.
                while (incoming.receiveCatching().isSuccess) {}
            }
        }
    }

    private fun helloErrTransport(
        port: Int,
        maxDecodeFailures: Int = 10,
        maxPayload: Int = 256 * 1024,
        states: MutableList<WebSocketConnectionState> = mutableListOf(),
    ) =
        WebSocketTransport(
            host = "127.0.0.1",
            port = port,
            supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
            maxConsecutiveDecodeFailures = maxDecodeFailures,
            maxPayloadSizeBytes = maxPayload,
            onStateChanged = { synchronized(states) { states.add(it) } },
        )

    private fun helloErrFrame(message: String): String = buildJsonObject {
        put("type", "helloErr")
        put("message", message)
    }
        .toString()

    @Test
    fun testHelloErrIsReportedAndStopsTheLoop() = runBlocking {
        val connections = AtomicInteger()
        val message = "Missing required catalog IDs: [x]"
        val server = helloErrServer(helloErrFrame(message), connections, closeFirst = true)
        val transport = helloErrTransport(server.port)
        try {
            val completed = withTimeoutOrNull(5_000) { transport.incoming.collect {} }
            assertNotNull(completed, "incoming did not complete")
            val state = transport.connectionState.value
            assertTrue(state is WebSocketConnectionState.Failed, "state: $state")
            assertTrue(message in state.error, state.error)
        } finally {
            server.close()
            transport.close()
        }
    }

    @Test
    fun testHelloErrIsNotRetried() = runBlocking {
        val connections = AtomicInteger()
        val server = helloErrServer(helloErrFrame("Room not found"), connections, closeFirst = true)
        val transport = helloErrTransport(server.port)
        try {
            val job = launch { transport.incoming.collect {} }
            withTimeout(5_000) {
                while (transport.connectionState.value !is WebSocketConnectionState.Failed) {
                    delay(20)
                }
            }
            delay(2_500)
            assertEquals(1, connections.get())
            assertTrue(transport.connectionState.value is WebSocketConnectionState.Failed)
            job.cancel()
        } finally {
            server.close()
            transport.close()
        }
    }

    @Test
    fun testNonHelloAckFirstFramesStayViolations() = runBlocking {
        for (frame in listOf("not json", """{"type":"other"}""")) {
            val connections = AtomicInteger()
            val states = mutableListOf<WebSocketConnectionState>()
            val server = helloErrServer(frame, connections, closeFirst = false)
            val transport = helloErrTransport(server.port, maxDecodeFailures = 1, states = states)
            try {
                val completed = withTimeoutOrNull(6_000) { transport.incoming.collect {} }
                assertNotNull(completed, "incoming did not complete for $frame")
                assertEquals(2, connections.get(), frame)
                val failures =
                    synchronized(states) {
                        states.filterIsInstance<WebSocketConnectionState.Failed>()
                    }
                assertTrue(failures.isNotEmpty(), frame)
                assertTrue(
                    failures.all { "Expected valid helloAck payload" in it.error },
                    "$frame: $failures",
                )
            } finally {
                server.close()
                transport.close()
            }
        }
    }

    @Test
    fun testOversizeAndDeepHelloErrAreNotShortCircuited() = runBlocking {
        val deep =
            """{"type":"helloErr","message":"m","x":""" + "[".repeat(200) + "]".repeat(200) + "}"
        val cases =
            listOf(
                Triple(helloErrFrame("y".repeat(2_000)), 1024, "Handshake payload"),
                Triple(deep, 256 * 1024, "Expected valid helloAck payload"),
            )
        for ((frame, maxPayload, expected) in cases) {
            val connections = AtomicInteger()
            val states = mutableListOf<WebSocketConnectionState>()
            val server = helloErrServer(frame, connections, closeFirst = false)
            val transport =
                helloErrTransport(
                    server.port,
                    maxDecodeFailures = 1,
                    maxPayload = maxPayload,
                    states = states,
                )
            try {
                val completed = withTimeoutOrNull(6_000) { transport.incoming.collect {} }
                assertNotNull(completed, "incoming did not complete for $expected")
                assertEquals(2, connections.get(), expected)
                val errors =
                    synchronized(states) {
                        states.filterIsInstance<WebSocketConnectionState.Failed>().map { it.error }
                    }
                assertTrue(errors.none { "Server refused" in it }, "$errors")
                assertTrue(errors.any { expected in it }, "$expected: $errors")
            } finally {
                server.close()
                transport.close()
            }
        }
    }

    @Test
    fun testLongHelloErrMessageIsCut() = runBlocking {
        val connections = AtomicInteger()
        val server =
            helloErrServer(helloErrFrame("z".repeat(5_000)), connections, closeFirst = true)
        val transport = helloErrTransport(server.port)
        try {
            withTimeoutOrNull(5_000) { transport.incoming.collect {} }
            val state = transport.connectionState.value
            assertTrue(state is WebSocketConnectionState.Failed, "state: $state")
            assertTrue(state.error.length <= "Server refused the connection: ".length + 513)
            assertTrue(state.error.endsWith("\u2026"), state.error)
        } finally {
            server.close()
            transport.close()
        }
    }

    @Test
    fun testHelloErrFailureMessageGuards() {
        val headerValue = "fake-value-0001"
        assertEquals(
            HEADER_VALUE_IN_FAILURE,
            helloErrFailureMessage("bad $headerValue here", listOf(headerValue)),
        )
        assertTrue(
            "Connection refused" in helloErrFailureMessage("Connection refused by policy"),
            "kept",
        )
        assertFalse('\u0007' in helloErrFailureMessage("a\u0007b"))
        assertEquals("Server refused the connection.", helloErrFailureMessage("  "))
    }
}
