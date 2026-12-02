package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pins the known-failures rules, including DoD 2 of #326: growing the list fails the build. */
class KnownFailureGuardTest {

    private val runnable = setOf("a.yaml#one", "a.yaml#two", "a.yaml#three")
    private val failing = setOf("a.yaml#one", "a.yaml#two")

    @Test
    fun consistentListPasses() {
        assertEquals(emptyList(), KnownFailureGuard.check(failing, 2, runnable, failing))
    }

    @Test
    fun addingAnEntryWithoutRemovingOneFails() {
        val grown = failing + "a.yaml#three"
        val violations = KnownFailureGuard.check(grown, 2, runnable, failing)
        assertTrue(violations.any { "3 entries" in it && "says 2" in it }, violations.toString())
    }

    @Test
    fun removingAnEntryWithoutLoweringTheBaselineFails() {
        val violations =
            KnownFailureGuard.check(setOf("a.yaml#one"), 2, runnable, setOf("a.yaml#one"))
        assertTrue(violations.any { "1 entries" in it && "says 2" in it }, violations.toString())
    }

    @Test
    fun unlistedFailureFails() {
        val violations = KnownFailureGuard.check(setOf("a.yaml#one"), 1, runnable, failing)
        assertEquals(listOf("a.yaml#two fails but is not in known-failures.json"), violations)
    }

    @Test
    fun listedCaseThatNowPassesFails() {
        val violations = KnownFailureGuard.check(failing, 2, runnable, setOf("a.yaml#one"))
        assertEquals(
            listOf(
                "a.yaml#two now passes: remove it from known-failures.json and lower the baseline"
            ),
            violations,
        )
    }

    @Test
    fun listedCaseThatIsNotApplicableFails() {
        val violations = KnownFailureGuard.check(failing + "b.yaml#skipped", 3, runnable, failing)
        assertEquals(listOf("b.yaml#skipped is listed but is not an applicable case"), violations)
    }
}
