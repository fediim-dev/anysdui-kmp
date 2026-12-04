package dev.fediim.anysdui.runtime.conformance

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import tools.jackson.core.JsonToken
import tools.jackson.dataformat.yaml.YAMLMapper
import tools.jackson.dataformat.yaml.YAMLParser

/**
 * One case of the vendored upstream A2UI conformance suite.
 *
 * [key] is `<file>#<case name>`, the identifier `known-failures.json` uses.
 */
data class ConformanceCase(val file: String, val raw: JsonObject) {
    val name: String = (raw["name"] as JsonPrimitive).content
    val action: String = (raw["action"] as JsonPrimitive).content
    val key: String = "$file#$name"
}

/**
 * Loads the upstream conformance suite vendored in `contract/a2ui-conformance/` (issue #326).
 *
 * [Invariant] Reads the YAML files as upstream ships them; nothing is converted at vendoring time.
 * [Invariant] Upstream paths in cases resolve only through [resolveUpstreamPath], never directly.
 */
object ConformanceSuite {

    /** Repository root, located by walking up from the test working directory (the module dir). */
    val repoRoot: File by lazy {
        generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
            ?: error("Could not locate the repository root above ${System.getProperty("user.dir")}")
    }

    val suiteDir: File by lazy { File(repoRoot, "contract/a2ui-conformance") }

    private val yaml = YAMLMapper()

    /** Every case of every YAML file under `core/`, in file-name order then file order. */
    fun loadAll(): List<ConformanceCase> {
        val files =
            File(suiteDir, "core").listFiles { f -> f.extension == "yaml" }?.sortedBy { it.name }
                ?: error("No conformance suites found under ${suiteDir.absolutePath}/core")
        return files.flatMap { file ->
            val cases =
                parseYaml(file) as? JsonArray ?: error("${file.name} must be a list of cases")
            cases.map { ConformanceCase(file.name, it.jsonObject) }
        }
    }

    /**
     * Parses a YAML document into a kotlinx [JsonElement], resolving each `*alias` to the value its
     * `&anchor` marks (`readTree` would return the alias name as a string).
     */
    fun parseYaml(file: File): JsonElement =
        yaml.createParser(file).use { parser ->
            parser.nextToken()
            readValue(parser as YAMLParser, mutableMapOf())
        }

    private fun readValue(
        parser: YAMLParser,
        anchors: MutableMap<String, JsonElement>,
    ): JsonElement {
        if (parser.isCurrentAlias) {
            return anchors[parser.text] ?: error("YAML alias '${parser.text}' has no anchor")
        }
        val anchor = parser.objectId?.toString()
        val value: JsonElement =
            when (parser.currentToken()) {
                JsonToken.START_OBJECT -> {
                    val entries = linkedMapOf<String, JsonElement>()
                    while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                        val key = parser.currentName()
                        parser.nextToken()
                        entries[key] = readValue(parser, anchors)
                    }
                    JsonObject(entries)
                }
                JsonToken.START_ARRAY -> {
                    val items = mutableListOf<JsonElement>()
                    while (parser.nextToken() != JsonToken.END_ARRAY) {
                        items += readValue(parser, anchors)
                    }
                    JsonArray(items)
                }
                JsonToken.VALUE_STRING -> JsonPrimitive(parser.text)
                JsonToken.VALUE_NUMBER_INT,
                JsonToken.VALUE_NUMBER_FLOAT ->
                    Json.parseToJsonElement(parser.numberValue.toString())
                JsonToken.VALUE_TRUE -> JsonPrimitive(true)
                JsonToken.VALUE_FALSE -> JsonPrimitive(false)
                JsonToken.VALUE_NULL -> JsonNull
                else ->
                    error("unsupported YAML token ${parser.currentToken()} in a conformance file")
            }
        if (anchor != null) anchors[anchor] = value
        return value
    }

    /**
     * Maps a path as written in an upstream case (repository- or `conformance/`-relative) to the
     * vendored copy, or null when the file was not vendored.
     *
     * [Invariant] `catalogs/basic/v1/catalog.json` is vendored as
     * `contract/a2ui/basic_catalog.json`, `catalogs/mcp/v1/catalog.json` as
     * `contract/a2ui/mcp_catalog.json` and `catalogs/vegachart/v1/catalog.json` as
     * `contract/a2ui/catalogs/vegachart_catalog.json`. [Invariant] Never resolves outside
     * `contract/`: a path that escapes it (`..`) yields null.
     */
    fun resolveUpstreamPath(path: String): File? {
        val normalized = path.removePrefix("./")
        val local =
            when {
                normalized == "catalogs/basic/v1/catalog.json" -> "contract/a2ui/basic_catalog.json"
                normalized == "catalogs/mcp/v1/catalog.json" -> "contract/a2ui/mcp_catalog.json"
                normalized == "catalogs/vegachart/v1/catalog.json" ->
                    "contract/a2ui/catalogs/vegachart_catalog.json"
                normalized.startsWith("conformance/") ->
                    "contract/a2ui-conformance/" + normalized.removePrefix("conformance/")
                normalized.startsWith("test_data/") -> "contract/a2ui-conformance/$normalized"
                else -> return null
            }
        val contract = File(repoRoot, "contract").canonicalFile
        val file = File(repoRoot, local).canonicalFile
        if (!file.path.startsWith(contract.path + File.separator)) return null
        return file.takeIf { it.isFile }
    }

    /** Reads and parses a vendored JSON file named by its upstream path; throws when absent. */
    fun readUpstreamJson(path: String): JsonElement {
        val file = resolveUpstreamPath(path) ?: error("upstream file '$path' is not vendored")
        return Json.parseToJsonElement(file.readText())
    }
}
