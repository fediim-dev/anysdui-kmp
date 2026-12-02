package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.format.directjson.DirectJsonFormatFactory
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.processor.A2uiGenerator
import dev.fediim.anysdui.agent.processor.A2uiRendererCapabilities
import dev.fediim.anysdui.agent.processor.A2uiRequestProcessor
import dev.fediim.anysdui.agent.processor.CatalogConfig
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.protocol.A2uiMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Upstream `request_processor.yaml` against the facade: `DirectJsonFormatFactory`, `A2uiGenerator`,
 * `A2uiRequestProcessor`.
 */
class RequestProcessorConformanceTest {
    @Test
    fun requestProcessorSuite() =
        CatalogConformance.runSuite(
            "request_processor",
            mapOf(
                "top" to
                    setOf(
                        "action",
                        "args",
                        "expect",
                        "expect_error",
                        "name",
                        "then_parse",
                        "then_stream",
                    ),
                "expect" to
                    setOf(
                        "active_catalog_ids",
                        "catalogs",
                        "generator_catalogs_unchanged",
                        "parser_state_isolated",
                        "parsers_are_distinct",
                        "prompt_snippet_absent",
                        "prompt_snippet_contains",
                    ),
                "expect_error" to setOf("category"),
                "args" to
                    setOf(
                        "catalogs",
                        "examples",
                        "format",
                        "format_override",
                        "probe_chunks",
                        "renderer_capabilities",
                    ),
            ),
        ) { case ->
            val args = CatalogConformance.args(case)
            FacadeConformance.requireDirectJson(args)
            val registered = FacadeConformance.registrations(args)
            val examples = FacadeConformance.examples(args)
            when (case.action) {
                "create_format" -> createFormat(case, args, registered, examples)
                "create_processor" -> createProcessor(case, args, registered, examples)
                else -> fail("unknown action ${case.action}")
            }
        }

    private fun createFormat(
        case: AgentCase,
        args: JsonObject,
        registered: List<CatalogConfig>,
        examples: List<List<A2uiMessage>>,
    ) {
        val format =
            DirectJsonFormatFactory()
                .createFormat(registered.map { it.transformedCatalog }, examples)
        val expect = case.raw["expect"] as JsonObject
        assertSnippet(expect, format.promptGenerator.generate())
        if (expect.flag("parsers_are_distinct"))
            assertNotSame(format.createParser(), format.createParser())
        if (expect.flag("parser_state_isolated")) {
            val chunks = CatalogConformance.names(args["probe_chunks"])
            val first = format.createParser()
            val fromFirst = chunks.map { first.parseChunk(it) }
            val second = format.createParser()
            assertEquals(fromFirst, chunks.map { second.parseChunk(it) })
            assertTrue(
                fromFirst.flatten().any { it is A2uiPart },
                "the probe never completed a block",
            )
        }
    }

    private fun createProcessor(
        case: AgentCase,
        args: JsonObject,
        registered: List<CatalogConfig>,
        examples: List<List<A2uiMessage>>,
    ) {
        val before = registered.map {
            it.catalog.components.keys.toList() to it.catalog.functions.keys.toList()
        }
        // createProcessor's capabilities are not nullable (RFC-0008 §4.6): a request without them
        // cannot be stated.
        val capabilitiesJson =
            args["renderer_capabilities"]
                ?: fail(
                    "createProcessor cannot be called without capabilities; in Kotlin that is a compile error, not a CatalogError"
                )
        // The capabilities go through the wire entry point, as they arrive in a request.
        val create = {
            A2uiGenerator(registered, examples)
                .createProcessor(A2uiRendererCapabilities.fromJson(capabilitiesJson.toString()))
        }
        (case.raw["expect_error"] as? JsonObject)?.let { error ->
            when (val category = CatalogConformance.text(error, "category")) {
                "CatalogError" -> assertFailsWith<A2uiCatalogException> { create() }
                "ValidationError" -> assertFailsWith<A2uiValidationException> { create() }
                else -> fail("unknown error category $category")
            }
            return
        }
        val processor = create()
        val expect = case.raw["expect"] as JsonObject
        expect["active_catalog_ids"]?.let {
            assertEquals(
                CatalogConformance.names(it),
                processor.activeCatalogs.map { catalog -> catalog.catalogId },
            )
        }
        (expect["catalogs"] as? JsonArray)?.forEach { expected ->
            expected as JsonObject
            val id = CatalogConformance.text(expected, "catalog_id")
            CatalogConformance.assertCatalog(
                expected,
                processor.activeCatalogs.single { it.catalogId == id },
            )
        }
        assertSnippet(expect, processor.promptSnippet)
        if (expect.flag("generator_catalogs_unchanged")) {
            assertEquals(
                before,
                registered.map {
                    it.catalog.components.keys.toList() to it.catalog.functions.keys.toList()
                },
            )
        }
        (case.raw["then_parse"] as? JsonObject)?.let { parse ->
            FacadeConformance.assertParses(parse, processor)
        }
        (case.raw["then_stream"] as? JsonObject)?.let { stream ->
            FacadeConformance.assertStreams(stream, processor)
        }
    }

