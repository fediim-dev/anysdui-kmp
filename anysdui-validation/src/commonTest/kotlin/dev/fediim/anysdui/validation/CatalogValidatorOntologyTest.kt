package dev.fediim.anysdui.validation

import dev.fediim.anysdui.validation.catalog.ComponentOntology
import dev.fediim.anysdui.validation.catalog.RcCatalogMetadataException
import dev.fediim.anysdui.validation.catalog.collectModifierRequiredScopes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class CatalogValidatorOntologyTest {
    private fun jsonObj(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject

    @Test
    fun ontologyOfAndModifierRequiredScopesExtractInlineExtensionAndComponentDefs() {
        val schema =
            jsonObj(
                """
                {
                  "catalogId": "test/ontology",
                  "protocolVersion": "1.0",
                  "${'$'}defs": {
                    "Child": { "type": "string" },
                    "ChildList": { "type": "array", "items": { "type": "string" } },
                    "ModifierOps": {
                      "type": "array",
                      "items": {
                        "oneOf": [
                          {
                            "properties": { "type": { "const": "align" } },
                            "x-requiresScope": ["BoxScope"]
                          }
                        ]
                      }
                    }
                  },
                  "components": {
                    "Row": {
                      "metadata": {
                        "extensions": {
                          "anysdui_ontology": { "role": "container", "traits": ["has_children"] }
                        }
                      },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Row" },
                        "content": {
                          "${'$'}ref": "#/${'$'}defs/ChildList",
                          "x-scope": "RowScope"
                        }
                      }
                    },
                    "Cell": {
                      "allowedParents": ["Row"],
                      "metadata": {
                        "extensions": {
                          "anysdui_ontology": { "role": "display", "traits": ["plain_text"] }
                        }
                      },
                      "${'$'}defs": {
                        "ModifierOps": {
                          "anyOf": [
                            {
                              "properties": { "type": { "const": "cellSpan" } },
                              "x-requiresScope": ["RowScope"]
                            }
                          ]
                        }
                      },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Cell" },
                        "weight": { "type": "number", "x-requiresScope": ["RowScope", "ColumnScope"] }
                      }
                    }
                  }
                }
                """
            )
        val extensionTypes =
            jsonObj(
                """
                {
                  "${'$'}defs": {
                    "ModifierOps": {
                      "type": "array",
                      "items": {
                        "anyOf": [
                          {
                            "properties": { "type": { "const": "weight" } },
                            "x-requiresScope": ["RowScope", "ColumnScope"]
                          }
                        ]
                      }
                    }
                  }
                }
                """
            )

        val validator = CatalogValidator.fromJsonObject(schema, extensionTypes)
        val rowOnt = validator.ontologyOf("Row")
        assertEquals("container", rowOnt.role)
        assertEquals(setOf("has_children"), rowOnt.traits)
        assertEquals("RowScope", rowOnt.propertyScopes["content"])

        val cellOnt = validator.ontologyOf("Cell")
        assertEquals(setOf("Row"), cellOnt.allowedParents)
        assertEquals(setOf("RowScope", "ColumnScope"), cellOnt.propertyRequiredScopes["weight"])

        assertEquals(ComponentOntology.EMPTY, validator.ontologyOf("DoesNotExist"))
        assertEquals(setOf("BoxScope"), validator.modifierRequiredScopes["align"])
        assertEquals(setOf("RowScope", "ColumnScope"), validator.modifierRequiredScopes["weight"])
        assertEquals(setOf("RowScope"), validator.modifierRequiredScopes["cellSpan"])

        val collected =
            collectModifierRequiredScopes(
                defs = schema["\$defs"]!!.jsonObject,
                extensionTypes = extensionTypes,
                components = schema["components"]!!.jsonObject.mapValues { it.value.jsonObject },
            )
        assertEquals(validator.modifierRequiredScopes, collected)
    }

    @Test
    fun malformedOntologyMetadataThrowsRcCatalogMetadataException() {
        val badRole =
            jsonObj(
                """
                {
                  "catalogId": "test/bad",
                  "components": {
                    "Bad": {
                      "metadata": {
                        "extensions": { "anysdui_ontology": { "role": "wizard" } }
                      },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Bad" }
                      }
                    }
                  }
                }
                """
            )
        assertFailsWith<RcCatalogMetadataException> { CatalogValidator.fromJsonObject(badRole) }

        val badTraits =
            jsonObj(
                """
                {
                  "catalogId": "test/bad2",
                  "components": {
                    "Bad": {
                      "metadata": {
                        "extensions": { "anysdui_ontology": { "role": "display", "traits": "plain" } }
                      },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Bad" }
                      }
                    }
                  }
                }
                """
            )
        assertFailsWith<RcCatalogMetadataException> { CatalogValidator.fromJsonObject(badTraits) }
        assertTrue(true)
    }
}
