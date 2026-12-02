package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * #413: the `from_json` and `validation_schema` adapter compares what it claims to and refuses what
 * it cannot verify.
 */
class CatalogAdapterTest {

    private fun run(action: String, body: String): CaseOutcome =
        CaseRunner.run(
            ConformanceCase(
                "catalog.yaml",
                Json.parseToJsonElement("""{"name": "t", "action": "$action", $body}""").jsonObject,
            )
        )

    private fun failure(action: String, body: String): String =
        assertIs<CaseOutcome.Fail>(run(action, body)).detail

    private val catalog =
        """"catalog": {"protocolVersion": "1.0", "catalogId": "c",
        "components": {"Text": {"type": "object"}}, "functions": {"f": {"returnType": "string"}}}"""

    @Test
    fun anExpectedSchemaMustEqualTheLoadedOne() {
        assertIs<CaseOutcome.Pass>(
            run(
                "from_json",
                """$catalog, "expect": {"components": {"Text": {"type": "object"}}, "functions": {"f": {"returnType": "string"}}}""",
            )
        )
        assertTrue(
            "component 'Text'" in
                failure(
                    "from_json",
                    """$catalog, "expect": {"components": {"Text": {"type": "string"}}}""",
                )
        )
        assertTrue(
            "function 'f'" in
                failure(
                    "from_json",
                    """$catalog, "expect": {"functions": {"f": {"returnType": "number"}}}""",
                )
        )
        assertEquals(
            "component 'Missing' was not loaded",
            failure("from_json", """$catalog, "expect": {"components": {"Missing": {}}}"""),
        )
        assertEquals(
            "catalogId 'c', expected 'd'",
            failure("from_json", """$catalog, "expect": {"catalogId": "d"}"""),
        )
        assertEquals(
            "protocolVersion '1.0', expected 'v0.9'",
            failure("from_json", """$catalog, "expect": {"protocolVersion": "v0.9"}"""),
        )
        assertEquals(
            "catalogId 'c', expected 7",
            failure("from_json", """$catalog, "expect": {"catalogId": 7}"""),
        )
        assertEquals(
            "protocolVersion '1.0', expected \"\"",
            failure("from_json", """$catalog, "expect": {"protocolVersion": ""}"""),
        )
    }

    @Test
    fun anUnknownKeyFailsTheCase() {
        assertEquals(
            "case keys [args] cannot be verified",
            failure("from_json", """$catalog, "args": {}"""),
        )
        assertEquals(
            "expect keys [instructions] cannot be verified",
            failure("from_json", """$catalog, "expect": {"instructions": "x"}"""),
        )
    }

    @Test
    fun aCaseWithNoExpectationPassesOnlyWhenTheCatalogLoads() {
        assertIs<CaseOutcome.Pass>(run("from_json", catalog))
        val refused =
            failure(
                "from_json",
                """"protocolVersion": "1.0", "catalogId": "c", "catalog": {"components": {"My-Component": {}}}""",
            )
        assertEquals(
            "unexpected error: CatalogError: Invalid UAX #31 component identifier: 'My-Component'",
            refused,
        )
    }

    @Test
    fun anExpectedErrorMustBeRaisedAndMatch() {
        val bad =
            """"protocolVersion": "1.0", "catalogId": "c", "catalog": {"components": {"My-Component": {}}}"""
        assertIs<CaseOutcome.Pass>(
            run(
                "from_json",
                """$bad, "expectError": {"category": "CatalogError", "message": "component identifier"}""",
            )
        )
        assertTrue(
            "no raised error matches" in
                failure(
                    "from_json",
                    """$bad, "expectError": {"category": "CatalogError", "message": "function identifier"}""",
                )
        )
        assertTrue(
            "none was raised" in
                failure("from_json", """$catalog, "expectError": {"category": "CatalogError"}""")
        )
    }

    @Test
    fun aCatalogThatIsNotAnObjectIsAHarnessFailureNotACatalogError() {
        val detail =
            failure(
                "from_json",
                """"catalog": "BasicCatalog", "expectError": {"category": "CatalogError"}""",
            )
        assertEquals("case declares neither a catalog nor a catalogPath", detail)
    }