    private fun assertSnippet(expect: JsonObject, snippet: String) {
        CatalogConformance.names(expect["prompt_snippet_contains"]).forEach {
            assertTrue(it in snippet, "missing $it in $snippet")
        }
        CatalogConformance.names(expect["prompt_snippet_absent"]).forEach {
            assertFalse(it in snippet, "$it is in $snippet")
        }
    }

    private fun JsonObject.flag(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull == true
}

/** What the two facade suites (`request_processor`, `multi_catalog_formats`) share. */
internal object FacadeConformance {
    /**
     * Express is not implemented (RFC-0008 AD-12): a case that names it, also as an override, fails
     * and stays listed.
     */
    fun requireDirectJson(args: JsonObject) {
        val formats =
            listOfNotNull(
                CatalogConformance.text(args, "format"),
                CatalogConformance.text(args, "format_override"),
            )
        if (formats.any { it != "direct_json" })
            fail("the Express format is out of scope (RFC-0008 AD-12)")
    }

    /** `catalogs` as either suite writes it: paths, or `{catalog, transformers}` objects. */
    fun registrations(args: JsonObject): List<CatalogConfig> =
        (args["catalogs"] as JsonArray).map { entry ->
            when (entry) {
                is JsonObject ->
                    if ("catalog" in entry)
                        CatalogConformance.registration(
                            CatalogConformance.text(entry, "catalog")!!,
                            entry["transformers"],
                        )
                    else CatalogConformance.registration(entry, null)
                else -> CatalogConformance.registration((entry as JsonPrimitive).content, null)
            }
        }

    fun examples(args: JsonObject): List<List<A2uiMessage>> =
        CatalogConformance.names(args["examples"]).map { path ->
            val file =
                AgentConformanceSuite.resolveUpstreamPath(path)
                    ?: fail("no vendored file for $path")
            DirectJsonConformance.messages(Json.parseToJsonElement(file.readText()))
        }

    /**
     * Holds `{input, expect | expect_error}` against [processor]: parts in order, or a validation
     * error.
     */
    fun assertParses(parse: JsonObject, processor: A2uiRequestProcessor) {
        val input = CatalogConformance.text(parse, "input")!!
        if (parse["expect_error"] != null) {
            assertEquals(
                "ValidationError",
                CatalogConformance.text(parse["expect_error"] as JsonObject, "category"),
            )
            assertFailsWith<A2uiValidationException> { processor.parseResponse(input) }
            return
        }
        assertEquals(expectedParts(parse["expect"]), contents(processor.parseResponse(input)))
    }

    /** Parts as a case writes them: `{text}` or `{a2ui: [messages]}`. */
    private fun expectedParts(expect: JsonElement?): List<Any> =
        (expect as JsonArray).map { part ->
            part as JsonObject
            CatalogConformance.text(part, "text") ?: DirectJsonConformance.messages(part["a2ui"])
        }

    private fun contents(parts: List<ResponsePart>): List<Any> = parts.map { part ->
        when (part) {
            is TextPart -> part.text
            is A2uiPart -> part.a2ui
        }
    }

    /**
     * Holds `then_stream` against a stream of [processor]: each step's parts or error, then the
     * parts of `finish` (`expect_close`) or its error. A step that raised closed the stream.
     */
    fun assertStreams(stream: JsonObject, processor: A2uiRequestProcessor) {
        val response = processor.createStream()
        for (step in stream["steps"] as JsonArray) {
            step as JsonObject
            val input = CatalogConformance.text(step, "input")!!
            val error = step["expect_error"] as? JsonObject
            if (error != null) return assertRaises(error) { response.accept(input) }
            assertEquals(expectedParts(step["expect"]), contents(response.accept(input)))
        }
        val error = stream["expect_error"] as? JsonObject
        if (error != null) assertRaises(error) { response.finish() }
        else assertEquals(expectedParts(stream["expect_close"]), contents(response.finish()))
    }

    private fun assertRaises(error: JsonObject, block: () -> Unit) {
        when (val category = CatalogConformance.text(error, "category")) {
            "ValidationError" -> assertFailsWith<A2uiValidationException> { block() }
            "ParseError" -> assertFailsWith<A2uiParseException> { block() }
            else -> fail("unknown error category $category")
        }
    }
}
