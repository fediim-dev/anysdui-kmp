package dev.fediim.anysdui.transport.ktor

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** RFC-0015 §12.1 vectors, the DER walker and pin parsing (T1 and T2 of the RFC). */
class PinnedKeyCheckTest {
    private class Vector(
        val id: String,
        val x: String,
        val y: String,
        val jwk: String,
        val pin: String,
    )

    private val vectors =
        listOf(
            Vector(
                "K-1",
                "6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296",
                "4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5",
                """{"crv":"P-256","kty":"EC","x":"axfR8uEsQkf4vOblY6RA8ncDfYEt6zOg9KE5RdiYwpY","y":"T-NC4v4af5uO5-tKfA-eFivOM1drMV7Oy7ZAaDe_UfU"}""",
                "xx0BcA-wMohw8atYDJOe6peGModklG2wRHBlXHMvl0M",
            ),
            Vector(
                "K-2",
                "7cf27b188d034f7e8a52380304b51ac3c08969e277f21b35a60b48fc47669978",
                "07775510db8ed040293d9ac69f7430dbba7dade63ce982299e04b79d227873d1",
                """{"crv":"P-256","kty":"EC","x":"fPJ7GI0DT36KUjgDBLUaw8CJaeJ38hs1pgtI_EdmmXg","y":"B3dVENuO0EApPZrGn3Qw27p9reY86YIpngS3nSJ4c9E"}""",
                "AhqHzaYXA5MzmDCrsseUsVBGKyfhDhvekx0THjH_xIE",
            ),
            Vector(
                "K-3",
                "986ae2506f1ff104d04230861d8f4b498f4bc4c6d009b30f7544dc129b82d28d",
                "003cccc0a6460e0ae328a4d97d3c7b61d86fc6289c189f2525110c441bb07e97",
                """{"crv":"P-256","kty":"EC","x":"mGriUG8f8QTQQjCGHY9LSY9LxMbQCbMPdUTcEpuC0o0","y":"ADzMwKZGDgrjKKTZfTx7YdhvxiicGJ8lJREMRBuwfpc"}""",
                "WZsjbh58q8kl1WsGShqtiycImZtCgGbukDn4RAacMig",
            ),
            Vector(
                "K-4",
                "005543894af3d00ed7d740abdbd75c96b06877b787db5f70eea78b90a8d7c00a",
                "bb4c85a3d8ea29efaafa24406912dd84d5b14dc32bf656ef6c6bd58a5d943f92",
                """{"crv":"P-256","kty":"EC","x":"AFVDiUrz0A7X10Cr29dclrBod7eH219w7qeLkKjXwAo","y":"u0yFo9jqKe-q-iRAaRLdhNWxTcMr9lbvbGvVil2UP5I"}""",
                "7Yxe6c_3bAa6kiaK1G-BZmi9EeNsUmlcbdnrtLeuK4E",
            ),
        )

    private fun pointOf(v: Vector) = hex("04" + v.x + v.y)

    private val signer = newP256KeyPair().private
    private val closeables = mutableListOf<AutoCloseable>()

    @AfterTest
    fun tearDown() {
        closeables.forEach { runCatching { it.close() } }
    }

    private fun certWith(spki: ByteArray, v1: Boolean = false, tail: ByteArray = ByteArray(0)) =
        certificateDer(spki, signer, v1 = v1, tail = tail)

    private val k1 = vectors[0]
    private val k1Spki = spkiOf(pointOf(k1))

    /** SPKI of ecPublicKey / prime256v1 around [bits] (a compressed or infinity point, say). */
    private fun p256SpkiAround(bits: ByteArray) =
        Der.seq(
            Der.seq(Der.oid("1.2.840.10045.2.1"), Der.oid("1.2.840.10045.3.1.7")),
            Der.bitString(bits),
        )

    @Test
    fun section121VectorsGiveTheExactThumbprintInputAndThumbprint() {
        for (v in vectors) {
            val input = jwkThumbprintInput(pointOf(v))
            assertEquals(v.jwk, input.decodeToString(), v.id)
            assertEquals(v.pin, base64Url(sha256(input)), v.id)
        }
    }

    @Test
    fun thumbprintInputRefusesAnythingButAnUncompressedPoint() {
        val point = pointOf(k1)
        assertFailsWith<IllegalArgumentException> { jwkThumbprintInput(point.copyOf(64)) }
        assertFailsWith<IllegalArgumentException> { jwkThumbprintInput(point + 0) }
        assertFailsWith<IllegalArgumentException> { jwkThumbprintInput(byteArrayOf(0)) }
        assertFailsWith<IllegalArgumentException> {
            jwkThumbprintInput(point.copyOf().also { it[0] = 3 })
        }
    }

    @Test
    fun walkerAcceptsTheSection121SpkiOfEveryVector() {
        for (v in vectors) {
            val point = pinnedSpkiPoint(certWith(spkiOf(pointOf(v))))
            assertContentEquals(pointOf(v), point, v.id)
        }
        val identity = TestIdentity()
        assertContentEquals(identity.point, pinnedSpkiPoint(identity.der))
    }

