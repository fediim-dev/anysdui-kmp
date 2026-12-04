package dev.fediim.anysdui.agent.conformance

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import tools.jackson.databind.json.JsonMapper
import tools.jackson.dataformat.yaml.YAMLMapper

/**
 * One case of a vendored upstream agent conformance suite.
 *
 * @property suite The suite's path under `conformance/agent/` without `.yaml`, such as
 *   `direct_json/compiler`.
 */
data class AgentCase(val suite: String, val raw: JsonObject) {
    val name: String = (raw["name"] as JsonPrimitive).content
    val action: String = (raw["action"] as? JsonPrimitive)?.content.orEmpty()
    val key: String = "$suite#$name"
}

/**
 * Loads the upstream agent conformance suites vendored in `contract/a2ui-agent/` (issue #812,
 * RFC-0008 §7).
 *
 * [Invariant] Reads the YAML files as upstream ships them; nothing is converted at vendoring time.
 * [Invariant] Upstream paths in cases resolve only through [resolveUpstreamPath], never directly.
 */
object AgentConformanceSuite {

    /** Repository root, located by walking up from the test working directory (the module dir). */
    val repoRoot: File by lazy {
        generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
            ?: error("Could not locate the repository root above ${System.getProperty("user.dir")}")
    }

    val vendoredDir: File by lazy { File(repoRoot, "contract/a2ui-agent") }

    private val suitesDir: File
        get() = File(vendoredDir, "conformance/agent")

    private val yaml = YAMLMapper()
    private val json = JsonMapper()

    /** Every vendored suite, sorted: each `*.yaml` under `conformance/agent/`, at any depth. */
    fun suites(): List<String> =
        suitesDir
            .walkTopDown()
            .filter { it.isFile && it.extension == "yaml" }
            .map { it.relativeTo(suitesDir).invariantSeparatorsPath.removeSuffix(".yaml") }
            .sorted()
            .toList()

    /**
     * The cases of [suite] in file order.
     *
     * @throws IllegalStateException when the file is not a list or an entry is not a map with a
     *   `name`, so that a re-pin cannot drop a case silently.
     */
    fun load(suite: String): List<AgentCase> {
        val entries =
            parseYaml(File(suitesDir, "$suite.yaml")) as? JsonArray
                ?: error("$suite.yaml must be a list")
        return entries.mapIndexed { index, entry ->
            val name = (entry as? JsonObject)?.get("name")
            check(name is JsonPrimitive && name !is JsonNull) {
                "$suite.yaml: entry ${index + 1} has no name"
            }
            AgentCase(suite, entry)
        }
    }

    /** Parses a YAML document into a kotlinx [JsonElement]. */
    fun parseYaml(file: File): JsonElement =
        Json.parseToJsonElement(json.writeValueAsString(yaml.readTree(file)))

    /**
     * Maps a path as an upstream case writes it (relative to the repository or to `conformance/`)
     * to the vendored copy, or null when no such file was vendored.
     *
     * [Invariant] Resolves only inside the vendored `conformance/` and `catalogs/` trees: a path
     * that leaves them (`..`) yields null, also when it would land on another file of
     * `contract/a2ui-agent/`.
     */
    fun resolveUpstreamPath(path: String): File? {
        val normalized = path.removePrefix("./")
        val local =
            when {
                normalized.startsWith("conformance/") || normalized.startsWith("catalogs/") ->
                    normalized
                normalized.startsWith("test_data/") -> "conformance/$normalized"
                else -> return null
            }
        val root = vendoredDir.canonicalFile
        val file = File(root, local).canonicalFile
        val inside =
            listOf("conformance", "catalogs").any {
                file.path.startsWith(File(root, it).path + File.separator)
            }
        return file.takeIf { inside && it.isFile }
    }
}
