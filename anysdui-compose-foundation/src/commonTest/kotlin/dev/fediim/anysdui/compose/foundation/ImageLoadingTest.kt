package dev.fediim.anysdui.compose.foundation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/**
 * The pure parts of `Image.url` loading (RFC-0004 A.7.4): the address ranges, the URL check, the
 * header parser and the cache.
 */
class ImageLoadingTest {

    private fun v4(text: String) = text.split('.').map { it.toInt().toByte() }.toByteArray()

    /** Sixteen bytes of an IPv6 address written in hex groups, with at most one `::`. */
    private fun v6(text: String): ByteArray {
        fun groups(part: String) =
            if (part.isEmpty()) emptyList() else part.split(':').map { it.toInt(16) }
        val head = groups(text.substringBefore("::"))
        val tail = if ("::" in text) groups(text.substringAfter("::")) else emptyList()
        val all = head + List(8 - head.size - tail.size) { 0 } + tail
        return all.flatMap { listOf((it shr 8).toByte(), it.toByte()) }.toByteArray()
    }

    @Test
    fun blockedIpv4RangesAndTheirNeighbours() {
        val blocked =
            listOf(
                "0.1.2.3",
                "10.255.0.1",
                "100.64.0.1",
                "100.127.255.255",
                "127.0.0.1",
                "169.254.169.254",
                "172.16.0.1",
                "172.31.255.255",
                "192.168.1.1",
                "192.0.0.5",
                "198.18.0.1",
                "198.19.255.255",
                "224.0.0.1",
                "239.1.1.1",
                "240.0.0.1",
                "255.255.255.255",
            )
        val allowed =
            listOf(
                "1.1.1.1",
                "8.8.8.8",
                "11.0.0.1",
                "100.63.255.255",
                "100.128.0.1",
                "128.0.0.1",
                "169.253.0.1",
                "169.255.0.1",
                "172.15.0.1",
                "172.32.0.1",
                "192.167.0.1",
                "192.169.0.1",
                "192.0.1.5",
                "198.17.0.1",
                "198.20.0.1",
                "223.255.255.255",
            )
        for (address in blocked) assertTrue(isBlockedAddress(v4(address)), address)
        for (address in allowed) assertFalse(isBlockedAddress(v4(address)), address)
    }

    @Test
    fun blockedIpv6RangesAndEmbeddedIpv4() {
        val blocked =
            listOf(
                "::",
                "::1",
                "fc00::1",
                "fd00:ec2::254",
                "fe80::1",
                "febf::1",
                "ff02::1",
                "::ffff:a00:1", // ::ffff:10.0.0.1
                "64:ff9b::a00:1",
                "64:ff9b:1::a00:1",
                "64:ff9b:1::808:808",
                "2002:a00:1::",
                "::a00:1", // the deprecated IPv4-compatible form of 10.0.0.1
                "fec0::1", // deprecated site-local fec0::/10
                "feff::1",
                "::ffff:0:a00:1", // IPv4-translated 10.0.0.1
                "::ffff:0:7f00:1", // IPv4-translated 127.0.0.1
                "::ffff:0:a9fe:a9fe", // IPv4-translated 169.254.169.254
            )
        val allowed =
            listOf(
                "2001:4860:4860::8888",
                "fbff::1",
                "fe00::1",
                "::ffff:0:808:808", // IPv4-translated 8.8.8.8
                "::ffff:808:808",
                "64:ff9b::808:808",
                "2002:808:808::",
            )
        for (address in blocked) assertTrue(isBlockedAddress(v6(address)), address)
        for (address in allowed) assertFalse(isBlockedAddress(v6(address)), address)
    }

    @Test
    fun anAddressOfAnyOtherLengthIsBlocked() {
        assertTrue(isBlockedAddress(ByteArray(5) { 8 }))
        assertTrue(isBlockedAddress(ByteArray(0)))
    }

