package dev.fediim.anysdui.compose.mcp

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.mcp.anysdui.generated.ComposeMcpRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.runtime.FixtureTransport
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * #1209 T5: `callMcpTool` reaches the agent as `callAgentFunction`, and a tool the app calls
 * through the bridge becomes an action only when `allowedTools` lists it. Runs on the JVM and in
 * both browsers.
 */
@OptIn(ExperimentalTestApi::class)
class McpAgentPathTest {

    private class Captured {
        var scope: RenderScope? = null
        var node: ComponentNode? = null
    }

    /** [runComposeUiTest], except on a target where the harness cannot start. */
    private fun uiTest(block: suspend ComposeUiTest.() -> Unit): TestResult =
        if (composeUiTestSupported) runComposeUiTest(block = block) else runTest {}

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun controller(captured: Captured, catalog: String = MCP_TEST_CATALOG) =
        SduiTestController(
                listOf(
                    CatalogRegistration(
                        ComposeMcpRenderer,
                        CatalogValidator.fromJsonString(catalog),
                    )
                )
            )
            .also { controller ->
                controller.stubByComponent("McpApp") { node ->
                    val scope = LocalRenderScope.current
                    captured.scope = scope
                    captured.node = node
                    // A property that binds a function call resolves it, which may call the agent.
                    scope?.resolveValue(node["title"])
                }
            }

    private fun agentCalls(controller: SduiTestController): List<CallAgentFunction> =
        (controller.host.transport as FixtureTransport)
            .sentMessages
            .filterIsInstance<CallAgentFunction>()

    private val callAction =
        """{"functionCall":{"@call":"callMcpTool","catalogId":"$MCP_CATALOG_ID",
           "args":{"name":"greet","arguments":{"who":"world"}}}}"""

    @Test
    fun aFunctionCallActionSendsCallAgentFunction() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            controller.createSurface(
                listOf(json("""{"id":"root","component":"McpApp","htmlContent":"x"}"""))
            )
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            captured.scope!!.action(captured.node!!, "onTap", json(callAction))()
            waitForIdle()
            val call = agentCalls(controller).single()
            assertEquals("callMcpTool", call.callFunction.call)
            assertEquals(MCP_CATALOG_ID, call.callFunction.catalogId)
            assertEquals(
                json("""{"name":"greet","arguments":{"who":"world"}}"""),
                call.callFunction.args,
            )
        }
    }

    @Test
    fun aPropertyBindingSendsCallAgentFunction() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            controller.createSurface(
                listOf(
                    json(
                        """{"id":"root","component":"McpApp","htmlContent":"x",
                           "title":{"@call":"callMcpTool","args":{"name":"greet"}}}"""
                    )
                )
            )
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val call = agentCalls(controller).single()
            assertEquals("callMcpTool", call.callFunction.call)
            assertEquals(json("""{"name":"greet"}"""), call.callFunction.args)
        }
    }

    @Test
    fun aValidatorWithNoFunctionsSendsTheUndeclaredCallToo() = uiTest {
        val captured = Captured()
        controller(captured, MCP_TEST_CATALOG_WITHOUT_FUNCTIONS).use { controller ->
            controller.createSurface(
                listOf(json("""{"id":"root","component":"McpApp","htmlContent":"x"}"""))
            )
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            captured.scope!!.action(captured.node!!, "onTap", json(callAction))()
            waitForIdle()
            // A name no catalog declares goes to the agent too: spec "Function Location
            // Resolution & Fallback Routing".
            assertEquals(listOf("callMcpTool"), agentCalls(controller).map { it.callFunction.call })
        }
    }

    @Test
    fun theBridgeTurnsAnAllowedToolCallIntoOneActionAndRefusesTheRest() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            controller.createSurface(
                listOf(json("""{"id":"root","component":"McpApp","htmlContent":"x"}"""))
            )
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val scope = assertNotNull(captured.scope)
            val node = assertNotNull(captured.node)
            val bridge =
                McpBridge(
                    McpAppPolicy(setOf("greet"), emptyMap(), emptyMap()),
                    ScopeBridgeHost(scope, node),
                ) {
                    0L
                }
            bridge.onMessage(
                """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"greet","arguments":{"at":{"@path":"/x"},"v":{"@call":"openUrl","args":{"url":"https://example.com"}}}}}"""
            )
            bridge.onMessage(
                """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"deleteAll","arguments":{}}}"""
            )
            waitForIdle()
            val action = controller.actions.single()
            assertEquals("greet", action.name)
            assertEquals(
                json(
                    """{"at":{"@path":"/x"},"v":{"@call":"openUrl","args":{"url":"https://example.com"}}}"""
                ),
                action.context,
            )
        }
    }

    @Test
    fun aBridgeWriteThatPadsAListIsRefused() = uiTest {
        val captured = Captured()
        controller(captured).use { controller ->
            controller.createSurface(
                listOf(json("""{"id":"root","component":"McpApp","htmlContent":"x"}""")),
                dataModel = json("""{"list":[1,2]}"""),
            )
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            val bridge =
                McpBridge(
                    McpAppPolicy(emptySet(), emptyMap(), mapOf("l" to "/list")),
                    ScopeBridgeHost(assertNotNull(captured.scope), assertNotNull(captured.node)),
                ) {
                    0L
                }
            fun change(subpath: String) =
                bridge.onMessage(
                    """{"jsonrpc":"2.0","method":"ui/notifications/data-model-change","params":{"key":"l","subpath":"$subpath","value":9}}"""
                )
            change("/7")
            waitForIdle()
            assertEquals(json("""{"x":[1,2]}""")["x"], controller.value("/list"))
            change("/2")
            waitForIdle()
            assertEquals(json("""{"x":[1,2,9]}""")["x"], controller.value("/list"))
        }
    }
}
