package dev.fediim.anysdui.agent

import dev.fediim.anysdui.validation.MAX_JSON_DEPTH

/**
 * Bounds the agent SDK applies to untrusted input: model output, renderer capabilities and
 * catalogs.
 *
 * Each entry point that reads untrusted input takes its own instance; what each value bounds is in
 * RFC-0008 §4.9. Sizes are in characters, not bytes, so a transport's byte limits still apply after
 * them. [Invariant] Every value is positive and [maxJsonDepth] is at most [MAX_JSON_DEPTH]: the
 * runtime's depth guard is measured against the stack, so the depth may be lowered and never
 * raised. [maxDesignGuideChars] bounds one design guide text, in characters.
 *
 * @throws IllegalArgumentException naming the field, when a value is not positive or [maxJsonDepth]
 *   is too large.
 */
data class AgentLimits(
    val maxResponseChars: Int = 1_048_576,
    val maxBlockChars: Int = 262_144,
    val maxMessagesPerResponse: Int = 64,
    val maxComponentsPerSurface: Int = 200,
    val maxSurfaces: Int = 16,
    val maxJsonDepth: Int = MAX_JSON_DEPTH,
    val maxInlineCatalogs: Int = 8,
    val maxCapabilitiesChars: Int = 1_048_576,
    val maxCatalogFileChars: Int = 4_194_304,
    val maxPromptChars: Int = 2_097_152,
    val maxReportedErrors: Int = 20,
    val maxRepairHintChars: Int = 4_096,
    val maxEchoedValueChars: Int = 64,
    val maxDesignGuideChars: Int = 16_000,
) {
    init {
        mapOf(
                "maxResponseChars" to maxResponseChars,
                "maxBlockChars" to maxBlockChars,
                "maxMessagesPerResponse" to maxMessagesPerResponse,
                "maxComponentsPerSurface" to maxComponentsPerSurface,
                "maxSurfaces" to maxSurfaces,
                "maxJsonDepth" to maxJsonDepth,
                "maxInlineCatalogs" to maxInlineCatalogs,
                "maxCapabilitiesChars" to maxCapabilitiesChars,
                "maxCatalogFileChars" to maxCatalogFileChars,
                "maxPromptChars" to maxPromptChars,
                "maxReportedErrors" to maxReportedErrors,
                "maxRepairHintChars" to maxRepairHintChars,
                "maxEchoedValueChars" to maxEchoedValueChars,
                "maxDesignGuideChars" to maxDesignGuideChars,
            )
            .forEach { (name, value) ->
                require(value > 0) { "$name must be positive, got $value" }
            }
        require(maxJsonDepth <= MAX_JSON_DEPTH) {
            "maxJsonDepth must be at most $MAX_JSON_DEPTH, got $maxJsonDepth"
        }
    }
}
