package dev.fediim.anysdui.validation

/**
 * The ARGB value of a `#RRGGBB` or `#AARRGGBB` literal, or null for anything else; never throws.
 * Six digits are opaque.
 *
 * [Invariant] The 8-digit form is alpha first: `#80FF0000` is half-transparent red. CSS puts alpha
 * last; this does not.
 *
 * [Invariant] Rejects a correct-length value containing non-hex characters, which the arithmetic
 * form of this parse would otherwise surface as an uncaught `NumberFormatException`.
 */
@AnysduiInternalApi
fun parseHexArgbOrNull(hex: String): Int? {
    if (!hex.startsWith("#")) return null
    val cleanHex = hex.substring(1)
    if (cleanHex.length != 6 && cleanHex.length != 8) return null
    if (!cleanHex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    return (if (cleanHex.length == 6) "FF$cleanHex" else cleanHex).toLong(16).toInt()
}
