package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertIs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** #1583: the `mutate_input` op edits the caller's record, never the model. */
class DataModelAdapterTest {

    private fun run(steps: String, initial: String = "{}"): CaseOutcome =
        try {
            DataModelAdapter.run(
                ConformanceCase(
                    file = "adapter-test",
                    raw =
                        Json.parseToJsonElement(
                            """{"name": "t", "action": "data_model", "initial": $initial,
                          "watch": ["/profile"], "steps": [$steps]}"""
                        ) as JsonObject,
                )
            )
        } catch (e: CaseFailure) {
            CaseOutcome.Fail(e.detail)
        }

    private val set =
        """{"op": "set", "path": "/profile", "value": {"name": "A", "roles": ["x"]}}"""

    private fun mutate(path: String, extra: String = "") =
        """{"op": "mutate_input", "path": "$path", "value": "M" $extra}"""

    @Test
    fun aMutationLeavesTheModelUnchangedAndNotifiesNobody() {
        val outcome =
            run(
                """$set, ${mutate("/name", ""","expect_notified": []""")},
                  {"op": "get", "path": "/profile", "expect": {"name": "A", "roles": ["x"]}}"""
            )
        assertIs<CaseOutcome.Pass>(outcome)
    }

    @Test
    fun theseDoNothing() {
        assertIs<CaseOutcome.Pass>(run(mutate("/name")), "before any set")
        assertIs<CaseOutcome.Pass>(
            run("""{"op": "set", "path": "/profile", "value": 7}, ${mutate("/a")}"""),
            "a primitive target",
        )
        assertIs<CaseOutcome.Pass>(run("$set, ${mutate("")}"), "an empty path")
        assertIs<CaseOutcome.Pass>(run("$set, ${mutate("/fresh")}"), "a new final key")
        assertIs<CaseOutcome.Pass>(run("$set, ${mutate("/roles/0")}"), "an in-range index")
    }

    @Test
    fun aMissingSegmentOrIndexOrUnknownKeyFailsTheCase() {
        assertIs<CaseOutcome.Fail>(run("$set, ${mutate("/missing/x")}"), "missing intermediate")
        assertIs<CaseOutcome.Fail>(run("$set, ${mutate("/roles/5")}"), "index out of range")
        assertIs<CaseOutcome.Fail>(
            run("$set, ${mutate("/name", ""","bogus": 1""")}"),
            "unknown key",
        )
    }
}
