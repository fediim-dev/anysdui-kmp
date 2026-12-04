package com.acme.chat.agent

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Every fenced block of the tutorial is copied verbatim from a source file of the sample. */
class TutorialSnippetsTest {
    private val tutorial = File(systemProperty("acme.tutorial"))
    private val sample = File(systemProperty("acme.sample"))
    private val lines = tutorial.readLines()
    private val sourceExtensions = setOf("kt", "kts", "md", "xml", "properties")

    private class Block(val marker: String?, val text: String, val line: Int)

    private fun blocks(): List<Block> {
        val found = mutableListOf<Block>()
        var index = 0
        while (index < lines.size) {
            if (lines[index].trimStart().startsWith("```")) {
                val marker =
                    lines
                        .take(index)
                        .lastOrNull { it.isNotBlank() }
                        ?.let { Regex("""<!-- source: (.+?) -->""").matchEntire(it.trim()) }
                        ?.groupValues
                        ?.get(1)
                val start = index
                val body = mutableListOf<String>()
                index++
                while (!lines[index].trimStart().startsWith("```")) body += lines[index++]
                found += Block(marker, body.joinToString("\n"), start + 1)
            }
            index++
        }
        return found
    }

    @Test
    fun everyFencedBlockNamesAnExistingSourceAndIsContainedInIt() {
        val blocks = blocks()
        assertTrue(blocks.isNotEmpty(), "the tutorial has no code blocks")
        for (block in blocks) {
            val where = "${tutorial.name}:${block.line}"
            val path =
                block.marker ?: error("$where: no <!-- source: ... --> marker before the block")
            val source = File(sample, path)
            assertTrue(source.extension in sourceExtensions, "$where: $path is not a source file")
            assertTrue(source.isFile, "$where: $path does not exist under samples/brand-chatbot")
            assertTrue(
                block.text in source.readText(),
                "$where: the block is not verbatim in $path",
            )
        }
    }

    @Test
    fun headingsFollowTheIssuesSteps() {
        val headings = lines.filter { it.startsWith("#") }.map { it.lowercase() }
        val steps =
            listOf(
                "prerequisites",
                "chat subset",
                "design-system module",
                "annotate",
                "brand theme",
                "catalog instructions",
                "copy the catalog",
                "agent",
                "chat app",
                "run and test",
                "troubleshooting",
                "next steps",
            )
        var from = 0
        for (step in steps) {
            val found = headings.drop(from).indexOfFirst { step in it }
            assertTrue(found >= 0, "no heading for '$step' after heading number $from")
            from += found + 1
        }
    }
}
