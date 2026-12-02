package dev.fediim.anysdui.protocol

import dev.fediim.anysdui.contract.A2uiSchemas
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * JVM-only unit test verifying the generated catalogs (v1.0 form) parse correctly and satisfy
 * structural requirements.
 */
class CatalogTest {

    private val json = Json {
        ignoreUnknownKeys = false
    }

    @Test
    fun testCatalogJsonExistsAndParses() {
        val fileCandidates =
            listOf(
                File("contract/catalogs/sample-designsystem-catalog.json"),
                File("../contract/catalogs/sample-designsystem-catalog.json"),
            )
        val file = fileCandidates.firstOrNull { it.exists() }
        assertNotNull(
            file,
            "Catalog JSON file not found in candidates: ${fileCandidates.map { it.absolutePath }}",
        )

        val content = file.readText()
        val jsonElement = json.parseToJsonElement(content)
        val root = jsonElement.jsonObject

        // 1. Verify top level fields
        assertEquals(
            "urn:anysdui:sample-designsystem:1.0.0",
            root["catalogId"]?.jsonPrimitive?.content,
        )
        assertEquals("Sample Design System", root["title"]?.jsonPrimitive?.content)
        assertNotNull(root["description"]?.jsonPrimitive?.content)
        assertNotNull(root["instructions"]?.jsonPrimitive?.content)

        // 2. Verify functions and defs
        val functions = root["functions"]?.jsonObject
        assertNotNull(functions, "Missing functions section")
        assertTrue(functions.containsKey("formatString"), "Missing formatString function")

        val defs = root["\$defs"]?.jsonObject
        assertNotNull(defs, "Missing \$defs section")
        assertTrue(defs.containsKey("anyComponent"), "Missing anyComponent in \$defs")
        assertTrue(defs.containsKey("anyFunction"), "Missing anyFunction in \$defs")
        assertFalse(
            defs.containsKey("surfaceProperties"),
            "v1.0 catalogs close \$defs to anyComponent and anyFunction",
        )

        // 3. Verify all 7 components are declared
        val components = root["components"]?.jsonObject
        assertNotNull(components, "Missing components section")
        val expectedComponents =
            listOf(
                "DsText",
                "DsButton",
                "DsCard",
                "DsColumn",
                "DsRow",
                "DsTextField",
                "DsIcon",
            )
        for (comp in expectedComponents) {
            assertTrue(components.containsKey(comp), "Missing component in catalog: $comp")
        }

        // 4. Verify sibling anysdui_types.sample-designsystem.json
        val typesFileCandidates =
            listOf(
                File("contract/catalogs/anysdui_types.sample-designsystem.json"),
                File("../contract/catalogs/anysdui_types.sample-designsystem.json"),
            )
        val typesFile = typesFileCandidates.firstOrNull { it.exists() }
        assertNotNull(typesFile, "anysdui_types.sample-designsystem.json file not found")
        val typesRoot = json.parseToJsonElement(typesFile.readText()).jsonObject
        assertEquals(
            "anysdui_types.sample-designsystem.json",
            typesRoot["\$id"]?.jsonPrimitive?.content,
        )
        assertEquals("1.1.0", typesRoot["schemaVersion"]?.jsonPrimitive?.content)
        assertEquals("1.0", typesRoot["a2uiVersion"]?.jsonPrimitive?.content)
        assertEquals(
            "anysdui-ext-2",
            typesRoot["\$id"]?.let { typesRoot["x-profile"]?.jsonPrimitive?.content },
        )
        val typesDefs = typesRoot["\$defs"]?.jsonObject
        assertNotNull(typesDefs, "Missing \$defs in anysdui_types.sample-designsystem.json")
        val expectedExtensionDefs =
            listOf(
                "ColorRef",
                "TypographyRef",
                "IconRef",
                "ModifierOps",
                "DimenRef",
                "ShapeRef",
                "ElevationRef",
                "BrushRef",
                "TextStyleOverride",
            )
        for (def in expectedExtensionDefs) {
            assertTrue(typesDefs.containsKey(def), "Missing extension definition: $def")
        }
    }

    @Test
    fun testGeneratedCatalogMatchesContractExactly() {
        val contractFileCandidates =
            listOf(
                File("contract/catalogs/sample-designsystem-catalog.json"),
                File("../contract/catalogs/sample-designsystem-catalog.json"),
            )
        val contractFile = contractFileCandidates.firstOrNull { it.exists() }
        assertNotNull(contractFile, "Contract catalog JSON file not found")

        val generatedFileCandidates =
            listOf(
                File(
                    "sample-designsystem/build/generated/ksp/metadata/commonMain/resources/catalog.json"
                ),
                File(
                    "../sample-designsystem/build/generated/ksp/metadata/commonMain/resources/catalog.json"
                ),
            )
        val generatedFile = generatedFileCandidates.firstOrNull { it.exists() }
        assertNotNull(
            generatedFile,
            "Generated catalog JSON file not found. Run ./gradlew :sample-designsystem:kspCommonMainKotlinMetadata first.",
        )

        val contractBytes = contractFile.readBytes()
        val generatedBytes = generatedFile.readBytes()

        assertTrue(
            contractBytes.contentEquals(generatedBytes),
            "Generated catalog.json must be byte-identical to contract/catalogs/sample-designsystem-catalog.json",
        )

        val typesContractFile =
            listOf(
                    File("contract/catalogs/anysdui_types.sample-designsystem.json"),
                    File("../contract/catalogs/anysdui_types.sample-designsystem.json"),
                )
                .firstOrNull { it.exists() }
        assertNotNull(
            typesContractFile,
            "Contract anysdui_types.sample-designsystem.json file not found",
        )

        val generatedTypesFile =
            listOf(
                    File(
                        "sample-designsystem/build/generated/ksp/metadata/commonMain/resources/anysdui_types.sample-designsystem.json"
                    ),
                    File(
                        "../sample-designsystem/build/generated/ksp/metadata/commonMain/resources/anysdui_types.sample-designsystem.json"
                    ),
                )
                .firstOrNull { it.exists() }
        assertNotNull(
            generatedTypesFile,
            "Generated anysdui_types.sample-designsystem.json file not found",
        )

        assertTrue(
            typesContractFile.readBytes().contentEquals(generatedTypesFile.readBytes()),
            "Generated anysdui_types.sample-designsystem.json must be byte-identical to contract/catalogs/anysdui_types.sample-designsystem.json",
        )
    }