    @Test
    fun walkerRefusesKeysThatAreNotExactlyTheG2Shape() {
        val p384 =
            KeyPairGenerator.getInstance("EC")
                .apply { initialize(ECGenParameterSpec("secp384r1")) }
                .generateKeyPair()
                .public
                .encoded
        val rsa =
            KeyPairGenerator.getInstance("RSA")
                .apply { initialize(2048) }
                .generateKeyPair()
                .public
                .encoded
        val x = hex(k1.x)
        val wrongCurveHeader = k1Spki.copyOf().also { it[22] = 0x08 }
        val badPointTag = k1Spki.copyOf().also { it[26] = 0x05 }
        val cases =
            mapOf(
                "compressed" to p256SpkiAround(byteArrayOf(3) + x),
                "infinity" to p256SpkiAround(byteArrayOf(0)),
                "explicit parameters" to explicitParameterSpki(pointOf(k1)),
                "p384" to p384,
                "rsa" to rsa,
                "other curve oid, same size" to wrongCurveHeader,
                "point tag 05, same size" to badPointTag,
                "one byte short" to k1Spki.copyOf(90),
            )
        for ((name, spki) in cases) {
            assertNull(pinnedSpkiPoint(certWith(spki)), name)
        }
        assertNotNull(pinnedSpkiPoint(certWith(k1Spki)))
    }

    @Test
    fun walkerRefusesDamagedCertificateDer() {
        val der = certWith(k1Spki)
        assertEquals(0x82.toByte(), der[1])
        val spkiAt = indexOf(der, G2_HEADER)
        val tbsLength = ((der[6].toInt() and 0xFF) shl 8) or (der[7].toInt() and 0xFF)
        val cases =
            mapOf(
                "empty" to ByteArray(0),
                "one byte" to byteArrayOf(0x30),
                "truncated" to der.copyOf(der.size - 1),
                "trailing byte" to der + 0,
                "indefinite outer length" to
                    byteArrayOf(0x30, 0x80.toByte()) + der.copyOfRange(4, der.size),
                "three length bytes" to
                    byteArrayOf(0x30, 0x83.toByte(), 0, der[2], der[3]) +
                        der.copyOfRange(4, der.size),
                "outer is a set" to der.copyOf().also { it[0] = 0x31 },
                "tbs is a set" to der.copyOf().also { it[4] = 0x31 },
                "spki is a set" to der.copyOf().also { it[spkiAt] = 0x31 },
                "tbs claims more than the certificate holds" to
                    der.copyOf().also { it[7] = (it[7] + 1).toByte() },
                "spki claims more than the tbs holds" to
                    der.copyOf().also { it[spkiAt + 1] = 0x60 },
                "tbs ends inside the key" to
                    der.copyOf().also {
                        val shorter = tbsLength - 10
                        it[6] = (shorter shr 8).toByte()
                        it[7] = shorter.toByte()
                    },
                "tbs holds only a version" to
                    Der.seq(Der.seq(Der.explicit(0, Der.integer(BigInteger.TWO)))),
            )
        for ((name, bad) in cases) {
            assertNull(pinnedSpkiPoint(bad), name)
        }
    }

    @Test
    fun walkerReadsOtherValidLayoutsOrRefusesButNeverReturnsAWrongKey() {
        val expected = pointOf(k1)
        val longSerial = BigInteger.ONE.shiftLeft(8 * 150)
        val longName = "n".repeat(300)
        val layouts =
            mapOf(
                "v1 without a version field" to certWith(k1Spki, v1 = true),
                "extensions after the key" to
                    certWith(
                        k1Spki,
                        tail =
                            Der.explicit(
                                3,
                                Der.seq(Der.seq(Der.oid("2.5.29.19"), Der.tlv(4, Der.seq()))),
                            ),
                    ),
                "unique id after the key" to
                    certWith(k1Spki, tail = Der.tlv(0x81, byteArrayOf(0, 1))),
                "serial of 150 bytes" to certificateDer(k1Spki, signer, serial = longSerial),
                "name of 300 bytes" to certificateDer(k1Spki, signer, subjectCn = longName),
            )
        for ((name, der) in layouts) {
            assertContentEquals(expected, pinnedSpkiPoint(der), name)
            parseCertificate(der)
        }
    }

