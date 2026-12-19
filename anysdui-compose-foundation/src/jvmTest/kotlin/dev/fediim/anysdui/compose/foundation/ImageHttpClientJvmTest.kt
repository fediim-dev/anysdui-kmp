package dev.fediim.anysdui.compose.foundation

import com.sun.net.httpserver.HttpServer
import io.ktor.client.request.get
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlinx.coroutines.runBlocking
import okhttp3.Dns

/**
 * The JVM image client: the resolver filter is in the client the factory builds, and that client
 * follows no redirect.
 */
class ImageHttpClientJvmTest {

    private fun address(text: String): InetAddress =
        InetAddress.getByName(text) // literals only: no lookup happens

    private fun resolver(vararg addresses: String) = Dns { addresses.map(::address) }

    /**
     * A loopback server that answers every path with a 302 to `/target`; [block] gets its port and
     * the paths it saw.
     */
    private fun withServer(block: (port: Int, paths: List<String>) -> Unit) {
        val paths = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            paths += exchange.requestURI.path
            exchange.responseHeaders.add("Location", "/target")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.start()
        try {
            block(server.address.port, paths)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun aNameWithAnyBlockedAddressIsRefused() {
        for (addresses in
            listOf(
                arrayOf("10.0.0.1"),
                arrayOf("8.8.8.8", "169.254.169.254"),
                arrayOf("fd00:ec2::254"),
                arrayOf("::ffff:10.0.0.1"),
            )) {
            val thrown =
                assertFailsWith<UnknownHostException>(addresses.joinToString()) {
                    ImageDns(resolver(*addresses)).lookup("img.test")
                }
            assertFalse(
                "img.test" in thrown.message.orEmpty() || "10.0" in thrown.message.orEmpty()
            )
        }
    }

    @Test
    fun publicAddressesAndTheNameLocalhostPass() {
        assertEquals(
            listOf(address("8.8.8.8"), address("2001:4860:4860::8888")),
            ImageDns(resolver("8.8.8.8", "2001:4860:4860::8888")).lookup("img.test"),
        )
        assertEquals(
            listOf(address("127.0.0.1")),
            ImageDns(resolver("127.0.0.1")).lookup("localhost"),
        )
        assertFailsWith<UnknownHostException> {
            ImageDns(resolver("127.0.0.1")).lookup("localhost.img.test")
        }
    }

    @Test
    fun theFactorysClientNeverConnectsToANameThatResolvesToABlockedAddress() =
        withServer { port, paths ->
            for (resolved in listOf("10.0.0.1", "127.0.0.1")) {
                newImageHttpClient(resolver(resolved)).use { client ->
                    assertFailsWith<Exception>(resolved) {
                        runBlocking { client.get("http://img.test:$port/a.png") }
                    }
                }
            }
            assertEquals(
                emptyList(),
                paths,
                "the loopback server was reached through a filtered name",
            )
        }

    @Test
    fun theSharedClientDoesNotFollowARedirect() = withServer { port, paths ->
        val status = runBlocking {
            imageHttpClient().get("http://127.0.0.1:$port/a.png").status.value
        }
        assertEquals(302, status)
        assertEquals(listOf("/a.png"), paths)
    }
}