    private fun policy(vararg origins: String, loopback: Boolean = false) =
        ImageSourcePolicy(origins.toSet(), loopback)

    @Test
    fun anAllowedHttpsOriginPassesAndOriginsAreNormalised() {
        assertNotNull(
            checkImageUrl("https://img.example.com/a.png", policy("https://img.example.com"))
        )
        assertNotNull(checkImageUrl("https://a.com/x", policy("https://a.com:443")))
        assertNotNull(checkImageUrl("https://a.com:443/x", policy("https://a.com")))
        assertNotNull(checkImageUrl("https://A.COM/x", policy("https://a.com")))
        assertNotNull(checkImageUrl("https://a.com/x", policy("HTTPS://A.com")))
        assertNotNull(checkImageUrl("https://8.8.8.8/x", policy("https://8.8.8.8")))
    }

    @Test
    fun urlsOutsideThePolicyAreRefused() {
        val listed =
            arrayOf(
                "https://a.com",
                "http://a.com",
                "https://2130706433",
                "https://0x7f.1",
                "https://10.0.0.1",
                "https://169.254.169.254",
                "https://[fd00::1]",
                "https://[2001:4860:4860::8888]",
                "https://a.com.",
                "https://b.com",
            )
        assertNull(checkImageUrl("https://a.com/x", policy()), "empty allowlist")
        val refused =
            listOf(
                "https://other.com/x",
                "https://a.com:8443/x",
                "http://a.com/x",
                "ftp://a.com/x",
                "https://u@a.com/x",
                "https://u:p@a.com/x",
                "https://a.com./x",
                "https://a%2ecom/x",
                "https://2130706433/x",
                "https://0x7f.1/x",
                "https://10.0.0.1/x",
                "https://169.254.169.254/x",
                "https://[fd00::1]/x",
                "https://[2001:4860:4860::8888]/x",
                "https://a.com\\@b.com/x",
                "https://a.com/ x",
                " https://a.com/x",
                "https://a.com/x\n",
                "a.com/x",
                "/x",
                "",
            )
        for (url in refused) {
            assertNull(checkImageUrl(url, policy(*listed)), url)
            assertNull(
                checkImageUrl(url, policy(*listed, loopback = true)),
                "$url with the loopback flag",
            )
        }
    }

    @Test
    fun loopbackNeedsTheDevelopmentFlagAndHttpNeedsLoopback() {
        val origins =
            arrayOf(
                "http://localhost:8080",
                "https://localhost",
                "http://127.0.0.1:8080",
                "http://[::1]:8080",
            )
        for (url in
            listOf(
                "http://localhost:8080/x",
                "https://localhost/x",
                "http://127.0.0.1:8080/x",
                "http://[::1]:8080/x",
            )) {
            assertNull(checkImageUrl(url, policy(*origins)), "$url with the flag off")
            assertNotNull(
                checkImageUrl(url, policy(*origins, loopback = true)),
                "$url with the flag on",
            )
        }
        assertNull(
            checkImageUrl(
                "http://localhost:8080/x",
                policy("http://localhost:9090", loopback = true),
            ),
            "unlisted port",
        )
    }

    @Test
    fun anAllowlistEntryThatIsNotExactlyAnOriginMatchesNothing() {
        for (entry in
            listOf(
                "https://a.com/",
                "https://a.com/img",
                "https://*.a.com",
                "a.com",
                "https://a.com?x",
                "https://u@a.com",
                "*",
            )) {
            assertNull(checkImageUrl("https://a.com/x", policy(entry)), entry)
            assertNull(checkImageUrl("https://img.a.com/x", policy(entry)), entry)
        }
    }

    private fun based(
        base: String?,
        listed: String = "https://srv.example.com",
        loopback: Boolean = false,
    ) = ImageSourcePolicy(setOf(listed), loopback, base)

