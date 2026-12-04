package dev.fediim.anysdui.compose.basic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import dev.fediim.anysdui.validation.AnysduiInternalApi
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.parseUrl
import io.ktor.http.takeFrom
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readAvailable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * Which image addresses the basic catalog's `Image` may load (RFC-0004 A.7.4).
 *
 * [Invariant] The default allows nothing: `Image` draws its placeholder and makes no request.
 *
 * @property allowedOrigins Origins images may come from, each written as `scheme://host[:port]`. An
 *   entry with a path, query, userinfo or wildcard matches nothing. A redirect is followed only to
 *   an origin listed here.
 * @property allowInsecureLoopback Development only: also allows a listed loopback origin
 *   (`localhost`, `127.0.0.0/8`, `[::1]`), over `http` or `https`. With it off, loopback is refused
 *   even when listed.
 * @property baseOrigin The origin a root-relative image URL (`/playground/images/...`) resolves
 *   against, written as `scheme://host[:port]`; the server sends images this way. Null, or an entry
 *   with a path, query, fragment or userinfo, keeps the refusal of every relative URL. The resolved
 *   URL then passes every other check, so [baseOrigin] must also be in [allowedOrigins], and the
 *   address guard (private ranges refused, loopback only with [allowInsecureLoopback]) is
 *   unchanged.
 */
data class ImageSourcePolicy(
    val allowedOrigins: Set<String> = emptySet(),
    val allowInsecureLoopback: Boolean = false,
    val baseOrigin: String? = null,
)

/**
 * The [ImageSourcePolicy] `Image` components below it load under. Provide it around the surface:
 * `CompositionLocalProvider(LocalImageSourcePolicy provides
 * ImageSourcePolicy(setOf("https://img.example.com")))`.
 */
val LocalImageSourcePolicy: ProvidableCompositionLocal<ImageSourcePolicy> =
    staticCompositionLocalOf {
        ImageSourcePolicy()
    }

/**
 * Test seam only: the client images are fetched with; null means [imageHttpClient]. A provided
 * client replaces the default one, so on JVM and Android it must keep the resolved-address check
 * and the no-proxy setting that [ImageSource.PublicHttps] relies on. The provided client also
 * serves the [ImageSource.PublicHttps] (Markdown) loads, so its default headers and credentials go
 * to every image host.
 */
@AnysduiInternalApi
val LocalImageHttpClient: ProvidableCompositionLocal<HttpClient?> = staticCompositionLocalOf {
    null
}

/** Test seam: the loader that bounds fetches and held bytes; the default is [imageLoader]. */
internal val LocalImageLoader: ProvidableCompositionLocal<ImageLoader<ImageKey>> =
    staticCompositionLocalOf {
        imageLoader
    }

/**
 * The process-wide client images are fetched with: no redirect following, no cookies, no
 * credentials and no referrer. On JVM and Android it also uses no proxy and refuses a host name
 * that resolves to a blocked address.
 */
internal expect fun imageHttpClient(): HttpClient

/**
 * True only where [imageHttpClient] refuses a host name that resolves to a blocked address (JVM and
 * Android); [ImageSource.PublicHttps] is used for Markdown images only there.
 */
internal expect val publicHttpsImagesAvailable: Boolean

/** What every image client sets, whatever its engine. */
internal fun HttpClientConfig<*>.imageClientDefaults() {
    followRedirects = false
    install(HttpTimeout) {
        requestTimeoutMillis = IMAGE_REQUEST_TIMEOUT_MS
        connectTimeoutMillis = IMAGE_CONNECT_TIMEOUT_MS
        socketTimeoutMillis = IMAGE_SOCKET_TIMEOUT_MS
    }
}

