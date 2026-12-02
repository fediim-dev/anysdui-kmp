package dev.fediim.anysdui.contract

import com.networknt.schema.InputFormat
import com.networknt.schema.Schema
import com.networknt.schema.SchemaLocation
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SchemaRegistryConfig
import com.networknt.schema.SpecificationVersion
import com.networknt.schema.regex.JDKRegularExpressionFactory
import com.networknt.schema.regex.RegularExpression
import com.networknt.schema.regex.RegularExpressionFactory
import java.io.File

/**
 * Validates wire envelopes, catalogs and other vendored schemas against the A2UI v1.0 pin in
 * `contract/a2ui/`.
 *
 * Shared by the `:anysdui-protocol`, `:anysdui-a2a` and `:server` test source sets via a common
 * `srcDir`, so all validate against one copy of the spec. JVM-only: this is a build-time contract
 * check, never runtime code.
 *
 * [Invariant] One registry serves every schema from [specDir] (see its `PROVENANCE.md`); the files
 * are vendored byte-for-byte and never edited by hand. [Invariant] Envelope checks are scoped to
 * the envelope: components and function calls are checked only as objects (see
 * [PERMISSIVE_CATALOG_STUB]). Per-component validity is `ShippedPayloadValidationTest`'s job,
 * against the real catalogs.
 */
object A2uiSchemas {

    /** Base IRI every vendored schema declares in its `$id`. */
    private const val SPEC_IRI = "https://a2ui.org/specification/v1_0"

    /**
     * Component/function schemas a deployment supplies, permissive here on purpose but evaluating.
     *
     * `common_types.json` resolves `catalog.json#/$defs/anyComponent` and `#/$defs/anyFunction`
     * against the *concrete* catalog a deployment ships — upstream has no such file. The stub
     * admits any object, and declares every property evaluated through `additionalProperties:
     * true`. [Anti-Pattern] Do not stub with a bare `true`: it evaluates no property, so the spec's
     * `unevaluatedProperties: false` then rejects every component property, and `anyFunction` would
     * match `@index` calls alongside `IndexSystemFunction`, failing their `oneOf`.
     */
    private const val PERMISSIVE_CATALOG_STUB =
        """{"${'$'}defs":{""" +
            """"anyComponent":{"type":"object","additionalProperties":true},""" +
            """"anyFunction":{"type":"object","properties":{"@call":{"not":{"const":"@index"}}},"additionalProperties":true}""" +
            """}}"""

    /** Repository root, located by walking up from the test working directory. */
    val repoRoot: File by lazy {
        generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
            ?: error(
                "Could not locate the repository root (no settings.gradle.kts above " +
                    "${System.getProperty("user.dir")})"
            )
    }

    /** Directory holding the vendored v1.0 schemas; see the class [Invariant]. */
    val specDir: File by lazy {
        File(repoRoot, "contract/a2ui").also {
            require(it.isDirectory) { "Vendored A2UI schemas not found at ${it.absolutePath}" }
        }
    }

    /** Directory holding the project's wire fixtures. */
    val fixturesDir: File by lazy { File(repoRoot, "contract/fixtures") }

    /**
     * Every schema IRI the registry can resolve, mapped to its document text.
     *
     * Serving contents directly keeps validation hermetic — no network fetch, no temp staging, no
     * classpath packaging — so the suite behaves identically on a developer machine and on a CI
     * runner with no egress.
     */
    private val schemasByIri: Map<String, String> by lazy {
        buildMap {
            specDir
                .listFiles { f -> f.extension == "json" }
                ?.forEach { put("$SPEC_IRI/${it.name}", it.readText()) }
            // basic_catalog.json is vendored under a name that differs from its upstream path.
            put(
                "$SPEC_IRI/catalogs/basic/catalog.json",
                File(specDir, "basic_catalog.json").readText(),
            )
            put("$SPEC_IRI/catalog.json", PERMISSIVE_CATALOG_STUB)
        }
    }

    /**
     * Compiles schema `pattern`s with the JDK engine, first mapping the UAX #31 properties it
     * lacks.
     *
     * `common_types.json#/$defs/Extensions` keys its `patternProperties` on `\p{XID_Start}` and
     * `\p{XID_Continue}`, which `java.util.regex` rejects outright, failing every schema that
     * reaches it. They map to `\p{javaUnicodeIdentifierStart}` / `\p{javaUnicodeIdentifierPart}`
     * (`Character.isUnicodeIdentifierStart/Part`, i.e. ID_Start / ID_Continue), which differ from
     * the XID sets only on a few NFKC-unstable characters. The vendored files stay untouched.
     */
    private object Uax31RegularExpressionFactory : RegularExpressionFactory {
        override fun getRegularExpression(regex: String): RegularExpression =
            JDKRegularExpressionFactory.getInstance()
                .getRegularExpression(
                    regex
                        .replace("\\p{XID_Start}", "\\p{javaUnicodeIdentifierStart}")
                        .replace("\\p{XID_Continue}", "\\p{javaUnicodeIdentifierPart}")
                )
    }

