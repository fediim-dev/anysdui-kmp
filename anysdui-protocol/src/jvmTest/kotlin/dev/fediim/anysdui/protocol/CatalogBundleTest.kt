package dev.fediim.anysdui.protocol

import com.networknt.schema.InputFormat
import com.networknt.schema.SchemaLocation
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SchemaRegistryConfig
import com.networknt.schema.SpecificationVersion
import com.networknt.schema.regex.JDKRegularExpressionFactory
import com.networknt.schema.regex.RegularExpression
import com.networknt.schema.regex.RegularExpressionFactory
import dev.fediim.anysdui.contract.A2uiSchemas
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * LLM-02: each vendored `<slug>-catalog.bundle.json` is the processor's output, a valid v1.0
 * catalog definition that resolves inside itself, and validates every message exactly as its
 * modular catalog does.
 */
class CatalogBundleTest {

    private data class Bundled(val module: String, val slug: String)

    private val catalogs =
        listOf(
            Bundled("sample-designsystem", "sample-designsystem"),
            Bundled("anysdui-compose-material", "compose-material"),
            Bundled("anysdui-compose-material3", "compose-material3"),
            Bundled("anysdui-compose-foundation", "compose-foundation"),
            Bundled("anysdui-compose-3d", "compose-3d"),
            Bundled("anysdui-compose-charts", "compose-charts"),
            Bundled("anysdui-compose-cupertino", "compose-cupertino"),
            Bundled("anysdui-compose-markdown", "compose-markdown"),
            Bundled("anysdui-compose-basic", "compose-basic"),
            Bundled("anysdui-compose-mcp", "compose-mcp"),
            Bundled("anysdui-compose-xr", "compose-xr"),
        )

    private val root = A2uiSchemas.repoRoot

    private fun repoFile(relative: String) = File(root, relative)

    private fun bundleFile(slug: String) = repoFile("contract/catalogs/$slug-catalog.bundle.json")

    @Test
    fun everyVendoredBundleMatchesTheProcessorOutput() {
        val stale = catalogs.flatMap { catalog ->
            val vendored = bundleFile(catalog.slug).readBytes()
            val generated =
                repoFile(
                    "${catalog.module}/build/generated/ksp/metadata/commonMain/resources/catalog.bundle.json"
                )
            listOfNotNull(
                "${catalog.slug}: not generated, run make ksp".takeUnless { generated.isFile },
                "${catalog.slug}-catalog.bundle.json differs from ${catalog.module}'s catalog.bundle.json"
                    .takeIf { generated.isFile && !generated.readBytes().contentEquals(vendored) },
            )
        }
        assertTrue(stale.isEmpty(), "Re-vendor with `make ksp`:\n" + stale.joinToString("\n"))
    }

    @Test
    fun everyBundleIsACatalogDefinitionThatResolvesInsideItself() {
        for (catalog in catalogs) {
            val text = bundleFile(catalog.slug).readText()
            assertEquals(
                emptyList(),
                A2uiSchemas.validateCatalog(text),
                "${catalog.slug} bundle against catalog_definition.json",
            )
            val bundle = Json.parseToJsonElement(text).jsonObject
            for (ref in refsOf(bundle)) {
                assertTrue(ref.startsWith("#/"), "${catalog.slug}: external \$ref $ref")
                assertTrue(
                    resolvePointer(bundle, ref) != null,
                    "${catalog.slug}: \$ref $ref names nothing in the bundle",
                )
            }
            val defsPaths = defsPathsOf(bundle, "")
            val allowed = defsPaths.filter { it == "" || Regex("^/components/[^/]+$").matches(it) }
            assertEquals(
                defsPaths,
                allowed,
                "${catalog.slug}: \$defs outside the top level and component schemas",
            )
        }
    }

    @Test
    fun bundleSizesAndTheInlineCatalogBound() {
        for (catalog in catalogs) {
            val file = bundleFile(catalog.slug)
            val compact =
                Json.encodeToString(
                        JsonElement.serializer(),
                        Json.parseToJsonElement(file.readText()),
                    )
                    .toByteArray(Charsets.UTF_8)
                    .size
            println(
                "Bundle ${catalog.slug}: ${file.length()} bytes as vendored, $compact bytes compact"
            )
            // RFC-0004 B.6: inline catalogs are bounded at 256 KB in total, in UTF-8 bytes before
            // parsing.
            if (catalog.slug == "compose-material3")
                assertTrue(compact < 256 * 1024, "M3 bundle is $compact bytes compact")
        }
    }

