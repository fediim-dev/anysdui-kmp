package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * RFC-0008 §10.2 row 12: the SDK logs nothing; errors leave only as sanitised return values and
 * exceptions.
 */
class ValidationSourceTest {
    @Test
    fun theValidationSourcesWriteNoLog() {
        val directory =
            File(
                AgentConformanceSuite.repoRoot,
                "anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation",
            )
        val sources = directory.listFiles { file -> file.extension == "kt" }.orEmpty()
        assertTrue(sources.size >= 2, "expected the validator and the repair hints in $directory")
        for (source in sources) {
            val text = source.readText()
            for (call in listOf("println(", "print(", "Logger", "System.", "SduiDiagnostics")) {
                assertTrue(call !in text, "${source.name} uses $call")
            }
        }
    }

    @Test
    fun theCanonicalizerRunsOnlyWhenCalledAndNeverParsesAString() {
        val root = File(AgentConformanceSuite.repoRoot, "anysdui-agent/src")
        val callers =
            root
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" && "Main" in it.relativeTo(root).path }
                .filter { "AstCanonicalizer" in it.readText() }
                .map { it.name }
                .toSet()
        assertEquals(setOf("AstCanonicalizer.kt", "LintCli.kt"), callers)
        val canonicalizer = root.walkTopDown().first { it.name == "AstCanonicalizer.kt" }.readText()
        for (call in listOf("parseToJsonElement", "decodeFromString", "Json.")) {
            assertTrue(call !in canonicalizer, "AstCanonicalizer.kt uses $call")
        }
    }
}
