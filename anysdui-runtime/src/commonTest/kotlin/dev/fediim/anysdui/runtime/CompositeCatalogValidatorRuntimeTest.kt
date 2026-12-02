package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.*
import kotlinx.serialization.json.*

class CompositeCatalogValidatorRuntimeTest {

    private val catalogB = "urn:anysdui:catalog-b:1.0.0"

    private fun createCatalogAJson(): String =
        """
        {
          "catalogId": "urn:anysdui:catalog-a:1.0.0",
          "${'$'}defs": {
            "CommonDef": {
              "type": "object",
              "properties": {
                "theme": { "type": "string", "enum": ["red", "green"] }
              },
              "required": ["theme"]
            }
          },
          "components": {
            "CompA": {
              "allOf": [
                { "${'$'}ref": "#/${'$'}defs/CommonDef" },
                {
                  "type": "object",
                  "properties": {
                    "id": { "type": "string" },
                    "component": { "type": "string" },
                    "child": { "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/Child" }
                  },
                  "required": ["id", "component"]
                }
              ]
            },
            "Text": {
              "type": "object",
              "properties": {
                "id": { "type": "string" },
                "component": { "type": "string" },
                "text": { "type": "string" }
              },
              "required": ["id", "component", "text"]
            }
          }
        }
        """
            .trimIndent()

    private fun createCatalogBJson(): String =
        """
        {
          "catalogId": "urn:anysdui:catalog-b:1.0.0",
          "${'$'}defs": {
            "CommonDef": {
              "type": "object",
              "properties": {
                "theme": { "type": "string", "enum": ["blue", "yellow"] }
              },
              "required": ["theme"]
            }
          },
          "components": {
            "CompB": {
              "allOf": [
                { "${'$'}ref": "#/${'$'}defs/CommonDef" },
                {
                  "type": "object",
                  "properties": {
                    "id": { "type": "string" },
                    "component": { "type": "string" }
                  },
                  "required": ["id", "component"]
                }
              ]
            },
            "Text": {
              "type": "object",
              "properties": {
                "id": { "type": "string" },
                "component": { "type": "string" },
                "content": { "type": "string" }
              },
              "required": ["id", "component", "content"]
            }
          }
        }
        """
            .trimIndent()

    @Test
    fun testSurfaceHostIntegrationWithCompositeCatalogValidator() {
        val valA = CatalogValidator.fromJsonString(createCatalogAJson())
        val valB = CatalogValidator.fromJsonString(createCatalogBJson())
        val composite = CompositeCatalogValidator.of(valA, valB)

        val hostStrict = SurfaceHost(validator = composite, validationMode = ValidationMode.STRICT)

        // 1. Mixed catalog CreateSurface valid ingress
        val validMixedMsg =
            CreateSurface(
                surfaceId = "surf_mixed",
                catalogId = "urn:anysdui:catalog-a:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "CompA")
                            put("theme", "red")
                            put("child", "item_b")
                        },
                        buildJsonObject {
                            put("id", "item_b")
                            put("component", "CompB")
                            put("catalogId", catalogB)
                            put("theme", "blue")
                        },
                    ),
            )
        hostStrict.apply(validMixedMsg)
        assertNotNull(hostStrict.surfaces["surf_mixed"])
        assertEquals(2, hostStrict.surfaces["surf_mixed"]?.components?.size)

        // 2. Strict mode rejects surface creation on invalid component
        val invalidMsg =
            CreateSurface(
                surfaceId = "surf_invalid",
                catalogId = "urn:anysdui:catalog-a:1.0.0",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "UnknownComponent")
                        }
                    ),
            )
        hostStrict.apply(invalidMsg)
        assertNull(hostStrict.surfaces["surf_invalid"])
        assertTrue(
            hostStrict.emittedErrors.any {
                (it as? dev.fediim.anysdui.protocol.A2uiError.Validation)?.surfaceId ==
                    "surf_invalid"
            }
        )
    }
}
