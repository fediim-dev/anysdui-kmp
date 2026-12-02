package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.exceedsJsonDepth
import java.io.File
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Loads a catalog from a UTF-8 JSON file.
 *
 * [catalogId] and [protocolVersion] are each a default and an assertion (see [CatalogProvider]).
 * [Anti-Pattern] [path] is developer configuration. Never build it from request data: a renderer or
 * a model must not choose which file the agent reads. Inline catalogs go through `resolveCatalogs`,
 * never through a file.
 *
 * @param limits `maxCatalogFileChars` and `maxJsonDepth` bound the file; `maxEchoedValueChars` cuts
 *   the path in messages.
 */
class FileSystemCatalogProvider(
    private val path: String,
    private val protocolVersion: String? = null,
    private val catalogId: String? = null,
    private val limits: AgentLimits = AgentLimits(),
) : CatalogProvider {

    override fun load(): RcCatalog {
        val shownPath = sanitizeEchoed(path, limits.maxEchoedValueChars)
        val file = File(path)
        // A pipe or a device would block or never end; only a regular file is a catalog.
        if (!file.isFile) throw A2uiCatalogException("Catalog file '$shownPath' cannot be read")
        val text =
            try {
                readBounded(file)
                    ?: throw A2uiCatalogException(
                        "Catalog file '$shownPath' is longer than ${limits.maxCatalogFileChars} characters"
                    )
            } catch (_: IOException) {
                throw A2uiCatalogException("Catalog file '$shownPath' cannot be read")
            }
        if (exceedsJsonDepth(text, limits.maxJsonDepth)) {
            throw A2uiCatalogException(
                "Catalog file '$shownPath' is nested deeper than ${limits.maxJsonDepth} levels"
            )
        }
        // The default Json is strict (no comments, no unquoted names), which the depth guard relies
        // on.
        val document =
            try {
                Json.parseToJsonElement(text)
            } catch (_: SerializationException) {
                throw A2uiCatalogException("Catalog file '$shownPath' is not valid JSON")
            }
        if (document !is JsonObject)
            throw A2uiCatalogException("Catalog file '$shownPath' must hold a JSON object")
        return loadCatalog(
            document,
            catalogId,
            protocolVersion,
            limits.maxJsonDepth,
            limits.maxEchoedValueChars,
        )
    }

    /**
     * The file's text, or null once it proves longer than the limit; never holds more than the
     * limit plus one buffer.
     */
    private fun readBounded(file: File): String? =
        file.reader(Charsets.UTF_8).use { reader ->
            val text = StringBuilder()
            val buffer = CharArray(8192)
            var read = reader.read(buffer)
            while (read >= 0 && text.length <= limits.maxCatalogFileChars) {
                text.append(buffer, 0, read)
                read = reader.read(buffer)
            }
            if (text.length > limits.maxCatalogFileChars) null else text.toString()
        }
}
