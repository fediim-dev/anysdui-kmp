package dev.fediim.anysdui.transport.ktor

import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.Socket
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import kotlin.concurrent.thread
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The fixed 26-byte P-256 SPKI header of RFC-0015 G2, written out again so tests are independent.
 */
internal val G2_HEADER: ByteArray = hex("3059301306072a8648ce3d020106082a8648ce3d030107034200")

internal fun hex(text: String): ByteArray =
    ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

internal fun sha256(input: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(input)

internal fun base64Url(bytes: ByteArray): String =
    java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

internal fun newP256KeyPair(): KeyPair =
    KeyPairGenerator.getInstance("EC")
        .apply { initialize(ECGenParameterSpec("secp256r1")) }
        .generateKeyPair()

/** 04 || x || y of a JDK P-256 public key, coordinates left-padded to 32 bytes. */
internal fun pointOf(key: PublicKey): ByteArray {
    val w = (key as java.security.interfaces.ECPublicKey).w
    return byteArrayOf(4) + unsigned32(w.affineX) + unsigned32(w.affineY)
}

internal fun unsigned32(value: BigInteger): ByteArray {
    val raw = value.toByteArray().dropWhile { it.toInt() == 0 }.toByteArray()
    return ByteArray(32 - raw.size) + raw
}

/** The RFC 7638 thumbprint, as a pin string, of a 65-byte uncompressed point. */
internal fun pinOfPoint(point: ByteArray): String = base64Url(sha256(jwkThumbprintInput(point)))

internal fun spkiOf(point: ByteArray): ByteArray = G2_HEADER + point

/** A DER SPKI that spells the P-256 curve out as explicit parameters, around [point]. */
internal fun explicitParameterSpki(point: ByteArray): ByteArray {
    val p = BigInteger("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16)
    val b = BigInteger("5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16)
    val n = BigInteger("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551", 16)
    val generator =
        hex(
            "04" +
                "6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296" +
                "4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5"
        )
    val parameters =
        Der.seq(
            Der.integer(BigInteger.ONE),
            Der.seq(Der.oid("1.2.840.10045.1.1"), Der.integer(p)),
            Der.seq(Der.tlv(4, unsigned32(p - BigInteger.valueOf(3))), Der.tlv(4, unsigned32(b))),
            Der.tlv(4, generator),
            Der.integer(n),
            Der.integer(BigInteger.ONE),
        )
    return Der.seq(Der.seq(Der.oid("1.2.840.10045.2.1"), parameters), Der.bitString(point))
}

/** Just enough DER to assemble a certificate by hand. */
internal object Der {
    fun length(n: Int): ByteArray =
        when {
            n < 0x80 -> byteArrayOf(n.toByte())
            n < 0x100 -> byteArrayOf(0x81.toByte(), n.toByte())
            else -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
        }

    fun tlv(tag: Int, content: ByteArray): ByteArray =
        byteArrayOf(tag.toByte()) + length(content.size) + content

    fun seq(vararg parts: ByteArray): ByteArray =
        tlv(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })

    fun set(vararg parts: ByteArray): ByteArray =
        tlv(0x31, parts.fold(ByteArray(0)) { a, b -> a + b })

    fun integer(value: BigInteger): ByteArray = tlv(2, value.toByteArray())

    fun utf8(text: String): ByteArray = tlv(0x0c, text.encodeToByteArray())

    fun utcTime(text: String): ByteArray = tlv(0x17, text.encodeToByteArray())

    fun bitString(bytes: ByteArray): ByteArray = tlv(3, byteArrayOf(0) + bytes)

    fun explicit(number: Int, content: ByteArray): ByteArray = tlv(0xA0 + number, content)

    fun oid(dotted: String): ByteArray {
        val parts = dotted.split('.').map { it.toLong() }
        val out = java.io.ByteArrayOutputStream()
        out.write((parts[0] * 40 + parts[1]).toInt())
        for (part in parts.drop(2)) {
            val groups = mutableListOf<Int>()
            var rest = part
            do {
                groups.add(0, (rest and 0x7f).toInt())
                rest = rest shr 7
            } while (rest > 0)
            groups.forEachIndexed { i, g -> out.write(if (i < groups.size - 1) g or 0x80 else g) }
        }
        return tlv(6, out.toByteArray())
    }
}

/**
 * The DER of a certificate whose key is spelled by [spki], signed by [signer] with SHA256withECDSA.
 * [v1] leaves out the version field; [tail] goes after the key inside the to-be-signed part;
 * [serial] and [subjectCn] let a test stretch the layout. The validity ended in 2001.
 */
internal fun certificateDer(
    spki: ByteArray,
    signer: PrivateKey,
    subjectCn: String = "pinned-test",
    v1: Boolean = false,
    tail: ByteArray = ByteArray(0),
    serial: BigInteger = BigInteger.valueOf(7),
): ByteArray {
    val signatureAlgorithm = Der.seq(Der.oid("1.2.840.10045.4.3.2"))
    val name = Der.seq(Der.set(Der.seq(Der.oid("2.5.4.3"), Der.utf8(subjectCn))))
    val body =
        (if (v1) ByteArray(0) else Der.explicit(0, Der.integer(BigInteger.TWO))) +
            Der.integer(serial) +
            signatureAlgorithm +
            name +
            Der.seq(Der.utcTime("200101000000Z"), Der.utcTime("010101000000Z")) +
            name +
            spki +
            tail
    val tbs = Der.tlv(0x30, body)
    val signature =
        Signature.getInstance("SHA256withECDSA").run {
            initSign(signer)
            update(tbs)
            sign()
        }
    return Der.seq(tbs, signatureAlgorithm, Der.bitString(signature))
}

internal fun parseCertificate(der: ByteArray): X509Certificate =
    CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream())
        as X509Certificate

/** A P-256 key with its self-signed, expired certificate and the pin that trusts it. */
internal class TestIdentity(subjectCn: String = "pinned-test") {
    val keys: KeyPair = newP256KeyPair()
    val point: ByteArray = pointOf(keys.public)
    val pin: String = pinOfPoint(point)
    val der: ByteArray = certificateDer(keys.public.encoded, keys.private, subjectCn)
    val certificate: X509Certificate = parseCertificate(der)
}

/**
 * A certificate that answers [getEncoded] with [encoded] and everything else (key included) as
 * [real] does.
 */
@Suppress("DEPRECATION")
internal class DelegatingCertificate(
    private val real: X509Certificate,
    private val encoded: ByteArray,
) : X509Certificate() {
    override fun getEncoded(): ByteArray = encoded.copyOf()

    override fun verify(key: PublicKey) = real.verify(key)

    override fun verify(key: PublicKey, sigProvider: String) = real.verify(key, sigProvider)

    override fun toString(): String = "delegating " + real.toString()

    override fun getPublicKey(): PublicKey = real.publicKey

    override fun checkValidity() = real.checkValidity()

    override fun checkValidity(date: Date) = real.checkValidity(date)

    override fun getVersion(): Int = real.version

    override fun getSerialNumber(): BigInteger = real.serialNumber

    override fun getIssuerDN(): Principal = real.issuerDN

    override fun getSubjectDN(): Principal = real.subjectDN

    override fun getNotBefore(): Date = real.notBefore

    override fun getNotAfter(): Date = real.notAfter

    override fun getTBSCertificate(): ByteArray = real.tbsCertificate

    override fun getSignature(): ByteArray = real.signature

    override fun getSigAlgName(): String = real.sigAlgName

    override fun getSigAlgOID(): String = real.sigAlgOID

    override fun getSigAlgParams(): ByteArray? = real.sigAlgParams

    override fun getIssuerUniqueID(): BooleanArray? = real.issuerUniqueID

    override fun getSubjectUniqueID(): BooleanArray? = real.subjectUniqueID

    override fun getKeyUsage(): BooleanArray? = real.keyUsage

    override fun getBasicConstraints(): Int = real.basicConstraints

    override fun hasUnsupportedCriticalExtension(): Boolean = real.hasUnsupportedCriticalExtension()

    override fun getCriticalExtensionOIDs(): MutableSet<String>? = real.criticalExtensionOIDs

    override fun getNonCriticalExtensionOIDs(): MutableSet<String>? = real.nonCriticalExtensionOIDs

    override fun getExtensionValue(oid: String): ByteArray? = real.getExtensionValue(oid)
}

/** The plain backend behind the TLS server: counts its requests per path. */
internal class TestBackend : AutoCloseable {
    private val perPath = ConcurrentHashMap<String, AtomicInteger>()
    val total = AtomicInteger()

    private fun count(path: String) {
        total.incrementAndGet()
        perPath.getOrPut(path) { AtomicInteger() }.incrementAndGet()
    }

    fun hits(path: String): Int = perPath[path]?.get() ?: 0

    private val started = startTestWebSocketServer {
        get("/hello") {
            count("/hello")
            call.respondText("hello")
        }
        get("/redirect") {
            count("/redirect")
            call.respondRedirect("/target")
        }
        get("/target") {
            count("/target")
            call.respondText("target")
        }
        webSocket("/a2ui") {
            count("/a2ui")
            val frame = incoming.receive()
            if (
                frame is Frame.Text &&
                    Json.parseToJsonElement(frame.readText())
                        .jsonObject["type"]
                        ?.jsonPrimitive
                        ?.content == "hello"
            ) {
                send(Frame.Text(buildJsonObject { put("type", "helloAck") }.toString()))
            }
            for (ignored in incoming) {}
        }
    }

    val port: Int = started.port

    override fun close() = started.close()
}

private class FixedKeyManager(
    private val chain: Array<X509Certificate>,
    private val key: PrivateKey,
) : X509ExtendedKeyManager() {
    private fun alias(keyType: String?): String? =
        if (keyType?.startsWith("EC") == true) "k" else null

    override fun chooseServerAlias(
        keyType: String?,
        issuers: Array<out Principal>?,
        socket: Socket?,
    ) = alias(keyType)

    override fun chooseEngineServerAlias(
        keyType: String?,
        issuers: Array<out Principal>?,
        engine: SSLEngine?,
    ) = alias(keyType)

    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) =
        alias(keyType)?.let { arrayOf(it) }

    override fun getCertificateChain(alias: String?): Array<X509Certificate> = chain

    override fun getPrivateKey(alias: String?): PrivateKey = key

    override fun getClientAliases(
        keyType: String?,
        issuers: Array<out Principal>?,
    ): Array<String>? = null

    override fun chooseClientAlias(
        keyType: Array<out String>?,
        issuers: Array<out Principal>?,
        socket: Socket?,
    ): String? = null
}

