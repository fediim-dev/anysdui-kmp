package dev.fediim.anysdui.agent.ontology

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeLimits
import dev.fediim.anysdui.agent.sanitizeEchoed
import java.io.File
import java.io.IOException

/** Environment variable naming the static directory holding `<slug>.ontology.json` overlays. */
const val AI_ONTOLOGIES_DIR_ENV: String = "AI_ONTOLOGIES_DIR"

/** Filename suffix required for static ontology overlay files. */
const val ONTOLOGY_FILE_SUFFIX: String = ".ontology.json"

private val SLUG_PATTERN = Regex("^[a-z0-9][a-z0-9._-]{0,63}$")

/**
 * JVM loader for static `<slug>.ontology.json` overlay files with bounded reads, slug validation,
 * and symlink-escape protection matching
 * [dev.fediim.anysdui.agent.composite.loadCompositesDirectory].
 *
 * [Invariant] Zero runtime code loading or network access; failures raise cause-free, sanitized
 * [OntologyLoadException]s.
 *
 * reversible · confirm at the tag gate
 */
object OntologyLoader {

    /**
     * Loads and validates a single `<slug>.ontology.json` overlay [file] under [limits].
     *
     * @throws OntologyLoadException if [file] cannot be read, exceeds [AgentLimits], or fails
     *   [OntologyOverlay.parse].
     */
    fun loadOntologyFile(file: File, limits: AgentLimits = AgentLimits()): OntologyOverlay {
        val shown = sanitizeEchoed(file.path, limits.maxEchoedValueChars)
        if (!file.isFile) {
            throw OntologyLoadException("Ontology file '$shown' cannot be read")
        }
        val text = readBounded(file, limits.maxCatalogFileChars, shown)
        return OntologyOverlay.parse(text, limits)
    }

    /**
     * Loads `<slug>.ontology.json` from [directory], rejecting invalid slugs and symlink escapes.
     *
     * @throws OntologyLoadException if [slug] is invalid, [directory] is unreadable, the target
     *   file escapes [directory], or overlay validation fails.
     */
    fun loadOntologyForSlug(
        directory: File,
        slug: String,
        limits: AgentLimits = AgentLimits(),
    ): OntologyOverlay {
        if (!SLUG_PATTERN.matches(slug)) {
            throw OntologyLoadException(
                "Invalid ontology slug '${sanitizeEchoed(slug, limits.maxEchoedValueChars)}'"
            )
        }
        if (!directory.isDirectory) {
            throw OntologyLoadException("Ontology directory cannot be read")
        }
        val base = canonicalFile(directory)
        val child = File(directory, "$slug$ONTOLOGY_FILE_SUFFIX")
        val real = canonicalFile(child)
        if (!isContained(base, real)) {
            throw OntologyLoadException("Ontology file escapes base directory")
        }
        return loadOntologyFile(child, limits)
    }

    /**
     * Loads and merges all `*.ontology.json` files in [directory] into a single [OntologyOverlay].
     *
     * @throws OntologyLoadException if [directory] cannot be read, a file escapes [directory],
     *   bounds are exceeded, or merged validation fails.
     */
    fun loadOntologyDirectory(
        directory: File,
        limits: AgentLimits = AgentLimits(),
    ): OntologyOverlay {
        if (!directory.isDirectory) {
            throw OntologyLoadException("Ontology directory cannot be read")
        }
        val base = canonicalFile(directory)
        val files =
            directory
                .listFiles()
                ?.filter { it.isFile && it.name.endsWith(ONTOLOGY_FILE_SUFFIX) }
                ?.sortedBy { it.name }
                ?: throw OntologyLoadException("Ontology directory cannot be listed")
        if (files.isEmpty()) return OntologyOverlay.EMPTY

        val compLimits = CompositeLimits.fromAgentLimits(limits)
        val maxFiles = compLimits.maxComposites.toLong() * 2L
        if (files.size.toLong() > maxFiles) {
            throw OntologyLoadException("Too many ontology files in directory (at most $maxFiles)")
        }
        val maxTotalChars =
            maxOf(
                limits.maxCatalogFileChars.toLong(),
                compLimits.maxComposites.toLong() * compLimits.maxCompositeBytes.toLong(),
            )
        var totalChars = 0L
        var merged = OntologyOverlay.EMPTY
        for (file in files) {
            val shownName = sanitizeEchoed(file.name, limits.maxEchoedValueChars)
            val real = canonicalFile(file)
            if (!isContained(base, real)) {
                throw OntologyLoadException("Ontology file '$shownName' escapes base directory")
            }
            val text = readBounded(file, limits.maxCatalogFileChars, shownName)
            totalChars += text.length
            if (totalChars > maxTotalChars) {
                throw OntologyLoadException("Ontology directory exceeds total character limit")
            }
            val next = OntologyOverlay.parse(text, limits)
            merged = merged.merge(next, limits)
        }
        return merged
    }

    /**
     * Loads ontology overlays from [env][AI_ONTOLOGIES_DIR_ENV], returning [OntologyOverlay.EMPTY]
     * when the variable is unset or blank.
     */
    fun loadOntologyFromEnvironment(
        env: Map<String, String> = System.getenv(),
        limits: AgentLimits = AgentLimits(),
    ): OntologyOverlay {
        val rawDir = env[AI_ONTOLOGIES_DIR_ENV]?.trim().orEmpty()
        if (rawDir.isEmpty()) return OntologyOverlay.EMPTY
        return loadOntologyDirectory(File(rawDir), limits)
    }

    private fun readBounded(file: File, maxChars: Int, shownPath: String): String =
        try {
            file.bufferedReader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(8192)
                val sb = StringBuilder()
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    if (sb.length + read > maxChars) {
                        throw OntologyLoadException("Ontology file exceeds $maxChars characters")
                    }
                    sb.append(buffer, 0, read)
                }
                sb.toString()
            }
        } catch (e: OntologyLoadException) {
            throw e
        } catch (_: IOException) {
            throw OntologyLoadException("Ontology file '$shownPath' cannot be read")
        }

    private fun canonicalFile(file: File): File =
        try {
            file.canonicalFile
        } catch (_: IOException) {
            throw OntologyLoadException("Ontology path cannot be resolved")
        }

    private fun isContained(base: File, target: File): Boolean =
        target.toPath().normalize().startsWith(base.toPath().normalize())
}