    @Test
    fun testCardComponentsExposeColorProperties() {
        val cardsByCatalog =
            mapOf(
                "sample-designsystem-catalog.json" to ("sample-designsystem" to listOf("DsCard")),
                "compose-material3-catalog.json" to
                    ("compose-material3" to listOf("M3Card", "M3ElevatedCard", "M3OutlinedCard")),
                "compose-material-catalog.json" to ("compose-material" to listOf("M2Card")),
            )

        for ((catalogFileName, entry) in cardsByCatalog) {
            val (slug, cardNames) = entry
            val catalogFile =
                listOf(
                        File("contract/catalogs/$catalogFileName"),
                        File("../contract/catalogs/$catalogFileName"),
                    )
                    .firstOrNull { it.exists() }
            assertNotNull(catalogFile, "Catalog JSON file not found: $catalogFileName")

            val components =
                json.parseToJsonElement(catalogFile.readText()).jsonObject["components"]?.jsonObject
            assertNotNull(components, "Missing components section in $catalogFileName")

            for (cardName in cardNames) {
                val card = components[cardName]?.jsonObject
                assertNotNull(card, "Missing card component $cardName in $catalogFileName")

                // Component schemas are `allOf` compositions; properties live in the branch
                // that declares them alongside the `component` discriminator.
                val properties =
                    card["allOf"]
                        ?.jsonArray
                        ?.mapNotNull { it.jsonObject["properties"]?.jsonObject }
                        ?.firstOrNull { it.containsKey("component") }
                assertNotNull(
                    properties,
                    "No property branch found for $cardName in $catalogFileName",
                )

                for (propertyName in listOf("containerColor", "contentColor")) {
                    val property = properties[propertyName]?.jsonObject
                    assertNotNull(
                        property,
                        "$cardName must declare $propertyName in $catalogFileName",
                    )
                    assertEquals(
                        "anysdui_types.$slug.json#/\$defs/ColorRef",
                        property["\$ref"]?.jsonPrimitive?.content,
                        "$cardName.$propertyName must be a ColorRef in $catalogFileName",
                    )
                }
            }
        }
    }

    /**
     * Every design system with a vendored catalog, as (module, slug, contract file, types file).
     * The tests below stop drift across catalogs and per-catalog extension types.
     */
    private data class CatalogEntry(
        val module: String,
        val slug: String,
        val contractFile: String,
        val typesFile: String,
    )

    private val catalogs =
        listOf(
            CatalogEntry(
                "sample-designsystem",
                "sample-designsystem",
                "sample-designsystem-catalog.json",
                "anysdui_types.sample-designsystem.json",
            ),
            CatalogEntry(
                "anysdui-compose-material",
                "compose-material",
                "compose-material-catalog.json",
                "anysdui_types.compose-material.json",
            ),
            CatalogEntry(
                "anysdui-compose-material3",
                "compose-material3",
                "compose-material3-catalog.json",
                "anysdui_types.compose-material3.json",
            ),
            CatalogEntry(
                "anysdui-compose-foundation",
                "compose-foundation",
                "compose-foundation-catalog.json",
                "anysdui_types.compose-foundation.json",
            ),
            CatalogEntry(
                "anysdui-compose-3d",
                "compose-3d",
                "compose-3d-catalog.json",
                "anysdui_types.compose-3d.json",
            ),
            CatalogEntry(
                "anysdui-compose-charts",
                "compose-charts",
                "compose-charts-catalog.json",
                "anysdui_types.compose-charts.json",
            ),
            CatalogEntry(
                "anysdui-compose-cupertino",
                "compose-cupertino",
                "compose-cupertino-catalog.json",
                "anysdui_types.compose-cupertino.json",
            ),
            CatalogEntry(
                "anysdui-compose-markdown",
                "compose-markdown",
                "compose-markdown-catalog.json",
                "anysdui_types.compose-markdown.json",
            ),
            CatalogEntry(
                "anysdui-compose-basic",
                "compose-basic",
                "compose-basic-catalog.json",
                "anysdui_types.compose-basic.json",
            ),
            CatalogEntry(
                "anysdui-compose-mcp",
                "compose-mcp",
                "compose-mcp-catalog.json",
                "anysdui_types.compose-mcp.json",
            ),
            CatalogEntry(
                "anysdui-compose-xr",
                "compose-xr",
                "compose-xr-catalog.json",
                "anysdui_types.compose-xr.json",
            ),
        )

    /**
     * Resolves [relative] whether the test runs from the repository root or from the module
     * directory.
     */
    private fun repoFile(relative: String): File? =
        listOf(File(relative), File("../$relative")).firstOrNull { it.exists() }

    @Test
    fun testEveryVendoredCatalogMatchesItsGeneratedOutput() {
        val stale = mutableListOf<String>()

        for (catalog in catalogs) {
            val contract = repoFile("contract/catalogs/${catalog.contractFile}")
            assertNotNull(contract, "Contract catalog not found: ${catalog.contractFile}")

            val generated =
                repoFile(
                    "${catalog.module}/build/generated/ksp/metadata/commonMain/resources/catalog.json"
                )
            assertNotNull(
                generated,
                "Generated catalog not found for ${catalog.module}. " +
                    "Run ./gradlew :${catalog.module}:kspCommonMainKotlinMetadata first.",
            )

            if (!contract.readBytes().contentEquals(generated.readBytes())) {
                stale +=
                    "${catalog.contractFile} is not byte-identical to ${catalog.module}'s generated catalog.json"
            }

            val typesContract = repoFile("contract/catalogs/${catalog.typesFile}")
            assertNotNull(typesContract, "Contract types file not found: ${catalog.typesFile}")

            val typesGenerated =
                repoFile(
                    "${catalog.module}/build/generated/ksp/metadata/commonMain/resources/${catalog.typesFile}"
                )
            assertNotNull(
                typesGenerated,
                "Generated types file not found for ${catalog.module}. " +
                    "Run ./gradlew :${catalog.module}:kspCommonMainKotlinMetadata first.",
            )

            if (!typesContract.readBytes().contentEquals(typesGenerated.readBytes())) {
                stale +=
                    "${catalog.typesFile} is not byte-identical to ${catalog.module}'s generated ${catalog.typesFile}"
            }
        }

        assertTrue(
            stale.isEmpty(),
            "A vendored catalog or types file no longer matches the processor output it came from. Re-vendor it " +
                "from <module>/build/generated/ksp/metadata/commonMain/resources/.\n" +
                stale.joinToString("\n") { "  $it" },
        )
    }

