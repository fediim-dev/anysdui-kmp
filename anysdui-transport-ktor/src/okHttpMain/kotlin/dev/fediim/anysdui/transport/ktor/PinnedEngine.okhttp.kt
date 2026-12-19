package dev.fediim.anysdui.transport.ktor

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedTrustManager
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient

private const val PINNED_KEY_REFUSED = "server key does not match the pinned key"

internal actual fun platformPinnedEngine(pin: ByteArray): HttpClientEngine = OkHttp.create {
    config(pinnedOkHttpConfig(pin))
}

private fun sha256(input: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(input)

/** True only when [leaf] passes the G2 check against [pin], with the platform's own SPKI parse. */
private fun leafMatchesPin(leaf: X509Certificate, pin: ByteArray): Boolean =
    leafKeyMatchesPin(leaf.encoded, leaf.publicKey.encoded, pin, ::sha256)

/**
 * Trusts a chain only when its certificate at position 0 passes the G2 check against the pin.
 *
 * [Invariant] Later chain elements are ignored, validity dates are not checked, and any exception
 * refuses the chain with a fixed [CertificateException] text that repeats neither the pin nor the
 * certificate. It never trusts a client and has no accepted issuers.
 */
internal class PinnedTrustManager(private val pin: ByteArray) : X509ExtendedTrustManager() {

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val matches =
            try {
                chain != null && chain.isNotEmpty() && leafMatchesPin(chain[0], pin)
            } catch (e: Exception) {
                false
            }
        if (!matches) throw CertificateException(PINNED_KEY_REFUSED)
    }

    override fun checkServerTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
        socket: Socket?,
    ) = checkServerTrusted(chain, authType)

    override fun checkServerTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
        engine: SSLEngine?,
    ) = checkServerTrusted(chain, authType)

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("client certificates are not trusted")
    }

    override fun checkClientTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
        socket: Socket?,
    ) = checkClientTrusted(chain, authType)

    override fun checkClientTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
        engine: SSLEngine?,
    ) = checkClientTrusted(chain, authType)

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

/**
 * The OkHttp settings of the pinned engine: [PinnedTrustManager] and a host name verifier that
 * re-checks the same G2 thumbprint on the session's leaf, TLS 1.2 and 1.3 only, and no redirect
 * following and no connection retry.
 */
internal fun pinnedOkHttpConfig(pin: ByteArray): OkHttpClient.Builder.() -> Unit = {
    val trustManager = PinnedTrustManager(pin)
    val sslContext = SSLContext.getInstance("TLS")
    sslContext.init(null, arrayOf(trustManager), SecureRandom())
    val verifier = HostnameVerifier { _, session ->
        try {
            val leaf = session.peerCertificates[0] as X509Certificate
            leafMatchesPin(leaf, pin)
        } catch (e: Exception) {
            false
        }
    }
    sslSocketFactory(sslContext.socketFactory, trustManager)
    hostnameVerifier(verifier)
    connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
    followRedirects(false)
    followSslRedirects(false)
    retryOnConnectionFailure(false)
}
