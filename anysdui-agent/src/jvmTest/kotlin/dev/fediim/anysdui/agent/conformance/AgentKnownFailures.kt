package dev.fediim.anysdui.agent.conformance

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * One known failure and why it fails today. [issue] is the issue that will make the case pass or,
 * for a standing deviation, the issue that recorded it: those under 820 are listed in RFC-0008 §16.
 */
data class AgentKnownFailure(val issue: Int, val reason: String)

/**
 * The known failures of each agent suite: `contract/a2ui-agent/known-failures/<suite>.json`, one
 * file per suite so that issues working on different suites never edit the same file (RFC-0008
 * §5.3).
 *
 * [Invariant] A suite's test class is named `<Name>ConformanceTest`, `<Name>` being [flatName] in
 * CamelCase, and calls [check] once with the result of every case of the suite. A case it cannot
 * run is reported as failed and stays listed. `AgentConformanceSuiteTest` requires every case to be
 * listed until that class exists; after that only this call guards the suite, so a review of such a
 * class checks that the call is there.
 */
object AgentKnownFailures {

    /** `direct_json/compiler` → `direct_json_compiler`. */
    fun flatName(suite: String): String = suite.replace('/', '_')

    fun file(suite: String): File =
        File(AgentConformanceSuite.vendoredDir, "known-failures/${flatName(suite)}.json")

    fun load(suite: String): Map<String, AgentKnownFailure> = parse(file(suite).readText())

    /**
     * @throws IllegalStateException when the text is not an object of entries with an integer
     *   `issue` and a text `reason`.
     */
    fun parse(text: String): Map<String, AgentKnownFailure> {
        val root =
            Json.parseToJsonElement(text) as? JsonObject
                ?: error("known failures must be a JSON object")
        return root.mapValues { (name, value) ->
            val entry = value as? JsonObject ?: error("known failure '$name' must be an object")
            val issue =
                (entry["issue"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
                    ?: error("known failure '$name' needs an integer issue number")
            val reason =
                (entry["reason"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            check(reason.isNotBlank()) { "known failure '$name' needs a reason" }
            AgentKnownFailure(issue, reason)
        }
    }

    /**
     * Every violation for [suite] given this run's results; empty when the list and the results
     * agree.
     */
    fun check(suite: String, passed: Set<String>, failed: Set<String>): List<String> =
        violations(
            AgentConformanceSuite.load(suite).map { it.name }.toSet(),
            load(suite).keys,
            passed,
            failed,
        )

    /**
     * The rules that keep a known-failures file a burn-down list (RFC-0008 §7).
     *
     * @param cases every case name of the suite.
     * @param listed the names in the suite's known-failures file.
     */
    fun violations(
        cases: Set<String>,
        listed: Set<String>,
        passed: Set<String>,
        failed: Set<String>,
    ): List<String> = buildList {
        (failed - listed).sorted().forEach { add("$it fails but is not a known failure") }
        (listed - cases).sorted().forEach { add("$it is listed but is not a case of the suite") }
        (listed intersect passed).sorted().forEach {
            add("$it now passes: remove it from the known failures")
        }
        (cases - passed - failed).sorted().forEach {
            add("$it was not run: a suite's test reports every case")
        }
    }
}
