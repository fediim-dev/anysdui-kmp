package dev.fediim.anysdui.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Validates deserialization, serialization round-trip, version checks, and error paths of
 * [A2uiMessage].
 */
class A2uiMessageTest {

    private val json = A2uiPrettyJson

    private fun assertRoundTrip(jsonStr: String) {
        val parsed = json.decodeFromString<A2uiMessage>(jsonStr)
        val serializedStr = json.encodeToString(A2uiMessageSerializer, parsed)

        val originalElement = json.parseToJsonElement(jsonStr)
        val serializedElement = json.parseToJsonElement(serializedStr)

        assertEquals(
            originalElement,
            serializedElement,
            "Serialized JSON should be semantically equivalent to original",
        )
    }

    private fun assertRoundTripList(jsonStr: String) {
        val parsed = json.decodeFromString<List<A2uiMessage>>(jsonStr)
        val serializedStr =
            json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(A2uiMessageSerializer),
                parsed,
            )

        val originalElement = json.parseToJsonElement(jsonStr)
        val serializedElement = json.parseToJsonElement(serializedStr)

        assertEquals(
            originalElement,
            serializedElement,
            "Serialized JSON array should be semantically equivalent to original",
        )
    }

    @Test
    fun testHelloFixtureRoundTrip() {
        assertRoundTrip(Fixtures.hello)
        val parsed = json.decodeFromString<A2uiMessage>(Fixtures.hello)
        assertIs<CreateSurface>(parsed)
        assertEquals("surf_hello", parsed.surfaceId)
        assertEquals("urn:anysdui:compose-material3:1.12.0-alpha03", parsed.catalogId)
        assertEquals(1, parsed.components?.size)
        assertEquals("DsText", parsed.components?.first()?.get("component")?.jsonPrimitive?.content)
    }

    @Test
    fun testProfileCardFixtureRoundTrip() {
        assertRoundTrip(Fixtures.profileCard)
        val parsed = json.decodeFromString<A2uiMessage>(Fixtures.profileCard)
        assertIs<CreateSurface>(parsed)
        assertEquals("surf_profile", parsed.surfaceId)
        assertEquals(7, parsed.components?.size)
    }

    @Test
    fun testCounterUpdateFixtureRoundTrip() {
        assertRoundTrip(Fixtures.counterUpdate)
        val parsed = json.decodeFromString<A2uiMessage>(Fixtures.counterUpdate)
        assertIs<UpdateDataModel>(parsed)
        assertEquals("surf_profile", parsed.surfaceId)
        assertEquals("/counter/value", parsed.path)
        assertEquals(1, parsed.value.jsonPrimitive.int)
    }

    @Test
    fun testSurfaceErrorRoundTrips() {
        assertRoundTrip(Fixtures.surfaceError)
        val parsed = json.decodeFromString<A2uiMessage>(Fixtures.surfaceError)
        assertIs<A2uiError.Surface>(parsed)
        assertEquals("surf_profile", parsed.surfaceId)
    }

    @Test
    fun testValidationErrorRoundTripsWithItsPath() {
        assertRoundTrip(Fixtures.validationError)
        val parsed = json.decodeFromString<A2uiMessage>(Fixtures.validationError)
        assertIs<A2uiError.Validation>(parsed)
        assertEquals("/components/0/text", parsed.path)
        assertEquals(A2uiError.VALIDATION_FAILED, parsed.code)
    }

    @Test
    fun testErrorRejectsSurfaceIdAndFunctionCallIdTogether() {
        // The spec makes these mutually exclusive; the model makes the pair unconstructible, so the
        // decoder is the only place the combination can still arrive.
        val malformed =
            """
            {"version":"1.0","error":{"code":"BOOM","message":"x","surfaceId":"s1","functionCallId":"fc1"}}
            """
                .trimIndent()
        assertFailsWith<SerializationException> { json.decodeFromString<A2uiMessage>(malformed) }
    }

    @Test
    fun testErrorRejectsNeitherSurfaceIdNorFunctionCallId() {
        val malformed =
            """
            {"version":"1.0","error":{"code":"BOOM","message":"x"}}
            """
                .trimIndent()
        assertFailsWith<SerializationException> { json.decodeFromString<A2uiMessage>(malformed) }
    }

    @Test
    fun testDataModelDeleteFixtureRoundTrip() {
        assertRoundTrip(Fixtures.dataModelDelete)
        val parsed = json.decodeFromString<A2uiMessage>(Fixtures.dataModelDelete)
        assertIs<UpdateDataModel>(parsed)
        assertEquals("/user/email", parsed.path)
        assertIs<JsonNull>(
            parsed.value,
            "A null value is the A2UI delete sentinel, not an absent field",
        )
    }

    @Test
    fun testDataModelRootReplaceDefaultsToRootPath() {
        val parsed = json.decodeFromString<A2uiMessage>(Fixtures.dataModelRootReplace)
        assertIs<UpdateDataModel>(parsed)
        assertEquals(
            UpdateDataModel.ROOT_PATH,
            parsed.path,
            "An omitted path must default to the root pointer",
        )
    }

    @Test
    fun testButtonActionFixtureRoundTrip() {
        assertRoundTrip(Fixtures.buttonAction)
        val parsed = json.decodeFromString<A2uiMessage>(Fixtures.buttonAction)
        assertIs<Action>(parsed)
        assertEquals("increment", parsed.name)
        assertEquals("btn_increment", parsed.sourceComponentId)
    }

    @Test
    fun testFormActionResponseFixtureRoundTrip() {
        assertRoundTripList(Fixtures.formActionResponse)
        val parsed = json.decodeFromString<List<A2uiMessage>>(Fixtures.formActionResponse)
        assertEquals(2, parsed.size)
        assertIs<Action>(parsed[0])
        assertEquals("/form/status", assertIs<UpdateDataModel>(parsed[1]).path)
    }

    @Test
    fun testUnknownTopLevelKeyThrowsTypedError() {
        val unknownJson =
            """
            {
              "version": "1.0",
              "unsupportedEnvelopeType": {
                "someField": "value"
              }
            }
            """
                .trimIndent()

        assertFailsWith<SerializationException> {
            json.decodeFromString<A2uiMessage>(unknownJson)
        }
    }

    @Test
    fun testUnsupportedVersionThrowsTypedError() {
        val badVersionJson =
            """
            {
              "version": "v2.0",
              "createSurface": {
                "surfaceId": "surf_hello",
                "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03"
              }
            }
            """
                .trimIndent()

        assertFailsWith<SerializationException> {
            json.decodeFromString<A2uiMessage>(badVersionJson)
        }
    }

    @Test
    fun testMissingVersionThrowsTypedError() {
        val missingVersionJson =
            """
            {
              "createSurface": {
                "surfaceId": "surf_hello",
                "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03"
              }
            }
            """
                .trimIndent()

        assertFailsWith<SerializationException> {
            json.decodeFromString<A2uiMessage>(missingVersionJson)
        }
    }

    @Test
    fun testCreateSurfaceWithNullDataModelAndNullComponentsSerializesWithoutKeys() {
        val message =
            CreateSurface(
                surfaceId = "surf_empty",
                catalogId = "urn:anysdui:catalog:1.0.0",
                sendDataModel = false,
                components = null,
                dataModel = null,
            )
        val serialized = A2uiJson.encodeToString(A2uiMessageSerializer, message)
        val jsonElement = A2uiJson.parseToJsonElement(serialized).jsonObject
        val createSurface =
            jsonElement["createSurface"]?.jsonObject
                ?: kotlin.test.fail("Expected createSurface object")

        assertEquals("surf_empty", createSurface["surfaceId"]?.jsonPrimitive?.content)
        assertEquals(
            "urn:anysdui:catalog:1.0.0",
            createSurface["catalogId"]?.jsonPrimitive?.content,
        )
        assertEquals(false, createSurface["sendDataModel"]?.jsonPrimitive?.content?.toBoolean())
        assertNull(createSurface["components"], "components must be omitted when null/empty")
        assertNull(createSurface["dataModel"], "dataModel must be omitted when null")
    }

    @Test
    fun testFunctionCallErrorRoundTrip() {
        val jsonStr =
            """
            {
              "version": "1.0",
              "error": {
                "code": "INVALID_FUNCTION_CALL",
                "message": "Function 'formatString' is not callable from agent",
                "functionCallId": "fc_1"
              }
            }
            """
                .trimIndent()
        assertRoundTrip(jsonStr)

        val parsed = json.decodeFromString<A2uiMessage>(jsonStr)
        assertIs<A2uiError.FunctionCall>(parsed)
        assertEquals("INVALID_FUNCTION_CALL", parsed.code)
        assertEquals("fc_1", parsed.functionCallId)
    }

    // --- #335: the theme rides createSurface.metadata.extensions.anysdui_theme ---

    private val createSurfaceWithTheme =
        """
        {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"urn:x","sendDataModel":false,"metadata":{"extensions":{"anysdui_theme":{"schemaVersion":1,"mode":"dark"}}}}}
        """
            .trimIndent()

    @Test
    fun testCreateSurfaceCarriesThemeInMetadataExtensions() {
        val parsed =
            assertIs<CreateSurface>(json.decodeFromString<A2uiMessage>(createSurfaceWithTheme))
        assertEquals(
            "dark",
            parsed.metadata
                ?.extensions
                ?.get(CreateSurface.ANYSDUI_THEME)
                ?.jsonObject
                ?.get("mode")
                ?.jsonPrimitive
                ?.content,
        )
        assertRoundTrip(createSurfaceWithTheme)
    }

    @Test
    fun testRemovedSurfacePropertiesKeyIsRejected() {
        assertRejected(
            """{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"urn:x","surfaceProperties":{"theme":{"mode":"dark"}}}}""",
            "surfaceProperties",
        )
    }

    @Test
    fun testCreateSurfaceOmitsMetadataWhenAbsent() {
        val withoutMetadata =
            """
            {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"urn:x","sendDataModel":false}}
            """
                .trimIndent()
        val parsed = assertIs<CreateSurface>(json.decodeFromString<A2uiMessage>(withoutMetadata))
        assertNull(parsed.metadata)
        // explicitNulls = false, so the key must not reappear on encode.
        assertRoundTrip(withoutMetadata)
    }

    @Test
    fun testCreateSurfaceStillRejectsAnUnrelatedUnknownKey() {
        val malformed =
            """
            {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"urn:x","notAField":true}}
            """
                .trimIndent()
        assertFailsWith<SerializationException> { json.decodeFromString<A2uiMessage>(malformed) }
    }

    // --- #332: v1.0 envelope ---

    private fun decode(jsonStr: String): A2uiMessage = json.decodeFromString<A2uiMessage>(jsonStr)

    private fun encodeToObject(message: A2uiMessage) =
        json.parseToJsonElement(json.encodeToString(A2uiMessageSerializer, message)).jsonObject

    private fun assertRejected(jsonStr: String, expectedText: String) {
        val error = assertFailsWith<SerializationException> { decode(jsonStr) }
        assertTrue(
            error.message.orEmpty().contains(expectedText),
            "expected the error to mention '$expectedText', got: ${error.message}",
        )
    }

    @Test
    fun testCreateSurfaceWithoutCatalogIdDecodesAndOmitsItOnEncode() {
        val parsed =
            assertIs<CreateSurface>(
                decode("""{"version":"1.0","createSurface":{"surfaceId":"s1"}}""")
            )
        assertNull(parsed.catalogId)
        assertNull(
            encodeToObject(parsed)["createSurface"]?.jsonObject?.get("catalogId"),
            "a null catalogId must be omitted",
        )
    }

    // Decoding does not judge the keys: `a2ui:experimental` is no identifier, and SurfaceHost
    // refuses it.
    /**
     * `createSurface.metadata.extensions` is carried verbatim. A2UI v1.0 `a2ui_protocol.md`
     * §Capabilities and metadata › Extensions › Wire Containers (ba4c47ba)
     */
    @Test
    fun testCreateSurfaceMetadataExtensionsRoundTripVerbatim() {
        val payload =
            """
            {"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"urn:x","sendDataModel":false,"metadata":{"extensions":{"a2ui:experimental":{"streaming":true},"vendor_flag":1}}}}
            """
                .trimIndent()
        val parsed = assertIs<CreateSurface>(decode(payload))
        assertEquals(
            json
                .parseToJsonElement("""{"a2ui:experimental":{"streaming":true},"vendor_flag":1}""")
                .jsonObject,
            parsed.metadata?.extensions,
        )
        assertRoundTrip(payload)
    }

    @Test
    fun testCreateSurfaceMetadataRejectsUnknownKey() {
        assertFailsWith<SerializationException> {
            decode(
                """{"version":"1.0","createSurface":{"surfaceId":"s1","metadata":{"notExtensions":{}}}}"""
            )
        }
    }

    @Test
    fun testCallRendererFunctionRoundTrip() {
        assertRoundTrip(Fixtures.callRendererFunction)
        val parsed = assertIs<CallRendererFunction>(decode(Fixtures.callRendererFunction))
        assertEquals("fc_1", parsed.functionCallId)
        assertEquals(
            FunctionInvocation(
                call = "setThemeMode",
                catalogId = "urn:anysdui:compose-material3:1.12.0-alpha03",
                args = json.parseToJsonElement("""{"mode":"dark"}""").jsonObject,
            ),
            parsed.callFunction,
        )
    }

    @Test
    fun testCallRendererFunctionOmitsEmptyArgs() {
        val message =
            CallRendererFunction(
                "fc_2",
                FunctionInvocation(call = "resetView", catalogId = "urn:x"),
            )
        val body =
            encodeToObject(message)["callRendererFunction"]
                ?.jsonObject
                ?.get("callFunction")
                ?.jsonObject
        assertEquals(setOf("@call", "catalogId"), body?.keys)
    }

    @Test
    fun testCallRendererFunctionRejectsBareCallKeyAndWritesAtCall() {
        assertRejected(
            """{"version":"1.0","callRendererFunction":{"functionCallId":"fc_1","callFunction":{"call":"setThemeMode","catalogId":"urn:x"}}}""",
            "call",
        )
        val body =
            encodeToObject(
                    CallRendererFunction(
                        "fc_1",
                        FunctionInvocation(call = "setThemeMode", catalogId = "urn:x"),
                    )
                )["callRendererFunction"]
                ?.jsonObject
                ?.get("callFunction")
                ?.jsonObject
        assertEquals("setThemeMode", body?.get("@call")?.jsonPrimitive?.content)
        assertNull(body?.get("call"))
    }

    @Test
    fun testCallRendererFunctionWithoutCallFunctionIsRejectedNamingIt() {
        assertRejected(
            """{"version":"1.0","callRendererFunction":{"functionCallId":"call-109"}}""",
            "callFunction",
        )
    }

    @Test
    fun testCallRendererFunctionRequiresCatalogId() {
        assertRejected(
            """{"version":"1.0","callRendererFunction":{"functionCallId":"fc_1","callFunction":{"@call":"setThemeMode"}}}""",
            "catalogId",
        )
        assertFailsWith<IllegalArgumentException> {
            CallRendererFunction("fc_1", FunctionInvocation(call = "setThemeMode"))
        }
    }

    @Test
    fun testCallRendererFunctionSurfaceIdRoundTripsAndIsOptional() {
        val withSurface =
            """{"version":"1.0","callRendererFunction":{"functionCallId":"fc_1","surfaceId":"s1","callFunction":{"@call":"setThemeMode","catalogId":"urn:x"}}}"""
        assertRoundTrip(withSurface)
        assertEquals("s1", assertIs<CallRendererFunction>(decode(withSurface)).surfaceId)
        val without =
            CallRendererFunction(
                "fc_1",
                FunctionInvocation(call = "setThemeMode", catalogId = "urn:x"),
            )
        assertNull(without.surfaceId)
        assertNull(encodeToObject(without)["callRendererFunction"]?.jsonObject?.get("surfaceId"))
    }

    @Test
    fun testCallRendererFunctionRejectsNonStringSurfaceId() {
        assertRejected(
            """{"version":"1.0","callRendererFunction":{"functionCallId":"fc_1","surfaceId":7,"callFunction":{"@call":"setThemeMode","catalogId":"urn:x"}}}""",
            "surfaceId",
        )
    }

    @Test
    fun testAgentFunctionResponseValueRoundTrip() {
        val payload =
            """{"version":"1.0","agentFunctionResponse":{"functionCallId":"afc_1","value":{"inStock":12}}}"""
        assertRoundTrip(payload)
        val parsed = assertIs<AgentFunctionResponse>(decode(payload))
        assertEquals("afc_1", parsed.functionCallId)
        assertEquals(
            FunctionResult.Value(json.parseToJsonElement("""{"inStock":12}""")),
            parsed.result,
        )
    }

    @Test
    fun testAgentFunctionResponseErrorRoundTrip() {
        assertRoundTrip(Fixtures.agentFunctionResponseError)
        val parsed = assertIs<AgentFunctionResponse>(decode(Fixtures.agentFunctionResponseError))
        assertEquals(
            FunctionResult.Failure(
                A2uiError.INVALID_FUNCTION_CALL,
                "Function not found: queryInventory",
            ),
            parsed.result,
        )
    }

    @Test
    fun testFunctionResponseRejectsBothValueAndError() {
        assertRejected(
            """{"version":"1.0","rendererFunctionResponse":{"functionCallId":"fc_1","value":1,"error":{"code":"X","message":"y"}}}""",
            "exactly one of 'value' or 'error'",
        )
    }

    @Test
    fun testFunctionResponseRejectsNeitherValueNorError() {
        assertRejected(
            """{"version":"1.0","agentFunctionResponse":{"functionCallId":"fc_1"}}""",
            "exactly one of 'value' or 'error'",
        )
    }

    @Test
    fun testFunctionResponseErrorMustHoldExactlyCodeAndMessage() {
        assertFailsWith<SerializationException> {
            decode(
                """{"version":"1.0","agentFunctionResponse":{"functionCallId":"fc_1","error":{"code":"X","message":"y","details":[]}}}"""
            )
        }
        assertFailsWith<SerializationException> {
            decode(
                """{"version":"1.0","agentFunctionResponse":{"functionCallId":"fc_1","error":{"code":"X"}}}"""
            )
        }
    }

    @Test
    fun testCallAgentFunctionRoundTrip() {
        assertRoundTrip(Fixtures.callAgentFunction)
        val parsed = assertIs<CallAgentFunction>(decode(Fixtures.callAgentFunction))
        assertEquals("surf_profile", parsed.surfaceId)
        assertEquals("afc_1", parsed.functionCallId)
        assertEquals("queryInventory", parsed.callFunction.call)
        assertNull(parsed.callFunction.catalogId, "catalogId is optional on callAgentFunction")
    }

    /**
     * A failed renderer function call goes out as `rendererFunctionResponse.error`, never as a
     * `functionResponse`.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-to-agent event messages › `rendererFunctionResponse`
     *   (ba4c47ba)
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-to-agent event messages › `error` (ba4c47ba)
     */
    @Test
    fun testRendererFunctionResponseFailureRoundTrips() {
        val message =
            RendererFunctionResponse(
                "fc_1",
                FunctionResult.Failure(A2uiError.INVALID_FUNCTION_CALL, "no"),
            )
        val encoded = encodeToObject(message)
        assertNull(encoded["functionResponse"])
        assertEquals(
            A2uiError.INVALID_FUNCTION_CALL,
            encoded["rendererFunctionResponse"]
                ?.jsonObject
                ?.get("error")
                ?.jsonObject
                ?.get("code")
                ?.jsonPrimitive
                ?.content,
        )
        assertEquals(message, decode(json.encodeToString(A2uiMessageSerializer, message)))
    }

    /**
     * A2UI v1.0 `a2ui_protocol.md` §Renderer-to-agent event messages › `rendererFunctionResponse`
     * (ba4c47ba)
     */
    @Test
    fun testRendererFunctionResponseKeepsExplicitNullValue() {
        val message = RendererFunctionResponse("call-106", FunctionResult.Value(JsonNull))
        val body = encodeToObject(message)["rendererFunctionResponse"]?.jsonObject
        assertEquals(
            JsonNull,
            body?.get("value"),
            "a null result must be sent as an explicit \"value\": null",
        )
        assertRoundTrip(Fixtures.rendererFunctionResponse)
        assertEquals(message, decode(json.encodeToString(A2uiMessageSerializer, message)))
    }

    /**
     * `userMessage` is carried in the outbound `action` and omitted when null.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Component model › Defining actions › Agent actions (ba4c47ba)
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-to-agent event messages › `action` (ba4c47ba)
     */
    @Test
    fun testActionUserMessageRoundTripsAndIsOmittedWhenNull() {
        val withMessage =
            Action(
                name = "submit",
                surfaceId = "s1",
                sourceComponentId = "btn",
                timestamp = "2026-09-30T00:00:00Z",
                userMessage = "Submitted the form",
            )
        val encoded = encodeToObject(withMessage)["action"]?.jsonObject
        assertEquals("Submitted the form", encoded?.get("userMessage")?.jsonPrimitive?.content)
        assertEquals(withMessage, decode(json.encodeToString(A2uiMessageSerializer, withMessage)))

        val withoutMessage = withMessage.copy(userMessage = null)
        assertNull(encodeToObject(withoutMessage)["action"]?.jsonObject?.get("userMessage"))
    }

    /**
     * `action.metadata.extensions` is carried verbatim.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-to-agent event messages › `action` (ba4c47ba)
     * - A2UI v1.0 `a2ui_protocol.md` §Capabilities and metadata › Extensions › Wire Containers
     *   (ba4c47ba)
     */
    @Test
    fun testActionMetadataExtensionsRoundTrip() {
        val extensions = json.parseToJsonElement("""{"a2ui_trace":{"id":"t1"}}""").jsonObject
        val action =
            Action(
                name = "submit",
                surfaceId = "s1",
                sourceComponentId = "btn",
                timestamp = "2026-09-30T00:00:00Z",
                metadata = A2uiMetadata(extensions),
            )
        val encoded = encodeToObject(action)["action"]?.jsonObject
        assertEquals(
            extensions,
            encoded?.get("metadata")?.jsonObject?.get("extensions")?.jsonObject,
        )
        assertEquals(action, decode(json.encodeToString(A2uiMessageSerializer, action)))
    }

    @Test
    fun testErrorRejectsFunctionCallIdWithPath() {
        assertRejected(
            """{"version":"1.0","error":{"code":"BOOM","message":"x","functionCallId":"fc1","path":"/a"}}""",
            "'path'",
        )
    }

    @Test
    fun testValidationDetailCodeIsNeverEncoded() {
        val error =
            A2uiError.Validation(
                "Bad",
                "s1",
                "/components/0/id",
                detailCode = A2uiError.INVALID_VALUE,
            )

        val encoded = json.encodeToJsonElement(A2uiMessageSerializer, error).jsonObject
        assertEquals(
            setOf("code", "message", "surfaceId", "path"),
            encoded.getValue("error").jsonObject.keys,
        )
        val decoded =
            assertIs<A2uiError.Validation>(
                json.decodeFromJsonElement(A2uiMessageSerializer, encoded)
            )
        assertNull(decoded.detailCode)
        assertEquals(error.copy(detailCode = null), decoded)
    }

    @Test
    fun testMissingVersionAndMistypedSurfaceIdThrowWithPathAndDetailCode() {
        val missing =
            assertFailsWith<A2uiDecodeException> {
                json.decodeFromString(
                    A2uiMessageSerializer,
                    """{"createSurface":{"surfaceId":"s1","catalogId":"basic"}}""",
                )
            }
        assertEquals("/version" to A2uiError.MISSING_FIELD, missing.path to missing.detailCode)
        assertEquals("Missing required version field", missing.message)

        val mistyped =
            assertFailsWith<A2uiDecodeException> {
                json.decodeFromString(
                    A2uiMessageSerializer,
                    """{"version":"1.0","createSurface":{"surfaceId":123,"catalogId":"basic"}}""",
                )
            }
        assertEquals(
            "/createSurface/surfaceId" to A2uiError.TYPE_MISMATCH,
            mistyped.path to mistyped.detailCode,
        )
        assertEquals("surfaceId must be a string, got 123", mistyped.message)
    }

    @Test
    fun testFunctionCallErrorRejectsValidationFailedCode() {
        assertFailsWith<IllegalArgumentException> {
            A2uiError.FunctionCall(A2uiError.VALIDATION_FAILED, "x", "fc_1")
        }
    }

    @Test
    fun testCompositionCodesRoundTripAsValidation() {
        for (code in listOf(A2uiError.UNALLOWED_PARENT, A2uiError.UNALLOWED_CHILD)) {
            val wire =
                """{"version":"1.0","error":{"code":"$code","message":"m","surfaceId":"s1","path":"/components/1"}}"""
            val parsed = decode(wire)
            assertEquals(A2uiError.Validation("m", "s1", "/components/1", code), parsed)
            assertEquals(
                code,
                encodeToObject(parsed)["error"]?.jsonObject?.get("code")?.jsonPrimitive?.content,
            )
        }
    }

    @Test
    fun testValidationRejectsANonValidationCode() {
        assertFailsWith<IllegalArgumentException> {
            A2uiError.Validation("m", "s1", "/components/0", code = "X")
        }
    }

    @Test
    fun testSurfaceAndFunctionCallErrorsRejectCompositionCodes() {
        assertFailsWith<IllegalArgumentException> {
            A2uiError.Surface(A2uiError.UNALLOWED_PARENT, "m", "s1")
        }
        assertFailsWith<IllegalArgumentException> {
            A2uiError.FunctionCall(A2uiError.UNALLOWED_CHILD, "m", "fc_1")
        }
    }

    @Test
    fun testCompositionCodeWithoutPathIsRejected() {
        assertRejected(
            """{"version":"1.0","error":{"code":"UNALLOWED_PARENT","message":"m","surfaceId":"s1"}}""",
            "UNALLOWED_PARENT requires 'path'",
        )
    }

    @Test
    fun testMissingVersionIsRejected() {
        assertRejected(
            """{"createSurface":{"surfaceId":"s1","catalogId":"basic"}}""",
            "Missing required version field",
        )
    }

    @Test
    fun testUnsupportedVersionIsRejected() {
        assertRejected(
            """{"version":"v99.0","createSurface":{"surfaceId":"s1"}}""",
            "Unsupported protocol version 'v99.0'",
        )
    }

    @Test
    fun testMultiplePayloadKeysAreRejected() {
        assertRejected(
            """{"version":"1.0","createSurface":{"surfaceId":"s1"},"deleteSurface":{"surfaceId":"s1"}}""",
            "Message contains multiple conflicting update actions",
        )
    }

    @Test
    fun testUnknownPayloadKeyIsRejectedAsUnsupportedAction() {
        assertRejected(
            """{"version":"1.0","beginRendering":{"surfaceId":"s1","catalogId":"c"}}""",
            "action 'beginRendering' is not supported in protocol version 1.0",
        )
    }

    @Test
    fun testNonStringSurfaceIdIsRejected() {
        assertRejected(
            """{"version":"1.0","createSurface":{"surfaceId":12345,"catalogId":"c"}}""",
            "surfaceId must be a string",
        )
        assertRejected(
            """{"version":"1.0","deleteSurface":{"surfaceId":true}}""",
            "surfaceId must be a string",
        )
    }

    // --- #332: July-draft keys are rejected, never dropped ---

    @Test
    fun testRemovedActionResponseKeyIsRejected() {
        assertRejected(
            """{"version":"1.0","actionResponse":{"value":{"success":true}}}""",
            "action 'actionResponse' is not supported in protocol version 1.0",
        )
    }

    @Test
    fun testRemovedCallFunctionKeyIsRejected() {
        assertRejected(
            """{"version":"1.0","functionCallId":"fc_1","callFunction":{"@call":"openUrl","args":{"url":"https://example.com"}}}""",
            "action 'callFunction' is not supported in protocol version 1.0",
        )
    }

    /**
     * `functionResponse` is not an A2UI v1.0 key; the answer is `rendererFunctionResponse`.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-to-agent event messages › `rendererFunctionResponse`
     *   (ba4c47ba)
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-to-agent event messages › `error` (ba4c47ba)
     */
    @Test
    fun testRemovedFunctionResponseKeyIsRejected() {
        assertRejected(
            """{"version":"1.0","functionResponse":{"functionCallId":"fc_1","call":"openUrl","value":true}}""",
            "action 'functionResponse' is not supported in protocol version 1.0",
        )
    }

    @Test
    fun testRemovedActionIdSiblingIsRejected() {
        assertRejected(
            """{"version":"1.0","actionId":"act_1","updateDataModel":{"surfaceId":"s1","path":"/a","value":1}}""",
            "actionId",
        )
    }

    @Test
    fun testRemovedWantResponseSiblingIsRejected() {
        assertRejected(
            """{"version":"1.0","wantResponse":true,"callRendererFunction":{"functionCallId":"fc_1","callFunction":{"@call":"setThemeMode","catalogId":"urn:x"}}}""",
            "wantResponse",
        )
    }

    @Test
    fun testActionBodyWantResponseIsRejected() {
        assertRejected(
            """{"version":"1.0","action":{"name":"submit","surfaceId":"s1","sourceComponentId":"btn","timestamp":"2026-09-30T00:00:00Z","context":{},"wantResponse":true}}""",
            "wantResponse",
        )
    }

    @Test
    fun testActionBodyActionIdIsRejected() {
        assertRejected(
            """{"version":"1.0","action":{"name":"submit","surfaceId":"s1","sourceComponentId":"btn","timestamp":"2026-09-30T00:00:00Z","context":{},"actionId":"act_1"}}""",
            "actionId",
        )
    }

    /**
     * DoD 4: one instance of every [A2uiMessage] subtype; the `when` fails to compile when a
     * subtype is added.
     */
    @Test
    fun testNoEncodedMessageCarriesRemovedKeys() {
        val invocation =
            FunctionInvocation(
                call = "setThemeMode",
                catalogId = "urn:x",
                args = buildJsonObject { put("mode", "dark") },
            )
        val messages: List<A2uiMessage> =
            listOf(
                CreateSurface(
                    "s1",
                    "urn:x",
                    components =
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("component", "Text")
                            }
                        ),
                ),
                UpdateComponents(
                    "s1",
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Text")
                        }
                    ),
                ),
                UpdateDataModel("s1", "/a", JsonPrimitive(1)),
                DeleteSurface("s1"),
                Action("submit", "s1", "btn", "2026-09-30T00:00:00Z", userMessage = "Submitted"),
                CallRendererFunction("fc_1", invocation),
                AgentFunctionResponse("fc_2", FunctionResult.Value(JsonPrimitive("ok"))),
                CallAgentFunction("s1", "fc_3", invocation),
                RendererFunctionResponse(
                    "fc_1",
                    FunctionResult.Failure(A2uiError.INVALID_FUNCTION_CALL, "no"),
                ),
                A2uiError.Surface("MALFORMED_FRAME", "bad", "s1"),
                A2uiError.Validation("bad", "s1", "/components/0"),
                A2uiError.FunctionCall("MALFORMED_FRAME", "bad", "fc_4"),
            )
        val covered =
            messages
                .map {
                    when (it) {
                        is CreateSurface -> "createSurface"
                        is UpdateComponents -> "updateComponents"
                        is UpdateDataModel -> "updateDataModel"
                        is DeleteSurface -> "deleteSurface"
                        is Action -> "action"
                        is CallRendererFunction -> "callRendererFunction"
                        is AgentFunctionResponse -> "agentFunctionResponse"
                        is CallAgentFunction -> "callAgentFunction"
                        is RendererFunctionResponse -> "rendererFunctionResponse"
                        is A2uiError.Surface -> "error.surface"
                        is A2uiError.Validation -> "error.validation"
                        is A2uiError.FunctionCall -> "error.functionCall"
                    }
                }
                .toSet()
        assertEquals(12, covered.size, "every subtype needs an instance")

        val removedAnywhere =
            setOf("actionResponse", "functionResponse", "wantResponse", "actionId")
        fun keysOf(element: kotlinx.serialization.json.JsonElement): List<String> =
            when (element) {
                is kotlinx.serialization.json.JsonObject ->
                    element.keys.toList() + element.values.flatMap { keysOf(it) }
                is kotlinx.serialization.json.JsonArray -> element.flatMap { keysOf(it) }
                else -> emptyList()
            }
        for (message in messages) {
            val encoded = encodeToObject(message)
            assertNull(encoded["callFunction"], "no top-level callFunction in $encoded")
            val hits = keysOf(encoded).filter { it in removedAnywhere }
            assertTrue(hits.isEmpty(), "removed keys $hits in $encoded")
        }
    }

    /**
     * #423: a decode error repeats the JSON type or a bounded part of what the sender wrote, never
     * the whole value.
     */
    @Test
    fun testDecodeErrorsBoundWhatTheyRepeat() {
        fun error(frame: String): String =
            assertFailsWith<kotlinx.serialization.SerializationException> {
                    json.decodeFromString<A2uiMessage>(frame)
                }
                .message
                .orEmpty()
        val big = "x".repeat(100_000)

        val surfaceId = error("""{"version":"1.0","deleteSurface":{"surfaceId":["$big"]}}""")
        assertEquals("surfaceId must be a string, got an array", surfaceId)
        assertTrue(surfaceId.length < 200)
        // Built by hand: kotlinx's own parser recurses and overflows at this depth, before the
        // serializer is reached.
        var nested: JsonElement = JsonArray(emptyList())
        repeat(50_000) { nested = JsonArray(listOf(nested)) }
        val deep =
            assertFailsWith<kotlinx.serialization.SerializationException> {
                json.decodeFromJsonElement<A2uiMessage>(
                    buildJsonObject {
                        put("version", "1.0")
                        put("deleteSurface", buildJsonObject { put("surfaceId", nested) })
                    }
                )
            }
        assertEquals("surfaceId must be a string, got an array", deep.message)
        assertEquals(
            "surfaceId must be a string, got 7",
            error("""{"version":"1.0","deleteSurface":{"surfaceId":7}}"""),
        )
        assertEquals(
            "surfaceId must be a string, got null",
            error("""{"version":"1.0","deleteSurface":{"surfaceId":null}}"""),
        )

        assertEquals(
            "Unsupported protocol version 'an array'",
            error("""{"version":["$big"],"deleteSurface":{"surfaceId":"s"}}"""),
        )
        val version = error("""{"version":"$big","deleteSurface":{"surfaceId":"s"}}""")
        assertEquals(
            "Unsupported protocol version '${"x".repeat(64)}…'. Only '1.0' is supported.",
            version,
        )
        assertEquals(
            "Unsupported protocol version 'v0.9'. Only '1.0' is supported.",
            error("""{"version":"v0.9","deleteSurface":{"surfaceId":"s"}}"""),
        )

        assertEquals(
            "action '${"x".repeat(64)}…' is not supported in protocol version 1.0",
            error("""{"version":"1.0","$big":{}}"""),
        )

        val manyKeys = (0 until 1_000).joinToString(",") { "\"k$it\":1" }
        val topLevel = error("""{"version":"1.0","deleteSurface":{"surfaceId":"s"},$manyKeys}""")
        assertEquals(
            "A2UI 'deleteSurface' envelope carries unexpected top-level keys: [k0, k1, k2, k3, k4, k5, k6, k7, and 992 more]",
            topLevel,
        )
        assertEquals(
            "A2UI 'deleteSurface' envelope carries unexpected top-level keys: [${"x".repeat(64)}…, line\uFFFDbreak]",
            error(
                """{"version":"1.0","deleteSurface":{"surfaceId":"s"},"$big":1,"line\nbreak":2}"""
            ),
        )

        val longKeys = (0 until 1_000).joinToString(",") { "\"${"k".repeat(1_000)}$it\":1" }
        val worst = error("""{"version":"1.0","deleteSurface":{"surfaceId":"s"},$longKeys}""")
        assertTrue(worst.length < 700, "1,000 keys of 1,000 characters: ${worst.length} characters")

        val inner =
            error(
                """{"version":"1.0","callRendererFunction":{"functionCallId":"c","callFunction":{"@call":"f","catalogId":"u"},$manyKeys}}"""
            )
        assertEquals(
            "callRendererFunction carries unexpected keys: [k0, k1, k2, k3, k4, k5, k6, k7, and 992 more]",
            inner,
        )
    }

    // ---- #423 part 3 (T21) ----

    private fun hasUnpairedSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) i += 2
            else if (c.isSurrogate()) return true else i++
        }
        return false
    }

    @Test
    fun testEchoedReplacesFormatCharactersTagsAndLoneSurrogatesAndCutsPairSafe() {
        val head =
            "\uDC00" +
                "\u202E\u200B\u200D\uFEFF" +
                "\uDB40\uDC41" +
                "\uD83D\uDE00" +
                "x".repeat(21) +
                "\uD800" +
                "y".repeat(9)
        val cut = echoed(head + "z".repeat(99_960))
        assertTrue(cut.length <= 65, "${cut.length} characters")
        assertTrue(cut.none { it.category == CharCategory.FORMAT }, cut)
        assertTrue(!hasUnpairedSurrogate(cut), cut)
        assertTrue("\uD83D\uDE00" in cut)
        assertEquals("abcdefghi\uFFFD", echoed("abcdefghi\uD800"))
        assertEquals("\uFFFDbcdefghij", echoed("\uDC00bcdefghij"))
        assertEquals("a".repeat(63) + "\u2026", echoed("a".repeat(63) + "\uD83D\uDE00tail"))
        assertEquals("x".repeat(256) + "\u2026", echoed("x".repeat(300), 256))
    }

    @Test
    fun testALibraryBodyErrorIsRethrownBoundedAndWithoutItsCause() {
        val key = "k".repeat(100_000)
        val error =
            assertFailsWith<SerializationException> {
                A2uiJson.decodeFromString<A2uiMessage>(
                    """{"version":"1.0","createSurface":{"surfaceId":"s","catalogId":"c","$key":1}}"""
                )
            }
        val message = error.message.orEmpty()
        assertTrue(message.length <= 257, "${message.length} characters")
        assertTrue('\n' !in message)
        assertNull(error.cause)
    }

    @Test
    fun testAValueRefDecodeErrorRepeatsAtMostSixtyFourCharacters() {
        val big = "\"" + "x".repeat(100_000) + "\""
        val messages =
            listOf(
                    { A2uiJson.decodeFromString(DimenRefSerializer, big) },
                    { A2uiJson.decodeFromString(ShapeRefSerializer, big) },
                    { A2uiJson.decodeFromString(BrushRefSerializer, big) },
                    { A2uiJson.decodeFromString(ElevationRefSerializer, big) },
                )
                .map { decode ->
                    assertFailsWith<SerializationException> { decode() }.message.orEmpty()
                }
        for (message in messages) assertTrue(message.length < 200, "${message.length} characters")
    }

    // --- #1567: the protocol version is the bare "1.0"; "v1.0" is refused ---

    @Test
    fun testEveryMessageAndErrorEncodesTheBareVersion() {
        val call = FunctionInvocation(call = "f", catalogId = "urn:x")
        val messages: List<A2uiMessage> =
            listOf(
                CreateSurface("s1"),
                UpdateComponents("s1", emptyList()),
                UpdateDataModel("s1", value = JsonPrimitive(1)),
                DeleteSurface("s1"),
                CallRendererFunction("fc_1", call),
                AgentFunctionResponse("fc_1", FunctionResult.Value(JsonPrimitive(1))),
                CallAgentFunction("s1", "fc_1", call),
                RendererFunctionResponse("fc_1", FunctionResult.Value(JsonPrimitive(1))),
                Action("a", "s1", "c1", "2026-01-01T00:00:00Z"),
                A2uiError.Surface("BOOM", "x", "s1"),
                A2uiError.Validation("x", "s1", "/0"),
                A2uiError.FunctionCall("BOOM", "x", "fc_1"),
            )
        for (message in messages) {
            assertEquals("1.0", message.version)
            val encoded = json.encodeToJsonElement(A2uiMessageSerializer, message).jsonObject
            assertEquals("1.0", encoded["version"]?.jsonPrimitive?.content, "$message")
        }
    }

    @Test
    fun testBareVersionDecodesAndPrefixedVersionIsRefused() {
        val ok = decode("""{"version":"1.0","deleteSurface":{"surfaceId":"s1"}}""")
        assertIs<DeleteSurface>(ok)
        val refused =
            assertFailsWith<SerializationException> {
                decode("""{"version":"v1.0","deleteSurface":{"surfaceId":"s1"}}""")
            }
        assertTrue(
            refused.message
                .orEmpty()
                .contains("Unsupported protocol version 'v1.0'. Only '1.0' is supported."),
            refused.message,
        )
    }

    private fun wireOf(error: A2uiError): kotlinx.serialization.json.JsonObject =
        encodeToObject(error)["error"]!!.jsonObject

    @Test
    fun testEncodeErrorMapsInProcessCodesToSpecWireCodes() {
        val expected =
            mapOf(
                A2uiError.DUPLICATE_COMPONENT_ID to A2uiError.INTEGRITY_ERROR,
                A2uiError.DANGLING_REFERENCE to A2uiError.INTEGRITY_ERROR,
                A2uiError.ORPHANED_COMPONENT to A2uiError.INTEGRITY_ERROR,
                A2uiError.SURFACE_NOT_FOUND to A2uiError.INTEGRITY_ERROR,
                A2uiError.CIRCULAR_REFERENCE to A2uiError.RECURSION_LIMIT_EXCEEDED,
                A2uiError.SELF_REFERENCE to A2uiError.RECURSION_LIMIT_EXCEEDED,
                A2uiError.CATALOG_ERROR to A2uiError.CATALOG_NOT_FOUND,
            )
        for ((inProcess, wire) in expected) {
            val encoded = wireOf(A2uiError.Surface(inProcess, "m", "s1"))
            assertEquals(wire, encoded["code"]?.jsonPrimitive?.content, inProcess)
            assertEquals("s1", encoded["surfaceId"]?.jsonPrimitive?.content)
        }
        val unchanged = wireOf(A2uiError.Surface(A2uiError.EXPRESSION_ERROR, "m", "s1"))
        assertEquals(A2uiError.EXPRESSION_ERROR, unchanged["code"]?.jsonPrimitive?.content)
    }

    @Test
    fun testEncodeErrorMapsTaggedValidationErrorsAndKeepsOthers() {
        val catalog =
            wireOf(
                A2uiError.Validation(
                    "m",
                    "s1",
                    "/components/0/catalogId",
                    detailCode = A2uiError.CATALOG_UNRESOLVED,
                )
            )
        assertEquals(A2uiError.CATALOG_NOT_FOUND, catalog["code"]?.jsonPrimitive?.content)
        assertEquals(setOf("code", "message", "surfaceId"), catalog.keys)
        val data =
            wireOf(
                A2uiError.Validation(
                    "m",
                    "s1",
                    "/x",
                    detailCode = A2uiError.DATA_WRITE_REJECTED,
                )
            )
        assertEquals(A2uiError.DATA_ERROR, data["code"]?.jsonPrimitive?.content)
        assertEquals(setOf("code", "message", "surfaceId"), data.keys)
        val plain =
            wireOf(A2uiError.Validation("m", "s1", "/x", detailCode = A2uiError.INVALID_VALUE))
        assertEquals(A2uiError.VALIDATION_FAILED, plain["code"]?.jsonPrimitive?.content)
        assertEquals("/x", plain["path"]?.jsonPrimitive?.content)
        val recursion =
            wireOf(A2uiError.Validation("m", "s1", "/x", detailCode = A2uiError.RECURSION_LIMIT))
        assertEquals(A2uiError.VALIDATION_FAILED, recursion["code"]?.jsonPrimitive?.content)
        assertEquals("/x", recursion["path"]?.jsonPrimitive?.content)
        for (code in listOf(A2uiError.UNALLOWED_PARENT, A2uiError.UNALLOWED_CHILD)) {
            val composition = wireOf(A2uiError.Validation("m", "s1", "/x", code, code))
            assertEquals(code, composition["code"]?.jsonPrimitive?.content)
            assertEquals("/x", composition["path"]?.jsonPrimitive?.content)
        }
    }

    @Test
    fun testMissingSurfaceIdInASurfaceBodyThrowsDecodeException() {
        for (key in
            listOf("createSurface", "updateComponents", "updateDataModel", "deleteSurface")) {
            val failure =
                assertFailsWith<A2uiDecodeException> {
                    json.decodeFromString(
                        A2uiMessageSerializer,
                        """{"version":"1.0","$key":{}}""",
                    )
                }
            assertEquals(
                "/$key/surfaceId" to A2uiError.MISSING_FIELD,
                failure.path to failure.detailCode,
            )
        }
    }
}
