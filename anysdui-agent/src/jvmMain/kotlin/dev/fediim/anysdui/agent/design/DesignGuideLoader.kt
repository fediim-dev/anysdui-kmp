package dev.fediim.anysdui.agent.design

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.protocol.AnysduiPlatform
import java.io.File

/**
 * Reads a design guide set from [directory]: `core/SKILL.md` and, for each platform that has one,
 * `<wire value>/SKILL.md`. Other entries are ignored; files are read as UTF-8.
 *
 * [Invariant] A file longer than `3 * maxDesignGuideChars` bytes is refused before it is read, and
 * the character cap is applied by [DesignGuideSet].
 *
 * @throws IllegalArgumentException when `core/SKILL.md` is missing, or a file is too long.
 * @throws java.io.IOException when a file cannot be read.
 */
fun loadDesignGuides(directory: File, limits: AgentLimits = AgentLimits()): DesignGuideSet {
    val core = File(directory, "core/SKILL.md")
    require(core.isFile) { "Design guides need a core/SKILL.md file in the directory." }
    val overlays =
        AnysduiPlatform.entries
            .map { it to File(directory, "${it.wireValue}/SKILL.md") }
            .filter { it.second.isFile }
            .associate { (platform, file) -> platform to readGuide(file, limits) }
    return DesignGuideSet(readGuide(core, limits), overlays, limits)
}

/**
 * The guides shipped in the JVM artifact, built once and cached.
 *
 * [Invariant] Only JVM targets have it; other targets build a [DesignGuideSet] themselves.
 */
fun builtInDesignGuides(): DesignGuideSet = builtIn

private val builtIn: DesignGuideSet by lazy {
    fun resource(name: String): String? =
        DesignGuideSet::class
            .java
            .getResourceAsStream("/dev/fediim/anysdui/agent/design/guides/$name/SKILL.md")
            ?.use { it.readBytes().decodeToString() }
    DesignGuideSet(
        checkNotNull(resource("core")) { "The built-in core design guide is missing." },
        AnysduiPlatform.entries
            .mapNotNull { platform -> resource(platform.wireValue)?.let { platform to it } }
            .toMap(),
    )
}

private fun readGuide(file: File, limits: AgentLimits): String {
    require(file.length() <= 3L * limits.maxDesignGuideChars) {
        "Design guide file ${file.parentFile.name}/SKILL.md is longer than maxDesignGuideChars " +
            "(${limits.maxDesignGuideChars}) allows."
    }
    return file.readBytes().decodeToString()
}
