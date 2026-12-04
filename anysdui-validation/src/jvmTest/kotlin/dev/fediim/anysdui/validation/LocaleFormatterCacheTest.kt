package dev.fediim.anysdui.validation

import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * #417: the platform actuals reuse formatters through a bounded per-thread [FormatterCache]. The
 * counts are taken on the JVM actuals; the other platforms use the same cache class and keys.
 */
class LocaleFormatterCacheTest {

    /** Runs [block] on a new thread, whose caches start empty, and rethrows whatever it throws. */
    private fun onFreshThread(block: () -> Unit) {
        val failure = AtomicReference<Throwable?>()
        thread {
            try {
                block()
            } catch (t: Throwable) {
                failure.set(t)
            }
        }
            .join()
        failure.get()?.let { throw it }
    }

    @Test
    fun aRepeatedKeyIsCreatedOnce() {
        val cache = FormatterCache<String>(4)
        repeat(1_000) { assertEquals("value", cache.getOrCreate("k") { "value" }) }
        assertEquals(1, cache.creations)
        assertEquals(1, cache.size)
    }

    @Test
    fun aNullResultIsNotCached() {
        val cache = FormatterCache<String>(4)
        assertNull(cache.getOrCreate("k") { null })
        assertEquals(0, cache.size)
        assertEquals("later", cache.getOrCreate("k") { "later" })
        assertEquals(1, cache.creations)
    }

    @Test
    fun theLeastRecentlyUsedEntryIsDroppedAtTheBound() {
        val cache = FormatterCache<String>(2)
        cache.getOrCreate("a") { "A" }
        cache.getOrCreate("b") { "B" }
        cache.getOrCreate("a") { "A" } // a is now newer than b
        cache.getOrCreate("c") { "C" } // drops b
        assertEquals(3, cache.creations)
        cache.getOrCreate("a") { "A" }
        cache.getOrCreate("c") { "C" }
        assertEquals(3, cache.creations, "a and c were still cached")
        cache.getOrCreate("b") { "B" }
        assertEquals(4, cache.creations, "b had been dropped")

        repeat(1_000) { i ->
            cache.getOrCreate("k$i") { "v" }
            assertTrue(cache.size <= 2)
        }
    }

    @Test
    fun repeatedNumberAndCurrencyCallsBuildOneFormatterPerKey() = onFreshThread {
        val formats = numberFormatCache.get()
        assertEquals(0, formats.creations)

        repeat(1_000) { LocaleFormatters.number(it + 0.5, 2, true, "en-US") }
        assertEquals(1, formats.creations)
        repeat(1_000) { LocaleFormatters.number(it + 0.5, 3, true, "en-US") }
        assertEquals(2, formats.creations)
        repeat(1_000) { LocaleFormatters.number(it + 0.5, 2, false, "en-US") }
        assertEquals(3, formats.creations)
        repeat(1_000) { LocaleFormatters.number(it + 0.5, 2, true, "de-DE") }
        assertEquals(4, formats.creations)

        repeat(1_000) { LocaleFormatters.currency(it + 0.5, "USD", null, true, "en-US") }
        assertEquals(5, formats.creations)
        repeat(1_000) { LocaleFormatters.currency(it + 0.5, "EUR", null, true, "en-US") }
        assertEquals(6, formats.creations)

        // An unknown code caches no currency format; its fallback reuses the (2, 2, grouped, en-US)
        // number format.
        val previous = SduiDiagnostics.handler
        SduiDiagnostics.handler = {}
        try {
            repeat(10) {
                assertEquals(
                    "XYZ\u00a01,234.50",
                    LocaleFormatters.currency(1234.5, "XYZ", null, true, "en-US"),
                )
            }
        } finally {
            SduiDiagnostics.handler = previous
        }
        assertEquals(6, formats.creations)

        // The cached formats still give the goldens.
        assertEquals("1,234.50", LocaleFormatters.number(1234.5, 2, true, "en-US"))
        assertEquals("1.234,50", LocaleFormatters.number(1234.5, 2, true, "de-DE"))
        assertEquals("€1,234.50", LocaleFormatters.currency(1234.5, "EUR", null, true, "en-US"))
        assertEquals(6, formats.creations)
    }

    @Test
    fun repeatedDateCallsLookUpEachNameOnce() = onFreshThread {
        val names = dateNameCache.get()
        assertEquals(0, names.creations)

        repeat(1_000) {
            assertEquals(
                "Friday, 16 January PM",
                LocaleFormatters.date("2026-01-16T14:30:00Z", "EEEE, d MMMM a", "en-US"),
            )
        }
        assertEquals(3, names.creations)
        // Another Friday afternoon, in February: only the month name is new.
        assertEquals(
            "Friday, 13 February PM",
            LocaleFormatters.date("2026-02-13T14:30:00Z", "EEEE, d MMMM a", "en-US"),
        )
        assertEquals(4, names.creations)
        // Another locale has its own names.
        assertEquals(
            "Freitag, 16 Januar PM",
            LocaleFormatters.date("2026-01-16T14:30:00Z", "EEEE, d MMMM a", "de-DE"),
        )
        assertEquals(7, names.creations)
    }

    @Test
    fun theFormatterCacheStaysWithinItsBound() = onFreshThread {
        val formats = numberFormatCache.get()
        // 11 decimals x 2 grouping x 4 locales = 88 keys, more than the bound.
        for (tag in listOf("en-US", "de-DE", "pl", "ar")) {
            for (decimals in 0..10) {
                for (grouping in listOf(true, false)) LocaleFormatters.number(
                    1234.5,
                    decimals,
                    grouping,
                    tag,
                )
            }
        }
        assertEquals(88, formats.creations)
        assertEquals(MAX_CACHED_FORMATTERS, formats.size)
    }

    @Test
    fun concurrentThreadsFormatCorrectly() {
        val iterations = 2_000
        fun results(i: Int) =
            listOf(
                LocaleFormatters.number(i + 0.125, 2, true, "en-US"),
                LocaleFormatters.number(i + 0.125, 2, true, "pl"),
                LocaleFormatters.currency(i + 0.5, "USD", null, true, "de-DE"),
                LocaleFormatters.date("2026-01-16T14:30:00Z", "EEEE, d MMMM a", "pl"),
            )
        val expected = (0 until iterations).map(::results)
        val failure = AtomicReference<Throwable?>()
        val threads =
            (1..8).map {
                thread {
                    try {
                        for (i in 0 until iterations) assertEquals(expected[i], results(i))
                    } catch (t: Throwable) {
                        failure.compareAndSet(null, t)
                    }
                }
            }
        threads.forEach { it.join() }
        failure.get()?.let { throw it }
    }
}
