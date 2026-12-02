package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

class BasicCatalogConformanceLogicTest {

    @Test
    fun testIso8601DateFormattingForKnownEpoch() {
        // Fixed epoch test: 1774000000000L = 2026-03-20T09:46:40Z (date is 2026-03-20)
        val epochMillis = 1774000000000L
        val formattedDate =
            Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.UTC).date.toString()

        assertEquals("2026-03-20", formattedDate)
    }
}