// The values anysdui-compose-3d's ModelAssetLoader uses for a model; this module cannot depend on
// it. IMAGE_REQUEST_TIMEOUT_MS is also the whole-load deadline of fetchAndDecode.
private const val IMAGE_REQUEST_TIMEOUT_MS: Long = 30_000
private const val IMAGE_CONNECT_TIMEOUT_MS: Long = 15_000
private const val IMAGE_SOCKET_TIMEOUT_MS: Long = 30_000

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
 * Parses [raw] and returns the [Url] to fetch, or null when [policy] does not allow it.
 *
 * Repeats the URL rules of RFC-0004 §8.1 (`anysdui-a2a` `parseAgentUrl`, internal to a module this
 * one does not depend on): no userinfo, no trailing-dot, percent-encoded or non-ASCII host, no
 * non-dotted-quad IPv4 form, no control, whitespace or backslash characters. Adds: the origin must
 * be in `allowedOrigins`; an IPv4 literal in a blocked range is refused even when listed; loopback
 * needs `allowInsecureLoopback`; `http` only to loopback; an IPv6 literal other than `[::1]` is
 * refused. A [raw] starting with a single `/` (never `//` or `/\`) is first joined, as strings, to
 * the validated `baseOrigin`; the result is checked like any absolute URL. [Invariant] Fails
 * closed: a host this check cannot normalise is refused, never passed through.
 */
internal fun checkImageUrl(raw: String, policy: ImageSourcePolicy): Url? =
    checkImageUrl(raw, ImageSource.Allowlist(policy))

/**
 * As [checkImageUrl] for a policy, by [source]. [ImageSource.PublicHttps] skips only the origin
 * allowlist: it still refuses every relative URL, every loopback host, non-https, IPv6 literals and
 * blocked IPv4 literals.
 */
internal fun checkImageUrl(raw: String, source: ImageSource): Url? {
    val policy = (source as? ImageSource.Allowlist)?.policy
    val absolute = if (raw.startsWith("/")) resolveAgainstBase(raw, policy?.baseOrigin) else raw
    val url = parseStrictUrl(absolute ?: return null) ?: return null
    val host = url.host.lowercase().removePrefix("[").removeSuffix("]")
    // A bracketed host is an IPv6 literal; anything else in brackets is refused, in both modes.
    if (url.host.startsWith("[") && host != "::1") return null
    val loopback = host == "localhost" || host == "::1" || dottedQuad(host)?.get(0) == 127.toByte()
    when {
        loopback -> if (policy?.allowInsecureLoopback != true) return null
        ':' in host -> return null
        dottedQuad(host)?.let(::isBlockedAddress) == true -> return null
    }
    when (url.protocol.name.lowercase()) {
        "https" -> Unit
        "http" -> if (!loopback) return null
        else -> return null
    }
    if (policy == null) return url
    val origin = originOf(url)
    return url.takeIf { policy.allowedOrigins.any { entry -> allowedOrigin(entry) == origin } }
}

private fun resolveAgainstBase(path: String, baseOrigin: String?): String? {
    if (baseOrigin == null || path.startsWith("//") || path.startsWith("/\\")) return null
    if (allowedOrigin(baseOrigin) == null) return null
    return baseOrigin + path
}

private fun originOf(url: Url): String =
    "${url.protocol.name.lowercase()}://${url.host.lowercase()}:${url.port}"

/**
 * The normalised origin an allowlist entry names, or null when the entry is not exactly
 * `scheme://host[:port]`.
 */
private fun allowedOrigin(entry: String): String? {
    val rest = entry.substringAfter("://", "")
    if (rest.isEmpty() || rest.any { it == '/' || it == '?' || it == '#' }) return null
    return parseStrictUrl(entry)?.let(::originOf)
}

private fun parseStrictUrl(raw: String): Url? {
    if (raw.any { it.code !in 0x21..0x7E || it == '\\' }) return null
    val authority =
        raw.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isEmpty() || '@' in authority || '%' in authority) return null
    val url = parseUrl(raw) ?: return null
    val host = url.host.lowercase()
    if (host.isEmpty() || host.endsWith('.')) return null
    if (!host.startsWith('[') && ':' !in host) {
        val lastLabel = host.substringAfterLast('.')
        val looksNumeric = lastLabel.all { it.isDigit() } || lastLabel.startsWith("0x")
        if (looksNumeric && dottedQuad(host) == null) return null
    }
    return url
}

