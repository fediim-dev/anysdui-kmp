package dev.fediim.anysdui.compose.threed

import dev.fediim.anysdui.validation.ModelSourcePolicy
import dev.fediim.anysdui.validation.ModelSourceVerdict
import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.CancellationException

/**
 * Terminal outcome of resolving, downloading, and validating a 3D model asset.
 *
 * [Invariant] Sealed hierarchy: callers exhaustively branch on [Success], [Rejected], and
 * [Failure]. [Anti-Pattern] Do not retry [Rejected] outcomes; rejection represents an explicit
 * policy violation, not a transient network condition.
 */
sealed interface ModelAssetResult {
    /**
     * Successfully resolved and loaded within the policy's byte ceiling.
     *
     * @property finalUrl The terminal, pinned URL after following all allowlisted redirects.
     * @property bytes The raw model bytes downloaded from the server.
     */
    data class Success(val finalUrl: String, val bytes: ByteArray) : ModelAssetResult {
        override fun equals(other: Any?): Boolean =
            this === other ||
                (other is Success && finalUrl == other.finalUrl && bytes.contentEquals(other.bytes))

        override fun hashCode(): Int = 31 * finalUrl.hashCode() + bytes.contentHashCode()
    }

    /**
     * Rejected by [ModelSourcePolicy] (untrusted origin, non-allowlisted redirect hop, redirect
     * loop, or byte ceiling exceeded).
     *
     * @property reason Human-readable explanation suitable for user-facing error placeholders.
     */
    data class Rejected(val reason: String) : ModelAssetResult

    /**
     * Network or protocol failure (e.g. DNS failure, connection refused, 404/500 HTTP response).
     *
     * @property error The underlying exception, if any.
     * @property message Human-readable failure message.
     */
    data class Failure(val error: Throwable?, val message: String) : ModelAssetResult
}

/**
 * Client-side loader for remote 3D model assets enforcing redirect allowlist pinning and streaming
 * byte ceilings.
 *
 * [Invariant] Never delegates to platform renderers if any hop leaves
 * [ModelSourcePolicy.allowedOrigins]. [Invariant] Aborts streaming downloads immediately when
 * accumulated bytes exceed [ModelSourcePolicy.maxBytes]. [Anti-Pattern] Do not create new
 * [HttpClient] instances per model load; use [DefaultModelAssetLoader]. [Recipe] Loading a remote
 * 3D model under policy
 *
 * ```
 * val result = loader.loadModelAsset("https://models.example.com/chair.glb", policy)
 * if (result is ModelAssetResult.Success) {
 *     useBytes(result.bytes)
 * }
 * ```
 */
open class ModelAssetLoader(client: HttpClient? = null) : AutoCloseable {

    private val ownsClient = client == null
    val client: HttpClient =
        client
            ?: HttpClient {
                followRedirects = false
                install(HttpTimeout) {
                    requestTimeoutMillis = DEFAULT_REQUEST_TIMEOUT_MS
                    connectTimeoutMillis = DEFAULT_CONNECT_TIMEOUT_MS
                    socketTimeoutMillis = DEFAULT_SOCKET_TIMEOUT_MS
                }
            }