    private fun registryOver(documents: Map<String, String>): SchemaRegistry =
        SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12) { builder ->
            builder.resourceLoaders { loaders -> loaders.resources(documents) }
            builder.schemaRegistryConfig(
                SchemaRegistryConfig.builder()
                    .regularExpressionFactory(Uax31RegularExpressionFactory)
                    .build()
            )
        }

    /** Registry over the pin in [specDir]; serves every schema. */
    private val registry: SchemaRegistry by lazy { registryOver(schemasByIri) }

    private fun schema(fileName: String): Schema =
        registry.getSchema(SchemaLocation.of("$SPEC_IRI/$fileName"))

    /** Envelope schema for messages an agent sends to a renderer. */
    val agentToRenderer: Schema by lazy { schema("agent_to_renderer.json") }

    /**
     * The `agent_to_renderer.json` envelope schema with [catalogText] in place of the permissive
     * catalog stub: served at the `catalog.json` IRI the envelope references and at the `$id` the
     * document declares, so its own `#/...` references resolve.
     *
     * [Invariant] [catalogText] must declare an `$id`.
     */
    fun agentToRendererWith(catalogText: String): Schema {
        val id =
            com.networknt.schema.serialization.JsonMapperFactory.getInstance()
                .readTree(catalogText)
                .get("${'$'}id")
                .asString()
        val documents =
            schemasByIri + mapOf("$SPEC_IRI/catalog.json" to catalogText, id to catalogText)
        return registryOver(documents)
            .getSchema(SchemaLocation.of("$SPEC_IRI/agent_to_renderer.json"))
    }

    /** Envelope schema for messages a renderer sends to an agent. */
    val rendererToAgent: Schema by lazy { schema("renderer_to_agent.json") }

    /** Schema every A2UI component catalog must satisfy: the v1.0 `catalog_definition.json`. */
    val catalogDefinition: Schema by lazy { schema("catalog_definition.json") }

    /** Envelope keys for the agent → renderer direction in v1.0. */
    val agentToRendererKeys: Set<String> =
        setOf(
            "createSurface",
            "updateComponents",
            "updateDataModel",
            "deleteSurface",
            "callRendererFunction",
            "agentFunctionResponse",
        )

    /** Envelope keys for the renderer → agent direction in v1.0. */
    val rendererToAgentKeys: Set<String> =
        setOf("action", "callAgentFunction", "rendererFunctionResponse", "error")

    /**
     * Validates [json] against the envelope schema for its direction.
     *
     * Direction is inferred from the envelope's payload key. Returns one human-readable violation
     * per failure, empty when conformant.
     *
     * [Anti-Pattern] Do not pass a bare component tree or a room snapshot — those are not envelopes
     * and will be reported as such rather than validated.
     */
    fun validateEnvelope(json: String): List<String> {
        val keys = topLevelKeys(json) - "version"
        val schema =
            when {
                keys.any { it in agentToRendererKeys } -> agentToRenderer
                keys.any { it in rendererToAgentKeys } -> rendererToAgent
                else ->
                    return listOf(
                        "not an A2UI envelope: top-level keys ${keys.sorted()} match no v1.0 message type"
                    )
            }
        return schema.validate(json, InputFormat.JSON).format()
    }

    /** Validates a catalog document against the v1.0 `catalog_definition.json` in [specDir]. */
    fun validateCatalog(json: String): List<String> =
        catalogDefinition.validate(json, InputFormat.JSON).format()

    /**
     * Validates [json] against the vendored schema file [fileName] in [specDir], such as
     * `renderer_capabilities.json`; one human-readable violation per failure, empty when
     * conformant.
     */
    fun validateAgainst(fileName: String, json: String): List<String> =
        schema(fileName).validate(json, InputFormat.JSON).format()

    /**
     * Renders validation errors deepest-instance-path first.
     *
     * The envelope schemas are a top-level `oneOf`, so a single defect also reports one "required
     * property X not found" per sibling branch. Those root-level complaints are noise; the error
     * naming the actual offending property carries the deepest path, so surfacing it first is what
     * makes a failure readable.
     */
    private fun List<com.networknt.schema.Error>.format(): List<String> = map {
        "${it.instanceLocation}: ${it.message}"
    }
        .distinct()
        .sortedByDescending { it.substringBefore(':').count { ch -> ch == '/' } }

    /**
     * Top-level object keys of [json], or empty when the document is not a JSON object.
     *
     * Deliberately a minimal scan rather than a full parse: the harness must not depend on the
     * serializer it is checking.
     */
    private fun topLevelKeys(json: String): Set<String> {
        val node = com.networknt.schema.serialization.JsonMapperFactory.getInstance().readTree(json)
        if (!node.isObject) return emptySet()
        return node.propertyNames().toSet()
    }
}
