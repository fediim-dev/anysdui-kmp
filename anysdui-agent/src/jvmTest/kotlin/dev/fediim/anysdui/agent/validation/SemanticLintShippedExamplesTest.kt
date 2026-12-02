package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.agent.format.directjson.DirectJsonParser
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** The five semantic and UX rules of #1349 find nothing in the shipped catalog examples. */
class SemanticLintShippedExamplesTest {
    private val catalogsDir = File(AgentConformanceSuite.repoRoot, "contract/catalogs")

    private val catalogFiles =
        catalogsDir
            .listFiles { file -> file.name.endsWith("-catalog.json") }
            .orEmpty()
            .sortedBy { it.name }

    private val catalogs: List<JsonObject> = catalogFiles.map {
        Json.parseToJsonElement(it.readText()).jsonObject
    }

    private val linter = SurfaceLinter(catalogs.map(CatalogValidator::fromJsonObject))

    // The bound x-example fragments give #1348's DANGLING_DATA_PATH warning, so only the six new
    // codes are judged here.
    private val newCodes =
        setOf(
            SurfaceLinter.UNBOUND_FORM_INPUTS,
            SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION,
            SurfaceLinter.RAW_MARKDOWN_IN_TEXT,
            SurfaceLinter.PLACEHOLDER_URL,
            SurfaceLinter.DOUBLE_CONTAINER_PADDING,
            SurfaceLinter.PADDING_BEFORE_DECORATION,
        )

    @Test
    fun theSemanticRulesFindNothingInAnyShippedCatalogExampleOrXExample() {
        val examples =
            catalogsDir
                .listFiles()
                .orEmpty()
                .flatMap {
                    File(it, "examples")
                        .listFiles { file -> file.extension == "json" }
                        .orEmpty()
                        .toList()
                }
                .sortedBy { it.path }
        assertTrue(examples.size >= 21, "found ${examples.size} example files")
        for (example in examples) {
            val messages = DirectJsonParser(emptyList()).compile(example.readText())
            assertEquals(emptyList(), newFindings(linter.lint(messages)), example.path)
        }

        var fragments = 0
        for (catalog in catalogs) {
            val catalogId = catalog.getValue("catalogId").toString().trim('"')
            for ((name, definition) in catalog["components"]?.jsonObject.orEmpty()) {
                val fragment = definition.jsonObject["x-example"] as? JsonObject ?: continue
                fragments++
                val surface = CreateSurface("s1", catalogId, components = listOf(fragment))
                assertEquals(
                    emptyList(),
                    newFindings(linter.lint(listOf(surface))),
                    "$catalogId $name",
                )
            }
        }
        assertTrue(fragments > 0, "found no x-example fragment")
    }

    private fun newFindings(findings: List<LintFinding>) =
        findings.filter { it.code in newCodes }.map { it.code + " " + it.jsonPointer }
}
