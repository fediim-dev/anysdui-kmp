package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.TimeSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #377: the `handle_rpc` adapter dispatches the case's functions, holds the case's catalog, makes
 * its outbound calls and fails what it cannot verify.
 */
class RpcAdapterTest {

    private fun case(body: String) =
        ConformanceCase(
            "rpc_functions.yaml",
            Json.parseToJsonElement(
                    """{"name": "t", "action": "handle_rpc", "catalog": {"protocolVersion": "1.0"}, $body}"""
                )
                .jsonObject,
        )

    private fun call(
        fn: String,
        catalogId: String = "basic",
        callArgs: String = "{}",
    ) =
        """"message": {"version": "1.0", "callRendererFunction": {"functionCallId": "c1",
            "callFunction": {"@call": "$fn", "catalogId": "$catalogId", "args": $callArgs}}}"""

    private fun failure(case: ConformanceCase) =
        assertIs<CaseOutcome.Fail>(CaseRunner.run(case)).detail

    private fun pass(case: ConformanceCase) =
        assertIs<CaseOutcome.Pass>(CaseRunner.run(case)).evidence

    private fun errorResponse(message: String, code: String = "INVALID_FUNCTION_CALL") =
        """"expect": {"response": {"version": "1.0", "rendererFunctionResponse": {"functionCallId": "c1",
            "error": {"code": "$code", "message": "$message"}}}}"""

    private val rendererOnlyCase =
        """"args": {${call("reset")}, "functionMetadata": {"reset": {"allowedCallers": "rendererOnly"}}},
           ${errorResponse("Function 'reset' cannot be called by agent (allowedCallers is rendererOnly).")}"""

    // --- T1: keys and the caller boundary ---

    @Test
    fun aRendererOnlyFunctionGivesTheUpstreamErrorAndPasses() {
        assertContains(pass(case(rendererOnlyCase)), "reset: RENDERER_ONLY")
    }

    @Test
    fun anAbsentAllowedCallersIsRefusedAsRendererOnly() {
        val absent =
            """"args": {${call("reset")}, "functionMetadata": {"reset": {}}},
               ${errorResponse("cannot be called by agent")}"""

        pass(case(absent))
    }

    @Test
    fun anUnknownMetadataKeyFailsTheCaseAndNamesIt() {
        val unknown =
            """"args": {${call("reset")}, "functionMetadata": {"reset": {"sideEffects": true}}},
               ${errorResponse("x")}"""

        assertContains(failure(case(unknown)), "sideEffects")
    }

    @Test
    fun anUnknownArgsKeyFailsTheCase() {
        val unknown = """"args": {${call("reset")}, "locale": "de"}, ${errorResponse("x")}"""

        assertEquals("args [locale] cannot be verified", failure(case(unknown)))
    }

    @Test
    fun aNonBooleanRequiresUserActivationOrUserActivationPresentFails() {
        val metadata =
            """"args": {${call("reset")}, "functionMetadata": {"reset": {"requiresUserActivation": "true"}}},
               ${errorResponse("x")}"""
        val present =
            """"args": {${call("reset")}, "userActivationPresent": "yes", "functionMetadata": {}},
               ${errorResponse("x")}"""

        assertContains(failure(case(metadata)), "requiresUserActivation is no boolean")
        assertContains(failure(case(present)), "userActivationPresent is no boolean")
    }

    @Test
    fun parametersTogetherWithACatalogIdFailTheCase() {
        val both =
            """"args": {${call("reset")}, "catalogId": "c", "catalogVersion": "1.0",
                "functionMetadata": {"reset": {"parameters": {"type": "object"}}}},
               ${errorResponse("x")}"""

        assertContains(failure(case(both)), "cannot be combined")
    }

    // --- T2: matching ---

    @Test
    fun aMessageSubstringPassesAndEveryPassHasEvidence() {
        val partial =
            """"args": {${call("reset")}, "functionMetadata": {"reset": {"allowedCallers": "rendererOnly"}}},
               ${errorResponse("CANNOT BE CALLED")}"""

        assertTrue(pass(case(partial)).isNotBlank())
    }

    @Test
    fun aWrongCodeOrAMessageThatIsNotContainedFails() {
        val wrongCode =
            """"args": {${call("reset")}, "functionMetadata": {"reset": {"allowedCallers": "rendererOnly"}}},
               ${errorResponse("cannot be called", code = "EXECUTION_ERROR")}"""
        val wrongMessage =
            """"args": {${call("reset")}, "functionMetadata": {"reset": {"allowedCallers": "rendererOnly"}}},
               ${errorResponse("cannot be called by the user")}"""

        assertContains(failure(case(wrongCode)), "expected response")
        assertContains(failure(case(wrongMessage)), "expected response")
    }

