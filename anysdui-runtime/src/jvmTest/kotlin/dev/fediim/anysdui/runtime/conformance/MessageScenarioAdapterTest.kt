package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.runtime.SurfaceHost
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class MessageScenarioAdapterTest {

    private fun writeTo(surfaceId: String): JsonObject = buildJsonObject {
        put("version", "1.0")
        putJsonObject("updateDataModel") {
            put("surfaceId", surfaceId)
            put("path", "/a")
            put("value", 1)
        }
    }

    /** #723: a step's errors are found after the host has emitted more errors than it keeps. */
    @Test
    fun aStepAfterTheHostKeptItsLastErrorStillSeesItsOwnError() {
        val case =
            ConformanceCase(
                file = "adapter-test",
                raw =
                    buildJsonObject {
                        put("name", "errors after the kept list is full")
                        put("action", "process_messages")
                        putJsonArray("steps") {
                            add(
                                buildJsonObject {
                                    put(
                                        "messages",
                                        buildJsonArray {
                                            repeat(SurfaceHost.MAX_EMITTED_ERRORS + 1) {
                                                add(writeTo("early-$it"))
                                            }
                                        },
                                    )
                                    putJsonObject("expectError") {
                                        put(
                                            "code",
                                            "INTEGRITY_ERROR",
                                        ) // the wire code of SURFACE_NOT_FOUND (#1574)
                                    }
                                }
                            )
                            add(
                                buildJsonObject {
                                    put("messages", buildJsonArray { add(writeTo("late")) })
                                    putJsonObject("expectError") {
                                        put("message", "Surface 'late' does not exist")
                                    }
                                }
                            )
                        }
                    },
            )
        assertIs<CaseOutcome.Pass>(
            MessageScenarioAdapter.run(case),
            "the second step's own error is observed",
        )
    }

    // --- #1574 ---

    private fun rawCase(body: String) =
        kotlinx.serialization.json.Json.parseToJsonElement(body).let { it as JsonObject }

    @Test
    fun aSurfaceExpectationIsCheckedEvenWhenTheCaseExpectsAnError() {
        val case =
            ConformanceCase(
                file = "adapter-test",
                raw =
                    rawCase(
                        """{"name": "t", "action": "process_messages",
                          "messages": [{"version": "1.0", "updateDataModel": {"surfaceId": "gone", "path": "/a", "value": 1}}],
                          "expectError": {"message": "does not exist"},
                          "expect": {"surfaces": {"gone": {"exists": true}}}}"""
                    ),
            )
        assertIs<CaseOutcome.Fail>(CaseRunner.run(case))
    }

    @Test
    fun anExplicitStrictModeFalseIsALenientHostAndOtherwiseStrict() {
        fun outcome(strictMode: String) =
            CaseRunner.run(
                ConformanceCase(
                    file = "adapter-test",
                    raw =
                        rawCase(
                            """{"name": "t", "action": "process_messages" $strictMode,
                              "messages": [{"version": "1.0", "createSurface": {"surfaceId": "s", "catalogId": "basic"}},
                                {"version": "1.0", "updateComponents": {"surfaceId": "s",
                                  "components": [{"id": "child", "component": "Text", "text": "x"}]}}]}"""
                        ),
                )
            )
        assertIs<CaseOutcome.Pass>(outcome(""","strictMode": false"""))
        assertIs<CaseOutcome.Fail>(outcome(""","strictMode": true"""))
    }

    @Test
    fun theCreateSurfaceAliasIsSkippedWhenACatalogErrorIsExpected() {
        fun held(expectError: String): List<String> =
            MessageScenarioAdapter.hostValidator(
                    rawCase(
                        """{"action": "validate", "messages": [{"version": "1.0",
                          "createSurface": {"surfaceId": "s", "catalogId": "vendor"}}] $expectError}"""
                    ),
                    fallbackToBasic = true,
                    aliasCreateIds = !expectError.contains("CatalogError"),
                )!!
                .supportedCatalogIds
        assertTrue("vendor" in held(""))
        assertTrue("vendor" !in held(""","expectError": {"category": "CatalogError"}"""))
        assertTrue("basic" in held(""))
    }

    // --- #1579 ---

    private fun metadataCase(surfaceMetadata: String, componentMetadata: String) =
        ConformanceCase(
            file = "adapter-test",
            raw =
                rawCase(
                    """{"name": "t", "action": "process_messages", "strictMode": false,
                      "messages": [{"version": "1.0", "createSurface": {"surfaceId": "s",
                          "catalogId": "basic", "metadata": {"extensions": {"com_example": "a"}}}},
                        {"version": "1.0", "updateComponents": {"surfaceId": "s",
                          "components": [{"id": "root", "component": "Text", "text": "x",
                            "@metadata": {"extensions": {"com_trace": "t1"}}}]}}],
                      "expect": {"surfaces": {"s": {"exists": true,
                        "metadata": $surfaceMetadata,
                        "components": [{"id": "root", "component": "Text", "text": "x",
                          "@metadata": $componentMetadata}]}}}}"""
                ),
        )

    @Test
    fun aSurfaceAndComponentMetadataExpectationIsComparedWhole() {
        val equal = """{"extensions": {"com_example": "a"}}"""
        val componentEqual = """{"extensions": {"com_trace": "t1"}}"""
        assertIs<CaseOutcome.Pass>(CaseRunner.run(metadataCase(equal, componentEqual)))

        val surfaceFail =
            assertIs<CaseOutcome.Fail>(
                CaseRunner.run(
                    metadataCase("""{"extensions": {"com_example": "b"}}""", componentEqual)
                )
            )
        assertTrue("metadata" in surfaceFail.detail, surfaceFail.detail)
        assertTrue("cannot be verified" !in surfaceFail.detail, surfaceFail.detail)

        val componentFail =
            assertIs<CaseOutcome.Fail>(
                CaseRunner.run(metadataCase(equal, """{"extensions": {"com_trace": "other"}}"""))
            )
        assertTrue("component 'root'.metadata" in componentFail.detail, componentFail.detail)
        assertIs<CaseOutcome.Fail>(CaseRunner.run(metadataCase(equal, "null")))
    }

    /**
     * #1682: a bare `metadata` expectation names a node property, which a metadata block is not.
     */
    @Test
    fun aBareMetadataExpectationIsComparedAsANodeProperty() {
        val case =
            ConformanceCase(
                file = "adapter-test",
                raw =
                    rawCase(
                        """{"name": "t", "action": "process_messages", "strictMode": false,
                          "messages": [{"version": "1.0", "createSurface": {"surfaceId": "s",
                              "catalogId": "basic"}},
                            {"version": "1.0", "updateComponents": {"surfaceId": "s",
                              "components": [{"id": "root", "component": "Text", "text": "x",
                                "@metadata": {"extensions": {"com_trace": "t1"}}}]}}],
                          "expect": {"surfaces": {"s": {"exists": true,
                            "components": [{"id": "root", "component": "Text", "text": "x",
                              "metadata": {"extensions": {"com_trace": "t1"}}}]}}}}"""
                    ),
            )
        val fail = assertIs<CaseOutcome.Fail>(CaseRunner.run(case))
        assertTrue("'root'.metadata" in fail.detail, fail.detail)
    }

    // --- #1583 ---

    private fun validationCase(expectation: String) =
        ConformanceCase(
            file = "adapter-test",
            raw =
                rawCase(
                    """{"name": "t", "action": "process_messages", "strictMode": false,
                      "messages": [{"version": "1.0", "createSurface": {"surfaceId": "s",
                          "catalogId": "basic", "dataModel": {"w": {"valid": false,
                            "severity": "warning", "message": "W"}}}},
                        {"version": "1.0", "updateComponents": {"surfaceId": "s",
                          "components": [{"id": "root", "component": "Text", "text": "x",
                            "checks": [{"condition": false, "message": "E"},
                              {"condition": {"@path": "/w"}}]}]}}],
                      "expect": {"surfaces": {"s": {"exists": true, $expectation}}}}"""
                ),
        )

    private val allThree =
        """"isValid": {"root": false}, "validationErrors": {"root": ["E"]},
          "validationResults": {"root": [
            {"valid": false, "message": "E", "severity": "error"},
            {"valid": false, "message": "W", "severity": "warning"}]}"""

    @Test
    fun theThreeValidationKeysPassWhenTheyMatch() {
        assertIs<CaseOutcome.Pass>(CaseRunner.run(validationCase(allThree)))
    }

    @Test
    fun aValidationKeyFailsNamingTheIdAndTheKey() {
        fun detail(expectation: String) =
            assertIs<CaseOutcome.Fail>(CaseRunner.run(validationCase(expectation))).detail
        val wrongIsValid = detail(""""isValid": {"root": true}""")
        assertTrue("'root' isValid" in wrongIsValid, wrongIsValid)
        for (results in
            listOf(
                """[{"valid": false, "message": "E", "severity": "error"}]""",
                """[{"valid": false, "message": "W", "severity": "warning"},
                   {"valid": false, "message": "E", "severity": "error"}]""",
                """[{"valid": false, "message": "E", "severity": "error"},
                   {"valid": false, "message": "W", "severity": "warning"},
                   {"valid": false, "message": "X", "severity": "error"}]""",
                """[{"valid": false, "message": "E"},
                   {"valid": false, "message": "W", "severity": "warning"}]""",
            )) {
            val failed = detail(""""validationResults": {"root": $results}""")
            assertTrue("'root' validationResults" in failed, failed)
        }
        val unknown = detail(""""isValid": {"nope": true}""")
        assertTrue("'nope'" in unknown && "isValid" in unknown, unknown)
        val notObject = detail(""""isValid": true""")
        assertTrue("isValid expectation is not an object" in notObject, notObject)
    }

    // --- #1581 ---

    private val orphanSurface =
        """{"version": "1.0", "createSurface": {"surfaceId": "s", "catalogId": "basic",
          "components": [{"id": "root", "component": "Text", "text": "x"},
            {"id": "orphan", "component": "Text", "text": "y"}]}}"""

    private fun configCase(
        config: String,
        strictMode: String = "true",
        where: String = "case",
        expect: String = "",
    ): CaseOutcome {
        val body =
            if (where == "case")
                """{"name": "t", "action": "process_messages", "strictMode": $strictMode,
                  "validationConfig": $config, "messages": [$orphanSurface] $expect}"""
            else
                """{"name": "t", "action": "process_messages", "strictMode": $strictMode,
                  "steps": [{"validationConfig": $config, "messages": [$orphanSurface] $expect}]}"""
        return CaseRunner.run(ConformanceCase(file = "adapter-test", raw = rawCase(body)))
    }

    @Test
    fun aValidationConfigKeyOrValueTheHarnessCannotVerifyFailsTheCaseNamingIt() {
        for (where in listOf("case", "step")) {
            val unknown =
                assertIs<CaseOutcome.Fail>(configCase("""{"bogusFlag": true}""", where = where))
            assertTrue("bogusFlag" in unknown.detail, unknown.detail)
            val notBoolean =
                assertIs<CaseOutcome.Fail>(
                    configCase("""{"allowOrphanComponents": "yes"}""", where = where)
                )
            assertTrue("allowOrphanComponents" in notBoolean.detail, notBoolean.detail)
            val unverifiable =
                assertIs<CaseOutcome.Fail>(
                    configCase("""{"allowUnknownElements": true}""", where = where)
                )
            assertTrue("allowUnknownElements" in unverifiable.detail, unverifiable.detail)
            val missingRoot =
                assertIs<CaseOutcome.Fail>(
                    configCase("""{"allowMissingRoot": true}""", where = where)
                )
            assertTrue("allowMissingRoot" in missingRoot.detail, missingRoot.detail)
        }
    }

    @Test
    fun aFalseUnverifiableFlagIsAcceptedAsWhatStrictAlreadyDoes() {
        val config =
            """{"allowUnknownElements": false, "allowMissingRoot": false,
            "allowOrphanComponents": true}"""
        assertIs<CaseOutcome.Pass>(configCase(config))
    }

    @Test
    fun aStepAfterARelaxingStepIsStrictAgain() {
        val outcome =
            CaseRunner.run(
                ConformanceCase(
                    file = "adapter-test",
                    raw =
                        rawCase(
                            """{"name": "t", "action": "process_messages", "strictMode": true,
                              "steps": [
                                {"validationConfig": {"allowOrphanComponents": true},
                                  "messages": [$orphanSurface]},
                                {"messages": [${orphanSurface.replace("\"s\"", "\"s2\"")}],
                                  "expectError": {"message": "is not reachable from"}}]}"""
                        ),
                )
            )
        assertIs<CaseOutcome.Pass>(outcome)
    }

    @Test
    fun aStepConfigOnALenientCaseGetsTheFullValidator() {
        val outcome =
            configCase(
                "{}",
                strictMode = "false",
                where = "step",
                expect = ""","expectError": {"message": "is not reachable from"}""",
            )
        assertIs<CaseOutcome.Pass>(outcome)
    }

    // --- #1841 ---

    @Test
    fun addCatalogPathsAddsCatalogBeforeStepMessagesAndSupportsMessagelessSteps() {
        val addThenCreate =
            ConformanceCase(
                file = "adapter-test",
                raw =
                    rawCase(
                        """{"name": "t_add_before_create", "action": "process_messages",
                          "catalogPaths": ["conformance/test_data/catalogs/simplified_catalog_v1_0.json"],
                          "steps": [
                            {"messages": [{"version": "1.0", "createSurface": {"surfaceId": "s", "catalogId": "conformance/custom"}}],
                              "expectError": {"category": "CatalogError"}},
                            {"addCatalogPaths": ["conformance/test_data/catalogs/custom_catalog_v1_0.json"],
                              "messages": [{"version": "1.0", "createSurface": {"surfaceId": "s", "catalogId": "conformance/custom"}}]}],
                          "expect": {"surfaces": {"s": {"exists": true}}}}"""
                    ),
            )
        assertIs<CaseOutcome.Pass>(MessageScenarioAdapter.run(addThenCreate))

        val duplicateWithoutMessages =
            ConformanceCase(
                file = "adapter-test",
                raw =
                    rawCase(
                        """{"name": "t_dup_no_messages", "action": "process_messages",
                          "catalogPaths": ["conformance/test_data/catalogs/simplified_catalog_v1_0.json"],
                          "steps": [
                            {"addCatalogPaths": ["conformance/test_data/catalogs/simplified_catalog_v1_0.json"],
                              "expectError": {"category": "CatalogError"}}]}"""
                    ),
            )
        assertIs<CaseOutcome.Pass>(MessageScenarioAdapter.run(duplicateWithoutMessages))

        val missingMessagesWithoutAdd =
            ConformanceCase(
                file = "adapter-test",
                raw =
                    rawCase(
                        """{"name": "t_no_messages", "action": "process_messages",
                          "steps": [{"expectError": {"category": "CatalogError"}}]}"""
                    ),
            )
        val noMsgOutcome = assertIs<CaseOutcome.Fail>(CaseRunner.run(missingMessagesWithoutAdd))
        assertTrue("declares no messages" in noMsgOutcome.detail, noMsgOutcome.detail)

        val invalidAddCatalogPaths =
            ConformanceCase(
                file = "adapter-test",
                raw =
                    rawCase(
                        """{"name": "t_bad_add_paths", "action": "process_messages",
                          "steps": [{"addCatalogPaths": "not-an-array"}]}"""
                    ),
            )
        val badPathOutcome = assertIs<CaseOutcome.Fail>(CaseRunner.run(invalidAddCatalogPaths))
        assertTrue("addCatalogPaths" in badPathOutcome.detail, badPathOutcome.detail)
    }
}
