package dev.fediim.anysdui.runtime.conformance

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Runs the upstream A2UI v1.0 conformance suite (`contract/a2ui-conformance/core`) against the
 * runtime (issue #326).
 *
 * Every applicable case must pass or be listed in `known-failures.json` with the issue that fixes
 * it; [KnownFailureGuard] states the list's rules. Skipped cases are printed with their reason, and
 * the full per-case report is written to `build/reports/a2ui-conformance.txt`.
 *
 * [Invariant] jvmTest runs on JUnit 4, so cases are aggregated into three tests rather than one
 * dynamic test each; each failure message lists every offending case.
 */
class A2uiUpstreamConformanceTest {

    private companion object {
        val cases: List<ConformanceCase> by lazy { ConformanceSuite.loadAll() }
        val applicability: Map<String, Applicability> by lazy {
            cases.associate { it.key to CaseApplicability.classify(it) }
        }
        val runnable: List<ConformanceCase> by lazy {
            cases.filter { applicability[it.key] == Applicability.Run }
        }
        val outcomes: Map<String, CaseOutcome> by lazy {
            runnable.associate { it.key to CaseRunner.run(it) }.also { writeReport(it) }
        }
        val failing: Set<String> by lazy { outcomes.filterValues { it is CaseOutcome.Fail }.keys }

        fun writeReport(results: Map<String, CaseOutcome>) {
            val report = buildString {
                appendLine(
                    "A2UI upstream conformance: ${cases.size} cases, ${runnable.size} applicable, " +
                        "${results.count { it.value is CaseOutcome.Pass }} pass, ${results.count { it.value is CaseOutcome.Fail }} fail"
                )
                cases.forEach { case ->
                    val line =
                        when (val a = applicability.getValue(case.key)) {
                            is Applicability.Skip -> "SKIP ${case.key}: ${a.reason}"
                            Applicability.Run ->
                                when (val o = results.getValue(case.key)) {
                                    is CaseOutcome.Pass ->
                                        "PASS ${case.key}" +
                                            (if (o.evidence.isEmpty()) "" else ": ${o.evidence}")
                                    is CaseOutcome.Fail -> "FAIL ${case.key}: ${o.detail}"
                                }
                        }
                    appendLine(line)
                }
            }
            File(System.getProperty("user.dir"), "build/reports")
                .apply { mkdirs() }
                .resolve("a2ui-conformance.txt")
                .writeText(report)
        }
    }

    @Test
    fun everyApplicableCasePassesOrIsListed() {
        assertTrue(cases.isNotEmpty(), "the vendored suite is empty")
        applicability.forEach { (key, a) ->
            if (a is Applicability.Skip) println("SKIP $key: ${a.reason}")
        }
        val listed = KnownFailures.load().keys
        val unlisted = (failing - listed).sorted()
        if (unlisted.isNotEmpty()) {
            fail(
                "${unlisted.size} applicable case(s) fail and are not in known-failures.json:\n" +
                    unlisted.joinToString("\n") {
                        "  $it: ${(outcomes.getValue(it) as CaseOutcome.Fail).detail}"
                    }
            )
        }
    }

    @Test
    fun listedCasesStillFail() {
        val listed = KnownFailures.load().keys
        val runnableKeys = runnable.map { it.key }.toSet()
        val stale =
            KnownFailureGuard.check(listed, listed.size, runnableKeys, failing).filter {
                "now passes" in it || "not an applicable case" in it
            }
        if (stale.isNotEmpty()) fail(stale.joinToString("\n"))
    }

    @Test
    fun knownFailuresMatchBaseline() {
        val listed = KnownFailures.load()
        val violations =
            KnownFailureGuard.check(
                listed.keys,
                KnownFailures.baseline(),
                runnable.map { it.key }.toSet(),
                failing,
            )
        if (violations.isNotEmpty()) fail(violations.joinToString("\n"))
    }
}
