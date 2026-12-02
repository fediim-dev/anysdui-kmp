package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import kotlin.test.*
import kotlinx.serialization.json.*

class CompositeCatalogValidatorTest {

    private val catalogA = "urn:anysdui:catalog-a:1.0.0"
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
    fun testMixedTreeValidatesCleanlyWhenComponentsMatchTheirCatalogs() {
        val valA = CatalogValidator.fromJsonString(createCatalogAJson())
        val valB = CatalogValidator.fromJsonString(createCatalogBJson())
        val composite = CompositeCatalogValidator.of(valA, valB)

        val tree =
            listOf(
                buildJsonObject {
                    put("id", "a1")
                    put("component", "CompA")
                    put("theme", "red")
                },
                buildJsonObject {
                    put("id", "b1")
                    put("component", "CompB")
                    put("catalogId", catalogB)
                    put("theme", "blue")
                },
            )

        val result =
            composite.validateTree(
                tree,
                surfaceId = "surf_1",
                mode = ValidationMode.STRICT,
                defaultCatalogId = catalogA,
            )
        assertTrue(result.isValid)
        assertTrue(result.errors.isEmpty())
        assertEquals(2, result.validComponents.size)
    }

    @Test
    fun testIsolatedDefsNamespaceIsProvenBetweenCatalogs() {
        val valA = CatalogValidator.fromJsonString(createCatalogAJson())
        val valB = CatalogValidator.fromJsonString(createCatalogBJson())
        val composite = CompositeCatalogValidator.of(valA, valB)

        // CompB fed with Catalog A's theme ("red") MUST FAIL against Catalog B's CommonDef ("blue",
        // "yellow")
        val invalidCompB = buildJsonObject {
            put("id", "b1")
            put("component", "CompB")
            put("catalogId", catalogB)
            put("theme", "red")
        }
        val errorsInvalid = composite.validateComponent(invalidCompB, "surf_1", 0)
        assertTrue(
            errorsInvalid.isNotEmpty(),
            "CompB must fail when given Catalog A's CommonDef theme 'red'",
        )
        assertTrue(
            errorsInvalid.any { it.message.contains("theme") && it.message.contains("blue") }
        )

        // CompB fed with Catalog B's theme ("blue") MUST PASS
        val validCompB = buildJsonObject {
            put("id", "b1")
            put("component", "CompB")
            put("catalogId", catalogB)
            put("theme", "blue")
        }
        val errorsValid = composite.validateComponent(validCompB, "surf_1", 0)
        assertTrue(
            errorsValid.isEmpty(),
            "CompB must pass when given Catalog B's CommonDef theme 'blue'",
        )
    }

    @Test
    fun testUnknownComponentProducesExactErrorParityWithCatalogValidator() {
        val valA = CatalogValidator.fromJsonString(createCatalogAJson())
        val composite = CompositeCatalogValidator.of(valA)

        val unknownComp = buildJsonObject {
            put("id", "u1")
            put("component", "NonExistentWidget")
        }

        // With index
        val compositeErrorsWithIndex = composite.validateComponent(unknownComp, "surf_1", 3)
        val singleErrorsWithIndex = valA.validateComponent(unknownComp, "surf_1", 3)
        assertEquals(1, compositeErrorsWithIndex.size)
        assertEquals(
            singleErrorsWithIndex.first().message,
            compositeErrorsWithIndex.first().message,
        )
        assertEquals(singleErrorsWithIndex.first().path, compositeErrorsWithIndex.first().path)
        assertEquals(
            "Unknown component: 'NonExistentWidget'",
            compositeErrorsWithIndex.first().message,
        )
        assertEquals("/components/3/component", compositeErrorsWithIndex.first().path)

        // Without index (null)
        val compositeErrorsNoIndex = composite.validateComponent(unknownComp, "surf_1", null)
        val singleErrorsNoIndex = valA.validateComponent(unknownComp, "surf_1", null)
        assertEquals(1, compositeErrorsNoIndex.size)
        assertEquals(singleErrorsNoIndex.first().message, compositeErrorsNoIndex.first().message)
        assertEquals(singleErrorsNoIndex.first().path, compositeErrorsNoIndex.first().path)
        assertEquals(
            "Unknown component: 'NonExistentWidget'",
            compositeErrorsNoIndex.first().message,
        )
        assertEquals("/component", compositeErrorsNoIndex.first().path)
    }

