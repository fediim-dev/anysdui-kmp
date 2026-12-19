package dev.fediim.anysdui.agent.ontology

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.validation.catalog.RcCatalog
import java.io.File
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class OntologyLoaderTest {

    @Test
    fun `loads multi-catalog overlays and archetypes by file, slug, directory, and env`() {
        val dir = createTempDirectory("ontology-loader-ok").toFile()
        try {
            File(dir, "basic.ontology.json")
                .writeText(
                    """
                    {
                      "version": 1,
                      "catalogId": "urn:test:basic",
                      "overrides": {
                        "Text": {
                          "addTraits": ["hero_heading"],
                          "priority": 10
                        }
                      },
                      "archetypes": {
                        "StatCard": {
                          "properties": [
                            {"name": "label", "type": "TEXT", "default": "Stat"},
                            {"name": "value", "type": "TEXT", "default": "0"}
                          ],
                          "root": {
                            "component": "Card",
                            "child": {
                              "component": "Column",
                              "children": [
                                {"component": "Text", "text": {"${'$'}prop": "label"}},
                                {"component": "Text", "text": {"${'$'}prop": "value"}}
                              ]
                            }
                          }
                        }
                      }
                    }
                    """
                        .trimIndent()
                )
            File(dir, "custom.ontology.json")
                .writeText(
                    """
                    {
                      "version": 1,
                      "catalogs": {
                        "urn:acme:ds": {
                          "overrides": {
                            "AcmeButton": {
                              "role": "action",
                              "traits": ["interactive", "primary_action"],
                              "paramOrder": ["label", "onClick"],
                              "priority": 5
                            }
                          }
                        }
                      }
                    }
                    """
                        .trimIndent()
                )

            val byFile = OntologyLoader.loadOntologyFile(File(dir, "basic.ontology.json"))
            assertEquals(10, byFile.overridesFor("urn:test:basic")["Text"]?.priority)
            assertTrue("StatCard" in byFile.archetypes)

            val bySlug = OntologyLoader.loadOntologyForSlug(dir, "custom")
            assertEquals(
                listOf("label", "onClick"),
                bySlug.overridesFor("urn:acme:ds")["AcmeButton"]?.paramOrder,
            )

            val merged = OntologyLoader.loadOntologyDirectory(dir)
            assertTrue("Text" in merged.overridesFor("urn:test:basic"))
            assertTrue("AcmeButton" in merged.overridesFor("urn:acme:ds"))
            assertTrue("StatCard" in merged.archetypes)

            val fromEnv =
                OntologyLoader.loadOntologyFromEnvironment(
                    mapOf(AI_ONTOLOGIES_DIR_ENV to dir.absolutePath)
                )
            assertEquals(merged, fromEnv)

            assertEquals(
                OntologyOverlay.EMPTY,
                OntologyLoader.loadOntologyFromEnvironment(emptyMap()),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `refuses symlink escapes, invalid slugs, non-regular files, and AgentLimits overflows`() {
        val dir = createTempDirectory("ontology-loader-sec").toFile()
        val outside = createTempDirectory("ontology-outside").toFile()
        try {
            val secret = File(outside, "secret.ontology.json")
            secret.writeText("""{"version": 1, "overrides": {}}""")
            File(dir, "escape.ontology.json").toPath().createSymbolicLinkPointingTo(secret.toPath())

            val symlinkEx =
                assertFailsWith<OntologyLoadException> {
                    OntologyLoader.loadOntologyForSlug(dir, "escape")
                }
            assertNull(symlinkEx.cause)
            assertTrue("escapes" in symlinkEx.message.orEmpty())

            val dirSymlinkEx =
                assertFailsWith<OntologyLoadException> {
                    OntologyLoader.loadOntologyDirectory(dir)
                }
            assertNull(dirSymlinkEx.cause)
            assertTrue("escapes" in dirSymlinkEx.message.orEmpty())

            for (badSlug in listOf("../secret", "BadSlug", "a/b", "")) {
                val slugEx =
                    assertFailsWith<OntologyLoadException> {
                        OntologyLoader.loadOntologyForSlug(dir, badSlug)
                    }
                assertNull(slugEx.cause)
            }

            val missingEx =
                assertFailsWith<OntologyLoadException> {
                    OntologyLoader.loadOntologyFile(File(dir, "missing.ontology.json"))
                }
            assertNull(missingEx.cause)

            val oversized = File(dir, "big.ontology.json")
            oversized.writeText(
                """{"version":1,"overrides":{"T":{"addTraits":["${"x".repeat(200)}"]}}}"""
            )
            val charCapEx =
                assertFailsWith<OntologyLoadException> {
                    OntologyLoader.loadOntologyFile(
                        oversized,
                        AgentLimits(maxCatalogFileChars = 64),
                    )
                }
            assertNull(charCapEx.cause)

            val deepFile = File(dir, "deep.ontology.json")
            deepFile.writeText("""{"version":1,"overrides":{"T":{"addTraits":["a"]}}}""")
            val depthEx =
                assertFailsWith<OntologyLoadException> {
                    OntologyLoader.loadOntologyFile(deepFile, AgentLimits(maxJsonDepth = 2))
                }
            assertNull(depthEx.cause)
        } finally {
            dir.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun `re-vendored 8 catalogs and bundles carry paramOrder excluding modifier and fixed roles`() {
        val repoRoot =
            listOf(File("contract/catalogs"), File("../contract/catalogs"))
                .first { it.isDirectory }
                .canonicalFile
                .parentFile
                .parentFile
        val catalogsDir = File(repoRoot, "contract/catalogs")
        val catalogFiles =
            catalogsDir
                .listFiles { f -> f.isFile && f.name.endsWith("-catalog.json") }
                ?.sortedBy { it.name }
                .orEmpty()
        assertEquals(8, catalogFiles.size, "Expected 8 vendored *-catalog.json files")

        for (file in catalogFiles) {
            val raw = Json.parseToJsonElement(file.readText()).jsonObject
            val rc = RcCatalog.fromJson(raw)
            assertTrue(rc.components.isNotEmpty(), "${file.name} must have components")
            for ((compName, _) in rc.components) {
                val ont = rc.ontologyOf(compName)
                assertTrue(ont.role != null, "${file.name}:$compName missing ontology role")
                assertFalse(
                    "modifier" in ont.paramOrder,
                    "${file.name}:$compName paramOrder must exclude modifier: ${ont.paramOrder}",
                )
            }
            val bundleFile = File(catalogsDir, file.name.removeSuffix(".json") + ".bundle.json")
            assertTrue(bundleFile.isFile, "Missing bundle ${bundleFile.name}")
            val bundleRoot = Json.parseToJsonElement(bundleFile.readText()).jsonObject
            val bundleRc = RcCatalog.fromJson(bundleRoot)
            assertEquals(rc.components.keys, bundleRc.components.keys)
            for (compName in rc.components.keys) {
                assertEquals(
                    rc.ontologyOf(compName),
                    bundleRc.ontologyOf(compName),
                    "${bundleFile.name}:$compName ontology mismatch vs catalog json",
                )
            }
        }

        fun loadVendored(fileName: String): RcCatalog =
            RcCatalog.fromJson(
                Json.parseToJsonElement(File(catalogsDir, fileName).readText()).jsonObject
            )

        val threeD = loadVendored("compose-3d-catalog.json")
        assertEquals("embed", threeD.ontologyOf("Model3D").role)
        assertTrue("model3d" in threeD.ontologyOf("Model3D").traits)

        val charts = loadVendored("compose-charts-catalog.json")
        assertEquals("display", charts.ontologyOf("BarChart").role)
        assertTrue("bar_chart" in charts.ontologyOf("BarChart").traits)
        assertEquals("display", charts.ontologyOf("LineChart").role)
        assertTrue("line_chart" in charts.ontologyOf("LineChart").traits)
        assertEquals("display", charts.ontologyOf("PieChart").role)
        assertTrue("pie_chart" in charts.ontologyOf("PieChart").traits)
        assertEquals("display", charts.ontologyOf("Sparkline").role)
        assertTrue("sparkline" in charts.ontologyOf("Sparkline").traits)

        val cupertino = loadVendored("compose-cupertino-catalog.json")
        assertEquals("input", cupertino.ontologyOf("CupertinoSwitch").role)
        assertTrue("toggle_input" in cupertino.ontologyOf("CupertinoSwitch").traits)
        assertEquals("input", cupertino.ontologyOf("CupertinoSlider").role)
        assertTrue("slider_input" in cupertino.ontologyOf("CupertinoSlider").traits)
        assertEquals("input", cupertino.ontologyOf("CupertinoSegmentedControl").role)
        assertTrue("choice_input" in cupertino.ontologyOf("CupertinoSegmentedControl").traits)

        val xr = loadVendored("compose-xr-catalog.json")
        assertEquals("container", xr.ontologyOf("XrOrbiter").role)
        assertTrue("xr_orbiter" in xr.ontologyOf("XrOrbiter").traits)
        val mcp = loadVendored("compose-mcp-catalog.json")
        assertEquals("embed", mcp.ontologyOf("McpApp").role)
        assertTrue("mcp_app" in mcp.ontologyOf("McpApp").traits)
        val md = loadVendored("compose-markdown-catalog.json")
        assertEquals("display", md.ontologyOf("Markdown").role)
        assertTrue("markdown" in md.ontologyOf("Markdown").traits)
        val foundation = loadVendored("compose-foundation-catalog.json")
        val rawTextProps =
            Json.parseToJsonElement(File(catalogsDir, "compose-foundation-catalog.json").readText())
                .jsonObject["components"]!!
                .jsonObject["Row"]!!
                .jsonObject["metadata"]!!
                .jsonObject["extensions"]!!
                .jsonObject["anysdui_ontology"]!!
                .jsonObject
        assertTrue(
            "horizontal_container" in
                rawTextProps["traits"]!!.jsonArray.map { it.jsonPrimitive.content }
        )
        assertEquals("action", foundation.ontologyOf("Button").role)
        assertTrue("primary_action" in foundation.ontologyOf("Button").traits)
    }
}
