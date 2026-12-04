package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.format.directjson.DirectJsonPromptGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.fail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Upstream `direct_json/prompt_generator.yaml` against `DirectJsonPromptGenerator`, with its
 * default referenced documents.
 *
 * [Invariant] An `expect_file` golden is compared verbatim (trailing whitespace aside). AnySDUI's
 * prompt format is its own (RFC-0008 §16), so a case whose golden differs is listed under #820,
 * never passed without a check.
 */
class DirectJsonPromptGeneratorConformanceTest {
    @Test
    fun directJsonPromptGeneratorSuite() =
        CatalogConformance.runSuite(
            "direct_json/prompt_generator",
            mapOf(
                "top" to
                    setOf(
                        "action",
                        "args",
                        "expect_contains",
                        "expect_absent",
                        "expect_deterministic",
                        "expect_error",
                        "expect_file",
                        "name",
                    ),
                "expect_error" to setOf("category"),
                "args" to setOf("allowed_messages", "catalogs", "examples", "format"),
            ),
        ) { case ->
            assertEquals("generate_prompt_snippet", case.action)
            if (case.raw["expect_error"] != null) {
                assertEquals(
                    "CatalogError",
                    CatalogConformance.text(case.raw["expect_error"] as JsonObject, "category"),
                )
                assertFailsWith<A2uiCatalogException> { generator(case).generate() }
                return@runSuite
            }
            val generator = generator(case)
            val snippet = generator.generate()
            DirectJsonConformance.assertContains(case, snippet)
            CatalogConformance.names(case.raw["expect_absent"]).forEach {
                assertFalse(it in snippet, "$it is in $snippet")
            }
            if ((case.raw["expect_deterministic"] as? JsonPrimitive)?.booleanOrNull == true) {
                assertEquals(snippet, generator.generate())
                assertEquals(snippet, generator(case).generate())
            }
            // A golden is compared verbatim, so a case that names one never passes unchecked.
            case.raw["expect_file"]?.let { path ->
                val golden =
                    AgentConformanceSuite.resolveUpstreamPath((path as JsonPrimitive).content)
                        ?: fail("no vendored file for $path")
                assertEquals(golden.readText().trimEnd(), snippet.trimEnd())
            }
        }

    private fun generator(case: AgentCase): DirectJsonPromptGenerator {
        val args = CatalogConformance.args(case)
        assertEquals("direct_json", CatalogConformance.text(args, "format"))
        val catalogs =
            (args["catalogs"] as JsonArray).map { entry ->
                entry as JsonObject
                CatalogConformance.registration(
                        CatalogConformance.text(entry, "catalog")!!,
                        entry["transformers"],
                    )
                    .transformedCatalog
            }
        val examples =
            CatalogConformance.names(args["examples"]).map { path ->
                val file =
                    AgentConformanceSuite.resolveUpstreamPath(path)
                        ?: fail("no vendored file for $path")
                DirectJsonConformance.messages(Json.parseToJsonElement(file.readText()))
            }
        val allowed = args["allowed_messages"]?.let(CatalogConformance::names)
        return DirectJsonPromptGenerator(catalogs, examples, allowed)
    }
}
