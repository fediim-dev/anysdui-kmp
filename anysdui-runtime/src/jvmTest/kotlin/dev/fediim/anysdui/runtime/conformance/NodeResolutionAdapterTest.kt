package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertIs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** #1579: the `resolve_nodes` adapter passes what holds and fails, naming it, what does not. */
class NodeResolutionAdapterTest {

    private fun parse(text: String) = Json.parseToJsonElement(text) as JsonObject

    private val empty = parse("""{"catalog": "basic", "data": {}, "components": []}""")

    private val create =
        """{"op": "update_components",
        "components": [{"id": "root", "component": "Text", "text": "Hi"}]"""

    private val button =
        parse(
            """{"catalog": "basic", "data": {}, "components": [
              {"id": "root", "component": "Button", "child": "label",
               "action": {"event": {"name": "go"}}},
              {"id": "label", "component": "Text", "text": "x"}]}"""
        )

    private fun case(steps: String, expect: String = """{"nodes": {}}""") =
        ConformanceCase(
            "adapter-test",
            parse(
                """{"name": "t", "action": "resolve_nodes", "fixture": "x",
                  "expect": $expect, "steps": [$steps]}"""
            ),
        )

    private fun step(extra: String = "", expect: String) = "$create$extra, \"expect\": $expect}"

    /** What [CaseRunner] makes of [NodeResolutionAdapter.run]: a `CaseFailure` is a failure. */
    private fun outcome(
        steps: String,
        fixture: JsonObject = empty,
        expect: String = """{"nodes": {}}""",
        afterStep: (dev.fediim.anysdui.runtime.SurfaceState) -> Unit = {},
    ): CaseOutcome =
        try {
            NodeResolutionAdapter.run(case(steps, expect), fixture, afterStep)
        } catch (e: CaseFailure) {
            CaseOutcome.Fail(e.detail)
        }

    private fun failure(
        steps: String,
        fixture: JsonObject = empty,
        expect: String = """{"nodes": {}}""",
    ) = assertIs<CaseOutcome.Fail>(outcome(steps, fixture, expect)).detail

    private val root = """{"nodes": {"root": {}}, "emissions": {}"""

    @Test
    fun aCreatedNodeIsCountedByCreatedEmissionsAndARetainedOneIsNotNamed() {
        assertIs<CaseOutcome.Pass>(
            outcome(step(expect = """$root, "created_emissions": {"root": 0}}"""))
        )
        assertContains(
            failure(step(expect = """$root, "created_emissions": {"root": 1}}""")),
            "created_emissions 'root' is 0",
        )
        val second =
            """{"op": "update_components", "components": [{"id": "root", "component": "Text", "text": "Yo"}],
              "expect": {"nodes": {"root": {}}, "emissions": {"root": 1}, "created_emissions": {"root": 0}}}"""
        assertContains(
            failure(step(expect = "$root}") + "," + second),
            "was not created in this step",
        )
        val ok =
            """{"op": "update_components", "components": [{"id": "root", "component": "Text", "text": "Yo"}],
              "expect": {"nodes": {"root": {"props": {"text": {"value": "Yo", "writable": false}}}},
                "emissions": {"root": 1}, "same_nodes": ["root"]}}"""
        assertIs<CaseOutcome.Pass>(outcome(step(expect = "$root}") + "," + ok))
        val silent = ok.replace("\"root\": 1", "\"root\": 0")
        assertContains(failure(step(expect = "$root}") + "," + silent), "emissions 'root' is 1")
    }

    private val badKey =
        """{"op": "update_components", "components": [{"id": "root", "component": "Text",
          "text": "Hi", "metadata": {"extensions": {"bad-key": 1}}}], "expect":"""

    @Test
    fun errorsAreComparedWithTheErrorAsEncoded() {
        val none = """{"nodes": {}, "emissions": {}"""
        assertIs<CaseOutcome.Pass>(
            outcome(
                "$badKey $none, \"errors\": [{\"code\": \"VALIDATION_FAILED\", \"surfaceId\": \"s\"}]}}"
            )
        )
        assertContains(
            failure(
                "$badKey $none, \"errors\": [{\"code\": \"INTEGRITY_ERROR\", \"surfaceId\": \"s\"}]}}"
            ),
            "code is \"VALIDATION_FAILED\"",
        )
        assertContains(failure("$badKey $none}}"), "1 error(s)")
        assertContains(
            failure(
                "$badKey $none, \"errors\": [{\"code\": \"VALIDATION_FAILED\", \"path\": \"/x\"}]}}"
            ),
            "keys [path] cannot be verified",
        )
    }