    /**
     * #344: `contract/catalogs/<slug>/examples/` holds exactly the message lists `@SduiExample`
     * generated.
     */
    @Test
    fun testEveryVendoredExampleMatchesItsGeneratedOutput() {
        fun jsonFiles(directory: File?): Map<String, File> =
            directory?.listFiles { f -> f.name.endsWith(".json") }.orEmpty().associateBy { it.name }

        val stale = mutableListOf<String>()
        var catalogsWithExamples = 0

        for (catalog in catalogs) {
            val vendored = jsonFiles(repoFile("contract/catalogs/${catalog.slug}/examples"))
            val generated =
                jsonFiles(
                    repoFile(
                        "${catalog.module}/build/generated/ksp/metadata/commonMain/resources/examples"
                    )
                )
            if (generated.isNotEmpty()) catalogsWithExamples++

            if (vendored.keys != generated.keys) {
                stale +=
                    "${catalog.slug}/examples holds ${vendored.keys.sorted()} but ${catalog.module} generates ${generated.keys.sorted()}"
                continue
            }
            for ((name, file) in generated) {
                if (!file.readBytes().contentEquals(vendored.getValue(name).readBytes())) {
                    stale +=
                        "${catalog.slug}/examples/$name is not byte-identical to ${catalog.module}'s generated examples/$name"
                }
            }
        }

        assertTrue(
            catalogsWithExamples >= 2,
            "expected generated examples for at least two catalogs, found $catalogsWithExamples: a wrong path would pass this test vacuously",
        )
        assertTrue(
            stale.isEmpty(),
            "A vendored example no longer matches the processor output it came from. Re-vendor it from " +
                "<module>/build/generated/ksp/metadata/commonMain/resources/examples/.\n" +
                stale.joinToString("\n") { "  $it" },
        )
    }

    /**
     * #344: each catalog's `instructions` come from the module's `catalog-instructions.md`, through
     * Gradle, unchanged.
     */
    @Test
    fun testEveryGeneratedCatalogCarriesItsInstructionsFile() {
        for (catalog in catalogs) {
            val source = repoFile("${catalog.module}/catalog-instructions.md")
            assertNotNull(source, "${catalog.module}/catalog-instructions.md not found")
            val generated =
                repoFile(
                    "${catalog.module}/build/generated/ksp/metadata/commonMain/resources/catalog.json"
                )
            assertNotNull(generated, "Generated catalog not found for ${catalog.module}")

            assertEquals(
                source.readText().trim(),
                Json.parseToJsonElement(generated.readText())
                    .jsonObject["instructions"]
                    ?.jsonPrimitive
                    ?.content,
                "${catalog.module}: generated instructions differ from catalog-instructions.md",
            )
        }
    }

    /**
     * DoD 1: For every catalog in contract/catalogs/, verify that resolving its ColorRef $ref
     * yields exactly the color tokens of that catalog's @SduiTheme(ResType.COLOR) declaration.
     */
    @Test
    fun testColorRefResolutionYieldsExactDeclaredTokensPerCatalog() {
        val expectedTokensByCatalog =
            mapOf(
                "sample-designsystem-catalog.json" to
                    listOf(
                        "accent",
                        "error",
                        "onAccent",
                        "onPrimary",
                        "onSurface",
                        "primary",
                        "surface",
                    ),
                "compose-material3-catalog.json" to
                    listOf(
                        "background",
                        "buttonDisabledContainer",
                        "cardDisabledContainer",
                        "disabledContent",
                        "error",
                        "errorContainer",
                        "inverseOnSurface",
                        "inversePrimary",
                        "inverseSurface",
                        "onBackground",
                        "onError",
                        "onErrorContainer",
                        "onPrimary",
                        "onPrimaryContainer",
                        "onPrimaryFixed",
                        "onPrimaryFixedVariant",
                        "onSecondary",
                        "onSecondaryContainer",
                        "onSecondaryFixed",
                        "onSecondaryFixedVariant",
                        "onSurface",
                        "onSurfaceVariant",
                        "onTertiary",
                        "onTertiaryContainer",
                        "onTertiaryFixed",
                        "onTertiaryFixedVariant",
                        "outline",
                        "outlineVariant",
                        "primary",
                        "primaryContainer",
                        "primaryFixed",
                        "primaryFixedDim",
                        "scrim",
                        "secondary",
                        "secondaryContainer",
                        "secondaryFixed",
                        "secondaryFixedDim",
                        "surface",
                        "surfaceBright",
                        "surfaceContainer",
                        "surfaceContainerHigh",
                        "surfaceContainerHighest",
                        "surfaceContainerLow",
                        "surfaceContainerLowest",
                        "surfaceDim",
                        "surfaceTint",
                        "surfaceVariant",
                        "tertiary",
                        "tertiaryContainer",
                        "tertiaryFixed",
                        "tertiaryFixedDim",
                        "textFieldDisabledContainer",
                    ),
                "compose-material-catalog.json" to
                    listOf(
                        "background",
                        "error",
                        "onBackground",
                        "onError",
                        "onPrimary",
                        "onSecondary",
                        "onSurface",
                        "primary",
                        "primaryVariant",
                        "secondary",
                        "secondaryVariant",
                        "surface",
                    ),
                "compose-foundation-catalog.json" to
                    listOf(
                        "black",
                        "blue",
                        "darkGray",
                        "gray",
                        "green",
                        "lightGray",
                        "red",
                        "transparent",
                        "unspecified",
                        "white",
                    ),
                "compose-3d-catalog.json" to emptyList(),
                "compose-charts-catalog.json" to emptyList(),
                "compose-cupertino-catalog.json" to emptyList(),
                "compose-markdown-catalog.json" to emptyList(),
                "compose-mcp-catalog.json" to emptyList(),
                "compose-xr-catalog.json" to emptyList(),
            )

        for ((catalogFileName, expectedTokens) in expectedTokensByCatalog) {
            val catalogFile = repoFile("contract/catalogs/$catalogFileName")
            assertNotNull(catalogFile, "Catalog file not found: $catalogFileName")

            val catalogJson = json.parseToJsonElement(catalogFile.readText()).jsonObject
            val components = catalogJson["components"]?.jsonObject ?: emptyMap()

            // Find any property referencing ColorRef to resolve its target $ref
            var colorRefTarget: String? = null
            for ((_, comp) in components) {
                val allOf = comp.jsonObject["allOf"]?.jsonArray ?: continue
                for (branch in allOf) {
                    val props = branch.jsonObject["properties"]?.jsonObject ?: continue
                    for ((_, prop) in props) {
                        val ref = prop.jsonObject["\$ref"]?.jsonPrimitive?.content
                        if (ref != null && ref.endsWith("#/\$defs/ColorRef")) {
                            colorRefTarget = ref
                            break
                        }
                    }
                    if (colorRefTarget != null) break
                }
                if (colorRefTarget != null) break
            }

            // If the catalog has components using ColorRef, resolve that ref file; otherwise derive
            // from catalog
            val targetFileName =
                if (colorRefTarget != null) {
                    colorRefTarget.substringBefore("#")
                } else {
                    val slug = catalogFileName.removeSuffix("-catalog.json")
                    "anysdui_types.$slug.json"
                }

            val typesFile = repoFile("contract/catalogs/$targetFileName")
            assertNotNull(typesFile, "Referenced types file not found: $targetFileName")

            val typesJson = json.parseToJsonElement(typesFile.readText()).jsonObject
            val colorRefDef = typesJson["\$defs"]?.jsonObject?.get("ColorRef")?.jsonObject
            assertNotNull(colorRefDef, "ColorRef not found in \$defs of $targetFileName")

            val valueProp = colorRefDef["properties"]?.jsonObject?.get("value")?.jsonObject
            assertNotNull(valueProp, "value property not found in ColorRef of $targetFileName")

            val enumArray =
                valueProp["enum"]?.jsonArray
                    ?: valueProp["oneOf"]?.jsonArray?.firstNotNullOfOrNull {
                        it.jsonObject["enum"]?.jsonArray
                    }
                    ?: json.parseToJsonElement("[]").jsonArray

            val actualTokens = enumArray.map { it.jsonPrimitive.content }.sorted()
            assertEquals(
                expectedTokens.sorted(),
                actualTokens,
                "Color tokens in $targetFileName do not match declared tokens for $catalogFileName",
            )
        }
    }

