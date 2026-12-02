package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class CaseApplicabilityTest {

    private fun case(file: String, json: String) =
        ConformanceCase(file, Json.parseToJsonElement(json).jsonObject)

    @Test
    fun legacySuiteFileIsSkipped() {
        assertIs<Applicability.Skip>(
            CaseApplicability.classify(
                case("validator_v0_9.yaml", """{"name":"t","action":"validate"}""")
            )
        )
    }

    @Test
    fun legacyProtocolVersionIsSkipped() {
        for (version in listOf("v0.8", "v0.9", "v0.9.1")) {
            assertIs<Applicability.Skip>(
                CaseApplicability.classify(
                    case(
                        "catalog.yaml",
                        """{"name":"t","action":"from_json","protocolVersion":"$version"}""",
                    )
                )
            )
        }
    }

    @Test
    fun legacyCatalogVersionIsSkipped() {
        assertIs<Applicability.Skip>(
            CaseApplicability.classify(
                case(
                    "catalog.yaml",
                    """{"name":"t","action":"from_json","catalog":{"protocolVersion":"v0.9"}}""",
                )
            )
        )
    }

    @Test
    fun legacyCaseNameIsSkipped() {
        assertIs<Applicability.Skip>(
            CaseApplicability.classify(
                case(
                    "catalog.yaml",
                    """{"name":"test_v09_catalog_schema_no_theme","action":"catalog_schema"}""",
                )
            )
        )
    }

    @Test
    fun legacyCatalogPathIsSkipped() {
        assertIs<Applicability.Skip>(
            CaseApplicability.classify(
                case(
                    "message_processor.yaml",
                    """{"name":"t","action":"process_messages","catalogPaths":["specification/v0_9/catalogs/basic/catalog.json"]}""",
                )
            )
        )
    }

    @Test
    fun caseWhoseEnvelopesAreAllLegacyIsSkipped() {
        assertIs<Applicability.Skip>(
            CaseApplicability.classify(
                case(
                    "validator_v1_0.yaml",
                    """{"name":"t","action":"validate","steps":[{"messages":[{"version":"v0.9","createSurface":{"surfaceId":"s"}}]}]}""",
                )
            )
        )
    }

    @Test
    fun dataModelCasesRunDespiteTheirV09Tag() {
        assertEquals(
            Applicability.Run,
            CaseApplicability.classify(
                case(
                    "data_model.yaml",
                    """{"name":"t","action":"data_model","catalog":{"protocolVersion":"v0.9"}}""",
                )
            ),
        )
    }

    @Test
    fun untaggedV10CaseRuns() {
        assertEquals(
            Applicability.Run,
            CaseApplicability.classify(
                case(
                    "validator_v1_0.yaml",
                    """{"name":"t","action":"validate","steps":[{"messages":[{"version":"1.0","createSurface":{"surfaceId":"s"}}]}]}""",
                )
            ),
        )
    }

    @Test
    fun aFixtureNamingAV09CatalogIsSkipped() {
        val skip =
            assertIs<Applicability.Skip>(
                CaseApplicability.classify(
                    case(
                        "node_resolution.yaml",
                        """{"name":"t","action":"resolve_nodes","fixture":"test_data/node/two_people.yaml"}""",
                    )
                )
            )
        assertEquals(
            "fixture uses v0.8/v0.9 catalog ../catalogs/basic/v0_9_1/catalog.json",
            skip.reason,
        )
    }

    @Test
    fun actionsWithoutAnAnySduiCounterpartAreSkippedWithTheirReason() {
        for (action in
            listOf(
                "common_types_schema",
                "agent_to_renderer_schema",
                "to_json",
                "round_trip",
                "measure_growth",
            )) {
            val skip =
                assertIs<Applicability.Skip>(
                    CaseApplicability.classify(
                        case("catalog.yaml", """{"name":"t","action":"$action"}""")
                    )
                )
            assertTrue(skip.reason.startsWith("action $action: "), skip.reason)
        }
    }

    @Test
    fun theSurfaceCommonTypeIsSkippedAndTheOthersRun() {
        val surface =
            case(
                "common_types.yaml",
                """{"name":"t","action":"validate_common_type","protocolVersion":"1.0","definition":"Surface"}""",
            )
        assertEquals(
            "AnySDUI holds no Surface object; the implicit container is never on the wire",
            assertIs<Applicability.Skip>(CaseApplicability.classify(surface)).reason,
        )
        val other =
            case(
                "common_types.yaml",
                """{"name":"t","action":"validate_common_type","protocolVersion":"1.0","definition":"DynamicValue"}""",
            )
        assertEquals(Applicability.Run, CaseApplicability.classify(other))
    }

    @Test
    fun unversionedDispatchAndEvaluateCasesRun() {
        for (action in listOf("dispatch_action", "evaluate_function")) {
            assertEquals(
                Applicability.Run,
                CaseApplicability.classify(
                    case("actions.yaml", """{"name":"t","action":"$action"}""")
                ),
            )
        }
    }

    @Test
    fun unversionedBareBooleanRegexCaseIsSkipped() {
        for (expect in listOf("true", "false")) {
            val skip =
                CaseApplicability.classify(
                    case(
                        "functions.yaml",
                        """{"name":"t","action":"evaluate_function","function":"regex","expect":$expect}""",
                    )
                )
            assertIs<Applicability.Skip>(skip)
            assertTrue("v1.0 spec :1130" in skip.reason)
        }
    }

    @Test
    fun versionedOrNonBooleanRegexAndOtherFunctionCasesRun() {
        for (json in
            listOf(
                """{"name":"t","action":"evaluate_function","function":"regex","protocolVersion":"1.0","expect":true}""",
                """{"name":"t","action":"evaluate_function","function":"regex","expect":{"valid":true}}""",
                """{"name":"t","action":"evaluate_function","function":"required","expect":true}""",
            )) {
            assertEquals(
                Applicability.Run,
                CaseApplicability.classify(case("functions.yaml", json)),
            )
        }
    }

    @Test
    fun vendoredSuiteTallyMatchesTheRecordedAssumption() {
        val all = ConformanceSuite.loadAll()
        val run = all.count { CaseApplicability.classify(it) == Applicability.Run }
        assertEquals(TOTAL, all.size, "core cases at the pin")
        assertEquals(RUN, run, "applicable cases (assumption L1 of .fediim/plans/326.md)")
    }

    private companion object {
        const val TOTAL = 879
        const val RUN = 656
    }
}
