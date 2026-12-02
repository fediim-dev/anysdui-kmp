package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.contract.A2uiSchemas
import dev.fediim.anysdui.protocol.A2uiDecodeException
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.FunctionInvocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** The harness verifies `expectError.details` against what the runtime knows in process. */
class ErrorExpectationTest {

    private fun expectation(details: String) =
        Json.parseToJsonElement("""{"category":"ValidationError","details":$details}""")

    private val enumError =
        ObservedError.of(
            A2uiError.Validation(
                "Invalid value",
                "s1",
                "/components/0/chartType",
                detailCode = A2uiError.INVALID_VALUE,
            )
        )

    @Test
    fun detailsMatchOnCodeAndPathSuffix() {
        assertNull(
            ErrorExpectation.mismatch(
                expectation("""[{"path":"chartType","code":"invalid_value"}]"""),
                listOf(enumError),
            )
        )
        assertNull(
            ErrorExpectation.mismatch(
                expectation("""[{"path":"components.0.chartType","code":"invalid_value"}]"""),
                listOf(enumError),
            )
        )
    }

    @Test
    fun aWrongCodeOrPathOrAnUnknownDetailKeyIsAMismatch() {
        for (details in
            listOf(
                """[{"path":"chartType","code":"missing_field"}]""",
                """[{"path":"children","code":"invalid_value"}]""",
                """[{"path":"1.chartType","code":"invalid_value"}]""",
                """[{"path":"chartType","code":"invalid_value","message":"x"}]""",
                """[{"path":"chartType","code":"invalid_value"},{"path":"children","code":"missing_field"}]""",
                """{"path":"chartType","code":"invalid_value"}""",
            )) {
            assertNotNull(
                ErrorExpectation.mismatch(expectation(details), listOf(enumError)),
                details,
            )
        }
    }

    @Test
    fun anErrorWithNoDetailNeverSatisfiesADetailsExpectation() {
        val plain =
            ObservedError.of(
                A2uiError.Validation("Unknown property", "s1", "/components/0/chartType")
            )
        assertNotNull(
            ErrorExpectation.mismatch(
                expectation("""[{"path":"chartType","code":"invalid_value"}]"""),
                listOf(plain),
            )
        )
    }

    @Test
    fun theRecursionCodeIsObservedAsARecursionError() {
        assertEquals(
            "RecursionError",
            ObservedError.of(A2uiError.Surface(A2uiError.RECURSION_LIMIT_EXCEEDED, "m", "s1"))
                .category,
        )
        assertEquals(
            "IntegrityError",
            ObservedError.of(A2uiError.Surface(A2uiError.DUPLICATE_COMPONENT_ID, "m", "s1"))
                .category,
        )
    }

    /**
     * #1583: function-call depth is a RecursionError in process; untagged, only a ValidationError.
     */
    @Test
    fun aValidationTaggedRecursionLimitIsARecursionError() {
        val deep =
            ObservedError.of(
                A2uiError.Validation(
                    "Global recursion limit exceeded: function calls nest deeper than 25",
                    "s1",
                    "/components/0/enabled",
                    detailCode = A2uiError.RECURSION_LIMIT,
                )
            )
        val plain =
            ObservedError.of(
                A2uiError.Validation(
                    "Global recursion limit exceeded",
                    "s1",
                    "/components/0/enabled",
                )
            )
        val recursion =
            Json.parseToJsonElement(
                """{"category":"RecursionError","message":"Global recursion limit exceeded"}"""
            )
        val validation = Json.parseToJsonElement("""{"category":"ValidationError"}""")
        assertNull(ErrorExpectation.mismatch(recursion, listOf(deep)))
        assertNull(ErrorExpectation.mismatch(validation, listOf(deep)))
        assertNotNull(ErrorExpectation.mismatch(recursion, listOf(plain)))
        assertNull(ErrorExpectation.mismatch(validation, listOf(plain)))
    }

