package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.SerializationException

/** #1574: which `error` answers a frame the decoder refused (L5). */
class UndecodableFrameErrorTest {

    private val failure = SerializationException("bad frame")

    private fun errorFor(text: String, cause: Throwable = failure) =
        undecodableFrameError(text, cause)

    @Test
    fun aCallRendererFunctionFaultWithAReadableIdIsInvalidFunctionCall() {
        for (frame in
            listOf(
                """{"version":"1.0","callRendererFunction":{"functionCallId":"fc_1"}}""",
                """{"version":"1.0","callRendererFunction":{"functionCallId":"fc_1","callFunction":5}}""",
                """{"version":"1.0","callRendererFunction":{"functionCallId":"fc_1","surfaceId":7}}""",
            )) {
            val error = assertIs<A2uiError.FunctionCall>(errorFor(frame))
            assertEquals(A2uiError.INVALID_FUNCTION_CALL, error.code, frame)
            assertEquals("fc_1", error.functionCallId)
            assertEquals("bad frame", error.message)
        }
    }

    @Test
    fun aSurfaceBodyFaultIsValidationFailedAtThePathInTheBody() {
        val missing =
            errorFor(
                """{"version":"1.0","deleteSurface":{}}""",
                dev.fediim.anysdui.protocol.A2uiDecodeException(
                    "missing required 'surfaceId'",
                    "/deleteSurface/surfaceId",
                    A2uiError.MISSING_FIELD,
                ),
            )
        assertEquals(
            A2uiError.Validation("missing required 'surfaceId'", "", "/surfaceId"),
            missing,
        )
        val numeric =
            errorFor(
                """{"version":"1.0","createSurface":{"surfaceId":5}}""",
                dev.fediim.anysdui.protocol.A2uiDecodeException(
                    "surfaceId must be a string, got 5",
                    "/createSurface/surfaceId",
                    A2uiError.TYPE_MISMATCH,
                ),
            )
        assertEquals("/surfaceId", assertIs<A2uiError.Validation>(numeric).path)
        assertEquals("", numeric.surfaceId)
        val named = errorFor("""{"version":"1.0","updateComponents":{"surfaceId":"s1"}}""")
        assertEquals("s1", assertIs<A2uiError.Validation>(named).surfaceId)
    }

    @Test
    fun aStaleTopLevelIdOrAnAgentFunctionResponseIsMalformedFrame() {
        val stale = errorFor("""{"functionCallId":"fc_9","junk":1}""")
        assertEquals(
            A2uiError.FunctionCall("MALFORMED_FRAME", "bad frame", "fc_9"),
            stale,
        )
        val response =
            errorFor("""{"version":"1.0","agentFunctionResponse":{"functionCallId":"fc_2"}}""")
        assertEquals(
            A2uiError.FunctionCall("MALFORMED_FRAME", "bad frame", "fc_2"),
            response,
        )
    }

    @Test
    fun textThatIsNotJsonIsMalformedFrameForGlobal() {
        assertEquals(
            A2uiError.Surface("MALFORMED_FRAME", "bad frame", "global"),
            errorFor("not json"),
        )
    }

    @Test
    fun aHugeKeyGivesABoundedOneLineMessageAndTheIdWhole() {
        val hugeKey = "k\n" + "x".repeat(100_000)
        val id = "fc_" + "y".repeat(500)
        val error =
            errorFor(
                """{"version":"1.0","callRendererFunction":{"functionCallId":"$id"}}""",
                SerializationException("Unknown key '$hugeKey'"),
            )
        assertTrue(error.message.length <= 513, "${error.message.length} characters")
        assertTrue("\n" !in error.message)
        assertEquals(id, assertIs<A2uiError.FunctionCall>(error).functionCallId)
    }
}