    /**
     * Loads and validates a model asset against [policy].
     *
     * @param url The initial model URL to fetch.
     * @param policy The security policy governing allowed origins, schemes, and byte ceiling.
     * @param maxHops Maximum number of redirect hops permitted before rejection.
     */
    suspend fun loadModelAsset(
        url: String,
        policy: ModelSourcePolicy,
        maxHops: Int = DEFAULT_MAX_HOPS,
    ): ModelAssetResult {
        val initialVerdict = policy.validateModelSource(url)
        if (initialVerdict is ModelSourceVerdict.Rejected) {
            return ModelAssetResult.Rejected(initialVerdict.reason)
        }

        var currentUrl = url
        val visited = mutableSetOf(url)
        var hops = 0

        while (true) {
            try {
                val statement = client.prepareGet(currentUrl)
                val result = statement.execute { response ->
                    val status = response.status
                    if (status.isRedirect()) {
                        val location =
                            response.headers[HttpHeaders.Location]
                                ?: return@execute ModelAssetResult.Rejected(
                                    "redirect response missing Location header"
                                )

                        val nextUrl =
                            try {
                                URLBuilder(currentUrl).takeFrom(location).buildString()
                            } catch (e: Exception) {
                                return@execute ModelAssetResult.Rejected(
                                    "malformed redirect Location header"
                                )
                            }

                        val hopVerdict = policy.validateModelSource(nextUrl)
                        if (hopVerdict is ModelSourceVerdict.Rejected) {
                            return@execute ModelAssetResult.Rejected(
                                "redirect destination is not allowlisted: ${hopVerdict.reason}"
                            )
                        }

                        if (!visited.add(nextUrl)) {
                            return@execute ModelAssetResult.Rejected("redirect loop detected")
                        }

                        hops++
                        if (hops > maxHops) {
                            return@execute ModelAssetResult.Rejected(
                                "exceeded maximum redirect hops ($maxHops)"
                            )
                        }

                        return@execute StepRedirect(nextUrl)
                    }

                    if (status != HttpStatusCode.OK) {
                        return@execute ModelAssetResult.Failure(
                            null,
                            "HTTP ${status.value}: ${status.description}",
                        )
                    }

                    // Pre-flight check Content-Length if present
                    val contentLength = response.contentLength()
                    if (contentLength != null) {
                        val sizeVerdict = policy.validateByteCount(contentLength)
                        if (sizeVerdict is ModelSourceVerdict.Rejected) {
                            return@execute ModelAssetResult.Rejected(
                                "model declared size ($contentLength bytes) exceeds byte ceiling (${policy.maxBytes} bytes)"
                            )
                        }
                    }

                    // Stream response body and enforce byte ceiling dynamically
                    val channel = response.bodyAsChannel()
                    val accumulator =
                        ByteAccumulator(
                            initialCapacity =
                                (contentLength?.takeIf { it in 1..policy.maxBytes }
                                        ?: DEFAULT_CHUNK_SIZE.toLong())
                                    .toInt()
                        )
                    val buffer = ByteArray(DEFAULT_CHUNK_SIZE)

                    while (!channel.isClosedForRead) {
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read < 0) break
                        if (read > 0) {
                            if (accumulator.size.toLong() + read > policy.maxBytes) {
                                channel.cancel(CancellationException("Byte ceiling exceeded"))
                                return@execute ModelAssetResult.Rejected(
                                    "model exceeds byte ceiling (${policy.maxBytes} bytes)"
                                )
                            }
                            accumulator.append(buffer, 0, read)
                        }
                    }

                    val finalBytes = accumulator.toByteArray()
                    val finalSizeVerdict =
                        policy.validateModelSize(
                            currentUrl,
                            measuredBytes = finalBytes.size.toLong(),
                        )
                    if (finalSizeVerdict is ModelSourceVerdict.Rejected) {
                        return@execute ModelAssetResult.Rejected(finalSizeVerdict.reason)
                    }

                    ModelAssetResult.Success(finalUrl = currentUrl, bytes = finalBytes)
                }

                when (result) {
                    is StepRedirect -> {
                        currentUrl = result.nextUrl
                    }
                    is ModelAssetResult -> return result
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                return ModelAssetResult.Failure(
                    e,
                    e.message ?: "network error while fetching model",
                )
            }
        }
    }

    private class StepRedirect(val nextUrl: String)

    override fun close() {
        if (ownsClient) {
            client.close()
        }
    }

    companion object {
        const val DEFAULT_MAX_HOPS: Int = 10
        const val DEFAULT_CHUNK_SIZE: Int = 16 * 1024
        const val DEFAULT_REQUEST_TIMEOUT_MS: Long = 30_000
        const val DEFAULT_CONNECT_TIMEOUT_MS: Long = 15_000
        const val DEFAULT_SOCKET_TIMEOUT_MS: Long = 30_000
    }
}

/**
 * Shared singleton instance of [ModelAssetLoader] across the application lifecycle.
 *
 * [Invariant] Configured with disabled redirect auto-follow and standard network timeouts.
 * [Anti-Pattern] Never invoke [close] on this shared instance during application lifetime.
 */
object DefaultModelAssetLoader :
    ModelAssetLoader(
        client =
            HttpClient {
                followRedirects = false
                install(HttpTimeout) {
                    requestTimeoutMillis = ModelAssetLoader.DEFAULT_REQUEST_TIMEOUT_MS
                    connectTimeoutMillis = ModelAssetLoader.DEFAULT_CONNECT_TIMEOUT_MS
                    socketTimeoutMillis = ModelAssetLoader.DEFAULT_SOCKET_TIMEOUT_MS
                }
            }
    )

private fun HttpStatusCode.isRedirect(): Boolean =
    when (value) {
        HttpStatusCode.MovedPermanently.value,
        HttpStatusCode.Found.value,
        HttpStatusCode.SeeOther.value,
        HttpStatusCode.TemporaryRedirect.value,
        HttpStatusCode.PermanentRedirect.value -> true
        else -> false
    }

private class ByteAccumulator(initialCapacity: Int = 32 * 1024) {
    private var buffer = ByteArray(initialCapacity)
    var size: Int = 0
        private set

    fun append(bytes: ByteArray, offset: Int, length: Int) {
        ensureCapacity(size + length)
        bytes.copyInto(
            buffer,
            destinationOffset = size,
            startIndex = offset,
            endIndex = offset + length,
        )
        size += length
    }

    fun toByteArray(): ByteArray = buffer.copyOf(size)

    private fun ensureCapacity(minCapacity: Int) {
        if (minCapacity > buffer.size) {
            var newCapacity = buffer.size * 2
            if (newCapacity < minCapacity) newCapacity = minCapacity
            buffer = buffer.copyOf(newCapacity)
        }
    }
}