    /**
     * Verify that resolving ShapeRef yields exactly the declared shape tokens for
     * compose-material3.
     */
    @Test
    fun testShapeRefResolutionYieldsExactDeclaredTokensPerCatalog() {
        val typesFile = repoFile("contract/catalogs/anysdui_types.compose-material3.json")
        assertNotNull(typesFile, "contract/catalogs/anysdui_types.compose-material3.json not found")
        val typesJson = json.parseToJsonElement(typesFile.readText()).jsonObject
        val shapeRefDef = typesJson["\$defs"]?.jsonObject?.get("ShapeRef")?.jsonObject
        assertNotNull(
            shapeRefDef,
            "ShapeRef not found in \$defs of anysdui_types.compose-material3.json",
        )
        val oneOf = shapeRefDef["oneOf"]?.jsonArray
        assertNotNull(oneOf, "oneOf array not found in ShapeRef")
        val shapeBranch = oneOf.firstNotNullOfOrNull { branch ->
            val props = branch.jsonObject["properties"]?.jsonObject
            if (props?.get("type")?.jsonObject?.get("const")?.jsonPrimitive?.content == "shape") {
                branch.jsonObject
            } else null
        }
        assertNotNull(shapeBranch, "shape branch not found in ShapeRef oneOf")
        val enumArray =
            shapeBranch["properties"]?.jsonObject?.get("value")?.jsonObject?.get("enum")?.jsonArray
        assertNotNull(enumArray, "enum array not found in shape branch value")
        val actualTokens = enumArray.map { it.jsonPrimitive.content }.sorted()
        val expectedTokens = listOf("extraLarge", "extraSmall", "large", "medium", "small").sorted()
        assertEquals(
            expectedTokens,
            actualTokens,
            "Shape tokens in anysdui_types.compose-material3.json do not match declared tokens",
        )
    }

    /** DoD 2: Assert that no two vendored schema files share a $id while differing in content. */
    @Test
    fun testNoTwoVendoredSchemaFilesShareId() {
        val catalogsDir = repoFile("contract/catalogs")
        assertNotNull(catalogsDir, "contract/catalogs directory not found")
        // A <slug>-catalog.bundle.json shares its catalog's catalogId by design: it is that catalog
        // with
        // every reference inlined. CatalogBundleTest holds each bundle to its catalog
        // instead. A <slug>.generation-profile.json shares it too, by design: it is a non-normative
        // view of that catalog, never a catalog (GenerationProfileTest holds it to its
        // catalog).
        val jsonFiles =
            catalogsDir.listFiles { file ->
                file.extension == "json" &&
                    !file.name.endsWith(".bundle.json") &&
                    !file.name.endsWith(".generation-profile.json")
            } ?: emptyArray()

        val idToFiles = mutableMapOf<String, MutableList<File>>()
        for (file in jsonFiles) {
            val element = json.parseToJsonElement(file.readText())
            val id =
                (element.jsonObject["\$id"] ?: element.jsonObject["catalogId"])
                    ?.jsonPrimitive
                    ?.content
            if (id != null) {
                idToFiles.getOrPut(id) { mutableListOf() }.add(file)
            }
        }

        for ((id, files) in idToFiles) {
            if (files.size > 1) {
                val firstBytes = files.first().readBytes()
                for (other in files.drop(1)) {
                    assertTrue(
                        firstBytes.contentEquals(other.readBytes()),
                        "Schema files ${files.first().name} and ${other.name} share \$id '$id' but have different contents",
                    )
                }
            }
        }

        // Also assert all 6 types files have distinct $ids
        val typesFiles = jsonFiles.filter { it.name.startsWith("anysdui_types.") }
        val typesIds = typesFiles.map { file ->
            val element = json.parseToJsonElement(file.readText())
            element.jsonObject["\$id"]?.jsonPrimitive?.content
        }
        assertEquals(
            typesFiles.size,
            typesIds.toSet().size,
            "All anysdui_types.*.json files must have distinct \$ids",
        )
    }