    @Test
    fun bundleAndModularCatalogValidateEveryMessageAlike() {
        var agreedValid = 0
        var agreedInvalid = 0
        for (catalog in catalogs) {
            val modular =
                Validator(
                    mapOf(
                        "catalog.json" to
                            repoFile("contract/catalogs/${catalog.slug}-catalog.json").readText(),
                        "anysdui_types.${catalog.slug}.json" to
                            repoFile("contract/catalogs/anysdui_types.${catalog.slug}.json")
                                .readText(),
                    )
                )
            val bundled = Validator(mapOf("catalog.json" to bundleFile(catalog.slug).readText()))
            val examples =
                repoFile("contract/catalogs/${catalog.slug}/examples")
                    .listFiles { f -> f.extension == "json" }
                    .orEmpty()
                    .sortedBy { it.name }
            val vendored =
                (A2uiSchemas.fixturesDir
                        .listFiles { f -> f.extension == "json" }
                        .orEmpty()
                        .sortedBy { it.name } + examples)
                    .flatMap { file ->
                        messagesOf(Json.parseToJsonElement(file.readText())).map { file.name to it }
                    }
            val derived =
                examples
                    .asSequence()
                    .map { derivedInvalidMessages(Json.parseToJsonElement(it.readText())) }
                    .firstOrNull { it.isNotEmpty() }
                    .orEmpty()
            assertTrue(
                derived.isNotEmpty(),
                "${catalog.slug}: no example to derive invalid messages from",
            )

            for ((source, message) in vendored + derived) {
                val expected = modular.errors(message)
                val actual = bundled.errors(message)
                assertEquals(
                    expected,
                    actual,
                    "${catalog.slug}, $source: bundle and modular catalog disagree on\n$message",
                )
                if (expected.isEmpty()) agreedValid++ else agreedInvalid++
            }
            assertTrue(
                derived.all { (_, message) -> modular.errors(message).isNotEmpty() },
                "${catalog.slug}: a derived message is valid, so the comparison did not see its error",
            )
        }
        assertTrue(
            agreedValid > 0 && agreedInvalid > 0,
            "valid $agreedValid, invalid $agreedInvalid: a vacuous comparison",
        )
    }

    /** Messages of a fixture or example file: one message object, or a list of them. */
    private fun messagesOf(element: JsonElement): List<JsonObject> =
        when (element) {
            is JsonArray -> element.map { it.jsonObject }
            else -> listOf(element.jsonObject)
        }

    /**
     * Invalid messages made from the first `updateComponents` of [example]: a dynamic property (a
     * literal string or a `{"@path": …}` binding) set to an array, an undeclared property, and that
     * property set to a call of an unknown function.
     */
    private fun derivedInvalidMessages(example: JsonElement): List<Pair<String, JsonObject>> {
        val message =
            messagesOf(example).firstOrNull { "updateComponents" in it } ?: return emptyList()
        val update = message["updateComponents"]!!.jsonObject
        val components = update["components"]!!.jsonArray
        fun isDynamic(key: String, value: JsonElement) =
            key !in setOf("id", "component") &&
                ((value is JsonPrimitive && value.isString) ||
                    (value is JsonObject && "@path" in value))
        val index = components.indexOfFirst { component ->
            component.jsonObject.any { (key, value) -> isDynamic(key, value) }
        }
        if (index < 0) return emptyList()
        val component = components[index].jsonObject
        val property = component.entries.first { (key, value) -> isDynamic(key, value) }.key

        fun withComponent(replacement: JsonObject): JsonObject {
            val newComponents =
                JsonArray(components.mapIndexed { i, c -> if (i == index) replacement else c })
            return JsonObject(
                message +
                    ("updateComponents" to JsonObject(update + ("components" to newComponents)))
            )
        }
        return listOf(
            "wrong type of $property" to
                withComponent(
                    JsonObject(component + (property to JsonArray(listOf(JsonPrimitive(1)))))
                ),
            "undeclared property" to
                withComponent(JsonObject(component + ("zzUndeclared" to JsonPrimitive(1)))),
            "unknown function in $property" to
                withComponent(
                    JsonObject(
                        component +
                            (property to
                                buildJsonObject {
                                    put("@call", "zzUnknownFunction")
                                    put("args", buildJsonObject {})
                                })
                    )
                ),
        )
    }

