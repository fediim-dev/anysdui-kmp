package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.agent.AgentLimits
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileSystemCatalogProviderTest {
    private val valid =
        """{"catalogId": "file/catalog", "protocolVersion": "1.0", "components": {"Text": {"type": "object"}}}"""

    private fun file(text: String): String =
        File.createTempFile("catalog", ".json")
            .apply {
                deleteOnExit()
                writeText(text)
            }
            .path

    private fun refused(path: String, limits: AgentLimits = AgentLimits()): A2uiCatalogException =
        assertFailsWith<A2uiCatalogException> {
            FileSystemCatalogProvider(path, limits = limits).load()
        }

    @Test
    fun loadsACatalogFile() {
        val catalog = FileSystemCatalogProvider(file(valid)).load()
        assertEquals("file/catalog", catalog.catalogId)
        assertEquals(setOf("Text"), catalog.components.keys)
    }

    @Test
    fun statedIdAndVersionAreAssertions() {
        FileSystemCatalogProvider(file(valid), "1.0", "file/catalog").load()
        assertFailsWith<A2uiCatalogException> {
            FileSystemCatalogProvider(file(valid), catalogId = "other").load()
        }
        assertFailsWith<A2uiCatalogException> {
            FileSystemCatalogProvider(file(valid), protocolVersion = "v0.9").load()
        }
    }

    @Test
    fun refusesAMissingFileWithoutACauseOrALongPath() {
        val path =
            File(
                    System.getProperty("java.io.tmpdir"),
                    "a" + Char(0x202E) + "b".repeat(200) + ".json",
                )
                .path
        val refusal = refused(path)
        assertEquals(null, refusal.cause)
        assertTrue(refusal.message.orEmpty().length < 150, refusal.message)
        assertFalse(Char(0x202E) in refusal.message.orEmpty())
    }

    @Test
    fun refusesAPathThatIsNotARegularFile() {
        refused(System.getProperty("java.io.tmpdir"))
    }

    @Test
    fun refusesTextThatIsNotStrictJson() {
        refused(file("{ not json"))
        refused(file("""{"catalogId": "a", /* note */ "protocolVersion": "1.0"}"""))
        refused(file("""{catalogId: "a", protocolVersion: "1.0"}"""))
    }

    @Test
    fun refusesARootThatIsNotAnObject() {
        refused(file("[]"))
    }

    @Test
    fun refusesAFileOverTheLengthLimit() {
        FileSystemCatalogProvider(
                file(valid),
                limits = AgentLimits(maxCatalogFileChars = valid.length),
            )
            .load()
        refused(file(valid), AgentLimits(maxCatalogFileChars = valid.length - 1))
        // Longer than one read buffer, so the limit is checked while reading, not only at the end.
        refused(file(valid + " ".repeat(100_000)), AgentLimits(maxCatalogFileChars = 20_000))
    }

    @Test
    fun refusesTextOverTheDepthLimit() {
        FileSystemCatalogProvider(file(valid), limits = AgentLimits(maxJsonDepth = 3)).load()
        refused(file(valid), AgentLimits(maxJsonDepth = 2))
    }
}