    /**
     * Every theme token named in a current-behaviour doc must be one the vendored catalog declares.
     *
     * [Invariant] Covers every `*.md` under `docs/reference/protocol/` and `docs/ANALYSIS.md`,
     * never `docs/rfc/` or `docs/plans/`, which propose vocabulary that does not exist yet (#222
     * ledger entry `doc-token-guard-scope-current-behaviour-docs-222`). [Anti-Pattern] Do not widen
     * to full schema validation: six of the protocol pages' fenced blocks are fragments beginning
     * mid-property, so it would need wrappers or an exclusion list.
     */
    @Test
    fun testProtocolDocTokensAreDeclared() {
        val pagesDir = "docs/reference/protocol"
        val pagesRoot = assertNotNull(repoFile(pagesDir), "$pagesDir not found")
        val pages =
            pagesRoot
                .walkTopDown()
                .filter { it.isFile && it.extension == "md" }
                .map { "$pagesDir/${it.relativeTo(pagesRoot).invariantSeparatorsPath}" to it }
                .sortedBy { it.first }
                .toList()
        assertTrue(pages.isNotEmpty(), "No *.md pages found under $pagesDir")
        val docs = pages

        val types = repoFile("contract/catalogs/anysdui_types.sample-designsystem.json")
        assertNotNull(types, "contract/catalogs/anysdui_types.sample-designsystem.json not found")

        val defs = json.parseToJsonElement(types.readText()).jsonObject["\$defs"]!!.jsonObject

        /**
         * The token names a `$refName` declares, from either the bare or the `oneOf`-wrapped shape.
         */
        fun declared(refName: String): Set<String> {
            val value =
                defs[refName]?.jsonObject?.get("properties")?.jsonObject?.get("value")?.jsonObject
                    ?: return emptySet()
            val enum =
                value["enum"]?.jsonArray
                    ?: value["oneOf"]?.jsonArray?.firstNotNullOfOrNull {
                        it.jsonObject["enum"]?.jsonArray
                    }
            return enum?.map { it.jsonPrimitive.content }?.toSet() ?: emptySet()
        }

        val tokensByKind =
            mapOf(
                "color" to declared("ColorRef"),
                "typography" to declared("TypographyRef"),
                "icon" to declared("IconRef"),
            )
        val hexLiteral = Regex("^#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$")
        val reference =
            Regex(
                "\"type\"\\s*:\\s*\"(color|typography|icon)\"\\s*,\\s*\"value\"\\s*:\\s*\"([^\"]*)\""
            )

        val undeclared = mutableListOf<String>()
        docs.forEach { (path, file) ->
            file.readLines().forEachIndexed { index, line ->
                reference.findAll(line).forEach { match ->
                    val (kind, token) = match.destructured
                    val isHex = kind == "color" && hexLiteral.matches(token)
                    if (!isHex && token !in tokensByKind.getValue(kind)) {
                        undeclared +=
                            "$path:${index + 1}: $kind token \"$token\" is not declared. " +
                                "Declared: ${tokensByKind.getValue(kind).sorted().joinToString(", ")}"
                    }
                }
            }
        }

        assertTrue(
            undeclared.isEmpty(),
            "A payload example in the current-behaviour docs names a theme token the vendored catalog " +
                "does not declare. These examples are the shape readers copy, so they must resolve.\n" +
                undeclared.joinToString("\n") { "  $it" },
        )
    }

