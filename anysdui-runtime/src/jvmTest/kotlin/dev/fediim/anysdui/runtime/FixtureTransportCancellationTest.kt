package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** A cancelled fixture collector is not a parse failure and prints nothing. */
class FixtureTransportCancellationTest {
    private val fixture = """{"version":"1.0","deleteSurface":{"surfaceId":"s"}}"""

    @Test
    fun cancellationDuringDelayReportsNothing() {
        val reports = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { reports.add(it) }
        try {
            runBlocking {
                // Times out inside the 50 ms delay after the first emit.
                withTimeoutOrNull(20) {
                    FixtureTransport(listOf(fixture, fixture)).incoming.toList()
                }
            }
            assertEquals(emptyList(), reports)
        } finally {
            SduiDiagnostics.handler = original
        }
    }

    @Test
    fun badFixtureIsReportedAndSkipped() {
        val reports = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { reports.add(it) }
        try {
            val first = runBlocking { FixtureTransport(listOf("{", fixture)).incoming.first() }
            assertTrue(first.toString().contains("DeleteSurface"))
            assertEquals(1, reports.size)
            assertTrue(reports[0].contains("failed to parse fixture JSON"))
        } finally {
            SduiDiagnostics.handler = original
        }
    }
}