    @Test
    fun aRefusedEnvelopeIsLocatedByItsIndexInTheStep() {
        val refused =
            ObservedError.decode(
                A2uiDecodeException(
                    "Missing required version field",
                    "/version",
                    A2uiError.MISSING_FIELD,
                ),
                1,
            )
        assertNull(
            ErrorExpectation.mismatch(
                expectation("""[{"path":"messages.1.version","code":"missing_field"}]"""),
                listOf(refused),
            )
        )
        assertNotNull(
            ErrorExpectation.mismatch(
                expectation("""[{"path":"messages.0.version","code":"missing_field"}]"""),
                listOf(refused),
            )
        )

        val other = ObservedError.decode(IllegalStateException("boom"), 0)
        assertNotNull(
            ErrorExpectation.mismatch(
                expectation("""[{"path":"messages.0.version","code":"missing_field"}]"""),
                listOf(other),
            )
        )
    }

    /**
     * #374: only a refused data write is a `DataError`; the matcher itself stays strict on the
     * category.
     */
    @Test
    fun aRefusedDataWriteIsADataErrorAndOtherValidationsAreNot() {
        val refused =
            ObservedError.of(
                A2uiError.Validation(
                    "Cannot set path '/a/b'",
                    "s1",
                    "/path",
                    detailCode = A2uiError.DATA_WRITE_REJECTED,
                )
            )
        val malformed =
            ObservedError.of(
                A2uiError.Validation(
                    "Cannot set path '/a/b'",
                    "s1",
                    "/path",
                    detailCode = A2uiError.INVALID_VALUE,
                )
            )
        val plain = ObservedError.of(A2uiError.Validation("Cannot set path '/a/b'", "s1", "/path"))
        // #1205: a value nested past the recursion limit is upstream's ValidationError; the host
        // tags it invalid_value.
        val tooDeep =
            ObservedError.of(
                A2uiError.Validation(
                    "Cannot set path '/': Global recursion limit exceeded",
                    "s1",
                    "/path",
                    detailCode = A2uiError.INVALID_VALUE,
                )
            )
        assertEquals(
            listOf("DataError", "ValidationError", "ValidationError", "ValidationError"),
            listOf(refused, malformed, plain, tooDeep).map { it.category },
        )

        val expected =
            Json.parseToJsonElement("""{"category":"DataError","message":"Cannot set path"}""")
        assertNull(ErrorExpectation.mismatch(expected, listOf(refused)))
        assertNotNull(
            ErrorExpectation.mismatch(expected, listOf(malformed)),
            "a ValidationError does not satisfy DataError",
        )
        assertNotNull(
            ErrorExpectation.mismatch(
                Json.parseToJsonElement("""{"category":"ValidationError"}"""),
                listOf(refused),
            )
        )
    }

    @Test
    fun aMessageMatchesLiterallyOrAsARegex() {
        val dangling =
            ObservedError.of(
                A2uiError.Surface(
                    A2uiError.DANGLING_REFERENCE,
                    "Dangling reference: component 'p' references non-existent component 'missing' in field 'slots[1]', which is neither",
                    "s1",
                )
            )

        fun mismatch(message: String) =
            ErrorExpectation.mismatch(
                Json.parseToJsonElement("""{"message":"$message"}"""),
                listOf(dangling),
            )
        assertNull(mismatch("in field 'slots[1]'"))
        assertNull(mismatch("references non-existent component '(missing|gone)'"))
        assertNotNull(mismatch("in field 'slots[2]'"))
    }

    // --- #1574: surfaceId, path, functionCallId and rendererError ---

    private val validation =
        ObservedError.of(A2uiError.Validation("Expected a string", "s1", "/components/0/text"))

    private fun spec(body: String) = Json.parseToJsonElement(body)

