package dev.fediim.anysdui.compose.foundation

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import okhttp3.Dns

/**
 * Resolves through [delegate] and refuses a name when any of its addresses is blocked
 * ([isBlockedAddress]). OkHttp connects only to the addresses returned here, so a name cannot
 * resolve differently at connect time.
 *
 * The name `localhost` is passed through: `checkImageUrl` has already required the development flag
 * for it. OkHttp does not call this for an IP-literal host; `checkImageUrl` judges those.
 * [Invariant] The exception names neither the host nor its addresses.
 */
internal class ImageDns(private val delegate: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = delegate.lookup(hostname)
        if (
            !hostname.equals("localhost", ignoreCase = true) &&
                addresses.any { isBlockedAddress(it.address) }
        ) {
            throw UnknownHostException("image host resolves to a blocked address")
        }
        return addresses
    }
}

/**
 * A new image client that resolves names through [resolver] behind [ImageDns]. No proxy: with one,
 * only the proxy's name would be resolved here and the address check would not see the image host.
 */
internal fun newImageHttpClient(resolver: Dns = Dns.SYSTEM): HttpClient =
    HttpClient(OkHttp) {
        imageClientDefaults()
        engine {
            dns = ImageDns(resolver)
            proxy = Proxy.NO_PROXY
            config {
                followRedirects(false)
                followSslRedirects(false)
            }
        }
    }

private val sharedImageHttpClient: HttpClient by lazy { newImageHttpClient() }

internal actual fun imageHttpClient(): HttpClient = sharedImageHttpClient

internal actual val publicHttpsImagesAvailable: Boolean = true
