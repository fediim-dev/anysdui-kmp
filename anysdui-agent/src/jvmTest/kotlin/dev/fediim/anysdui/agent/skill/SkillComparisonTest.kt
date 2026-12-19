package dev.fediim.anysdui.agent.skill

import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * The skill for AnySDUI's compose-foundation catalog next to the one
 * `tools/catalog-skills/generate.py` wrote to `contract/skills/`. The two differ by design (text
 * signatures against embedded JSON schemas); this pins what can be pinned and prints the figures
 * the comparison on issue 819 quotes.
 */
class SkillComparisonTest {
    private fun file(path: String) = File(AgentConformanceSuite.repoRoot, path)

    private fun document(path: String) =
        Json.parseToJsonElement(file(path).readText()) as JsonObject

    @Test
    fun theComposeFoundationSkillNamesEveryComponentAndIsSmallerThanTheSchemaSkill() {
        val catalog =
            InMemoryCatalogProvider(document("contract/catalogs/compose-foundation-catalog.json"))
                .load()
        val skills =
            SkillGenerator(
                    listOf(catalog),
                    referencedDocuments =
                        mapOf("common_types.json" to document("contract/a2ui/common_types.json")),
                )
                .generate()
        assertEquals(setOf("a2ui-core/SKILL.md", "a2ui-basic/SKILL.md"), skills.keys)
        val skill = skills.getValue("a2ui-basic/SKILL.md")
        assertTrue(catalog.components.isNotEmpty())
        for (name in catalog.components.keys) assertTrue(
            "\n$name: " in skill || "\n$name\n" in skill,
            "no $name",
        )
        val existing = file("contract/skills/a2ui-compose-foundation/SKILL.md").readText()
        println(
            "compose-foundation: ${catalog.components.size} components, ${catalog.functions.size} functions; " +
                "generated ${skill.length} chars, core ${skills.getValue("a2ui-core/SKILL.md").length} chars; " +
                "contract/skills ${existing.length} chars"
        )
        assertTrue(skill.length < existing.length)
    }

    @Test
    fun theContractCoreSkillCarriesTheKotlinChecklistAndTheLintCommand() {
        val core = file("contract/skills/a2ui-core/SKILL.md").readText()
        assertTrue(LINT_CHECKLIST in core, "the Python checklist differs from LINT_CHECKLIST")
        assertTrue(":anysdui-agent:lintA2ui" in core)
    }
}
