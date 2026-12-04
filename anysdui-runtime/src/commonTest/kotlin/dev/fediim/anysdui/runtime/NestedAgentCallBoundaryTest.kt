package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.RendererFunctionResponse
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.ExpressionFunction
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1916: every call evaluated for the arguments of a `callRendererFunction` meets the outer call's
 * caller and catalog checks. The handler runs on the unconfined test scope, so a result is in
 * `wire` when `apply` returns.
 */
class NestedAgentCallBoundaryTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }
    }

    private val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val wire = RecordingTransport()
    private val catalogA = "urn:test:nested-a:1.0.0"
    private val catalogB = "urn:test:nested-b:1.0.0"
    private val runs = mutableListOf<String>()
    private val seen = mutableListOf<JsonObject>()

    private fun declared(name: String, extra: String = "") =
        """"$name": { "returnType": "any"$extra, "properties": { "@call": { "const": "$name" }, "args": { "type": "object" } } }"""

    private val validator =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "$catalogA", "protocolVersion": "1.0", "components": { "Label": { "type": "object", "properties": {}, "required": [] } }, "functions": { ${
            listOf(
                declared("outer", """, "allowedCallers": "rendererOrAgent""""),
                declared("hidden", """, "allowedCallers": "rendererOnly""""),
                declared("gesture", """, "allowedCallers": "rendererOrAgent", "requiresUserActivation": true"""),
                declared("open", """, "allowedCallers": "agentOnly""""),
            ).joinToString(", ")
        } } }"""
        )

    private fun recorder(name: String, value: String = "ran") = ExpressionFunction { _, _ ->
        runs += name
        JsonPrimitive(value)
    }

    private val registry =
        FunctionRegistry.default<SurfaceHost>().apply {
            register(
                RegisteredFunction(
                    "outer",
                    handler = { args, _ ->
                        seen += args
                        JsonPrimitive("done")
                    },
                ),
                templateArgs = setOf("value"),
            )
            register(
                RegisteredFunction("hidden", callableFrom = CallableFrom.RENDERER_ONLY) { _, _ ->
                    JsonPrimitive("h")
                }
            )
            register(
                RegisteredFunction("gesture", requiresUserActivation = true) { _, _ ->
                    JsonPrimitive("g")
                }
            )
            register(RegisteredFunction("open") { _, _ -> JsonPrimitive("o") })
            registerExpression("hidden", recorder("hidden"))
            registerExpression("gesture", recorder("gesture"))
            registerExpression("open", recorder("open", "OPEN"))
            registerExpression(
                "echo",
                ExpressionFunction { args, _ ->
                    runs += "echo"
                    args["v"] ?: JsonPrimitive("none")
                },
            )
        }

    private val host =
        SurfaceHost(
            transport = wire,
            validator = validator,
            functionRegistry = registry,
            coroutineScope = coroutineScope,
        )

    @AfterTest
    fun tearDown() {
        coroutineScope.cancel()
    }

    private fun nested(name: String, catalogId: String? = null) = buildJsonObject {
        put("@call", name)
        if (catalogId != null) put("catalogId", catalogId)
    }

    private fun call(args: JsonObject, surfaceId: String? = null): FunctionResult {
        wire.sent.clear()
        host.apply(
            CallRendererFunction("f1", FunctionInvocation("outer", catalogA, args), surfaceId)
        )
        return wire.sent.filterIsInstance<RendererFunctionResponse>().single().result
    }

    private fun refusal(args: JsonObject): String {
        val failure = assertIs<FunctionResult.Failure>(call(args))
        assertEquals("INVALID_FUNCTION_CALL", failure.code)
        assertTrue(seen.isEmpty(), "the handler must not run")
        return failure.message
    }

    @Test
    fun aNestedRendererOnlyCallIsRefusedAndNothingRuns() {
        val text = refusal(buildJsonObject { put("x", nested("hidden")) })
        assertEquals(
            "Function 'hidden' cannot be called by agent (allowedCallers is rendererOnly).",
            text,
        )
        assertEquals(emptyList(), runs)
    }

    @Test
    fun aNestedCallThatNeedsAUserActivationIsRefused() {
        val text = refusal(buildJsonObject { put("x", nested("gesture")) })
        assertEquals("Function 'gesture' requires user activation context to execute.", text)
        assertEquals(emptyList(), runs)
    }

    @Test
    fun aNestedCallNamingACatalogTheHostDoesNotHoldIsRefused() {
        val text = refusal(buildJsonObject { put("x", nested("hidden", catalogB)) })
        assertEquals("Catalog not found: $catalogB", text)
        assertEquals(emptyList(), runs)
    }

    /**
     * Calls [invocation] on a host holding catalogA, which declares `outer` and `secret`
     * (rendererOnly), and catalogB, which declares [otherFunctions] only. The registry holds
     * `secret` without a caller rule, so only catalogA's declaration can refuse it.
     */
    private fun callWithTwoCatalogs(
        invocation: FunctionInvocation,
        otherFunctions: String,
    ): FunctionResult {
        val other =
            CatalogValidator.fromJsonString(
                """{ "catalogId": "$catalogB", "protocolVersion": "1.0", "components": { "Label": { "type": "object", "properties": {}, "required": [] } }, "functions": { $otherFunctions } }"""
            )
        val first =
            CatalogValidator.fromJsonString(
                """{ "catalogId": "$catalogA", "protocolVersion": "1.0", "components": { "Label": { "type": "object", "properties": {}, "required": [] } }, "functions": { ${listOf(declared("outer", """, "allowedCallers": "rendererOrAgent""""), declared("secret", """, "allowedCallers": "rendererOnly"""")).joinToString(", ")} } }"""
            )
        registry.register(
            RegisteredFunction("secret") { args, _ ->
                seen += args
                JsonPrimitive("SECRET")
            }
        )
        registry.registerExpression("secret", recorder("secret", "SECRET"))
        wire.sent.clear()
        SurfaceHost(
                transport = wire,
                validator = CompositeCatalogValidator(listOf(first, other)),
                functionRegistry = registry,
                coroutineScope = coroutineScope,
            )
            .apply(CallRendererFunction("f2", invocation))
        return wire.sent.filterIsInstance<RendererFunctionResponse>().single().result
    }

    private fun assertSecretRefused(result: FunctionResult) {
        val failure = assertIs<FunctionResult.Failure>(result)
        assertEquals("INVALID_FUNCTION_CALL", failure.code)
        assertEquals(
            "Function 'secret' cannot be called by agent (allowedCallers is rendererOnly).",
            failure.message,
        )
        assertEquals(emptyList(), runs)
        assertTrue(seen.isEmpty(), "no handler may run")
    }

    @Test
    fun aRendererOnlyDeclarationInOneHeldCatalogIsNotDodgedByNamingAnother() {
        val nestedInB = buildJsonObject { put("x", nested("secret", catalogB)) }
        assertSecretRefused(
            callWithTwoCatalogs(
                FunctionInvocation("outer", catalogA, nestedInB),
                declared("echo", """, "allowedCallers": "rendererOrAgent""""),
            )
        )
    }

    @Test
    fun aRendererOnlyDeclarationElsewhereOutranksAPermittingOne() {
        val nestedInB = buildJsonObject { put("x", nested("secret", catalogB)) }
        assertSecretRefused(
            callWithTwoCatalogs(
                FunctionInvocation("outer", catalogA, nestedInB),
                declared("secret", """, "allowedCallers": "rendererOrAgent""""),
            )
        )
    }

    @Test
    fun anOuterCallNamingACatalogWithoutFunctionsIsNotDodged() {
        assertSecretRefused(
            callWithTwoCatalogs(FunctionInvocation("secret", catalogB, JsonObject(emptyMap())), "")
        )
    }

    @Test
    fun aNestedAgentOnlyCallIsEvaluated() {
        val result = call(buildJsonObject { put("x", nested("open")) })
        assertIs<FunctionResult.Value>(result)
        assertEquals(listOf("open"), runs)
        assertEquals(buildJsonObject { put("x", "OPEN") }, seen.single())
    }

    @Test
    fun aDeclaredTemplateArgIsInterpolatedUnderTheCallerChecks() {
        host.apply(CreateSurface("s", catalogA, sendDataModel = true))
        host.apply(dev.fediim.anysdui.protocol.UpdateDataModel("s", "/who", JsonPrimitive("Ada")))
        val result = call(buildJsonObject { put("value", "hi \${/who} \${open()}") }, "s")
        assertIs<FunctionResult.Value>(result)
        assertEquals(buildJsonObject { put("value", "hi Ada OPEN") }, seen.single())
    }

    @Test
    fun aTemplatePartNamingARendererOnlyFunctionIsRefused() {
        val text = refusal(buildJsonObject { put("value", "a \${hidden()}") })
        assertEquals(
            "Function 'hidden' cannot be called by agent (allowedCallers is rendererOnly).",
            text,
        )
        assertEquals(emptyList(), runs)
    }

    @Test
    fun anUnknownTemplateFunctionBeforeARefusedOneAnswersTheRefusal() {
        val text = refusal(buildJsonObject { put("value", "\${nope()} \${hidden()}") })
        assertEquals(
            "Function 'hidden' cannot be called by agent (allowedCallers is rendererOnly).",
            text,
        )
    }

    @Test
    fun aNestedFormatStringUnderAnUndeclaredKeyIsStillRefused() {
        val formatted = buildJsonObject {
            put("@call", "formatString")
            put("args", buildJsonObject { put("value", "x") })
        }
        val text = refusal(buildJsonObject { put("other", formatted) })
        assertEquals(
            "Function 'formatString' cannot be called by agent (allowedCallers is rendererOnly).",
            text,
        )
    }

    @Test
    fun aPathValueUnderADeclaredTemplateArgIsNeverInterpolated() {
        host.apply(CreateSurface("s", catalogA, sendDataModel = true))
        host.apply(
            dev.fediim.anysdui.protocol.UpdateDataModel("s", "/secret", JsonPrimitive("TOP"))
        )
        host.apply(
            dev.fediim.anysdui.protocol.UpdateDataModel("s", "/note", JsonPrimitive("\${/secret}"))
        )
        val viaPath = buildJsonObject { put("value", buildJsonObject { put("@path", "/note") }) }
        assertIs<FunctionResult.Value>(call(viaPath, "s"))
        assertEquals(buildJsonObject { put("value", "\${/secret}") }, seen.single())
    }

    @Test
    fun aCallResultUnderADeclaredTemplateArgIsNeverInterpolatedNested() {
        registry.registerExpression("holder", recorder("holder", "\${open()}"))
        registry.register(
            RegisteredFunction("inner", handler = { _, _ -> JsonPrimitive("i") }),
            templateArgs = setOf("v"),
        )
        registry.registerExpression("inner", ExpressionFunction { args, _ -> args["v"]!! })
        val holder = nested("holder")
        val args = buildJsonObject {
            put(
                "x",
                buildJsonObject {
                    put("@call", "inner")
                    put("args", buildJsonObject { put("v", holder) })
                },
            )
        }
        assertIs<FunctionResult.Value>(call(args))
        assertEquals(buildJsonObject { put("x", "\${open()}") }, seen.single())
        assertEquals(listOf("holder"), runs)
    }
}
