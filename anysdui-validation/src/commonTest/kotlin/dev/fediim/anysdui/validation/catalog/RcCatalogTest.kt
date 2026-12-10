package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.validation.CallableFrom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** MIG-05b: the v1.0 catalog loader, its serializer and the identifier rule. */
class RcCatalogTest {

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun refusal(text: String, version: String? = "v1.0"): String =
        assertFailsWith<RcCatalogException> {
                RcCatalog.fromJson(json(text), protocolVersion = version)
            }
            .message
            .orEmpty()

    // --- fromJson

    @Test
    fun readsIdentityEntriesAndTheme() {
        val catalog =
            RcCatalog.fromJson(
                json(
                    """
                {"catalogId": "c", "protocolVersion": "v1.0", "instructions": "use it",
                 "components": {"Text": {"type": "object"}},
                 "functions": {"fetchData": {"returnType": "object", "allowedCallers": "agentOnly"},
                              "openUrl": {"returnType": "void", "allowedCallers": "rendererOnly", "requiresUserActivation": true}},
                 "theme": {"type": "object"}, "${'$'}defs": {"theme": {"type": "string"}, "Extra": {"type": "number"}}}
                """
                )
            )
        assertEquals("c", catalog.catalogId)
        assertEquals("v1.0", catalog.protocolVersion)
        assertEquals("use it", catalog.instructions)
        assertEquals(json("""{"type": "object"}"""), catalog.components["Text"])
        assertEquals(setOf("fetchData", "openUrl"), catalog.functions.keys)
        assertEquals(json("""{"type": "object"}"""), catalog.theme)
        assertEquals(setOf("theme", "Extra"), catalog.definitions.keys)

        val metadata = catalog.functionMetadata("openUrl")!!
        assertEquals("void", metadata.returnType)
        assertEquals(CallableFrom.RENDERER_ONLY, metadata.allowedCallers)
        assertTrue(metadata.requiresUserActivation)
        assertEquals(
            CallableFrom.AGENT_ONLY,
            catalog.functionMetadata("fetchData")!!.allowedCallers,
        )
        assertNull(catalog.functionMetadata("unknown"))
    }

    @Test
    fun themeFallsBackToTheDefinitionThenToEmpty() {
        val fromDefs =
            RcCatalog.fromJson(
                json("""{"catalogId": "c", "${'$'}defs": {"theme": {"type": "string"}}}"""),
                protocolVersion = "v1.0",
            )
        assertEquals(json("""{"type": "string"}"""), fromDefs.theme)
        val none = RcCatalog.fromJson(json("""{"catalogId": "c"}"""), protocolVersion = "v1.0")
        assertEquals(JsonObject(emptyMap()), none.theme)
        assertEquals(emptyMap(), none.components)
    }

    @Test
    fun theOverridesWinOverTheDocument() {
        val catalog =
            RcCatalog.fromJson(
                json("""{"catalogId": "original", "protocolVersion": "v0.9"}"""),
                "overridden",
                "v1.0",
            )
        assertEquals("overridden", catalog.catalogId)
        assertEquals("v1.0", catalog.protocolVersion)
    }

    @Test
    fun aMissingIdOrVersionIsRefused() {
        assertEquals(
            "catalog_id must be provided or exist in catalog schema.",
            refusal("""{"components": {}}"""),
        )
        assertEquals(
            "protocol_version must be provided.",
            refusal("""{"catalogId": "c"}""", version = null),
        )
    }

    @Test
    fun aFieldOfTheWrongTypeIsRefusedAndNothingElseIsThrown() {
        val documents =
            listOf(
                """{"catalogId": 7}""",
                """{"catalogId": "c", "protocolVersion": ["v1.0"]}""" to null,
                """{"catalogId": "c", "instructions": {}}""",
                """{"catalogId": "c", "components": []}""",
                """{"catalogId": "c", "functions": "none"}""",
                """{"catalogId": "c", "components": {"Text": "object"}}""",
                """{"catalogId": "c", "functions": {"f": 1}}""",
                """{"catalogId": "c", "theme": []}""",
                """{"catalogId": "c", "${'$'}defs": 3}""",
                """{"catalogId": "c", "${'$'}defs": {"theme": "dark"}}""",
                """{"catalogId": "c", "components": {"Text": {"properties": ["id"]}}}""",
            )
        refusal(
            """{"catalogId": "c", "components": {"Text": {"properties": ["id"]}}}""",
            version = "v0.9",
        )
        for (document in documents) {
            if (document is Pair<*, *>) refusal(document.first as String, version = null)
            else refusal(document as String)
        }
    }