    /**
     * Validates messages against the v1.0 envelope schemas, with [catalogFiles] (name → text)
     * served beside the pinned spec at `https://a2ui.org/specification/v1_0/`, so `catalog.json` is
     * the catalog under test.
     */
    private class Validator(catalogFiles: Map<String, String>) {
        private val registry =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12) { builder ->
                val resources = buildMap {
                    A2uiSchemas.specDir
                        .listFiles { f -> f.extension == "json" }!!
                        .forEach { put("$SPEC_IRI/${it.name}", it.readText()) }
                    catalogFiles.forEach { (name, text) -> put("$SPEC_IRI/$name", text) }
                }
                builder.resourceLoaders { loaders -> loaders.resources(resources) }
                builder.schemaRegistryConfig(
                    SchemaRegistryConfig.builder().regularExpressionFactory(Uax31Regex).build()
                )
            }
        private val agentToRenderer =
            registry.getSchema(SchemaLocation.of("$SPEC_IRI/agent_to_renderer.json"))
        private val rendererToAgent =
            registry.getSchema(SchemaLocation.of("$SPEC_IRI/renderer_to_agent.json"))

        /** Sorted, distinct `instanceLocation: message` lines; empty when [message] is valid. */
        fun errors(message: JsonObject): List<String> {
            val schema =
                if (message.keys.any { it in A2uiSchemas.rendererToAgentKeys }) rendererToAgent
                else agentToRenderer
            return schema
                .validate(message.toString(), InputFormat.JSON)
                .map { "${it.instanceLocation}: ${it.message}" }
                .distinct()
                .sorted()
        }
    }

    /** As `A2uiSchemas`' private factory: maps the UAX #31 classes `java.util.regex` lacks. */
    private object Uax31Regex : RegularExpressionFactory {
        override fun getRegularExpression(regex: String): RegularExpression =
            JDKRegularExpressionFactory.getInstance()
                .getRegularExpression(
                    regex
                        .replace("\\p{XID_Start}", "\\p{javaUnicodeIdentifierStart}")
                        .replace("\\p{XID_Continue}", "\\p{javaUnicodeIdentifierPart}")
                )
    }

    private fun refsOf(node: JsonElement): List<String> =
        when (node) {
            is JsonObject ->
                node.flatMap { (key, value) ->
                    if (key == "\$ref" && value is JsonPrimitive) listOf(value.content)
                    else refsOf(value)
                }
            is JsonArray -> node.flatMap { refsOf(it) }
            else -> emptyList()
        }

    /** JSON pointer paths of every object that holds a `$defs` key; "" is the document itself. */
    private fun defsPathsOf(node: JsonElement, path: String): List<String> =
        when (node) {
            is JsonObject ->
                (if ("\$defs" in node) listOf(path) else emptyList()) +
                    node.flatMap { (key, value) ->
                        defsPathsOf(value, "$path/${key.replace("~", "~0").replace("/", "~1")}")
                    }
            is JsonArray -> node.flatMapIndexed { i, value -> defsPathsOf(value, "$path/$i") }
            else -> emptyList()
        }

    private fun resolvePointer(root: JsonElement, ref: String): JsonElement? =
        ref.removePrefix("#")
            .split('/')
            .drop(1)
            .map { it.replace("~1", "/").replace("~0", "~") }
            .fold(root as JsonElement?) { node, token ->
                when (node) {
                    is JsonObject -> node[token]
                    is JsonArray -> token.toIntOrNull()?.let { node.getOrNull(it) }
                    else -> null
                }
            }

    private companion object {
        const val SPEC_IRI = "https://a2ui.org/specification/v1_0"
    }
}