    @Test
    fun walkerOnACertificateMissingItsSubjectNeverMatchesThePlatformKey() {
        val real = TestIdentity()
        val decoy = TestIdentity()
        val signatureAlgorithm = Der.seq(Der.oid("1.2.840.10045.4.3.2"))
        val name = Der.seq(Der.set(Der.seq(Der.oid("2.5.4.3"), Der.utf8("x"))))
        val noSubject =
            Der.seq(
                Der.seq(
                    Der.explicit(0, Der.integer(BigInteger.TWO)),
                    Der.integer(BigInteger.ONE),
                    signatureAlgorithm,
                    name,
                    Der.seq(Der.utcTime("200101000000Z"), Der.utcTime("210101000000Z")),
                    real.keys.public.encoded,
                    decoy.keys.public.encoded,
                ),
                signatureAlgorithm,
                Der.bitString(ByteArray(8)),
            )
        // The walker reads the real key as the subject and answers with the decoy's.
        assertContentEquals(decoy.point, pinnedSpkiPoint(noSubject))
        assertFalse(
            leafKeyMatchesPin(
                noSubject,
                real.keys.public.encoded,
                sha256(jwkThumbprintInput(decoy.point)),
                ::sha256,
            )
        )
    }

    @Test
    fun leafKeyMatchesPinNeedsTheSameSpkiAndTheThumbprint() {
        val pinned = TestIdentity()
        val other = TestIdentity()
        val pin = sha256(jwkThumbprintInput(pinned.point))
        val der = pinned.der
        val spki = pinned.keys.public.encoded
        assertTrue(leafKeyMatchesPin(der, spki, pin, ::sha256))
        assertFalse(leafKeyMatchesPin(der, other.keys.public.encoded, pin, ::sha256), "tie")
        assertFalse(leafKeyMatchesPin(der, spki.copyOf(90), pin, ::sha256), "short platform key")
        assertFalse(leafKeyMatchesPin(der, spki, sha256(jwkThumbprintInput(other.point)), ::sha256))
        assertFalse(
            leafKeyMatchesPin(
                der,
                spki,
                pin.copyOf().also { it[31] = (it[31] + 1).toByte() },
                ::sha256,
            )
        )
        assertFalse(leafKeyMatchesPin(der, spki, pin.copyOf(31), ::sha256))
        assertFalse(leafKeyMatchesPin(der.copyOf(10), spki, pin, ::sha256))
        assertFalse(leafKeyMatchesPin(der, spki, pin) { error("digest failed") })
    }

    @Test
    fun pinParsingAcceptsTheFourThumbprints() {
        for (v in vectors) {
            val bytes = parsePin(v.pin)
            assertContentEquals(java.util.Base64.getUrlDecoder().decode(v.pin), bytes, v.id)
            assertEquals(32, bytes.size)
        }
    }

    @Test
    fun pinParsingRefusesAnythingButCanonicalBase64Url() {
        val good = vectors[0].pin
        val bad =
            mapOf(
                "empty" to "",
                "42 characters" to good.dropLast(1),
                "44 characters" to good + "A",
                "padded to 44" to good.dropLast(1) + "A=",
                "= in the last place" to good.dropLast(1) + "=",
                "plus" to "+" + good.drop(1),
                "slash" to good.dropLast(2) + "/" + good.last(),
                "space" to good.dropLast(2) + " " + good.last(),
                "newline at the end" to good.dropLast(1) + "\n",
                "tab inside" to "\t" + good.drop(1),
                "non-ascii letter" to "\u00e9" + good.drop(1),
                "full-width digit" to "\uff11" + good.drop(1),
                "non-zero spare bits" to good.dropLast(1) + "N",
            )
        for ((name, pin) in bad) {
            // The message says which of our own checks refused it, not the Base64 decoder's.
            val expected =
                if (name == "non-zero spare bits") "pin must be canonical base64url"
                else "pin must be 43 base64url characters"
            val failure = assertFailsWith<IllegalArgumentException>(name) { parsePin(pin) }
            assertEquals(expected, failure.message, name)
        }
    }

    @Test
    fun pinParsingChecksTheSpareBitsOfEveryAlphabetCharacter() {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        for (last in alphabet) {
            val pin = "A".repeat(42) + last
            if (alphabet.indexOf(last) and 3 == 0) {
                assertEquals(32, parsePin(pin).size, "$last")
            } else {
                val failure = assertFailsWith<IllegalArgumentException>("$last") { parsePin(pin) }
                assertEquals("pin must be canonical base64url", failure.message, "$last")
            }
        }
    }

    @Test
    fun aBadPinThrowsBeforeAnyConnectionIsMade() {
        val backend = TestBackend().also { closeables += it }
        val identity = TestIdentity()
        val server =
            PinnedTlsServer(listOf(identity.certificate), identity.keys.private, backend.port)
                .also { closeables += it }
        for (bad in
            listOf(
                "",
                identity.pin.dropLast(1),
                identity.pin + "A",
                identity.pin.dropLast(1) + "N",
            )) {
            assertFailsWith<IllegalArgumentException> { pinnedHttpEngine(bad) }
            assertFailsWith<IllegalArgumentException> {
                WebSocketTransport.pinned(
                    host = "127.0.0.1",
                    port = server.port,
                    supportedCatalogIds = emptyList(),
                    pin = bad,
                )
            }
        }
        assertEquals(0, server.accepted.get())
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        for (i in 0..haystack.size - needle.size) {
            if (needle.indices.all { haystack[i + it] == needle[it] }) return i
        }
        error("needle not found")
    }
}