    // --- toSchema

    @Test
    fun serializesTheInlineTextCatalogOfTheConformanceSuite() {
        val component =
            """{"type": "object", "properties": {"id": {"type": "string"}, "component": {"const": "Text"}, "text": {"type": "string"}}, "required": ["id", "component", "text"]}"""
        val schema =
            RcCatalog.fromJson(
                    json(
                        """{"catalogId": "https://a2ui.org/catalogs/v10/basic", "components": {"Text": $component}}"""
                    ),
                    protocolVersion = "v1.0",
                )
                .toSchema()
        assertEquals(
            json(
                """
                {"${'$'}schema": "https://json-schema.org/draft/2020-12/schema", "catalogId": "https://a2ui.org/catalogs/v10/basic",
                 "components": {"Text": $component},
                 "${'$'}defs": {"anyComponent": {"oneOf": [{"${'$'}ref": "#/components/Text"}], "discriminator": {"propertyName": "component"}}}}
                """
            ),
            schema,
        )
    }

    @Test
    fun aComponentGetsItsConstantItsRequirementAndUnevaluatedProperties() {
        val schema =
            RcCatalog.fromJson(
                    json(
                        """
                {"catalogId": "c",
                 "components": {
                   "Box": {"type": "object", "properties": {"component": {"type": "string"}}, "additionalProperties": false},
                   "Kept": {"properties": {"component": {"const": "Other"}}, "required": ["component"], "additionalProperties": true, "unevaluatedProperties": false},
                   "Bare": {"type": "object", "additionalProperties": false}
                 }}
                """
                    ),
                    protocolVersion = "v1.0",
                )
                .toSchema()
        val components = schema.getValue("components").jsonObject
        assertEquals(
            json(
                """{"type": "object", "properties": {"component": {"const": "Box"}}, "required": ["component"], "unevaluatedProperties": false}"""
            ),
            components["Box"],
        )
        assertEquals(
            json(
                """{"properties": {"component": {"const": "Other"}}, "required": ["component"], "additionalProperties": true, "unevaluatedProperties": false}"""
            ),
            components["Kept"],
        )
        assertEquals(
            json("""{"type": "object", "unevaluatedProperties": false}"""),
            components["Bare"],
        )
    }

    @Test
    fun definitionsCarryTheThemeAndRegeneratedUnions() {
        val schema =
            RcCatalog.fromJson(
                    json(
                        """
                {"catalogId": "c", "instructions": "hint", "theme": {"type": "object"},
                 "components": {"A": {"type": "object", "${'$'}defs": {"Local": {"type": "string"}, "Shared": {"type": "boolean"}}}},
                 "functions": {"f": {"returnType": "string"}},
                 "${'$'}defs": {"Shared": {"type": "number"}, "anyComponent": {"oneOf": [{"${'$'}ref": "#/components/A"}, {"${'$'}ref": "#/components/Stale"}]}, "anyFunction": {"oneOf": [{"${'$'}ref": "#/functions/f"}, {"${'$'}ref": "#/functions/gone"}]}}}
                """
                    ),
                    protocolVersion = "v1.0",
                )
                .toSchema()
        assertEquals("\"hint\"", schema["instructions"].toString())
        assertEquals(json("""{"A": {"type": "object"}}"""), schema["components"])
        assertEquals(
            json(
                """
                {"Shared": {"type": "number"}, "theme": {"type": "object"}, "Local": {"type": "string"},
                 "anyComponent": {"oneOf": [{"${'$'}ref": "#/components/A"}], "discriminator": {"propertyName": "component"}},
                 "anyFunction": {"oneOf": [{"${'$'}ref": "#/functions/f"}]}}
                """
            ),
            schema["\$defs"],
        )
        val forged =
            RcCatalog.fromJson(
                    json(
                        """{"catalogId": "c", "functions": {"f": {"${'$'}defs": {"anyComponent": {"oneOf": []}, "anyFunction": {}, "theme": "dark", "Local": {}}}}}"""
                    ),
                    protocolVersion = "v1.0",
                )
                .toSchema()
        assertEquals(setOf("Local", "anyFunction"), forged.getValue("\$defs").jsonObject.keys)
        val slashed =
            RcCatalog.fromJson(
                    json("""{"catalogId": "c", "components": {"a/b~c": {}}}"""),
                    protocolVersion = "v0.9",
                )
                .toSchema()
        assertEquals(
            json(
                """{"oneOf": [{"${'$'}ref": "#/components/a~1b~0c"}], "discriminator": {"propertyName": "component"}}"""
            ),
            slashed.getValue("\$defs").jsonObject["anyComponent"],
        )
        val empty =
            RcCatalog.fromJson(json("""{"catalogId": "c"}"""), protocolVersion = "v1.0").toSchema()
        assertEquals(setOf("\$schema", "catalogId"), empty.keys)
    }