    @Test
    fun theVersionFallsBackToTheCatalogIdThenToV09() {
        val named =
            run(
                "from_json",
                """"catalog": {"catalogId": "https://a2ui.org/catalogs/v10/x"}, "expect": {"protocolVersion": "1.0"}""",
            )
        assertIs<CaseOutcome.Pass>(named)
        val default =
            run(
                "from_json",
                """"catalog": {"catalogId": "c", "components": {"My-Component": {}}}, "expect": {"protocolVersion": "v0.9"}""",
            )
        assertIs<CaseOutcome.Pass>(default)
    }

    @Test
    fun aSchemaCaseNeedsAnExpectationItCanCompare() {
        assertEquals(
            "case declares neither expect nor expectFile",
            failure("validation_schema", catalog),
        )
        assertEquals(
            "expectError on a validation_schema case cannot be verified",
            failure(
                "validation_schema",
                """$catalog, "expectError": {"category": "CatalogError"}""",
            ),
        )
        assertEquals(
            "the serialized catalog schema differs from the expected document",
            failure("validation_schema", """$catalog, "expect": {}"""),
        )
    }

    @Test
    fun aCatalogPathLoadsTheVendoredFile() {
        val path = """"catalogPath": "catalogs/basic/v1/catalog.json", "protocolVersion": "1.0""""
        assertIs<CaseOutcome.Pass>(
            run(
                "from_json",
                """$path, "expect": {"catalogId": "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"}""",
            )
        )
        assertTrue(
            "upstream file 'catalogs/other/v1/catalog.json' is not vendored" in
                failure("from_json", """"catalogPath": "catalogs/other/v1/catalog.json"""")
        )
    }

    @Test
    fun aListOfNamesIsTheExactSetTheCatalogLoads() {
        assertIs<CaseOutcome.Pass>(
            run("from_json", """$catalog, "expect": {"components": ["Text"], "functions": ["f"]}""")
        )
        assertEquals(
            "components [Text], expected exactly [Extra, Text]",
            failure("from_json", """$catalog, "expect": {"components": ["Text", "Extra"]}"""),
        )
    }

    @Test
    fun aCatalogWithARefToAnotherDocumentIsNotSelfContained() {
        fun document(ref: String, version: String = "1.0") =
            """"catalog": {"protocolVersion": "$version", "catalogId": "c", "components": {"Text": {"type": "object", "properties": {"text": {"${'$'}ref": "$ref"}}}}}"""
        // A v1.0 catalog may not reference another document at all.
        assertTrue(
            "Unsupported external" in
                failure(
                    "from_json",
                    """${document("https://example.com/other.json#/${'$'}defs/Thing")}, "expect": {"selfContained": true}""",
                )
        )
        assertTrue(
            "not self-contained" in
                failure(
                    "from_json",
                    """${document("https://example.com/other.json#/${'$'}defs/Thing", "v0.9")}, "expect": {"selfContained": true}""",
                )
        )
        // The common types the catalog uses are copied into its validation schema.
        assertIs<CaseOutcome.Pass>(
            run(
                "from_json",
                """${document("common_types.json#/${'$'}defs/DynamicString")}, "expect": {"selfContained": true}""",
            )
        )
        assertIs<CaseOutcome.Pass>(
            run("from_json", """$catalog, "expect": {"selfContained": true}""")
        )
    }

    @Test
    fun instancesAreValidatedAgainstTheCatalog() {
        val valid = """{"id": "a", "component": "Text"}"""
        val unknown = """{"id": "a", "component": "Missing"}"""
        assertIs<CaseOutcome.Pass>(
            run(
                "from_json",
                """$catalog, "expect": {"validComponents": [$valid], "invalidComponents": [$unknown]}""",
            )
        )
        assertTrue(
            "validComponents[0] was rejected" in
                failure("from_json", """$catalog, "expect": {"validComponents": [$unknown]}""")
        )
        assertTrue(
            "invalidComponents[0] was accepted" in
                failure("from_json", """$catalog, "expect": {"invalidComponents": [$valid]}""")
        )
    }

    @Test
    fun aValidationSchemaCaseComparesTheSerializedSchema() {
        val bare = """"protocolVersion": "1.0", "catalog": {"catalogId": "c"}"""
        assertIs<CaseOutcome.Pass>(
            run(
                "validation_schema",
                """$bare, "expect": {"${'$'}schema": "https://json-schema.org/draft/2020-12/schema", "catalogId": "c"}""",
            )
        )
        assertEquals(
            "the serialized catalog schema differs from the expected document",
            failure("validation_schema", """$bare, "expect": {"catalogId": "d"}"""),
        )
    }

    // --- #1577: derive, componentMetadata and the category of a refused metadata envelope

    private val source =
        """"catalog": {"protocolVersion": "1.0", "catalogId": "c",
        "components": {"Text": {"type": "object"}, "Image": {"type": "object"}},
        "functions": {"f": {"returnType": "string"}}}"""

    private fun derive(args: String, tail: String = "") =
        run("derive", """$source, "args": $args$tail""")

    @Test
    fun aDeriveCaseComparesTheDerivedCatalog() {
        assertIs<CaseOutcome.Pass>(
            derive(
                """{"catalogId": "d", "components": ["Text"]}""",
                """, "expect": {"catalogId": "d", "protocolVersion": "1.0", "components": ["Text"], "functions": ["f"], "absentKeys": ["${'$'}id", "instructions"]}""",
            )
        )
        assertIs<CaseOutcome.Pass>(
            derive(
                """{"catalogId": "d", "components": [{"Card": {"type": "object"}}], "instructions": "i"}""",
                """, "expect": {"components": {"Card": {"type": "object"}}, "instructions": "i"}""",
            )
        )
        assertIs<CaseOutcome.Pass>(
            derive(
                """{"catalogId": "d", "components": ["Nope"]}""",
                """, "expectError": {"category": "CatalogError", "message": "Nope"}""",
            )
        )
    }

    @Test
    fun aDeriveCaseFailsOnWhatItCannotVerify() {
        val args = """{"catalogId": "d"}"""
        val expect = """, "expect": {"catalogId": "d"}"""
        assertEquals(
            "case keys [protocolVersion] cannot be verified",
            failure("derive", """$source, "args": $args, "protocolVersion": "1.0" $expect"""),
        )
        assertEquals(
            "args keys [extra] cannot be verified",
            failure("derive", """$source, "args": {"catalogId": "d", "extra": 1} $expect"""),
        )
        assertEquals(
            "expect keys [selfContained] cannot be verified",
            failure("derive", """$source, "args": $args, "expect": {"selfContained": true}"""),
        )
        assertEquals(
            "args.components items are a name or a one-key map",
            failure(
                "derive",
                """$source, "args": {"catalogId": "d", "components": [{"A": {}, "B": {}}]} $expect""",
            ),
        )
        assertEquals(
            "args.catalogId must be a string",
            failure("derive", """$source, "args": {"components": ["Text"]} $expect"""),
        )
        assertEquals(
            "'catalogId' is in the derived schema",
            failure(
                "derive",
                """$source, "args": $args, "expect": {"absentKeys": ["catalogId"]}""",
            ),
        )
        assertEquals(
            "components [Image, Text], expected exactly [Text]",
            failure(
                "derive",
                """$source, "args": $args, "expect": {"components": {"Text": {"type": "object"}}}""",
            ),
        )
        assertEquals(
            "case declares neither expect nor expectError",
            failure("derive", """$source, "args": $args"""),
        )
    }

    private val withMetadata =
        """"catalog": {"protocolVersion": "1.0", "catalogId": "c",
        "components": {"Text": {"type": "object", "metadata": {"extensions": {"a_b": 1}}},
        "Image": {"type": "object"}}}"""

    @Test
    fun aComponentMetadataExpectationMustMatchAndNameLoadedComponents() {
        assertIs<CaseOutcome.Pass>(
            run(
                "from_json",
                """$withMetadata, "expect": {"componentMetadata": {"Text": {"extensions": {"a_b": 1}}, "Image": null}}""",
            )
        )
        assertTrue(
            "component 'Text' metadata is" in
                failure(
                    "from_json",
                    """$withMetadata, "expect": {"componentMetadata": {"Text": {"extensions": {"a_b": 2}}}}""",
                )
        )
        assertEquals(
            "component 'Missing' was not loaded",
            failure(
                "from_json",
                """$withMetadata, "expect": {"componentMetadata": {"Missing": null}}""",
            ),
        )
    }

    @Test
    fun aRefusedMetadataEnvelopeIsAValidationErrorNotACatalogError() {
        val bad =
            """"catalog": {"protocolVersion": "1.0", "catalogId": "c",
            "components": {"Text": {"type": "object", "metadata": {"extensions": {"a.b": 1}}}}}"""
        assertIs<CaseOutcome.Pass>(
            run("from_json", """$bad, "expectError": {"category": "ValidationError"}""")
        )
        assertTrue(
            "no raised error matches" in
                failure("from_json", """$bad, "expectError": {"category": "CatalogError"}""")
        )
    }
}