    @Test
    fun testMissingComponentPropertyEmitsExactError() {
        val valA = CatalogValidator.fromJsonString(createCatalogAJson())
        val composite = CompositeCatalogValidator.of(valA)

        val badNode = buildJsonObject {
            put("id", "node1")
        }

        val errors = composite.validateComponent(badNode, "surf_1", 0)
        assertEquals(1, errors.size)
        assertEquals(
            "Component is missing required string property 'component'",
            errors.first().message,
        )
        assertEquals("/components/0/component", errors.first().path)
    }

    @Test
    fun testStrictModeWithOneInvalidComponentReturnsFalseAndEmptyValidComponents() {
        val valA = CatalogValidator.fromJsonString(createCatalogAJson())
        val valB = CatalogValidator.fromJsonString(createCatalogBJson())
        val composite = CompositeCatalogValidator.of(valA, valB)

        val tree =
            listOf(
                buildJsonObject {
                    put("id", "a1")
                    put("component", "CompA")
                    put("theme", "red")
                },
                buildJsonObject {
                    put("id", "bad_node")
                    put("component", "UnknownWidget")
                },
            )

        val result =
            composite.validateTree(
                tree,
                surfaceId = "surf_1",
                mode = ValidationMode.STRICT,
                defaultCatalogId = catalogA,
            )
        assertFalse(result.isValid)
        assertTrue(result.validComponents.isEmpty())
        assertEquals(1, result.errors.size)
        assertEquals("/components/1/component", result.errors.first().path)
    }

    @Test
    fun testLenientModeWithOneInvalidComponentSubstitutesValidPlaceholder() {
        val valA = CatalogValidator.fromJsonString(createCatalogAJson())
        val valB = CatalogValidator.fromJsonString(createCatalogBJson())
        val composite = CompositeCatalogValidator.of(valA, valB)

        val tree =
            listOf(
                buildJsonObject {
                    put("id", "a1")
                    put("component", "CompA")
                    put("theme", "red")
                },
                buildJsonObject {
                    put("id", "bad_node")
                    put("component", "UnknownWidget")
                },
            )

        val result =
            composite.validateTree(
                tree,
                surfaceId = "surf_1",
                mode = ValidationMode.LENIENT,
                defaultCatalogId = catalogA,
            )
        assertTrue(result.isValid)
        assertEquals(2, result.validComponents.size)
        assertEquals(1, result.errors.size)

        val placeholder = result.validComponents[1]
        assertEquals("bad_node", (placeholder["id"] as? JsonPrimitive)?.content)
        val placeholderComp = (placeholder["component"] as? JsonPrimitive)?.content
        assertEquals("Text", placeholderComp)
        assertTrue(placeholderComp!! in valA.components)
    }

    @Test
    fun testLenientPlaceholderDiscoveryOrder() {
        fun makeVal(catalogId: String, compNames: List<String>): CatalogValidator {
            val comps = compNames.associateWith {
                CatalogValidator.ComponentDefinition(it, emptyMap(), setOf("id", "component"))
            }
            return CatalogValidator(catalogId, comps)
        }

        fun placeholderOf(
            composite: CompositeCatalogValidator,
            defaultCatalogId: String?,
        ): String? {
            val bad = buildJsonObject {
                put("id", "x")
                put("component", "Bad")
            }
            val result =
                composite.validateTree(listOf(bad), "s", ValidationMode.LENIENT, defaultCatalogId)
            return (result.validComponents.first()["component"] as? JsonPrimitive)?.content
        }

        // The placeholder comes from the surface's default catalog only, never from another held
        // catalog.
        val composite =
            CompositeCatalogValidator.of(
                makeVal("u1", listOf("Text", "DsText")),
                makeVal("u2", listOf("Button", "DsText")),
                makeVal("u3", listOf("Button", "RichTextView")),
                makeVal("u4", listOf("Button", "Card")),
            )
        assertEquals("Text", placeholderOf(composite, "u1"), "Text wins over DsText")
        assertEquals(
            "DsText",
            placeholderOf(composite, "u2"),
            "DsText when the default has no Text",
        )
        assertEquals(
            "RichTextView",
            placeholderOf(composite, "u3"),
            "then the first name containing Text",
        )
        assertEquals("Text", placeholderOf(composite, "u4"), "else the literal Text")
        assertEquals(
            "Text",
            placeholderOf(composite, null),
            "no default catalog falls back to Text",
        )
    }