    @Test
    fun surfaceIdPathAndFunctionCallIdAreComparedWithTheEncodedError() {
        assertNull(
            ErrorExpectation.mismatch(
                spec("""{"surfaceId":"s1","path":"/components/0/text"}"""),
                listOf(validation),
            )
        )
        val call = ObservedError.of(A2uiError.FunctionCall("INVALID_FUNCTION_CALL", "m", "fc_1"))
        assertNull(ErrorExpectation.mismatch(spec("""{"functionCallId":"fc_1"}"""), listOf(call)))
        for (wrong in
            listOf(
                """{"surfaceId":"s2"}""",
                """{"surfaceId":5}""",
                """{"path":"/components/1/text"}""",
                """{"functionCallId":"fc_1"}""",
            )) {
            assertNotNull(ErrorExpectation.mismatch(spec(wrong), listOf(validation)), wrong)
        }
        // A path the encoding drops is absent: a catalog fault goes out without one.
        val catalog =
            ObservedError.of(
                A2uiError.Validation(
                    "Catalog not found: x",
                    "s1",
                    "/components/0/catalogId",
                    detailCode = A2uiError.CATALOG_UNRESOLVED,
                )
            )
        assertNotNull(
            ErrorExpectation.mismatch(
                spec("""{"path":"/components/0/catalogId"}"""),
                listOf(catalog),
            )
        )
    }

    @Test
    fun detailsSurfaceIdIsComparedWithTheSurfaceOfTheErrorThatHoldsIt() {
        val error =
            ObservedError.of(
                A2uiError.Validation(
                    "m",
                    "s1",
                    "/components/0",
                    A2uiError.UNALLOWED_PARENT,
                    A2uiError.UNALLOWED_PARENT,
                )
            )
        val detail =
            """{"details":[{"path":"/components/0","code":"UNALLOWED_PARENT","surfaceId":"%s"}]}"""
        assertNull(ErrorExpectation.mismatch(spec(detail.format("s1")), listOf(error)))
        assertNotNull(ErrorExpectation.mismatch(spec(detail.format("s2")), listOf(error)))
    }

    private val integrity =
        ObservedError.of(
            A2uiError.Surface(A2uiError.DUPLICATE_COMPONENT_ID, "Duplicate id 'a'", "s1")
        )

    private fun renderer(code: String, extra: String = "") =
        spec(
            """{"rendererError":{"version":"1.0","error":{"code":"$code","surfaceId":"s1","message":"duplicate"$extra}}}"""
        )

