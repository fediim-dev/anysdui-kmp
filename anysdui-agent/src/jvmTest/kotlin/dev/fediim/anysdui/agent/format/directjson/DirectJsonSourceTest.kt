package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * RFC-0008 §10.2 row 3: model output is never matched against a pattern. Fails when the parser's
 * sources start to use a regular expression or a library call that takes one.
 */
class DirectJsonSourceTest {
    private val forbidden =
        listOf(
            "Regex",
            "toRegex",
            ".matches(",
            ".split(",
            ".replace(",
            ".replaceFirst(",
            "Pattern.",
            "regex.Pattern",
        )

    /**
     * RFC-0008 §10.2 row 3: what the reader asks at the end of every call does no work that grows
     * with the block. A loop there costs nothing a counter sees, so the source is held to having
     * none.
     */
    @Test
    fun theHealableCheckHasNoLoop() {
        val source =
            File(
                    AgentConformanceSuite.repoRoot,
                    "anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/format/directjson/DirectJsonOpenBlock.kt",
                )
                .readText()
        val start = source.indexOf("fun canBeHealed(")
        val end = source.indexOf("fun healedLength(")
        assertTrue(
            start in 0 until end,
            "canBeHealed and mayBeUrl are expected in front of healedLength",
        )
        val body = source.substring(start, end)
        for (loop in
            listOf(
                "while (",
                "for (",
                ".forEach",
                ".indexOfFirst",
                ".indexOf(",
                ".count",
                ".all {",
                ".filter",
            )) {
            assertTrue(loop !in body, "canBeHealed or mayBeUrl uses $loop")
        }
    }

    @Test
    fun theParserSourcesUseNoPatternMatching() {
        val directory =
            File(
                AgentConformanceSuite.repoRoot,
                "anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/format/directjson",
            )
        val sources =
            directory
                .listFiles { file -> file.name.startsWith("DirectJson") && file.extension == "kt" }
                .orEmpty()
        assertTrue(
            sources.any { it.name == "DirectJsonParser.kt" },
            "DirectJsonParser.kt not found in $directory",
        )
        for (source in sources) {
            val text = source.readText()
            forbidden.forEach { assertTrue(it !in text, "${source.name} uses $it") }
        }
    }
}