    @Test
    fun aNullValueFailsWhenTheHostAnswersWithAnErrorInstead() {
        val nullValue =
            """"args": {${call("ping")}, "functionMetadata": {"ping": {"allowedCallers": "rendererOnly"}}},
               "expect": {"response": {"version": "1.0", "rendererFunctionResponse": {"functionCallId": "c1", "value": null}}}"""
        val real =
            """"args": {${call("ping")}, "functionMetadata": {"ping": {"allowedCallers": "rendererOrAgent"}}},
               "expect": {"response": {"version": "1.0", "rendererFunctionResponse": {"functionCallId": "c1", "value": {"a": 1}}}}"""

        assertContains(failure(case(nullValue)), "expected response")
        assertContains(pass(case(real)), """value from harness stub: {"a":1}""")
    }

    // --- T3: no false pass ---

    @Test
    fun theStubTextContainsNoUpstreamExpectedMessage() {
        val expected = mutableListOf<String>()
        for (entry in ConformanceSuite.loadAll().filter { it.action == "handle_rpc" }) {
            val e = entry.raw["expect"] as? JsonObject ?: continue
            val message =
                (((e["response"] as? JsonObject)?.get("rendererFunctionResponse") as? JsonObject)
                        ?.get("error") as? JsonObject)
                    ?.get("message") ?: (e["error"] as? JsonObject)?.get("message")
            (message as? JsonPrimitive)?.let { expected += it.content }
        }

        assertEquals(17, expected.size, "$expected")
        for (text in expected) {
            assertFalse(
                RpcAdapter.STUB_MESSAGE.contains(text, ignoreCase = true),
                "a stub that throws '${RpcAdapter.STUB_MESSAGE}' would falsely pass '$text'",
            )
        }
    }

    @Test
    fun aRendererOnlyExpectationWithRendererOrAgentMetadataFails() {
        val wrong =
            """"args": {${call("reset")}, "functionMetadata": {"reset": {"allowedCallers": "rendererOrAgent"}}},
               ${errorResponse("Function 'reset' cannot be called by agent (allowedCallers is rendererOnly).")}"""

        assertContains(failure(case(wrong)), "expected response")
    }

    // --- T4: outbound ---

    private fun outbound(extra: String = "", expect: String) =
        """"args": {"outboundCall": {"surfaceId": "main", "functionCallId": "x",
              "callFunction": {"@call": "fetch", "catalogId": "basic", "args": {}}$extra}
              %ARGS%}, $expect"""

    @Test
    fun aTimeoutGivesTimeoutInUnderSixSeconds() {
        val timeout =
            case(
                outbound(""", "timeoutMs": 10""", """"expectError": {"code": "TIMEOUT"}""")
                    .replace("%ARGS%", "")
            )
        val start = TimeSource.Monotonic.markNow()

        val evidence = pass(timeout)

        assertContains(evidence, "StateError(TIMEOUT)")
        assertTrue(start.elapsedNow().inWholeMilliseconds < 6_000)
    }

    @Test
    fun aCorrelatedCallIdThatWasNotSentFailsAndNamesTheSentIds() {
        val wrong =
            case(
                outbound(expect = """"expect": {"correlatedCallId": "agent-call-55"}""")
                    .replace("%ARGS%", "")
            )

        val detail = failure(wrong)
        assertContains(detail, "[x]")
    }

    @Test
    fun theCasesOwnIdCorrelatesAndAnInboundResponseGivesTheResult() {
        val inbound =
            case(
                outbound(expect = """"expect": {"correlatedCallId": "x", "result": {"n": 12}}""")
                    .replace(
                        "%ARGS%",
                        """, "inboundResponse": {"version": "1.0", "agentFunctionResponse": {"functionCallId": "x", "value": {"n": 12}}}""",
                    )
            )

        assertContains(pass(inbound), "[x]")
    }

    @Test
    fun aResultThatDiffersFails() {
        val inbound =
            case(
                outbound(expect = """"expect": {"result": {"n": 13}}""")
                    .replace(
                        "%ARGS%",
                        """, "inboundResponse": {"version": "1.0", "agentFunctionResponse": {"functionCallId": "x", "value": {"n": 12}}}""",
                    )
            )

        assertContains(failure(inbound), "result is")
    }

    private val second =
        """, "secondOutboundCall": {"surfaceId": "main", "functionCallId": "x", "callFunction": {"@call": "fetch", "catalogId": "basic", "args": {}}}"""

    @Test
    fun aSecondOutboundCallWithAHeldIdIsRaisedAsDuplicate() {
        val duplicate =
            case(
                outbound(expect = """"expectError": {"code": "DUPLICATE"}""")
                    .replace("%ARGS%", second)
            )

        assertContains(pass(duplicate), "StateError(DUPLICATE)")
    }

