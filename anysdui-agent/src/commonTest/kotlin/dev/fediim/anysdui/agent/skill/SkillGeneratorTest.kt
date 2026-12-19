package dev.fediim.anysdui.agent.skill

import dev.fediim.anysdui.agent.format.directjson.DirectJsonPromptGenerator
import dev.fediim.anysdui.agent.format.directjson.described
import dev.fediim.anysdui.agent.format.directjson.entry
import dev.fediim.anysdui.agent.format.directjson.occurrences
import dev.fediim.anysdui.agent.format.directjson.promptCatalog
import dev.fediim.anysdui.agent.format.directjson.refTo
import dev.fediim.anysdui.agent.format.tsx.TsxFormatFactory
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.agent.validation.BASIC
import dev.fediim.anysdui.agent.validation.CUSTOM
import dev.fediim.anysdui.agent.validation.basicCatalog
import dev.fediim.anysdui.agent.validation.chart
import dev.fediim.anysdui.agent.validation.component
import dev.fediim.anysdui.agent.validation.create
import dev.fediim.anysdui.agent.validation.customCatalog
import dev.fediim.anysdui.agent.validation.text
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal const val CORE_KEY = "a2ui-core/SKILL.md"

/**
 * A catalog with one component, [component], whose property refers to the type [type] of the same
 * catalog.
 */
internal fun named(
    id: String,
    component: String = "Widget",
    type: String = "Money",
    instructions: String? = null,
): RcCatalog =
    promptCatalog(
        components =
            mapOf(
                component to
                    entry(
                        mapOf(
                            "amount" to refTo("#/\$defs/$type"),
                            "label" to described("the label"),
                        )
                    )
            ),
        definitions = mapOf(type to buildJsonObject { put("type", "number") }),
        instructions = instructions,
        catalogId = id,
    )

class SkillGeneratorTest {
    private val two = listOf(basicCatalog, customCatalog)

    @Test
    fun modularSkillsAreTheCoreAndOnePerCatalogInOrder() {
        assertEquals(
            listOf(CORE_KEY, "a2ui-basic/SKILL.md", "a2ui-custom/SKILL.md"),
            SkillGenerator(two).generate().keys.toList(),
        )
        // The key set upstream's `test_express_skill_set` expects for its basic catalog; it depends
        // on no format.
        assertEquals(
            setOf(CORE_KEY, "a2ui-basic/SKILL.md"),
            SkillGenerator(listOf(named("catalogs/basic/v1/catalog.json"))).generate().keys,
        )
    }

    @Test
    fun theCoreSkillNamesTheTagsAndNoCatalog() {
        val core = SkillGenerator(two).generate().getValue(CORE_KEY)
        assertTrue("<a2ui-json>" in core && "updateComponents" in core)
        for (name in listOf("Chart", "Column", "Card", BASIC, CUSTOM, "<a2ui_schema>")) assertFalse(
            name in core,
            name,
        )
        assertTrue(core.endsWith("are in its a2ui-<name> skill.\n"))
    }

    @Test
    fun theCoreSkillCarriesTheLintChecklistBeforeThePointer() {
        val skills = SkillGenerator(two).generate()
        val core = skills.getValue(CORE_KEY)
        assertEquals(1, core.occurrences(LINT_CHECKLIST))
        assertTrue(core.indexOf(LINT_CHECKLIST) < core.indexOf("are in its a2ui-<name> skill."))
        for ((path, skill) in skills) if (path != CORE_KEY) {
            assertFalse(LINT_CHECKLIST in skill, path)
        }
        val monolithic = SkillGenerator(two, monolithic = true).generate().getValue("a2ui/SKILL.md")
        assertFalse("Before you return a payload" in monolithic)
    }

    @Test
    fun aCatalogSkillHoldsItsOwnComponentsAndTypesOnly() {
        val skills =
            SkillGenerator(
                    listOf(
                        named("acme/shop", "Price", "Money"),
                        named("acme/scale", "Gauge", "Weight"),
                    )
                )
                .generate()
        val shop = skills.getValue("a2ui-shop/SKILL.md")
        val scale = skills.getValue("a2ui-scale/SKILL.md")
        assertTrue("Price: " in shop && "- \"Money\": " in shop && "acme/shop" in shop)
        assertTrue("Gauge: " in scale && "- \"Weight\": " in scale)
        for (other in listOf("Gauge", "Weight", "acme/scale")) assertFalse(other in shop, other)
        for (other in listOf("Price", "Money", "acme/shop")) assertFalse(other in scale, other)
        assertTrue(shop.endsWith("</a2ui_schema>\n"))
    }

    @Test
    fun aFileStartsWithItsFrontMatter() {
        val skills = SkillGenerator(two).generate()
        assertTrue(
            skills
                .getValue(CORE_KEY)
                .startsWith(
                    "---\nname: a2ui-core\n" +
                        "description: Core A2UI protocol instructions and syntax rules for UI generation.\n---\n\nTo show"
                )
        )
        assertTrue(
            skills
                .getValue("a2ui-custom/SKILL.md")
                .startsWith(
                    "---\nname: a2ui-custom\ndescription: UI component catalog signatures for custom. " +
                        "Use when building custom user interface components.\n---\n\n<a2ui_schema>\nCatalog test/custom"
                )
        )
    }

