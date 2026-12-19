package dev.fediim.anysdui.agent.composite

import dev.fediim.anysdui.agent.AgentLimits
import java.io.File
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompositeLoaderTest {

    private fun tempDir(vararg files: Pair<String, String>): File =
        createTempDirectory("composites-test").toFile().also { root ->
            root.deleteOnExit()
            for ((name, content) in files) {
                File(root, name).apply { parentFile.mkdirs() }.writeText(content)
            }
        }

    private fun envelope(vararg compositesJson: String, version: Int = 1): String =
        """{"version":$version,"catalogId":"urn:anysdui:test:1.0","composites":[${compositesJson.joinToString(",")}]}"""

    private fun leafDef(name: String): String =
        """{"name":"$name","properties":[{"name":"t","type":"TEXT","default":"ok"}],"root":{"component":"M3Text","text":{"${'$'}prop":"t"}}}"""

    private fun wrapperDef(name: String, target: String): String =
        """{"name":"$name","root":{"composite":"$target"}}"""

    @Test
    fun loadsSingleCompositeFileAndEnforcesFileBounds() {
        val dir = tempDir("m3.composites.json" to envelope(leafDef("Badge")))
        val file = File(dir, "m3.composites.json")
        val registry = loadCompositeFile(file)
        assertTrue("Badge" in registry.definitions)

        // Missing file and directory refused with no cause.
        val missingEx =
            assertFailsWith<CompositeLoadException> {
                loadCompositeFile(File(dir, "missing.composites.json"))
            }
        assertNull(missingEx.cause)
        assertFailsWith<CompositeLoadException> { loadCompositeFile(dir) }

        // Bounded read refuses over-sized file (larger than 8KB read buffer).
        val bigFile =
            File(dir, "big.composites.json").apply {
                writeText(envelope(leafDef("Big")) + " ".repeat(20_000))
            }
        assertFailsWith<CompositeLoadException> {
            loadCompositeFile(bigFile, limits = AgentLimits(maxCatalogFileChars = 10_000))
        }

        // JSON depth limit enforced.
        assertFailsWith<CompositeLoadException> {
            loadCompositeFile(file, limits = AgentLimits(maxJsonDepth = 2))
        }
    }

    @Test
    fun loadsForSlugAndBlocksTraversalOrSymlinkEscape() {
        val dir =
            tempDir(
                "material3.composites.json" to envelope(leafDef("M3Badge")),
                "my-cat_1.0.composites.json" to envelope(leafDef("Custom")),
            )
        val outside = tempDir("secret.composites.json" to envelope(leafDef("Secret")))

        assertTrue("M3Badge" in loadCompositesForSlug(dir, "material3").definitions)
        assertTrue("Custom" in loadCompositesForSlug(dir, "my-cat_1.0").definitions)

        for (badSlug in listOf("", "../secret", "a/b", ".hidden", "BadSlug", "a".repeat(65))) {
            assertFailsWith<CompositeLoadException>(badSlug) { loadCompositesForSlug(dir, badSlug) }
        }
        assertFailsWith<CompositeLoadException> { loadCompositesForSlug(dir, "missing") }
        assertFailsWith<CompositeLoadException> {
            loadCompositesForSlug(File(dir, "material3.composites.json"), "material3")
        }

        val link = File(dir, "escape.composites.json")
        link.toPath().createSymbolicLinkPointingTo(File(outside, "secret.composites.json").toPath())
        assertFailsWith<CompositeLoadException> { loadCompositesForSlug(dir, "escape") }
    }

    @Test
    fun loadsDirectoryMergingCrossFileReferencesAndRefusingViolations() {
        val mergedDir =
            tempDir(
                "a.composites.json" to envelope(wrapperDef("Outer", "Inner")),
                "b.composites.json" to envelope(leafDef("Inner")),
                "README.md" to "ignored",
                "other.json" to "{not composites}",
            )
        val merged = loadCompositesDirectory(mergedDir)
        assertEquals(setOf("Outer", "Inner"), merged.definitions.keys)

        // Empty directory returns empty registry.
        assertTrue(loadCompositesDirectory(tempDir("notes.txt" to "hi")).definitions.isEmpty())

        // Duplicate composite names across files refused.
        val dupDir =
            tempDir(
                "a.composites.json" to envelope(leafDef("Dup")),
                "b.composites.json" to envelope(leafDef("Dup")),
            )
        assertFailsWith<CompositeLoadException> { loadCompositesDirectory(dupDir) }

        // Cross-file cycle refused.
        val cycleDir =
            tempDir(
                "a.composites.json" to envelope(wrapperDef("A", "B")),
                "b.composites.json" to envelope(wrapperDef("B", "A")),
            )
        assertFailsWith<CompositeLoadException> { loadCompositesDirectory(cycleDir) }

        // Symlink escape inside directory refused.
        val outside = tempDir("secret.composites.json" to envelope(leafDef("Secret")))
        val symlinkDir = tempDir("a.composites.json" to envelope(leafDef("Local")))
        File(symlinkDir, "evil.composites.json")
            .toPath()
            .createSymbolicLinkPointingTo(File(outside, "secret.composites.json").toPath())
        assertFailsWith<CompositeLoadException> { loadCompositesDirectory(symlinkDir) }

        // Invalid JSON and undeclared prop types refused.
        assertFailsWith<CompositeLoadException> {
            loadCompositesDirectory(tempDir("bad.composites.json" to "{broken"))
        }
        val undeclaredProp =
            """{"name":"Bad","properties":[{"name":"x","type":"NOPE"}],"root":{"component":"M3Text"}}"""
        assertFailsWith<CompositeLoadException> {
            loadCompositesDirectory(tempDir("badprop.composites.json" to envelope(undeclaredProp)))
        }

        // File count / composite count cap enforced across files.
        val capDir =
            tempDir(
                "a.composites.json" to envelope(leafDef("C1"), leafDef("C2")),
                "b.composites.json" to envelope(leafDef("C3")),
            )
        assertFailsWith<CompositeLoadException> {
            loadCompositesDirectory(capDir, compositeLimits = CompositeLimits(maxComposites = 2))
        }
    }

    @Test
    fun loadsFromEnvWhenSetAndReturnsEmptyWhenUnsetOrBlank() {
        assertEquals(CompositeRegistry.EMPTY, loadCompositesFromEnv(env = { null }))
        assertEquals(CompositeRegistry.EMPTY, loadCompositesFromEnv(env = { "   " }))

        val dir = tempDir("a.composites.json" to envelope(leafDef("EnvBadge")))
        val loaded =
            loadCompositesFromEnv(
                env = { key -> if (key == AI_COMPOSITES_DIR_ENV) dir.path else null }
            )
        assertTrue("EnvBadge" in loaded.definitions)

        assertFailsWith<CompositeLoadException> {
            loadCompositesFromEnv(
                env = { key -> if (key == AI_COMPOSITES_DIR_ENV) File(dir, "nope").path else null }
            )
        }
    }
}
