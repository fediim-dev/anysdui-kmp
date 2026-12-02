package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.processor.A2uiRequestProcessor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonObject

/**
 * Upstream `direct_json/compiler.yaml` against `DirectJsonParser.compile`, and against the
 * processor where a case expects validation, whose `message` is compared with the first error's.
 */
class DirectJsonCompilerConformanceTest {
    @Test
    fun directJsonCompilerSuite() =
        CatalogConformance.runSuite(
            "direct_json/compiler",
            mapOf(
                "top" to setOf("action", "args", "expect", "expect_error", "input", "name"),
                "expect_error" to setOf("category"),
                "args" to setOf("catalog", "format"),
            ),
        ) { case ->
            assertEquals("compile", case.action)
            val error = case.raw["expect_error"] as? JsonObject
            if (error != null && CatalogConformance.text(error, "category") == "ValidationError") {
                // compile never validates (RFC-0008 §4.3); the entry that compiles and validates is
                // the processor.
                val processor = A2uiRequestProcessor(DirectJsonConformance.catalogs(case))
                val response =
                    "<a2ui-json>" + CatalogConformance.text(case.raw, "input")!! + "</a2ui-json>"
                DirectJsonConformance.assertRefused(error) { processor.parseResponse(response) }
                return@runSuite
            }
            val parser = DirectJsonConformance.parser(case)
            DirectJsonConformance.expecting(
                case,
                { parser.compile(CatalogConformance.text(case.raw, "input")!!) },
            ) { compiled ->
                assertEquals(DirectJsonConformance.messages(case.raw["expect"]), compiled)
            }
        }
}
