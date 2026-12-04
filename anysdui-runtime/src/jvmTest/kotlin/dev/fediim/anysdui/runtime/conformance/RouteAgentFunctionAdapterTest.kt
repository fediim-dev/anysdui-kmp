package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertIs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * #1582: the `route_agent_function` adapter fails what it cannot verify, naming the key, and passes
 * a matching case.
 */
class RouteAgentFunctionAdapterTest {

    private fun case(steps: String, caseKeys: String = "", surface: String = SURFACE) =
        ConformanceCase(
            "agent_function_routing.yaml",
            Json.parseToJsonElement(
                    """
            {"name": "t", "action": "route_agent_function", "protocolVersion": "1.0",
             "catalogs": [{"catalogId": "c", "localFunctions": ["formatString"]}],
             "surface": $surface $caseKeys,
             "steps": [$steps]}
            """
                )
                .jsonObject,
        )

    private fun failure(case: ConformanceCase) =
        assertIs<CaseOutcome.Fail>(CaseRunner.run(case)).detail

    private val fetch = """{"@call": "fetchRate", "args": {"base": "EUR"}}"""
    private val sentCall = """{"@call": "fetchRate", "catalogId": "c", "args": {"base": "EUR"}}"""

    @Test
    fun aMatchingCasePasses() {
        val steps =
            """{"evaluate": $fetch, "expectOutbound": [$sentCall], "expectValues": [null]},
               {"respond": {"call": 0, "value": 1.08}, "expectValues": [1.08]}"""
        assertIs<CaseOutcome.Pass>(CaseRunner.run(case(steps)))
    }

    @Test
    fun aLocalFunctionRunsAndSendsNothing() {
        val steps =
            """{"evaluate": {"@call": "formatString", "args": {"value": "Hello"}},
                "expectValues": ["Hello"]}"""
        assertIs<CaseOutcome.Pass>(CaseRunner.run(case(steps)))
    }

    @Test
    fun anUnknownKeyFailsNamingIt() {
        assertContains(failure(case("""{"evaluate": $fetch, "expectBogus": 1}""")), "expectBogus")
        assertContains(failure(case("{}", caseKeys = ""","bogusCaseKey": 1""")), "bogusCaseKey")
        assertContains(
            failure(case("{}", surface = """{"catalogId": "c", "bogusSurfaceKey": 1}""")),
            "bogusSurfaceKey",
        )
    }

    @Test
    fun aShortOrLongOutboundListFails() {
        val short = """{"evaluate": $fetch, "expectOutbound": [], "expectValues": [null]}"""
        assertContains(failure(case(short)), "outbound")
        val long =
            """{"evaluate": $fetch, "expectOutbound": [$sentCall, $sentCall], "expectValues": [null]}"""
        assertContains(failure(case(long)), "outbound")
        val unasserted = """{"evaluate": $fetch}"""
        assertContains(failure(case(unasserted)), "outbound")
    }

    @Test
    fun aWrongErrorCountOrValueFails() {
        val errors =
            """{"evaluate": $fetch, "expectOutbound": [$sentCall],
                "expectErrors": [{"code": "EXPRESSION_ERROR"}]}"""
        assertContains(failure(case(errors)), "error")
        val value = """{"evaluate": $fetch, "expectOutbound": [$sentCall], "expectValues": [3]}"""
        assertContains(failure(case(value)), "value 0")
    }

    @Test
    fun aRespondCallOutOfRangeFails() {
        val steps =
            """{"evaluate": $fetch, "expectOutbound": [$sentCall]},
               {"respond": {"call": 1, "value": 1}}"""
        assertContains(failure(case(steps)), "respond.call")
    }
}

private const val SURFACE = """{"catalogId": "c"}"""