/**
 * A TLS server on 127.0.0.1 that presents [chain] and signs with [key] (the two may disagree on
 * purpose), counts accepted TCP connections and decrypted application bytes, and relays those bytes
 * to the plain backend on [backendPort]. [closeAfterHandshake] makes it drop each connection right
 * after the handshake.
 */
internal class PinnedTlsServer(
    chain: List<X509Certificate>,
    key: PrivateKey,
    private val backendPort: Int,
    private val closeAfterHandshake: Boolean = false,
) : AutoCloseable {
    val accepted = AtomicInteger()
    val applicationBytes = AtomicLong()
    private val open = java.util.Collections.newSetFromMap(ConcurrentHashMap<SSLSocket, Boolean>())

    private val serverSocket: SSLServerSocket =
        SSLContext.getInstance("TLS")
            .apply {
                init(
                    arrayOf<KeyManager>(FixedKeyManager(chain.toTypedArray(), key)),
                    null,
                    null,
                )
            }
            .serverSocketFactory
            .createServerSocket(0, 50, InetAddress.getByName("127.0.0.1")) as SSLServerSocket

    val port: Int = serverSocket.localPort

    init {
        thread(isDaemon = true, name = "pinned-tls-accept") {
            while (true) {
                val socket =
                    try {
                        serverSocket.accept() as SSLSocket
                    } catch (e: IOException) {
                        break
                    }
                accepted.incrementAndGet()
                thread(isDaemon = true, name = "pinned-tls-conn") { serve(socket) }
            }
        }
    }

    private fun serve(socket: SSLSocket) {
        var backend: Socket? = null
        open += socket
        try {
            socket.startHandshake()
            if (closeAfterHandshake) return
            val buffer = ByteArray(8192)
            val input = socket.inputStream
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                applicationBytes.addAndGet(n.toLong())
                val upstream =
                    backend
                        ?: Socket("127.0.0.1", backendPort).also {
                            backend = it
                            thread(isDaemon = true, name = "pinned-tls-back") { pump(it, socket) }
                        }
                upstream.getOutputStream().apply {
                    write(buffer, 0, n)
                    flush()
                }
            }
        } catch (e: IOException) {
            // a refused or dropped connection is the point of most tests
        } finally {
            runCatching { backend?.close() }
            runCatching { socket.close() }
            open -= socket
        }
    }

    /** Closes every live connection, as a server that timed out its idle connections would. */
    fun dropConnections() {
        open.toList().forEach { runCatching { it.close() } }
    }

    private fun pump(from: Socket, to: SSLSocket) {
        try {
            val buffer = ByteArray(8192)
            val input = from.getInputStream()
            val output = to.outputStream
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                output.write(buffer, 0, n)
                output.flush()
            }
        } catch (e: IOException) {
            // closed by the other side
        }
    }

    override fun close() {
        runCatching { serverSocket.close() }
    }
}
