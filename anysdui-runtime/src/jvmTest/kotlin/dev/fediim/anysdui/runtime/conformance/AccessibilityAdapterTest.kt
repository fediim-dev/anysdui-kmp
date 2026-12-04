package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertIs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * #336: the `accessibility_check` adapter compares the derived semantics and fails what it cannot
 * verify.
 */
class AccessibilityAdapterTest {

    private fun case(
        accessibility: String = """{"label": "Alert", "live": "polite"}""",
        component: String = "Text",
        assertions: String =
            """{"axeCore": ["aria-valid-attr-value"], "accessibilityTree": {"t": {"label": "Alert", "live": "polite"}}}""",
    ) =
        ConformanceCase(
            "accessibility.yaml",
            Json.parseToJsonElement(
                    """
            {
              "name": "t", "action": "accessibility_check", "protocolVersion": "1.0",
              "catalogPath": "catalogs/basic/v1/catalog.json",
              "surface": {
                "id": "root", "component": "Column", "children": ["t"],
                "components": {"t": {"component": "$component", "text": "x", "@accessibility": $accessibility}}
              },
              "assertions": $assertions
            }
            """
                        .trimIndent()
                )
                .jsonObject,
        )

    private fun failure(case: ConformanceCase) =
        assertIs<CaseOutcome.Fail>(CaseRunner.run(case)).detail

    @Test
    fun aMatchingTreePassesAndTheEvidenceNamesTheAxeRulesAsNotRun() {
        val evidence = assertIs<CaseOutcome.Pass>(CaseRunner.run(case())).evidence
        assertContains(evidence, """"t":{"label":"Alert","live":"polite"}""")
        assertContains(evidence, "axeCore not run (no DOM): [\"aria-valid-attr-value\"]")
    }

    @Test
    fun aWrongLiveValueFails() {
        val assertions = """{"accessibilityTree": {"t": {"live": "assertive"}}}"""
        assertContains(
            failure(case(assertions = assertions)),
            "'t'.live is \"polite\", expected \"assertive\"",
        )
    }

    @Test
    fun anUndeclaredAccessibilityKeyFailsValidation() {
        assertContains(
            failure(case(accessibility = """{"label": "Alert", "role": "alert"}""")),
            "accessibility attributes fail STRICT validation",
        )
    }

    @Test
    fun aRoleAssertionNeedsRendererSemantics() {
        val assertions = """{"accessibilityTree": {"t": {"role": "button"}}}"""
        assertContains(
            failure(case(assertions = assertions)),
            "'t'.role needs component-renderer semantics",
        )
    }

    @Test
    fun aBindingExpectationAgainstALiteralAttributeFails() {
        val assertions = """{"accessibilityTree": {"t": {"label": {"@path": "/l"}}}}"""
        assertContains(failure(case(assertions = assertions)), "expected the binding")
    }

    @Test
    fun aBoundAttributeFollowsTheDataModel() {
        val bound =
            case(
                accessibility = """{"hidden": {"@path": "/h"}}""",
                assertions = """{"accessibilityTree": {"t": {"hidden": {"@path": "/h"}}}}""",
            )
        assertIs<CaseOutcome.Pass>(CaseRunner.run(bound))
    }

    /** Upstream states the expected binding as `{path}`; the attribute it binds is `{"@path"}`. */
    @Test
    fun anAssertionStatedAsPathExpectsTheAtPathBinding() {
        val accessibility = """{"hidden": {"@path": "/h"}}"""
        val matching =
            case(
                accessibility = accessibility,
                assertions = """{"accessibilityTree": {"t": {"hidden": {"path": "/h"}}}}""",
            )
        assertIs<CaseOutcome.Pass>(CaseRunner.run(matching))
        val otherPath =
            case(
                accessibility = accessibility,
                assertions = """{"accessibilityTree": {"t": {"hidden": {"path": "/other"}}}}""",
            )
        assertContains(failure(otherPath), "expected the binding")
    }

    @Test
    fun axeCoreAloneFails() {
        assertContains(
            failure(case(assertions = """{"axeCore": ["button-name"]}""")),
            "assertions declare no accessibilityTree",
        )
    }

    @Test
    fun anEmptyTreeOrAnIdWithNoKeyFails() {
        assertContains(
            failure(case(assertions = """{"accessibilityTree": {}}""")),
            "accessibilityTree asserts no component",
        )
        assertContains(
            failure(case(assertions = """{"accessibilityTree": {"t": {}}}""")),
            "'t' asserts no accessibility key",
        )
    }

    @Test
    fun anAssertedComponentThatWasNeverValidatedFails() {
        assertContains(
            failure(case(component = "Container")),
            "asserted component 't' was not validated",
        )
    }