    @Test
    fun aRendererErrorMustEqualTheEncodedEnvelope() {
        assertNull(ErrorExpectation.mismatch(renderer("INTEGRITY_ERROR"), listOf(integrity)))
        for (wrong in
            listOf(
                renderer("DUPLICATE_COMPONENT_ID"),
                renderer("INTEGRITY_ERROR", ""","path":"/x""""),
                renderer("INTEGRITY_ERROR", ""","bogus":"x""""),
                spec(
                    """{"rendererError":{"version":"1.0","error":{"code":"INTEGRITY_ERROR","message":"duplicate"}}}"""
                ),
                spec(
                    """{"rendererError":{"version":"v0.9","error":{"code":"INTEGRITY_ERROR","surfaceId":"s1","message":"duplicate"}}}"""
                ),
                spec("""{"rendererError":{"version":"1.0","error":{"code":5}}}"""),
            )) {
            assertNotNull(ErrorExpectation.mismatch(wrong, listOf(integrity)), "$wrong")
        }
    }

    @Test
    fun anObservedErrorWithNoEmittedErrorCannotSatisfyAnEncodedKey() {
        val bare = ObservedError("ValidationError", null, "decode failed")
        val reason = ErrorExpectation.mismatch(spec("""{"surfaceId":"s1"}"""), listOf(bare))
        assertNotNull(reason)
        assertTrue("surfaceId" in reason, reason)
    }

    @Test
    fun anIntegrityErrorDoesNotSatisfyARecursionErrorAndTheReverse() {
        val recursion = spec("""{"category":"RecursionError"}""")
        assertNotNull(ErrorExpectation.mismatch(recursion, listOf(integrity)))
        val cycle =
            ObservedError.of(A2uiError.Surface(A2uiError.CIRCULAR_REFERENCE, "Circular", "s1"))
        assertNull(ErrorExpectation.mismatch(recursion, listOf(cycle)))
        assertNotNull(
            ErrorExpectation.mismatch(spec("""{"category":"IntegrityError"}"""), listOf(cycle))
        )
        assertNull(
            ErrorExpectation.mismatch(spec("""{"category":"ValidationError"}"""), listOf(cycle))
        )
    }

    @Test
    fun theRendererToAgentSchemaRefusesAnEnvelopeTheWireNeverWrites() {
        val bad =
            """{"version":"1.0","error":{"code":"INTEGRITY_ERROR","message":"m","surfaceId":"s1","functionCallId":"fc_1"}}"""
        assertTrue(A2uiSchemas.validateEnvelope(bad).isNotEmpty())
        val noPath =
            """{"version":"1.0","error":{"code":"VALIDATION_FAILED","message":"m","surfaceId":"s1"}}"""
        assertTrue(A2uiSchemas.validateEnvelope(noPath).isNotEmpty())
        val good =
            """{"version":"1.0","error":{"code":"INTEGRITY_ERROR","message":"m","surfaceId":"s1"}}"""
        assertEquals(emptyList(), A2uiSchemas.validateEnvelope(good))
    }

    @Test
    fun everySupportedKeyMustBeStringShapedAndTheFailureNamesIt() {
        for ((body, key) in
            listOf(
                """{"category":{"a":1}}""" to "category",
                """{"message":["x"]}""" to "message",
                """{"code":5}""" to "code",
                """{"details":[{"path":5}]}""" to "details.path",
                """{"details":[{"code":["x"]}]}""" to "details.code",
                """{"details":[{"surfaceId":{}}]}""" to "details.surfaceId",
                """{"details":{"path":"x"}}""" to "details",
            )) {
            val reason = ErrorExpectation.mismatch(spec(body), listOf(validation))
            assertNotNull(reason, body)
            assertTrue(key in reason, "$body -> $reason")
        }
    }

    /**
     * #1574: the schema check of a `rendererError` expectation reports a violation as
     * `renderer_to_agent.json: ...`. No error the encoder writes violates the schema, so the check
     * is reached directly with an envelope that does.
     */
    @Test
    fun theSchemaCheckOfARendererErrorReportsAViolation() {
        val bad =
            """{"version":"1.0","error":{"code":"INTEGRITY_ERROR","message":"m","surfaceId":"s1","functionCallId":"fc_1"}}"""
        val reason = ErrorExpectation.schemaFault(bad)
        assertNotNull(reason)
        assertTrue(reason.startsWith("renderer_to_agent.json:"), reason)
        val good =
            """{"version":"1.0","error":{"code":"INTEGRITY_ERROR","message":"m","surfaceId":"s1"}}"""
        assertNull(ErrorExpectation.schemaFault(good))
    }

    // --- #1582: the surface of a function-call error is the one its call was sent for ---

    private fun sent(surfaceId: String, id: String) =
        CallAgentFunction(surfaceId, id, FunctionInvocation("f", null, JsonObject(emptyMap())))

    private val callError =
        ObservedError.of(A2uiError.FunctionCall(A2uiError.EXPRESSION_ERROR, "m", "fc_7"))

    @Test
    fun anExpectedSurfaceIdIsCheckedAgainstTheSentCallWithThatId() {
        val want = spec("""{"code":"EXPRESSION_ERROR","surfaceId":"s1"}""")
        assertNull(ErrorExpectation.mismatch(want, listOf(callError), listOf(sent("s1", "fc_7"))))
        assertNotNull(
            ErrorExpectation.mismatch(want, listOf(callError), listOf(sent("s2", "fc_7")))
        )
    }

    @Test
    fun anExpectedSurfaceIdFailsWhenNoCallWithThatIdWasSentOrTheIdIsAnotherCalls() {
        val want = spec("""{"surfaceId":"s1"}""")
        val none = ErrorExpectation.mismatch(want, listOf(callError), emptyList())
        assertNotNull(none)
        assertTrue("surfaceId" in none, none)
        assertNotNull(
            ErrorExpectation.mismatch(want, listOf(callError), listOf(sent("s1", "fc_8")))
        )
    }
}