    @Test
    fun testValueRefsValidateCleanlyAgainstVendoredSchemas() {
        val typesFile = repoFile("contract/catalogs/anysdui_types.sample-designsystem.json")
        assertNotNull(
            typesFile,
            "contract/catalogs/anysdui_types.sample-designsystem.json not found",
        )

        val schemaUri = "https://anysdui.org/schemas/anysdui_types.sample-designsystem.json"
        val schemaContent =
            typesFile
                .readText()
                .replace(
                    """"${'$'}id": "anysdui_types.sample-designsystem.json"""",
                    """"${'$'}id": "$schemaUri"""",
                )

        val registry =
            com.networknt.schema.SchemaRegistry.withDefaultDialect(
                com.networknt.schema.SpecificationVersion.DRAFT_2020_12
            ) { builder ->
                builder.resourceLoaders { loaders ->
                    loaders.resources(mapOf(schemaUri to schemaContent))
                }
            }

        fun validate(defName: String, jsonPayload: String): Set<com.networknt.schema.Error> {
            val wrapperSchema =
                registry.getSchema(
                    """{"${'$'}ref": "$schemaUri#/${'$'}defs/$defName"}""",
                    com.networknt.schema.InputFormat.JSON,
                )
            return wrapperSchema
                .validate(jsonPayload, com.networknt.schema.InputFormat.JSON)
                .toSet()
        }

        fun assertValid(defName: String, jsonPayload: String) {
            val errors = validate(defName, jsonPayload)
            assertTrue(
                errors.isEmpty(),
                "$defName payload '$jsonPayload' failed validation: ${errors.map { "${it.instanceLocation}: ${it.message}" }}",
            )
        }

        fun assertInvalid(defName: String, jsonPayload: String) {
            val errors = validate(defName, jsonPayload)
            assertTrue(
                errors.isNotEmpty(),
                "$defName payload '$jsonPayload' was expected to fail validation but passed",
            )
        }

        // 1. DimenRef
        assertValid("DimenRef", "16.0")
        assertValid("DimenRef", "0")
        assertValid("DimenRef", """{"type": "dimen", "value": "spacing.medium"}""")
        // Negative DimenRef
        assertInvalid("DimenRef", "-1")
        assertInvalid("DimenRef", """{"type": "dimen"}""")
        assertInvalid("DimenRef", """{"type": "other", "value": "spacing"}""")
        assertInvalid("DimenRef", """{"type": "dimen", "value": 123}""")

        // 2. ElevationRef
        assertValid("ElevationRef", "4.0")
        assertValid("ElevationRef", "0")
        assertValid("ElevationRef", """{"type": "elevation", "value": "card.elevation"}""")
        // Negative ElevationRef
        assertInvalid("ElevationRef", "-5")
        assertInvalid("ElevationRef", """{"type": "elevation"}""")
        assertInvalid("ElevationRef", """{"type": "elevation", "value": 10}""")

        // 3. ShapeRef
        assertValid("ShapeRef", """{"type": "shape", "value": "button.shape"}""")
        assertValid("ShapeRef", """{"type": "roundedCorner", "all": 8.0}""")
        assertValid(
            "ShapeRef",
            """{"type": "roundedCorner", "topStart": 4, "topEnd": 4, "bottomStart": 0, "bottomEnd": 0}""",
        )
        assertValid("ShapeRef", """{"type": "circle"}""")
        assertValid("ShapeRef", """{"type": "rectangle"}""")
        // Negative ShapeRef
        assertInvalid("ShapeRef", """{"type": "shape"}""")
        assertInvalid("ShapeRef", """{"type": "roundedCorner", "all": -4}""")
        assertInvalid("ShapeRef", """{"type": "unknownShape"}""")

        // 4. BrushRef
        assertValid(
            "BrushRef",
            """{"type": "solid", "color": {"type": "color", "value": "primary"}}""",
        )
        assertValid(
            "BrushRef",
            """{"type": "solid", "color": {"type": "color", "value": "#FF0000", "alpha": 0.5}}""",
        )
        assertValid(
            "BrushRef",
            """{
            "type": "linearGradient",
            "colors": [{"type": "color", "value": "primary"}, {"type": "color", "value": "accent"}],
            "angleDegrees": 45.0
        }""",
        )
        assertValid(
            "BrushRef",
            """{
            "type": "radialGradient",
            "colors": [{"type": "color", "value": "primary"}, {"type": "color", "value": "accent"}],
            "radius": 120.0
        }""",
        )
        assertValid(
            "BrushRef",
            """{
            "type": "sweepGradient",
            "colors": [{"type": "color", "value": "primary"}, {"type": "color", "value": "accent"}],
            "stops": [0.0, 1.0]
        }""",
        )
        assertValid(
            "BrushRef",
            """{
            "type": "shader",
            "preset": "aurora",
            "colors": [{"type": "color", "value": "primary"}, {"type": "color", "value": "accent"}],
            "uniforms": {"intensity": 0.5},
            "speed": 1.0
        }""",
        )
        assertValid(
            "BrushRef",
            """{"type": "shader", "preset": "liquidGradient", "colors": [{"type": "color", "value": "primary"}, {"type": "color", "value": "accent"}]}""",
        )
        // #1459: the mesh gradient brush, rows by columns patches, one color per vertex.
        fun meshColors(count: Int) =
            List(count) { """{"type": "color", "value": "primary"}""" }.joinToString(",")
        assertValid(
            "BrushRef",
            """{"type": "meshGradient", "rows": 1, "columns": 1, "colors": [${meshColors(4)}]}""",
        )
        assertValid(
            "BrushRef",
            """{"type": "meshGradient", "rows": 2, "columns": 2, "colors": [${meshColors(9)}], "positions": [[0,0],[0.5,0],[1,0],[0,0.5],[0.4,0.6],[1,0.5],[0,1],[0.5,1],[1,1]], "bicubic": false}""",
        )
        assertInvalid(
            "BrushRef",
            """{"type": "meshGradient", "rows": 5, "columns": 1, "colors": [${meshColors(12)}]}""",
        )
        assertInvalid(
            "BrushRef",
            """{"type": "meshGradient", "rows": 1, "columns": 1, "colors": [${meshColors(4)}], "source": "half4 main() {}"}""",
        )
        assertInvalid(
            "BrushRef",
            """{"type": "meshGradient", "rows": 1, "columns": 1, "colors": [${meshColors(4)}], "positions": [[1.5,0],[0,0],[0,0],[0,0]]}""",
        )
        assertInvalid(
            "BrushRef",
            """{"type": "meshGradient", "rows": 1, "columns": 1, "colors": [${meshColors(4)}], "bicubic": "x"}""",
        )
        assertInvalid(
            "BrushRef",
            """{"type": "meshGradient", "rows": 1, "columns": 1, "colors": [${meshColors(3)}]}""",
        )
        // Negative BrushRef
        assertInvalid(
            "BrushRef",
            """{"type": "shader", "preset": "meshGradient", "colors": [{"type": "color", "value": "primary"}, {"type": "color", "value": "accent"}]}""",
        )
        assertInvalid(
            "BrushRef",
            """{"type": "shader", "preset": "plasma", "colors": [{"type": "color", "value": "primary"}, {"type": "color", "value": "accent"}]}""",
        )
        assertInvalid(
            "BrushRef",
            """{"type": "shader", "preset": "aurora", "colors": [{"type": "color", "value": "primary"}, {"type": "color", "value": "accent"}], "source": "half4 main() {}"}""",
        )
        assertInvalid(
            "BrushRef",
            """{"type": "shader", "preset": "aurora", "colors": [{"type": "color", "value": "primary"},{"type": "color", "value": "primary"},{"type": "color", "value": "primary"},{"type": "color", "value": "primary"},{"type": "color", "value": "primary"}]}""",
        )
        assertInvalid("BrushRef", """{"type": "solid"}""")
        assertInvalid(
            "BrushRef",
            """{"type": "linearGradient", "colors": [{"type": "color", "value": "primary"}]}""",
        )
        assertInvalid("BrushRef", """{"type": "radialGradient", "colors": []}""")

        // 5. TextStyleOverride
        assertValid("TextStyleOverride", """{}""")
        assertValid(
            "TextStyleOverride",
            """{
            "base": {"type": "typography", "value": "title"},
            "color": {"type": "color", "value": "primary"},
            "fontSize": 14.5,
            "fontWeight": 700,
            "letterSpacing": 0.25,
            "lineHeight": 20.0,
            "textAlign": "Center",
            "textDecoration": "Underline",
            "overflow": "Ellipsis",
            "maxLines": 2
        }""",
        )
        // Negative TextStyleOverride
        assertInvalid("TextStyleOverride", """{"fontSize": -2}""")
        assertInvalid("TextStyleOverride", """{"fontWeight": 50}""")
        assertInvalid("TextStyleOverride", """{"fontWeight": 1000}""")
        assertInvalid("TextStyleOverride", """{"textAlign": "invalid"}""")
        assertInvalid("TextStyleOverride", """{"textDecoration": "strike"}""")
        assertInvalid("TextStyleOverride", """{"overflow": "hidden"}""")
        assertInvalid("TextStyleOverride", """{"maxLines": 0}""")
    }

