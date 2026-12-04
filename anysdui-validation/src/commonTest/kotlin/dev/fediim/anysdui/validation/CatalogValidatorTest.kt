package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import kotlin.test.*
import kotlinx.serialization.json.*

class CatalogValidatorTest {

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
          },
          "functions": {
            "openUrl": {
              "returnType": "void",
              "properties": {
                "@call": { "const": "openUrl" },
                "args": { "type": "object", "properties": { "url": { "type": "string" } }, "required": ["url"] }
              }
            }
          }
        }
        """
            .trimIndent()

    private val validator = CatalogValidator.fromJsonString(sampleCatalogJson)

    @Test
    fun testUnknownPropertyProducesValidationFailedWithPath() {
        val component = buildJsonObject {
            put("id", "btn_1")
            put("component", "DsButton")
            put("unknownProp", "bad_value")
        }

        val errors =
            validator.validateComponent(component, surfaceId = "surf_1", componentIndex = 0)
        assertEquals(1, errors.size)
        val error = errors.first()
        assertEquals("/components/0/unknownProp", error.path)
        assertEquals("surf_1", error.surfaceId)
        assertTrue(error.message.contains("Unknown property 'unknownProp'"))
    }

    @Test
    fun testMissingRequiredPropertyIsRejected() {
        val componentWithoutText = buildJsonObject {
            put("id", "txt_1")
            put("component", "DsText")
            // "text" is required
        }

        val errors =
            validator.validateComponent(
                componentWithoutText,
                surfaceId = "surf_1",
                componentIndex = 2,
            )
        assertEquals(1, errors.size)
        val error = errors.first()
        assertEquals("/components/2/text", error.path)
        assertTrue(error.message.contains("Missing required property 'text'"))
    }

    @Test
    fun testEnumPropertyWithOutOfRangeValueIsRejected() {
        val componentBadEnum = buildJsonObject {
            put("id", "btn_1")
            put("component", "DsButton")
            put("variant", "danger_unsupported")
        }

        val errors =
            validator.validateComponent(componentBadEnum, surfaceId = "surf_1", componentIndex = 1)
        assertEquals(1, errors.size)
        val error = errors.first()
        assertEquals("/components/1/variant", error.path)
        assertTrue(error.message.contains("Invalid value for enum property 'variant'"))
    }

    @Test
    fun testLenientModeRendersValidSiblingsAndReportsInvalidOne() {
        val tree =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "DsColumn")
                    put(
                        "content",
                        buildJsonArray {
                            add(JsonPrimitive("t1"))
                            add(JsonPrimitive("t2"))
                        },
                    )
                },
                buildJsonObject {
                    put("id", "t1")
                    put("component", "DsText")
                    put("text", "Valid Text 1")
                },
                buildJsonObject {
                    put("id", "t2")
                    put("component", "DsText")
                    put("text", "Valid Text 2")
                },
                buildJsonObject {
                    put("id", "invalid_comp")
                    put("component", "DsUnknownComponent")
                },
                buildJsonObject {
                    put("id", "t3")
                    put("component", "DsText")
                    put("text", "Valid Text 3")
                },
            )

        val result =
            validator.validateTree(tree, surfaceId = "surf_lenient", mode = ValidationMode.LENIENT)
        assertTrue(result.isValid)
        assertEquals(5, result.validComponents.size)
        assertEquals(1, result.errors.size)
        assertEquals("/components/3/component", result.errors.first().path)
        // Check that invalid component was replaced by placeholder
        val placeholder = result.validComponents[3]
        assertEquals("invalid_comp", placeholder["id"]?.jsonPrimitive?.content)
        assertEquals("DsText", placeholder["component"]?.jsonPrimitive?.content)
    }

    @Test
    fun testStrictModeRejectsEntireTreeOnSingleFailure() {
        val tree =
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "DsText")
                    put("text", "Valid")
                },
                buildJsonObject {
                    put("id", "bad")
                    put("component", "DsUnknown")
                },
            )

        val result =
            validator.validateTree(tree, surfaceId = "surf_strict", mode = ValidationMode.STRICT)
        assertFalse(result.isValid)
        assertTrue(result.validComponents.isEmpty())
        assertEquals(1, result.errors.size)
    }

    @Test
    fun testValidTreeFromProfileCardValidatesClean() {
        val profileCardJson =
            """
            {
              "version": "1.0",
              "createSurface": {
                "surfaceId": "surf_profile",
                "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
                "sendDataModel": false,
                "components": [
                  {
                    "id": "root",
                    "component": "DsCard",
                    "content": [
                      "column_1"
                    ]
                  },
                  {
                    "id": "column_1",
                    "component": "DsColumn",
                    "content": [
                      "text_name",
                      "text_email",
                      "row_1"
                    ]
                  },
                  {
                    "id": "text_name",
                    "component": "DsText",
                    "text": {
                      "@path": "/user/name"
                    }
                  },
                  {
                    "id": "text_email",
                    "component": "DsText",
                    "text": {
                      "@path": "/user/email"
                    }
                  },
                  {
                    "id": "row_1",
                    "component": "DsRow",
                    "content": [
                      "btn_increment"
                    ]
                  },
                  {
                    "id": "btn_increment",
                    "component": "DsButton",
                    "onClick": {
                      "event": {
                        "name": "increment"
                      }
                    },
                    "content": [
                      "btn_text"
                    ]
                  },
                  {
                    "id": "btn_text",
                    "component": "DsText",
                    "text": {
                      "@path": "/counter/value"
                    }
                  }
                ]
              }
            }
            """
                .trimIndent()

        val root = Json.parseToJsonElement(profileCardJson).jsonObject
        val createSurface = root["createSurface"]?.jsonObject!!
        val components = createSurface["components"]?.jsonArray?.map { it.jsonObject }!!

        val result =
            validator.validateTree(
                components,
                surfaceId = "surf_profile",
                mode = ValidationMode.STRICT,
            )
        assertTrue(
            result.isValid,
            "Valid profile-card tree must pass strict validation without errors",
        )
        assertTrue(result.errors.isEmpty())
        assertEquals(components.size, result.validComponents.size)
    }

    @Test
    fun testActionValidationEventAndFunctionCall() {
        val validator = CatalogValidator.fromJsonString(sampleCatalogJson)

        // Valid event action
        val eventBtn = buildJsonObject {
            put("id", "btn_1")
            put("component", "DsButton")
            put(
                "onClick",
                buildJsonObject {
                    put(
                        "event",
                        buildJsonObject {
                            put("name", "submit")
                            put(
                                "context",
                                buildJsonObject {
                                    put("email", buildJsonObject { put("@path", "/form/email") })
                                },
                            )
                        },
                    )
                },
            )
        }
        val eventRes = validator.validateTree(listOf(eventBtn), "surf_1", ValidationMode.STRICT)
        assertTrue(eventRes.isValid)
        assertTrue(eventRes.errors.isEmpty())

        // Valid functionCall action
        val fnBtn = buildJsonObject {
            put("id", "btn_2")
            put("component", "DsButton")
            put(
                "onClick",
                buildJsonObject {
                    put(
                        "functionCall",
                        buildJsonObject {
                            put("@call", "openUrl")
                            put(
                                "args",
                                buildJsonObject {
                                    put("url", "https://example.com")
                                },
                            )
                        },
                    )
                },
            )
        }
        val fnRes = validator.validateTree(listOf(fnBtn), "surf_1", ValidationMode.STRICT)
        assertTrue(fnRes.isValid)
        assertTrue(fnRes.errors.isEmpty())

        // Invalid action (missing event and functionCall)
        val invalidBtn = buildJsonObject {
            put("id", "btn_3")
            put("component", "DsButton")
            put(
                "onClick",
                buildJsonObject {
                    put("unknownKey", "invalid")
                },
            )
        }
        val errors =
            validator.validateComponent(invalidBtn, surfaceId = "surf_1", componentIndex = 0)
        assertEquals(1, errors.size)
        assertEquals("/components/0/onClick", errors.first().path)
    }

    private fun buttonWithEventKey(key: String, value: JsonElement) = buildJsonObject {
        put("id", "btn_removed")
        put("component", "DsButton")
        put(
            "onClick",
            buildJsonObject {
                put(
                    "event",
                    buildJsonObject {
                        put("name", "submit")
                        put(key, value)
                    },
                )
            },
        )
    }

    private fun assertEventKeyRejectedInStrict(key: String, value: JsonElement) {
        val result =
            validator.validateTree(
                listOf(buttonWithEventKey(key, value)),
                "surf_1",
                ValidationMode.STRICT,
            )
        assertFalse(result.isValid, "event.$key must be rejected, not dropped")
        val error = result.errors.single()
        assertEquals("/components/0/onClick/event/$key", error.path)
        assertTrue(error.message.contains("not supported in protocol version 1.0"), error.message)
    }

    @Test
    fun testEventWantResponseIsRejectedInStrict() {
        assertEventKeyRejectedInStrict("wantResponse", JsonPrimitive(true))
    }

    @Test
    fun testEventResponsePathIsRejectedInStrict() {
        assertEventKeyRejectedInStrict("responsePath", JsonPrimitive("/form/status"))
    }

    @Test
    fun testEventActionIdIsRejectedInStrict() {
        assertEventKeyRejectedInStrict("actionId", JsonPrimitive("act_1"))
    }

    /**
     * #423: the removed event keys are checked in every mode, so LENIENT replaces the component
     * with its placeholder.
     */
    @Test
    fun testARemovedEventKeyMakesTheComponentAPlaceholderInLenient() {
        val button = buttonWithEventKey("wantResponse", JsonPrimitive(true))
        val result = validator.validateTree(listOf(button), "surf_1", ValidationMode.LENIENT)

        assertTrue(result.isValid)
        assertEquals("/components/0/onClick/event/wantResponse", result.errors.single().path)
        val placeholder = result.validComponents.single()
        assertEquals(button["id"], placeholder["id"])
        assertTrue(
            placeholder["component"] != button["component"] && placeholder["onClick"] == null,
            "$placeholder",
        )
    }

    /**
     * v1.0 DynamicValue admits a plain object (neither a path binding nor a call); FN-01 already
     * accepts it.
     */
    @Test
    fun testPlainObjectInDynamicValueSlotIsAccepted() {
        val dynamicValue =
            "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/DynamicValue"
        val catalog =
            CatalogValidator.fromJsonString(
                """
            {
              "catalogId": "urn:test:dv:1.0.0",
              "components": {
                "Pick": { "type": "object", "properties": { "value": { "${'$'}ref": "$dynamicValue" } }, "required": [] }
              }
            }
            """
                    .trimIndent()
            )
        val pick = buildJsonObject {
            put("id", "p")
            put("component", "Pick")
            put(
                "value",
                buildJsonObject {
                    put("street", "Main")
                    put("number", 1)
                },
            )
        }

        val result = catalog.validateTree(listOf(pick), "s", ValidationMode.STRICT)

        assertTrue(result.isValid, "Got ${result.errors}")
    }

    @Test
    fun testLenientModeUsesTextPlaceholderWhenCatalogDefinesTextNotDsText() {
        val basicCatalogJson =
            """
            {
              "catalogId": "urn:anysdui:basic:1.0.0",
              "${'$'}defs": {},
              "components": {
                "Text": {
                  "properties": {
                    "id": { "type": "string" },
                    "component": { "type": "string" },
                    "text": { "type": "string" }
                  },
                  "required": ["id", "component"],
                  "type": "object"
                }
              }
            }
            """
                .trimIndent()
        val basicValidator = CatalogValidator.fromJsonString(basicCatalogJson)
        val tree =
            listOf(
                buildJsonObject {
                    put("id", "invalid_1")
                    put("component", "UnknownWidget")
                }
            )
        val result =
            basicValidator.validateTree(
                tree,
                surfaceId = "surf_basic",
                mode = ValidationMode.LENIENT,
            )
        assertEquals(1, result.validComponents.size)
        val placeholder = result.validComponents.first()
        assertEquals("invalid_1", (placeholder["id"] as? JsonPrimitive)?.content)
        assertEquals("Text", (placeholder["component"] as? JsonPrimitive)?.content)
    }

    @Test
    fun testPlaceholderDiscoveryOrder() {
        fun makeValidator(componentNames: List<String>): CatalogValidator {
            val comps = componentNames.associateWith { name ->
                CatalogValidator.ComponentDefinition(
                    name = name,
                    properties = emptyMap(),
                    required = setOf("id", "component"),
                )
            }
            return CatalogValidator("urn:test", comps)
        }

        val invalidTree =
            listOf(
                buildJsonObject {
                    put("id", "bad")
                    put("component", "BadComp")
                }
            )

        // 1. Text wins over DsText when both exist
        val valBoth = makeValidator(listOf("Text", "DsText"))
        assertEquals(
            "Text",
            (valBoth
                    .validateTree(invalidTree, "s", ValidationMode.LENIENT)
                    .validComponents
                    .first()["component"]
                    as? JsonPrimitive)
                ?.content,
        )

        // 2. DsText is used when only DsText exists
        val valDsOnly = makeValidator(listOf("DsText", "Button"))
        assertEquals(
            "DsText",
            (valDsOnly
                    .validateTree(invalidTree, "s", ValidationMode.LENIENT)
                    .validComponents
                    .first()["component"]
                    as? JsonPrimitive)
                ?.content,
        )

        // 3. Name containing 'Text' used when neither Text nor DsText exist
        val valCustomText = makeValidator(listOf("CustomTextView", "Button"))
        assertEquals(
            "CustomTextView",
            (valCustomText
                    .validateTree(invalidTree, "s", ValidationMode.LENIENT)
                    .validComponents
                    .first()["component"]
                    as? JsonPrimitive)
                ?.content,
        )

        // 4. Fallback to Text when no text component exists in catalog
        val valNone = makeValidator(listOf("Button", "Image"))
        assertEquals(
            "Text",
            (valNone
                    .validateTree(invalidTree, "s", ValidationMode.LENIENT)
                    .validComponents
                    .first()["component"]
                    as? JsonPrimitive)
                ?.content,
        )
    }

    /**
     * #209: an undeclared property is recoverable in LENIENT — the node keeps rendering without it.
     *
     * Before #209 any error, including this one, replaced the whole component with a text
     * placeholder, discarding correct content over one stray key.
     */
    @Test
    fun testLenientDropsAnUndeclaredPropertyAndKeepsTheComponent() {
        val component = buildJsonObject {
            put("id", "btn_1")
            put("component", "DsButton")
            put("variant", "primary")
            put("contentColour", "typo")
        }

        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.LENIENT)

        assertTrue(result.isValid, "a recoverable node leaves the tree renderable")
        assertEquals(1, result.validComponents.size)
        val kept = result.validComponents.first()
        assertEquals(
            "DsButton",
            kept["component"]?.jsonPrimitive?.content,
            "the component is kept, not placeheld",
        )
        assertEquals(
            "primary",
            kept["variant"]?.jsonPrimitive?.content,
            "declared properties survive",
        )
        assertFalse(kept.containsKey("contentColour"), "the undeclared property is dropped")
        assertEquals(1, result.errors.size, "dropping is diagnosed, never silent")
        assertTrue(result.errors.first().message.contains("Unknown property 'contentColour'"))
    }

    /** #209: a fault that is not an undeclared property still placeholders the node. */
    @Test
    fun testLenientStillPlaceholdsOnANonDroppableError() {
        val component = buildJsonObject {
            put("id", "btn_1")
            put("component", "NoSuchComponent")
        }

        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.LENIENT)

        assertEquals(1, result.validComponents.size)
        val placeholder = result.validComponents.first()
        assertTrue(
            placeholder["text"]?.jsonPrimitive?.content?.startsWith("[Error:") == true,
            "an unknown component is not recoverable by dropping a property",
        )
    }

    /**
     * #209: a node with both a droppable and a fatal fault is fatal — recovery never hides the
     * worse one.
     */
    @Test
    fun testLenientPlaceholdsWhenADroppableErrorAccompaniesAFatalOne() {
        val component = buildJsonObject {
            put("id", "btn_1")
            put("component", "DsButton")
            put("variant", "notAVariant")
            put("contentColour", "typo")
        }

        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.LENIENT)

        assertEquals(2, result.errors.size, "both faults are reported")
        val only = result.validComponents.single()
        assertTrue(
            only["text"]?.jsonPrimitive?.content?.startsWith("[Error:") == true,
            "an invalid enum value is fatal even alongside a droppable undeclared property",
        )
    }

    /** #209 / DoD 2: STRICT rejects the typo and accepts the correct spelling. */
    @Test
    fun testStrictRejectsTheTypoAndAcceptsTheCorrectSpelling() {
        val typo = buildJsonObject {
            put("id", "btn_1")
            put("component", "DsButton")
            put("variant", "primary")
            put("contentColour", "primary")
        }
        val correct = buildJsonObject {
            put("id", "btn_1")
            put("component", "DsButton")
            put("variant", "primary")
        }

        val rejected = validator.validateTree(listOf(typo), "surf_1", ValidationMode.STRICT)
        assertFalse(rejected.isValid, "STRICT must reject an undeclared property")
        assertTrue(rejected.validComponents.isEmpty())
        assertEquals(
            "/components/0/contentColour",
            rejected.errors.first().path,
            "the offending property is named",
        )

        val accepted = validator.validateTree(listOf(correct), "surf_1", ValidationMode.STRICT)
        assertTrue(accepted.isValid, "the correctly spelled node must still validate")
    }

    /**
     * #209: a property name containing `/` must not confuse the recovery into dropping the wrong
     * key.
     *
     * The error path is `"$basePath/${pointerSegment(propName)}"`: the raw JSON key escaped as one
     * RFC 6901 segment, so an undeclared `"a/variant"` is reported at `…/a~1variant`. Before
     * the escape its path ended in a declared name, which a trailing-segment split cannot tell
     * apart, and the first implementation did exactly that: it left `"a/variant"` in place and
     * stripped the legitimate `"variant"`.
     */
    @Test
    fun testLenientDoesNotMisresolveAPropertyNameContainingASlash() {
        val component = buildJsonObject {
            put("id", "btn_1")
            put("component", "DsButton")
            put("variant", "primary")
            put("a/variant", "undeclared, and its path ends in a declared name")
        }

        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.LENIENT)

        val kept = result.validComponents.single()
        assertEquals(
            "primary",
            kept["variant"]?.jsonPrimitive?.content,
            "the declared property must survive — it is not the one that was rejected",
        )
        assertFalse(
            kept.containsKey("a/variant"),
            "the undeclared property must actually be dropped",
        )
    }

    /**
     * #741: an undeclared key is written into the error path as one RFC 6901 segment (`/` as `~1`,
     * `~` as `~0`), and LENIENT decodes it to drop exactly that key.
     */
    @Test
    fun testAnUndeclaredKeyIsEscapedInItsPathAndLenientDropsExactlyIt() {
        fun button(vararg extra: Pair<String, String>) = buildJsonObject {
            put("id", "btn_1")
            put("component", "DsButton")
            put("variant", "primary")
            for ((key, value) in extra) put(key, value)
        }

        val strict =
            validator.validateTree(
                listOf(button("a/b" to "x", "~x" to "y")),
                "surf_1",
                ValidationMode.STRICT,
            )
        assertEquals(
            setOf("/components/0/a~1b", "/components/0/~0x"),
            strict.errors.map { it.path }.toSet(),
        )

        // The escaped path is what the test above does not pin: the key `a/variant` ends in a
        // declared name.
        val slash = button("a/variant" to "x")
        assertEquals(
            listOf("/components/0/a~1variant"),
            validator.validateTree(listOf(slash), "surf_1", ValidationMode.STRICT).errors.map {
                it.path
            },
        )
        val keptSlash =
            validator
                .validateTree(listOf(slash), "surf_1", ValidationMode.LENIENT)
                .validComponents
                .single()
        assertEquals(setOf("id", "component", "variant"), keptSlash.keys)

        // A key that spells an escape is escaped itself, and only it is dropped.
        val spelled = button("a~1variant" to "x")
        assertEquals(
            listOf("/components/0/a~01variant"),
            validator.validateTree(listOf(spelled), "surf_1", ValidationMode.STRICT).errors.map {
                it.path
            },
        )
        val keptSpelled =
            validator
                .validateTree(listOf(spelled), "surf_1", ValidationMode.LENIENT)
                .validComponents
                .single()
        assertEquals(setOf("id", "component", "variant"), keptSpelled.keys)
    }

    /** #204 DoD 1: STRICT rejects unknown op with path pointing at offending op index. */
    @Test
    fun testStrictRejectsUnknownModifierOp() {
        val component = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "blur")
                            put("radius", 4)
                        }
                    )
                },
            )
        }
        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.STRICT)
        assertFalse(result.isValid)
        assertTrue(result.validComponents.isEmpty())
        val error = result.errors.single()
        assertEquals("/components/0/modifier/0", error.path)
        assertTrue(error.message.contains("Unknown modifier op type: 'blur'"))
    }

    /** #204 DoD 1: STRICT rejects wrong field type with path pointing at offending op index. */
    @Test
    fun testStrictRejectsWrongFieldTypeInModifierOp() {
        val component = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "padding")
                            put("all", "16px")
                        }
                    )
                },
            )
        }
        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.STRICT)
        assertFalse(result.isValid)
        assertTrue(result.validComponents.isEmpty())
        val error = result.errors.single()
        assertEquals("/components/0/modifier/0", error.path)
        assertTrue(error.message.contains("Invalid value for 'padding.all'"))
    }

    /** #204 DoD 1: STRICT rejects malformed hex color with path pointing at offending op index. */
    @Test
    fun testStrictRejectsMalformedHexColorInBackgroundModifier() {
        val component = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "background")
                            put(
                                "color",
                                buildJsonObject {
                                    put("type", "color")
                                    put("value", "#12")
                                },
                            )
                        }
                    )
                },
            )
        }
        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.STRICT)
        assertFalse(result.isValid)
        assertTrue(result.validComponents.isEmpty())
        val error = result.errors.single()
        assertEquals("/components/0/modifier/0", error.path)
        assertTrue(error.message.contains("Malformed hex color '#12'"))
    }

    /** #204 DoD 1: STRICT rejects unknown color token with path pointing at offending op index. */
    @Test
    fun testStrictRejectsUnknownColorTokenInBackgroundModifier() {
        val component = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "background")
                            put(
                                "color",
                                buildJsonObject {
                                    put("type", "color")
                                    put("value", "notAToken")
                                },
                            )
                        }
                    )
                },
            )
        }
        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.STRICT)
        assertFalse(result.isValid)
        assertTrue(result.validComponents.isEmpty())
        val error = result.errors.single()
        assertEquals("/components/0/modifier/0", error.path)
        assertTrue(error.message.contains("Unknown color token 'notAToken'"))
    }

    /** #204 DoD 1: STRICT rejects clickable with invalid action missing event/functionCall. */
    @Test
    fun testStrictRejectsClickableWithInvalidAction() {
        val component = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "clickable")
                            put("action", buildJsonObject {})
                        }
                    )
                },
            )
        }
        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.STRICT)
        assertFalse(result.isValid)
        assertTrue(result.validComponents.isEmpty())
        val error = result.errors.single()
        assertEquals("/components/0/modifier/0", error.path)
        assertTrue(error.message.contains("Action must specify either 'event' or 'functionCall'"))
    }

    /** #204 Task 4: STRICT rejects modifier ops exceeding the 32-op cap. */
    @Test
    fun testStrictRejectsModifierOpsExceedingCap() {
        val component = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    repeat(33) {
                        add(buildJsonObject { put("type", "fillMaxWidth") })
                    }
                },
            )
        }
        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.STRICT)
        assertFalse(result.isValid)
        assertTrue(result.validComponents.isEmpty())
        val error = result.errors.first { it.path == "/components/0/modifier" }
        assertTrue(
            error.message.contains("Modifier ops count (33) exceeds maximum allowed limit (32)")
        )
    }

    /**
     * #204 DoD 3: In LENIENT mode, the same 5 invalid payloads strip only the offending op and keep
     * the node.
     */
    @Test
    fun testLenientDropsOnlyOffendingModifierOpAndKeepsNode() {
        val badOps =
            listOf(
                buildJsonObject {
                    put("type", "blur")
                    put("radius", 4)
                },
                buildJsonObject {
                    put("type", "padding")
                    put("all", "16px")
                },
                buildJsonObject {
                    put("type", "background")
                    put(
                        "color",
                        buildJsonObject {
                            put("type", "color")
                            put("value", "#12")
                        },
                    )
                },
                buildJsonObject {
                    put("type", "background")
                    put(
                        "color",
                        buildJsonObject {
                            put("type", "color")
                            put("value", "notAToken")
                        },
                    )
                },
                buildJsonObject {
                    put("type", "clickable")
                    put("action", buildJsonObject {})
                },
            )

        for (badOp in badOps) {
            val component = buildJsonObject {
                put("id", "card_1")
                put("component", "DsCard")
                put(
                    "modifier",
                    buildJsonArray {
                        add(buildJsonObject { put("type", "fillMaxWidth") })
                        add(badOp)
                        add(buildJsonObject { put("type", "fillMaxHeight") })
                    },
                )
            }

            val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.LENIENT)
            assertEquals(1, result.errors.size, "Error must be reported for bad op: $badOp")
            assertEquals(1, result.validComponents.size, "Component must be kept")
            val kept = result.validComponents.single()
            assertEquals("card_1", kept["id"]?.jsonPrimitive?.content)
            assertEquals("DsCard", kept["component"]?.jsonPrimitive?.content)

            val modifierArray = kept["modifier"]?.jsonArray
            assertNotNull(modifierArray, "modifier array must be retained")
            assertEquals(
                2,
                modifierArray.size,
                "Offending op must be stripped while 2 valid ops remain",
            )
            assertEquals(
                "fillMaxWidth",
                modifierArray[0].jsonObject["type"]?.jsonPrimitive?.content,
            )
            assertEquals(
                "fillMaxHeight",
                modifierArray[1].jsonObject["type"]?.jsonPrimitive?.content,
            )
        }
    }

    /**
     * #204 DoD 3: In LENIENT mode, dropping the sole offending modifier op leaves an empty modifier
     * array.
     */
    @Test
    fun testLenientDropsSoleOffendingModifierOpAndKeepsNode() {
        val component = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "blur")
                            put("radius", 4)
                        }
                    )
                },
            )
        }

        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.LENIENT)
        assertEquals(1, result.errors.size)
        assertEquals(1, result.validComponents.size)
        val kept = result.validComponents.single()
        assertEquals("card_1", kept["id"]?.jsonPrimitive?.content)
        assertEquals("DsCard", kept["component"]?.jsonPrimitive?.content)
        val modifierArray = kept["modifier"]?.jsonArray
        assertNotNull(modifierArray)
        assertTrue(modifierArray.isEmpty(), "modifier array must be empty after dropping sole op")
    }

    /**
     * In LENIENT mode, an undeclared property on a modifier op strips the op and keeps the node.
     */
    @Test
    fun testLenientDropsModifierOpWithUndeclaredPropertyAndKeepsNode() {
        val component = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(buildJsonObject { put("type", "fillMaxWidth") })
                    add(
                        buildJsonObject {
                            put("type", "padding")
                            put("all", 16.0)
                            put("undeclaredKey", "unexpected")
                        }
                    )
                    add(buildJsonObject { put("type", "fillMaxHeight") })
                },
            )
        }

        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.LENIENT)
        assertEquals(1, result.errors.size)
        assertEquals(1, result.validComponents.size)
        val kept = result.validComponents.single()
        assertEquals("card_1", kept["id"]?.jsonPrimitive?.content)
        val modifierArray = kept["modifier"]?.jsonArray
        assertNotNull(modifierArray)
        assertEquals(2, modifierArray.size)
        assertEquals("fillMaxWidth", modifierArray[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("fillMaxHeight", modifierArray[1].jsonObject["type"]?.jsonPrimitive?.content)
    }

    /** #204 DoD 2: All 11 declared modifier operation types validate in STRICT mode. */
    @Test
    fun testStrictAcceptsAllDeclaredModifierOpTypes() {
        val allOps = buildJsonArray {
            add(
                buildJsonObject {
                    put("type", "padding")
                    put("all", 8.0)
                    put("horizontal", 4.0)
                    put("vertical", 4.0)
                    put("start", 2.0)
                    put("top", 2.0)
                    put("end", 2.0)
                    put("bottom", 2.0)
                }
            )
            add(buildJsonObject { put("type", "fillMaxWidth") })
            add(buildJsonObject { put("type", "fillMaxHeight") })
            add(buildJsonObject { put("type", "fillMaxSize") })
            add(
                buildJsonObject {
                    put("type", "size")
                    put("width", 100.0)
                    put("height", 50.0)
                }
            )
            add(
                buildJsonObject {
                    put("type", "background")
                    put(
                        "color",
                        buildJsonObject {
                            put("type", "color")
                            put("value", "primary")
                        },
                    )
                }
            )
            add(
                buildJsonObject {
                    put("type", "clickable")
                    put(
                        "action",
                        buildJsonObject {
                            put(
                                "event",
                                buildJsonObject {
                                    put("name", "onCardClick")
                                },
                            )
                        },
                    )
                }
            )
            add(
                buildJsonObject {
                    put("type", "weight")
                    put("weight", 1.5)
                    put("fill", true)
                }
            )
            add(
                buildJsonObject {
                    put("type", "alignHorizontally")
                    put("alignment", "CenterHorizontally")
                }
            )
            add(
                buildJsonObject {
                    put("type", "alignVertically")
                    put("alignment", "CenterVertically")
                }
            )
            add(
                buildJsonObject {
                    put("type", "align")
                    put("alignment", "Center")
                }
            )
        }

        val component = buildJsonObject {
            put("id", "card_1")
            put("component", "DsCard")
            put("modifier", allOps)
        }

        val result = validator.validateTree(listOf(component), "surf_1", ValidationMode.STRICT)
        assertTrue(
            result.isValid,
            "All declared op types must validate in STRICT mode: ${result.errors}",
        )
        assertEquals(1, result.validComponents.size)
        assertTrue(result.errors.isEmpty())
    }

    @Test
    fun testColorRefValidationWithAlpha() {
        val validAlpha = buildJsonObject {
            put("type", "color")
            put("value", "primary")
            put("alpha", 0.5)
        }
        val errors1 = validator.validateColorRef(validAlpha)
        assertTrue(errors1.isEmpty(), "Valid ColorRef with alpha must produce 0 errors: $errors1")

        val negativeAlpha = buildJsonObject {
            put("type", "color")
            put("value", "primary")
            put("alpha", -0.1)
        }
        val errors2 = validator.validateColorRef(negativeAlpha)
        assertEquals(1, errors2.size)
        assertTrue(
            errors2.first().message.contains("alpha' must be a finite number between 0.0 and 1.0")
        )

        val excessiveAlpha = buildJsonObject {
            put("type", "color")
            put("value", "primary")
            put("alpha", 1.5)
        }
        val errors3 = validator.validateColorRef(excessiveAlpha)
        assertEquals(1, errors3.size)
        assertTrue(
            errors3.first().message.contains("alpha' must be a finite number between 0.0 and 1.0")
        )

        // Invalid: non-string value
        val numColor =
            validator.validateColorRef(
                buildJsonObject {
                    put("type", "color")
                    put("value", 123)
                }
            )
        assertEquals(1, numColor.size)
        assertTrue(numColor.first().message.contains("ColorRef 'value' must be a string"))
    }

    @Test
    fun testTypographyAndIconTokenStringValidation() {
        val numTypo =
            validator.validateTypographyRef(
                buildJsonObject {
                    put("type", "typography")
                    put("value", 123)
                }
            )
        assertEquals(1, numTypo.size)
        assertTrue(numTypo.first().message.contains("TypographyRef 'value' must be a string"))

        val numIcon =
            validator.validateIconRef(
                buildJsonObject {
                    put("type", "icon")
                    put("value", 123)
                }
            )
        assertEquals(1, numIcon.size)
        assertTrue(numIcon.first().message.contains("IconRef 'value' must be a string"))
    }

    @Test
    fun testDimenRefValidation() {
        assertTrue(validator.validateDimenRef(JsonPrimitive(16.0)).isEmpty())
        assertTrue(validator.validateDimenRef(JsonPrimitive(0)).isEmpty())
        assertTrue(
            validator
                .validateDimenRef(
                    buildJsonObject {
                        put("type", "dimen")
                        put("value", "spacing.medium")
                    }
                )
                .isEmpty()
        )

        // Invalid: negative
        val neg = validator.validateDimenRef(JsonPrimitive(-5.0))
        assertEquals(1, neg.size)
        assertTrue(neg.first().message.contains("must be a non-negative finite number"))

        // Invalid: missing value
        val missingVal = validator.validateDimenRef(buildJsonObject { put("type", "dimen") })
        assertEquals(1, missingVal.size)
        assertTrue(missingVal.first().message.contains("Expected DimenRef object"))

        // Invalid: non-string token value
        val numToken =
            validator.validateDimenRef(
                buildJsonObject {
                    put("type", "dimen")
                    put("value", 123)
                }
            )
        assertEquals(1, numToken.size)
        assertTrue(numToken.first().message.contains("Expected DimenRef object"))

        // Invalid: wrong type
        val wrongType =
            validator.validateDimenRef(
                buildJsonObject {
                    put("type", "elevation")
                    put("value", "spacing")
                }
            )
        assertEquals(1, wrongType.size)

        // Invalid: string primitive
        val strPrim = validator.validateDimenRef(JsonPrimitive("16dp"))
        assertEquals(1, strPrim.size)
    }

    @Test
    fun testElevationRefValidation() {
        assertTrue(validator.validateElevationRef(JsonPrimitive(4.0)).isEmpty())
        assertTrue(validator.validateElevationRef(JsonPrimitive(0)).isEmpty())
        assertTrue(
            validator
                .validateElevationRef(
                    buildJsonObject {
                        put("type", "elevation")
                        put("value", "card.default")
                    }
                )
                .isEmpty()
        )

        // Invalid: negative
        val neg = validator.validateElevationRef(JsonPrimitive(-1.0))
        assertEquals(1, neg.size)
        assertTrue(neg.first().message.contains("must be a non-negative finite number"))

        // Invalid: missing value
        val missingVal =
            validator.validateElevationRef(buildJsonObject { put("type", "elevation") })
        assertEquals(1, missingVal.size)

        // Invalid: non-string token value
        val numToken =
            validator.validateElevationRef(
                buildJsonObject {
                    put("type", "elevation")
                    put("value", 123)
                }
            )
        assertEquals(1, numToken.size)
        assertTrue(numToken.first().message.contains("Expected ElevationRef object"))
    }

    @Test
    fun testShapeRefValidation() {
        // Token
        assertTrue(
            validator
                .validateShapeRef(
                    buildJsonObject {
                        put("type", "shape")
                        put("value", "button.shape")
                    }
                )
                .isEmpty()
        )

        // RoundedCorner all
        assertTrue(
            validator
                .validateShapeRef(
                    buildJsonObject {
                        put("type", "roundedCorner")
                        put("all", 8.0)
                    }
                )
                .isEmpty()
        )

        // RoundedCorner per-corner
        assertTrue(
            validator
                .validateShapeRef(
                    buildJsonObject {
                        put("type", "roundedCorner")
                        put("topStart", 4.0)
                        put("topEnd", 4.0)
                        put("bottomStart", 0.0)
                        put("bottomEnd", 0.0)
                    }
                )
                .isEmpty()
        )

        // Circle
        assertTrue(validator.validateShapeRef(buildJsonObject { put("type", "circle") }).isEmpty())

        // Rectangle
        assertTrue(
            validator.validateShapeRef(buildJsonObject { put("type", "rectangle") }).isEmpty()
        )

        // Invalid: negative radius
        val negCorner =
            validator.validateShapeRef(
                buildJsonObject {
                    put("type", "roundedCorner")
                    put("all", -2.0)
                }
            )
        assertEquals(1, negCorner.size)
        assertTrue(negCorner.first().message.contains("must be a non-negative finite number"))

        // Invalid: non-string token value
        val numShape =
            validator.validateShapeRef(
                buildJsonObject {
                    put("type", "shape")
                    put("value", 123)
                }
            )
        assertEquals(1, numShape.size)
        assertTrue(numShape.first().message.contains("requires non-empty string property 'value'"))

        // Invalid: unknown shape type
        val unknownShape = validator.validateShapeRef(buildJsonObject { put("type", "oval") })
        assertEquals(1, unknownShape.size)
        assertTrue(unknownShape.first().message.contains("Unknown or missing ShapeRef 'type'"))
    }

    @Test
    fun testBrushRefValidation() {
        // Solid
        assertTrue(
            validator
                .validateBrushRef(
                    buildJsonObject {
                        put("type", "solid")
                        put(
                            "color",
                            buildJsonObject {
                                put("type", "color")
                                put("value", "primary")
                            },
                        )
                    }
                )
                .isEmpty()
        )

        // LinearGradient
        assertTrue(
            validator
                .validateBrushRef(
                    buildJsonObject {
                        put("type", "linearGradient")
                        put(
                            "colors",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("type", "color")
                                        put("value", "primary")
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put("type", "color")
                                        put("value", "secondary")
                                    }
                                )
                            },
                        )
                        put("angleDegrees", 45.0)
                    }
                )
                .isEmpty()
        )

        // RadialGradient
        assertTrue(
            validator
                .validateBrushRef(
                    buildJsonObject {
                        put("type", "radialGradient")
                        put(
                            "colors",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("type", "color")
                                        put("value", "primary")
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put("type", "color")
                                        put("value", "secondary")
                                    }
                                )
                            },
                        )
                        put("radius", 100.0)
                    }
                )
                .isEmpty()
        )

        // SweepGradient
        assertTrue(
            validator
                .validateBrushRef(
                    buildJsonObject {
                        put("type", "sweepGradient")
                        put(
                            "colors",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("type", "color")
                                        put("value", "primary")
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put("type", "color")
                                        put("value", "secondary")
                                    }
                                )
                            },
                        )
                        put(
                            "stops",
                            buildJsonArray {
                                add(JsonPrimitive(0.0))
                                add(JsonPrimitive(1.0))
                            },
                        )
                    }
                )
                .isEmpty()
        )

        // Invalid: solid missing color
        val missingColor = validator.validateBrushRef(buildJsonObject { put("type", "solid") })
        assertEquals(1, missingColor.size)

        // Invalid: linearGradient < 2 colors
        val singleColor =
            validator.validateBrushRef(
                buildJsonObject {
                    put("type", "linearGradient")
                    put(
                        "colors",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "color")
                                    put("value", "primary")
                                }
                            )
                        },
                    )
                }
            )
        assertEquals(1, singleColor.size)
        assertTrue(singleColor.first().message.contains("at least 2 ColorRefs"))

        // Invalid: stops out of bounds
        val badStops =
            validator.validateBrushRef(
                buildJsonObject {
                    put("type", "linearGradient")
                    put(
                        "colors",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "color")
                                    put("value", "primary")
                                }
                            )
                            add(
                                buildJsonObject {
                                    put("type", "color")
                                    put("value", "secondary")
                                }
                            )
                        },
                    )
                    put(
                        "stops",
                        buildJsonArray {
                            add(JsonPrimitive(-0.5))
                            add(JsonPrimitive(1.5))
                        },
                    )
                }
            )
        assertTrue(badStops.isNotEmpty())

        // Invalid: stops length mismatch
        val stopsMismatch =
            validator.validateBrushRef(
                buildJsonObject {
                    put("type", "linearGradient")
                    put(
                        "colors",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "color")
                                    put("value", "primary")
                                }
                            )
                            add(
                                buildJsonObject {
                                    put("type", "color")
                                    put("value", "secondary")
                                }
                            )
                        },
                    )
                    put(
                        "stops",
                        buildJsonArray {
                            add(JsonPrimitive(0.0))
                            add(JsonPrimitive(0.5))
                            add(JsonPrimitive(1.0))
                        },
                    )
                }
            )
        assertEquals(1, stopsMismatch.size)
        assertTrue(
            stopsMismatch.first().message.contains("length (3) must match 'colors' length (2)")
        )
    }

    @Test
    fun testTextStyleOverrideValidation() {
        // Empty object is valid (all fields optional)
        assertTrue(validator.validateTextStyleOverride(buildJsonObject {}).isEmpty())

        // Fully specified valid
        assertTrue(
            validator
                .validateTextStyleOverride(
                    buildJsonObject {
                        put(
                            "base",
                            buildJsonObject {
                                put("type", "typography")
                                put("value", "titleLarge")
                            },
                        )
                        put(
                            "color",
                            buildJsonObject {
                                put("type", "color")
                                put("value", "primary")
                            },
                        )
                        put("fontSize", 16.0)
                        put("fontWeight", 600)
                        put("letterSpacing", 0.5)
                        put("lineHeight", 24.0)
                        put("fontFamily", "brandSans")
                        put("textAlign", "Center")
                        put("textDecoration", "Underline")
                        put("overflow", "Ellipsis")
                        put("maxLines", 2)
                    }
                )
                .isEmpty()
        )

        // Invalid fontSize <= 0
        val badFont = validator.validateTextStyleOverride(buildJsonObject { put("fontSize", -1.0) })
        assertEquals(1, badFont.size)
        assertTrue(
            badFont.first().message.contains("fontSize' must be a strictly positive finite number")
        )

        val zeroFont = validator.validateTextStyleOverride(buildJsonObject { put("fontSize", 0.0) })
        assertEquals(1, zeroFont.size)
        assertTrue(
            zeroFont.first().message.contains("fontSize' must be a strictly positive finite number")
        )

        // Invalid fontFamily
        val numFamily =
            validator.validateTextStyleOverride(buildJsonObject { put("fontFamily", 123) })
        assertEquals(1, numFamily.size)
        assertTrue(numFamily.first().message.contains("fontFamily' must be a non-empty string"))

        val emptyFamily =
            validator.validateTextStyleOverride(buildJsonObject { put("fontFamily", "") })
        assertEquals(1, emptyFamily.size)
        assertTrue(emptyFamily.first().message.contains("fontFamily' must be a non-empty string"))

        // Invalid fontWeight out of 100..900
        val badWeight =
            validator.validateTextStyleOverride(buildJsonObject { put("fontWeight", 50) })
        assertEquals(1, badWeight.size)
        assertTrue(
            badWeight.first().message.contains("fontWeight' must be an integer between 100 and 900")
        )

        // Invalid maxLines < 1
        val badMaxLines =
            validator.validateTextStyleOverride(buildJsonObject { put("maxLines", 0) })
        assertEquals(1, badMaxLines.size)
        assertTrue(badMaxLines.first().message.contains("maxLines' must be an integer >= 1"))

        // Invalid textAlign enum
        val badAlign =
            validator.validateTextStyleOverride(buildJsonObject { put("textAlign", "Justified") })
        assertEquals(1, badAlign.size)

        // Invalid undeclared property
        val extraProp =
            validator.validateTextStyleOverride(buildJsonObject { put("unknownKey", 42) })
        assertEquals(1, extraProp.size)
        assertTrue(extraProp.first().message.contains("Undeclared property 'unknownKey'"))
    }

    @Test
    fun testValueRefStrictRejectionAndLenientRecoveryInTree() {
        val catalogWithRefs =
            """
            {
              "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
              "${'$'}defs": {
                "ComponentCommon": {
                  "properties": {
                    "id": { "type": "string" },
                    "component": { "type": "string" }
                  },
                  "required": ["id", "component"],
                  "type": "object"
                }
              },
              "components": {
                "DsBox": {
                  "allOf": [
                    { "${'$'}ref": "#/${'$'}defs/ComponentCommon" },
                    {
                      "properties": {
                        "padding": { "${'$'}ref": "anysdui_types.compose-material3.json#/${'$'}defs/DimenRef" },
                        "shape": { "${'$'}ref": "anysdui_types.compose-material3.json#/${'$'}defs/ShapeRef" },
                        "style": { "${'$'}ref": "anysdui_types.compose-material3.json#/${'$'}defs/TextStyleOverride" }
                      }
                    }
                  ]
                },
                "DsText": {
                  "allOf": [
                    { "${'$'}ref": "#/${'$'}defs/ComponentCommon" },
                    {
                      "properties": {
                        "text": { "type": "string" }
                      },
                      "required": ["text"]
                    }
                  ]
                }
              }
            }
            """
                .trimIndent()

        val valWithRefs = CatalogValidator.fromJsonString(catalogWithRefs)

        // Valid component
        val validBox = buildJsonObject {
            put("id", "box_1")
            put("component", "DsBox")
            put("padding", 16.0)
            put("shape", buildJsonObject { put("type", "circle") })
            put("style", buildJsonObject { put("fontSize", 14.0) })
        }
        val strictValid =
            valWithRefs.validateTree(listOf(validBox), "surf_1", ValidationMode.STRICT)
        assertTrue(strictValid.isValid)
        assertEquals(1, strictValid.validComponents.size)
        assertEquals(validBox, strictValid.validComponents.first())

        // Invalid component: negative padding
        val invalidBox = buildJsonObject {
            put("id", "box_2")
            put("component", "DsBox")
            put("padding", -8.0)
        }

        // STRICT mode rejects the whole tree
        val strictResult =
            valWithRefs.validateTree(listOf(invalidBox), "surf_1", ValidationMode.STRICT)
        assertFalse(strictResult.isValid)
        assertTrue(strictResult.validComponents.isEmpty())
        assertEquals(1, strictResult.errors.size)
        assertEquals("/components/0/padding", strictResult.errors.first().path)

        // LENIENT mode recovers by substituting placeholder component
        val lenientResult =
            valWithRefs.validateTree(listOf(invalidBox), "surf_1", ValidationMode.LENIENT)
        assertTrue(lenientResult.isValid)
        assertEquals(1, lenientResult.validComponents.size)
        val recovered = lenientResult.validComponents.first()
        assertEquals("box_2", recovered["id"]?.jsonPrimitive?.content)
        assertEquals("DsText", recovered["component"]?.jsonPrimitive?.content)
        assertTrue(
            recovered["text"]
                ?.jsonPrimitive
                ?.content
                ?.contains("[Error: Invalid component box_2]") == true
        )
    }

    @Test
    fun testStrictRejectsMalformedExtendedModifierOps() {
        // 1. Alpha out of bounds (> 1.0)
        val badAlphaComp = buildJsonObject {
            put("id", "card_alpha")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "alpha")
                            put("alpha", 1.5)
                        }
                    )
                },
            )
        }
        val r1 = validator.validateTree(listOf(badAlphaComp), "surf_1", ValidationMode.STRICT)
        assertFalse(r1.isValid)
        assertTrue(r1.errors.any { it.message.contains("Invalid value for 'alpha.alpha'") })

        // 2. Border missing both color and brush
        val badBorderComp = buildJsonObject {
            put("id", "card_border")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "border")
                            put("width", 2.0)
                        }
                    )
                },
            )
        }
        val r2 = validator.validateTree(listOf(badBorderComp), "surf_1", ValidationMode.STRICT)
        assertFalse(r2.isValid)
        assertTrue(
            r2.errors.any {
                it.message.contains(
                    "Modifier op 'border' requires at least one of 'color' or 'brush'"
                )
            }
        )

        // 3. Aspect ratio non-positive
        val badRatioComp = buildJsonObject {
            put("id", "card_ratio")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "aspectRatio")
                            put("ratio", 0.0)
                        }
                    )
                },
            )
        }
        val r3 = validator.validateTree(listOf(badRatioComp), "surf_1", ValidationMode.STRICT)
        assertFalse(r3.isValid)
        assertTrue(r3.errors.any { it.message.contains("Invalid value for 'aspectRatio.ratio'") })

        // 4. Clickable invalid role
        val badRoleComp = buildJsonObject {
            put("id", "card_role")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "clickable")
                            put("action", buildJsonObject { put("name", "click") })
                            put("role", "invalidRole")
                        }
                    )
                },
            )
        }
        val r4 = validator.validateTree(listOf(badRoleComp), "surf_1", ValidationMode.STRICT)
        assertFalse(r4.isValid)
        assertTrue(r4.errors.any { it.message.contains("Invalid value for 'clickable.role'") })

        // 5. Undeclared property on extended op
        val undeclaredComp = buildJsonObject {
            put("id", "card_undec")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "clip")
                            putJsonObject("shape") { put("type", "circle") }
                            put("unknown", 123)
                        }
                    )
                },
            )
        }
        val r5 = validator.validateTree(listOf(undeclaredComp), "surf_1", ValidationMode.STRICT)
        assertFalse(r5.isValid)
        assertTrue(
            r5.errors.any {
                it.message.contains("Undeclared property 'unknown' for modifier op 'clip'")
            }
        )
    }

    @Test
    fun testLenientDropsOnlyOffendingExtendedModifierOp() {
        val comp = buildJsonObject {
            put("id", "card_lenient")
            put("component", "DsCard")
            put(
                "modifier",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "fillMaxWidth")
                            put("fraction", 0.8)
                        }
                    )
                    add(
                        buildJsonObject {
                            put("type", "alpha")
                            put("alpha", -0.5)
                        }
                    ) // invalid alpha
                    add(
                        buildJsonObject {
                            put("type", "padding")
                            put("all", 12.0)
                        }
                    )
                },
            )
        }
        val result = validator.validateTree(listOf(comp), "surf_1", ValidationMode.LENIENT)
        assertTrue(result.isValid, "LENIENT mode should recover")
        assertEquals(1, result.validComponents.size)
        val recovered = result.validComponents.first()
        val recoveredModifier = recovered["modifier"]?.jsonArray
        assertNotNull(recoveredModifier)
        assertEquals(
            2,
            recoveredModifier.size,
            "Offending alpha op should be removed, leaving 2 ops",
        )
        assertEquals(
            "fillMaxWidth",
            recoveredModifier[0].jsonObject["type"]?.jsonPrimitive?.content,
        )
        assertEquals("padding", recoveredModifier[1].jsonObject["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun `testValidateThemeSpecValidPayload`() {
        val themeObj = buildJsonObject {
            put("schemaVersion", "1.0.0")
            put("mode", "dark")
            put(
                "colors",
                buildJsonObject {
                    put(
                        "primary",
                        buildJsonObject {
                            put("light", "#6750A4")
                            put("dark", "#D0BCFF")
                        },
                    )
                    put("surface", "#FFFFFF")
                    put("accent", buildJsonObject { put("ref", "primary") })
                },
            )
            put(
                "typography",
                buildJsonObject {
                    put(
                        "title",
                        buildJsonObject {
                            put("fontFamily", "brandSans")
                            put("fontSize", 24.0)
                            put("fontWeight", 700)
                            put("lineHeight", 32.0)
                            put("letterSpacing", 0.5)
                        },
                    )
                },
            )
            put(
                "fontFamilies",
                buildJsonObject {
                    put("brandSans", "SansSerif")
                },
            )
            put(
                "shapes",
                buildJsonObject {
                    put("small", buildJsonObject { put("all", 8.0) })
                },
            )
            put(
                "spacing",
                buildJsonObject {
                    put("sm", 8.0)
                },
            )
            put(
                "elevation",
                buildJsonObject {
                    put("low", 2.0)
                },
            )
            put(
                "stateLayers",
                buildJsonObject {
                    put("hovered", 0.08)
                    put("focused", 0.10)
                    put("pressed", 0.10)
                    put("dragged", 0.16)
                    put("disabledContent", 0.38)
                    put("disabledContainer", 0.12)
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertTrue(errors.isEmpty(), "Valid theme should produce 0 errors: $errors")
    }

    @Test
    fun `testValidateThemeSpecRejectsMalformedHexColor`() {
        val themeObj = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    put("badColor1", "#12345") // 5 hex chars
                    put("badColor2", "red") // not hex
                    put("badColor3", buildJsonObject { put("light", "#GGGGGG") })
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertEquals(3, errors.size)
        assertTrue(errors.all { it.message.contains("valid hex color") })
    }

    @Test
    fun `testValidateThemeSpecRejectsOver256TokensPerKind`() {
        val themeObj = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    for (i in 0..256) { // 257 tokens
                        put("token_$i", "#000000")
                    }
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertTrue(errors.any { it.message.contains("exceeds 256 entries limit") })
    }

    @Test
    fun `testValidateThemeSpecRejectsAliasCycle`() {
        val themeObj = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    put("a", buildJsonObject { put("ref", "b") })
                    put("b", buildJsonObject { put("ref", "c") })
                    put("c", buildJsonObject { put("ref", "a") })
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertTrue(errors.any { it.message.contains("Circular alias cycle detected") })
    }

    @Test
    fun `testValidateThemeSpecRejectsAliasOver8Hops`() {
        val themeObj = buildJsonObject {
            put(
                "colors",
                buildJsonObject {
                    put("base", "#123456")
                    // 9 hops: t0 -> t1 -> t2 -> t3 -> t4 -> t5 -> t6 -> t7 -> t8 -> base
                    for (i in 0..8) {
                        val to = if (i == 8) "base" else "t${i + 1}"
                        put("t$i", buildJsonObject { put("ref", to) })
                    }
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertTrue(errors.any { it.message.contains("exceeds maximum limit of 8 hops") })
    }

    @Test
    fun `testValidateThemeSpecRejectsFontUrlOrPath`() {
        val themeObj = buildJsonObject {
            put(
                "fontFamilies",
                buildJsonObject {
                    put("remoteFont", "https://evil.com/font.ttf")
                    put("localFont", "/system/fonts/custom.ttf")
                    put("allowedFont", "Serif")
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertEquals(2, errors.size)
        assertTrue(errors.all { it.message.contains("URLs or file paths") })
    }

    @Test
    fun `testValidateThemeSpecRejectsInvalidStateLayerOpacity`() {
        val themeObj = buildJsonObject {
            put(
                "stateLayers",
                buildJsonObject {
                    put("hovered", 1.5)
                    put("pressed", -0.1)
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertEquals(2, errors.size)
        assertTrue(errors.all { it.message.contains("between 0.0 and 1.0") })
    }

    @Test
    fun `testValidateThemeSpecRejectsInvalidMode`() {
        val themeObj = buildJsonObject {
            put("mode", "ultra_dark")
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertEquals(1, errors.size)
        assertTrue(errors.first().message.contains("mode must be one of 'light', 'dark', 'system'"))
    }

    @Test
    fun `testValidateThemeSpecDefaultPathIsTheThemeExtension`() {
        val themeObj = buildJsonObject {
            put("mode", "invalid_mode")
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertEquals(1, errors.size)
        assertEquals("/metadata/extensions/anysdui_theme/mode", errors.first().path)
    }

    @Test
    fun `testValidateThemeSpecRejectsComponentsNotObject`() {
        val themeObj = buildJsonObject {
            put("components", "invalid_string")
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertEquals(1, errors.size)
        assertTrue(errors.first().message.contains("components must be an object"))
    }

    @Test
    fun `testValidateThemeSpecRejectsTooManyComponents`() {
        val themeObj = buildJsonObject {
            put(
                "components",
                buildJsonObject {
                    for (i in 0..65) {
                        put("comp_$i", buildJsonObject {})
                    }
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertTrue(
            errors.any { it.message.contains("components overrides exceed 64 entries limit") }
        )
    }

    @Test
    fun `testValidateThemeSpecRejectsInvalidComponentName`() {
        val themeObj = buildJsonObject {
            put(
                "components",
                buildJsonObject {
                    put("Invalid Component!", buildJsonObject {})
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertTrue(errors.any { it.message.contains("Invalid token name") })
    }

    @Test
    fun `testValidateThemeSpecRejectsUnknownComponentKeys`() {
        val themeObj = buildJsonObject {
            put(
                "components",
                buildJsonObject {
                    put(
                        "DsButton",
                        buildJsonObject {
                            put("unsupported_field", buildJsonObject {})
                        },
                    )
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertTrue(errors.any { it.message.contains("Unknown field 'unsupported_field'") })
    }

    private fun orderTheme(placement: String, value: String) = buildJsonObject {
        put(
            "components",
            buildJsonObject {
                put(
                    "X",
                    buildJsonObject {
                        val block = buildJsonObject { put("modifierOrder", value) }
                        when (placement) {
                            "defaults" -> put("defaults", block)
                            "variant" -> put("variants", buildJsonObject { put("v", block) })
                            else -> put("states", buildJsonObject { put("pressed", block) })
                        }
                    },
                )
            },
        )
    }

    @Test
    fun `testValidateThemeSpecAcceptsModifierOrderOnDefaultsAndVariants`() {
        for (placement in listOf("defaults", "variant")) {
            assertEquals(
                emptyList(),
                validateThemeSpec(orderTheme(placement, "outerBeforePadding"), "s"),
            )
        }
    }

    @Test
    fun `testValidateThemeSpecRefusesABadOrWrongPlacedModifierOrder`() {
        val bad = validateThemeSpec(orderTheme("defaults", "sideways"), "s")
        assertTrue(
            bad.any { it.path.endsWith("/components/X/defaults/modifierOrder") },
            bad.toString(),
        )
        val inState = validateThemeSpec(orderTheme("state", "append"), "s")
        assertTrue(
            inState.any { it.message.contains("Unknown field 'modifierOrder'") },
            inState.toString(),
        )
    }

    @Test
    fun `testValidateThemeSpecRejectsExcessiveModifiersInComponent`() {
        val themeObj = buildJsonObject {
            put(
                "components",
                buildJsonObject {
                    put(
                        "DsButton",
                        buildJsonObject {
                            put(
                                "defaults",
                                buildJsonObject {
                                    put(
                                        "modifier",
                                        kotlinx.serialization.json.JsonArray(
                                            (0..33).map {
                                                buildJsonObject {
                                                    put("type", "padding")
                                                    put("all", 8.0)
                                                }
                                            }
                                        ),
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertTrue(
            errors.any {
                it.message.contains("Modifier ops count (34) exceeds maximum allowed limit")
            }
        )
    }

    @Test
    fun `testValidateThemeSpecRejectsInvalidStateName`() {
        val themeObj = buildJsonObject {
            put(
                "components",
                buildJsonObject {
                    put(
                        "DsButton",
                        buildJsonObject {
                            put(
                                "states",
                                buildJsonObject {
                                    put("hovering", buildJsonObject {})
                                },
                            )
                        },
                    )
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertTrue(errors.any { it.message.contains("Invalid state name 'hovering'") })
    }

    @Test
    fun `testValidateThemeSpecAcceptsValidComponentOverrides`() {
        val themeObj = buildJsonObject {
            put(
                "components",
                buildJsonObject {
                    put(
                        "DsButton",
                        buildJsonObject {
                            put(
                                "defaults",
                                buildJsonObject {
                                    put(
                                        "modifier",
                                        kotlinx.serialization.json.JsonArray(
                                            listOf(
                                                buildJsonObject {
                                                    put("type", "padding")
                                                    put("all", 8.0)
                                                }
                                            )
                                        ),
                                    )
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put("size", "medium")
                                        },
                                    )
                                },
                            )
                            put(
                                "variants",
                                buildJsonObject {
                                    put(
                                        "outline",
                                        buildJsonObject {
                                            put(
                                                "properties",
                                                buildJsonObject {
                                                    put("borderWidth", 1.0)
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                            put(
                                "states",
                                buildJsonObject {
                                    put(
                                        "pressed",
                                        buildJsonObject {
                                            put(
                                                "properties",
                                                buildJsonObject {
                                                    put("alpha", 0.8)
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
        }

        val errors = validateThemeSpec(themeObj, "surf_1")
        assertEquals(0, errors.size, "Expected 0 validation errors but got: $errors")
    }

    @Test
    fun testValidateCheckableAcceptsValidChecks() {
        val component = buildJsonObject {
            put("id", "input_1")
            put("component", "DsButton")
            put(
                "checks",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("condition", JsonPrimitive(true))
                            put("message", "Must be true")
                        }
                    )
                    add(
                        buildJsonObject {
                            put(
                                "condition",
                                buildJsonObject {
                                    put("@path", "/form/agreed")
                                },
                            )
                            put("message", "Must agree to terms")
                        }
                    )
                    add(
                        buildJsonObject {
                            put(
                                "condition",
                                buildJsonObject {
                                    put("@call", "required")
                                    put(
                                        "args",
                                        buildJsonObject {
                                            put("value", "test")
                                        },
                                    )
                                },
                            )
                            put("message", "Value is required")
                        }
                    )
                },
            )
        }

        val errors =
            validator.validateComponent(component, surfaceId = "surf_1", componentIndex = 0)
        assertEquals(0, errors.size, "Expected 0 validation errors, got: $errors")
    }

    @Test
    fun testValidateCheckableRejectsMalformedChecks() {
        // checks not an array
        val notArrayComp = buildJsonObject {
            put("id", "input_1")
            put("component", "DsButton")
            put("checks", "not-an-array")
        }
        val notArrayErrors =
            validator.validateComponent(notArrayComp, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(notArrayErrors.any { it.message.contains("Expected Checkable.checks array") })

        // CheckRule not an object
        val itemNotObjComp = buildJsonObject {
            put("id", "input_1")
            put("component", "DsButton")
            put(
                "checks",
                buildJsonArray {
                    add(JsonPrimitive("invalid-item"))
                },
            )
        }
        val itemNotObjErrors =
            validator.validateComponent(itemNotObjComp, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(itemNotObjErrors.any { it.message.contains("Expected CheckRule object") })

        // CheckRule missing condition
        val missingCondComp = buildJsonObject {
            put("id", "input_1")
            put("component", "DsButton")
            put(
                "checks",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("message", "Error message")
                        }
                    )
                },
            )
        }
        val missingCondErrors =
            validator.validateComponent(missingCondComp, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(
            missingCondErrors.any { it.message.contains("missing required property 'condition'") }
        )

        // CheckRule missing message
        val missingMsgComp = buildJsonObject {
            put("id", "input_1")
            put("component", "DsButton")
            put(
                "checks",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("condition", JsonPrimitive(true))
                        }
                    )
                },
            )
        }
        // #336: `message` is an optional fallback, but still a string when present.
        val missingMsgErrors =
            validator.validateComponent(missingMsgComp, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(
            missingMsgErrors.isEmpty(),
            "a rule without a message is valid: $missingMsgErrors",
        )
        val numericMsgComp = buildJsonObject {
            put("id", "input_1")
            put("component", "DsButton")
            put(
                "checks",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("condition", JsonPrimitive(true))
                            put("message", 7)
                        }
                    )
                },
            )
        }
        val numericMsgErrors =
            validator.validateComponent(numericMsgComp, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(numericMsgErrors.any { it.message.contains("Expected string for 'message'") })

        // CheckRule invalid primitive condition (number instead of boolean)
        val invalidPrimComp = buildJsonObject {
            put("id", "input_1")
            put("component", "DsButton")
            put(
                "checks",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("condition", JsonPrimitive(123))
                            put("message", "Invalid")
                        }
                    )
                },
            )
        }
        val invalidPrimErrors =
            validator.validateComponent(invalidPrimComp, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(
            invalidPrimErrors.any { it.message.contains("Expected DynamicBoolean for 'condition'") }
        )

        // CheckRule invalid object condition (neither path nor call)
        val invalidObjComp = buildJsonObject {
            put("id", "input_1")
            put("component", "DsButton")
            put(
                "checks",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put(
                                "condition",
                                buildJsonObject {
                                    put("invalidKey", "bad")
                                },
                            )
                            put("message", "Invalid")
                        }
                    )
                },
            )
        }
        val invalidObjErrors =
            validator.validateComponent(invalidObjComp, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(
            invalidObjErrors.any {
                it.message.contains(
                    "Expected DynamicBoolean for 'condition' (path or function call)"
                )
            }
        )

        // CheckRule undeclared property
        val undeclaredComp = buildJsonObject {
            put("id", "input_1")
            put("component", "DsButton")
            put(
                "checks",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("condition", JsonPrimitive(true))
                            put("message", "Valid")
                            put("extraProp", "disallowed")
                        }
                    )
                },
            )
        }
        val undeclaredErrors =
            validator.validateComponent(undeclaredComp, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(
            undeclaredErrors.any {
                it.message.contains("Undeclared property 'extraProp' in CheckRule")
            }
        )
    }

    @Test
    fun testValidateCheckableLenientModeEmitsDiagnostics() {
        val malformedComp = buildJsonObject {
            put("id", "input_1")
            put("component", "DsButton")
            put(
                "checks",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("condition", JsonPrimitive("not-a-bool"))
                            put("message", "Invalid condition")
                        }
                    )
                },
            )
        }
        val result =
            validator.validateTree(
                listOf(malformedComp),
                surfaceId = "surf_1",
                mode = ValidationMode.LENIENT,
            )
        assertTrue(
            result.errors.isNotEmpty(),
            "Lenient validator should emit validation errors/diagnostics",
        )
        assertTrue(
            result.errors.any { it.message.contains("Expected DynamicBoolean for 'condition'") }
        )
    }

    /** A one-component stand-in for `M3Card`: ComponentCommon plus a `content` child list. */
    private val M3_CARD_CATALOG_JSON =
        """
        {
          "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03",
          "components": {
            "M3Card": {
              "allOf": [
                { "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ComponentCommon" },
                {
                  "properties": {
                    "component": { "const": "M3Card" },
                    "content": { "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/ChildList" }
                  },
                  "required": ["component", "content"]
                }
              ],
              "type": "object",
              "unevaluatedProperties": false
            }
          }
        }
        """
            .trimIndent()

    @Test
    fun testComponentCommonResolvesAccessibilityPropertyInStrictMode() {
        val validator = CatalogValidator.fromJsonString(M3_CARD_CATALOG_JSON)

        val cardWithA11y = buildJsonObject {
            put("id", "card_1")
            put("component", "M3Card")
            put("content", buildJsonArray { add(JsonPrimitive("child_1")) })
            put(
                "accessibility",
                buildJsonObject {
                    put("label", "Accessible Card")
                    put("description", "A card with accessibility description")
                },
            )
        }

        val errors =
            validator.validateComponent(cardWithA11y, surfaceId = "surf_1", componentIndex = 0)
        assertTrue(
            errors.isEmpty(),
            "Spec-shaped accessibility property should validate without errors in STRICT mode against vendored catalog: $errors",
        )
    }

    @Test
    fun testComponentCommonRejectsUndeclaredSiblingProperty() {
        val validator = CatalogValidator.fromJsonString(M3_CARD_CATALOG_JSON)

        val cardWithInventedProp = buildJsonObject {
            put("id", "card_1")
            put("component", "M3Card")
            put("content", buildJsonArray { add(JsonPrimitive("child_1")) })
            put(
                "accessibility",
                buildJsonObject {
                    put("label", "Accessible Card")
                },
            )
            put("inventedProp", "disallowed")
        }

        val errors =
            validator.validateComponent(
                cardWithInventedProp,
                surfaceId = "surf_1",
                componentIndex = 0,
            )
        assertEquals(1, errors.size)
        assertEquals(
            "Unknown property 'inventedProp' for component 'M3Card'",
            errors.first().message,
        )
        assertEquals("/components/0/inventedProp", errors.first().path)
    }

    @Test
    fun testAccessibilityAttributesRejectsUndeclaredProperty() {
        val validator = CatalogValidator.fromJsonString(M3_CARD_CATALOG_JSON)

        val cardWithBadA11y = buildJsonObject {
            put("id", "card_1")
            put("component", "M3Card")
            put("content", buildJsonArray { add(JsonPrimitive("child_1")) })
            put(
                "accessibility",
                buildJsonObject {
                    put("label", "Valid Label")
                    put("invalidSubProp", "should fail")
                },
            )
        }

        val errors =
            validator.validateComponent(cardWithBadA11y, surfaceId = "surf_1", componentIndex = 0)
        assertEquals(1, errors.size)
        assertTrue(
            errors
                .first()
                .message
                .contains("Undeclared property 'invalidSubProp' in AccessibilityAttributes")
        )
        assertEquals("/components/0/@accessibility/invalidSubProp", errors.first().path)
    }

    @Test
    fun testAccessibilityAttributesRejectsNonObject() {
        val validator = CatalogValidator.fromJsonString(M3_CARD_CATALOG_JSON)

        val cardWithPrimitiveA11y = buildJsonObject {
            put("id", "card_1")
            put("component", "M3Card")
            put("content", buildJsonArray { add(JsonPrimitive("child_1")) })
            put("accessibility", JsonPrimitive("not-an-object"))
        }

        val errors =
            validator.validateComponent(
                cardWithPrimitiveA11y,
                surfaceId = "surf_1",
                componentIndex = 0,
            )
        assertEquals(1, errors.size)
        assertTrue(errors.first().message.contains("Expected AccessibilityAttributes object"))
        assertEquals("/components/0/@accessibility", errors.first().path)
    }

    @Test
    fun aComponentCarryingBothAccessibilityFormsIsRejectedAtTheBareKey() {
        val validator = CatalogValidator.fromJsonString(M3_CARD_CATALOG_JSON)
        val card = buildJsonObject {
            put("id", "card_1")
            put("component", "M3Card")
            put("content", buildJsonArray { add(JsonPrimitive("child_1")) })
            put("accessibility", buildJsonObject { put("label", "Bare") })
            put("@accessibility", buildJsonObject { put("label", "At") })
        }

        val errors = validator.validateComponent(card, surfaceId = "surf_1", componentIndex = 0)
        assertEquals(1, errors.size, errors.toString())
        assertEquals(
            "Component carries both 'accessibility' and '@accessibility'; use '@accessibility' only",
            errors.first().message,
        )
        assertEquals("/components/0/accessibility", errors.first().path)
    }

    // --- #334: a single catalog resolves only its own catalogId (RFC-0004 A.4) ---

    private val soloValidator =
        CatalogValidator(
            "urn:solo",
            mapOf(
                "Text" to
                    CatalogValidator.ComponentDefinition(
                        "Text",
                        emptyMap(),
                        setOf("id", "component"),
                    )
            ),
        )

    private fun soloText(catalogId: String?) = buildJsonObject {
        put("id", "t")
        put("component", "Text")
        catalogId?.let { put("catalogId", it) }
    }

    @Test
    fun testOwnCatalogIdIsAcceptedAndAForeignOneRejected() {
        assertEquals(emptyList(), soloValidator.validateComponent(soloText("urn:solo"), "s1", 0))
        val errors = soloValidator.validateComponent(soloText("urn:foreign"), "s1", 0)
        assertEquals(
            listOf(
                "Catalog not found: urn:foreign. Catalog 'urn:foreign' is not supported by surface 's1'."
            ),
            errors.map { it.message },
        )
        assertEquals("/components/0/@catalogId", errors.single().path)
    }

    @Test
    fun testDefaultCatalogIdDefaultsToTheValidatorsOwnId() {
        assertEquals(emptyList(), soloValidator.validateComponent(soloText(null), "s1", 0))
        assertEquals(
            emptyList(),
            soloValidator.validateComponent(soloText(null), "s1", 0, "urn:solo"),
        )
        assertEquals(
            listOf(
                "Catalog not found: urn:other. Catalog 'urn:other' is not supported by surface 's1'."
            ),
            soloValidator
                .validateTree(listOf(soloText(null)), "s1", ValidationMode.STRICT, "urn:other")
                .errors
                .map { it.message },
        )
    }

    // --- #375: detail codes ---

    private fun detailCodeAt(pathSuffix: String, build: JsonObjectBuilder.() -> Unit): String? =
        validator
            .validateComponent(buildJsonObject(build), "s1", 0)
            .single { it.path.endsWith(pathSuffix) }
            .detailCode

    @Test
    fun testValidationErrorsCarryADetailCodeWhereTheConformanceSuiteReadsOne() {
        val missing = dev.fediim.anysdui.protocol.A2uiError.MISSING_FIELD
        val mismatch = dev.fediim.anysdui.protocol.A2uiError.TYPE_MISMATCH
        val invalid = dev.fediim.anysdui.protocol.A2uiError.INVALID_VALUE

        assertEquals(
            missing,
            detailCodeAt("/id") {
                put("component", "DsText")
                put("text", "x")
            },
        )
        assertEquals(
            mismatch,
            detailCodeAt("/id") {
                put("id", buildJsonObject {})
                put("component", "DsText")
                put("text", "x")
            },
        )
        assertEquals(missing, detailCodeAt("/component") { put("id", "a") })
        assertEquals(
            mismatch,
            detailCodeAt("/component") {
                put("id", "a")
                put("component", buildJsonObject {})
            },
        )
        assertEquals(
            invalid,
            detailCodeAt("/component") {
                put("id", "a")
                put("component", "NoSuchComponent")
            },
        )
        assertEquals(
            missing,
            detailCodeAt("/text") {
                put("id", "a")
                put("component", "DsText")
            },
        )
        assertEquals(
            invalid,
            detailCodeAt("/variant") {
                put("id", "a")
                put("component", "DsButton")
                put("variant", "loud")
            },
        )

        assertNull(
            detailCodeAt("/bogus") {
                put("id", "a")
                put("component", "DsText")
                put("text", "x")
                put("bogus", 1)
            }
        )
    }

    // --- MIG-07: accessibility `live` and `hidden` ---

    private fun accessibilityErrors(
        catalogJson: String,
        component: String,
        accessibility: JsonObject,
    ): List<dev.fediim.anysdui.protocol.A2uiError.Validation> {
        val node = buildJsonObject {
            put("id", "card_1")
            put("component", component)
            if (component == "M3Card")
                put("content", buildJsonArray { add(JsonPrimitive("child_1")) })
            put("accessibility", accessibility)
        }
        return CatalogValidator.fromJsonString(catalogJson)
            .validateComponent(node, surfaceId = "surf_1", componentIndex = 0)
    }

    @Test
    fun testAccessibilityLiveAcceptsOnlyItsThreeValues() {
        for (value in listOf("off", "polite", "assertive")) {
            assertEquals(
                emptyList<Any>(),
                accessibilityErrors(
                    M3_CARD_CATALOG_JSON,
                    "M3Card",
                    buildJsonObject { put("live", value) },
                ),
            )
        }
        val bad =
            listOf(
                buildJsonObject { put("live", "loud") },
                buildJsonObject { put("live", buildJsonObject { put("@path", "/live") }) },
            )
        for (accessibility in bad) {
            val error = accessibilityErrors(M3_CARD_CATALOG_JSON, "M3Card", accessibility).single()
            assertEquals("/components/0/@accessibility/live", error.path)
            assertEquals(dev.fediim.anysdui.protocol.A2uiError.INVALID_VALUE, error.detailCode)
        }
    }

    @Test
    fun testAccessibilityHiddenIsADynamicBoolean() {
        assertEquals(
            emptyList<Any>(),
            accessibilityErrors(
                M3_CARD_CATALOG_JSON,
                "M3Card",
                buildJsonObject { put("hidden", true) },
            ),
        )
        assertEquals(
            emptyList<Any>(),
            accessibilityErrors(
                M3_CARD_CATALOG_JSON,
                "M3Card",
                buildJsonObject { put("hidden", buildJsonObject { put("@path", "/h") }) },
            ),
        )
        val error =
            accessibilityErrors(
                    M3_CARD_CATALOG_JSON,
                    "M3Card",
                    buildJsonObject { put("hidden", "yes") },
                )
                .single()
        assertEquals("/components/0/@accessibility/hidden", error.path)
    }

    /**
     * The v1.0 schema applies ComponentCommon in the envelope, so a component schema that does not
     * compose it still takes `accessibility`.
     */
    @Test
    fun testAccessibilityIsValidOnAComponentWithoutComponentCommon() {
        val flatCatalog =
            """
            {"catalogId": "urn:test:flat:1.0.0", "components": {
              "Flat": {"type": "object", "properties": {"component": {"const": "Flat"}}, "required": ["component"]}
            }}
            """
                .trimIndent()
        assertEquals(
            emptyList<Any>(),
            accessibilityErrors(
                flatCatalog,
                "Flat",
                buildJsonObject {
                    put("label", "x")
                    put("live", "polite")
                },
            ),
        )
        val error =
            accessibilityErrors(flatCatalog, "Flat", buildJsonObject { put("role", "button") })
                .single()
        assertEquals("/components/0/@accessibility/role", error.path)
    }

    @Test
    fun testAnExternalRefIsRefusedNamingIt() {
        val error =
            assertFailsWith<IllegalArgumentException> {
                CatalogValidator.fromJsonString(
                    """{"catalogId": "c", "components": {"A": {"type": "object", "properties": {"x": {"REF": "other.json#/components/X"}}}}}"""
                        .replace("REF", "\$ref")
                )
            }
        assertTrue("Unsupported external \$ref" in error.message.orEmpty(), error.message)
        assertTrue("other.json#/components/X" in error.message.orEmpty(), error.message)
    }

    // --- #1567: a property that refs a root leaf $def keeps its type check ---

    private val leafDefCatalog =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "urn:test:leaf:1.0.0",
              "protocolVersion": "1.0",
              "${'$'}defs": {
                "Weight": { "type": "number" },
                "Size": { "type": "integer" },
                "Mode": { "enum": ["a", "b"] },
                "DynamicString": { "oneOf": [ { "type": "string" } ] }
              },
              "components": {
                "Box": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Box" },
                    "weight": { "${'$'}ref": "#/${'$'}defs/Weight" },
                    "size": { "${'$'}ref": "#/${'$'}defs/Size" },
                    "mode": { "${'$'}ref": "#/${'$'}defs/Mode" },
                    "label": { "${'$'}ref": "#/${'$'}defs/DynamicString" }
                  },
                  "required": ["component"]
                }
              }
            }
            """
                .trimIndent()
        )

    private fun strictBox(vararg props: Pair<String, JsonElement>) =
        leafDefCatalog.validateTree(
            listOf(
                buildJsonObject {
                    put("id", "root")
                    put("component", "Box")
                    props.forEach { (key, value) -> put(key, value) }
                }
            ),
            "s",
            ValidationMode.STRICT,
            leafDefCatalog.catalogId,
        )

    @Test
    fun testStrictChecksTheTypeOfAPropertyRefToALeafDef() {
        assertTrue(strictBox("weight" to JsonPrimitive(2)).isValid)
        for (bad in listOf(JsonPrimitive(-1), JsonPrimitive("abc"))) {
            val result = strictBox("weight" to bad)
            assertFalse(result.isValid, "weight=$bad")
            assertTrue(
                result.errors
                    .single()
                    .message
                    .startsWith("Invalid weight for component property '"),
                result.errors.single().message,
            )
        }
        assertTrue(strictBox("size" to JsonPrimitive(2)).isValid)
        assertFalse(strictBox("size" to JsonPrimitive(1.5)).isValid)
    }

    @Test
    fun testLenientDropsABadWeightThroughALeafDefRef() {
        val result =
            leafDefCatalog.validateTree(
                listOf(
                    buildJsonObject {
                        put("id", "root")
                        put("component", "Box")
                        put("weight", -1)
                    }
                ),
                "s",
                ValidationMode.LENIENT,
                leafDefCatalog.catalogId,
            )
        assertFalse(result.validComponents.single().containsKey("weight"))
    }

    @Test
    fun testALeafDefWithoutATypeAndARefWithAShapeRuleAreNotNumberChecked() {
        assertTrue(strictBox("mode" to JsonPrimitive("a")).isValid)
        assertTrue(strictBox("label" to JsonPrimitive("text")).isValid)
        // A local oneOf def is no leaf: it is read as before, so it gains no type check. A path
        // reference stands in for the old numeric literal, which a DynamicString now refuses
        //.
        assertTrue(strictBox("label" to buildJsonObject { put("@path", "/n") }).isValid)
    }

    @Test
    fun testALeafDefNamedAfterAShapeRuleTypeKeepsTheShapeRule() {
        // A leaf named DynamicString carries a number type, but the DynamicString shape rule
        // handles the property, so S13c never number-checks it (#1567 T13 control).
        val catalog =
            CatalogValidator.fromJsonString(
                """
                {
                  "catalogId": "urn:test:leaf-shape:1.0.0",
                  "protocolVersion": "1.0",
                  "${'$'}defs": { "DynamicString": { "type": "number" } },
                  "components": {
                    "Box": {
                      "type": "object",
                      "properties": {
                        "component": { "const": "Box" },
                        "label": { "${'$'}ref": "#/${'$'}defs/DynamicString" }
                      },
                      "required": ["component"]
                    }
                  }
                }
                """
                    .trimIndent()
            )
        val result =
            catalog.validateTree(
                listOf(
                    buildJsonObject {
                        put("id", "root")
                        put("component", "Box")
                        put("label", "text")
                    }
                ),
                "s",
                ValidationMode.STRICT,
                catalog.catalogId,
            )
        assertTrue(result.isValid, result.errors.toString())
    }

    @Test
    fun testAWideLeafDefCopiesOnlyTheKeysTheValidatorReads() {
        // #1567 security review F1: the merge copies the leaf's type, not its other keys, so a
        // wide leaf referred to by many properties cannot multiply load memory.
        val junk = (0 until 2_000).joinToString(",") { "\"k$it\": $it" }
        val properties =
            (0 until 200).joinToString(",") { "\"p$it\": { \"${'$'}ref\": \"#/${'$'}defs/W\" }" }
        val catalog =
            CatalogValidator.fromJsonString(
                """
                {
                  "catalogId": "urn:test:wide-leaf:1.0.0",
                  "protocolVersion": "1.0",
                  "${'$'}defs": { "W": { "type": "number", $junk } },
                  "components": {
                    "Box": {
                      "type": "object",
                      "properties": { "component": { "const": "Box" }, $properties },
                      "required": ["component"]
                    }
                  }
                }
                """
                    .trimIndent()
            )
        val box = catalog.components.getValue("Box")
        for (index in 0 until 200) {
            assertEquals(
                setOf("${'$'}ref", "type"),
                box.properties.getValue("p$index").schema?.keys,
                "p$index",
            )
        }
    }

    private fun strictErrorsForText(text: JsonElement) =
        validator
            .validateTree(
                listOf(
                    buildJsonObject {
                        put("id", "root")
                        put("component", "DsText")
                        put("text", text)
                    }
                ),
                "surf_1",
                ValidationMode.STRICT,
            )
            .errors

    @Test
    fun testStrictRefusesNonStringDynamicStringLiteral() {
        for (literal in listOf(JsonPrimitive(12345), JsonPrimitive(true), JsonNull)) {
            val error = strictErrorsForText(literal).single()
            assertEquals("/components/0/text", error.path, "literal $literal")
            assertEquals(A2uiError.VALIDATION_FAILED, error.code)
            assertEquals(A2uiError.TYPE_MISMATCH, error.detailCode)
        }
    }

    @Test
    fun testStrictAcceptsStringAndPathDynamicString() {
        assertEquals(emptyList(), strictErrorsForText(JsonPrimitive("hello")))
        assertEquals(emptyList(), strictErrorsForText(buildJsonObject { put("@path", "/name") }))
    }

    // --- #1682: ownEnvelopeKeys (I3) ---

    private fun ownKeys(componentSchema: String): Set<String> =
        CatalogValidator.fromJsonString(
                """{"catalogId": "urn:own", "components": {"X": $componentSchema}}"""
            )
            .components
            .getValue("X")
            .ownEnvelopeKeys

    @Test
    fun testOwnEnvelopeKeysComeFromPropertiesAllOfItemsAndBranches() {
        assertEquals(
            setOf("checks"),
            ownKeys("""{"type": "object", "properties": {"checks": {"type": "number"}}}"""),
        )
        assertEquals(
            setOf("accessibility"),
            ownKeys(
                """{"allOf": [{"type": "object", "properties": {"accessibility": {"type": "string"}}}]}"""
            ),
        )
        assertEquals(
            setOf("metadata"),
            ownKeys(
                """{"type": "object", "oneOf": [{"properties": {"metadata": {"type": "string"}}}]}"""
            ),
        )
        assertEquals(
            setOf("checks"),
            ownKeys(
                """{"type": "object", "anyOf": [{"properties": {"checks": {"type": "string"}}}]}"""
            ),
        )
    }

    @Test
    fun testInlineIdMixinShapeIsNotOwnButANonStandardShapeIs() {
        val id = """"id": {"type": "string"}"""
        assertEquals(
            emptySet(),
            ownKeys(
                """{"type": "object", "properties": {$id, "catalogId": {"type": "string"},
                   "metadata": {"type": "object", "properties": {"extensions": {"type": "object"}}}}}"""
            ),
        )
        assertEquals(
            setOf("catalogId", "metadata"),
            ownKeys(
                """{"type": "object", "properties": {$id, "catalogId": {"type": "number"},
                   "metadata": {"type": "object", "properties": {"other": {"type": "string"}}}}}"""
            ),
        )
        // Without an `id` beside it, a bare catalogId is the component's own whatever its shape.
        assertEquals(
            setOf("catalogId"),
            ownKeys("""{"type": "object", "properties": {"catalogId": {"type": "string"}}}"""),
        )
    }

    @Test
    fun testUnrelatedKeysAreNeverOwnEnvelopeKeys() {
        assertEquals(
            emptySet(),
            ownKeys(
                """{"type": "object", "properties": {"text": {"type": "string"}, "@checks": {"type": "array"}}}"""
            ),
        )
    }

    @Test
    fun testComponentCommonExposesTheAtAccessibilityKey() {
        val validator =
            CatalogValidator.fromJsonString(
                """{"catalogId": "urn:cc", "components": {"X": {"allOf": [
                  {"${'$'}ref": "common_types.json#/${'$'}defs/ComponentCommon"},
                  {"type": "object", "properties": {"component": {"const": "X"}}}]}}}"""
            )
        val keys = validator.components.getValue("X").properties.keys
        assertEquals(true, "@accessibility" in keys, keys.toString())
        assertEquals(false, "accessibility" in keys, keys.toString())
    }
}
