package dev.fediim.anysdui.agent.conformance

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Upstream `streamed_answer.yaml`: all 6 cases are reported, and each fails with the same cause.
 *
 * The suite tests upstream's `StreamedAnswer` (the optional `agent_renderer_app`), which the SDK
 * does not have and which needs a renderer processor the SDK may not depend on (RFC-0008 AD-6). The
 * cases are a standing deviation under #820 (L2). The handled keys are the schema's, so the printed
 * cause is the real one and no case can pass; when the type exists the key set narrows to what its
 * adapter reads.
 */
class StreamedAnswerConformanceTest {
    @Test
    fun streamedAnswerSuite() =
        CatalogConformance.runSuite(
            "streamed_answer",
            mapOf(
                "top" to setOf("name", "action", "args", "steps", "expect_close", "expect_error"),
                "args" to setOf("format", "catalog", "renderer_catalogs"),
                "steps[]" to setOf("input", "expect_parts", "expect_in_block"),
                "expect_error" to setOf("category"),
            ),
        ) { case ->
            assertEquals("stream_answer", case.action)
            FacadeConformance.requireDirectJson(CatalogConformance.args(case))
            fail(NO_STREAMED_ANSWER)
        }

    private companion object {
        const val NO_STREAMED_ANSWER =
            "standing deviation: the SDK has no StreamedAnswer (upstream agent_renderer_app); " +
                "RFC-0008 has no renderer processor (AD-6)"
    }
}
