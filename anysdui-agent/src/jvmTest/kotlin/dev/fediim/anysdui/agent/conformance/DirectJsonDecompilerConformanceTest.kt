package dev.fediim.anysdui.agent.conformance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Upstream `direct_json/decompiler.yaml` against `DirectJsonParser.decompile`. */
class DirectJsonDecompilerConformanceTest {
    @Test
    fun directJsonDecompilerSuite() =
        CatalogConformance.runSuite(
            "direct_json/decompiler",
            mapOf(
                "top" to
                    setOf(
                        "action",
                        "args",
                        "expect_contains",
                        "expect_round_trip",
                        "messages",
                        "name",
                    ),
                "args" to setOf("catalog", "catalogs", "format"),
            ),
        ) { case ->
            assertEquals("decompile", case.action)
            val messages = DirectJsonConformance.messages(case.raw["messages"])
            val output = DirectJsonConformance.parser(case).decompile(messages)
            DirectJsonConformance.assertContains(case, output)
            // Every case of this suite states the round trip; one that did not would have nothing
            // else asserted.
            assertTrue(DirectJsonConformance.roundTrips(case))
            assertEquals(messages, DirectJsonConformance.parser(case).compile(output))
        }
}
