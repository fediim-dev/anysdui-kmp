package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.runtime.conformance.ConformanceSuite
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #709: a component id is read through `componentIdOf` only. This scans the runtime and validation
 * main sources for any other raw read of a component's `id` as a primitive.
 */
class ComponentIdReadGuardTest {

    private val rawRead =
        Regex("""(\["id"]|\.(get|getValue)\("id"\))\s*(as\?\s*JsonPrimitive|\??\.jsonPrimitive)""")

    /** 1-based lines of the raw component-id reads in [text]; `\s` spans newlines. */
    private fun rawComponentIdReads(text: String): List<Int> =
        rawRead
            .findAll(text)
            .map { text.substring(0, it.range.first).count { c -> c == '\n' } + 1 }
            .toList()

    private val mainFiles: List<File> =
        listOf("anysdui-runtime/src", "anysdui-validation/src")
            .flatMap {
                File(ConformanceSuite.repoRoot, it)
                    .listFiles { file -> file.isDirectory && file.name.endsWith("Main") }!!
                    .toList()
            }
            .flatMap { dir -> dir.walk().filter { it.isFile && it.extension == "kt" } }

    @Test
    fun noMainSourceReadsAComponentIdOutsideTheHelper() {
        assertTrue(mainFiles.size >= 80, "scanned ${mainFiles.size} files")
        for (name in listOf("SurfaceState.kt", "SurfaceHost.kt", "ComponentIntegrity.kt")) {
            assertTrue(mainFiles.any { it.name == name }, "$name was not scanned")
        }
        val allowedCounts =
            mapOf("ComponentId.kt" to 1, "FunctionRegistry.kt" to 3, "LazyTemplateRows.kt" to 1)
        val offenders = mutableListOf<String>()
        for (file in mainFiles) {
            val lines = rawComponentIdReads(file.readText())
            val allowed = allowedCounts[file.name]
            if (allowed != null) {
                assertEquals(allowed, lines.size, "raw id reads in ${file.name}")
            } else {
                lines.forEach { offenders += "${file.relativeTo(ConformanceSuite.repoRoot)}:$it" }
            }
        }
        assertTrue(offenders.isEmpty(), "raw component id reads, use componentIdOf: $offenders")
    }

    @Test
    fun theScanHitsEveryShapeOfARawRead() {
        assertEquals(listOf(1), rawComponentIdReads("""(c["id"] as? JsonPrimitive)?.content"""))
        assertEquals(listOf(1), rawComponentIdReads("""c.get("id") as? JsonPrimitive"""))
        assertEquals(listOf(1), rawComponentIdReads("""c.getValue("id") as? JsonPrimitive"""))
        assertEquals(listOf(1), rawComponentIdReads("""c["id"]?.jsonPrimitive?.content"""))
        assertEquals(listOf(1), rawComponentIdReads("""c["id"].jsonPrimitive"""))
        assertEquals(listOf(2), rawComponentIdReads("x\n(c[\"id\"]\n    as? JsonPrimitive)"))
    }

    @Test
    fun theScanIgnoresOtherReads() {
        assertEquals(emptyList(), rawComponentIdReads("componentIdOf(c)"))
        assertEquals(emptyList(), rawComponentIdReads("""args["componentId"] as? JsonPrimitive"""))
        assertEquals(emptyList(), rawComponentIdReads("""c["idx"] as? JsonPrimitive"""))
    }
}
