package dev.fediim.anysdui.agent

import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * AGT-02, RFC-0008 §10.2 row 16: limits cannot be switched off or raised past the runtime's
 * depth guard.
 */
class AgentLimitsTest {

    private val withField: List<Pair<String, (Int) -> AgentLimits>> =
        listOf(
            "maxResponseChars" to { AgentLimits(maxResponseChars = it) },
            "maxBlockChars" to { AgentLimits(maxBlockChars = it) },
            "maxMessagesPerResponse" to { AgentLimits(maxMessagesPerResponse = it) },
            "maxComponentsPerSurface" to { AgentLimits(maxComponentsPerSurface = it) },
            "maxSurfaces" to { AgentLimits(maxSurfaces = it) },
            "maxJsonDepth" to { AgentLimits(maxJsonDepth = it) },
            "maxInlineCatalogs" to { AgentLimits(maxInlineCatalogs = it) },
            "maxCapabilitiesChars" to { AgentLimits(maxCapabilitiesChars = it) },
            "maxCatalogFileChars" to { AgentLimits(maxCatalogFileChars = it) },
            "maxPromptChars" to { AgentLimits(maxPromptChars = it) },
            "maxReportedErrors" to { AgentLimits(maxReportedErrors = it) },
            "maxRepairHintChars" to { AgentLimits(maxRepairHintChars = it) },
            "maxEchoedValueChars" to { AgentLimits(maxEchoedValueChars = it) },
            "maxDesignGuideChars" to { AgentLimits(maxDesignGuideChars = it) },
        )

    @Test
    fun defaultsConstructAndUseTheRuntimeDepth() {
        assertEquals(MAX_JSON_DEPTH, AgentLimits().maxJsonDepth)
        assertEquals(16_000, AgentLimits().maxDesignGuideChars)
    }

    @Test
    fun everyFieldRefusesZeroAndNegativeAndNamesItself() {
        assertEquals(14, withField.size)
        for ((name, build) in withField) {
            for (value in listOf(0, -1)) {
                val error =
                    assertFailsWith<IllegalArgumentException>("$name = $value") { build(value) }
                assertTrue(name in error.message.orEmpty(), "message names $name: ${error.message}")
            }
        }
    }

    @Test
    fun jsonDepthMayBeLoweredButNotRaised() {
        assertFailsWith<IllegalArgumentException> { AgentLimits(maxJsonDepth = MAX_JSON_DEPTH + 1) }
        assertEquals(65, MAX_JSON_DEPTH + 1)
        assertEquals(MAX_JSON_DEPTH, AgentLimits(maxJsonDepth = MAX_JSON_DEPTH).maxJsonDepth)
        assertEquals(8, AgentLimits(maxJsonDepth = 8).maxJsonDepth)
    }

    @Test
    fun copyCannotGoAroundTheChecks() {
        assertFailsWith<IllegalArgumentException> { AgentLimits().copy(maxSurfaces = 0) }
    }
}