    @Test
    fun testSameNameResolvesByCatalogId() {
        val valA = CatalogValidator.fromJsonString(createCatalogAJson())
        val valB = CatalogValidator.fromJsonString(createCatalogBJson())
        val composite = CompositeCatalogValidator.of(valA, valB)

        // Text in A requires "text"; Text in B requires "content". The node's catalog decides,
        // never the order.
        val textForA = buildJsonObject {
            put("id", "t1")
            put("component", "Text")
            put("text", "Hello from A")
        }
        val textForB = buildJsonObject {
            put("id", "t2")
            put("component", "Text")
            put("content", "Hello from B")
        }

        assertTrue(composite.validateComponent(textForA, "surf_1", 0, catalogA).isEmpty())
        assertTrue(composite.validateComponent(textForB, "surf_1", 0, catalogB).isEmpty())
        val explicitB = JsonObject(textForB + ("catalogId" to JsonPrimitive(catalogB)))
        assertTrue(
            composite.validateComponent(explicitB, "surf_1", 0, catalogA).isEmpty(),
            "an explicit catalogId beats the default",
        )

        val errors = composite.validateComponent(textForB, "surf_1", 0, catalogA)
        assertTrue(
            errors.any { it.message == "Missing required property 'text' for component 'Text'" },
            "$errors",
        )
    }

    @Test
    fun testDefensiveCopyOfValidatorsList() {
        val valA = CatalogValidator.fromJsonString(createCatalogAJson())
        val mutableList = mutableListOf(valA)
        val composite = CompositeCatalogValidator(mutableList)

        assertEquals(1, composite.validators.size)
        val valB = CatalogValidator.fromJsonString(createCatalogBJson())
        mutableList.add(valB)

        // Mutating caller's list does not affect composite
        assertEquals(1, composite.validators.size)
        assertFalse(composite.canValidate(catalogB))
    }

    /**
     * #209: the composite path recovers an undeclared property the same way a single validator
     * does.
     *
     * This is the path production actually takes — `CatalogRegistration.toValidator` wraps any
     * multi-catalog registration in a `CompositeCatalogValidator`, and this app registers five
     * catalogs. The fix landed in a shared helper precisely so this could not diverge.
     */
    @Test
    fun testLenientDropsAnUndeclaredPropertyOnTheCompositePath() {
        val composite =
            CompositeCatalogValidator(
                listOf(
                    CatalogValidator.fromJsonString(createCatalogAJson()),
                    CatalogValidator.fromJsonString(createCatalogBJson()),
                )
            )
        val component = buildJsonObject {
            put("id", "a_1")
            put("component", "CompA")
            put("theme", "red")
            put("contentColour", "typo")
        }

        val result =
            composite.validateTree(
                listOf(component),
                "surf_1",
                ValidationMode.LENIENT,
                defaultCatalogId = catalogA,
            )

        assertTrue(result.isValid)
        val kept = result.validComponents.single()
        assertEquals(
            "CompA",
            kept["component"]?.jsonPrimitive?.content,
            "the component is kept, not placeheld",
        )
        assertEquals("red", kept["theme"]?.jsonPrimitive?.content, "declared properties survive")
        assertFalse(kept.containsKey("contentColour"), "the undeclared property is dropped")
        assertEquals(1, result.errors.size, "dropping is diagnosed on this path too")
        assertTrue(result.errors.first().message.contains("Unknown property 'contentColour'"))
    }

    /** #209: the composite path still placeholders a fault that is not an undeclared property. */
    @Test
    fun testLenientStillPlaceholdsANonDroppableErrorOnTheCompositePath() {
        val composite =
            CompositeCatalogValidator(
                listOf(
                    CatalogValidator.fromJsonString(createCatalogAJson()),
                    CatalogValidator.fromJsonString(createCatalogBJson()),
                )
            )
        val component = buildJsonObject {
            put("id", "a_1")
            put("component", "CompA")
        }

        val result =
            composite.validateTree(
                listOf(component),
                "surf_1",
                ValidationMode.LENIENT,
                defaultCatalogId = catalogA,
            )

        val placeholder = result.validComponents.single()
        assertTrue(
            placeholder["text"]?.jsonPrimitive?.content?.startsWith("[Error:") == true,
            "a missing required property is not recoverable by dropping a property",
        )
    }