    @Test
    fun theTypedBasicCatalogSurvivesALoadAndSerialize() {
        val typed = TypedBasicCatalog.catalogSchema()
        assertEquals(typed, RcCatalog.fromJson(typed, protocolVersion = "v1.0").toSchema())
    }

    @Test
    fun theValidationSchemaFlattensMixinsAndBundlesTheCommonTypes() {
        val schema =
            RcCatalog.fromJson(
                    json(
                        """
                        {"catalogId": "c", "protocolVersion": "v1.0",
                         "components": {"Box": {"type": "object", "allOf": [
                           {"${'$'}ref": "common_types.json#/${'$'}defs/ComponentCommon"},
                           {"${'$'}ref": "common_types.json#/${'$'}defs/Checkable"},
                           {"type": "object", "properties": {
                             "component": {"const": "Box"},
                             "text": {"${'$'}ref": "common_types.json#/${'$'}defs/DynamicString"}},
                            "required": ["component", "text"]}]}}}
                        """
                    )
                )
                .validationSchema()
        assertEquals(JsonPrimitive("1.0"), schema["protocolVersion"])
        val box = schema.getValue("components").jsonObject.getValue("Box").jsonObject
        assertEquals(
            setOf("id", "@accessibility", "@metadata", "@checks", "text", "component"),
            box.getValue("properties").jsonObject.keys,
        )
        assertEquals(
            Json.parseToJsonElement("""["id", "text", "component"]"""),
            box.getValue("required"),
        )
        assertNull(box["allOf"])
        val defs = schema.getValue("\$defs").jsonObject.keys
        for (name in
            listOf(
                "ComponentId",
                "AccessibilityAttributes",
                "Extensions",
                "CheckRule",
                "DynamicString",
            )) {
            assertTrue(name in defs, name)
        }
        assertFalse("ComponentCommon" in defs || "Checkable" in defs)
        assertFalse(schema.toString().contains("common_types.json"))
    }

    // --- identifiers

    @Test
    fun identifiersFollowUax31() {
        val valid =
            listOf(
                "MyComponent_1",
                "format_text_1",
                "@index",
                "_x",
                "Component_\u2113",
                "a\u00B7b",
                "\u0915\u094D\u0937",
                "\u2118x",
                "a\u0E33",
                "a\u200Cb",
                "a\u200Db",
                "a\u30FBb",
                "a\uFF65b",
                "\uD835\uDC9C",
                "\uD835\uDC9Cx",
                "x\uD835\uDFCE",
                "\uD840\uDC00",
                "a\uDB40\uDD00",
            )
        val invalid =
            listOf(
                "",
                "@",
                "@@x",
                "My-Component",
                "123InvalidComponent",
                "invalid-prop-name!",
                "\u094Da",
                "1a",
                "Component\u2013Name",
                "prop\u2014name",
                "func\u058Aname",
                "\u309Bx",
                "a\u309B",
                "\u037Ax",
                "a\u037A",
                "\u0E33a",
                "\uFE70x",
                "a\uFE70",
                "\u200Cb",
                "\uD835\uDFCEx",
                "\uDB40\uDD00x",
                "a\uD83D\uDE00",
                "a\uD835\uDC9D",
                "a\uD835",
                "a\uDC9C",
                "a\uDC9C\uD835",
            )
        val listed =
            listOf("a\u0387", "a\u0EB3", "a\uFF9E", "\u1885x", "\u212Ex", "a\u1369", "a\u19DA")
        val refused =
            listOf(
                "\u0EB3a",
                "\uFF9Ea",
                "\u2E2Fx",
                "a\u2E2F",
                "\uFC5Ex",
                "a\uFC63",
                "a\uFDFA",
                "\uFDFBx",
                "a\uFE7E",
            )
        for (name in valid + listed) assertTrue(isUax31Identifier(name), "expected valid: $name")
        for (name in invalid + refused) assertFalse(
            isUax31Identifier(name),
            "expected invalid: $name",
        )
    }