/** The four bytes of a canonical dotted-quad IPv4 address (no leading zeros), or null. */
private fun dottedQuad(host: String): ByteArray? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    return ByteArray(4) { index ->
        val part = parts[index]
        if (
            part.isEmpty() ||
                part.length > 3 ||
                !part.all { it.isDigit() } ||
                (part.length > 1 && part[0] == '0')
        )
            return null
        (part.toInt().takeIf { it <= 255 } ?: return null).toByte()
    }
}

/** The outcome of [fetchImage]. */
internal sealed interface ImageFetch {
    /** The image's bytes, with the size its header declares (within the pixel bounds). */
    class Loaded(val bytes: ByteArray, val width: Int, val height: Int) : ImageFetch

    /** Not loaded; [reason] is one of the fixed `IMAGE_*` strings. */
    data class Refused(val reason: String) : ImageFetch
}

private class NextHop(val url: Url)

/**
 * Fetches the image at [url] under [policy] (RFC-0004 A.7.4).
 *
 * Follows at most [MAX_IMAGE_HOPS] redirects by hand, each through [checkImageUrl], never from
 * `https` to `http` and never to a URL already visited. Reads at most [MAX_IMAGE_BYTES] of the body
 * whatever `Content-Length` says, then requires a PNG, JPEG, GIF, WebP or BMP header within the
 * pixel bounds. [Invariant] Never throws except for cancellation; a failure is a
 * [ImageFetch.Refused] with a fixed reason. [Invariant] [client] must not follow redirects itself.
 */
internal suspend fun fetchImage(
    client: HttpClient,
    url: String,
    source: ImageSource,
): ImageFetch {
    // The hop loop, visited set and streamed ceiling follow anysdui-compose-3d's
    // ModelAssetLoader.loadModel.
    var current = checkImageUrl(url, source) ?: return ImageFetch.Refused(IMAGE_ORIGIN_REFUSED)
    val visited = mutableSetOf(current.toString())
    var hops = 0
    while (true) {
        val step: Any =
            try {
                client.prepareGet(current).execute { response ->
                    val status = response.status.value
                    if (status == 0)
                        return@execute ImageFetch.Refused(
                            IMAGE_REDIRECT_REFUSED
                        ) // a browser's unreadable redirect
                    if (
                        status == 301 ||
                            status == 302 ||
                            status == 303 ||
                            status == 307 ||
                            status == 308
                    ) {
                        val location = response.headers[HttpHeaders.Location]
                        val next = location?.let {
                            checkImageUrl(URLBuilder(current).takeFrom(it).buildString(), source)
                        }
                        return@execute when {
                            next == null -> ImageFetch.Refused(IMAGE_REDIRECT_REFUSED)
                            current.protocol.name == "https" && next.protocol.name != "https" ->
                                ImageFetch.Refused(IMAGE_REDIRECT_REFUSED)
                            !visited.add(next.toString()) || ++hops > MAX_IMAGE_HOPS ->
                                ImageFetch.Refused(IMAGE_REDIRECT_LIMIT)
                            else -> NextHop(next)
                        }
                    }
                    if (status != 200) return@execute ImageFetch.Refused(IMAGE_NOT_SERVED)

                    val channel = response.bodyAsChannel()
                    val chunk = ByteArray(64 * 1024)
                    var bytes = ByteArray(chunk.size)
                    var size = 0
                    while (!channel.isClosedForRead) {
                        val read = channel.readAvailable(chunk, 0, chunk.size)
                        if (read < 0) break
                        if (size + read > MAX_IMAGE_BYTES) {
                            channel.cancel()
                            return@execute ImageFetch.Refused(IMAGE_TOO_MANY_BYTES)
                        }
                        if (size + read > bytes.size)
                            bytes = bytes.copyOf(maxOf(bytes.size * 2, size + read))
                        chunk.copyInto(bytes, size, 0, read)
                        size += read
                    }
                    bytes = bytes.copyOf(size)
                    val (width, height) =
                        imageDimensions(bytes)
                            ?: return@execute ImageFetch.Refused(IMAGE_BAD_FORMAT)
                    if (fitsImageBounds(width, height)) ImageFetch.Loaded(bytes, width, height)
                    else ImageFetch.Refused(IMAGE_TOO_MANY_PIXELS)
                }
            } catch (e: CancellationException) {
                // Only the caller's own cancellation leaves; one an engine raises for a timeout or
                // abort is a failure.
                currentCoroutineContext().ensureActive()
                return ImageFetch.Refused(IMAGE_NETWORK_FAILURE)
            } catch (e: Throwable) {
                return ImageFetch.Refused(IMAGE_NETWORK_FAILURE)
            }
        when (step) {
            is NextHop -> current = step.url
            is ImageFetch -> return step
        }
    }
}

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