    // --- #334: catalogId resolution (RFC-0004 A.4) ---

    private fun composite() =
        CompositeCatalogValidator.of(
            CatalogValidator.fromJsonString(createCatalogAJson()),
            CatalogValidator.fromJsonString(createCatalogBJson()),
        )

    private fun compB(catalogId: JsonPrimitive? = null) = buildJsonObject {
        put("id", "b1")
        put("component", "CompB")
        catalogId?.let { put("catalogId", it) }
        put("theme", "blue")
    }

    @Test
    fun testExplicitCatalogIdResolvesOverTheDefault() {
        assertEquals(
            emptyList(),
            composite().validateComponent(compB(JsonPrimitive(catalogB)), "s1", 2, catalogA),
        )
    }

    @Test
    fun testComponentWithoutCatalogIdResolvesToTheSurfaceDefault() {
        assertEquals(emptyList(), composite().validateComponent(compB(), "s1", 2, catalogB))
        val errors = composite().validateComponent(compB(), "s1", 2, catalogA)
        assertEquals(
            listOf("Unknown component: 'CompB'"),
            errors.map { it.message },
            "no fallback to the catalog that declares the name",
        )
        assertEquals("/components/2/component", errors.single().path)
    }

    @Test
    fun testUnheldExplicitCatalogIdFailsAtItsCatalogId() {
        val errors =
            composite().validateComponent(compB(JsonPrimitive("urn:other")), "s1", 2, catalogA)
        assertEquals(1, errors.size)
        assertEquals(
            "Catalog not found: urn:other. Catalog 'urn:other' is not supported by surface 's1'.",
            errors.single().message,
        )
        assertEquals("/components/2/@catalogId", errors.single().path)
    }

    @Test
    fun testUnheldDefaultFailsAtCatalogId() {
        val errors = composite().validateComponent(compB(), "s1", 2, "urn:other")
        assertEquals(
            "Catalog not found: urn:other. Catalog 'urn:other' is not supported by surface 's1'.",
            errors.single().message,
        )
        assertEquals("/components/2/@catalogId", errors.single().path)
    }

    @Test
    fun testNoCatalogIdAndNoDefaultIsAnError() {
        val errors = composite().validateComponent(compB(), "s1", 2)
        assertEquals(
            "Component 'b1' names no catalogId and surface 's1' has no default catalogId.",
            errors.single().message,
        )
        assertEquals("/components/2/@catalogId", errors.single().path)
    }

    @Test
    fun testNonStringCatalogIdIsAnError() {
        val errors = composite().validateComponent(compB(JsonPrimitive(7)), "s1", 2, catalogA)
        assertEquals("@catalogId must be a string", errors.single().message)
        assertEquals("/components/2/@catalogId", errors.single().path)
    }

    @Test
    fun testDuplicateCatalogIdsAreRejected() {
        val valA = CatalogValidator.fromJsonString(createCatalogAJson())
        assertFailsWith<IllegalArgumentException> {
            CompositeCatalogValidator.of(
                valA,
                CatalogValidator.fromJsonString(createCatalogAJson()),
            )
        }
    }

    private fun fnCatalog(catalogId: String, functions: String) =
        CatalogValidator.fromJsonString(
            """
        {
          "catalogId": "$catalogId",
          "components": {
            "Label": { "type": "object", "properties": { "text": { "${'$'}ref": "https://a2ui.org/specification/v1_0/common_types.json#/${'$'}defs/DynamicString" } }, "required": [] }
          },
          "functions": { $functions }
        }
        """
                .trimIndent()
        )

