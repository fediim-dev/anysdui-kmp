package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.RendererFunctionResponse
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ExpressionEvaluator
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ThemePolicy
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1206: `callRendererFunction.surfaceId` scopes the evaluation of the call's `@path` arguments to
 * that surface's data model; without it the model is empty.
 */
class CallRendererFunctionScopeTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }
    }

    private val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val catalogId = "urn:test:scope:1.0.0"
    private val seen = mutableListOf<JsonObject>()
    private val wire = RecordingTransport()

    @AfterTest
    fun cancelScope() {
        coroutineScope.cancel()
    }

    private fun host(
        validator: SduiValidator? = null,
        themePolicy: ThemePolicy = ThemePolicy.MERGE,
        withDefaults: Boolean = false,
    ): SurfaceHost {
        val registry =
            (if (withDefaults) FunctionRegistry.default<SurfaceHost>() else FunctionRegistry())
                .apply {
                    register(
                        RegisteredFunction(
                            "echo",
                            handler = { args, _ ->
                                seen += args
                                JsonPrimitive("done")
                            },
                        )
                    )
                    register(
                        RegisteredFunction(
                            "hidden",
                            callableFrom = CallableFrom.RENDERER_ONLY,
                            handler = { args, _ ->
                                seen += args
                                JsonPrimitive("done")
                            },
                        )
                    )
                }
        val host =
            SurfaceHost(
                transport = wire,
                validator = validator,
                functionRegistry = registry,
                coroutineScope = coroutineScope,
                themePolicy = themePolicy,
            )
        host.apply(
            CreateSurface(
                "s",
                sendDataModel = true,
                dataModel = buildJsonObject { put("a", 1) },
            )
        )
        host.apply(CreateSurface("p", dataModel = buildJsonObject { put("a", 2) }))
        return host
    }

    private fun SurfaceHost.call(
        name: String,
        args: JsonObject,
        surfaceId: String?,
    ): FunctionResult {
        wire.sent.clear()
        apply(CallRendererFunction("f1", FunctionInvocation(name, catalogId, args), surfaceId))
        return wire.sent.filterIsInstance<RendererFunctionResponse>().single().result
    }

    private fun path(p: String) = buildJsonObject { put("@path", p) }

    private fun FunctionResult.assertRefused(): String {
        val failure = assertIs<FunctionResult.Failure>(this)
        assertEquals("INVALID_FUNCTION_CALL", failure.code)
        assertTrue(seen.isEmpty(), "the handler must not run")
        return failure.message
    }

    @Test
    fun withoutASurfaceIdAPathReadsNothing() {
        val result = host().call("echo", buildJsonObject { put("x", path("/a")) }, null)
        assertEquals(FunctionResult.Value(JsonPrimitive("done")), result)
        assertEquals(JsonNull, seen.single()["x"] ?: JsonNull)
    }

    @Test
    fun aSurfaceIdReadsThatSurfacesModel() {
        host().call("echo", buildJsonObject { put("x", path("/a")) }, "s")
        assertEquals(JsonPrimitive(1), seen.single()["x"])
    }

    @Test
    fun anUnknownSurfaceIsRefusedAndTheHandlerDoesNotRun() {
        val message =
            host().call("echo", buildJsonObject { put("x", path("/a")) }, "nope").assertRefused()
        assertEquals("Surface not found: nope", message)
    }

    @Test
    fun aLiteralObjectReachesTheHandlerUnchanged() {
        val literal = buildJsonObject {
            put("mode", "dark")
            put("colors", buildJsonObject { put("primary", "#fff") })
        }
        host().call("echo", buildJsonObject { put("theme", literal) }, "s")
        assertEquals(literal, seen.single()["theme"])
    }

    @Test
    fun anArrayArgumentIsEvaluatedElementByElement() {
        val array = buildJsonArray {
            add(path("/a"))
            add(JsonPrimitive(2))
        }
        host().call("echo", buildJsonObject { put("x", array) }, "s")
        assertEquals(
            buildJsonArray {
                add(JsonPrimitive(1))
                add(JsonPrimitive(2))
            },
            seen.single()["x"],
        )
    }

    @Test
    fun anEvaluationThatStopsIsRefusedWithAFixedText() {
        var deep: JsonElement = JsonPrimitive(1)
        repeat(ExpressionEvaluator.MAX_ARRAY_DEPTH + 2) { deep = JsonArray(listOf(deep)) }
        val message = host().call("echo", buildJsonObject { put("x", deep) }, "s").assertRefused()
        assertEquals("Arguments of 'echo' could not be evaluated.", message)
    }

    @Test
    fun anIndexOutsideATemplateIsAnExecutionError() {
        val index = buildJsonObject { put("@call", "@index") }
        val result = host().call("echo", buildJsonObject { put("i", index) }, "s")
        val failure = assertIs<FunctionResult.Failure>(result)
        assertEquals(A2uiError.EXECUTION_ERROR, failure.code)
        assertTrue("index" in failure.message, failure.message)
        assertTrue(seen.isEmpty(), "the function never ran")
    }

    @Test
    fun aPathOnASurfaceThatDoesNotShareItsModelIsRefusedWithoutItsValue() {
        val message =
            host().call("echo", buildJsonObject { put("x", path("/a")) }, "p").assertRefused()
        assertEquals(
            "Surface 'p' does not share its data model (sendDataModel is false).",
            message,
        )
        assertFalse(message.contains("2"))
    }

    @Test
    fun literalArgumentsOnASurfaceThatDoesNotShareItsModelRun() {
        val result = host().call("echo", buildJsonObject { put("x", "lit") }, "p")
        assertEquals(FunctionResult.Value(JsonPrimitive("done")), result)
        assertEquals(JsonPrimitive("lit"), seen.single()["x"])
    }

    @Test
    fun theNotSharedRefusalWinsOverAStoppedEvaluation() {
        var deep: JsonElement = JsonPrimitive(1)
        repeat(ExpressionEvaluator.MAX_ARRAY_DEPTH + 2) { deep = JsonArray(listOf(deep)) }
        // The path is read first, then the nesting stops the evaluation.
        val args = buildJsonObject {
            put("a", path("/a"))
            put("x", deep)
        }
        val message = host().call("echo", args, "p").assertRefused()
        assertTrue(message.contains("does not share its data model"), message)
    }

    @Test
    fun aRefusedCallWithASurfaceIdAnswersAsBefore() {
        val host = host()
        val args = buildJsonObject { put("x", path("/a")) }
        val without = host.call("hidden", args, null)
        val with = host.call("hidden", args, "s")
        val unknown = host.call("hidden", args, "nope")
        val unshared = host.call("hidden", args, "p")
        assertEquals(without, with)
        assertEquals(without, unshared)
        assertEquals(without, unknown)
        without.assertRefused()
    }

    @Test
    fun theTypeCheckSeesTheEvaluatedValue() {
        val validator =
            CatalogValidator.fromJsonString(
                """{ "catalogId": "$catalogId",
                "components": { "Label": { "type": "object", "properties": {}, "required": [] } },
                "functions": { "echo": { "returnType": "any", "allowedCallers": "rendererOrAgent",
                  "properties": { "@call": { "const": "echo" },
                    "args": { "type": "object", "properties": { "x": { "type": "object" } } } } } } }"""
            )
        val host = host(validator)
        // The raw argument is an object; /a holds the number 1, so the declared object is
        // refused only if the check sees the evaluated value.
        val message =
            host.call("echo", buildJsonObject { put("x", path("/a")) }, "s").assertRefused()
        assertEquals(
            "Invalid argument 'x' for function 'echo': expected object, got number.",
            message,
        )
    }

    @Test
    fun argumentsOverTheSizeCapAreRefusedAndTheHandlerDoesNotRun() {
        val host = host()
        val chunk = "x".repeat(40_000)
        host.apply(
            UpdateDataModel("s", "/big", buildJsonArray { repeat(5) { add(JsonPrimitive(chunk)) } })
        )
        // 500 references to a 200 KB subtree: about 100 MB if each were copied into the call.
        val refs = buildJsonArray { repeat(500) { add(path("/big")) } }
        val message = host.call("echo", buildJsonObject { put("x", refs) }, "s").assertRefused()
        assertEquals("Arguments of 'echo' could not be evaluated.", message)
    }

    @Test
    fun theArgumentsOfOneCallShareOneBudget() {
        // Each argument alone is under MAX_STEPS; together they are over it.
        val values = buildJsonArray { repeat(400) { add(JsonPrimitive(it)) } }
        val args = buildJsonObject {
            put("a", values)
            put("b", values)
            put("c", values)
        }
        val message = host().call("echo", args, "s").assertRefused()
        assertEquals("Arguments of 'echo' could not be evaluated.", message)
        // One of them alone runs.
        host().call("echo", buildJsonObject { put("a", values) }, "s")
        assertEquals(1, seen.size)
    }

    @Test
    fun aLockedThemeCallGetsItsFixedReplyBeforeTheSurfaceLookup() {
        val host = host(themePolicy = ThemePolicy.HOST_ONLY, withDefaults = true)
        val args = buildJsonObject { put("mode", path("/a")) }
        val reasons =
            listOf("nope", "p", "s", null).map {
                assertIs<FunctionResult.Failure>(host.call("setThemeMode", args, it)).message
            }
        assertEquals(
            listOf(
                "An error occurred during function execution. Theme changes are disabled by the host's themePolicy (HOST_ONLY)"
            ),
            reasons.distinct(),
        )
    }
}
