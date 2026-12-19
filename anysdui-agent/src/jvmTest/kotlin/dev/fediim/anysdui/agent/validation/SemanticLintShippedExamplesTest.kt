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

    private val validators: List<CatalogValidator> = catalogFiles.map { file ->
        val catalogJson = Json.parseToJsonElement(file.readText()).jsonObject
        val slug = file.name.removeSuffix("-catalog.json")
        val extFile = File(catalogsDir, "anysdui_types.$slug.json")
        val extJson =
            if (extFile.exists()) Json.parseToJsonElement(extFile.readText()).jsonObject else null
        CatalogValidator.fromJsonObject(catalogJson, extJson)
    }

    private val catalogs: List<JsonObject> = catalogFiles.map {
        Json.parseToJsonElement(it.readText()).jsonObject
    }

    private val linter = SurfaceLinter(validators)

    // The bound x-example fragments give #1348's DANGLING_DATA_PATH warning, and legacy
    // examples carry advisory WARNING findings for ROW_MISSING_WEIGHT / MISSING_A11Y_LABEL /
    // DEEP_NON_SCROLLABLE, so the six #1349 codes plus all three #2037 ERROR codes are judged.
    private val newCodes =
        setOf(
            SurfaceLinter.UNBOUND_FORM_INPUTS,
            SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION,
            SurfaceLinter.RAW_MARKDOWN_IN_TEXT,
            SurfaceLinter.PLACEHOLDER_URL,
            SurfaceLinter.DOUBLE_CONTAINER_PADDING,
            SurfaceLinter.PADDING_BEFORE_DECORATION,
            SurfaceLinter.NESTED_INTERACTIVE,
            SurfaceLinter.SCOPE_MISMATCH,
            SurfaceLinter.CYCLIC_OR_DEEP_TREE,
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

    @Test
    fun pairedVendoredCatalogsExposeScrollableListsModifierScopesAndReasonerFindings() {
        val validatorBySlug =
            catalogFiles.map { it.name.removeSuffix("-catalog.json") }.zip(validators).toMap()
        val foundation = validatorBySlug.getValue("compose-foundation")
        val m3 = validatorBySlug.getValue("compose-material3")
        assertTrue(
            "scrollable" in foundation.ontologyOf("List").traits,
            "foundation List missing scrollable",
        )
        assertTrue(
            "weight" in m3.modifierRequiredScopes,
            "M3 missing modifierRequiredScopes[weight]",
        )
        assertTrue("align" in m3.modifierRequiredScopes, "M3 missing modifierRequiredScopes[align]")

        val reasoner = dev.fediim.anysdui.agent.ontology.OntologyReasoner.fromValidators(validators)
        val m3ScopeViolation =
            mapOf(
                "root" to
                    Json.parseToJsonElement(
                            """{"id":"root","component":"Box","children":["bad_txt"]}"""
                        )
                        .jsonObject,
                "bad_txt" to
                    Json.parseToJsonElement(
                            """{"id":"bad_txt","component":"Text","text":"Hi","modifier":[{"type":"weight","weight":1}]}"""
                        )
                        .jsonObject,
            )
        val findings = reasoner.evaluate(m3ScopeViolation, m3.catalogId)
        assertTrue(
            findings.any { it.code == SurfaceLinter.SCOPE_MISMATCH },
            "expected SCOPE_MISMATCH from real vendored M3 schema+extensionTypes: $findings",
        )
        for (listCatalogSlug in listOf("compose-foundation")) {
            val catalogObj =
                Json.parseToJsonElement(
                        File(catalogsDir, "$listCatalogSlug-catalog.json").readText()
                    )
                    .jsonObject
            val cid = catalogObj.getValue("catalogId").toString().trim('"')
            val listExample =
                catalogObj["components"]!!.jsonObject["List"]!!.jsonObject["x-example"]!!.jsonObject
            val listFindings =
                linter.lint(listOf(CreateSurface("s_list", cid, components = listOf(listExample))))
            assertEquals(
                emptyList(),
                listFindings.filter { it.code == SurfaceLinter.DEEP_NON_SCROLLABLE },
                "$listCatalogSlug List x-example must not warn DEEP_NON_SCROLLABLE: $listFindings",
            )
        }
    }

    private fun newFindings(findings: List<LintFinding>) =
        findings.filter { it.code in newCodes }.map { it.code + " " + it.jsonPointer }
}