    @Test
    fun aSecondCallWithAnotherIdIsNotADuplicate() {
        val other =
            case(
                outbound(expect = """"expectError": {"code": "DUPLICATE"}""")
                    .replace(
                        "%ARGS%",
                        second.replace("\"functionCallId\": \"x\"", "\"functionCallId\": \"y\""),
                    )
            )

        assertContains(failure(other), "none")
    }

    // --- T5: catalogs ---

    @Test
    fun aCatalogIdWithoutACatalogVersionFails() {
        val lone = """"args": {${call("ping")}, "catalogId": "c"}, ${errorResponse("x")}"""

        assertContains(failure(case(lone)), "go together")
    }

    @Test
    fun anUnheldCatalogIsAnsweredInTheResponseError() {
        val unheld =
            """"args": {${call("ping", catalogId = "gone")}, "catalogId": "held", "catalogVersion": "1.0",
                "functionMetadata": {"ping": {"allowedCallers": "rendererOrAgent"}}},
               ${errorResponse("Catalog not found: gone")}"""

        assertContains(pass(case(unheld)), "Catalog not found: gone")
    }

    @Test
    fun withNoCatalogTheSuccessCasePasses() {
        val success =
            """"args": {${call("play", catalogId = "media_catalog")},
                "functionMetadata": {"play": {"allowedCallers": "rendererOrAgent", "requiresUserActivation": false}}},
               "expect": {"response": {"version": "1.0", "rendererFunctionResponse": {"functionCallId": "c1", "value": {"playing": true}}}}"""

        assertTrue(pass(case(success)).isNotBlank())
    }

    @Test
    fun aV09CatalogVersionGivesTheProtocolVersionMismatch() {
        val legacy =
            """"args": {${call("play", catalogId = "legacy")}, "catalogId": "legacy", "catalogVersion": "v0.9",
                "functionMetadata": {"play": {"allowedCallers": "rendererOrAgent"}}},
               ${errorResponse("does not match message protocol version")}"""

        assertContains(pass(case(legacy)), "protocolVersion 'v0.9'")
    }

    @Test
    fun parametersBuildAHeldCatalogUnderTheCallsOwnIdAndGiveTheArgumentKindError() {
        val schema =
            """"args": {${call("tax", catalogId = "basic", callArgs = """{"amount": "x"}""")},
                "functionMetadata": {"tax": {"allowedCallers": "rendererOrAgent",
                  "parameters": {"type": "object", "properties": {"amount": {"type": "number"}}, "required": ["amount"]}}}},
               ${errorResponse("Invalid")}"""

        val evidence = pass(case(schema))

        assertContains(evidence, "synthesised catalog 'basic'")
    }

    // --- #1574 ---

    @Test
    fun anExpectedErrorThatMatchesDoesNotExcuseAnExpectBlockThatDoesNot() {
        val both =
            """"args": {"message": {"version": "1.0", "callRendererFunction": {"functionCallId": "c1"}}},
               "expectError": {"message": "callFunction"},
               "expect": {"error": {"message": "something else"}}"""

        assertContains(failure(case(both)), "expect.error")
    }

    @Test
    fun aMessageNamingMediaCatalogHoldsItAndBasic() {
        val media =
            """"args": {${call("play", catalogId = "media_catalog")},
                "functionMetadata": {"play": {"allowedCallers": "rendererOrAgent", "requiresUserActivation": false}}},
               "expect": {"response": {"version": "1.0", "rendererFunctionResponse": {"functionCallId": "c1", "value": 1}}}"""
        assertTrue(pass(case(media)).isNotBlank())

        val basic =
            """"args": {${call("play", catalogId = "basic")},
                "functionMetadata": {"play": {"allowedCallers": "rendererOrAgent", "requiresUserActivation": false}}},
               "expect": {"response": {"version": "1.0", "rendererFunctionResponse": {"functionCallId": "c1", "value": 1}}}"""
        assertTrue(pass(case(basic)).isNotBlank())
    }

    @Test
    fun aCaseExpectingCatalogNotFoundHoldsOnlyBasic() {
        val unregistered =
            """"args": {${call("play", catalogId = "vendor_catalog")},
                "functionMetadata": {"play": {"allowedCallers": "rendererOrAgent"}}},
               ${errorResponse("Catalog not found")}"""

        assertTrue(pass(case(unregistered)).isNotBlank())
    }

