package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.AgentFunctionResponse
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SduiValidator
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Actions and events that call functions, run by [ImperativeRun]: they wait for the agent, send one
 * error when something fails, and never share or cache.
 */
class ImperativeCallsTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }
    }

    private val catalogId = "urn:test:imperative:1.0.0"
    private val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val transport = RecordingTransport()
    private val ran = mutableListOf<JsonObject>()
    private val registry =
        FunctionRegistry<SurfaceHost>().apply {
            register(
                RegisteredFunction(
                    name = "record",
                    handler = { args, _ ->
                        ran += args
                        JsonPrimitive("recorded")
                    },
                )
            )
            register(
                RegisteredFunction(
                    name = "boom",
                    handler = { _, _ ->
                        error("secret detail the agent must not see")
                    },
                )
            )
            register(RegisteredFunction(name = "audit", handler = { _, _ -> JsonPrimitive("ran") }))
        }
    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = this@ImperativeCallsTest.catalogId
            override val supportedComponentNames: Set<String> = setOf("Label")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private fun host(validator: SduiValidator? = null) =
        SurfaceHost(
            transport = transport,
            validator = validator,
            functionRegistry = registry,
            coroutineScope = coroutineScope,
        )

    private val host = host()

    @AfterTest
    fun tearDown() {
        coroutineScope.cancel()
    }

    private fun scope(on: SurfaceHost = host): RenderScope {
        on.apply(CreateSurface("main", catalogId))
        return RenderScope(assertNotNull(on.surfaces["main"]), renderer)
    }

    private fun call(name: String, vararg args: Pair<String, JsonElement>) = buildJsonObject {
        put("@call", name)
        put("args", JsonObject(args.toMap()))
    }

    private fun node(vararg props: Pair<String, JsonElement>) =
        ComponentNode("n", "Label", JsonObject(props.toMap()))

    private fun functionAction(call: JsonObject) = buildJsonObject { put("functionCall", call) }

    private fun eventAction(
        name: String = "go",
        context: JsonObject? = null,
        userMessage: JsonElement? = null,
    ) = buildJsonObject {
        put(
            "event",
            buildJsonObject {
                put("name", name)
                context?.let { put("context", it) }
                userMessage?.let { put("userMessage", it) }
            },
        )
    }

    private fun RenderScope.click(action: JsonObject) =
        action(node("onClick" to action), "onClick", userActivated = true).invoke()

    private fun calls() = transport.sent.filterIsInstance<CallAgentFunction>()

    private fun errors() = transport.sent.filterIsInstance<A2uiError>()

    private fun actions() = transport.sent.filterIsInstance<Action>()

    private fun answer(call: CallAgentFunction, result: FunctionResult) =
        host.apply(AgentFunctionResponse(call.functionCallId, result))

    private fun value(text: String) = FunctionResult.Value(JsonPrimitive(text))

    @Test
    fun aNestedAgentArgumentIsAwaitedAndThenTheHandlerRuns() {
        val scope = scope()

        scope.click(functionAction(call("record", "who" to call("lookupName"))))

        assertEquals(listOf("lookupName"), calls().map { it.callFunction.call })
        assertTrue(ran.isEmpty(), "the handler waits for the agent")
        answer(calls().single(), value("Ada"))
        assertEquals(listOf(buildJsonObject { put("who", "Ada") }), ran)
    }

    @Test
    fun siblingRoutedArgumentsAreAllSentBeforeEitherIsAnswered() {
        val scope = scope()

        scope.click(functionAction(call("record", "a" to call("first"), "b" to call("second"))))

        assertEquals(setOf("first", "second"), calls().map { it.callFunction.call }.toSet())
        assertTrue(ran.isEmpty())
        calls().forEach { answer(it, value(it.callFunction.call)) }
        assertEquals(
            listOf(
                buildJsonObject {
                    put("a", "first")
                    put("b", "second")
                }
            ),
            ran,
        )
    }

    @Test
    fun twoIdenticalCallsInOneActionAreSentTwice() {
        val scope = scope()

        scope.click(functionAction(call("record", "a" to call("first"), "b" to call("first"))))

        assertEquals(listOf("first", "first"), calls().map { it.callFunction.call })
    }

    @Test
    fun anAgentErrorHaltsTheActionKeepsEarlierEffectsAndSendsOneFunctionCallError() {
        val scope = scope()

        scope.click(
            functionAction(
                call(
                    "record",
                    "steps" to JsonArrayOf(call("record", "n" to JsonPrimitive(1)), call("remote")),
                )
            )
        )
        answer(calls().single(), FunctionResult.Failure("EXECUTION_ERROR", "Remote step failed"))

        assertEquals(listOf(buildJsonObject { put("n", 1) }), ran, "the earlier effect stays")
        val error = assertIs<A2uiError.FunctionCall>(errors().single())
        assertEquals(A2uiError.EXPRESSION_ERROR, error.code)
        assertEquals("Remote step failed", error.message)
        assertEquals(calls().single().functionCallId, error.functionCallId)
    }

    @Test
    fun aHandlerThatThrowsGivesTheFixedExecutionErrorAndNothingOfTheThrow() {
        val scope = scope()

        scope.click(functionAction(call("boom")))

        val error = assertIs<A2uiError.Surface>(errors().single())
        assertEquals(A2uiError.EXECUTION_ERROR, error.code)
        assertEquals("Action function 'boom' failed.", error.message)
        assertTrue("secret" !in error.message)
    }

    @Test
    fun anActionOnAFunctionItsCatalogDeclaresAgentOnlyIsRefusedBeforeItRuns() {
        val declared =
            CatalogValidator.fromJsonString(
                """{ "catalogId": "$catalogId", "components": { "Label": { "type": "object", "properties": {}, "required": [] } },
                  "functions": { "audit": { "returnType": "string", "allowedCallers": "agentOnly",
                    "properties": { "@call": { "const": "audit" }, "args": { "type": "object" } } } } }"""
            )
        val guarded = host(declared)
        val scope = scope(guarded)

        scope.click(functionAction(call("audit")))

        assertEquals(
            A2uiError.Surface(
                A2uiError.EXPRESSION_ERROR,
                "Function 'audit' cannot be called by renderer (allowedCallers is agentOnly).",
                "main",
            ),
            errors().single(),
        )
        assertTrue(calls().isEmpty())
    }

    @Test
    fun aRegistryCallInARoutedArgumentIsRefusedAndNeverRuns() {
        val scope = scope()

        scope.click(functionAction(call("remote", "v" to call("record"))))

        assertTrue(ran.isEmpty(), "a handler's result never goes to the agent")
        assertTrue(calls().isEmpty())
        val error = assertIs<A2uiError.Surface>(errors().single())
        assertEquals(A2uiError.EXPRESSION_ERROR, error.code)
        assertEquals(
            "Function 'record' cannot run where its result goes to the agent.",
            error.message,
        )
    }

    @Test
    fun aRegistryCallInAnEventContextOrUserMessageIsRefusedAndNothingIsSent() {
        val scope = scope()

        scope.click(eventAction(context = buildJsonObject { put("v", call("record")) }))
        scope.click(eventAction(userMessage = call("record")))

        assertTrue(ran.isEmpty())
        assertTrue(actions().isEmpty())
        assertEquals(2, errors().size)
    }

    @Test
    fun aRunStopsOnceMoreThanTheHandlerCapWouldRun() {
        val scope = scope()
        val steps = JsonArray(List(ImperativeRun.MAX_HANDLER_RUNS) { call("record") })

        scope.click(functionAction(call("record", "steps" to steps)))

        assertEquals(ImperativeRun.MAX_HANDLER_RUNS, ran.size, "the outer call is one too many")
        assertEquals(
            "Action stopped: more than ${ImperativeRun.MAX_HANDLER_RUNS} functions ran.",
            errors().single().message,
        )
    }

    @Test
    fun anAgentFailureWithALocalCancellationCodeIsStillReported() {
        val scope = scope()

        scope.click(functionAction(call("remote")))
        answer(calls().single(), FunctionResult.Failure("CANCELLED", "Agent says cancelled"))

        val error = assertIs<A2uiError.FunctionCall>(errors().single())
        assertEquals("Agent says cancelled", error.message)
    }

    @Test
    fun eventEntriesGoInOrderAndStopAtTheFirstFailure() {
        val scope = scope()
        val context = buildJsonObject {
            put("rate", call("fetchRate"))
            put("stock", call("lookupSku"))
        }

        scope.click(eventAction(context = context))

        assertEquals(listOf("fetchRate"), calls().map { it.callFunction.call })
        answer(calls().single(), FunctionResult.Failure("EXECUTION_ERROR", "Rate feed offline"))

        assertEquals(listOf("fetchRate"), calls().map { it.callFunction.call }, "no later call")
        assertTrue(actions().isEmpty())
        assertEquals("Rate feed offline", errors().single().message)
    }

    @Test
    fun aUserMessageAnsweredWithANumberIsInvalidActionAndNotDispatched() {
        val scope = scope()

        scope.click(eventAction(userMessage = call("fetchGreeting")))
        answer(calls().single(), FunctionResult.Value(JsonPrimitive(42)))

        assertEquals(A2uiError.INVALID_ACTION, errors().single().code)
        assertTrue(actions().isEmpty())
    }

    @Test
    fun aMalformedEntryAfterAnEntryThatWaitedIsAnExpressionErrorAndNotDispatched() {
        val scope = scope()
        val context = buildJsonObject {
            put("rate", call("fetchRate"))
            put("bad", buildJsonObject { put("@unknown", 1) })
        }

        scope.click(eventAction(context = context))
        answer(calls().single(), value("1.08"))

        val error = errors().single()
        assertEquals(A2uiError.EXPRESSION_ERROR, error.code)
        assertTrue("Action event context entry 'bad' is invalid" in error.message, error.message)
        assertTrue(actions().isEmpty())
    }

    @Test
    fun afterDeleteSurfaceNothingIsSentOrReported() {
        val scope = scope()
        val context = buildJsonObject {
            put("rate", call("fetchRate"))
            put("stock", call("lookupSku"))
        }

        scope.click(eventAction(context = context))
        host.apply(DeleteSurface("main"))

        assertEquals(listOf("fetchRate"), calls().map { it.callFunction.call })
        assertTrue(errors().isEmpty(), "Got ${errors()}")
        assertTrue(actions().isEmpty())
    }

    @Suppress("FunctionName")
    private fun JsonArrayOf(vararg items: JsonElement) =
        kotlinx.serialization.json.JsonArray(items.toList())
}
