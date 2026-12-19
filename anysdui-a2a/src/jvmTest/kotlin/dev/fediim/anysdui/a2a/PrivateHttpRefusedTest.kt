package dev.fediim.anysdui.a2a

import io.ktor.client.engine.okhttp.OkHttp
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** RFC-0015 TC-17 through the public entry: cleartext to a private address never leaves. */
class PrivateHttpRefusedTest {

    private fun connect(
        origin: String,
        allowInsecureLoopback: Boolean,
        requests: AtomicInteger,
    ): A2aException {
        val engine = OkHttp.create {
            addInterceptor { chain ->
                requests.incrementAndGet()
                chain.proceed(chain.request())
            }
        }
        try {
            val connection =
                A2aAgentConnection(
                    origin,
                    listOf("https://a2ui.org/specification/v1_0/catalogs/basic_catalog.json"),
                    engine,
                    allowInsecureLoopback = allowInsecureLoopback,
                )
            connection.retryBaseDelayMs = 1
            return assertFailsWith<A2aException> { runBlocking { connection.connect() } }
        } finally {
            engine.close()
        }
    }

    @Test
    fun privateNetworkHttpIsRefusedBeforeAnyRequestWithAndWithoutTheLoopbackFlag() {
        for (origin in listOf("http://192.168.1.20:8443", "http://192.168.0.1")) {
            for (flag in listOf(false, true)) {
                val requests = AtomicInteger()
                val error = connect(origin, flag, requests)
                assertEquals(A2aErrorKind.INSECURE_TRANSPORT, error.error.kind, "$origin $flag")
                assertEquals(0, requests.get(), "$origin $flag")
            }
        }
    }

    @Test
    fun loopbackHttpWithTheFlagReachesTheEngine() {
        val closedPort = ServerSocket(0).use { it.localPort }
        val requests = AtomicInteger()
        val error = connect("http://127.0.0.1:$closedPort", true, requests)
        assertEquals(A2aErrorKind.UNREACHABLE, error.error.kind)
        assertTrue(requests.get() >= 1, "requests ${requests.get()}")
    }
}
