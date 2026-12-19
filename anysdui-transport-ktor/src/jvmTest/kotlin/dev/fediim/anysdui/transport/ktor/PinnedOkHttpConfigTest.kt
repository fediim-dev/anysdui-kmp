package dev.fediim.anysdui.transport.ktor

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import java.lang.reflect.Proxy
import java.net.Socket
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient

/** The pinned trust manager, host name verifier and OkHttp settings (RFC-0015 TC-15, TC-19). */
class PinnedOkHttpConfigTest {
    private val refusal = "server key does not match the pinned key"
    private val backend = TestBackend()
    private val closeables = mutableListOf<AutoCloseable>(backend)

    @AfterTest
    fun tearDown() {
        closeables.forEach { runCatching { it.close() } }
    }

    private fun pinBytes(identity: TestIdentity) =
        java.util.Base64.getUrlDecoder().decode(identity.pin)

    private fun assertRefuses(pin: ByteArray, chain: Array<X509Certificate>?) {
        val manager = PinnedTrustManager(pin)
        val socket: Socket? = null
        val engine: SSLEngine? = null
        for (call in
            listOf<() -> Unit>(
                { manager.checkServerTrusted(chain, "EC") },
                { manager.checkServerTrusted(chain, "EC", socket) },
                { manager.checkServerTrusted(chain, "EC", engine) },
            )) {
            val error = assertFailsWith<CertificateException> { call() }
            assertEquals(refusal, error.message)
        }
    }

    private fun assertTrusts(pin: ByteArray, chain: Array<X509Certificate>) {
        val manager = PinnedTrustManager(pin)
        val socket: Socket? = null
        val engine: SSLEngine? = null
        manager.checkServerTrusted(chain, "EC")
        manager.checkServerTrusted(chain, "EC", socket)
        manager.checkServerTrusted(chain, "EC", engine)
    }

    @Test
    fun theTrustManagerTrustsOnlyTheLeafAtPositionZero() {
        val pinned = TestIdentity()
        val other = TestIdentity()
        val pin = pinBytes(pinned)
        assertTrusts(pin, arrayOf(pinned.certificate))
        assertTrusts(pin, arrayOf(pinned.certificate, other.certificate))
        assertRefuses(pin, arrayOf(other.certificate))
        assertRefuses(pin, arrayOf(other.certificate, pinned.certificate))
        assertRefuses(pin, emptyArray())
        assertRefuses(pin, null)
    }

    @Test
    fun theTrustManagerRefusesAClientAndHasNoIssuers() {
        val pinned = TestIdentity()
        val manager = PinnedTrustManager(pinBytes(pinned))
        val chain = arrayOf(pinned.certificate)
        val socket: Socket? = null
        val engine: SSLEngine? = null
        assertFailsWith<CertificateException> { manager.checkClientTrusted(chain, "EC") }
        assertFailsWith<CertificateException> { manager.checkClientTrusted(chain, "EC", socket) }
        assertFailsWith<CertificateException> { manager.checkClientTrusted(chain, "EC", engine) }
        assertEquals(0, manager.acceptedIssuers.size)
    }

    @Test
    fun theTrustManagerRefusesACertificateWhoseEncodingAndKeyDisagree() {
        val pinned = TestIdentity()
        val other = TestIdentity()
        val pin = pinBytes(pinned)
        // Encoding carries the pinned SPKI, the platform key is another one: the tie refuses.
        assertRefuses(pin, arrayOf(DelegatingCertificate(other.certificate, pinned.der)))
        // The same cert with a matching key is trusted, so the tie is what refused.
        assertTrusts(pin, arrayOf(DelegatingCertificate(pinned.certificate, pinned.der)))
    }

    @Test
    fun tc15TheTrustManagerRefusesExplicitParametersWithItsFixedText() {
        val pinned = TestIdentity()
        val explicitDer = certificateDer(explicitParameterSpki(pinned.point), pinned.keys.private)
        val cert = DelegatingCertificate(pinned.certificate, explicitDer)
        val error =
            assertFailsWith<CertificateException> {
                PinnedTrustManager(pinBytes(pinned)).checkServerTrusted(arrayOf(cert), "EC")
            }
        assertEquals(refusal, error.message)
        assertFalse(error.message!!.contains(pinned.pin))
    }

