package dev.fediim.anysdui.compose.foundation

/**
 * Whether an image must not be fetched from [address] (the raw bytes of an IP address), per
 * RFC-0004 A.7.4: loopback, private, link-local, carrier-grade NAT, benchmarking, multicast,
 * reserved and unspecified ranges.
 *
 * An IPv6 address that carries an IPv4 address (IPv4-mapped, IPv4-compatible, NAT64 `64:ff9b::/96`,
 * 6to4 `2002::/16`, IPv4-translated `::ffff:0:0/96`) is judged on the IPv4 address inside it. The
 * local-use NAT64 prefix `64:ff9b:1::/48` is blocked whole. [Invariant] Fails closed: an input that
 * is not 4 or 16 bytes is blocked.
 */
internal fun isBlockedAddress(address: ByteArray): Boolean =
    when (address.size) {
        4 -> isBlockedIpv4(address, 0)
        16 -> isBlockedIpv6(address)
        else -> true
    }

private fun ByteArray.u(index: Int): Int = this[index].toInt() and 0xFF

private fun isBlockedIpv4(b: ByteArray, at: Int): Boolean {
    val a = b.u(at)
    val c = b.u(at + 1)
    return a == 0 ||
        a == 10 ||
        a == 127 ||
        (a == 100 && c in 64..127) ||
        (a == 169 && c == 254) ||
        (a == 172 && c in 16..31) ||
        (a == 192 && c == 168) ||
        (a == 192 && c == 0 && b.u(at + 2) == 0) ||
        (a == 198 && c in 18..19) ||
        a >= 224 // multicast 224/4, reserved 240/4 and 255.255.255.255
}

private fun isBlockedIpv6(b: ByteArray): Boolean {
    fun zero(range: IntRange) = range.all { b[it].toInt() == 0 }
    val nat64 = b.u(0) == 0x00 && b.u(1) == 0x64 && b.u(2) == 0xFF && b.u(3) == 0x9B
    return when {
        // `::`, `::1` and the deprecated IPv4-compatible form all read as an embedded 0.x or IPv4
        // address.
        zero(0..11) -> isBlockedIpv4(b, 12)
        zero(0..9) && b.u(10) == 0xFF && b.u(11) == 0xFF -> isBlockedIpv4(b, 12)
        // IPv4-translated `::ffff:0:a.b.c.d` (RFC 2765).
        zero(0..7) && b.u(8) == 0xFF && b.u(9) == 0xFF && zero(10..11) -> isBlockedIpv4(b, 12)
        nat64 && zero(4..11) -> isBlockedIpv4(b, 12)
        nat64 && b.u(4) == 0x00 && b.u(5) == 0x01 -> true
        b.u(0) == 0x20 && b.u(1) == 0x02 -> isBlockedIpv4(b, 2)
        b.u(0) and 0xFE == 0xFC -> true // fc00::/7
        b.u(0) == 0xFE && b.u(1) and 0xC0 == 0x80 -> true // fe80::/10
        b.u(0) == 0xFE && b.u(1) and 0xC0 == 0xC0 -> true // fec0::/10, deprecated site-local
        b.u(0) == 0xFF -> true // multicast
        else -> false
    }
}
