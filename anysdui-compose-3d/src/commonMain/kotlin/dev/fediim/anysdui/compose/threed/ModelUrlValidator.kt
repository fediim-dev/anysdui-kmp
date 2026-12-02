package dev.fediim.anysdui.compose.threed

/**
 * Validates that [src] is an absolute HTTP or HTTPS URL suitable for model loading.
 *
 * [Invariant] Returns true only for schemes starting with "http://" or "https://". Rejects relative
 * paths, data URIs, javascript schemes, and local file schemes to prevent injection.
 */
fun isValidModelUrl(src: String): Boolean {
    return src.startsWith("http://", ignoreCase = true) ||
        src.startsWith("https://", ignoreCase = true)
}
