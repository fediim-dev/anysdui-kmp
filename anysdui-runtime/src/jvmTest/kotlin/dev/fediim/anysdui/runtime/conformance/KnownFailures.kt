package dev.fediim.anysdui.runtime.conformance

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject

/**
 * One entry of `known-failures.json`: the issue that fixes the case or, for a by-design deviation,
 * the closed issue whose ledger decided it, and why the case fails today.
 */
data class KnownFailure(val issue: Int, val reason: String)

/**
 * Loads `contract/a2ui-conformance/known-failures.json` and `known-failures.baseline.txt`.
 *
 * [Invariant] Keys are `<file>#<case name>`; `issue` is a GitHub issue number in this repository:
 * the issue that fixes the case or, for a by-design deviation, the closed issue whose ledger
 * decided it.
 */
object KnownFailures {

    val listFile: File
        get() = File(ConformanceSuite.suiteDir, "known-failures.json")

    val baselineFile: File
        get() = File(ConformanceSuite.suiteDir, "known-failures.baseline.txt")

    /** Throws when an entry's issue is not an integer. */
    fun load(): Map<String, KnownFailure> {
        val root = Json.parseToJsonElement(listFile.readText()).jsonObject
        return root.mapValues { (key, value) ->
            val entry = value.jsonObject
            val issue =
                (entry["issue"] as? JsonPrimitive)?.takeUnless { it.isString }?.int
                    ?: error("known-failures.json: '$key' needs an integer issue number")
            KnownFailure(issue, (entry["reason"] as? JsonPrimitive)?.content.orEmpty())
        }
    }

    /** Throws when the baseline file does not hold an integer. */
    fun baseline(): Int = baselineFile.readText().trim().toInt()
}

/**
 * The rules that keep `known-failures.json` a burn-down list rather than a place to hide
 * regressions.
 *
 * [Invariant] The entry count must EQUAL the baseline. Growing the list fails until the baseline is
 * raised in the same change; shrinking it fails until the baseline is lowered, so a later change
 * cannot quietly re-add an entry into the slack. [Invariant] A change that raises the baseline must
 * cite, in its PR, the issue filed for each new failure. No automation enforces who raises it;
 * review does.
 */
object KnownFailureGuard {

    /**
     * Returns every violation, empty when the list is consistent.
     *
     * @param listed keys in `known-failures.json`.
     * @param baseline the committed entry count.
     * @param runnable keys of every applicable (non-skipped) case.
     * @param failing keys of every applicable case that failed this run.
     */
    fun check(
        listed: Set<String>,
        baseline: Int,
        runnable: Set<String>,
        failing: Set<String>,
    ): List<String> = buildList {
        (failing - listed).sorted().forEach { add("$it fails but is not in known-failures.json") }
        (listed - runnable).sorted().forEach { add("$it is listed but is not an applicable case") }
        (listed intersect (runnable - failing)).sorted().forEach {
            add("$it now passes: remove it from known-failures.json and lower the baseline")
        }
        if (listed.size != baseline) {
            add(
                "known-failures.json has ${listed.size} entries but known-failures.baseline.txt says $baseline"
            )
        }
    }
}