    @Test
    fun testInteractiveConsistencyPass() {
        val sampleCatalog = repoFile("contract/catalogs/sample-designsystem-catalog.json")!!
        val foundationCatalog = repoFile("contract/catalogs/compose-foundation-catalog.json")!!
        val materialCatalog = repoFile("contract/catalogs/compose-material-catalog.json")!!
        val material3Catalog = repoFile("contract/catalogs/compose-material3-catalog.json")!!

        fun props(file: File, name: String): Map<String, kotlinx.serialization.json.JsonElement> {
            val root = json.parseToJsonElement(file.readText()).jsonObject
            val comp =
                root["components"]?.jsonObject?.get(name)?.jsonObject
                    ?: error("Component $name not found in ${file.name}")
            return comp["allOf"]
                ?.jsonArray
                ?.mapNotNull { it.jsonObject["properties"]?.jsonObject }
                ?.firstOrNull { it.containsKey("component") }
                ?: error("Property block not found for $name in ${file.name}")
        }

        fun stateSupport(file: File, name: String): List<String> {
            val root = json.parseToJsonElement(file.readText()).jsonObject
            val comp =
                root["components"]?.jsonObject?.get(name)?.jsonObject
                    ?: error("Component $name not found in ${file.name}")
            return comp["x-stateSupport"]?.jsonArray?.map { it.jsonPrimitive.content }
                ?: emptyList()
        }

        // 1. Verify loading parameter and stateSupport on all button and action components
        val buttons =
            listOf(
                sampleCatalog to listOf("DsButton"),
                materialCatalog to
                    listOf("M2Button", "M2OutlinedButton", "M2TextButton", "M2IconButton", "M2FAB"),
                material3Catalog to
                    listOf(
                        "M3Button",
                        "M3ElevatedButton",
                        "M3FilledTonalButton",
                        "M3OutlinedButton",
                        "M3TextButton",
                        "M3IconButton",
                        "M3FAB",
                    ),
            )
        for ((cat, buttonNames) in buttons) {
            for (name in buttonNames) {
                val p = props(cat, name)
                assertTrue(
                    p.containsKey("loading"),
                    "$name in ${cat.name} must declare loading property",
                )
                val states = stateSupport(cat, name)
                assertTrue(
                    states.contains("loading"),
                    "$name in ${cat.name} must support loading state",
                )
            }
        }

        // 2. Verify readOnly parameter and stateSupport on all text input components
        val inputs =
            listOf(
                sampleCatalog to listOf("DsTextField"),
                foundationCatalog to listOf("BasicTextField", "DateTimeInput"),
                materialCatalog to listOf("M2TextField", "M2OutlinedTextField"),
                material3Catalog to listOf("M3TextField", "M3OutlinedTextField"),
            )
        for ((cat, inputNames) in inputs) {
            for (name in inputNames) {
                val p = props(cat, name)
                assertTrue(
                    p.containsKey("readOnly"),
                    "$name in ${cat.name} must declare readOnly property",
                )
                val states = stateSupport(cat, name)
                assertTrue(
                    states.contains("readOnly"),
                    "$name in ${cat.name} must support readOnly state",
                )
            }
        }

        // 3. Verify enabled parameter and disabled stateSupport on all interactive components
        val interactive =
            listOf(
                sampleCatalog to listOf("DsButton", "DsTextField"),
                foundationCatalog to
                    listOf(
                        "BasicTextField",
                        "DateTimeInput",
                        "ChoicePicker",
                        "Tabs",
                        "Modal",
                        "AudioPlayer",
                    ),
                materialCatalog to
                    listOf(
                        "M2Button",
                        "M2OutlinedButton",
                        "M2TextButton",
                        "M2IconButton",
                        "M2FAB",
                        "M2TextField",
                        "M2OutlinedTextField",
                        "M2Checkbox",
                        "M2RadioButton",
                        "M2Switch",
                        "M2Slider",
                    ),
                material3Catalog to
                    listOf(
                        "M3Button",
                        "M3ElevatedButton",
                        "M3FilledTonalButton",
                        "M3OutlinedButton",
                        "M3TextButton",
                        "M3IconButton",
                        "M3FAB",
                        "M3TextField",
                        "M3OutlinedTextField",
                        "M3Checkbox",
                        "M3RadioButton",
                        "M3Switch",
                        "M3Slider",
                    ),
            )
        for ((cat, compNames) in interactive) {
            for (name in compNames) {
                val p = props(cat, name)
                assertTrue(
                    p.containsKey("enabled"),
                    "$name in ${cat.name} must declare enabled property",
                )
                val states = stateSupport(cat, name)
                assertTrue(
                    states.contains("disabled"),
                    "$name in ${cat.name} must support disabled state",
                )
            }
        }

        // 4. Verify non-interactive container components do NOT claim interactive action states
        val containers =
            listOf(
                sampleCatalog to listOf("DsCard", "DsColumn", "DsRow"),
                materialCatalog to listOf("M2Box", "M2Column", "M2Row"),
                material3Catalog to
                    listOf(
                        "M3Card",
                        "M3ElevatedCard",
                        "M3OutlinedCard",
                        "M3Box",
                        "M3Column",
                        "M3Row",
                    ),
            )
        for ((cat, containerNames) in containers) {
            for (name in containerNames) {
                val states = stateSupport(cat, name)
                assertFalse(
                    states.contains("pressed"),
                    "$name in ${cat.name} must not support pressed state",
                )
                assertFalse(
                    states.contains("hovered"),
                    "$name in ${cat.name} must not support hovered state",
                )
                assertFalse(
                    states.contains("focused"),
                    "$name in ${cat.name} must not support focused state",
                )
            }
        }
    }

    // MIG-05: vendored catalogs are v1.0 catalog definitions.

    private val basicFunctionNames =
        setOf(
            "required",
            "regex",
            "length",
            "numeric",
            "email",
            "formatString",
            "formatNumber",
            "formatCurrency",
            "formatDate",
            "pluralize",
            "openUrl",
            "and",
            "or",
            "not",
        )
    private val model3dFunctionNames =
        setOf("model3d_resetCamera", "model3d_frameContent", "model3d_setCamera")

