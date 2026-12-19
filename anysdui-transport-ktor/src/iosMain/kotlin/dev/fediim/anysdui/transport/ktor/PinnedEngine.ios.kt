package dev.fediim.anysdui.transport.ktor

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFRelease
import platform.Foundation.NSURLAuthenticationChallenge
import platform.Foundation.NSURLAuthenticationMethodServerTrust
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLSessionAuthChallengeCancelAuthenticationChallenge
import platform.Foundation.NSURLSessionAuthChallengeUseCredential
import platform.Foundation.credentialForTrust
import platform.Foundation.serverTrust
import platform.Security.SecCertificateCopyData
import platform.Security.SecCertificateCopyKey
import platform.Security.SecCertificateRef
import platform.Security.SecKeyCopyExternalRepresentation
import platform.Security.SecTrustCopyCertificateChain

internal actual fun platformPinnedEngine(pin: ByteArray): HttpClientEngine {
    throw UnsupportedOperationException(PINNED_MODE_UNVERIFIED)
}

/** The G2 SPKI header (RFC-0015) that precedes a key's raw point. */
private val IOS_P256_SPKI_HEADER: ByteArray =
    byteArrayOf(
        0x30,
        0x59,
        0x30,
        0x13,
        0x06,
        0x07,
        0x2a,
        0x86.toByte(),
        0x48,
        0xce.toByte(),
        0x3d,
        0x02,
        0x01,
        0x06,
        0x08,
        0x2a,
        0x86.toByte(),
        0x48,
        0xce.toByte(),
        0x3d,
        0x03,
        0x01,
        0x07,
        0x03,
        0x42,
        0x00,
    )

/**
 * The Darwin engine that applies the G2 check to the leaf of a server-trust challenge.
 *
 * [Invariant] Written for RFC-0015 T4 and NEVER COMPILED OR RUN on any host (no host builds iOS
 * yet); its cinterop names and signatures were read from the Kotlin/Native 2.3.21 iOS platform
 * klibs; [platformPinnedEngine] throws before this is reachable and nothing calls it. A challenge
 * that is not server trust, a mismatch and any error cancel the challenge.
 *
 * [Anti-Pattern] Before this is enabled, on a macOS host: refuse non-https schemes (a pairing app
 * may allow local-network cleartext, which would bypass the check), assert the key type and size
 * with `SecKeyCopyAttributes` so the SPKI tie covers the curve, and confirm that Ktor Darwin's
 * delegate declines native redirects (per security review).
 */
@OptIn(ExperimentalForeignApi::class)
internal fun darwinPinnedEngine(pin: ByteArray): HttpClientEngine = Darwin.create {
    handleChallenge { _, _, challenge, completionHandler ->
        val trusted =
            try {
                leafOfServerTrustMatchesPin(challenge, pin)
            } catch (e: Exception) {
                false
            }
        val serverTrust = challenge.protectionSpace.serverTrust
        if (trusted && serverTrust != null) {
            completionHandler(
                NSURLSessionAuthChallengeUseCredential.convert(),
                NSURLCredential.credentialForTrust(serverTrust),
            )
        } else {
            completionHandler(
                NSURLSessionAuthChallengeCancelAuthenticationChallenge.convert(),
                null,
            )
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun leafOfServerTrustMatchesPin(
    challenge: NSURLAuthenticationChallenge,
    pin: ByteArray,
): Boolean {
    if (challenge.protectionSpace.authenticationMethod != NSURLAuthenticationMethodServerTrust) {
        return false
    }
    val trust = challenge.protectionSpace.serverTrust ?: return false
    val chain = SecTrustCopyCertificateChain(trust) ?: return false
    try {
        if (CFArrayGetCount(chain) < 1) return false
        val leaf: SecCertificateRef =
            CFArrayGetValueAtIndex(chain, 0)?.reinterpret() ?: return false
        val certData = SecCertificateCopyData(leaf) ?: return false
        val key = SecCertificateCopyKey(leaf) ?: return false
        val keyData = SecKeyCopyExternalRepresentation(key, null) ?: return false
        try {
            val platformSpki = IOS_P256_SPKI_HEADER + keyData.toByteArray()
            return leafKeyMatchesPin(
                certData.toByteArray(),
                platformSpki,
                pin,
                ::commonCryptoSha256,
            )
        } finally {
            CFRelease(certData)
            CFRelease(key)
            CFRelease(keyData)
        }
    } finally {
        CFRelease(chain)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun CFDataRef.toByteArray(): ByteArray {
    val length = CFDataGetLength(this).toInt()
    val bytes = CFDataGetBytePtr(this) ?: return ByteArray(0)
    return ByteArray(length) { index -> bytes[index].toByte() }
}

@OptIn(ExperimentalForeignApi::class)
private fun commonCryptoSha256(input: ByteArray): ByteArray {
    val digest = ByteArray(CC_SHA256_DIGEST_LENGTH)
    input.usePinned { source ->
        digest.usePinned { target ->
            CC_SHA256(source.addressOf(0), input.size.toUInt(), target.addressOf(0).reinterpret())
        }
    }
    return digest
}
