package dev.fediim.anysdui.transport.ktor

import kotlin.io.encoding.Base64

/** The fixed 26-byte P-256 SubjectPublicKeyInfo header of RFC-0015 G2. */
private val P256_SPKI_HEADER: ByteArray =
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

private const val SPKI_LENGTH = 91
private const val POINT_LENGTH = 65
private const val COORDINATE_LENGTH = 32
private const val SEQUENCE_TAG = 0x30
private const val VERSION_TAG = 0xA0

private val unpaddedBase64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

/**
 * One DER element found by [readDerElement]: [start] is the offset of its tag, [contentStart] and
 * [end] bound its content.
 */
private class DerElement(val tag: Int, val start: Int, val contentStart: Int, val end: Int)

/**
 * Reads the definite-length DER element at [offset] inside `der[0, limit)`, or null when it is
 * indefinite, longer than two length bytes, or runs past [limit].
 */
private fun readDerElement(der: ByteArray, offset: Int, limit: Int): DerElement? {
    if (offset < 0 || offset + 2 > limit) return null
    val tag = der[offset].toInt() and 0xFF
    val first = der[offset + 1].toInt() and 0xFF
    var contentStart = offset + 2
    val length: Int
    when {
        first < 0x80 -> length = first
        first == 0x81 -> {
            if (contentStart + 1 > limit) return null
            length = der[contentStart].toInt() and 0xFF
            contentStart += 1
        }
        first == 0x82 -> {
            if (contentStart + 2 > limit) return null
            length =
                ((der[contentStart].toInt() and 0xFF) shl 8) or
                    (der[contentStart + 1].toInt() and 0xFF)
            contentStart += 2
        }
        else -> return null
    }
    val end = contentStart + length
    if (end > limit) return null
    return DerElement(tag, offset, contentStart, end)
}

/**
 * The DER SubjectPublicKeyInfo of an X.509 certificate, or null when the certificate does not parse
 * or the key is not exactly the G2 shape: the 26-byte P-256 header, `04`, x and y.
 */
private fun pinnedSpki(certDer: ByteArray): ByteArray? {
    val certificate = readDerElement(certDer, 0, certDer.size) ?: return null
    if (certificate.tag != SEQUENCE_TAG || certificate.end != certDer.size) return null
    val tbs = readDerElement(certDer, certificate.contentStart, certificate.end) ?: return null
    if (tbs.tag != SEQUENCE_TAG) return null
    var offset = tbs.contentStart
    val first = readDerElement(certDer, offset, tbs.end) ?: return null
    if (first.tag == VERSION_TAG) offset = first.end
    // serial, signature algorithm, issuer, validity, subject
    repeat(5) {
        val skipped = readDerElement(certDer, offset, tbs.end) ?: return null
        offset = skipped.end
    }
    val spki = readDerElement(certDer, offset, tbs.end) ?: return null
    if (spki.tag != SEQUENCE_TAG) return null
    val bytes = certDer.copyOfRange(spki.start, spki.end)
    if (bytes.size != SPKI_LENGTH) return null
    val headerSize = P256_SPKI_HEADER.size
    if (!constantTimeEquals(bytes.copyOfRange(0, headerSize), P256_SPKI_HEADER)) return null
    if (bytes[headerSize].toInt() != 0x04) return null
    return bytes
}

/** The 65-byte uncompressed point of the G2 SPKI of [certDer], or null on anything else. */
internal fun pinnedSpkiPoint(certDer: ByteArray): ByteArray? {
    val spki = pinnedSpki(certDer) ?: return null
    return spki.copyOfRange(P256_SPKI_HEADER.size, SPKI_LENGTH)
}

/**
 * The RFC 7638 input `{"crv":"P-256","kty":"EC","x":"…","y":"…"}` of a 65-byte uncompressed point;
 * [IllegalArgumentException] for any other point.
 */
internal fun jwkThumbprintInput(point: ByteArray): ByteArray {
    require(point.size == POINT_LENGTH && point[0].toInt() == 0x04) { "not an uncompressed point" }
    val x = unpaddedBase64Url.encode(point.copyOfRange(1, 1 + COORDINATE_LENGTH))
    val y = unpaddedBase64Url.encode(point.copyOfRange(1 + COORDINATE_LENGTH, POINT_LENGTH))
    return """{"crv":"P-256","kty":"EC","x":"$x","y":"$y"}""".encodeToByteArray()
}

/**
 * True only when the walker's SPKI of [leafCertDer] equals [platformKeySpki] (the platform's own
 * parse of the same leaf) and the RFC 7638 SHA-256 thumbprint of its point equals [pin].
 *
 * [Invariant] Any parse error, size mismatch or exception answers false.
 */
internal fun leafKeyMatchesPin(
    leafCertDer: ByteArray,
    platformKeySpki: ByteArray,
    pin: ByteArray,
    sha256: (ByteArray) -> ByteArray,
): Boolean {
    try {
        val spki = pinnedSpki(leafCertDer) ?: return false
        if (!constantTimeEquals(spki, platformKeySpki)) return false
        val point = spki.copyOfRange(P256_SPKI_HEADER.size, SPKI_LENGTH)
        return constantTimeEquals(sha256(jwkThumbprintInput(point)), pin)
    } catch (e: Exception) {
        return false
    }
}

private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
    if (a.size != b.size) return false
    var difference = 0
    for (i in a.indices) {
        difference = difference or (a[i].toInt() xor b[i].toInt())
    }
    return difference == 0
}
