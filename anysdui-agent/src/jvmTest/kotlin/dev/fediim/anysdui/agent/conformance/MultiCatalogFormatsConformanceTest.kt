package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.processor.A2uiRequestProcessor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.fail
import kotlinx.serialization.json.JsonObject

/**
 * Upstream `multi_catalog_formats.yaml`. Its Direct JSON cases are `compile` cases that expect
 * validation, so they are read through `A2uiRequestProcessor.parseResponse`, the one entry that
 * compiles and validates.
 */
class MultiCatalogFormatsConformanceTest {
    @Test
    fun multiCatalogFormatsSuite() =
        CatalogConformance.runSuite(
            "multi_catalog_formats",
            mapOf(
                "top" to
                    setOf(
                        "action",
                        "args",
                        "expect",
                        "expect_absent",
                        "expect_contains",
                        "expect_error",
                        "expect_round_trip",
                        "input",
                        "messages",
                        "name",
                    ),
                "expect" to setOf("a2ui", "text"),
                "expect_error" to setOf("category"),
                "args" to setOf("catalogs", "format"),
            ),
        ) { case ->
            val args = CatalogConformance.args(case)
            FacadeConformance.requireDirectJson(args)
            when (case.action) {
                "decompile" -> return@runSuite decompile(case)
                "create_format" -> return@runSuite createFormat(case, args)
                "parse_response" ->
                    return@runSuite FacadeConformance.assertParses(
                        case.raw,
                        A2uiRequestProcessor(
                            FacadeConformance.registrations(args).map { it.transformedCatalog }
                        ),
                    )
                "compile" -> Unit
                else -> fail("no Direct JSON case of this suite uses ${case.action}")
            }
            val processor =
                A2uiRequestProcessor(
                    FacadeConformance.registrations(args).map { it.transformedCatalog }
                )
            val response =
                "<a2ui-json>" + CatalogConformance.text(case.raw, "input")!! + "</a2ui-json>"
            if (case.raw["expect_error"] != null) {
                DirectJsonConformance.assertRefused(case.raw["expect_error"] as JsonObject) {
                    processor.parseResponse(response)
                }
            } else {
                val messages =
                    processor.parseResponse(response).filterIsInstance<A2uiPart>().flatMap {
                        it.a2ui
                    }
                assertEquals(DirectJsonConformance.messages(case.raw["expect"]), messages)
            }
        }

    /** Holds `expect_contains`, `expect_absent` and the round trip of a `decompile` case. */
    private fun decompile(case: AgentCase) {
        val messages = DirectJsonConformance.messages(case.raw["messages"])
        val parser = DirectJsonConformance.parser(case)
        val output = parser.decompile(messages)
        DirectJsonConformance.assertContains(case, output)
        CatalogConformance.names(case.raw["expect_absent"]).forEach {
            assertFalse(it in output, "$it is in $output")
        }
        if (DirectJsonConformance.roundTrips(case)) assertEquals(messages, parser.compile(output))
    }

    /**
     * Holds a `create_format` case that expects a `CatalogError`. `DirectJsonFormatFactory` binds
     * what it is given; the entry that refuses two catalogs with one id is the processor (RFC-0008
     * §4.6), as for `compile`.
     */
    private fun createFormat(case: AgentCase, args: JsonObject) {
        assertEquals(
            "CatalogError",
            CatalogConformance.text(case.raw["expect_error"] as JsonObject, "category"),
        )
        assertFailsWith<A2uiCatalogException> {
            A2uiRequestProcessor(
                FacadeConformance.registrations(args).map { it.transformedCatalog }
            )
        }
    }
}
