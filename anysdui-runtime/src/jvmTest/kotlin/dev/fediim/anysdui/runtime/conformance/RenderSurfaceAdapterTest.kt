package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertIs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * #1578: the `render_surface` adapter fails what it cannot verify, naming the key, and passes a
 * matching case with the outbound envelopes it was not asked about.
 */
class RenderSurfaceAdapterTest {

    private val create =
        """
        {"version": "1.0", "createSurface": {"surfaceId": "s", "catalogId": "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json",
          "dataModel": {"n": "Ada"},
          "components": [
            {"id": "root", "component": "Column", "children": ["t", "b"]},
            {"id": "t", "component": "Text", "text": {"@path": "/n"}},
            {"id": "b", "component": "Button", "child": "bl", "action": {"event": {"name": "go"}}},
            {"id": "bl", "component": "Text", "text": "Go"}
          ]}}
        """

    private val tree =
        """
        {"id": "root", "type": "Column", "children": [
          {"id": "t", "type": "Text", "text": "Ada"},
          {"id": "b", "type": "Button", "children": [{"id": "bl", "type": "Text", "text": "Go"}]}]}
        """

    private fun case(vararg steps: String, caseKeys: String = "") =
        ConformanceCase(
            "adapter_conformance.yaml",
            Json.parseToJsonElement(
                    """
            {"name": "t", "action": "render_surface", "protocolVersion": "1.0",
             "catalogPaths": ["catalogs/basic/v1/catalog.json"] $caseKeys,
             "steps": [${steps.joinToString(",")}]}
            """
                )
                .jsonObject,
        )

    private fun step(
        op: String = "process_messages",
        body: String = "",
        messages: String = create,
    ) = """{"op": "$op", "messages": [$messages] ${if (body.isEmpty()) "" else ", $body"}}"""

    private fun failure(case: ConformanceCase) =
        assertIs<CaseOutcome.Fail>(CaseRunner.run(case)).detail

    @Test
    fun aMatchingCasePassesAndListsTheOutboundEnvelopesItDidNotAssert() {
        val steps =
            arrayOf(
                step(body = """"expectViewTree": $tree, "expectDataModel": {"n": "Ada"}"""),
                """{"op": "user_gesture", "targetNode": "b", "userActivation": true, "expectActions": [{"name": "go", "sourceComponentId": "b"}]}""",
            )
        val evidence = assertIs<CaseOutcome.Pass>(CaseRunner.run(case(*steps))).evidence
        assertContains(evidence, "unasserted outbound")
        assertContains(evidence, "\"name\":\"go\"")
    }

    @Test
    fun anUnknownCaseKeyFails() {
        assertContains(failure(case(step(), caseKeys = ""","viewport": 1""")), "viewport")
    }

    @Test
    fun anUnknownStepKeyFails() {
        assertContains(failure(case(step(body = """"expectTheme": 1"""))), "expectTheme")
    }

    @Test
    fun anUnknownOpFails() {
        assertContains(failure(case("""{"op": "swipe"}""")), "op 'swipe'")
    }

    @Test
    fun anUnknownStateFails() {
        val tree =
            tree.replace(
                """"id": "t", "type": "Text",""",
                """"id": "t", "state": "pending", "type": "Text",""",
            )
        assertContains(
            failure(case(step(body = """"expectViewTree": $tree"""))),
            "state is resolved, expected \"pending\"",
        )
    }

    @Test
    fun anExtraChildFails() {
        val tree =
            tree.replace(
                """"children": [{"id": "bl", "type": "Text", "text": "Go"}]""",
                """"children": []""",
            )
        assertContains(
            failure(case(step(body = """"expectViewTree": $tree"""))),
            "1 children [bl], expected 0",
        )
    }

    @Test
    fun aMissingChildFails() {
        val tree =
            tree.replace(
                """{"id": "t", "type": "Text", "text": "Ada"},""",
                """{"id": "t", "type": "Text", "text": "Ada"}, {"id": "u", "type": "Text"},""",
            )
        assertContains(failure(case(step(body = """"expectViewTree": $tree"""))), "expected 3")
    }

