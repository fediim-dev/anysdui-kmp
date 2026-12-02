package dev.fediim.anysdui.compose.mcp

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.mcp.anysdui.generated.ComposeMcpRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.protocol.AgentFunctionResponse
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.runtime.FixtureTransport
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.EvalContext
import dev.fediim.anysdui.validation.EvaluationFailure
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegexRejection
import dev.fediim.anysdui.validation.RegexStepBudget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1585: `split`, `regexCapture` and `updateDataModel` run locally. The function tests call the
 * registered functions directly; the surface tests run them through a binding and an action.
 */
@OptIn(ExperimentalTestApi::class)
class McpDataFunctionsTest {

    private val registry = FunctionRegistry.default<SurfaceHost>().registerMcpDataFunctions()

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun eval(
        name: String,
        args: String,
        budget: RegexStepBudget = RegexStepBudget(),
    ): JsonElement =
        assertNotNull(registry.expression(name))
            .invoke(json(args), EvalContext(resolvePath = { null }, regexBudget = budget))

    private fun arr(text: String): JsonElement = Json.parseToJsonElement(text)

    @Test
    fun splitCutsAtEverySeparatorAndKeepsEmptyParts() {
        assertEquals(
            arr("""["a","b","","c"]"""),
            eval("split", """{"value":"a,b,,c","separator":","}"""),
        )
        assertEquals(arr("""[""]"""), eval("split", """{"value":"","separator":","}"""))
        assertEquals(arr("[]"), eval("split", """{"value":"","separator":""}"""))
        assertEquals(arr("""["a","b"]"""), eval("split", """{"value":"ab","separator":""}"""))
    }

    @Test
    fun splitOfAnArrayMapsEachElementAndAnEmptySeparatorKeepsSurrogatePairs() {
        assertEquals(
            arr("""[["a","b"],["c"]]"""),
            eval("split", """{"value":["a-b","c"],"separator":"-"}"""),
        )
        val pair = "😀x"
        assertEquals(
            arr("""["😀","x"]"""),
            eval("split", """{"value":"$pair","separator":""}"""),
        )
    }

    @Test
    fun splitRefusesANonStringAndTooManyParts() {
        assertFailsWith<EvaluationFailure> { eval("split", """{"value":1,"separator":","}""") }
        assertFailsWith<EvaluationFailure> { eval("split", """{"value":"a","separator":1}""") }
        val big = "a".repeat(MAX_SPLIT_PARTS + 1)
        assertFailsWith<EvaluationFailure> { eval("split", """{"value":"$big","separator":""}""") }
    }

    @Test
    fun regexCaptureReturnsGroupsOneToKOrNull() {
        assertEquals(
            arr("""["2026","11"]"""),
            eval("regexCapture", """{"value":"on 2026-11","pattern":"(\\d+)-(\\d+)"}"""),
        )
        assertEquals(arr("[]"), eval("regexCapture", """{"value":"abc","pattern":"b"}"""))
        assertEquals(arr("""[""]"""), eval("regexCapture", """{"value":"b","pattern":"(a)?b"}"""))
        assertEquals(
            kotlinx.serialization.json.JsonNull,
            eval("regexCapture", """{"value":"zzz","pattern":"(a)"}"""),
        )
        assertEquals(
            arr("""[["a"],null]"""),
            eval("regexCapture", """{"value":["a","b"],"pattern":"(a)"}"""),
        )
    }

    @Test
    fun regexCaptureFailsOnARejectedPatternAndASpentBudget() {
        val rejected =
            assertFailsWith<EvaluationFailure> {
                eval("regexCapture", """{"value":"a","pattern":"(a+)+\\1"}""")
            }
        // The message names only the rejection token, never the pattern or the value.
        assertTrue(
            RegexRejection.entries.any {
                rejected.message == "regexCapture pattern is rejected: ${it.name}"
            },
            "got ${rejected.message}",
        )
        val spent = RegexStepBudget(burst = 1, stepsPerSecond = 1)
        val failure =
            assertFailsWith<EvaluationFailure> {
                eval("regexCapture", """{"value":"aaaa","pattern":"(a)(a)(a)"}""", spent)
            }
        assertEquals(
            "regexCapture could not be evaluated: step budget spent or run failed",
            failure.message,
        )
    }

    private class Captured {
        var scope: RenderScope? = null
        var node: ComponentNode? = null
        var title: JsonElement? = null
    }

    private fun uiTest(block: suspend ComposeUiTest.() -> Unit): TestResult =
        if (composeUiTestSupported) runComposeUiTest(block = block) else runTest {}

    private fun declared(name: String, argNames: List<String>, extra: String = "") =
        """"$name": { "type": "object", "returnType": "any"$extra,
           "properties": { "@call": { "const": "$name" }, "args": { "type": "object", "properties": { ${argNames.joinToString(",") { "\"$it\": {}" }} } } },
           "required": ["@call", "args"] }"""

