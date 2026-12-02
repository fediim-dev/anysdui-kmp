package dev.fediim.anysdui.transport.ktor

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** The readiness probe of [startTestServerWithRetry] accepts only the server it started. */
class KtorTestServerTest {
    private val proxyText = "This is an explicit proxy server. Does not respond to relative URIs."

    /**
     * Runs [block] with the port of a listener on `127.0.0.1` that is not a test server and answers
     * `/__ready` with [status] and [body].
     */
    private fun <T> withForeignListener(status: Int, body: String, block: (port: Int) -> T): T {
        val foreign = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        foreign.createContext("/__ready") { exchange ->
            val bytes = body.encodeToByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        foreign.start()
        try {
            return block(foreign.address.port)
        } finally {
            foreign.stop(0)
        }
    }

    private fun readyBody(port: Int): String =
        URI("http://127.0.0.1:$port/__ready").toURL().readText()

    @Test
    fun anotherListenerAnswering200IsNotThisServer() {
        val result =
            withForeignListener(200, "ok") { port -> probeReady(port, token = "this-start") }

        val notThis = assertIs<ProbeResult.NotThisServer>(result)
        assertEquals(200, notThis.code)
        assertTrue("body=ok" in notThis.detail, notThis.detail)
    }

    @Test
    fun anotherListenerAnswering400IsNotThisServerAndItsAnswerIsKept() {
        val result =
            withForeignListener(400, proxyText) { port -> probeReady(port, token = "this-start") }

        val notThis = assertIs<ProbeResult.NotThisServer>(result)
        assertEquals(400, notThis.code)
        assertTrue(proxyText in notThis.detail, notThis.detail)
    }

    @Test
    fun theTokenOfThisStartIsReady() {
        val result =
            withForeignListener(200, "this-start") { port ->
                probeReady(port, token = "this-start")
            }

        assertEquals(ProbeResult.Ready, result)
    }

    @Test
    fun aStartedServerListensOnLoopbackOnlyAndEachStartHasItsOwnToken() {
        startTestServerWithRetry {}
            .use { first ->
                startTestServerWithRetry {}
                    .use { second ->
                        val connectors = runBlocking { first.server.engine.resolvedConnectors() }
                        assertEquals(listOf("127.0.0.1"), connectors.map { it.host })
                        assertEquals(first.port, connectors.single().port)
                        assertNotEquals(readyBody(first.port), readyBody(second.port))
                    }
            }
    }
}
