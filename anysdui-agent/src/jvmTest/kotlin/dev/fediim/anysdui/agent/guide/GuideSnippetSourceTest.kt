package dev.fediim.anysdui.agent.guide

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Ties the guide's Kotlin to code that is compiled and run: every block must be in one of the
 * snippet files.
 */
class GuideSnippetSourceTest {
    private companion object {
        /** A block must be whole in one of these; the second is compiled by `anysdui-agent-a2a`. */
        val SNIPPET_FILES =
            listOf(
                "anysdui-agent/src/commonTest/kotlin/dev/fediim/anysdui/agent/guide/GuideSnippets.kt",
                "anysdui-agent-a2a/src/commonTest/kotlin/dev/fediim/anysdui/agent/a2a/A2aGuideSnippet.kt",
            )
    }

    private fun lines(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    @Test
    fun everyKotlinBlockOfTheGuideIsInTheCompiledSnippets() {
        val guide = File(AgentConformanceSuite.repoRoot, "docs/agent-sdk/index.md").readText()
        val compiled = SNIPPET_FILES.map {
            lines(File(AgentConformanceSuite.repoRoot, it).readText())
        }
        for (other in listOf("```kt\n", "```kotlin \n", "```Kotlin")) {
            assertFalse(
                other in guide,
                "fence Kotlin blocks as ```kotlin and a line break so that this test sees them",
            )
        }
        val blocks = guide.split("```kotlin\n").drop(1).map { lines(it.substringBefore("```")) }
        assertTrue(blocks.size >= 3, "the guide has ${blocks.size} Kotlin blocks")
        for (block in blocks) {
            assertTrue(block.isNotEmpty(), "an empty Kotlin block")
            val found = compiled.any { file ->
                file.indices.any { start ->
                    file.subList(start, file.size).take(block.size) == block
                }
            }
            assertTrue(
                found,
                "in no snippet file as contiguous lines:\n" + block.joinToString("\n"),
            )
        }
    }
}
