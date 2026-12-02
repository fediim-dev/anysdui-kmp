package dev.fediim.anysdui.a2a.codefirst

import dev.fediim.anysdui.contract.A2uiSchemas
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #1447: the manual-catalog guide exists, is in the nav, is linked from the KSP guides, and every
 * Kotlin block of it is whole in a compiled snippet file.
 */
class ManualCatalogGuideTest {
    private val root = A2uiSchemas.repoRoot

    private val snippetFiles =
        listOf(
            "anysdui-a2a/src/jvmTest/kotlin/dev/fediim/anysdui/a2a/codefirst/ManualCatalogGuideSnippets.kt",
            "anysdui-agent/src/commonTest/kotlin/dev/fediim/anysdui/agent/guide/ManualCatalogAgentSnippet.kt",
        )

    private fun lines(text: String) = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    @Test
    fun guideIsInTheNavAndLinkedFromTheKspGuides() {
        assertTrue(File(root, "docs/guides/catalog/manual-catalog.md").isFile)
        assertTrue("guides/catalog/manual-catalog.md" in File(root, "mkdocs.yml").readText())
        for (guide in listOf("annotate-components.md", "generate-catalog.md")) {
            assertTrue(
                "manual-catalog.md" in File(root, "docs/guides/catalog/$guide").readText(),
                guide,
            )
        }
    }

    @Test
    fun everyKotlinBlockIsInTheCompiledSnippets() {
        val guide = File(root, "docs/guides/catalog/manual-catalog.md").readText()
        val compiled = snippetFiles.map { lines(File(root, it).readText()) }
        for (other in listOf("```kt\n", "```kotlin \n", "```Kotlin")) {
            assertFalse(other in guide, "fence Kotlin blocks as ```kotlin and a line break")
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