    private val catalog =
        """{ "catalogId": "$MCP_CATALOG_ID",
          "components": { "McpApp": { "type": "object",
            "properties": { "htmlContent": {}, "title": {} }, "required": ["htmlContent"] } },
          "functions": { ${listOf(
                declared("callMcpTool", listOf("name", "arguments")),
                declared("split", listOf("value", "separator")),
                declared("regexCapture", listOf("value", "pattern")),
                declared("updateDataModel", listOf("updates", "extra"), """, "requiresUserActivation": true"""),
            ).joinToString(",")} } }"""

    private fun controller(captured: Captured) =
        SduiTestController(
                listOf(
                    CatalogRegistration(
                        ComposeMcpRenderer,
                        CatalogValidator.fromJsonString(catalog),
                    )
                ),
                functionRegistry = registry,
            )
            .also { controller ->
                controller.stubByComponent("McpApp") { node ->
                    val scope = LocalRenderScope.current
                    captured.scope = scope
                    captured.node = node
                    captured.title = scope?.resolveValue(node["title"])
                }
            }

    private fun agentCalls(controller: SduiTestController) =
        (controller.host.transport as FixtureTransport)
            .sentMessages
            .filterIsInstance<CallAgentFunction>()

    private fun updateCall(updates: String, extra: String = "") =
        json("""{"functionCall":{"@call":"updateDataModel","args":{"updates":$updates$extra}}}""")

    private fun surface(
        controller: SduiTestController,
        title: String = "null",
        data: JsonObject? = null,
    ) =
        controller.createSurface(
            listOf(json("""{"id":"root","component":"McpApp","htmlContent":"x","title":$title}""")),
            data,
        )

    private fun read(controller: SduiTestController, path: String): JsonElement? =
        controller.host.getSurface(controller.surfaceId)?.resolvePointer(path)