    /**
     * Per plane with any member: the count and the sum of the code points with the property,
     * computed by CPython 3.15 from `str.isidentifier()` and equal to DerivedCoreProperties-17.0.0.
     */
    @Test
    fun xidPropertiesMatchTheUnicode17ReferenceOnEveryPlane() {
        fun digest(property: (Int) -> Boolean): Map<Int, Pair<Int, Long>> =
            (0..0x10FFFF)
                .filter(property)
                .groupBy { it shr 16 }
                .mapValues { (_, codePoints) ->
                    codePoints.size to codePoints.sumOf { it.toLong() }
                }
        assertEquals(
            mapOf(
                0 to (49028 to 1537389849L),
                1 to (21923 to 1956956616L),
                2 to (61513 to 9956527268L),
                3 to (13429 to 2730453588L),
            ),
            digest(::isXidStart),
        )
        assertEquals(
            mapOf(
                0 to (50779 to 1556659783L),
                1 to (23260 to 2076810749L),
                2 to (61513 to 9956527268L),
                3 to (13429 to 2730453588L),
                14 to (240 to 220291080L),
            ),
            digest(::isXidContinue),
        )
    }

    /**
     * Supplementary-plane samples with the CPython 3.15 verdict as (`XID_Start`, `XID_Continue`).
     */
    @Test
    fun xidPropertiesMatchTheReferenceSample() {
        val sample =
            mapOf(
                0x10000 to (true to true),
                0x1D49C to (true to true),
                0x1D49D to (false to false),
                0x1D7CE to (false to true),
                0x16FF0 to (false to true),
                0x1F600 to (false to false),
                0x20000 to (true to true),
                0x2A6DF to (true to true),
                0x2A6E0 to (false to false),
                0x323AF to (true to true),
                0xE0100 to (false to true),
                0xE01EF to (false to true),
                0xE01F0 to (false to false),
                0x10FFFF to (false to false),
                0x110000 to (false to false),
                -1 to (false to false),
            )
        for ((codePoint, expected) in sample) {
            assertEquals(
                expected,
                isXidStart(codePoint) to isXidContinue(codePoint),
                "U+${codePoint.toString(16)}",
            )
        }
    }

    @Test
    fun eachKindOfNameIsCheckedFromV1AndReportedAsItsKind() {
        val base = """"catalogId": "c""""
        assertEquals(
            "Invalid UAX #31 component identifier: 'My-Component'",
            refusal("""{$base, "components": {"My-Component": {}}}"""),
        )
        assertEquals(
            "Invalid UAX #31 property identifier: 'bad-prop'",
            refusal("""{$base, "components": {"Ok": {"properties": {"bad-prop": {}}}}}"""),
        )
        assertEquals(
            "Invalid UAX #31 function identifier: 'bad-fn'",
            refusal("""{$base, "functions": {"bad-fn": {}}}"""),
        )
        val argument = "Invalid UAX #31 argument identifier: 'bad-arg'"
        assertEquals(
            argument,
            refusal("""{$base, "functions": {"f": {"parameters": {"bad-arg": {}}}}}"""),
        )
        assertEquals(
            argument,
            refusal("""{$base, "functions": {"f": {"properties": {"bad-arg": {}}}}}"""),
        )
        assertEquals(
            argument,
            refusal(
                """{$base, "functions": {"f": {"properties": {"args": {"properties": {"bad-arg": {}}}}}}}"""
            ),
        )

        val old =
            RcCatalog.fromJson(
                json("""{$base, "components": {"My-Component": {}}}"""),
                protocolVersion = "v0.9",
            )
        assertEquals(setOf("My-Component"), old.components.keys)
        assertEquals(
            setOf("My-Component"),
            RcCatalog.fromJson(
                    json("""{$base, "components": {"My-Component": {}}}"""),
                    protocolVersion = "0.9.1",
                )
                .components
                .keys,
        )
        refusal("""{$base, "components": {"My-Component": {}}}""", version = "next")
    }