    @Test
    fun anExampleGoesToTheCatalogItsSurfaceNamesElseToTheFirst() {
        val basicTurn = listOf(create("forBasic", text("root")))
        val customTurn =
            listOf(DeleteSurface("before"), create("forCustom", chart("root"), catalogId = CUSTOM))
        val noSurface = listOf(DeleteSurface("unnamed"))
        val skills = SkillGenerator(two, listOf(customTurn, basicTurn, noSurface)).generate()
        val basic = skills.getValue("a2ui-basic/SKILL.md")
        val custom = skills.getValue("a2ui-custom/SKILL.md")
        assertTrue("forBasic" in basic && "unnamed" in basic && "forCustom" !in basic)
        assertTrue("forCustom" in custom && "forBasic" !in custom && "unnamed" !in custom)
        assertTrue(basic.indexOf("forBasic") < basic.indexOf("unnamed"))
        assertEquals(2, basic.occurrences("<a2ui-json>"))
        assertFalse("Examples:" in skills.getValue(CORE_KEY))
        assertFalse("Examples:" in SkillGenerator(two).generate().getValue("a2ui-basic/SKILL.md"))
    }

    @Test
    fun theMonolithicSkillIsThePromptSnippetUnderOneFixedPath() {
        val turns = listOf(listOf(create("s1", text("root"))))
        val skills = SkillGenerator(two, turns, monolithic = true).generate()
        assertEquals(setOf("a2ui/SKILL.md"), skills.keys)
        assertEquals(
            "---\nname: a2ui\ndescription: Generates interactive user interface components for user requests.\n---\n\n" +
                DirectJsonPromptGenerator(two, turns).generate(),
            skills.getValue("a2ui/SKILL.md"),
        )
        // No id names a directory here, so an id the modular form refuses is accepted.
        assertEquals(
            setOf("a2ui/SKILL.md"),
            SkillGenerator(listOf(named("..")), monolithic = true).generate().keys,
        )
    }

    @Test
    fun twoCallsReturnEqualMaps() {
        val generator = SkillGenerator(two, listOf(listOf(create("s1", text("root")))))
        assertEquals(generator.generate(), generator.generate())
        assertEquals(
            generator.generate(),
            SkillGenerator(two, listOf(listOf(create("s1", text("root"))))).generate(),
        )
    }

    @Test
    fun cleanNamesFollowTheBlueprint() {
        val names =
            mapOf(
                "catalogs/basic/v1/catalog.json" to "basic",
                "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json" to "basic",
                "urn:anysdui:compose-material3:1.13.0" to "urn-anysdui-compose-material3-1.13.0",
                "C:\\catalogs\\Shop\\v2\\catalog.json" to "shop",
                "conformance/simplified" to "simplified",
                "acme/video.json" to "video",
                "acme/vendor.json" to "vendor",
                "shop/Catalog" to "shop",
            )
        for ((id, name) in names) assertEquals(name, skillSegment(id), id)
        assertNull(skillSegment("v2"))
        assertNull(skillSegment("catalog.json"))
    }

    @Test
    fun anExampleTheCatalogsRefuseIsRefused() {
        val unknown = listOf(create("s1", component("root", "NoSuchComponent")))
        assertFailsWith<A2uiValidationException> { SkillGenerator(two, listOf(unknown)) }
    }

    @Test
    fun referencedDocumentsReachTheCatalogText() {
        val commonTypes = buildJsonObject {
            putJsonObject("\$defs") { putJsonObject("DynamicString") { put("type", "string") } }
        }
        val without =
            SkillGenerator(listOf(basicCatalog), referencedDocuments = emptyMap())
                .generate()
                .getValue("a2ui-basic/SKILL.md")
        val with =
            SkillGenerator(
                    listOf(basicCatalog),
                    referencedDocuments = mapOf("common_types.json" to commonTypes),
                )
                .generate()
                .getValue("a2ui-basic/SKILL.md")
        assertTrue("DynamicString (external type)" in without)
        assertFalse("DynamicString (external type)" in with)
        assertTrue("- \"DynamicString\": " in with)
    }

    @Test
    fun theDefaultSkillResolvesTheProtocolsCommonTypes() {
        val skill = SkillGenerator(listOf(basicCatalog)).generate().getValue("a2ui-basic/SKILL.md")
        assertFalse("DynamicString (external type)" in skill)
        assertTrue("- \"DynamicString\": " in skill)
    }

    @Test
    fun tsxFormatSkillTeachesTsxCompileCliWhileDefaultDirectJsonStaysByteIdentical() {
        val defaultSkills = SkillGenerator(two).generate()
        val repeatDefaultSkills = SkillGenerator(two).generate()
        assertEquals(defaultSkills, repeatDefaultSkills)
        val defaultCore = defaultSkills.getValue(CORE_KEY)
        assertTrue(LINT_CHECKLIST in defaultCore)
        assertFalse("--format=tsx" in defaultCore)

        val tsxSkills =
            SkillGenerator(
                    catalogs = two,
                    inferenceFormatFactory = TsxFormatFactory(),
                )
                .generate()
        assertEquals(defaultSkills.keys, tsxSkills.keys)

        val tsxCore = tsxSkills.getValue(CORE_KEY)
        assertTrue("<a2ui-tsx>" in tsxCore, tsxCore)
        assertTrue("--format=tsx" in tsxCore, tsxCore)
        assertTrue("\$bind" in tsxCore, tsxCore)
        assertTrue("\$event" in tsxCore, tsxCore)

        val tsxMonolithic =
            SkillGenerator(
                    catalogs = two,
                    monolithic = true,
                    inferenceFormatFactory = TsxFormatFactory(),
                )
                .generate()
                .getValue("a2ui/SKILL.md")
        assertTrue("<a2ui-tsx>" in tsxMonolithic, tsxMonolithic)
        assertTrue("--format=tsx" in tsxMonolithic, tsxMonolithic)
    }
}
