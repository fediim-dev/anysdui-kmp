package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every example payload of the catalogs in `contract/catalogs/` compiles and survives
 * `compile(decompile(m))`.
 */
class DirectJsonExamplesRoundTripTest {
    @Test
    fun everyCatalogExampleRoundTrips() {
        val examples =
            File(AgentConformanceSuite.repoRoot, "contract/catalogs")
                .listFiles()
                .orEmpty()
                .flatMap {
                    File(it, "examples")
                        .listFiles { file -> file.extension == "json" }
                        .orEmpty()
                        .toList()
                }
                .sortedBy { it.path }
        assertTrue(examples.size >= 21, "found ${examples.size} example files")
        for (example in examples) {
            val messages = DirectJsonParser(emptyList()).compile(example.readText())
            assertTrue(messages.isNotEmpty(), example.path)
            val parser = DirectJsonParser(emptyList())
            assertEquals(messages, parser.compile(parser.decompile(messages)), example.path)
        }
    }
}