    @Test
    fun aRootRelativeUrlResolvesAgainstTheBaseOrigin() {
        val policy = based("https://srv.example.com")
        for (path in
            listOf(
                "/playground/images/abcdefghijklmnopqrstuv/0123abcd",
                "/view/abcdefghijklmnopqrstuv/images/0123abcd?exp=1&sig=ab-_",
            )) {
            assertEquals("https://srv.example.com$path", checkImageUrl(path, policy)?.toString())
        }
    }

    @Test
    fun aRootRelativeUrlIsRefusedWithoutAUsableBaseOrigin() {
        val path = "/playground/images/abcdefghijklmnopqrstuv/0123abcd"
        assertNull(checkImageUrl(path, based(null)), "null")
        assertNull(checkImageUrl(path, based("https://other.example.com")), "unlisted")
        for (bad in
            listOf(
                "https://srv.example.com/",
                "https://srv.example.com/p",
                "https://srv.example.com?q",
                "https://srv.example.com#f",
                "https://u@srv.example.com",
                "srv.example.com",
                "",
            )) {
            assertNull(checkImageUrl(path, based(bad, listed = bad)), bad)
        }
    }

    @Test
    fun aRootRelativeUrlCannotLeaveTheBaseOrigin() {
        val policy = based("https://srv.example.com")
        for (path in listOf("//evil.com/x", "/\\x", "/\\evil.com/x", "//srv.example.com/x")) {
            assertNull(checkImageUrl(path, policy), path)
        }
        for (path in listOf("/@evil.com/x", "/x://evil.com/")) {
            assertEquals("srv.example.com", checkImageUrl(path, policy)?.host, path)
        }
    }

    @Test
    fun anAbsoluteUrlIgnoresTheBaseOrigin() {
        val policy =
            ImageSourcePolicy(setOf("https://img.example.com"), false, "https://srv.example.com")
        assertNotNull(checkImageUrl("https://img.example.com/a.png", policy))
        assertNull(checkImageUrl("https://srv.example.com/a.png", policy))
    }

    @Test
    fun theAddressGuardStillAppliesToTheBaseOrigin() {
        val path = "/playground/images/abcdefghijklmnopqrstuv/0123abcd"
        assertNull(checkImageUrl(path, based("http://10.0.2.2:8081", "http://10.0.2.2:8081")))
        val loopback = "http://127.0.0.1:8081"
        assertNull(checkImageUrl(path, based(loopback, loopback)), "flag off")
        assertNotNull(checkImageUrl(path, based(loopback, loopback, loopback = true)))
        assertNull(
            checkImageUrl(path, based("http://srv.example.com", "http://srv.example.com", true))
        )
    }

    private fun be32(value: Int) =
        byteArrayOf(
            (value ushr 24).toByte(),
            (value ushr 16).toByte(),
            (value ushr 8).toByte(),
            value.toByte(),
        )

    private fun le32(value: Int) = be32(value).reversedArray()

    private fun le16(value: Int) = byteArrayOf(value.toByte(), (value ushr 8).toByte())

    private fun le24(value: Int) =
        byteArrayOf(value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte())

    private fun be16(value: Int) = le16(value).reversedArray()

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun text(value: String) = value.encodeToByteArray()

