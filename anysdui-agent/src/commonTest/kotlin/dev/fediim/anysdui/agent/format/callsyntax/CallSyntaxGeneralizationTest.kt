package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments
import dev.fediim.anysdui.agent.ontology.CatalogOverlay
import dev.fediim.anysdui.agent.ontology.ComponentOverride
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Verifies zero hardcoded component/prop names (`D22`/`D23`): raw third-party catalogs without
 * `paramOrder`, display components without `plain_text` trait, custom design-system `$defs`, and
 * runtime [OntologyOverlay] overrides.
 */
class CallSyntaxGeneralizationTest {

    @Test
    fun `raw third-party catalog without paramOrder and custom display role lowers deterministically`() {
        val thirdParty =
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "urn:thirdparty:no-ontology",
                      "protocolVersion": "1.0",
                      "components": {
                        "Label": {
                          "type": "object",
                          "properties": {
                            "component": {"const": "Label"},
                            "caption": {"type": "string"},
                            "tone": {"type": "string", "enum": ["muted", "accent"]}
                          },
                          "required": ["component", "caption"],
                          "metadata": {"extensions": {"anysdui_ontology": {"role": "display", "traits": ["accessible_label"]}}}
                        },
                        "Stack": {
                          "type": "object",
                          "properties": {
                            "component": {"const": "Stack"},
                            "gap": {"type": "number"},
                            "items": {"${'$'}ref": "common_types.json#/${'$'}defs/ChildList"}
                          },
                          "required": ["component", "items"],
                          "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"]}}}
                        },
                        "ActionTile": {
                          "type": "object",
                          "properties": {
                            "component": {"const": "ActionTile"},
                            "modifier": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"},
                            "title": {"type": "string"},
                            "onTap": {"${'$'}ref": "common_types.json#/${'$'}defs/Action"}
                          },
                          "required": ["component", "title", "onTap"]
                        }
                      }
                    }
                    """
                        .trimIndent()
                ) as JsonObject
            )

        val compiler = CallSyntaxToIrCompiler(listOf(thirdParty))
        // Without paramOrder, ActionTile falls back to required non-structural props [title, onTap]
        // Label is selected as display component despite lacking "Text" name or "plain_text" trait
        // Stack is selected as vertical container without being named "Column"
        val res =
            compiler.compile(
                """
                Stack(gap = 8) {
                  ActionTile("Go", event("go"))
                  Label("First")
                }
                """
                    .trimIndent()
            )
        val comps = res.messages.filterIsInstance<UpdateComponents>().flatMap { it.components }
        assertTrue(
            comps.any { stringOf(it["component"]) == "ActionTile" && stringOf(it["title"]) == "Go" }
        )
        assertTrue(
            comps.any { stringOf(it["component"]) == "Label" && stringOf(it["caption"]) == "First" }
        )

        val bareRes = compiler.compile("Stack { Label(\"A\"); Label(\"B\") }")
        assertTrue(bareRes.messages.any { it is UpdateComponents })
    }

    @Test
    fun `OntologyOverlay overrides paramOrder role and traits dynamically`() {
        val baseCatalog =
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "urn:custom:overlay-ds",
                      "protocolVersion": "1.0",
                      "components": {
                        "Heading": {
                          "type": "object",
                          "properties": {
                            "component": {"const": "Heading"},
                            "subtitle": {"type": "string"},
                            "headline": {"type": "string"}
                          },
                          "required": ["component", "headline"]
                        },
                        "Panel": {
                          "type": "object",
                          "properties": {
                            "component": {"const": "Panel"},
                            "body": {"${'$'}ref": "common_types.json#/${'$'}defs/ChildList"}
                          },
                          "required": ["component", "body"],
                          "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"]}}}
                        }
                      }
                    }
                    """
                        .trimIndent()
                ) as JsonObject
            )
        val overlay =
            OntologyOverlay(
                catalogs =
                    mapOf(
                        "urn:custom:overlay-ds" to
                            CatalogOverlay(
                                catalogId = "urn:custom:overlay-ds",
                                overrides =
                                    mapOf(
                                        "Heading" to
                                            ComponentOverride(
                                                role = "display",
                                                paramOrder = listOf("subtitle", "headline"),
                                            )
                                    ),
                            )
                    )
            )
        val compiler =
            CallSyntaxToIrCompiler(
                catalogs = listOf(baseCatalog),
                ontologyOverlays = listOf(overlay),
                referencedDocuments = protocolReferencedDocuments,
            )
        val res = compiler.compile("Panel { Heading(\"Sub\", \"Main\") }")
        val comps = res.messages.filterIsInstance<UpdateComponents>().flatMap { it.components }
        val heading = comps.single { stringOf(it["component"]) == "Heading" }
        assertEquals("Sub", stringOf(heading["subtitle"]))
        assertEquals("Main", stringOf(heading["headline"]))
    }
}
