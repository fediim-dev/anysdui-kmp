package dev.fediim.anysdui.compose.foundation

import kotlin.math.abs
import kotlin.math.max

/**
 * Width and height in pixels that the header of [bytes] declares, for PNG, JPEG, GIF, WebP and BMP;
 * null for any other format, or a header that is short, malformed or declares a size that is not
 * positive.
 *
 * For an animated GIF or WebP the result covers the canvas and every frame, so a frame that reaches
 * past the canvas raises it. [Invariant] Reads [bytes] in one forward pass and never outside its
 * bounds; the bytes are untrusted.
 */
internal fun imageDimensions(bytes: ByteArray): Pair<Int, Int>? {
    val size =
        when {
            bytes.startsWith(0x89, 'P'.code, 'N'.code, 'G'.code, 0x0D, 0x0A, 0x1A, 0x0A) ->
                pngSize(bytes)
            bytes.startsWith(0xFF, 0xD8) -> jpegSize(bytes)
            bytes.startsWithText("GIF87a") || bytes.startsWithText("GIF89a") -> gifSize(bytes)
            bytes.startsWithText("RIFF") && bytes.hasText(8, "WEBP") -> webpSize(bytes)
            bytes.startsWithText("BM") -> bmpSize(bytes)
            else -> null
        }
    return size?.takeIf { it.first > 0 && it.second > 0 }
}

private fun ByteArray.u(index: Int): Int = this[index].toInt() and 0xFF

private fun ByteArray.startsWith(vararg prefix: Int): Boolean =
    size >= prefix.size && prefix.indices.all { u(it) == prefix[it] }

private fun ByteArray.hasText(at: Int, text: String): Boolean =
    size >= at + text.length && text.indices.all { u(at + it) == text[it].code }

private fun ByteArray.startsWithText(text: String): Boolean = hasText(0, text)

private fun ByteArray.be16(at: Int): Int = (u(at) shl 8) or u(at + 1)

private fun ByteArray.le16(at: Int): Int = u(at) or (u(at + 1) shl 8)

private fun ByteArray.le24(at: Int): Int = le16(at) or (u(at + 2) shl 16)

private fun ByteArray.be32(at: Int): Int = (be16(at) shl 16) or be16(at + 2)

private fun ByteArray.le32(at: Int): Int = le16(at) or (le16(at + 2) shl 16)

private fun pngSize(b: ByteArray): Pair<Int, Int>? =
    if (b.size >= 24 && b.hasText(12, "IHDR")) b.be32(16) to b.be32(20) else null

private fun jpegSize(b: ByteArray): Pair<Int, Int>? {
    var i = 2
    while (i + 1 < b.size) {
        if (b.u(i) != 0xFF) return null
        val marker = b.u(i + 1)
        // Walks the markers exactly as libjpeg does, or gives up: a marker read differently here
        // (`FF 00`, which
        // libjpeg discards, or a reserved one, which it rejects) would let a file show this parser
        // one frame header
        // and the decoder another.
        val isFrameHeader =
            marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC
        val isSegment =
            marker == 0xC4 ||
                marker == 0xCC ||
                marker in 0xDB..0xDD ||
                marker in 0xE0..0xEF ||
                marker == 0xFE
        when {
            marker == 0xFF -> i++ // fill byte
            marker == 0x01 || marker in 0xD0..0xD7 -> i += 2 // no payload
            isFrameHeader || isSegment -> {
                if (i + 3 >= b.size) return null
                val length = b.be16(i + 2)
                if (isFrameHeader)
                    return if (length >= 7 && i + 8 < b.size) b.be16(i + 7) to b.be16(i + 5)
                    else null
                if (length < 2) return null
                i += 2 + length
            }
            else ->
                return null // image data or the end before any frame header, or a marker libjpeg
        // does not skip
        }
    }
    return null
}

private fun gifSize(b: ByteArray): Pair<Int, Int>? {
    if (b.size < 13) return null
    var width = b.le16(6)
    var height = b.le16(8)
    fun tableBytes(packed: Int) =
        if (packed and 0x80 != 0) 3 * (1 shl ((packed and 0x07) + 1)) else 0
    /**
     * Index after the run of length-prefixed sub-blocks starting at [from], or the end of the data.
     */
    fun skipSubBlocks(from: Int): Int {
        var at = from
        while (at < b.size) {
            val length = b.u(at)
            at += 1 + length
            if (length == 0) break
        }
        return at
    }
    var i = 13 + tableBytes(b.u(10))
    // A block cut short by the end of the data ends the walk: no later frame exists to be decoded.
    while (i < b.size) {
        when (b.u(i)) {
            0x21 -> i = skipSubBlocks(i + 2)
            0x2C -> {
                if (i + 9 >= b.size) break
                width = max(width, b.le16(i + 1) + b.le16(i + 5))
                height = max(height, b.le16(i + 3) + b.le16(i + 7))
                i = skipSubBlocks(i + 10 + tableBytes(b.u(i + 9)) + 1)
            }
            else -> break // trailer or unknown block
        }
    }
    return width to height
}

private fun webpSize(b: ByteArray): Pair<Int, Int>? {
    return when {
        b.hasText(12, "VP8 ") && b.size >= 30 ->
            if (b.u(23) == 0x9D && b.u(24) == 0x01 && b.u(25) == 0x2A)
                (b.le16(26) and 0x3FFF) to (b.le16(28) and 0x3FFF)
            else null
        b.hasText(12, "VP8L") && b.size >= 25 -> {
            if (b.u(20) != 0x2F) return null
            val bits = b.le32(21)
            ((bits and 0x3FFF) + 1) to (((bits ushr 14) and 0x3FFF) + 1)
        }
        b.hasText(12, "VP8X") && b.size >= 30 -> {
            var width = b.le24(24) + 1
            var height = b.le24(27) + 1
            var i = 30L
            while (i + 8 <= b.size) {
                val at = i.toInt()
                val payload = b.le32(at + 4).toLong() and 0xFFFFFFFFL
                if (b.hasText(at, "ANMF") && at + 20 <= b.size) {
                    width = max(width, 2 * b.le24(at + 8) + b.le24(at + 14) + 1)
                    height = max(height, 2 * b.le24(at + 11) + b.le24(at + 17) + 1)
                }
                i += 8 + payload + (payload and 1)
            }
            width to height
        }
        else -> null
    }
}

private fun bmpSize(b: ByteArray): Pair<Int, Int>? {
    if (b.size < 26) return null
    val headerSize = b.le32(14)
    return when {
        headerSize == 12 -> b.le16(18) to b.le16(20)
        headerSize >= 40 -> {
            val height = b.le32(22)
            if (height == Int.MIN_VALUE) null else b.le32(18) to abs(height)
        }
        else -> null
    }
}