    @Test
    fun testFunctionCallResolvesByItsOwnCatalogIdThenTheSurfaceDefault() {
        val shout =
            """"shout": { "returnType": "string", "properties": { "@call": { "const": "shout" }, "args": { "type": "object", "properties": {}, "required": [] } } }"""
        val composite =
            CompositeCatalogValidator.of(fnCatalog("urn:a", ""), fnCatalog("urn:b", shout))
        fun label(call: JsonObject) = buildJsonObject {
            put("id", "l")
            put("component", "Label")
            put("text", call)
        }
        val callB = buildJsonObject {
            put("@call", "shout")
            put("catalogId", "urn:b")
        }
        val bare = buildJsonObject { put("@call", "shout") }
        val unheld = buildJsonObject {
            put("@call", "shout")
            put("catalogId", "urn:x")
        }

        assertEquals(
            emptyList(),
            composite.validateComponent(label(callB), "s1", 0, "urn:a"),
            "the call's catalogId selects B's functions",
        )
        assertEquals(
            emptyList(),
            composite.validateComponent(label(bare), "s1", 0, "urn:b"),
            "no catalogId: the surface default applies",
        )
        assertEquals(
            listOf("Unrecognized function 'shout' in a DynamicString value"),
            composite.validateComponent(label(bare), "s1", 0, "urn:a").map { it.message },
            "the default catalog declares no shout",
        )
        val explicitComponent = JsonObject(label(bare) + ("catalogId" to JsonPrimitive("urn:b")))
        assertEquals(
            listOf("Unrecognized function 'shout' in a DynamicString value"),
            composite.validateComponent(explicitComponent, "s1", 0, "urn:a").map { it.message },
            "a call never inherits the enclosing component's catalog",
        )
        val errors = composite.validateComponent(label(unheld), "s1", 0, "urn:a")
        assertEquals(
            "Catalog not found: urn:x. Catalog 'urn:x' is not supported by surface 's1'.",
            errors.single().message,
        )
        assertEquals("/components/0/text/catalogId", errors.single().path)
    }

    // --- #334: protocol versions ---

    private fun versioned(catalogId: String, version: String?) =
        CatalogValidator.fromJsonString(
            if (version == null) """{"catalogId":"$catalogId","components":{}}"""
            else """{"catalogId":"$catalogId","protocolVersion":"$version","components":{}}"""
        )

    @Test
    fun testACatalogOfAnotherProtocolVersionIsNotHeldAndItsIdFailsAsNotFound() {
        val composite =
            CompositeCatalogValidator.of(
                versioned("basic_v1_0", "1.0"),
                versioned("legacy_v0_9_catalog", "v0.9"),
            )
        assertEquals(listOf("basic_v1_0"), composite.supportedCatalogIds)
        assertEquals(mapOf("legacy_v0_9_catalog" to "v0.9"), composite.otherVersions)
        assertEquals(
            A2uiError.Surface(
                A2uiError.CATALOG_ERROR,
                "Protocol version mismatch: cannot mix catalog 'legacy_v0_9_catalog' (v0.9) with surface version 1.0.",
                "s1",
            ),
            composite.versionMismatchError("legacy_v0_9_catalog", "s1"),
        )
        assertEquals(null, composite.versionMismatchError("basic_v1_0", "s1"))
        val errors =
            composite.validateComponent(
                buildJsonObject {
                    put("id", "c1")
                    put("component", "Text")
                    put("catalogId", "legacy_v0_9_catalog")
                },
                "s1",
                0,
                "basic_v1_0",
            )
        assertEquals(
            "Catalog not found: legacy_v0_9_catalog (built for protocol v0.9, not 1.0). Catalog 'legacy_v0_9_catalog' is not supported by surface 's1'.",
            errors.single().message,
        )
        assertEquals("/components/0/@catalogId", errors.single().path)
    }

    @Test
    fun testOnlyTheExactBareVersionIsHeldAndUndeclaredIsUnchecked() {
        val composite =
            CompositeCatalogValidator.of(
                versioned("a", "v1.0"),
                versioned("b", "1.0"),
                versioned("c", null),
            )
        // #1567: "v1.0" is no longer equal to "1.0".
        assertEquals(listOf("b", "c"), composite.supportedCatalogIds)
        assertEquals(mapOf("a" to "v1.0"), composite.otherVersions)
        assertEquals(
            "Protocol version mismatch: cannot mix catalog 'a' (v1.0) with surface version 1.0.",
            composite.versionMismatchError("a", "s1")?.message,
        )
    }

    // --- #375: detail codes ---

