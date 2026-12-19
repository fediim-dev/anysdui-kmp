package dev.fediim.anysdui.agent.skill

import dev.fediim.anysdui.agent.format.structureir.StructureIrFormatFactory
import dev.fediim.anysdui.agent.validation.basicCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StructureIrSkillTest {

    @Test
    fun structureIrSkillTeachesDirectivesAndCompileCliWhileDefaultDirectJsonStaysUnchanged() {
        val defaultSkills = SkillGenerator(listOf(basicCatalog)).generate()
        val repeatDefaultSkills = SkillGenerator(listOf(basicCatalog)).generate()
        assertEquals(defaultSkills, repeatDefaultSkills)

        val defaultCore = defaultSkills.getValue("a2ui-core/SKILL.md")
        assertTrue(LINT_CHECKLIST in defaultCore)
        assertFalse("compileA2ui" in defaultCore)

        val irSkills =
            SkillGenerator(
                    catalogs = listOf(basicCatalog),
                    inferenceFormatFactory = StructureIrFormatFactory(),
                )
                .generate()
        assertEquals(defaultSkills.keys, irSkills.keys)

        val irCore = irSkills.getValue("a2ui-core/SKILL.md")
        assertTrue("\$bind" in irCore, irCore)
        assertTrue("\$event" in irCore, irCore)
        assertTrue("\$role" in irCore, irCore)
        assertTrue("\$composite" in irCore, irCore)
        assertTrue("compileA2ui" in irCore, irCore)

        val irMonolithic =
            SkillGenerator(
                    catalogs = listOf(basicCatalog),
                    monolithic = true,
                    inferenceFormatFactory = StructureIrFormatFactory(),
                )
                .generate()
                .getValue("a2ui/SKILL.md")
        assertTrue("\$bind" in irMonolithic)
        assertTrue("compileA2ui" in irMonolithic)
    }
}
