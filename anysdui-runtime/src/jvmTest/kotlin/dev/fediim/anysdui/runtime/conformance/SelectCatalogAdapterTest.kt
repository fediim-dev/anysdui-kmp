package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.validation.CatalogResolution
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * #334: the `select_catalog` adapter checks every resolution against RFC-0004 A.4 and records it.
 */
class SelectCatalogAdapterTest {

    private fun case(argsExtra: String = "", expect: String = """"expectSelected": "chart"""") =
        ConformanceCase(
            "multi_catalog.yaml",
            Json.parseToJsonElement(
                    """
            {
              "name": "t", "action": "select_catalog", "catalog": {"protocolVersion": "1.0"},
              "args": {
                "surface": {"id": "s", "defaultCatalogId": "basic", "supportedCatalogIds": ["basic", "chart"]},
                "components": {
                  "c1": {"component": "Text"},
                  "c2": {"component": "LineChart", "catalogId": "chart"}
                }$argsExtra
              },
              $expect
            }
            """
                        .trimIndent()
                )
                .jsonObject,
        )

    @Test
    fun anUnknownArgsKeyFailsTheCase() {
        val outcome = CaseRunner.run(case(argsExtra = """, "functionMetadata": {}"""))
        assertEquals(CaseOutcome.Fail("args [functionMetadata] cannot be verified"), outcome)
    }

    @Test
    fun theEvidenceListsEveryResolution() {
        val outcome = assertIs<CaseOutcome.Pass>(SelectCatalogAdapter.run(case()))
        assertEquals("c1\u2192basic, c2\u2192chart", outcome.evidence)
    }

    @Test
    fun aResolutionThatDisagreesWithA4FailsTheCase() {
        val alwaysBasic: CatalogResolver = { _, _, _, _, _ -> CatalogResolution.Resolved("basic") }
        val failure = assertFailsWith<CaseFailure> { SelectCatalogAdapter.run(case(), alwaysBasic) }
        assertEquals("c2 resolved to 'basic', but RFC-0004 A.4 selects 'chart'", failure.detail)
    }
}