    @Test
    fun aWrongTextFails() {
        val tree = tree.replace(""""text": "Ada"""", """"text": "Grace"""")
        assertContains(
            failure(case(step(body = """"expectViewTree": $tree"""))),
            "text is \"Ada\", expected \"Grace\"",
        )
    }

    @Test
    fun anOutboundListOneEnvelopeShortFails() {
        val steps =
            arrayOf(
                step(),
                """{"op": "user_gesture", "targetNode": "b", "expectOutbound": []}""",
            )
        assertContains(failure(case(*steps)), "1 outbound envelope(s)")
    }

    @Test
    fun anOutboundListOneEnvelopeLongFails() {
        val steps =
            arrayOf(
                step(),
                """{"op": "user_gesture", "targetNode": "b", "expectOutbound": [{"version": "1.0", "action": {"name": "go", "surfaceId": "s", "sourceComponentId": "b", "timestamp": {"${'$'}match": "any"}, "context": {}}}, {"version": "1.0"}]}""",
            )
        assertContains(failure(case(*steps)), "1 outbound envelope(s)")
        assertContains(failure(case(*steps)), "expected 2")
    }

    @Test
    fun aMatchAgainstAnAbsentValueFails() {
        val steps =
            arrayOf(
                step(),
                """{"op": "user_gesture", "targetNode": "b", "expectOutbound": [{"version": "1.0", "action": {"name": "go", "surfaceId": "s", "sourceComponentId": "b", "timestamp": {"${'$'}match": "any"}, "context": {"missing": {"${'$'}match": "any"}}}}]}""",
            )
        assertContains(failure(case(*steps)), "keys")
    }

    @Test
    fun aWrongErrorsLengthFails() {
        val steps = arrayOf(step(body = """"expectErrors": [{"code": "EXPRESSION_ERROR"}]"""))
        assertContains(failure(case(*steps)), "0 error(s) [], expected 1")
    }

    @Test
    fun disposedNodesFailForAnIdThatIsStillLive() {
        val steps = arrayOf(step(body = """"expectDisposedNodes": ["t"]"""))
        assertContains(failure(case(*steps)), "component 't' is still live")
    }

    @Test
    fun theSameIdentityAfterATypeChangeFails() {
        val change =
            """{"version": "1.0", "updateComponents": {"surfaceId": "s", "components": [{"id": "t", "component": "Button", "child": "bl", "action": {"event": {"name": "x"}}}]}}"""
        val steps =
            arrayOf(
                step(),
                step(messages = change, body = """"expectSameViewIdentity": ["root/children/0"]"""),
            )
        assertContains(failure(case(*steps)), "view 'root/children/0' is not the same instance")
    }

    @Test
    fun aGestureWhoseHandlerThrowsFails() {
        val throwing =
            """{"version": "1.0", "createSurface": {"surfaceId": "s", "catalogId": "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json",
              "components": [{"id": "root", "component": "Button", "child": "bl", "action": {"functionCall": {"@call": "incrementCounter", "args": {}}}},
                {"id": "bl", "component": "Text", "text": "Go"}]}}"""
        val steps =
            arrayOf(
                step(messages = throwing),
                """{"op": "user_gesture", "targetNode": "root", "userActivation": true}""",
            )
        assertContains(failure(case(*steps)), "the gesture's action did not run")
    }

    @Test
    fun aRefOtherThanLastCallIdFailsNamingIt() {
        val response =
            """{"version": "1.0", "agentFunctionResponse": {"functionCallId": {"${'$'}ref": "firstCallId"}, "value": 1}}"""
        val detail = failure(case(step(), step(messages = response)))
        assertContains(detail, "ref")
        assertContains(detail, "firstCallId")
    }

    @Test
    fun lastCallIdWithNoCallSentFails() {
        val response =
            """{"version": "1.0", "agentFunctionResponse": {"functionCallId": {"${'$'}ref": "lastCallId"}, "value": 1}}"""
        assertContains(failure(case(step(), step(messages = response))), "no callAgentFunction")
    }
}
