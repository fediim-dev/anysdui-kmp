package dev.fediim.anysdui.a2a

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * [FakeA2aAgent] listens on loopback and its readiness probe accepts only the server it started
 * (as #513).
 */
class FakeA2aAgentTest {
    private val proxyText = "This is an explicit proxy server. Does not respond to relative URIs."

    /**
     * Runs [block] with the port of a listener on `127.0.0.1` that is not a fake agent and answers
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

    private fun readyBody(agent: FakeA2aAgent): String =
        URI("${agent.origin}/__ready").toURL().readText()

    @Test
    fun anotherListenerAnswering200OkIsNotTheFakeAgent() {
        withForeignListener(200, "ok") { port ->
            val failure = assertNotNull(readinessFailure(port, token = "this-start"))
            assertTrue("port $port" in failure, failure)
            assertTrue("HTTP 200" in failure, failure)
            assertTrue("body=ok" in failure, failure)
        }
    }

    @Test
    fun anotherListenerAnswering400IsNotTheFakeAgentAndItsAnswerIsKept() {
        withForeignListener(400, proxyText) { port ->
            val failure = assertNotNull(readinessFailure(port, token = "this-start"))
            assertTrue("port $port" in failure, failure)
            assertTrue("HTTP 400" in failure, failure)
            assertTrue(proxyText in failure, failure)
        }
    }

    @Test
    fun theTokenOfThisStartIsReady() {
        assertNull(
            withForeignListener(200, "this-start") { port ->
                readinessFailure(port, token = "this-start")
            }
        )
    }

    @Test
    fun aStartedAgentListensOnLoopbackOnlyAndEachStartHasItsOwnToken() {
        FakeA2aAgent().use { first ->
            FakeA2aAgent().use { second ->
                val connectors = runBlocking { first.server.engine.resolvedConnectors() }
                assertEquals(listOf("127.0.0.1"), connectors.map { it.host })
                assertEquals(first.port, connectors.single().port)
                assertNotEquals(readyBody(first), readyBody(second))
            }
        }
    }
}