    @Test
    fun aRejectedNameIsEchoedCutAndWithoutBidiControls() {
        val long = "x-" + "a".repeat(198)
        val message = refusal("""{"catalogId": "c", "components": {"$long": {}}}""")
        assertEquals("Invalid UAX #31 component identifier: '${long.take(64)}\u2026'", message)
        val bidi = refusal("""{"catalogId": "c", "components": {"a\u202Eb-": {}}}""")
        assertEquals("Invalid UAX #31 component identifier: 'a\uFFFDb-'", bidi)
        val split = "x-" + "a".repeat(61) + "\uD835\uDC9C" + "b"
        assertEquals(
            "Invalid UAX #31 component identifier: '${split.take(63)}\u2026'",
            refusal("""{"catalogId": "c", "components": {"$split": {}}}"""),
        )
        assertEquals(
            "Invalid UAX #31 component identifier: 'a??'",
            refusal("""{"catalogId": "c", "components": {"a\uD83D\uDE00": {}}}"""),
        )
    }

    @Test
    fun theSchemaIdIsKeptAndANonStringIdIsIgnored() {
        fun load(text: String) = RcCatalog.fromJson(json(text), protocolVersion = "v1.0")
        val withId = load("""{"catalogId": "c", "${'$'}id": "https://example.com/x.json"}""")
        assertEquals("https://example.com/x.json", withId.schemaId)
        assertNull(load("""{"catalogId": "c", "${'$'}id": 7}""").schemaId)
        assertNull(load("""{"catalogId": "c"}""").schemaId)
    }

    // --- external $ref

    private fun withRef(ref: String, version: String? = "v1.0"): String? =
        try {
            RcCatalog.fromJson(
                json(
                    """{"catalogId": "c", "components": {"A": {"type": "object", "properties": {"x": {"REF": "$ref"}}}}}"""
                        .replace("REF", "\$ref")
                ),
                protocolVersion = version,
            )
            null
        } catch (e: RcCatalogException) {
            e.message.orEmpty()
        }

    @Test
    fun anExternalRefIsRefusedFromV1() {
        for (ref in
            listOf(
                "other.json#/components/X",
                "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json#/components/X",
            )) {
            val message = withRef(ref).orEmpty()
            assertTrue("Unsupported external \$ref" in message, "$ref: $message")
        }
    }

    @Test
    fun anExternalRefInAFunctionArgIsRefused() {
        val message =
            refusal(
                """{"catalogId": "c", "functions": {"f": {"properties": {"args": {"properties": {"a": {"REF": "other_catalog.json#/functions/g"}}}}}}}"""
                    .replace("REF", "\$ref")
            )
        assertTrue("Unsupported external \$ref" in message, message)
        assertTrue("/functions/f" in message, message)
    }

    @Test
    fun theSupportedRefsLoad() {
        for (ref in
            listOf(
                "#/\$defs/A",
                "common_types.json#/\$defs/Child",
                "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/Child",
                "https://other.example/common_types.json#/\$defs/X",
                "catalog.json#/\$defs/anyComponent",
                "anysdui_types.m3.json#/\$defs/ColorRef",
            )) {
            assertNull(withRef(ref), ref)
        }
    }

    @Test
    fun anAnysduiTypesRefIntoComponentsIsStillAcceptedWithoutAPointerCheck() {
        assertNull(withRef("anysdui_types.m3.json#/components/X"))
    }