    @Test
    fun whatTheAdapterCannotVerifyFailsNamingIt() {
        assertContains(
            failure(step(expect = """{"nodes": {"root": {}}}""")),
            "declares no emissions",
        )
        assertContains(
            failure(step(expect = "$root, \"replaced_nodes\": []}")),
            "expect keys [replaced_nodes]",
        )
        assertContains(
            failure("""{"op": "remove_component", "expect": $root}}"""),
            "op 'remove_component'",
        )
        assertContains(failure(step(", \"bogus\": 1", "$root}")), "keys [bogus]")
        assertContains(
            failure(step(expect = """{"nodes": {"root": {"data_path": "/x"}}, "emissions": {}}""")),
            "node 'root' data_path is '/', expected \"/x\"",
        )
        assertContains(
            failure(
                step(expect = """{"nodes": {"root": {"state": "pending"}}, "emissions": {}}""")
            ),
            "state \"pending\" cannot be verified",
        )
        assertContains(
            failure(step(expect = "$root}"), parse("""{"catalog": "basic", "surface": "maybe"}""")),
            "surface \"maybe\" cannot be verified",
        )
        val list =
            parse(
                """{"catalog": "basic", "data": {}, "components": [
                  {"id": "root", "component": "Column", "children": ["a"]},
                  {"id": "a", "component": "Text", "text": "x"}]}"""
            )
        assertContains(failure(step(expect = "$root}"), list), "list or nested slot")
    }

    @Test
    fun aWrongNodeAnExtraPositionAndAnExtraEventFail() {
        val wrongMetadata =
            """{"nodes": {"root": {"metadata": {"extensions": {"com_a": 2}}}}, "emissions": {}}"""
        assertContains(
            failure(
                """{"op": "update_components", "components": [{"id": "root", "component": "Text",
                  "text": "Hi", "metadata": {"extensions": {"com_a": 1}}}], "expect": $wrongMetadata}"""
            ),
            "metadata is",
        )
        assertContains(
            failure(step(expect = """{"nodes": {}, "emissions": {}}""")),
            "the live nodes are [root], expected []",
        )
        assertContains(
            failure(
                step(expect = """{"nodes": {"root": {}, "root/child": {}}, "emissions": {}}""")
            ),
            "expected [root, root/child]",
        )
        val invoke =
            """{"op": "invoke", "node": "root", "property": "action",
              "expect": {"nodes": {"root": {}, "root/child": {}}, "emissions": {}%s}}"""
        assertContains(
            failure(invoke.format(""), button, """{"nodes": {"root": {}, "root/child": {}}}"""),
            "1 event(s), expected 0",
        )
        assertIs<CaseOutcome.Pass>(
            outcome(
                invoke.format(""", "events": [{"name": "go", "source_component_id": "root"}]"""),
                button,
                """{"nodes": {"root": {}, "root/child": {}}}""",
            )
        )
    }

    @Test
    fun aRetainedNodeThatEmittedMustHaveSeenTheFinalProps() {
        val first = step(expect = "$root}")
        val second =
            """{"op": "update_components", "components": [{"id": "root", "component": "Text", "text": "Yo"}],
              "expect": {"nodes": {"root": {}}, "emissions": {"root": 1}}}"""
        assertIs<CaseOutcome.Pass>(outcome("$first,$second"))
        val detail =
            assertIs<CaseOutcome.Fail>(
                    outcome("$first,$second") { state ->
                        if (
                            state.components.getValue("root").props["text"].toString() == "\"Yo\""
                        ) {
                            state.mutableComponentsForTest()["root"] =
                                ComponentNode(
                                    "root",
                                    "Text",
                                    parse(
                                        """{"id": "root", "component": "Text", "text": "Other"}"""
                                    ),
                                )
                        }
                    }
                )
                .detail
        assertContains(detail, "last saw props")
    }

    // --- #1710: template rows, `write` and `set_data` ---

    private val people =
        parse(
            """{"catalog": "basic", "data": {"people": [{"name": "Ada"}, {"name": "Lin"}]},
              "components": [
              {"id": "root", "component": "Column", "children": {"componentId": "item", "path": "/people"}},
              {"id": "item", "component": "TextField", "label": "L", "value": {"@path": "name"}}]}"""
        )

    private val rows =
        """{"root": {"data_path": "/", "props": {"children": [{"node": "root/children/0"}, {"node": "root/children/1"}]}},
          "root/children/0": {"data_path": "/people/0", "props": {"value": {"value": "%s", "writable": true}}},
          "root/children/1": {"data_path": "/people/1", "props": {"value": {"value": "%s", "writable": true}}}}"""

    /** A data change re-emits only the template rows whose data changed: [emissions]. */
    private fun rowsStep(
        op: String,
        name0: String,
        name1: String,
        data: String,
        emissions: String = """{"root/children/0": 1}""",
    ) =
        """{$op, "expect": {"nodes": ${rows.format(name0, name1)}, "data": $data,
          "emissions": $emissions,
          "same_nodes": ["root", "root/children/0", "root/children/1"]}}"""

    private fun rowsOutcome(step: String) =
        outcome(step, people, """{"nodes": ${rows.format("Ada", "Lin")}}""")

