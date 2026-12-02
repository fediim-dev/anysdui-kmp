package dev.fediim.anysdui.agent.skill

import java.io.File
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.createTempDirectory
import kotlin.io.path.isSymbolicLink
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SkillExportTest {
    private val root: File = createTempDirectory("skill-export-test").toFile().canonicalFile
    private val out = File(root, "out")

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun write(path: String, text: String = "old", base: File = out): File =
        File(base, path).apply {
            parentFile.mkdirs()
            writeText(text)
        }

    private fun link(at: File, target: File) {
        at.parentFile.mkdirs()
        at.toPath().createSymbolicLinkPointingTo(target.toPath())
    }

    private fun isLink(file: File): Boolean = file.toPath().isSymbolicLink()

    private fun nul(): Char = 0.toChar()

    @Test
    fun badKeysAreRefusedNamingTheKeyAndNothingIsTouched() {
        val bad =
            listOf(
                "../x/SKILL.md",
                "a/../b/SKILL.md",
                "./a/SKILL.md",
                "a//SKILL.md",
                "/abs/SKILL.md",
                "",
                "a\\..\\b.md",
                "C:x.md",
                "nul${nul()}x/SKILL.md",
            )
        for (key in bad) {
            val stale = write("good/stale.txt")
            val rootNote = write("root_note.txt")
            val failure =
                assertFailsWith<IllegalArgumentException>(key) {
                    exportSkills(linkedMapOf("good/SKILL.md" to "x", key to "y"), out)
                }
            val shown = key.filter { it != nul() }
            assertTrue(shown in failure.message.orEmpty(), "message names '$shown'")
            assertTrue(stale.exists() && rootNote.exists(), key)
            assertFalse(File(out, "good/SKILL.md").exists(), key)
        }
    }

    @Test
    fun generatedSkillsReadBackEqual() {
        val skills = SkillGenerator(listOf(named("catalogs/basic/v1/catalog.json"))).generate()
        assertEquals(skills, exportSkills(skills, out))
        for ((key, text) in skills) assertEquals(text, File(out, key).readText())
    }

    @Test
    fun allWipesRunBeforeAnyWrite() {
        write("a/stale.txt")
        exportSkills(linkedMapOf("a/SKILL.md" to "s", "a/notes.md" to "n"), out)
        assertTrue(File(out, "a/SKILL.md").exists() && File(out, "a/notes.md").exists())
        assertFalse(File(out, "a/stale.txt").exists())
    }

    @Test
    fun nestedSkillDirectoriesBothExist() {
        exportSkills(linkedMapOf("a/SKILL.md" to "s", "a/b/SKILL.md" to "t"), out)
        assertTrue(File(out, "a/SKILL.md").exists() && File(out, "a/b/SKILL.md").exists())
    }

    @Test
    fun anAbsentOutputDirectoryIsCreated() {
        exportSkills(mapOf("a/SKILL.md" to "s"), File(root, "new/deep"))
        assertTrue(File(root, "new/deep/a/SKILL.md").exists())
    }

    @Test
    fun anOutputDirectoryBehindAnAncestorLinkIsNotWiped() {
        val alias = File(root, "alias")
        link(alias, root)
        write("root_note.txt")
        write("other-skill/SKILL.md")
        exportSkills(mapOf("FLAT.md" to "flat"), File(alias, "out"))
        assertEquals("flat", File(out, "FLAT.md").readText())
        assertTrue(
            File(out, "root_note.txt").exists() && File(out, "other-skill/SKILL.md").exists()
        )
        assertTrue(isLink(alias))
    }

    @Test
    fun aLinkedAncestorOutsideTheOutputDirectoryIsRefused() {
        val outside = File(root, "outside").apply { mkdirs() }
        val keep = write("keep.txt", base = outside)
        link(File(out, "src"), outside)
        assertFailsWith<IllegalArgumentException> {
            exportSkills(mapOf("src/skills/nested/SKILL.md" to "s"), out)
        }
        assertEquals(listOf("keep.txt"), outside.list()!!.toList())
        assertEquals("old", keep.readText())
    }

    @Test
    fun aSkillDirectoryThatIsALinkIsUnlinkedNotFollowed() {
        val outside = File(root, "outside").apply { mkdirs() }
        val keep = write("keep.txt", base = outside)
        link(File(out, "a"), outside)
        exportSkills(mapOf("a/SKILL.md" to "s"), out)
        assertFalse(isLink(File(out, "a")))
        assertTrue(File(out, "a/SKILL.md").exists())
        assertTrue(keep.exists())
        assertFalse(File(outside, "SKILL.md").exists())
    }

    @Test
    fun aFileAtTheSkillDirectoryPathIsReplacedByADirectory() {
        write("a")
        exportSkills(mapOf("a/SKILL.md" to "s"), out)
        assertTrue(File(out, "a").isDirectory && File(out, "a/SKILL.md").exists())
    }

    @Test
    fun aLinkInsideAStaleSkillDirectoryIsRemovedAndItsTargetKept() {
        val outside = File(root, "outside").apply { mkdirs() }
        val keep = write("keep.txt", base = outside)
        link(File(out, "a/escape"), outside)
        exportSkills(mapOf("a/SKILL.md" to "s"), out)
        assertFalse(File(out, "a/escape").exists())
        assertEquals("old", keep.readText())
    }

    @Test
    fun aLinkAtAFilePathIsReplacedAndTheTargetUnchanged() {
        val target = write("target.txt", base = File(root, "outside"))
        link(File(out, "FLAT.md"), target)
        exportSkills(mapOf("FLAT.md" to "new"), out)
        assertFalse(isLink(File(out, "FLAT.md")))
        assertEquals("new", File(out, "FLAT.md").readText())
        assertEquals("old", target.readText())
    }

    @Test
    fun aDanglingLinkAtAFilePathIsReplacedNotFollowed() {
        val outside = File(root, "outside").apply { mkdirs() }
        link(File(out, "FLAT.md"), File(outside, "new.md"))
        exportSkills(mapOf("FLAT.md" to "new"), out)
        assertFalse(isLink(File(out, "FLAT.md")))
        assertEquals("new", File(out, "FLAT.md").readText())
        assertFalse(File(outside, "new.md").exists())
    }

    @Test
    fun aDanglingLinkAtTheSkillDirectoryPathIsReplacedByADirectory() {
        link(File(out, "a"), File(root, "outside/gone"))
        exportSkills(mapOf("a/SKILL.md" to "s"), out)
        assertFalse(isLink(File(out, "a")))
        assertEquals("s", File(out, "a/SKILL.md").readText())
        assertFalse(File(root, "outside").exists())
    }

    /** On a case-insensitive filesystem a key whose case differs from the disk fails loudly. */
    @Test
    fun aKeyWhoseCaseDiffersFromTheDiskIsNotLeftStaleSilently() {
        write("a/stale.txt")
        if (!File(out, "A").exists()) return // case-sensitive filesystem: `A` is another directory
        assertFailsWith<java.io.IOException> { exportSkills(mapOf("A/SKILL.md" to "new"), out) }
        assertTrue(File(out, "a/stale.txt").exists())
    }
}
