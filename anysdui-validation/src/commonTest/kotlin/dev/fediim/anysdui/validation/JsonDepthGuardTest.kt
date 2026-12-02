package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** #387: what [exceedsJsonDepth] counts. */
class JsonDepthGuardTest {

    /** The frame cap never refuses a component the host's own nesting rule accepts. */
    @Test
    fun aFrameTheComponentDepthRuleAcceptsIsNeverRefused() {
        var deepestAccepted = 0
        for (depth in 1..80) {
            var nested: JsonElement = JsonPrimitive("x")
            repeat(depth) { nested = JsonArray(listOf(nested)) }
            val component = buildJsonObject {
                put("id", "c")
                put("component", "Text")
                put("text", nested)
            }
            if (
                ComponentIntegrity.messageErrors(
                        listOf(component),
                        "s",
                        MAX_COMPONENT_NESTING_DEPTH,
                        false,
                    )
                    .isNotEmpty()
            )
                continue
            deepestAccepted = depth
            val frame = buildJsonObject {
                put("version", "v1.0")
                putJsonObject("updateComponents") {
                    put("surfaceId", "s")
                    putJsonArray("components") { add(component) }
                }
            }
                .toString()
            assertFalse(exceedsJsonDepth(frame), "a component with a property $depth arrays deep")
        }
        assertTrue(
            deepestAccepted >= 40,
            "the component rule accepted nothing deeper than $deepestAccepted",
        )
    }
}