    @Test
    fun anExplicitArgsCatalogIdWinsOverTheMessagesCatalog() {
        val explicit =
            """"args": {${call("ping", catalogId = "media_catalog")}, "catalogId": "held", "catalogVersion": "1.0",
                "functionMetadata": {"ping": {"allowedCallers": "rendererOrAgent"}}},
               ${errorResponse("Catalog not found: media_catalog")}"""

        assertTrue(pass(case(explicit)).isNotBlank())
    }

    // --- #1582: the new keys ---

    @Test
    fun theNewKeysAreAccepted() {
        val cancel =
            case(
                outbound(expect = """"expectError": {"code": "CANCELLED"}""")
                    .replace("%ARGS%", """, "afterCall": "cancel"""")
            )
        assertContains(pass(cancel), "StateError(CANCELLED)")

        val noListener =
            case(
                outbound(expect = """"expectError": {"code": "NO_LISTENER"}""")
                    .replace("%ARGS%", """, "outboundListener": false""")
            )
        assertContains(pass(noListener), "StateError(NO_LISTENER)")

        val dispose =
            case(
                outbound(
                        expect =
                            """"expect": {"inFlightError": {"code": "CANCELLED"}}, "expectError": {"code": "DISPOSED"}"""
                    )
                    .replace("%ARGS%", """, "afterCall": "dispose"""")
            )
        assertContains(pass(dispose), "StateError(DISPOSED)")
    }

    @Test
    fun aWrongInFlightErrorFails() {
        val wrong =
            case(
                outbound(
                        expect =
                            """"expect": {"inFlightError": {"code": "TIMEOUT"}}, "expectError": {"code": "DISPOSED"}"""
                    )
                    .replace("%ARGS%", """, "afterCall": "dispose"""")
            )

        assertContains(failure(wrong), "inFlightError")
    }

    @Test
    fun aLateResponseIsIgnoredAfterADispose() {
        val late =
            case(
                outbound(
                        expect =
                            """"expect": {"inFlightError": {"code": "CANCELLED"}, "lateResponseIgnored": true}, "expectError": {"code": "DISPOSED"}"""
                    )
                    .replace(
                        "%ARGS%",
                        """, "afterCall": "dispose", "lateInboundResponse": {"version": "1.0", "agentFunctionResponse": {"functionCallId": "x", "value": 1}}""",
                    )
            )

        assertContains(pass(late), "a late response was ignored")
    }

    @Test
    fun echoArgsEchoesItsArgumentsReadFromTheCasesSurface() {
        val echo =
            """"args": {"surfaceId": "s", "dataModel": {"a": 1},
                "message": {"version": "1.0", "callRendererFunction": {"functionCallId": "c1",
                  "surfaceId": "s",
                  "callFunction": {"@call": "echoArgs", "catalogId": "basic",
                    "args": {"x": {"@path": "/a"}, "y": 2}}}},
                "functionMetadata": {"echoArgs": {"allowedCallers": "rendererOrAgent"}}},
               "expect": {"response": {"version": "1.0", "rendererFunctionResponse": {"functionCallId": "c1",
                "value": {"x": 1, "y": 2}}}}"""

        pass(case(echo))
    }

    @Test
    fun aNestedStandInDeclaredRendererOrAgentIsNotRefusedByTheHarness() {
        val nested =
            """"args": {${call("echoArgs", callArgs = """{"x": {"@call": "tagValue", "args": {"value": "v"}}}""")},
                "functionMetadata": {
                  "echoArgs": {"allowedCallers": "rendererOrAgent"},
                  "tagValue": {"allowedCallers": "rendererOrAgent"}}},
               "expect": {"response": {"version": "1.0", "rendererFunctionResponse": {"functionCallId": "c1",
                "value": {"x": "tagged:v"}}}}"""

        pass(case(nested))
    }

    @Test
    fun anUnknownScenarioKeyFails() {
        val scenario =
            """"args": {"uiBindingScenario": {"surfaceId": "s", "bogus": 1,
                "component": {"id": "root", "component": "Text", "text": "x"}}},
               "expect": {"initialValue": "x"}"""

        assertContains(failure(case(scenario)), "bogus")
    }

    @Test
    fun anUnknownScenarioExpectKeyFails() {
        val scenario =
            """"args": {"uiBindingScenario": {"surfaceId": "s",
                "component": {"id": "root", "component": "Text", "text": "x"}}},
               "expect": {"bogus": 1}"""

        assertContains(failure(case(scenario)), "bogus")
    }

    @Test
    fun aWrongScenarioValueFails() {
        val scenario =
            """"args": {"uiBindingScenario": {"surfaceId": "s",
                "component": {"id": "root", "component": "Text", "text": "x"}}},
               "expect": {"initialValue": "y"}"""

        assertContains(failure(case(scenario)), "initialValue")
    }
}
