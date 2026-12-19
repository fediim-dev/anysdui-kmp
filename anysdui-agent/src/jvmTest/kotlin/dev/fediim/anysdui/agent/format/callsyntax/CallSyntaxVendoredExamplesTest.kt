package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.agent.format.directjson.DirectJsonParser
import dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * Verifies lossless `decompile -> compile -> STRICT AgentMessageValidator & CatalogValidator`
 * round-trips across shipped vendored catalog examples (`compose-foundation`, `compose-material3`,
 * and companion shipped catalogs).
 */
class CallSyntaxVendoredExamplesTest {
    private val catalogsDir = File(AgentConformanceSuite.repoRoot, "contract/catalogs")

    @Test
    fun `shipped vendored examples round-trip through CallSyntax decompile and compile with STRICT validation`() {
        val catalogFiles =
            catalogsDir
                .listFiles { file -> file.name.endsWith("-catalog.json") }
                .orEmpty()
                .sortedBy { it.name }
        assertTrue(catalogFiles.isNotEmpty(), "Expected vendored catalogs under $catalogsDir")

        val rcCatalogs = catalogFiles.map { file ->
            RcCatalog.fromJson(Json.parseToJsonElement(file.readText()).jsonObject)
        }
        val validatorsByCatalogId = catalogFiles.associate { file ->
            val catJson = Json.parseToJsonElement(file.readText()).jsonObject
            val slug = file.name.removeSuffix("-catalog.json")
            val extFile = File(catalogsDir, "anysdui_types.$slug.json")
            val extJson =
                if (extFile.exists()) Json.parseToJsonElement(extFile.readText()).jsonObject
                else null
            val validator = CatalogValidator.fromJsonObject(catJson, extJson)
            validator.catalogId to validator
        }
        val extDocs = buildMap {
            putAll(protocolReferencedDocuments)
            catalogsDir
                .listFiles { file ->
                    file.name.startsWith("anysdui_types.") && file.extension == "json"
                }
                .orEmpty()
                .forEach { file ->
                    put(file.name, Json.parseToJsonElement(file.readText()).jsonObject)
                }
        }

        val exampleFiles =
            catalogsDir
                .listFiles()
                .orEmpty()
                .flatMap { dir ->
                    File(dir, "examples")
                        .listFiles { file -> file.extension == "json" }
                        .orEmpty()
                        .toList()
                }
                .sortedBy { it.path }
        assertTrue(exampleFiles.size >= 40, "Found ${exampleFiles.size} shipped example files")

        val msgValidator = AgentMessageValidator(rcCatalogs)
        var roundTripped = 0
        val failures = ArrayList<String>()

        for (example in exampleFiles) {
            val origMessages = DirectJsonParser(rcCatalogs).compile(example.readText())
            val create = origMessages.filterIsInstance<CreateSurface>().firstOrNull()
            val catId = create?.catalogId
            val surfId = create?.surfaceId ?: "main"
            val callParser =
                CallSyntaxParser(
                    catalogs = rcCatalogs,
                    referencedDocuments = extDocs,
                    options = CallSyntaxOptions(surfaceId = surfId, catalogId = catId),
                )
            var callSource = ""
            try {
                callSource = callParser.decompile(origMessages)
                val compiledMessages = callParser.compile(callSource)
                val errors = msgValidator.freshSession().validate(compiledMessages)
                if (errors.isNotEmpty()) {
                    failures.add(
                        "${example.name}: AgentMessageValidator errors=$errors\nsource=\n$callSource"
                    )
                    continue
                }
                val comps =
                    compiledMessages.filterIsInstance<UpdateComponents>().flatMap { it.components }
                val allInPrimaryCatalog =
                    catId != null &&
                        comps.all { c ->
                            "@catalogId" !in c &&
                                (c["component"]?.let { com ->
                                    validatorsByCatalogId[catId]
                                        ?.components
                                        ?.containsKey(com.toString().trim('"'))
                                } == true)
                        }
                val cv = if (allInPrimaryCatalog) validatorsByCatalogId[catId] else null
                if (cv != null) {
                    val catRes = cv.validateTree(comps, surfId, ValidationMode.STRICT, catId)
                    if (!catRes.isValid) {
                        failures.add(
                            "${example.name}: CatalogValidator errors=${catRes.errors}\nsource=\n$callSource"
                        )
                        continue
                    }
                }
                roundTripped++
            } catch (t: Throwable) {
                failures.add(
                    "${example.name}: ${t::class.simpleName}: ${t.message}\nsource=\n$callSource"
                )
            }
        }

        assertEquals(
            emptyList(),
            failures,
            "Failures (${failures.size}/${exampleFiles.size}):\n${failures.joinToString("\n")}",
        )
        assertEquals(exampleFiles.size, roundTripped)
    }