    @Test
    fun aV09DocumentMayStillReferenceAnotherDocument() {
        assertNull(withRef("other.json#/components/X", "0.9"))
    }

    // --- requiresUserActivation

    private fun functions(body: String, defs: String = "", version: String? = "v1.0") =
        """{"catalogId": "c", "functions": {$body}$defs}"""
            .let { RcCatalog.fromJson(json(it), protocolVersion = version) }

    @Test
    fun aFunctionThatRequiresActivationMustBeRendererOnly() {
        for (callers in listOf("\"agentOnly\"", "\"rendererOrAgent\"", "7")) {
            val message =
                assertFailsWith<RcCatalogException> {
                        functions(
                            """"f": {"returnType": "void", "allowedCallers": $callers, "requiresUserActivation": true}"""
                        )
                    }
                    .message
                    .orEmpty()
            assertTrue("requiresUserActivation" in message, message)
        }
    }

    @Test
    fun aFunctionLeftOutOfTheUnionStillHasItsActivationRuleChecked() {
        val defs =
            """, "${'$'}defs": {"anyFunction": {"oneOf": [{"${'$'}ref": "#/functions/ok"}]}}"""
        assertFailsWith<RcCatalogException> {
            functions(
                """"ok": {"returnType": "void"}, "left": {"returnType": "void", "allowedCallers": "agentOnly", "requiresUserActivation": true}""",
                defs,
            )
        }
        val loaded =
            functions(
                """"ok": {"returnType": "void"}, "not-ident": {"returnType": "void"}""",
                defs,
            )
        assertEquals(setOf("ok"), loaded.functions.keys)
    }

    @Test
    fun theActivationRuleAcceptsTheLegalCombinations() {
        for (entry in
            listOf(
                """{"returnType": "void", "allowedCallers": "rendererOnly", "requiresUserActivation": true}""",
                """{"returnType": "void", "requiresUserActivation": true}""",
                """{"returnType": "void", "allowedCallers": "agentOnly", "requiresUserActivation": false}""",
            )) {
            assertEquals(setOf("f"), functions(""""f": $entry""").functions.keys)
        }
        assertEquals(
            setOf("f"),
            functions(
                    """"f": {"returnType": "void", "allowedCallers": "agentOnly", "requiresUserActivation": true}""",
                    version = "v0.9",
                )
                .functions
                .keys,
        )
    }

    // --- component metadata

    private fun withComponentMetadata(metadata: String): RcCatalog =
        RcCatalog.fromJson(
            json(
                """{"catalogId": "c", "components": {"Text": {"type": "object", "metadata": $metadata}}}"""
            ),
            protocolVersion = "v1.0",
        )

    @Test
    fun componentMetadataIsReturnedOrNull() {
        val catalog =
            RcCatalog.fromJson(
                json(
                    """{"catalogId": "c", "metadata": {"x-vendor": 1}, "components": {"Text": {"metadata": {"extensions": {"a_b": 1}}}, "Card": {}}}"""
                ),
                protocolVersion = "v1.0",
            )
        assertEquals(json("""{"extensions": {"a_b": 1}}"""), catalog.componentMetadata("Text"))
        assertNull(catalog.componentMetadata("Card"))
        assertNull(catalog.componentMetadata("Missing"))
        assertEquals(json("""{"x-vendor": 1}"""), catalog.metadata)
    }

    @Test
    fun aBadComponentMetadataEnvelopeIsRefusedAsAMetadataException() {
        for (metadata in
            listOf(
                """{"extensions": {"a.b": 1}}""",
                """{"extensions": {"@x": 1}}""",
                """{"extensions": []}""",
                """[]""",
            )) {
            assertFailsWith<RcCatalogMetadataException>(metadata) {
                withComponentMetadata(metadata)
            }
        }
        withComponentMetadata("null")
        val long = "a.".repeat(50_000)
        val message =
            assertFailsWith<RcCatalogMetadataException> {
                    withComponentMetadata("""{"extensions": {"$long": 1}}""")
                }
                .message
                .orEmpty()
        assertTrue(message.length < 300, message.length.toString())
    }

