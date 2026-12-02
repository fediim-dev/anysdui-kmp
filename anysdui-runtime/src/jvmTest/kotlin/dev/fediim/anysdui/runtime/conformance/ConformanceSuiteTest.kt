package dev.fediim.anysdui.runtime.conformance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ConformanceSuiteTest {

    @Test
    fun basicCatalogResolvesToItsVendoredName() {
        val file =
            assertNotNull(ConformanceSuite.resolveUpstreamPath("catalogs/basic/v1/catalog.json"))
        assertEquals("basic_catalog.json", file.name)
    }

    @Test
    fun mcpCatalogResolvesToItsVendoredName() {
        val file =
            assertNotNull(ConformanceSuite.resolveUpstreamPath("catalogs/mcp/v1/catalog.json"))
        assertEquals("mcp_catalog.json", file.name)
    }

    @Test
    fun vegachartCatalogResolvesToItsVendoredName() {
        val file =
            assertNotNull(
                ConformanceSuite.resolveUpstreamPath("catalogs/vegachart/v1/catalog.json")
            )
        assertEquals("vegachart_catalog.json", file.name)
    }

    @Test
    fun theMcpCaseIsNotAKnownFailureAndTheBaselineIs33() {
        assertEquals(33, KnownFailures.baseline())
        assertEquals(
            false,
            KnownFailures.load().keys.any { "published_mcp_catalog" in it },
        )
    }

    @Test
    fun testDataResolvesUnderTheSuite() {
        assertNotNull(
            ConformanceSuite.resolveUpstreamPath(
                "conformance/test_data/validation_schema/test_v10_basic_validation_schema.json"
            )
        )
    }

    @Test
    fun pathEscapingContractIsRefused() {
        assertNull(ConformanceSuite.resolveUpstreamPath("conformance/../../settings.gradle.kts"))
        assertNull(ConformanceSuite.resolveUpstreamPath("test_data/../../../../etc/passwd"))
    }

    @Test
    fun unvendoredPathIsNull() {
        assertNull(
            ConformanceSuite.resolveUpstreamPath("specification/v0_9/catalogs/basic/catalog.json")
        )
    }

    @Test
    fun yamlNanAndInfinityLoadAsNumberLiterals() {
        val case =
            ConformanceSuite.loadAll().first {
                it.name == "test_agent_routing_non_json_argument_fails_locally"
            }

        fun amount(step: Int): JsonPrimitive =
            case.raw
                .getValue("steps")
                .jsonArray[step]
                .jsonObject
                .getValue("evaluate")
                .jsonObject
                .getValue("args")
                .jsonObject
                .getValue("amount")
                .jsonPrimitive

        for ((step, text) in listOf(0 to "NaN", 1 to "Infinity")) {
            assertFalse(amount(step).isString, "step $step loaded as a string")
            assertEquals(text, amount(step).content)
        }
    }
}
