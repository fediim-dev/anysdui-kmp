package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Upstream `direct_json/response_parser.yaml` against `DirectJsonParser`'s `unwrap`, `wrap` and
 * `parseResponse`.
 */
class DirectJsonResponseParserConformanceTest {
    @Test
    fun directJsonResponseParserSuite() =
        CatalogConformance.runSuite(
            "direct_json/response_parser",
            mapOf(
                "top" to
                    setOf(
                        "action",
                        "args",
                        "expect",
                        "expect_contains",
                        "expect_error",
                        "expect_output",
                        "expect_round_trip",
                        "input",
                        "name",
                        "parts",
                    ),
                "expect" to setOf("a2ui", "a2ui_raw", "is_final", "text"),
                "expect_error" to setOf("category"),
                "args" to setOf("catalog", "complete", "format", "wrapped"),
            ),
        ) { case ->
            val parser = DirectJsonConformance.parser(case)
            when (case.action) {
                "unwrap" ->
                    assertEquals(
                        DirectJsonConformance.rawParts(case.raw["expect"]),
                        parser.unwrap(CatalogConformance.text(case.raw, "input")!!),
                    )
                "has_format_content" ->
                    assertEquals(
                        (case.raw["expect"] as JsonPrimitive).booleanOrNull,
                        parser.hasFormatContent(
                            CatalogConformance.text(case.raw, "input")!!,
                            (CatalogConformance.args(case)["complete"] as? JsonPrimitive)
                                ?.booleanOrNull == true,
                        ),
                    )
                "wrap" -> {
                    val parts = DirectJsonConformance.rawParts(case.raw["parts"])
                    val output = parser.wrap(parts)
                    // A case that stated none of the three would have nothing asserted.
                    assertTrue(
                        listOf("expect_output", "expect_contains", "expect_round_trip").any {
                            it in case.raw
                        }
                    )
                    CatalogConformance.text(case.raw, "expect_output")?.let {
                        assertEquals(it, output)
                    }
                    DirectJsonConformance.assertContains(case, output)
                    if (DirectJsonConformance.roundTrips(case))
                        assertEquals(parts, parser.unwrap(output))
                }
                "parse_response" -> {
                    val input = CatalogConformance.text(case.raw, "input")!!
                    // A case that does not state `wrapped` tests the default.
                    val wrapped =
                        (CatalogConformance.args(case)["wrapped"] as? JsonPrimitive)?.booleanOrNull
                    DirectJsonConformance.expecting(
                        case,
                        {
                            if (wrapped == null) parser.parseResponse(input)
                            else parser.parseResponse(input, wrapped)
                        },
                    ) { parts ->
                        assertEquals(expectedParts(case.raw["expect"] as JsonArray), parts)
                    }
                }
                else -> fail("unknown action ${case.action}")
            }
        }

    private fun expectedParts(expect: JsonArray): List<ResponsePart> = expect.map { part ->
        part as JsonObject
        CatalogConformance.text(part, "text")?.let(::TextPart)
            ?: A2uiPart(DirectJsonConformance.messages(part["a2ui"]))
    }
}
