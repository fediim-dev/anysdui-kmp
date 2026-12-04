package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.*
import kotlinx.serialization.json.*

class CatalogValidatorRuntimeTest {

    private val sampleCatalogJson =
        """
        {
          "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
          "${'$'}defs": {
            "ComponentCommon": {
              "properties": {
                "id": { "type": "string" },
                "component": { "type": "string" },
                "modifier": { "${'$'}ref": "anysdui_types.compose-material3.json#/${'$'}defs/ModifierOps" }
              },
              "required": ["id", "component"],
              "type": "object"
            },
            "DynamicString": {
              "oneOf": [
                { "type": "string" },
                { "properties": { "@path": { "type": "string" } }, "required": ["@path"], "type": "object" }
              ]
            },
            "DynamicBoolean": {
              "oneOf": [
                { "type": "boolean" },
                { "properties": { "@path": { "type": "string" } }, "required": ["@path"], "type": "object" }
              ]
            },
            "ChildList": {
              "items": { "type": "string" },
              "type": "array"
            },
            "Action": {
              "oneOf": [
                {
                  "type": "object",
                  "properties": {
                    "event": {
                      "type": "object",
                      "properties": {
                        "name": { "type": "string" },
                        "userMessage": { "${'$'}ref": "#/${'$'}defs/DynamicString" },
                        "context": { "type": "object" }
                      },
                      "required": ["name"]
                    }
                  },
                  "required": ["event"]
                },
                {
                  "type": "object",
                  "properties": {
                    "functionCall": {
                      "type": "object",
                      "properties": {
                        "@call": { "type": "string" },
                        "args": { "type": "object" }
                      },
                      "required": ["@call"]
                    }
                  },
                  "required": ["functionCall"]
                }
              ]
            }
          },
          "components": {
            "DsText": {
              "allOf": [
                { "${'$'}ref": "#/${'$'}defs/ComponentCommon" },
                {
                  "properties": {
                    "text": { "${'$'}ref": "#/${'$'}defs/DynamicString" }
                  },
                  "required": ["text"]
                }
              ]
            },
            "DsButton": {
              "allOf": [
                { "${'$'}ref": "#/${'$'}defs/ComponentCommon" },
                {
                  "properties": {
                    "variant": { "enum": ["primary", "secondary"] },
                    "enabled": { "${'$'}ref": "#/${'$'}defs/DynamicBoolean" },
                    "onClick": { "${'$'}ref": "#/${'$'}defs/Action" },
                    "content": { "${'$'}ref": "#/${'$'}defs/ChildList" }
                  }
                }
              ]
            },
            "DsCard": {
              "allOf": [
                { "${'$'}ref": "#/${'$'}defs/ComponentCommon" },
                {
                  "properties": {
                    "content": { "${'$'}ref": "#/${'$'}defs/ChildList" }
                  }
                }
              ]
            },
            "DsColumn": {
              "allOf": [
                { "${'$'}ref": "#/${'$'}defs/ComponentCommon" },
                {
                  "properties": {
                    "content": { "${'$'}ref": "#/${'$'}defs/ChildList" },
                    "spacing": { "type": "number" }
                  }
                }
              ]
            },
            "DsRow": {
              "allOf": [
                { "${'$'}ref": "#/${'$'}defs/ComponentCommon" },
                {
                  "properties": {
                    "content": { "${'$'}ref": "#/${'$'}defs/ChildList" },
                    "spacing": { "type": "number" }
                  }
                }
              ]
            }
          }
        }
        """
            .trimIndent()

    private val validator = CatalogValidator.fromJsonString(sampleCatalogJson)

    @Test
    fun testSurfaceHostAcceptsSduiValidator() {
        val sduiValidator: SduiValidator = validator
        val hostLenient =
            SurfaceHost(validator = sduiValidator, validationMode = ValidationMode.LENIENT)
        val hostStrict =
            SurfaceHost(validator = sduiValidator, validationMode = ValidationMode.STRICT)

        assertTrue(sduiValidator.canValidate("urn:anysdui:compose-material3:1.12.0-alpha03"))
        assertFalse(sduiValidator.canValidate("urn:anysdui:unknown:1.0.0"))
        assertEquals(
            listOf("urn:anysdui:compose-material3:1.12.0-alpha03"),
            sduiValidator.supportedCatalogIds,
        )

        val validMsg =
            dev.fediim.anysdui.protocol.CreateSurface(
                surfaceId = "s1",
                catalogId = "urn:anysdui:compose-material3:1.12.0-alpha03",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsText")
                            put("text", "Hello")
                        }
                    ),
            )
        hostLenient.apply(validMsg)
        assertNotNull(hostLenient.surfaces["s1"])

        val invalidMsg =
            dev.fediim.anysdui.protocol.CreateSurface(
                surfaceId = "s2",
                catalogId = "urn:anysdui:compose-material3:1.12.0-alpha03",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "NonExistent")
                        }
                    ),
            )
        hostStrict.apply(invalidMsg)
        assertNull(hostStrict.surfaces["s2"])
        assertTrue(
            hostStrict.emittedErrors.any { it is dev.fediim.anysdui.protocol.A2uiError.Validation }
        )
    }
}