    @Test
    fun testAMissingOrMistypedComponentNameCarriesADetailCode() {
        val composite =
            CompositeCatalogValidator.of(
                CatalogValidator.fromJsonString(createCatalogAJson()),
                CatalogValidator.fromJsonString(createCatalogBJson()),
            )
        val missing =
            composite
                .validateComponent(
                    buildJsonObject { put("id", "a") },
                    "s1",
                    0,
                    "urn:anysdui:catalog-a:1.0.0",
                )
                .single()
        assertEquals(
            "/components/0/component" to dev.fediim.anysdui.protocol.A2uiError.MISSING_FIELD,
            missing.path to missing.detailCode,
        )

        val mistyped =
            composite
                .validateComponent(
                    buildJsonObject {
                        put("id", "a")
                        put("component", buildJsonObject {})
                    },
                    "s1",
                    0,
                    "urn:anysdui:catalog-a:1.0.0",
                )
                .single()
        assertEquals(
            "/components/0/component" to dev.fediim.anysdui.protocol.A2uiError.TYPE_MISMATCH,
            mistyped.path to mistyped.detailCode,
        )
    }

    // ---- #423 part 3 (T19) ----

    @Test
    fun testACompositeRefusesAMemberWithNoOrABlankCatalogId() {
        val withId = CatalogValidator.fromJsonString(createCatalogAJson())
        for (json in
            listOf(
                """{ "components": {} }""",
                """{ "catalogId": "", "components": {} }""",
                """{ "catalogId": " ", "components": {} }""",
            )) {
            val error =
                assertFailsWith<IllegalArgumentException> {
                    CompositeCatalogValidator.of(withId, CatalogValidator.fromJsonString(json))
                }
            assertTrue("non-blank catalogId" in error.message.orEmpty(), error.message)
            assertTrue("index 1" in error.message.orEmpty(), error.message)
        }
    }

    @Test
    fun testCatalogsWithIdsStillComposeAndALoneCatalogWithNoIdStillLoads() {
        val a = CatalogValidator.fromJsonString(createCatalogAJson())
        val b = CatalogValidator.fromJsonString(createCatalogBJson())
        assertEquals(
            listOf(catalogA, catalogB),
            CompositeCatalogValidator.of(a, b).supportedCatalogIds,
        )
        assertEquals("", CatalogValidator.fromJsonString("""{ "components": {} }""").catalogId)
    }

    @Test
    fun testTheReservedSurfaceRefusalCutsALongCatalogId() {
        val error =
            assertFailsWith<IllegalArgumentException> {
                CatalogValidator.fromJsonString(
                    """{ "catalogId": "${"c".repeat(100_000)}", "components": { "Surface": {} } }"""
                )
            }
        assertTrue(error.message.orEmpty().length < 300, "${error.message.orEmpty().length}")
        assertTrue("reserved" in error.message.orEmpty(), error.message)
    }

    @Test
    fun testChildReferenceFieldDelegatesByResolvedCatalog() {
        val catalog =
            CatalogValidator.fromJsonString(
                """
                { "catalogId": "urn:test:field", "components": {
                  "Stack": { "type": "object", "properties": { "slots": { "type": "array", "items": { "REF": "common_types.json#/DEFS/ComponentId" } } } } } }
                """
                    .replace("REF", "\$ref")
                    .replace("DEFS", "\$defs")
            )
        val composite = CompositeCatalogValidator(listOf(catalog))
        val stack =
            Json.parseToJsonElement(
                """{"id": "p", "component": "Stack", "slots": ["held", "missing"]}"""
            ) as JsonObject
        assertEquals("slots[1]", composite.childReferenceField(stack, "missing", "urn:test:field"))
        assertNull(composite.childReferenceField(stack, "absent", "urn:test:field"))
    }

    @Test
    fun testCatalogResolutionFaultsAreTaggedCatalogUnresolved() {
        val unheld =
            composite().validateComponent(compB(JsonPrimitive("urn:other")), "s1", 2, catalogA)
        assertEquals(A2uiError.CATALOG_UNRESOLVED, unheld.single().detailCode)
        val noDefault = composite().validateComponent(compB(), "s1", 2)
        assertEquals(A2uiError.CATALOG_UNRESOLVED, noDefault.single().detailCode)
        val otherVersion =
            CompositeCatalogValidator.of(
                    versioned("legacy", "v0.9"),
                    versioned("basic_v1_0", "1.0"),
                )
                .validateComponent(
                    buildJsonObject {
                        put("id", "c1")
                        put("component", "Text")
                        put("catalogId", "legacy")
                    },
                    "s1",
                    0,
                    "basic_v1_0",
                )
        assertEquals(A2uiError.CATALOG_UNRESOLVED, otherVersion.single().detailCode)
    }