/**
 * Decoded images, keyed by the whole policy and the requested URL: an entry is found only under the
 * exact policy every hop of its redirect chain passed.
 */
internal val imageCache =
    ByteBoundedLru<ImageKey, ImageBitmap>(IMAGE_CACHE_BYTES) { it.decodedBytes() }

/** The process-wide limits on image fetches and on the decoded bytes composed images hold. */
internal val imageLoader =
    ImageLoader<ImageKey>(
        MAX_IMAGE_FETCHES,
        MAX_HELD_IMAGE_BYTES,
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
        MAX_PUBLIC_HTTPS_FETCHES,
    )

/** What `Image` draws for a URL right now. */
internal sealed interface ImageLoad {
    class Ready(val bitmap: ImageBitmap) : ImageLoad

    /**
     * Nothing to draw; [reason] is one of the fixed `IMAGE_*` strings ([IMAGE_LOADING] while the
     * fetch runs).
     */
    data class Unavailable(val reason: String) : ImageLoad
}

/**
 * Fetches and decodes [url] under [source]; touches no cache and holds nothing. The whole load,
 * every redirect hop included, ends within [deadlineMillis] or is [IMAGE_NETWORK_FAILURE], so one
 * load holds a fetch slot for at most that long (the request timeout applies per hop), plus the
 * rest of a decode already under way, which runs to completion on bounded input.
 *
 * [reserve] is asked for the decoded size (width x height x 4, from the header) before decoding and
 * must say whether it fits; if not, the result is [IMAGE_MEMORY_LIMIT] and nothing is decoded. The
 * reservation belongs to the load that called this, which ends it (see [ImageLoader.loadAndHold]).
 */
internal suspend fun fetchAndDecode(
    client: HttpClient,
    url: String,
    source: ImageSource,
    deadlineMillis: Long = IMAGE_REQUEST_TIMEOUT_MS,
    reserve: suspend (Long) -> Boolean = { true },
): ImageLoad =
    withTimeoutOrNull(deadlineMillis) { fetchAndDecodeNow(client, url, source, reserve) }
        ?: ImageLoad.Unavailable(IMAGE_NETWORK_FAILURE)

private suspend fun fetchAndDecodeNow(
    client: HttpClient,
    url: String,
    source: ImageSource,
    reserve: suspend (Long) -> Boolean,
): ImageLoad =
    when (val fetched = fetchImage(client, url, source)) {
        is ImageFetch.Refused -> ImageLoad.Unavailable(fetched.reason)
        is ImageFetch.Loaded -> decodeReserved(fetched, reserve)
    }

private suspend fun decodeReserved(
    fetched: ImageFetch.Loaded,
    reserve: suspend (Long) -> Boolean,
): ImageLoad {
    if (!reserve(fetched.width.toLong() * fetched.height * 4)) {
        return ImageLoad.Unavailable(IMAGE_MEMORY_LIMIT)
    }
    return decodeBytes(fetched)
}

private suspend fun decodeBytes(fetched: ImageFetch.Loaded): ImageLoad {
    val bitmap =
        withContext(Dispatchers.Default) {
            try {
                fetched.bytes.decodeToImageBitmap()
            } catch (e: Throwable) {
                null
            }
        }
    return when {
        bitmap == null -> ImageLoad.Unavailable(IMAGE_BAD_FORMAT)
        // The decoder, not the header, has the last word on the size held in memory.
        !fitsImageBounds(bitmap.width, bitmap.height) ->
            ImageLoad.Unavailable(IMAGE_TOO_MANY_PIXELS)
        else -> ImageLoad.Ready(bitmap)
    }
}

