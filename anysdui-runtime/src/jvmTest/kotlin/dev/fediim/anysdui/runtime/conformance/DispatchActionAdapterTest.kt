package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.FunctionInvocation
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** #1579, #1580: the `dispatch_action` adapter's keys and expectations. */
class DispatchActionAdapterTest {

    private fun case(body: String) =
        ConformanceCase(
            "adapter-test",
            Json.parseToJsonElement(
                """{"name": "t", "action": "dispatch_action",
                      "actionPayload": {"event": {"name": "submit"}}, $body}"""
            ) as JsonObject,
        )

    private fun failure(case: ConformanceCase) =
        assertIs<CaseOutcome.Fail>(CaseRunner.run(case)).detail

    private val signed = """{"extensions": {"com_example_attestation": "signed"}}"""

    @Test
    fun anExpectedErrorWithNothingThrownFails() {
        val detail =
            failure(case(""""metadata": $signed, "expectError": {"category": "ValidationError"}"""))
        assertTrue("none was raised" in detail, detail)
    }

    @Test
    fun anInvalidKeyIsTheExpectedValidationErrorAndNothingIsDispatched() {
        val bad = """{"extensions": {"com-example": "x"}}"""
        assertIs<CaseOutcome.Pass>(
            CaseRunner.run(
                case(""""metadata": $bad, "expectError": {"category": "ValidationError"}""")
            )
        )
        val wrongCategory =
            failure(case(""""metadata": $bad, "expectError": {"category": "DataError"}"""))
        assertTrue("no raised error matches" in wrongCategory, wrongCategory)
        val thrown = failure(case(""""metadata": $bad, "expectDispatched": {"name": "submit"}"""))
        assertTrue("action() threw" in thrown, thrown)
    }

    @Test
    fun aNamedMetadataIsComparedWholeAndNullMeansNone() {
        assertIs<CaseOutcome.Pass>(
            CaseRunner.run(
                case(
                    """"metadata": $signed, "expectDispatched": {"name": "submit", "metadata": $signed}"""
                )
            )
        )
        val differs =
            failure(
                case(
                    """"metadata": $signed, "expectDispatched": {"name": "submit",
                      "metadata": {"extensions": {"com_example_attestation": "other"}}}"""
                )
            )
        assertTrue("dispatched metadata" in differs, differs)
        assertIs<CaseOutcome.Pass>(
            CaseRunner.run(case(""""expectDispatched": {"name": "submit", "metadata": null}"""))
        )
        failure(case(""""expectDispatched": {"name": "submit", "metadata": $signed}"""))
    }

    @Test
    fun anUnverifiedKeyAndAMissingExpectationFail() {
        val unverified =
            failure(case(""""expectError": {"category": "ValidationError"}, "extra": 1"""))
        assertTrue("cannot be verified" in unverified, unverified)
        val neither = failure(case(""""metadata": $signed"""))
        assertTrue("neither expectDispatched nor expectError" in neither, neither)
        val both =
            failure(
                case(
                    """"expectError": {"category": "ValidationError"}, "expectDispatched": {"name": "submit"}"""
                )
            )
        assertTrue("both" in both, both)
        val key = failure(case(""""expectDispatched": {"name": "submit", "bogus": 1}"""))
        assertTrue("bogus" in key, key)
        val errorKey =
            failure(
                case(
                    """"metadata": {"extensions": {"com-bad": 1}},
                      "expectError": {"category": "ValidationError", "bogus": 1}"""
                )
            )
        assertTrue("expectError keys" in errorKey && "bogus" in errorKey, errorKey)
    }

    private fun rawCase(payload: String, body: String) =
        ConformanceCase(
            "adapter-test",
            Json.parseToJsonElement(
                """{"name": "t", "action": "dispatch_action", "actionPayload": $payload, $body}"""
            ) as JsonObject,
        )

    private val submit = """{"event": {"name": "submit"}}"""
    private val increment =
        """{"functionCall": {"@call": "incrementCounter", "args": {"path": "/count", "step": 2}}}"""