    @Test
    fun testNonStringCatalogIdAndHeldCatalogAreNotTagged() {
        val nonString = composite().validateComponent(compB(JsonPrimitive(7)), "s1", 2, catalogA)
        assertNull(nonString.single().detailCode)
        assertEquals(emptyList(), composite().validateComponent(compB(), "s1", 2, catalogB))
    }

    // --- #1682: the `@` envelope keys ---

    private fun compBRaw(vararg extra: Pair<String, JsonElement>) = buildJsonObject {
        put("id", "b1")
        put("component", "CompB")
        put("theme", "blue")
        extra.forEach { (k, v) -> put(k, v) }
    }

    @Test
    fun testBothCatalogIdFormsAreRejectedAtTheBareKey() {
        val errors =
            composite()
                .validateComponent(
                    compBRaw(
                        "catalogId" to JsonPrimitive(catalogB),
                        "@catalogId" to JsonPrimitive(catalogB),
                    ),
                    "s1",
                    2,
                    catalogA,
                )
        assertEquals("/components/2/catalogId", errors.single().path)
        assertEquals(A2uiError.INVALID_VALUE, errors.single().detailCode)
    }

    @Test
    fun testBothFormsAreRejectedInATree() {
        val result =
            composite()
                .validateTree(
                    listOf(
                        compBRaw(
                            "catalogId" to JsonPrimitive(catalogB),
                            "@catalogId" to JsonPrimitive(catalogB),
                        )
                    ),
                    "s1",
                    ValidationMode.STRICT,
                    catalogA,
                )
        assertEquals(listOf("/components/0/catalogId"), result.errors.map { it.path })
    }

    @Test
    fun testNullCatalogIdInEitherFormIsAnError() {
        for (key in listOf("@catalogId", "catalogId")) {
            val errors = composite().validateComponent(compBRaw(key to JsonNull), "s1", 2, catalogA)
            assertEquals("@catalogId must be a string", errors.single().message, key)
            assertEquals("/components/2/@catalogId", errors.single().path, key)
        }
    }

    @Test
    fun testBareAndAtCatalogIdRouteTheSameWay() {
        for (key in listOf("@catalogId", "catalogId")) {
            assertEquals(
                emptyList(),
                composite()
                    .validateComponent(compBRaw(key to JsonPrimitive(catalogB)), "s1", 2, catalogA),
                key,
            )
        }
    }

    @Test
    fun testAnUnknownAtCatalogIdFailsAtItsAtPath() {
        val errors =
            composite()
                .validateComponent(
                    compBRaw("@catalogId" to JsonPrimitive("urn:other")),
                    "s1",
                    2,
                    catalogA,
                )
        assertEquals("/components/2/@catalogId", errors.single().path)
    }

    @Test
    fun testAtCatalogIdRoutesWhenTheTargetDeclaresItsOwnCatalogId() {
        val own =
            """
            {"catalogId": "urn:own", "components": {"Owner": {"type": "object",
              "properties": {"id": {"type": "string"}, "component": {"type": "string"},
                             "catalogId": {"type": "number"}},
              "required": ["id", "component"]}}}
            """
        val composite =
            CompositeCatalogValidator.of(
                CatalogValidator.fromJsonString(createCatalogAJson()),
                CatalogValidator.fromJsonString(own),
            )
        val node = buildJsonObject {
            put("id", "o")
            put("component", "Owner")
            put("@catalogId", "urn:own")
            put("catalogId", 5)
        }
        assertEquals(emptyList(), composite.validateComponent(node, "s1", 0, catalogA))
    }

    @Test
    fun testBareAndAtChecksAndAccessibilityBothValidate() {
        val validator = CatalogValidator.fromJsonString(createCatalogBJson())
        val composite = CompositeCatalogValidator.of(validator)
        val bad = buildJsonObject { put("role", "no-such-role") }
        for (key in listOf("accessibility", "@accessibility")) {
            val errors = composite.validateComponent(compBRaw(key to bad), "s1", 0, catalogB)
            assertEquals(
                true,
                errors.all { it.path.startsWith("/components/0/@accessibility") },
                key,
            )
            assertEquals(true, errors.isNotEmpty(), key)
        }
    }
}