/**
 * Loads [url] under [LocalImageSourcePolicy] and returns its current state, fetching at most once
 * per URL and policy while the caller stays composed.
 *
 * [Invariant] Makes no request, and reads no cache entry, for a URL the policy does not allow.
 * [Invariant] The state is keyed on the URL and the policy, so a bitmap loaded for another URL or
 * policy is never returned. [Invariant] Per process, at most [MAX_IMAGE_FETCHES] images are fetched
 * at once (the rest wait, and one URL in flight is fetched once), and composed images hold at most
 * [MAX_HELD_IMAGE_BYTES] of decoded pixels; an image over that stays a placeholder with
 * [IMAGE_MEMORY_LIMIT] until it leaves composition or its URL or policy changes.
 */
@Composable
internal fun rememberImageLoad(url: String): ImageLoad =
    rememberImageLoad(url, ImageSource.Allowlist(LocalImageSourcePolicy.current))

/**
 * Loads [url] under [source], as [rememberImageLoad] does for the ambient policy. The reason
 * [IMAGE_DISABLED] is given only for an empty [ImageSource.Allowlist].
 */
@OptIn(AnysduiInternalApi::class)
@Composable
internal fun rememberImageLoad(url: String, source: ImageSource): ImageLoad {
    val client = LocalImageHttpClient.current
    val loader = LocalImageLoader.current
    val allowed = remember(url, source) { checkImageUrl(url, source) != null }
    if (!allowed) {
        val disabled = source is ImageSource.Allowlist && source.policy.allowedOrigins.isEmpty()
        return ImageLoad.Unavailable(if (disabled) IMAGE_DISABLED else IMAGE_ORIGIN_REFUSED)
    }
    val key = source to url
    val held = remember(url, source, loader) { HeldImage(loader, key) }
    // Taken in composition, so a held or cached image is drawn in the first frame.
    var load by
        remember(held) {
            mutableStateOf(
                held.acquireHeld()?.let(ImageLoad::Ready)
                    ?: imageCache.get(key)?.let { cached ->
                        held.hold(cached)?.let(ImageLoad::Ready)
                            ?: ImageLoad.Unavailable(IMAGE_MEMORY_LIMIT)
                    }
                    ?: ImageLoad.Unavailable(IMAGE_LOADING)
            )
        }
    LaunchedEffect(held, client) {
        if (load != ImageLoad.Unavailable(IMAGE_LOADING)) return@LaunchedEffect
        held.acquireHeld()?.let {
            load = ImageLoad.Ready(it)
            return@LaunchedEffect
        }
        load =
            loader.loadAndHold(
                key,
                limited = source is ImageSource.PublicHttps,
                hold = { bitmap -> held.hold(bitmap)?.also { imageCache.put(key, it) } },
            ) { reserve ->
                fetchAndDecode(client ?: imageHttpClient(), url, source, reserve = reserve)
            }
    }
    return load
}

/**
 * The decoded Markdown image at [url], or null while loading, refused or failed. Reads
 * [LocalImageSourcePolicy] only when [publicHttps] is false; then it loads exactly as `Image` does.
 */
@Composable
internal fun rememberMarkdownImageIn(url: String, publicHttps: Boolean): ImageBitmap? {
    val source =
        if (publicHttps) ImageSource.PublicHttps
        else ImageSource.Allowlist(LocalImageSourcePolicy.current)
    return (rememberImageLoad(url, source) as? ImageLoad.Ready)?.bitmap
}

/**
 * The Markdown image rule for [url]: on JVM and Android any public https URL, without reading
 * [LocalImageSourcePolicy]; on iOS, JS and WasmJs only under that policy. Null until loaded, and
 * when the URL is refused or the load fails.
 */
@AnysduiInternalApi
@Composable
fun rememberMarkdownImage(url: String): ImageBitmap? =
    rememberMarkdownImageIn(url, publicHttpsImagesAvailable)