    @Test
    fun anExpectationKeyTheAdapterDoesNotReadFailsNamingIt() {
        for (key in listOf(""""catalogId": "basic"""", """"hasTimestamp": true""")) {
            val detail = failure(case(""""expectDispatched": {"name": "submit", $key}"""))
            assertTrue(key.substringBefore(':').trim('"') in detail, detail)
        }
        val falseTimestamp =
            failure(case(""""expectDispatched": {"name": "submit", "timestampIso8601": false}"""))
        assertTrue("timestampIso8601" in falseTimestamp, falseTimestamp)
    }

    @Test
    fun aNonBooleanUserActivationFails() {
        val detail =
            failure(case(""""userActivation": "yes", "expectDispatched": {"name": "submit"}"""))
        assertTrue("userActivation" in detail, detail)
    }

    @Test
    fun aNullExpectDispatchedFailsWhenAnActionWasSent() {
        val detail = failure(case(""""expectDispatched": null"""))
        assertTrue("sent" in detail && "Action" in detail, detail)
    }

    @Test
    fun aNullExpectDispatchedFailsWhenACallAgentFunctionWasSent() {
        val call =
            CallAgentFunction("s", "c1", FunctionInvocation("f", "basic", JsonObject(emptyMap())))
        val detail =
            assertFailsWith<CaseFailure> { DispatchActionAdapter.ensureNothingSent(listOf(call)) }
        assertTrue("CallAgentFunction" in detail.detail, detail.detail)
    }

    @Test
    fun aWrongSurfaceIdOrSourceComponentIdFails() {
        fun dispatch(expectedSurface: String, expectedSource: String) =
            case(
                """"surfaceId": "main", "sourceComponentId": "btn",
                  "expectDispatched": {"name": "submit", "surfaceId": "$expectedSurface",
                    "sourceComponentId": "$expectedSource", "timestampIso8601": true}"""
            )
        assertIs<CaseOutcome.Pass>(CaseRunner.run(dispatch("main", "btn")))
        val surface = failure(dispatch("other", "btn"))
        assertTrue("surfaceId" in surface, surface)
        val source = failure(dispatch("main", "x"))
        assertTrue("sourceComponentId" in source, source)
    }

    @Test
    fun anExpectedDataModelIsComparedWholeEvenWithAMatchingExpectedError() {
        val common = """"dataModel": {"count": 1}, "expectDispatched": null"""
        assertIs<CaseOutcome.Pass>(
            CaseRunner.run(rawCase(increment, """$common, "expectDataModel": {"count": 3}"""))
        )
        val differs = failure(rawCase(increment, """$common, "expectDataModel": {"count": 4}"""))
        assertTrue("data model" in differs, differs)
        val failing = """{"functionCall": {"@call": "failingAction", "args": {}}}"""
        val withError =
            failure(
                rawCase(
                    failing,
                    """"expectDispatched": null, "expectError": {"code": "EXECUTION_ERROR"}, "expectDataModel": {"nope": 1}""",
                )
            )
        assertTrue("data model" in withError, withError)
    }

    @Test
    fun anUnexpectedHostErrorWithNoExpectErrorFails() {
        val failing = """{"functionCall": {"@call": "failingAction", "args": {}}}"""
        val detail = failure(rawCase(failing, """"expectDispatched": null"""))
        assertTrue("unexpected error" in detail && "EXECUTION_ERROR" in detail, detail)
    }

    @Test
    fun aCaseWithNoExpectationFails() {
        val detail = failure(case(""""surfaceId": "s""""))
        assertTrue("neither expectDispatched nor expectError" in detail, detail)
    }

    @Test
    fun aTemplateScopeEntersTheRowWithItsIndex() {
        val payload = """{"event": {"name": "pick", "context": {"i": {"@call": "@index"}}}}"""
        val pass =
            rawCase(
                payload,
                """"scope": "/items/1", "dataModel": {"items": [{}, {}]},
                  "expectDispatched": {"name": "pick", "context": {"i": 1}}""",
            )
        assertIs<CaseOutcome.Pass>(CaseRunner.run(pass), failureOrEmpty(pass))
    }

    private fun failureOrEmpty(case: ConformanceCase) =
        (CaseRunner.run(case) as? CaseOutcome.Fail)?.detail.orEmpty()
}
