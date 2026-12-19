package dev.fediim.anysdui.transport.ktor

import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import java.security.cert.X509Certificate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** RFC-0015 TC-10 to TC-15 and TC-18 end to end, for HTTP and for the WebSocket. */
class PinnedEngineTest {
    private val backend = TestBackend()
    private val closeables = mutableListOf<AutoCloseable>(backend)

    @AfterTest
    fun tearDown() {
        closeables.forEach { runCatching { it.close() } }
    }

    private fun tls(chain: List<X509Certificate>, key: java.security.PrivateKey) =
        PinnedTlsServer(chain, key, backend.port).also { closeables += it }

    private fun url(server: PinnedTlsServer, path: String = "/hello") =
        "https://127.0.0.1:${server.port}$path"

    /** HTTP and WebSocket both refuse, and nothing decrypted reaches the server or backend. */
    private fun assertRefused(server: PinnedTlsServer, pin: String): Throwable {
        val failure = pinnedGetFailure(url(server), pin)
        val states = pinnedWebSocketStates(server.port, pin)
        assertTrue(states.any { it is WebSocketConnectionState.Failed }, "$states")
        assertTrue(states.none { it is WebSocketConnectionState.Connected }, "$states")
        assertTrue(server.accepted.get() >= 2, "the client reached the server: ${server.accepted}")
        assertEquals(0L, server.applicationBytes.get())
        assertEquals(0, backend.total.get())
        return failure
    }

    @Test
    fun tc10MatchingPinAcceptsAnExpiredSelfSignedCertificate() {
        val identity = TestIdentity()
        assertTrue(identity.certificate.notAfter.before(java.util.Date()), "the cert is expired")
        val server = tls(listOf(identity.certificate), identity.keys.private)

        val response = pinnedGet(url(server), identity.pin)
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("hello", runBlocking { response.bodyAsText() })

        val states = pinnedWebSocketStates(server.port, identity.pin)
        assertTrue(states.contains(WebSocketConnectionState.Connected), "$states")
        assertTrue(server.applicationBytes.get() > 0)
        assertEquals(1, backend.hits("/a2ui"))
    }

    @Test
    fun tc11PinForAnotherKeyRefusesBeforeAnyApplicationByte() {
        val k1 = "xx0BcA-wMohw8atYDJOe6peGModklG2wRHBlXHMvl0M"
        val server = TestIdentity().let { tls(listOf(it.certificate), it.keys.private) }
        assertRefused(server, k1)
    }

    @Test
    fun tc12PinnedCertificateSignedWithAnotherKeyIsRefused() {
        val pinned = TestIdentity()
        val signer = TestIdentity()
        val server = tls(listOf(pinned.certificate), signer.keys.private)
        assertRefused(server, pinned.pin)
    }

    @Test
    fun tc13SameSubjectDifferentKeyIsRefused() {
        val pinned = TestIdentity("shared-subject")
        val impostor = TestIdentity("shared-subject")
        val server = tls(listOf(impostor.certificate), impostor.keys.private)
        assertRefused(server, pinned.pin)
    }

    @Test
    fun tc14PinnedCertificateBehindAnotherLeafIsRefused() {
        val pinned = TestIdentity()
        val leaf = TestIdentity()
        val server = tls(listOf(leaf.certificate, pinned.certificate), leaf.keys.private)
        assertRefused(server, pinned.pin)
    }

    @Test
    fun tc15ExplicitParameterEncodingOfThePinnedKeyIsRefused() {
        val pinned = TestIdentity()
        val explicitDer = certificateDer(explicitParameterSpki(pinned.point), pinned.keys.private)
        val delegating = DelegatingCertificate(pinned.certificate, explicitDer)
        val server = tls(listOf(delegating), pinned.keys.private)

        // The JDK client refuses to parse explicit parameters before the trust manager runs
        // (plan L6); PinnedOkHttpConfigTest checks the trust manager's own refusal text.
        assertRefused(server, pinned.pin)
    }

    @Test
    fun tc18PinnedTransportIsSecureOwnsItsClientAndNeverFollowsRedirects() {
        val identity = TestIdentity()
        val transport =
            WebSocketTransport.pinned(
                host = "127.0.0.1",
                port = 1,
                supportedCatalogIds = emptyList(),
                pin = identity.pin,
            )
        assertTrue(transport.isSecure)
        assertNull(transport.client.pluginOrNull(HttpRedirect))
        val clientJob = transport.client.coroutineContext[Job]!!
        val engineJob = transport.client.engine.coroutineContext[Job]!!
        assertTrue(clientJob.isActive)
        assertTrue(engineJob.isActive)

        transport.close()

        runBlocking {
            withTimeout(10_000) {
                clientJob.join()
                engineJob.join()
            }
        }
        assertTrue(clientJob.isCompleted)
        assertTrue(engineJob.isCompleted)
    }

    @Test
    fun tc18PinnedFactoriesTakeNoSecureFlagAndNoClient() {
        val methods =
            Class.forName("dev.fediim.anysdui.transport.ktor.PinnedEngineKt")
                .declaredMethods
                .filter { it.name.startsWith("pinned") }
        assertTrue(methods.any { it.name == "pinnedHttpEngine" })
        assertTrue(methods.any { it.name == "pinned" })
        for (method in methods) {
            for (type in method.parameterTypes) {
                assertFalse(
                    type == Boolean::class.javaPrimitiveType ||
                        type == java.lang.Boolean::class.java ||
                        type == io.ktor.client.HttpClient::class.java,
                    "${method.name} takes $type",
                )
            }
        }
    }

    @Test
    fun theOpenConstructorStillBuildsAnInsecureTransport() {
        val transport = WebSocketTransport("127.0.0.1", 1, supportedCatalogIds = emptyList())
        assertFalse(transport.isSecure)
        transport.close()
    }
}
