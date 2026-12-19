package dev.fediim.anysdui.compose.foundation

// The bounds image loading keeps and the reasons a placeholder shows (split out of
// ImageLoading.kt, which holds the fetching; this file names no Ktor type).

internal const val MAX_IMAGE_BYTES: Int = 10 * 1024 * 1024
internal const val MAX_IMAGE_EDGE: Int = 4096
internal const val MAX_IMAGE_PIXELS: Long = 16_777_216
internal const val MAX_IMAGE_HOPS: Int = 5
internal const val IMAGE_CACHE_BYTES: Long = 32L * 1024 * 1024
internal const val MAX_IMAGE_FETCHES: Int = 6

/**
 * Of the [MAX_IMAGE_FETCHES] slots, the most that [ImageSource.PublicHttps] loads may use at once.
 */
internal const val MAX_PUBLIC_HTTPS_FETCHES: Int = 4
internal const val MAX_HELD_IMAGE_BYTES: Long = 256L * 1024 * 1024

// The only reasons a placeholder shows. None carries the URL, a host or an exception message.
internal const val IMAGE_DISABLED = "image loading is not enabled"
internal const val IMAGE_ORIGIN_REFUSED = "its origin is not allowed"
internal const val IMAGE_LOADING = "it is loading"
internal const val IMAGE_REDIRECT_REFUSED = "it redirects to an address that is not allowed"
internal const val IMAGE_REDIRECT_LIMIT = "it redirects too many times"
internal const val IMAGE_NOT_SERVED = "the server did not return it"
internal const val IMAGE_TOO_MANY_BYTES = "it is larger than 10 MB"
internal const val IMAGE_BAD_FORMAT = "its format is not supported"
internal const val IMAGE_TOO_MANY_PIXELS = "it is larger than 4096 pixels on a side"
internal const val IMAGE_NETWORK_FAILURE = "it could not be loaded"
internal const val IMAGE_MEMORY_LIMIT = "images on screen already use the memory allowed"

internal fun fitsImageBounds(width: Int, height: Int): Boolean =
    width in 1..MAX_IMAGE_EDGE &&
        height in 1..MAX_IMAGE_EDGE &&
        width.toLong() * height <= MAX_IMAGE_PIXELS

/**
 * A least-recently-used map bounded by the summed [cost] of its values.
 *
 * [Invariant] Not thread-safe; the image cache is read and written on the main thread only.
 * [SideEffects] `put` evicts the least recently used entries until the total fits; a value that
 * alone costs more than [maxBytes] is not kept.
 */
internal class ByteBoundedLru<K : Any, V : Any>(
    private val maxBytes: Long,
    private val cost: (V) -> Long,
) {
    private val entries = LinkedHashMap<K, V>()
    private var total = 0L

    fun get(key: K): V? = entries.remove(key)?.also { entries[key] = it }

    fun put(key: K, value: V) {
        entries.remove(key)?.let { total -= cost(it) }
        if (cost(value) > maxBytes) return
        entries[key] = value
        total += cost(value)
        while (total > maxBytes) total -= cost(entries.remove(entries.keys.first())!!)
    }
}
