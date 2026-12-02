package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.RendererFunctionResponse
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.Model3dCameraController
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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #377: the upstream conformance cases for `callRendererFunction` that a held catalog decides: a
 * declared protocol version that is not the message's, and an argument whose kind the function's
 * declared schema refuses.
 */
class CallRendererFunctionParityTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }
    }

    private val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val catalogId = "urn:test:parity:1.0.0"
    private val ran = mutableListOf<JsonObject>()

    @AfterTest
    fun cancelScope() {
        coroutineScope.cancel()
    }

    private fun catalog(
        functions: String,
        id: String = catalogId,
        version: String? = null,
    ): CatalogValidator =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "$id", ${version?.let { """"protocolVersion": "$it",""" } ?: ""}
            "components": { "Label": { "type": "object", "properties": {}, "required": [] } },
            "functions": { $functions } }"""
        )

    private fun calcDeclaration(argsSchema: String) =
        """"calc": { "returnType": "any", "allowedCallers": "rendererOrAgent",
            "properties": { "@call": { "const": "calc" }, "args": $argsSchema } }"""

    private fun registry(): FunctionRegistry<SurfaceHost> =
        FunctionRegistry<SurfaceHost>().apply {
            register(
                RegisteredFunction(
                    "calc",
                    handler = { args, _ ->
                        ran += args
                        JsonPrimitive("done")
                    },
                )
            )
        }

    private class Held(val host: SurfaceHost, val transport: RecordingTransport)

    private fun hold(
        validator: SduiValidator?,
        functionRegistry: FunctionRegistry<SurfaceHost> = registry(),
        themePolicy: ThemePolicy = ThemePolicy.MERGE,
    ): Held {
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                validator = validator,
                functionRegistry = functionRegistry,
                coroutineScope = coroutineScope,
                themePolicy = themePolicy,
            )
        return Held(host, transport)
    }

    private fun Held.call(
        name: String,
        args: JsonObject,
        id: String = catalogId,
    ): FunctionResult {
        transport.sent.clear()
        host.apply(CallRendererFunction("f1", FunctionInvocation(name, id, args)))
        return transport.sent.filterIsInstance<RendererFunctionResponse>().single().result
    }

    private fun args(key: String, value: JsonElement) = buildJsonObject { put(key, value) }

    private fun number(schemaType: String = "number") =
        hold(
            catalog(
                calcDeclaration(
                    """{ "type": "object", "properties": { "amount": { "type": "$schemaType" } }, "required": ["amount"] }"""
                )
            )
        )

    private fun Held.refused(args: JsonObject): String {
        val before = ran.size
        val failure = assertIs<FunctionResult.Failure>(call("calc", args), "$args")
        assertEquals("INVALID_FUNCTION_CALL", failure.code)
        assertEquals(before, ran.size, "the handler must not run for $args")
        return failure.message
    }

    private fun Held.accepted(args: JsonObject) {
        val before = ran.size
        assertEquals(FunctionResult.Value(JsonPrimitive("done")), call("calc", args), "$args")
        assertEquals(before + 1, ran.size, "the handler must run for $args")
    }

    // --- protocol version ---

    @Test
    fun aHeldCatalogOfAnotherProtocolVersionIsRefusedAndTheHandlerDoesNotRun() {
        val held = hold(catalog(calcDeclaration("""{ "type": "object" }"""), version = "v0.9"))

        val message = held.refused(JsonObject(emptyMap()))

        assertEquals(
            "Catalog '$catalogId' protocol version 'v0.9' does not match message protocol version '1.0'.",
            message,
        )
    }

    @Test
    fun aCatalogOfTheMessagesVersionOrOfNoDeclaredVersionRuns() {
        for (version in listOf("1.0", null)) {
            hold(catalog(calcDeclaration("""{ "type": "object" }"""), version = version))
                .accepted(JsonObject(emptyMap()))
        }
    }

    @Test
    fun aHeldCatalogOfThePrefixedVersionIsRefused() {
        // #1567: "v1.0" no longer equals "1.0".
        val held = hold(catalog(calcDeclaration("""{ "type": "object" }"""), version = "v1.0"))

        assertTrue(held.refused(JsonObject(emptyMap())).contains("does not match"))
    }

    @Test
    fun theIdsInTheVersionRefusalAreCutTo64Characters() {
        val longId = "c".repeat(100)
        val longVersion = "9".repeat(100)
        val held =
            hold(
                catalog(
                    calcDeclaration("""{ "type": "object" }"""),
                    id = longId,
                    version = longVersion,
                )
            )

        val failure =
            assertIs<FunctionResult.Failure>(held.call("calc", JsonObject(emptyMap()), longId))

        assertEquals(
            "Catalog '${"c".repeat(64)}\u2026' protocol version '${"9".repeat(64)}\u2026' does not match message protocol version '1.0'.",
            failure.message,
        )
        assertTrue(ran.isEmpty())
    }

    // --- argument kinds ---

    @Test
    fun aTextWhereANumberIsDeclaredIsRefusedWithoutEchoingIt() {
        val message = number().refused(args("amount", JsonPrimitive("invalid_string_amount")))

        assertEquals(
            "Invalid argument 'amount' for function 'calc': expected number, got string.",
            message,
        )
        assertFalse("invalid_string_amount" in message)
    }

    @Test
    fun aNumberAcceptsANumberNumericTextAndNull() {
        val held = number()
        held.accepted(args("amount", JsonPrimitive(5)))
        held.accepted(args("amount", JsonPrimitive("5")))
        held.accepted(args("amount", JsonNull))
    }

    @Test
    fun aNumberRefusesABooleanAnObjectAndALiteralThatIsNoJsonNumber() {
        val held = number()
        held.refused(args("amount", JsonPrimitive(true)))
        held.refused(args("amount", JsonObject(emptyMap())))
        held.refused(args("amount", JsonUnquotedLiteral("+8")))
    }

    @Test
    fun anIntegerRefusesAFractionAndAcceptsWholeNumbers() {
        val held = number("integer")
        assertEquals(
            "Invalid argument 'amount' for function 'calc': expected integer, got number.",
            held.refused(args("amount", JsonPrimitive(1.5))),
        )
        held.accepted(args("amount", JsonPrimitive(2)))
        held.accepted(args("amount", JsonUnquotedLiteral("2.0")))
        held.accepted(args("amount", JsonUnquotedLiteral("1e2")))
    }

    @Test
    fun aStringAcceptsAnyPrimitiveAndRefusesAnObjectAndAnArray() {
        val held = number("string")
        held.accepted(args("amount", JsonPrimitive(7)))
        held.accepted(args("amount", JsonPrimitive(true)))
        held.refused(args("amount", JsonObject(emptyMap())))
        held.refused(args("amount", buildJsonArray {}))
    }

    @Test
    fun anObjectRefusesAStringAndAnArrayRefusesAnObject() {
        number("object").refused(args("amount", JsonPrimitive("x")))
        number("array").refused(args("amount", JsonObject(emptyMap())))
    }

    @Test
    fun aTypeArrayIsCheckedAsAUnion() {
        val held =
            hold(
                catalog(
                    calcDeclaration(
                        """{ "type": "object", "properties": { "amount": { "type": ["string", "null"] } } }"""
                    )
                )
            )
        held.accepted(args("amount", JsonPrimitive("x")))
        held.accepted(args("amount", JsonNull))
        val message = held.refused(args("amount", JsonObject(emptyMap())))
        assertEquals(
            "Invalid argument 'amount' for function 'calc': expected string or null, got object.",
            message,
        )
    }

    @Test
    fun aNestedMismatchIsReportedAtItsPath() {
        val held =
            hold(
                catalog(
                    calcDeclaration(
                        """{ "type": "object", "properties": { "a": { "type": "object", "properties": { "b": { "type": "number" } } } } }"""
                    )
                )
            )
        held.accepted(args("a", args("b", JsonPrimitive(1))))
        val message = held.refused(args("a", args("b", JsonPrimitive("no"))))
        assertTrue("Invalid argument 'a/b' for function 'calc'" in message, message)
    }

    @Test
    fun aMissingRequiredKeyAnUndeclaredKeyAndARefPropertyAllRunTheHandler() {
        val held =
            hold(
                catalog(
                    calcDeclaration(
                        """{ "type": "object", "properties": { "amount": { "type": "number" }, "x": { "${'$'}ref": "#/${'$'}defs/anything" } }, "required": ["amount"] }"""
                    )
                )
            )
        held.accepted(JsonObject(emptyMap()))
        held.accepted(args("unknown", JsonObject(emptyMap())))
        held.accepted(args("x", JsonObject(emptyMap())))
    }

    @Test
    fun aHostThatHoldsNoCatalogDoesNotCheckKinds() {
        val held = hold(validator = null)

        held.accepted(args("amount", JsonPrimitive("invalid_string_amount")))
    }

    // --- shipped functions on a host holding their declaration ---

    private val setCameraDeclaration =
        """"model3d_setCamera": { "allowedCallers": "agentOnly", "returnType": "void",
            "properties": { "@call": { "const": "model3d_setCamera" },
              "args": { "type": "object", "properties": {
                "azimuth": { "type": "number" }, "componentId": { "type": "string" },
                "distance": { "type": "number" }, "elevation": { "type": "number" } },
                "required": ["componentId"], "unevaluatedProperties": false } } }"""

    @Test
    fun theShippedCameraCallsStillRunWhenTheyCarryNumericTextOrTheAliasKey() {
        val received = mutableListOf<Float?>()
        val held =
            hold(
                catalog(setCameraDeclaration),
                FunctionRegistry.default<SurfaceHost>(),
            )
        held.host.registerModel3dController(
            "7",
            object : Model3dCameraController {
                override fun resetCamera() = Unit

                override fun frameContent() = Unit

                override fun setCamera(distance: Float?, azimuth: Float?, elevation: Float?) {
                    received += distance
                }
            },
        )

        val numericText =
            held.call(
                "model3d_setCamera",
                buildJsonObject {
                    put("componentId", 7)
                    put("distance", "5")
                },
            )
        val alias = held.call("model3d_setCamera", args("id", JsonPrimitive("7")))

        assertIs<FunctionResult.Value>(numericText)
        assertIs<FunctionResult.Value>(alias)
        assertEquals(listOf(5f, null), received)
    }

    private val setThemeModeDeclaration =
        """"setThemeMode": { "allowedCallers": "agentOnly", "returnType": "void",
            "properties": { "@call": { "const": "setThemeMode" },
              "args": { "type": "object", "properties": { "mode": { "type": "string" } } } } }"""

    @Test
    fun aLockedHostAnswersARefusedKindWithoutEchoingItAndTheFixedPolicyTextOtherwise() {
        val held =
            hold(
                catalog(setThemeModeDeclaration),
                FunctionRegistry.default<SurfaceHost>(),
                ThemePolicy.HOST_ONLY,
            )

        val refused =
            assertIs<FunctionResult.Failure>(
                held.call(
                    "setThemeMode",
                    args("mode", buildJsonObject { put("secret_marker", "x") }),
                )
            )
        val policy =
            assertIs<FunctionResult.Failure>(
                held.call("setThemeMode", args("mode", JsonPrimitive(5)))
            )

        assertEquals(
            "Invalid argument 'mode' for function 'setThemeMode': expected string, got object.",
            refused.message,
        )
        assertFalse("secret_marker" in refused.message)
        assertEquals(
            "An error occurred during function execution. Theme changes are disabled by the host's themePolicy (HOST_ONLY)",
            policy.message,
        )
    }
}