    /**
     * Every `-catalog.json` file in contract/catalogs; the anysdui_types files are extension
     * profiles, not catalogs.
     */
    private fun vendoredCatalogFiles(): List<File> {
        val dir = assertNotNull(repoFile("contract/catalogs"), "contract/catalogs not found")
        return dir.listFiles { f -> f.name.endsWith("-catalog.json") }
            .orEmpty()
            .sortedBy { it.name }
            .also {
                assertEquals(
                    catalogs.size,
                    it.size,
                    "Expected one vendored catalog per CatalogEntry",
                )
            }
    }

    private fun JsonElement.withoutDescriptions(): JsonElement =
        when (this) {
            is JsonObject ->
                JsonObject(
                    filterNot { (key, value) ->
                        key == "description" && value is JsonPrimitive && value.isString
                    }
                        .mapValues { it.value.withoutDescriptions() }
                )
            is JsonArray -> JsonArray(map { it.withoutDescriptions() })
            else -> this
        }

    /**
     * A function entry without an `allowedCallers` of `rendererOnly`, the schema default: the
     * generated entry writes it beside `requiresUserActivation`, where a2ui-agent-sdk 0.9.0 needs
     * it.
     */
    private fun JsonElement.withoutDefaultAllowedCallers(): JsonElement =
        if (this is JsonObject && this["allowedCallers"] == JsonPrimitive("rendererOnly"))
            JsonObject(this - "allowedCallers")
        else this

    private fun JsonElement.allRefs(): List<String> =
        when (this) {
            is JsonObject ->
                entries.flatMap { (key, value) ->
                    if (key == "\$ref" && value is JsonPrimitive) listOf(value.content)
                    else value.allRefs()
                }
            is JsonArray -> flatMap { it.allRefs() }
            else -> emptyList()
        }

    /**
     * DoD 1: every vendored catalog validates against the v1.0
     * `contract/a2ui/catalog_definition.json`.
     */
    @Test
    fun testEveryVendoredCatalogValidatesAgainstRcCatalogDefinition() {
        for (file in vendoredCatalogFiles()) {
            val text = file.readText()
            val violations = A2uiSchemas.validateCatalog(text)
            assertEquals(
                emptyList(),
                violations,
                "${file.name} must validate against the v1.0 catalog_definition.json",
            )
            val root = json.parseToJsonElement(text).jsonObject
            assertEquals(
                "1.0",
                root["protocolVersion"]?.jsonPrimitive?.content,
                "${file.name} protocolVersion",
            )
            // Only the a2ui-basic style declares the `Weight` leaf definition (stable 1.0).
            val expectedDefs =
                if (file.name == "compose-basic-catalog.json") {
                    setOf("anyComponent", "anyFunction", "Weight")
                } else {
                    setOf("anyComponent", "anyFunction")
                }
            assertEquals(
                expectedDefs,
                root["\$defs"]?.jsonObject?.keys.orEmpty(),
                "${file.name} \$defs keys",
            )
        }
    }

    /** DoD 3: function definitions equal upstream's basic catalog once `description` is removed. */
    @Test
    fun testBasicFunctionDefinitionsEqualUpstreamIgnoringDescriptions() {
        val upstreamFile = assertNotNull(repoFile("contract/a2ui/basic_catalog.json"))
        val upstream =
            json
                .parseToJsonElement(upstreamFile.readText())
                .jsonObject
                .getValue("functions")
                .jsonObject
        assertEquals(
            basicFunctionNames,
            upstream.keys,
            "The pinned basic catalog's function set changed",
        )
        for (file in vendoredCatalogFiles()) {
            val functions =
                json.parseToJsonElement(file.readText()).jsonObject.getValue("functions").jsonObject
            for (name in basicFunctionNames) {
                val declared =
                    assertNotNull(functions[name], "${file.name} does not declare '$name'")
                assertEquals(
                    upstream.getValue(name).withoutDescriptions(),
                    declared.withoutDefaultAllowedCallers().withoutDescriptions(),
                    "${file.name} function '$name' differs from upstream's basic-catalog definition",
                )
            }
        }
    }

    @Test
    fun testVendoredSchemasUseRelativeCommonTypesRefs() {
        val dir = assertNotNull(repoFile("contract/catalogs"))
        val files = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        for (file in files) {
            val refs = json.parseToJsonElement(file.readText()).allRefs()
            assertTrue(
                refs.none { it.startsWith("https://a2ui.org/") },
                "${file.name} still has absolute a2ui.org refs",
            )
            refs
                .filter { "common_types.json" in it }
                .forEach { ref ->
                    assertTrue(
                        ref.startsWith("common_types.json#/\$defs/"),
                        "${file.name} ref '$ref' must be relative",
                    )
                }
        }
    }

    @Test
    fun testFunctionCallerMetadata() {
        for (file in vendoredCatalogFiles()) {
            val functions =
                json.parseToJsonElement(file.readText()).jsonObject.getValue("functions").jsonObject
            functions.forEach { (name, definition) ->
                assertFalse(
                    "callableFrom" in definition.jsonObject,
                    "${file.name} '$name' still carries callableFrom",
                )
            }
            assertEquals(
                JsonPrimitive(true),
                functions.getValue("openUrl").jsonObject["requiresUserActivation"],
                file.name,
            )
            listOf("setTheme", "setThemeMode").forEach { name ->
                assertEquals(
                    JsonPrimitive("agentOnly"),
                    functions.getValue(name).jsonObject["allowedCallers"],
                    "${file.name} $name",
                )
            }
        }
    }

    @Test
    fun testModel3dFunctionsUseUax31NamesOnlyInCompose3d() {
        for (file in vendoredCatalogFiles()) {
            val names =
                json
                    .parseToJsonElement(file.readText())
                    .jsonObject
                    .getValue("functions")
                    .jsonObject
                    .keys
            assertTrue(
                names.none { it.startsWith("model3d.") },
                "${file.name} declares a dotted model3d name",
            )
            val declared = names.filter { it.startsWith("model3d") }.toSet()
            val expected =
                if (file.name == "compose-3d-catalog.json") model3dFunctionNames else emptySet()
            assertEquals(expected, declared, "${file.name} model3d functions")
        }
    }
}