    /**
     * `validationResult` keys compare exactly: an expectation that omits the observed `code` fails.
     */
    @Test
    fun aValidationResultExpectationThatOmitsTheCodeFails() {
        val validate =
            ConformanceCase(
                "validation_result.yaml",
                Json.parseToJsonElement(
                        """
                        {
                          "name": "t", "action": "validate", "catalog": {"protocolVersion": "1.0"},
                          "steps": [{"payload": [{"version": "1.0", "createSurface": {
                            "surfaceId": "s", "catalogId": "basic", "dataModel": {"email": "nope"},
                            "components": [{"id": "root", "component": "TextField", "label": "Email", "value": {"@path": "/email"},
                              "checks": [{"condition": {"@call": "email", "args": {"value": {"@path": "/email"}}}}]}]
                          }}]}],
                          "expect": {"surfaces": {"s": {"validationResult": {"root": {
                            "valid": false, "message": "Please enter a valid email address (e.g. user@example.com).", "severity": "error"
                          }}}}}
                        }
                        """
                            .trimIndent()
                    )
                    .jsonObject,
            )
        assertContains(failure(validate), "validationResult is")
    }

    @Test
    fun aValidationResultExpectationThatIsNotAnObjectFails() {
        val validate =
            ConformanceCase(
                "validation_result.yaml",
                Json.parseToJsonElement(
                        """
                        {
                          "name": "t", "action": "validate", "catalog": {"protocolVersion": "1.0"},
                          "steps": [{"payload": [{"version": "1.0", "createSurface": {
                            "surfaceId": "s", "catalogId": "basic",
                            "components": [{"id": "root", "component": "Text", "text": "x"}]
                          }}]}],
                          "expect": {"surfaces": {"s": {"validationResult": ["root"]}}}
                        }
                        """
                            .trimIndent()
                    )
                    .jsonObject,
            )
        assertContains(failure(validate), "unsupported validationResult expectation")
    }

    private val renderedSurface =
        """{"version": "1.0", "createSurface": {"surfaceId": "a", "catalogId": "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json",
          "dataModel": {"label": "Dynamic"},
          "components": [
            {"id": "root", "component": "Column", "children": ["btn", "status"]},
            {"id": "btn", "component": "Button", "child": "btn_label", "action": {"event": {"name": "tap"}},
              "accessibility": {"label": {"@path": "/label"}, "description": "Does it"}},
            {"id": "btn_label", "component": "Text", "text": "Go"},
            {"id": "status", "component": "Text", "text": "Ok", "@accessibility": {"live": "polite"}}
          ]}}"""

    private fun rendered(tree: String, extra: String = "") =
        ConformanceCase(
            "accessibility.yaml",
            Json.parseToJsonElement(
                    """
            {"name": "t", "action": "accessibility_check", "protocolVersion": "1.0",
             "catalogPath": "catalogs/basic/v1/catalog.json",
             "messages": [$renderedSurface] $extra,
             "assertions": {"axeCore": ["button-name"], "accessibilityTree": $tree}}
            """
                )
                .jsonObject,
        )

    @Test
    fun aRenderedMountPassesOnTheRoleTheRendererGives() {
        val outcome =
            CaseRunner.run(
                rendered(
                    """{"btn": {"role": "button", "label": "Dynamic", "description": "Does it"}, "status": {"live": "polite"}}"""
                )
            )
        assertIs<CaseOutcome.Pass>(outcome)
    }

    @Test
    fun aRenderedMountFailsOnAWrongRole() {
        assertContains(
            failure(rendered("""{"btn": {"role": "checkbox"}}""")),
            "'btn'.role is \"button\", expected \"checkbox\"",
        )
    }

    @Test
    fun aRenderedMountFailsOnAWrongDescriptionAndAWrongLive() {
        assertContains(
            failure(rendered("""{"btn": {"description": "Nope"}}""")),
            "'btn'.description",
        )
        assertContains(failure(rendered("""{"status": {"live": "assertive"}}""")), "'status'.live")
    }

    @Test
    fun aStepsCaseJudgesEachStep() {
        val step = """{"messages": [$renderedSurface], "assertions": {"accessibilityTree": %s}}"""
        val update =
            """{"messages": [{"version": "1.0", "updateDataModel": {"surfaceId": "a", "path": "/label", "value": "Later"}}], "assertions": {"accessibilityTree": %s}}"""
        fun steps(first: String, second: String) =
            ConformanceCase(
                "accessibility.yaml",
                Json.parseToJsonElement(
                        """{"name": "t", "action": "accessibility_check", "protocolVersion": "1.0",
                        "catalogPath": "catalogs/basic/v1/catalog.json",
                        "steps": [${step.format(first)}, ${update.format(second)}]}"""
                    )
                    .jsonObject,
            )
        assertIs<CaseOutcome.Pass>(
            CaseRunner.run(
                steps("""{"btn": {"label": "Dynamic"}}""", """{"btn": {"label": "Later"}}""")
            )
        )
        assertContains(
            failure(
                steps("""{"btn": {"label": "Dynamic"}}""", """{"btn": {"label": "Dynamic"}}""")
            ),
            "'btn'.label is \"Later\"",
        )
    }

    @Test
    fun aTopLevelPathAssertionStillRequiresTheBinding() {
        val keys = ""","surface": {"id": "root", "component": "Column"}"""
        val bound = rendered("""{"btn": {"label": {"path": "/label"}}}""", keys)
        assertIs<CaseOutcome.Pass>(CaseRunner.run(bound))
        assertContains(
            failure(rendered("""{"status": {"live": {"path": "/live"}}}""", keys)),
            "expected the binding",
        )
    }
}
