package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.validation.CheckResult
import dev.fediim.anysdui.validation.CheckSeverity
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The `isValid`, `validationErrors` and `validationResults` of one component, projected from its
 * failing [CheckResult]s (`RenderScope.checkResults`) as upstream's binder does (I2).
 *
 * [Invariant] A result with no severity counts as an error, and is written with severity "error".
 * [Invariant] Shared by the surface-level and the render-level harness readers; never duplicate it.
 */
internal object ValidationProjection {

    /** The projected value of [key], or null when [key] is not one of the three validation keys. */
    fun read(key: String, results: List<CheckResult>): JsonElement? =
        when (key) {
            "isValid" -> JsonPrimitive(results.none { severity(it) == CheckSeverity.ERROR })
            "validationErrors" ->
                JsonArray(
                    results
                        .filter { severity(it) == CheckSeverity.ERROR }
                        .mapNotNull { it.message }
                        .map(::JsonPrimitive)
                )
            "validationResults" ->
                JsonArray(
                    results.map { r ->
                        buildJsonObject {
                            put("valid", false)
                            r.code?.let { put("code", it) }
                            r.message?.let { put("message", it) }
                            put("severity", severity(r).name.lowercase())
                        }
                    }
                )
            else -> null
        }

    private fun severity(result: CheckResult): CheckSeverity =
        result.severity ?: CheckSeverity.ERROR
}