    @Test
    fun aWriteThroughATemplateRowBindingLandsInThatRowsData() {
        val write =
            """"op": "write", "node": "root/children/0", "property": "value", "value": "Grace""""
        assertIs<CaseOutcome.Pass>(
            rowsOutcome(rowsStep(write, "Grace", "Lin", """{"/people/0/name": "Grace"}"""))
        )
        assertContains(
            assertIs<CaseOutcome.Fail>(
                    rowsOutcome(rowsStep(write, "Grace", "Lin", """{"/people/1/name": "Grace"}"""))
                )
                .detail,
            "data '/people/1/name' holds \"Lin\"",
        )
        assertContains(
            assertIs<CaseOutcome.Fail>(
                    rowsOutcome(
                        rowsStep(
                            write.replace("\"value\", \"value\"", "\"label\", \"value\""),
                            "Ada",
                            "Lin",
                            "{}",
                        )
                    )
                )
                .detail,
            "'root/children/0'.label is not writable",
        )
    }

    @Test
    fun aSetDataStepUpdatesTheBoundRow() {
        val set = """"op": "set_data", "path": "/people/1/name", "value": "Bo""""
        val row1 = """{"root/children/1": 1}"""
        assertIs<CaseOutcome.Pass>(
            rowsOutcome(rowsStep(set, "Ada", "Bo", """{"/people/1/name": "Bo"}""", row1))
        )
        assertContains(
            assertIs<CaseOutcome.Fail>(
                    rowsOutcome(rowsStep(set, "Ada", "Bo", """{"/people/1/name": "Lin"}""", row1))
                )
                .detail,
            "data '/people/1/name' holds \"Bo\"",
        )
    }

    @Test
    fun aSetDataStepWithTheUnchangedValueEmitsNothing() {
        val set = """"op": "set_data", "path": "/people/0/name", "value": "Ada""""
        assertIs<CaseOutcome.Pass>(
            rowsOutcome(rowsStep(set, "Ada", "Lin", """{"/people/0/name": "Ada"}""", "{}"))
        )
    }

    // --- #1583: `surface: false`, `process_messages` and `data` ---

    private val noSurface = parse("""{"catalog": "basic", "surface": false}""")

    private val basic = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"

    private val createMsg =
        """{"version": "1.0", "createSurface": {"surfaceId": "s", "catalogId": "$basic"}}"""

    private val componentsMsg =
        """{"version": "1.0", "updateComponents": {"surfaceId": "s", "components": [
          {"id": "root", "component": "Text", "text": {"@path": "/greeting"}}]}}"""

    private val dataMsg =
        """{"version": "1.0", "updateDataModel": {"surfaceId": "s", "path": "/greeting", "value": "Hi"}}"""

    private fun process(messages: String, expect: String) =
        """{"op": "process_messages", "messages": [$messages], "expect": $expect}"""

    @Test
    fun aFixtureWithoutASurfaceHoldsNoNodesAndNoDataUntilAStepCreatesOne() {
        val steps =
            process(
                "$createMsg,$componentsMsg,$dataMsg",
                """{"nodes": {"root": {}}, "emissions": {}, "created_emissions": {"root": 1}, "data": {"/greeting": "Hi"}}""",
            )
        assertIs<CaseOutcome.Pass>(outcome(steps, noSurface))
        assertContains(
            failure(steps, noSurface, """{"nodes": {"root": {}}}"""),
            "the live nodes are []",
        )
    }

    @Test
    fun threeEnvelopesSettleOneByOneAndOneInlineEnvelopeCreatesWithoutAnEmission() {
        val inline =
            """{"version": "1.0", "createSurface": {"surfaceId": "s", "catalogId": "$basic",
              "dataModel": {"greeting": "Hi"}, "components": [
                {"id": "root", "component": "Text", "text": {"@path": "/greeting"}}]}}"""
        assertIs<CaseOutcome.Pass>(
            outcome(
                process(
                    inline,
                    """{"nodes": {"root": {}}, "emissions": {}, "created_emissions": {"root": 0}}""",
                ),
                noSurface,
            )
        )
        assertContains(
            failure(
                process(
                    "$createMsg,$componentsMsg,$dataMsg",
                    """{"nodes": {"root": {}}, "emissions": {}, "created_emissions": {"root": 0}}""",
                ),
                noSurface,
            ),
            "created_emissions 'root' is 1",
        )
    }

    @Test
    fun aWrongOrAbsentDataValueFails() {
        val body = """"nodes": {"root": {}}, "emissions": {}"""
        val all = "$createMsg,$componentsMsg,$dataMsg"
        assertContains(
            failure(process(all, """{$body, "data": {"/greeting": "Yo"}}"""), noSurface),
            "data '/greeting' holds \"Hi\"",
        )
        assertContains(
            failure(process(all, """{$body, "data": {"/other": "Hi"}}"""), noSurface),
            "data '/other' holds null",
        )
    }
}
