package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.validation.EvaluationFailure
import dev.fediim.anysdui.validation.EvaluationFailureKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * #1205 review 1: after 64 distinct evaluation failures a host sends no more, only one notice per
 * surface.
 */
class EvaluationFailureReportCapTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }
    }

    private fun failure(n: Int) = EvaluationFailure(EvaluationFailureKind.EXPRESSION, "refused $n")

    @Test
    fun aFailurePastTheCapIsNotSentAndEachSurfaceGetsOneNotice() {
        val transport = RecordingTransport()
        val host = SurfaceHost(transport = transport)
        for (n in 0 until 64) host.reportEvaluationFailure("s", failure(n))
        assertEquals(64, transport.sent.size)

        // Past the cap, and an earlier failure again: nothing but one notice for the surface.
        for (n in 64 until 100) host.reportEvaluationFailure("s", failure(n))
        host.reportEvaluationFailure("s", failure(0))
        assertEquals(65, transport.sent.size)
        val notice = transport.sent.last() as A2uiError.Surface
        assertEquals(A2uiError.EXPRESSION_ERROR, notice.code)
        assertEquals("s", notice.surfaceId)

        host.reportEvaluationFailure("t", failure(0))
        host.reportEvaluationFailure("t", failure(1))
        assertEquals(66, transport.sent.size)
        assertEquals("t", (transport.sent.last() as A2uiError.Surface).surfaceId)
    }
}