    private fun png(width: Int, height: Int) =
        bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) +
            be32(13) +
            text("IHDR") +
            be32(width) +
            be32(height) +
            bytes(8, 2, 0, 0, 0)

    private fun jpeg(width: Int, height: Int) =
        bytes(0xFF, 0xD8, 0xFF, 0xE0) +
            be16(4) +
            bytes(0, 0) +
            bytes(0xFF, 0xFF, 0xC2) +
            be16(17) +
            bytes(8) +
            be16(height) +
            be16(width) +
            ByteArray(10)

    private fun gif(width: Int, height: Int, vararg frames: ByteArray) =
        text("GIF89a") +
            le16(width) +
            le16(height) +
            bytes(0, 0, 0) +
            frames.fold(ByteArray(0)) { all, frame -> all + frame } +
            bytes(0x3B)

    private fun gifFrame(left: Int, top: Int, width: Int, height: Int) =
        bytes(0x21, 0xF9, 4, 0, 0, 0, 0, 0) +
            bytes(0x2C) +
            le16(left) +
            le16(top) +
            le16(width) +
            le16(height) +
            bytes(0, 2, 2, 0x4C, 0x01, 0)

    private fun riff(body: ByteArray) = text("RIFF") + le32(body.size + 4) + text("WEBP") + body

    private fun webpLossy(width: Int, height: Int) =
        riff(
            text("VP8 ") + le32(10) + bytes(0, 0, 0, 0x9D, 0x01, 0x2A) + le16(width) + le16(height)
        )

    private fun webpLossless(width: Int, height: Int) =
        riff(
            text("VP8L") +
                le32(5) +
                bytes(0x2F) +
                le32((width - 1) or ((height - 1) shl 14)) +
                bytes(0)
        )

    private fun webpExtended(width: Int, height: Int, vararg chunks: ByteArray) =
        riff(
            text("VP8X") +
                le32(10) +
                bytes(0, 0, 0, 0) +
                le24(width - 1) +
                le24(height - 1) +
                chunks.fold(ByteArray(0)) { all, chunk -> all + chunk }
        )

    private fun webpFrame(x: Int, y: Int, width: Int, height: Int) =
        text("ANMF") +
            le32(16) +
            le24(x / 2) +
            le24(y / 2) +
            le24(width - 1) +
            le24(height - 1) +
            bytes(0, 0, 0, 0)

    private fun bmp(width: Int, height: Int) =
        text("BM") + ByteArray(12) + le32(40) + le32(width) + le32(height) + ByteArray(28)

    @Test
    fun theHeaderOfEachSupportedFormatGivesItsSize() {
        assertEquals(640 to 480, imageDimensions(png(640, 480)), "png")
        assertEquals(640 to 480, imageDimensions(jpeg(640, 480)), "jpeg")
        assertEquals(640 to 480, imageDimensions(gif(640, 480)), "gif")
        assertEquals(640 to 480, imageDimensions(webpLossy(640, 480)), "webp vp8")
        assertEquals(640 to 480, imageDimensions(webpLossless(640, 480)), "webp vp8l")
        assertEquals(640 to 480, imageDimensions(webpExtended(640, 480)), "webp vp8x")
        assertEquals(640 to 480, imageDimensions(bmp(640, 480)), "bmp")
        assertEquals(640 to 480, imageDimensions(bmp(640, -480)), "top-down bmp")
    }

    @Test
    fun anAnimationIsBoundedByItsCanvasAndItsLargestFrame() {
        assertEquals(
            10 to 10,
            imageDimensions(gif(10, 10, gifFrame(0, 0, 10, 10), gifFrame(2, 2, 4, 4))),
        )
        assertEquals(
            5000 to 20,
            imageDimensions(gif(10, 10, gifFrame(0, 0, 10, 10), gifFrame(0, 0, 5000, 20))),
        )
        assertEquals(10 to 5003, imageDimensions(gif(10, 10, gifFrame(0, 3, 10, 5000))))
        assertEquals(10 to 10, imageDimensions(webpExtended(10, 10, webpFrame(0, 0, 10, 10))))
        assertEquals(
            5000 to 10,
            imageDimensions(
                webpExtended(10, 10, webpFrame(0, 0, 10, 10), webpFrame(0, 0, 5000, 10))
            ),
        )
    }

    @Test
    fun thePixelBoundsAreFourThousandAndNinetySixOnASide() {
        assertTrue(fitsImageBounds(4096, 4096))
        val (wideWidth, wideHeight) = assertNotNull(imageDimensions(png(4097, 1)))
        assertFalse(fitsImageBounds(wideWidth, wideHeight))
        val (tallWidth, tallHeight) = assertNotNull(imageDimensions(png(4096, 4097)))
        assertFalse(fitsImageBounds(tallWidth, tallHeight))
        assertFalse(fitsImageBounds(0, 10))
    }

    @Test
    fun otherFormatsAndBrokenHeadersGiveNoSize() {
        assertNull(imageDimensions(bytes(0x49, 0x49, 0x2A, 0x00) + ByteArray(64)), "tiff")
        assertNull(imageDimensions(bytes(0, 0, 0, 0x18) + text("ftypheic") + ByteArray(64)), "heif")
        assertNull(imageDimensions(png(640, 480).copyOf(20)), "truncated IHDR")
        assertNull(
            imageDimensions(
                bytes(0xFF, 0xD8, 0xFF, 0xE0) +
                    be16(4) +
                    bytes(0, 0) +
                    bytes(0xFF, 0xDA) +
                    ByteArray(32)
            ),
            "jpeg with no frame header",
        )
        assertNull(imageDimensions(jpeg(640, 480).copyOf(16)), "jpeg cut inside its frame header")
        assertNull(imageDimensions(png(0, 480)), "zero width")
        assertNull(imageDimensions(png(-1, 480)), "width above 2^31")
        assertNull(imageDimensions(bmp(640, Int.MIN_VALUE)), "bmp height with no absolute value")
        assertNull(imageDimensions(webpLossy(640, 480).copyOf(24)), "truncated webp")
        assertNull(imageDimensions(ByteArray(0)), "empty")
        for (cut in 0 until 40) {
            imageDimensions(gif(10, 10, gifFrame(0, 0, 10, 10)).copyOf(cut))
            imageDimensions(webpExtended(10, 10, webpFrame(0, 0, 10, 10)).copyOf(cut))
            imageDimensions(jpeg(10, 10).copyOf(cut))
        }
    }

    /**
     * A file must not show this parser one frame header and libjpeg another (PR #554 security
     * review).
     */
    @Test
    fun aJpegMarkerLibjpegReadsDifferentlyGivesNoSize() {
        val fakeFrame =
            bytes(0xFF, 0xC0) + be16(11) + bytes(8) + be16(1) + be16(1) + bytes(1, 1, 0x11, 0)
        val realFrame = jpeg(12000, 12000).copyOfRange(2, jpeg(1, 1).size)
        // libjpeg discards `FF 00` and reads an APP5 that swallows the 1x1 frame header; skipping
        // `FF 00` by its
        // "length" instead lands on that header.
        val smuggled =
            bytes(0xFF, 0xD8, 0xFF, 0x00, 0x00, 0x06, 0xFF, 0xE5) + be16(15) + fakeFrame + realFrame
        assertNull(imageDimensions(smuggled))
        for (marker in listOf(0x00, 0x02, 0x4F, 0xBF, 0xC8, 0xD8, 0xDE, 0xDF, 0xF0, 0xFD)) {
            val reserved = bytes(0xFF, 0xD8, 0xFF, marker) + be16(4) + bytes(0, 0) + fakeFrame
            assertNull(imageDimensions(reserved), "marker ${marker.toString(16)}")
        }
        for (marker in listOf(0xC4, 0xCC, 0xDB, 0xDC, 0xDD, 0xE0, 0xEF, 0xFE)) {
            val skipped = bytes(0xFF, 0xD8, 0xFF, marker) + be16(4) + bytes(0, 0) + fakeFrame
            assertEquals(1 to 1, imageDimensions(skipped), "marker ${marker.toString(16)}")
        }
    }

    @Test
    fun tenMegabytesOfFillBytesParseInOnePass() {
        val hostile = ByteArray(MAX_IMAGE_BYTES) { 0xFF.toByte() }.also { it[1] = 0xD8.toByte() }
        // A second pass per byte would take hours; the bound only has to tell linear from
        // quadratic.
        val elapsed = measureTime { assertNull(imageDimensions(hostile)) }
        assertTrue(elapsed < 20.seconds, "took $elapsed")
        val blocks =
            text("GIF89a") +
                le16(1) +
                le16(1) +
                bytes(0, 0, 0) +
                ByteArray(MAX_IMAGE_BYTES) { if (it % 2 == 0) 0x21 else 0 }
        assertTrue(measureTime { assertEquals(1 to 1, imageDimensions(blocks)) } < 20.seconds)
    }

    @Test
    fun theCacheEvictsLeastRecentlyUsedByCost() {
        val cache = ByteBoundedLru<String, Long>(10) { it }
        cache.put("a", 4)
        cache.put("b", 4)
        assertEquals(4, cache.get("a"))
        cache.put("c", 4)
        assertNull(cache.get("b"), "b was the least recently used")
        assertEquals(4, cache.get("a"))
        assertEquals(4, cache.get("c"))
        cache.put("huge", 11)
        assertNull(cache.get("huge"), "an entry above the cap is not kept")
        assertEquals(4, cache.get("a"), "and it evicts nothing")
        cache.put("a", 10)
        assertNull(cache.get("c"), "replacing a value counts its new cost")
        assertEquals(10, cache.get("a"))
    }

    @Test
    fun aCacheEntryIsFoundOnlyUnderTheExactPolicyItWasLoadedUnder() {
        val cache = ByteBoundedLru<Pair<ImageSourcePolicy, String>, Long>(10) { it }
        val url = "https://a.com/x.png"
        cache.put(policy("https://a.com") to url, 1)
        assertEquals(1, cache.get(policy("https://a.com") to url))
        assertNull(cache.get(policy("https://a.com", "https://b.com") to url), "another origin set")
        assertNull(
            cache.get(policy("https://a.com", loopback = true) to url),
            "another loopback flag",
        )
        assertNull(cache.get(policy("https://a.com") to "https://a.com/y.png"), "another URL")
    }

    @Test
    fun anyHttpsModeRefusesEverythingButAPublicHttpsUrl() {
        val refused =
            listOf(
                "http://a.example/x",
                "http://localhost/x",
                "https://localhost/x",
                "https://127.0.0.1/x",
                "https://[::1]/x",
                "https://10.0.0.1/x",
                "/rel.png",
                "//a.example/x",
                "https://2130706433/",
                "https://0x7f.1/",
                "https://localhost./",
                "https://[::ffff:127.0.0.1]/",
                "https://169.254.169.254/",
                "https://[2130706433]/",
                "https://[127.1]/",
                "https://[0x7f.1]/",
                "https://[8.8.8.8]/",
                "https://[a]/",
            )
        for (raw in refused) assertNull(checkImageUrl(raw, ImageSource.PublicHttps), raw)
        // A bracketed host that is not an IPv6 literal is refused in the allowlist mode too.
        val listed =
            ImageSourcePolicy(
                setOf("https://[2130706433]", "https://[127.1]", "https://[8.8.8.8]", "https://[a]")
            )
        for (raw in refused.filter { it.startsWith("https://[") }) {
            assertNull(checkImageUrl(raw, ImageSource.Allowlist(listed)), raw)
        }
        assertNotNull(checkImageUrl("https://a.example/x", ImageSource.PublicHttps))
    }

    @Test
    fun theAllowlistSourceGivesTheSameResultAsThePolicyOverload() {
        val allowing =
            ImageSourcePolicy(
                setOf("https://a.example", "http://localhost:8080"),
                allowInsecureLoopback = true,
                baseOrigin = "https://a.example",
            )
        for (raw in
            listOf(
                "https://a.example/x",
                "https://b.example/x",
                "http://localhost:8080/x",
                "/rel.png",
                "//a.example/x",
                "http://a.example/x",
            )) {
            assertEquals(
                checkImageUrl(raw, allowing),
                checkImageUrl(raw, ImageSource.Allowlist(allowing)),
                raw,
            )
        }
    }
}
