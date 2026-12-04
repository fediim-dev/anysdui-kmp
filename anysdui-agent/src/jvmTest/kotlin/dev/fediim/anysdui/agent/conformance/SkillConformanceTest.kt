package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.format.directjson.DirectJsonPromptGenerator
import dev.fediim.anysdui.agent.skill.SkillGenerator
import dev.fediim.anysdui.agent.skill.exportSkills
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Upstream `skill.yaml`. The Direct JSON `monolithic_skill_equals_prompt_snippet` cases run against
 * `SkillGenerator`, and the Direct JSON `skill_set` case compares the generated skill filenames
 * with `expected_skills`, in order; every Express case is out of scope (RFC-0008 AD-12) and stays
 * in the known-failures list. The `export_to_directory` cases run against `exportSkills` in a
 * temporary directory ([exportCase]). A case the suite adds without an adapter fails.
 */
class SkillConformanceTest {
    @Test
    fun skillSuite() =
        CatalogConformance.runSuite(
            "skill",
            mapOf(
                "top" to
                    setOf(
                        "action",
                        "args",
                        "expect_error",
                        "expected_absent_files",
                        "expected_files",
                        "expected_skills",
                        "name",
                    ),
                "expect_error" to setOf("category"),
                "args" to
                    setOf("catalog", "catalogs", "format", "name", "pre_existing_files", "skills"),
            ),
        ) { case ->
            if (case.action == "export_to_directory") {
                val root = createTempDirectory("skill-export").toFile()
                try {
                    return@runSuite exportCase(case, root)
                } finally {
                    root.deleteRecursively()
                }
            }
            val args = CatalogConformance.args(case)
            val format = CatalogConformance.text(args, "format")
            if (format == "direct_json" && case.action == "monolithic_skill_equals_prompt_snippet")
                return@runSuite monolithicEqualsSnippet(args)
            if (format == "direct_json" && case.action == "skill_set")
                return@runSuite skillSetFilenames(case, args)
            fail(
                "${case.action} for the format '$format' is not run: " +
                    if (format == "express") "out of scope" else "no adapter"
            )
        }

    /** The export adapter fails a case that states more, or less, than the SDK did (T2). */
    @Test
    fun exportAdapterFailsWhatTheSdkDidNotDo() {
        fun failing(
            extraSkill: String = "",
            filename: String = "a/SKILL.md",
            names: String = "",
            rest: String,
        ) {
            val root = createTempDirectory("skill-adapter").toFile()
            try {
                val raw =
                    Json.parseToJsonElement(
                            """{"name":"x","action":"export_to_directory","args":{
                              "skills":[{"name":"a","description":"d","content":"c",
                              "filename":"$filename"$extraSkill}],
                              "pre_existing_files":["root_note.txt"]},$rest}"""
                        )
                        .jsonObject
                val failure =
                    assertFailsWith<AssertionError> { exportCase(AgentCase("skill", raw), root) }
                assertTrue(names in failure.message.orEmpty(), failure.message)
            } finally {
                root.deleteRecursively()
            }
        }
        failing(
            extraSkill = ""","metadata":{}""",
            names = "metadata",
            rest = """"expected_files":[]""",
        )
        failing(rest = """"expected_absent_files":["root_note.txt"]""")
        failing(rest = """"expected_files":["never.txt"]""")
        failing(rest = """"expect_error":{"category":"ValidationError"}""")
        failing(filename = "../x/SKILL.md", rest = """"expect_error":{"category":"CatalogError"}""")
    }

    /** The generated skills' filenames are `expected_skills`, in order. */
    private fun skillSetFilenames(case: AgentCase, args: JsonObject) {
        val paths =
            CatalogConformance.names(args["catalogs"]) +
                listOfNotNull(CatalogConformance.text(args, "catalog"))
        val catalogs = paths.map { CatalogConformance.registration(it, null).transformedCatalog }
        assertEquals(
            CatalogConformance.names(case.raw["expected_skills"]),
            SkillGenerator(catalogs).generate().keys.toList(),
        )
    }

    /** The monolithic skill's body, after its front matter, is the prompt snippet. */
    private fun monolithicEqualsSnippet(args: JsonObject) {
        val catalogs =
            CatalogConformance.names(args["catalogs"]).map {
                CatalogConformance.registration(it, null).transformedCatalog
            }
        val skill = SkillGenerator(catalogs, monolithic = true).generate().values.single()
        assertEquals(
            DirectJsonPromptGenerator(catalogs).generate(),
            skill.substringAfter("\n---\n\n"),
        )
    }
}

/**
 * Runs an `export_to_directory` [case] with the output directory `root/out`: writes
 * `pre_existing_files`, exports `skills` with [exportSkills], then checks `expected_files` and
 * `expected_absent_files`. `expect_error: ValidationError` is met by [IllegalArgumentException];
 * any other category fails. A skill key outside `name`, `description`, `content` and `filename`
 * fails the case.
 */
internal fun exportCase(case: AgentCase, root: File) {
    val args = CatalogConformance.args(case)
    val out = File(root, "out")
    out.mkdirs()
    for (path in CatalogConformance.names(args["pre_existing_files"])) {
        File(out, path).apply { parentFile.mkdirs() }.writeText("pre-existing")
    }
    val skills = LinkedHashMap<String, String>()
    for (element in args["skills"] as? JsonArray ?: JsonArray(emptyList())) {
        val skill = element as JsonObject
        val unknown = skill.keys - setOf("name", "description", "content", "filename")
        if (unknown.isNotEmpty()) fail("unhandled skill key ${unknown.first()}")
        val name = CatalogConformance.text(skill, "name").orEmpty()
        val description = CatalogConformance.text(skill, "description").orEmpty()
        val content = CatalogConformance.text(skill, "content").orEmpty()
        val key = CatalogConformance.text(skill, "filename") ?: "$name/SKILL.md"
        skills[key] = "---\nname: $name\ndescription: $description\n---\n\n$content\n"
    }
    val expectError = case.raw["expect_error"] as? JsonObject
    if (expectError != null) {
        val category = CatalogConformance.text(expectError, "category")
        if (category != "ValidationError") fail("error category $category is not raised here")
        assertFailsWith<IllegalArgumentException> { exportSkills(skills, out) }
    } else {
        exportSkills(skills, out)
        for ((key, text) in skills) assertEquals(text, File(out, key).readText(), key)
    }
    for (path in CatalogConformance.names(case.raw["expected_files"])) {
        assertTrue(File(out, path).normalize().exists(), "expected $path")
    }
    for (path in CatalogConformance.names(case.raw["expected_absent_files"])) {
        assertFalse(File(out, path).normalize().exists(), "expected $path absent")
    }
}
