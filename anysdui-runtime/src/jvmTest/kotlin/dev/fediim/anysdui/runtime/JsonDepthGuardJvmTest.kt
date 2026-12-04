package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** #387: the depth scan against the decoder it protects, and the fixture transport's use of it. */
class JsonDepthGuardJvmTest {

    /**
     * A fixture nested deeper than the cap is skipped with one diagnostic, before the decoder runs;
     * the next one plays.
     */
    @Test
    fun aFixtureNestedTooDeepIsSkippedWithADiagnostic() = runBlocking {
        val diagnostics = mutableListOf<String>()
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            val valid =
                """{"version":"1.0","createSurface":{"surfaceId":"s","catalogId":"c","components":[]}}"""
            // Collected in a child and cancelled: the transport's flow never completes, and
            // `first()` does not end it.
            val played = CompletableDeferred<A2uiMessage>()
            val collector =
                launch(Dispatchers.Default) {
                    FixtureTransport(listOf("[".repeat(50_000), valid)).incoming.collect {
                        played.complete(it)
                    }
                }
            val first = withTimeoutOrNull(10_000) { played.await() }
            collector.cancel()
            assertEquals(
                "s",
                (first as? CreateSurface)?.surfaceId,
                "the fixture after the deep one plays",
            )
            assertTrue(
                diagnostics.single().contains("nested deeper than 64"),
                diagnostics.toString(),
            )
        } finally {
            SduiDiagnostics.handler = previous
        }
    }
}