    @Test
    fun aBindingSplitsLocallyAndSendsNothingToTheAgent() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(
                controller,
                """{"@call":"split","args":{"value":"a,b","separator":","}}""",
            )
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            assertEquals(arr("""["a","b"]"""), captured.title, "errors ${controller.errors}")
            assertTrue(agentCalls(controller).isEmpty())
        }
    }

    @Test
    fun aGestureWritesSeveralPathsAndSendsNothingToTheAgent() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(controller)
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val action = updateCall("""{"/a":"one","/b":{"n":2}}""")
            captured.scope!!.action(captured.node!!, "onTap", action, userActivated = true)()
            waitForIdle()
            assertEquals(JsonPrimitive("one"), read(controller, "/a"))
            assertEquals(json("""{"n":2}"""), read(controller, "/b"))
            assertTrue(agentCalls(controller).isEmpty())
            assertTrue(controller.errors.isEmpty(), "got ${controller.errors}")
        }
    }

    @Test
    fun anUpdateWithoutAUserActivationWritesNothing() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(controller)
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            captured.scope!!.action(captured.node!!, "onTap", updateCall("""{"/a":"one"}"""))()
            waitForIdle()
            assertEquals(null, read(controller, "/a"))
            assertTrue(agentCalls(controller).isEmpty())
        }
    }

    @Test
    fun moreThan256UpdatesAreRefusedWithTheFixedText() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(controller)
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val many = (0..MAX_DATA_UPDATES).joinToString(",", "{", "}") { "\"/k$it\":1" }
            captured.scope!!.action(
                captured.node!!,
                "onTap",
                updateCall(many),
                userActivated = true,
            )()
            waitForIdle()
            assertEquals(null, read(controller, "/k0"))
            assertTrue(
                controller.errors.any {
                    "Action function 'updateDataModel' failed." in (it.message)
                },
                "got ${controller.errors}",
            )
        }
    }

    @Test
    fun theSeventeenthHandlerRunOfAGestureIsRefused() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(controller)
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val nested =
                (1..16).joinToString(",", ",\"extra\":[", "]") {
                    """{"@call":"updateDataModel","args":{"updates":{}}}"""
                }
            captured.scope!!.action(
                captured.node!!,
                "onTap",
                updateCall("""{"/a":"one"}""", nested),
                userActivated = true,
            )()
            waitForIdle()
            assertEquals(null, read(controller, "/a"))
            assertTrue(
                controller.errors.any { "more than 16 functions" in it.message },
                "got ${controller.errors}",
            )
        }
    }

    @Test
    fun aRelativePathInATemplateRowLandsUnderTheRowItem() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(controller, data = json("""{"items":[{"n":1},{"n":2}]}"""))
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            // The scope a template row gives its children: prefixed by the row's item path.
            val row = captured.scope!!.withIndex(1, "/items/1")
            row.action(
                captured.node!!,
                "onTap",
                updateCall("""{"label":"two"}"""),
                userActivated = true,
            )()
            waitForIdle()
            assertEquals(JsonPrimitive("two"), read(controller, "/items/1/label"))
            assertEquals(null, read(controller, "/label"))
            assertTrue(controller.errors.isEmpty(), "got ${controller.errors}")
        }
    }

    @Test
    fun aPathAComponentMayNotStoreToIsRefusedWithTheFixedText() = uiTest {
        val refused = "Action function 'updateDataModel' failed."
        for ((updates, expected) in
            listOf(
                """{"":1}""" to refused,
                """{"/":1}""" to refused,
                """{"@index":1}""" to refused,
                """{"/items/10001":1}""" to refused,
                """"not an object"""" to refused,
                // A binding that resolves to no value writes nothing and fails the call.
                """{"/items":{"@path":"/missing"}}""" to refused,
                // A failed inline call stops the run with that call's own error.
                """{"/items":{"@call":"split","args":{"value":"a"}}}""" to
                    "split needs a string 'separator'",
            )) {
            val captured = Captured()
            controller(captured).use { controller ->
                surface(controller, data = json("""{"items":[]}"""))
                setContent { SduiTestSurface(controller) }
                waitForIdle()
                captured.scope!!.action(
                    captured.node!!,
                    "onTap",
                    updateCall(updates),
                    userActivated = true,
                )()
                waitForIdle()
                assertEquals(arr("[]"), read(controller, "/items"), updates)
                assertTrue(
                    controller.errors.any { it.message.trim() == expected },
                    "$updates got ${controller.errors}",
                )
                assertTrue(agentCalls(controller).isEmpty())
            }
        }
    }

    @Test
    fun anUpdateBindingSplitAndRegexCaptureWritesLocally() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(controller)
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val action =
                updateCall(
                    """{"/parts":{"@call":"split","args":{"value":"a,b","separator":","}},
                       "/groups":{"@call":"regexCapture","args":{"value":"ab12","pattern":"([a-z]+)(\\d+)"}}}"""
                )
            captured.scope!!.action(captured.node!!, "onTap", action, userActivated = true)()
            waitForIdle()
            assertEquals(
                arr("""["a","b"]"""),
                read(controller, "/parts"),
                "got ${controller.errors}",
            )
            assertEquals(arr("""["ab","12"]"""), read(controller, "/groups"))
            assertTrue(agentCalls(controller).isEmpty())
        }
    }

    @Test
    fun callMcpToolStillReachesTheAgentOnce() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(controller)
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val call =
                json(
                    """{"functionCall":{"@call":"callMcpTool","catalogId":"$MCP_CATALOG_ID",
                       "args":{"name":"greet"}}}"""
                )
            captured.scope!!.action(captured.node!!, "onTap", call, userActivated = true)()
            waitForIdle()
            assertEquals(1, agentCalls(controller).size)
        }
    }

    @Test
    fun anInlineBindingIsReadFromTheModelAndWritten() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(controller, data = json("""{"src":"from model"}"""))
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val action = updateCall("""{"/dst":{"@path":"/src"}}""")
            captured.scope!!.action(captured.node!!, "onTap", action, userActivated = true)()
            waitForIdle()
            assertEquals(
                JsonPrimitive("from model"),
                read(controller, "/dst"),
                "${controller.errors}",
            )
        }
    }

    @Test
    fun aBoundUpdatesObjectIsWrittenAsDataAndNeverEvaluatedAgain() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(
                controller,
                data = json("""{"payload":{"/x":{"@path":"/secret"}},"secret":"hidden"}"""),
            )
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val action = updateCall("""{"@path":"/payload"}""")
            captured.scope!!.action(captured.node!!, "onTap", action, userActivated = true)()
            waitForIdle()
            assertEquals(
                json("""{"@path":"/secret"}"""),
                read(controller, "/x"),
                "${controller.errors}",
            )
            assertTrue(agentCalls(controller).isEmpty())
        }
    }

    @Test
    fun aRoutedCallIsAwaitedAndItsAnswerWritten() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            surface(controller)
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val action =
                updateCall(
                    """{"/out":{"@call":"callMcpTool","catalogId":"$MCP_CATALOG_ID",
                       "args":{"name":"greet"}}}"""
                )
            captured.scope!!.action(captured.node!!, "onTap", action, userActivated = true)()
            waitForIdle()
            val calls = agentCalls(controller)
            assertEquals(1, calls.size, "${controller.errors}")
            assertEquals(null, read(controller, "/out"))
            controller.host.apply(
                AgentFunctionResponse(
                    calls.single().functionCallId,
                    FunctionResult.Value(JsonPrimitive("hello")),
                )
            )
            // The host resumes the call on Dispatchers.Default, which on Wasm is the JS event loop;
            // a blocking waitUntil never yields to it, so wait in real time on that dispatcher.
            withContext(Dispatchers.Default) {
                withTimeout(5_000) { while (read(controller, "/out") == null) delay(10) }
            }
            assertEquals(JsonPrimitive("hello"), read(controller, "/out"), "${controller.errors}")
        }
    }
}
