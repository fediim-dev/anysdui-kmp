package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * #377: the `get_renderer_capabilities` adapter builds the object with `a2uiRendererCapabilities`.
 */
class RendererCapabilitiesAdapterTest {

    private fun case(
        catalogs: String = """[{"catalogId": "cat-v10", "protocolVersion": "1.0"}]""",
        args: String = """{"includeInlineCatalogs": false, "version": "1.0"}""",
        expect: String = """{"1.0": {"supportedCatalogIds": ["cat-v10"]}}""",
        extra: String = "",
    ) =
        ConformanceCase(
            "message_processor_v1_0.yaml",
            Json.parseToJsonElement(
                    """{"name": "t", "action": "get_renderer_capabilities", "catalogs": $catalogs,
                        "args": $args, "expect": $expect $extra}"""
                )
                .jsonObject,
        )

    @Test
    fun theUpstreamShapePassesWithTheBuiltObjectAsEvidence() {
        val outcome = assertIs<CaseOutcome.Pass>(CaseRunner.run(case()))

        assertEquals("""built {"1.0":{"supportedCatalogIds":["cat-v10"]}}""", outcome.evidence)
    }

    @Test
    fun anIdTheCaseDoesNotHoldFails() {
        val outcome =
            CaseRunner.run(
                case(expect = """{"1.0": {"supportedCatalogIds": ["cat-v10", "other"]}}""")
            )

        assertContains(assertIs<CaseOutcome.Fail>(outcome).detail, "built")
    }

    @Test
    fun anotherVersionFails() {
        val outcome = CaseRunner.run(case(args = """{"version": "v0.9"}"""))

        assertContains(assertIs<CaseOutcome.Fail>(outcome).detail, "not 1.0")
    }

    @Test
    fun includeInlineCatalogsFillsInlineCatalogs() {
        val outcome =
            CaseRunner.run(
                case(
                    args = """{"includeInlineCatalogs": true, "version": "1.0"}""",
                    expect =
                        """{"1.0": {"supportedCatalogIds": ["cat-v10"], "inlineCatalogs": [{"catalogId": "cat-v10", "protocolVersion": "1.0"}]}}""",
                )
            )

        assertIs<CaseOutcome.Pass>(outcome)
    }

    @Test
    fun anUnknownKeyFails() {
        val outcome = CaseRunner.run(case(extra = """, "surprise": 1"""))

        assertEquals(
            CaseOutcome.Fail("case keys [surprise] cannot be verified"),
            outcome,
        )
    }
}
