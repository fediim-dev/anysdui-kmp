package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.composite.CompositeDefinition
import dev.fediim.anysdui.agent.composite.CompositeProperty
import dev.fediim.anysdui.agent.composite.CompositePropertyType
import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.agent.ontology.CatalogOverlay
import dev.fediim.anysdui.agent.ontology.ComponentOverride
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.validation.AgentMessageValidator
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

class SemanticCustomCatalogOverlayTest {
    private val catalogsDir = File(AgentConformanceSuite.repoRoot, "contract/catalogs")

    @Test
    fun `zero-annotation Acme design system works via OntologySchemaInference, custom escape hatch, and OntologyOverlay`() {
        val acmeSchemaJson =
            Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "urn:acme:ds:1.0.0",
                      "protocolVersion": "1.0",
                      "${'$'}defs": {
                        "Child": { "type": "string" },
                        "ChildList": { "type": "array", "items": { "type": "string" } }
                      },
                      "components": {
                        "AcmeColumn": {
                          "properties": {
                            "id": { "type": "string" },
                            "component": { "const": "AcmeColumn" },
                            "children": { "${'$'}ref": "#/${'$'}defs/ChildList" }
                          },
                          "required": ["id", "component", "children"]
                        },
                        "AcmeText": {
                          "properties": {
                            "id": { "type": "string" },
                            "component": { "const": "AcmeText" },
                            "text": { "type": "string" }
                          },
                          "required": ["id", "component", "text"]
                        },
                        "AcmeInput": {
                          "properties": {
                            "id": { "type": "string" },
                            "component": { "const": "AcmeInput" },
                            "label": { "type": "string" },
                            "placeholder": { "type": "string" },
                            "value": { "type": "string" }
                          },
                          "required": ["id", "component", "value"]
                        },
                        "AcmeBtn": {
                          "properties": {
                            "id": { "type": "string" },
                            "component": { "const": "AcmeBtn" },
                            "label": { "type": "string" },
                            "onClick": {
                              "type": "object",
                              "properties": {
                                "event": { "type": "object" },
                                "functionCall": { "type": "object" }
                              }
                            }
                          },
                          "required": ["id", "component", "label", "onClick"]
                        },
                        "AcmeGauge": {
                          "properties": {
                            "id": { "type": "string" },
                            "component": { "const": "AcmeGauge" },
                            "title": { "type": "string" },
                            "score": { "type": "number" }
                          },
                          "required": ["id", "component", "title", "score"]
                        }
                      }
                    }
                    """
                        .trimIndent()
                )
                .jsonObject

        val acmeCatalog = RcCatalog.fromJson(acmeSchemaJson)
        val acmeValidator = CatalogValidator.fromJsonObject(acmeSchemaJson, null)

        val overlay =
            OntologyOverlay(
                catalogs =
                    mapOf(
                        acmeCatalog.catalogId to
                            CatalogOverlay(
                                catalogId = acmeCatalog.catalogId,
                                overrides =
                                    mapOf(
                                        "AcmeColumn" to
                                            ComponentOverride(
                                                role = "container",
                                                traits =
                                                    setOf(
                                                        "has_children",
                                                        "vertical_container",
                                                        "scrollable",
                                                    ),
                                            ),
                                        "AcmeText" to
                                            ComponentOverride(
                                                role = "display",
                                                traits = setOf("plain_text"),
                                            ),
                                    ),
                            )
                    ),
                archetypes =
                    mapOf(
                        "FlightBoardingPass" to
                            CompositeDefinition(
                                name = "FlightBoardingPass",
                                properties =
                                    mapOf(
                                        "flightCode" to
                                            CompositeProperty(
                                                "flightCode",
                                                CompositePropertyType.TEXT,
                                                default = JsonPrimitive("DEFAULT"),
                                            )
                                    ),
                                body =
                                    listOf(
                                        buildJsonObject {
                                            put("id", "root")
                                            put("component", "AcmeText")
                                            put(
                                                "text",
                                                buildJsonObject { put("\$prop", "flightCode") },
                                            )
                                        }
                                    ),
                                rootId = "root",
                                description = "Boarding pass card",
                            )
                    ),
            )

        assertTrue(SemanticSpecSchema.hasSynthesizableRoles(listOf(acmeCatalog), overlay))

        val specPayload = buildJsonObject {
            put("title", "Travel Hub")
            put("kind", "workspace")
            putJsonArray("sections") {
                add(
                    buildJsonObject {
                        put("type", "header")
                        put("title", "Upcoming Trip")
                    }
                )
                add(
                    buildJsonObject {
                        put("type", "fields")
                        putJsonArray("fields") {
                            add(
                                buildJsonObject {
                                    put("id", "passenger")
                                    put("label", "Passenger")
                                    put("kind", "text")
                                }
                            )
                        }
                    }
                )
                add(
                    buildJsonObject {
                        put("type", "custom")
                        put("component", "AcmeGauge")
                        putJsonArray("props") {
                            add(
                                buildJsonObject {
                                    put("key", "title")
                                    put("stringValue", "On-time")
                                }
                            )
                            add(
                                buildJsonObject {
                                    put("key", "score")
                                    put("numberValue", 98.0)
                                }
                            )
                        }
                    }
                )
                add(
                    buildJsonObject {
                        put("type", "archetype")
                        put("name", "FlightBoardingPass")
                        putJsonArray("props") {
                            add(
                                buildJsonObject {
                                    put("key", "flightCode")
                                    put("stringValue", "Flight SQ321 - Gate B4")
                                }
                            )
                        }
                    }
                )
                add(
                    buildJsonObject {
                        put("type", "actions")
                        putJsonArray("items") {
                            add(
                                buildJsonObject {
                                    put("label", "Check In")
                                    put("emphasis", "primary")
                                    put("submitsForm", true)
                                }
                            )
                        }
                    }
                )
            }
        }

        val parser = SemanticSpecParser(listOf(acmeCatalog), overlay = overlay)
        val msgs = parser.compileObject(specPayload)
        val agentErrors = AgentMessageValidator(listOf(acmeCatalog)).freshSession().validate(msgs)
        assertTrue(agentErrors.isEmpty(), "Acme STRICT validation errors=$agentErrors")

        val rendered = msgs.filterIsInstance<UpdateComponents>().flatMap { it.components }
        val names = rendered.mapNotNull { it["component"]?.jsonPrimitive?.content }.toSet()
        assertTrue("AcmeColumn" in names, "Missing AcmeColumn in $names ($rendered)")
        assertTrue("AcmeInput" in names, "Missing AcmeInput in $names ($rendered)")
        assertTrue("AcmeBtn" in names)
        assertTrue("AcmeGauge" in names)
        assertTrue(
            rendered.any { it["text"]?.jsonPrimitive?.content == "Flight SQ321 - Gate B4" },
            "Expected archetype expansion in $rendered",
        )
        val res =
            acmeValidator.validateTree(
                rendered,
                "main",
                ValidationMode.STRICT,
                acmeCatalog.catalogId,
            )
        assertTrue(res.isValid, "Strict validation failed: ${res.errors}")
    }

    @Test
    fun `zero-role opaque catalog without overrides reports unsynthesizable and runtime overlay JSON loads cleanly`() {
        val opaqueJson =
            Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "urn:opaque:custom:1.0.0",
                      "protocolVersion": "1.0",
                      "components": {
                        "OpaqueBlob": {
                          "properties": {
                            "id": { "type": "string" },
                            "component": { "const": "OpaqueBlob" },
                            "blob": { "type": "object" }
                          },
                          "required": ["id", "component", "blob"]
                        }
                      }
                    }
                    """
                        .trimIndent()
                )
                .jsonObject
        val opaqueCatalog = RcCatalog.fromJson(opaqueJson)
        assertFalse(SemanticSpecSchema.hasSynthesizableRoles(listOf(opaqueCatalog)))

        val loadedOverlay =
            OntologyOverlay.parse(
                """
                {
                  "version": 1,
                  "catalogs": {
                    "urn:opaque:custom:1.0.0": {
                      "catalogId": "urn:opaque:custom:1.0.0",
                      "overrides": {
                        "OpaqueBlob": { "role": "display", "traits": ["plain_text"] }
                      }
                    }
                  }
                }
                """
                    .trimIndent()
            )
        assertTrue(SemanticSpecSchema.hasSynthesizableRoles(listOf(opaqueCatalog), loadedOverlay))

        // Verify prompt & schema keep user-supplied components represented cleanly without throwing
        val m3 =
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                        File(catalogsDir, "compose-material3-catalog.json").readText()
                    )
                    .jsonObject
            )
        val prompt =
            SemanticSpecFormatFactory(listOf(loadedOverlay))
                .createFormat(listOf(m3))
                .promptGenerator
                .generate()
        assertTrue(prompt.isNotBlank())
    }

    @Test
    fun `tabs from peer catalog emit @catalogId and list lowers subtitlePath and trailingAction`() {
        val m3 =
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                        File(catalogsDir, "compose-material3-catalog.json").readText()
                    )
                    .jsonObject
            )
        val cupertino =
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                        File(catalogsDir, "compose-cupertino-catalog.json").readText()
                    )
                    .jsonObject
            )

        fun sectionTypesOf(cats: List<RcCatalog>): List<String> {
            val schema = SemanticSpecSchema.build(cats)
            val defs = schema["\$defs"]!!.jsonObject
            val secAnyOf =
                defs["Section"]!!.jsonObject["anyOf"]!!.let {
                    it as kotlinx.serialization.json.JsonArray
                }
            return secAnyOf.mapNotNull {
                it.jsonObject["properties"]
                    ?.jsonObject
                    ?.get("type")
                    ?.jsonObject
                    ?.get("const")
                    ?.jsonPrimitive
                    ?.content
            }
        }

        assertFalse(
            "tabs" in sectionTypesOf(listOf(cupertino)),
            "Cupertino alone lacks tabs property and must not advertise tabs branch",
        )
        assertTrue(
            "tabs" in sectionTypesOf(listOf(cupertino, m3)),
            "Expected cross-catalog tabs branch when m3 supplies Tabs alongside cupertino",
        )

        val parser = SemanticSpecParser(listOf(cupertino, m3))
        val msgs =
            parser.compile(
                """
                {
                  "title": "Workspace",
                  "kind": "workspace",
                  "sections": [
                    {
                      "type": "tabs",
                      "tabs": [
                        { "title": "Overview", "items": [{ "title": "Status", "body": "Nominal" }] },
                        { "title": "Logs", "items": [{ "title": "Latest", "body": "Ready" }] }
                      ]
                    },
                    {
                      "type": "list",
                      "dataPath": "/tasks",
                      "titlePath": "title",
                      "subtitlePath": "subtitle",
                      "trailingAction": "Inspect",
                      "sampleItems": [{"title": "Deploy Check", "subtitle": "Passing"}]
                    }
                  ]
                }
                """
                    .trimIndent()
            )
        val comps = msgs.filterIsInstance<UpdateComponents>().flatMap { it.components }
        val tabsComp = comps.firstOrNull { "tabs" in it }
        assertTrue(tabsComp != null, "Expected synthesized Tabs component in $comps")
        assertTrue(
            tabsComp["@catalogId"]?.jsonPrimitive?.content == m3.catalogId,
            "Peer Tabs component must stamp @catalogId=${m3.catalogId}, got $tabsComp",
        )
        assertTrue(
            comps.any { it["id"]?.jsonPrimitive?.content == "sec_1_item_sub" },
            "List must synthesize subtitlePath child in $comps",
        )
        assertTrue(
            comps.any { it["id"]?.jsonPrimitive?.content == "sec_1_item_act" },
            "List must synthesize trailingAction button in $comps",
        )
    }
}