    @Test
    fun aNonObjectCatalogMetadataIsRefused() {
        assertFailsWith<RcCatalogException> {
            RcCatalog.fromJson(
                json("""{"catalogId": "c", "metadata": 3}"""),
                protocolVersion = "v1.0",
            )
        }
    }

    // --- derive

    private val source =
        RcCatalog.fromJson(
            json(
                """{"catalogId": "src", "protocolVersion": "v1.0", "${'$'}id": "https://x/y.json", "instructions": "hi", "metadata": {"x-v": 1},
                    "theme": {"type": "object"},
                    "components": {"A": {"type": "object"}, "B": {"type": "object"}, "C": {"type": "object"}},
                    "functions": {"f": {"returnType": "void"}, "g": {"returnType": "void"}}}"""
            )
        )

    @Test
    fun deriveKeepsInListOrderAndAddReplaces() {
        val derived =
            source.derive(
                "d",
                components =
                    listOf(
                        RcCatalog.Entry.Keep("C"),
                        RcCatalog.Entry.Add("A", json("""{"type": "string"}""")),
                    ),
                functions = listOf(RcCatalog.Entry.Keep("g")),
            )
        assertEquals(listOf("C", "A"), derived.components.keys.toList())
        assertEquals(json("""{"type": "string"}"""), derived.components["A"])
        assertEquals(listOf("g"), derived.functions.keys.toList())
        assertEquals("d", derived.catalogId)
        assertNull(derived.schemaId)
        assertNull(derived.instructions)
        assertEquals("v1.0", derived.protocolVersion)
        assertEquals(source.theme, derived.theme)
        assertEquals(source.metadata, derived.metadata)
        assertEquals("hi", source.derive("d", instructions = "hi").instructions)
    }

    @Test
    fun deriveWithNullListsKeepsEveryEntry() {
        val derived = source.derive("d")
        assertEquals(listOf("A", "B", "C"), derived.components.keys.toList())
        assertEquals(listOf("f", "g"), derived.functions.keys.toList())
    }

    @Test
    fun deriveRefusesUnknownNamesAnEmptyIdAndBadAdds() {
        assertFailsWith<RcCatalogException> {
            source.derive("d", components = listOf(RcCatalog.Entry.Keep("Z")))
        }
        assertFailsWith<RcCatalogException> {
            source.derive("d", functions = listOf(RcCatalog.Entry.Keep("z")))
        }
        assertFailsWith<RcCatalogException> { source.derive("") }
        assertFailsWith<RcCatalogException> {
            source.derive("d", components = listOf(RcCatalog.Entry.Add("a-b", json("{}"))))
        }
        assertFailsWith<RcCatalogException> {
            source.derive(
                "d",
                functions =
                    listOf(
                        RcCatalog.Entry.Add(
                            "h",
                            json(
                                """{"returnType": "void", "allowedCallers": "agentOnly", "requiresUserActivation": true}"""
                            ),
                        )
                    ),
            )
        }
    }

    @Test
    fun deriveRefusesAnAddedSchemaWithAnExternalRef() {
        assertFailsWith<RcCatalogException> {
            source.derive(
                "d",
                components =
                    listOf(
                        RcCatalog.Entry.Add(
                            "A",
                            json(
                                """{"properties": {"p": {"${'$'}ref": "https://evil/x.json#/a"}}}"""
                            ),
                        )
                    ),
            )
        }
    }

    /** #1948 (upstream #4558): only the four `@` envelope mixin keys may name a property. */
    @Test
    fun onlyTheEnvelopeMixinKeysMayStartAPropertyNameWithAt() {
        val loaded =
            RcCatalog.fromJson(
                json(
                    """
                {"catalogId": "c", "components": {"Card": {"type": "object", "properties": {
                 "@catalogId": {"type": "string"}, "@metadata": {"type": "object"},
                 "@accessibility": {"type": "object"}, "@checks": {"type": "array"}}}}}
                """
                ),
                protocolVersion = "v1.0",
            )
        assertEquals(setOf("Card"), loaded.components.keys)
        assertTrue(
            "@custom" in
                refusal(
                    """{"catalogId": "c", "components": {"Card": {"type": "object", "properties": {"@custom": {"type": "string"}}}}}"""
                )
        )
    }
}
