package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * #1682: the case-level `features` tag list is validated and stripped once, in [CaseRunner.run].
 */
class CaseRunnerFeaturesTest {

    private fun caseWith(features: String?) =
        ConformanceCase(
            file = "adapter-test",
            raw =
                Json.parseToJsonElement(
                    """{"name": "t", "action": "process_messages", "strictMode": false,
                      ${features?.let { """"features": $it,""" } ?: ""}
                      "messages": [{"version": "1.0", "createSurface": {"surfaceId": "s",
                          "catalogId": "basic"}}],
                      "expect": {"surfaces": {"s": {"exists": true}}}}"""
                ) as JsonObject,
        )

    @Test
    fun validTagsAreStrippedAndTheCaseRuns() {
        assertIs<CaseOutcome.Pass>(CaseRunner.run(caseWith("""["F-CORE-01", "F-BP-12"]""")))
        assertIs<CaseOutcome.Pass>(CaseRunner.run(caseWith("[]")))
        assertIs<CaseOutcome.Pass>(CaseRunner.run(caseWith(null)))
    }

    @Test
    fun aMalformedTagFails() {
        for (tag in listOf("F-CORE-1", "F-XYZ-01", "f-core-01", "F-CORE-001", "")) {
            val fail = assertIs<CaseOutcome.Fail>(CaseRunner.run(caseWith("""["$tag"]""")), tag)
            assertTrue("feature" in fail.detail, fail.detail)
        }
    }

    @Test
    fun aNonArrayFails() {
        assertIs<CaseOutcome.Fail>(CaseRunner.run(caseWith(""""F-CORE-01"""")))
        assertIs<CaseOutcome.Fail>(CaseRunner.run(caseWith("{}")))
    }

    @Test
    fun aNonStringItemFails() {
        assertIs<CaseOutcome.Fail>(CaseRunner.run(caseWith("[1]")))
        assertIs<CaseOutcome.Fail>(CaseRunner.run(caseWith("""["F-CORE-01", null]""")))
    }
}
