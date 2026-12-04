package dev.fediim.anysdui.agent.skill

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeEchoed
import java.io.File
import java.io.IOException

/**
 * Writes [skills] (relative filename to text, as [SkillGenerator.generate] returns) under
 * [outputDirectory], creating it when absent, and returns [skills].
 *
 * A key with a `/` has a skill directory, its text before the last `/`. That directory alone is
 * wiped first: never its ancestors, its siblings or [outputDirectory]. A flat key wipes nothing.
 * All wipes run before any write. A symbolic link or file at a skill directory's path is removed as
 * itself and never followed; so is a link at a file's path, a dangling one included.
 *
 * Refused before anything is removed or written: a key that is empty, absolute, holds `:`, `\` or a
 * control character, or has an empty, `.` or `..` segment; and a key whose skill directory sits
 * under a symbolic link that resolves outside [outputDirectory].
 *
 * @throws IllegalArgumentException for a refused key or location; nothing is removed or written,
 *   though [outputDirectory] may have been created.
 * @throws IOException when the filesystem fails or an entry cannot be deleted.
 */
fun exportSkills(skills: Map<String, String>, outputDirectory: File): Map<String, String> {
    // Phase 1: refuse bad keys before touching the disk.
    val maxChars = AgentLimits().maxEchoedValueChars
    for (key in skills.keys) {
        val bad =
            key.isEmpty() ||
                key.any { it == ':' || it == '\\' || it.isISOControl() } ||
                File(key).isAbsolute ||
                key.split('/').any { it.isEmpty() || it == "." || it == ".." }
        require(!bad) { "Refused skill filename '${sanitizeEchoed(key, maxChars)}'." }
    }
    // Phase 2: every path below is built from the canonical base.
    outputDirectory.mkdirs()
    val base = outputDirectory.canonicalFile
    if (!base.isDirectory)
        throw IOException("Not a directory: ${sanitizeEchoed(base.path, maxChars)}")
    val dirs =
        skills.keys.filter { '/' in it }.map { File(base, it.substringBeforeLast('/')) }.toSet()
    // Phase 3: the nearest existing ancestor of each skill directory's parent stays inside base.
    for (dir in dirs) {
        var ancestor: File? = dir.parentFile
        while (ancestor != null && !ancestor.exists()) ancestor = ancestor.parentFile
        val real = ancestor?.canonicalFile
        require(
            real != null && (real == base || real.path.startsWith(base.path + File.separator))
        ) {
            "Refused skill directory '${sanitizeEchoed(dir.path, maxChars)}': " +
                "it leaves the output directory."
        }
    }
    // Phase 4: wipe each skill directory.
    for (dir in dirs) removeEntry(File(dir.parentFile.canonicalFile, dir.name))
    // Phase 5: write.
    for ((key, text) in skills) {
        val file = File(base, key)
        file.parentFile.mkdirs()
        if (!(file.isDirectory && file.canonicalFile == file)) deleteChecked(file)
        file.writeText(text, Charsets.UTF_8)
    }
    return skills
}

/**
 * Removes [entry], whose parent is canonical; recurses only into a real directory.
 *
 * ponytail: recursion depth grows with directory depth, and a link swapped in between phase 3 and
 * phase 4 (TOCTOU) is not caught; the directory is the developer's own.
 */
private fun removeEntry(entry: File) {
    if (entry.isDirectory && entry.canonicalFile == entry) {
        entry.listFiles()?.forEach { removeEntry(it) }
    }
    deleteChecked(entry)
}

/**
 * `delete()` unlinks a link and never follows it; throws when the entry still exists or its name is
 * still listed after (a dangling link does not exist; on a case-insensitive filesystem a key whose
 * case differs from the directory on disk reaches it as a non-empty entry that cannot be deleted).
 */
private fun deleteChecked(entry: File) {
    if (
        !entry.delete() &&
            (entry.exists() || entry.parentFile?.list()?.contains(entry.name) == true)
    ) {
        throw IOException(
            "Cannot delete ${sanitizeEchoed(entry.path, AgentLimits().maxEchoedValueChars)}"
        )
    }
}
