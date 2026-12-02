package dev.fediim.anysdui.agent.design

import dev.fediim.anysdui.agent.cli.runLint
import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.protocol.AnysduiPlatform
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class BuiltInDesignGuidesTest {
    private val root = File(AgentConformanceSuite.repoRoot, "contract/design-guides")

    // A directory of contract/design-guides/ needs a row here.
    private val bundles =
        mapOf(
            "core" to listOf("compose-material3"),
            "android" to listOf("compose-material3"),
            "desktop" to listOf("compose-material3"),
            "ios" to listOf("compose-cupertino", "compose-material3"),
            "web" to listOf("compose-material3"),
        )

    private fun guideDirectories() =
        root.listFiles { file -> File(file, "SKILL.md").isFile }.orEmpty().sortedBy { it.name }

    @Test
    fun builtInHoldsExactlyTheGuidesOfTheContractDirectory() {
        val set = builtInDesignGuides()
        val names = guideDirectories().map { it.name }
        assertEquals(
            names.sorted(),
            (listOf("core") + set.overlays.keys.map { it.wireValue }).sorted(),
        )
        assertEquals(File(root, "core/SKILL.md").readText(), set.core)
        for ((platform, text) in set.overlays) {
            assertEquals(File(root, "${platform.wireValue}/SKILL.md").readText(), text)
        }
        assertEquals(true, AnysduiPlatform.entries.any { it in set.overlays })
    }

    @Test
    fun everyGuideExampleLintsClean() {
        for (dir in guideDirectories()) {
            val names =
                assertNotNull(
                    bundles[dir.name],
                    "Add a bundle row for design guide '${dir.name}' to BuiltInDesignGuidesTest.",
                )
            val markdown = File(dir, "SKILL.md").readText()
            val blocks =
                Regex("```json\\n(.*?)\\n```", RegexOption.DOT_MATCHES_ALL)
                    .findAll(markdown)
                    .toList()
            assertEquals(1, blocks.size, "${dir.name} has one json block")
            val candidate =
                File.createTempFile("guide-${dir.name}", ".json").apply {
                    deleteOnExit()
                    writeText(blocks.single().groupValues[1])
                }
            val out = StringBuilder()
            val err = StringBuilder()
            val code =
                runLint(
                    listOf(candidate.path) +
                        names.map {
                            File(
                                    AgentConformanceSuite.repoRoot,
                                    "contract/catalogs/$it-catalog.bundle.json",
                                )
                                .path
                        },
                    out,
                    err,
                )
            assertEquals(0, code, "${dir.name}: $err")
        }
    }
}