    @Test
    fun `real compose catalogs enforce extension ModifierOps refs vertical_container wrapping immediate scopes and DynamicNumber bounds`() {
        val foundationFile = File(catalogsDir, "compose-foundation-catalog.json")
        val foundationTypes = File(catalogsDir, "anysdui_types.compose-foundation.json")
        val foundationCat =
            RcCatalog.fromJson(Json.parseToJsonElement(foundationFile.readText()).jsonObject)
        val extDocs =
            protocolReferencedDocuments +
                mapOf(
                    "anysdui_types.compose-foundation.json" to
                        Json.parseToJsonElement(foundationTypes.readText()).jsonObject
                )
        val compiler = CallSyntaxToIrCompiler(listOf(foundationCat), referencedDocuments = extDocs)

        // 1. Prompt extracts Modifier enums from anysdui_types.compose-foundation.json
        val prompt =
            CallSyntaxPromptGenerator(
                    listOf(foundationCat),
                    referencedDocuments = extDocs,
                    shortlist = listOf("Text", "Column", "Card", "Box", "Spacer"),
                )
                .generate()
        assertTrue(prompt.contains("Modifier.background("))

        // 2. Real extension #/$defs/ColorRef coercion & rejection
        val bgRes =
            compiler.compile(
                """Text("Styled", Modifier.background(Color.Primary))""",
                CallSyntaxOptions(catalogId = foundationCat.catalogId),
            )
        assertTrue(bgRes.messages.any { it is UpdateComponents })

        val badBg =
            kotlin.test.assertFailsWith<
                dev.fediim.anysdui.agent.compile.StructureCompileException
            > {
                compiler.compile(
                    """Text("Bad", Modifier.background("NotAToken"))""",
                    CallSyntaxOptions(catalogId = foundationCat.catalogId),
                )
            }
        assertEquals(
            dev.fediim.anysdui.agent.validation.ModelErrorKind.INVALID_ENUM,
            badBg.errors.first().kind,
        )

        // 3. Multi-child Card selects real vertical_container (Column), never preferred Child-only
        // Card
        val wrapped =
            compiler.compile(
                """Card { Text("One"); Text("Two") }""",
                CallSyntaxOptions(catalogId = foundationCat.catalogId),
            )
        val wrappedComps =
            wrapped.messages.filterIsInstance<UpdateComponents>().flatMap { it.components }
        assertTrue(wrappedComps.any { it["component"].toString().trim('"') == "Column" })

        // 4. Nested container resets parent scope (Box inside Column rejects weight)
        kotlin.test.assertFailsWith<dev.fediim.anysdui.agent.compile.StructureCompileException> {
            compiler.compile(
                """Column { Box { Text("Bad", Modifier.weight(1f)) } }""",
                CallSyntaxOptions(catalogId = foundationCat.catalogId),
            )
        }

        // 5. DynamicNumber property (Spacer.width) rejects bare string literals
        kotlin.test.assertFailsWith<dev.fediim.anysdui.agent.compile.StructureCompileException> {
            compiler.compile(
                """Spacer(width = "bad")""",
                CallSyntaxOptions(catalogId = foundationCat.catalogId),
            )
        }
    }
}
