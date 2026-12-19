package dev.fediim.anysdui.agent.composite

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeEchoed
import java.io.File
import java.io.IOException
import kotlinx.serialization.json.JsonObject

/** Environment variable naming the static directory holding `<slug>.composites.json` files. */
const val AI_COMPOSITES_DIR_ENV = "AI_COMPOSITES_DIR"

/** Filename suffix required for composite definition files in a composites directory. */
const val COMPOSITES_FILE_SUFFIX = ".composites.json"

private val SLUG_PATTERN = Regex("^[a-z0-9][a-z0-9._-]{0,63}$")

/**
 * Loads and validates a single `<slug>.composites.json` [file] with bounded reads and depth checks.
 *
 * @throws CompositeLoadException with a sanitized message and no cause if the file cannot be read,
 *   exceeds bounds, or fails validation.
 */
fun loadCompositeFile(
    file: File,
    limits: AgentLimits = AgentLimits(),
    compositeLimits: CompositeLimits = CompositeLimits(),
): CompositeRegistry {
    val effective = effectiveLimits(limits, compositeLimits)
    val shown = sanitizeEchoed(file.path, effective.maxEchoedChars)
    if (!file.isFile) {
        throw CompositeLoadException("Composites file '$shown' cannot be read")
    }
    val text = readBounded(file, limits.maxCatalogFileChars, shown)
    return CompositeRegistry.fromJsonString(text, effective, limits.maxCatalogFileChars)
}

/**
 * Loads `<slug>.composites.json` from [directory], rejecting invalid slugs and symlink escapes.
 *
 * @throws CompositeLoadException if [slug] is invalid, [directory] is unreadable, the target file
 *   escapes [directory], or validation fails.
 */
fun loadCompositesForSlug(
    directory: File,
    slug: String,
    limits: AgentLimits = AgentLimits(),
    compositeLimits: CompositeLimits = CompositeLimits(),
): CompositeRegistry {
    val effective = effectiveLimits(limits, compositeLimits)
    if (!SLUG_PATTERN.matches(slug)) {
        throw CompositeLoadException(
            "Invalid composites slug '${sanitizeEchoed(slug, effective.maxEchoedChars)}'"
        )
    }
    if (!directory.isDirectory) {
        throw CompositeLoadException("Composites directory cannot be read")
    }
    val base = canonicalFile(directory)
    val child = File(directory, "$slug$COMPOSITES_FILE_SUFFIX")
    val real = canonicalFile(child)
    if (!isContained(base, real)) {
        throw CompositeLoadException("Composites file escapes base directory")
    }
    return loadCompositeFile(child, limits, compositeLimits)
}

/**
 * Loads and merges all `*.composites.json` files in [directory] into a single [CompositeRegistry],
 * validating cross-file references, duplicate names, cycles, and bounds once across the merged set.
 *
 * @throws CompositeLoadException if [directory] cannot be read, a file escapes [directory], bounds
 *   are exceeded, or merged validation fails.
 */
fun loadCompositesDirectory(
    directory: File,
    limits: AgentLimits = AgentLimits(),
    compositeLimits: CompositeLimits = CompositeLimits(),
): CompositeRegistry {
    if (!directory.isDirectory) {
        throw CompositeLoadException("Composites directory cannot be read")
    }
    val base = canonicalFile(directory)
    val files =
        directory
            .listFiles()
            ?.filter { it.isFile && it.name.endsWith(COMPOSITES_FILE_SUFFIX) }
            ?.sortedBy { it.name }
            ?: throw CompositeLoadException("Composites directory cannot be listed")
    if (files.isEmpty()) return CompositeRegistry.EMPTY

    val effective = effectiveLimits(limits, compositeLimits)
    val maxFiles = effective.maxComposites.toLong() * 2L
    if (files.size.toLong() > maxFiles) {
        throw CompositeLoadException("Too many composite files in directory (at most $maxFiles)")
    }

    val maxTotalChars =
        maxOf(
            limits.maxCatalogFileChars.toLong(),
            effective.maxComposites.toLong() * effective.maxCompositeBytes.toLong(),
        )
    var totalChars = 0L
    val allDefs = mutableListOf<JsonObject>()
    for (file in files) {
        val shownName = sanitizeEchoed(file.name, effective.maxEchoedChars)
        val real = canonicalFile(file)
        if (!isContained(base, real)) {
            throw CompositeLoadException("Composites file '$shownName' escapes base directory")
        }
        val text = readBounded(file, limits.maxCatalogFileChars, shownName)
        totalChars += text.length
        if (totalChars > maxTotalChars) {
            throw CompositeLoadException("Composites directory exceeds total character limit")
        }
        val defs = CompositeRegistry.parseEnvelope(text, effective, limits.maxCatalogFileChars)
        if (allDefs.size + defs.size > effective.maxComposites) {
            throw CompositeLoadException(
                "Too many composites in directory (at most ${effective.maxComposites})"
            )
        }
        allDefs.addAll(defs)
    }

    return when (val checked = CompositeRegistry.validate(allDefs, effective)) {
        is CompositeCheckResult.Ok -> checked.registry
        is CompositeCheckResult.Failed ->
            throw CompositeLoadException(checked.errors.first().message)
    }
}

/**
 * Loads composites from the directory named by `AI_COMPOSITES_DIR`, returning
 * [CompositeRegistry.EMPTY] when the variable is unset or blank.
 */
fun loadCompositesFromEnv(
    env: (String) -> String? = System::getenv,
    limits: AgentLimits = AgentLimits(),
    compositeLimits: CompositeLimits = CompositeLimits(),
): CompositeRegistry {
    val dir = env(AI_COMPOSITES_DIR_ENV)?.trim().orEmpty()
    if (dir.isEmpty()) return CompositeRegistry.EMPTY
    return loadCompositesDirectory(File(dir), limits, compositeLimits)
}

private fun effectiveLimits(
    limits: AgentLimits,
    compositeLimits: CompositeLimits,
): CompositeLimits =
    compositeLimits.copy(maxJsonDepth = minOf(limits.maxJsonDepth, compositeLimits.maxJsonDepth))

private fun canonicalFile(file: File): File =
    try {
        file.canonicalFile
    } catch (_: IOException) {
        throw CompositeLoadException("Composites path cannot be resolved")
    }

private fun isContained(base: File, target: File): Boolean {
    if (target == base) return true
    val prefix = if (base.path.endsWith(File.separator)) base.path else base.path + File.separator
    return target.path.startsWith(prefix)
}

private fun readBounded(file: File, maxChars: Int, shownPath: String): String {
    val text =
        try {
            file.reader(Charsets.UTF_8).use { reader ->
                val sb = StringBuilder()
                val buffer = CharArray(8192)
                var read = reader.read(buffer)
                while (read >= 0 && sb.length <= maxChars) {
                    sb.append(buffer, 0, read)
                    read = reader.read(buffer)
                }
                if (sb.length > maxChars) null else sb.toString()
            }
        } catch (_: IOException) {
            throw CompositeLoadException("Composites file '$shownPath' cannot be read")
        }
    return text
        ?: throw CompositeLoadException(
            "Composites file '$shownPath' is longer than $maxChars characters"
        )
}