    private fun session(peers: () -> Array<java.security.cert.Certificate>): SSLSession =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SSLSession::class.java)) {
            _,
            method,
            _ ->
            if (method.name == "getPeerCertificates") peers()
            else error("unexpected ${method.name}")
        } as SSLSession

    private fun verifierFor(identity: TestIdentity) =
        OkHttpClient.Builder()
            .apply(pinnedOkHttpConfig(pinBytes(identity)))
            .build()
            .hostnameVerifier

    @Test
    fun theHostNameVerifierChecksTheKeyNotTheName() {
        val pinned = TestIdentity()
        val other = TestIdentity()
        val verifier = verifierFor(pinned)
        assertTrue(verifier.verify("anything.example", session { arrayOf(pinned.certificate) }))
        assertTrue(
            verifier.verify(
                "anything.example",
                session { arrayOf(pinned.certificate, other.certificate) },
            )
        )
        assertFalse(verifier.verify("127.0.0.1", session { arrayOf(other.certificate) }))
        assertFalse(
            verifier.verify("127.0.0.1", session { arrayOf(other.certificate, pinned.certificate) })
        )
        assertFalse(
            verifier.verify(
                "x",
                session { arrayOf(DelegatingCertificate(other.certificate, pinned.der)) },
            )
        )
        assertFalse(verifier.verify("x", session { throw SSLPeerUnverifiedException("none") }))
        assertFalse(verifier.verify("x", session { emptyArray() }))
    }

    @Test
    fun tc19OkHttpIsBuiltWithoutRedirectsRetriesOrCleartext() {
        val client = OkHttpClient.Builder().apply(pinnedOkHttpConfig(ByteArray(32))).build()
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertFalse(client.retryOnConnectionFailure)
        assertEquals(listOf(ConnectionSpec.MODERN_TLS), client.connectionSpecs)
    }

    private fun tls(identity: TestIdentity, closeAfterHandshake: Boolean = false) =
        PinnedTlsServer(
                listOf(identity.certificate),
                identity.keys.private,
                backend.port,
                closeAfterHandshake,
            )
            .also { closeables += it }

    @Test
    fun tc19ARedirectComesBackUnfollowed() {
        val identity = TestIdentity()
        val server = tls(identity)
        val response = pinnedGet("https://127.0.0.1:${server.port}/redirect", identity.pin)
        assertEquals(HttpStatusCode.Found, response.status)
        assertEquals("/target", response.headers[HttpHeaders.Location])
        assertEquals(1, backend.hits("/redirect"))
        assertEquals(0, backend.hits("/target"))
    }

    /** One OkHttp client: a good GET, the server drops its connections, a second GET. */
    private fun secondGetAfterDrop(
        server: PinnedTlsServer,
        retry: Boolean,
        pin: String,
    ): Throwable? = runBlocking {
        val engine = OkHttp.create {
            config(pinnedOkHttpConfig(java.util.Base64.getUrlDecoder().decode(pin)))
            if (retry) config { retryOnConnectionFailure(true) }
        }
        val client = HttpClient(engine) { followRedirects = false }
        try {
            withTimeout(10_000) {
                assertEquals(
                    HttpStatusCode.OK,
                    client.get("https://127.0.0.1:${server.port}/hello").status,
                )
                server.dropConnections()
                try {
                    client.get("https://127.0.0.1:${server.port}/hello")
                    null
                } catch (e: Throwable) {
                    e
                }
            }
        } finally {
            client.close()
            engine.close()
        }
    }

    @Test
    fun tc19AConnectionDroppedAfterTheHandshakeFailsTheRequestWithOneConnection() {
        val identity = TestIdentity()
        val server = tls(identity, closeAfterHandshake = true)
        val failure = pinnedGetFailure("https://127.0.0.1:${server.port}/hello", identity.pin)
        assertFalse(failure is CertificateException)
        assertEquals(1, server.accepted.get())
    }

    @Test
    fun tc19AStalePooledConnectionIsNotRetried() {
        val identity = TestIdentity()
        val server = tls(identity)
        val failure = secondGetAfterDrop(server, retry = false, pin = identity.pin)
        assertTrue(failure != null, "the second request fails")
        assertEquals(1, server.accepted.get())
    }

    @Test
    fun tc19ControlWithRetryOnTheStalePooledConnectionOpensASecondOne() {
        val identity = TestIdentity()
        val server = tls(identity)
        assertEquals(null, secondGetAfterDrop(server, retry = true, pin = identity.pin))
        assertEquals(2, server.accepted.get())
    }

    @Test
    fun tc19CleartextThroughThePinnedEngineIsRefused() {
        val identity = TestIdentity()
        val failure = pinnedGetFailure("http://127.0.0.1:${backend.port}/hello", identity.pin)
        assertTrue(failure !is CertificateException)
        assertEquals(0, backend.total.get())
    }
}
