package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

// `$defs.ThemeSpec.properties.motion` (RFC-0006 MD-1, MD-7). Only the keywords the runtime's
// ThemeSchema loads are used (type, properties, additionalProperties, enum, minimum, maximum,
// pattern); array item rules and the "no repetition" rule are enforced by validateThemeSpec.

private fun typed(type: String, extra: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject {
    put("type", JsonPrimitive(type))
    extra()
}

private fun ranged(type: String, min: Double, max: Double) =
    typed(type) {
        put("minimum", JsonPrimitive(min))
        put("maximum", JsonPrimitive(max))
    }

private fun closedObject(props: Map<String, JsonObject>) = buildJsonObject {
    put("type", JsonPrimitive("object"))
    put("properties", JsonObject(props))
    put("additionalProperties", JsonPrimitive(false))
}

/** A name-keyed map of at most 64 [entry] schemas. */
private fun namedMap(entry: JsonObject, description: String) = buildJsonObject {
    put("type", JsonPrimitive("object"))
    put("description", JsonPrimitive(description))
    put("additionalProperties", entry)
}

private val refProperty = typed("string")

private fun transitionProps(): Map<String, JsonObject> =
    mapOf("duration" to typed("string"), "easing" to typed("string"), "spring" to typed("string"))

private fun transitionSchema() = closedObject(transitionProps())

private fun enterExitSchema() =
    closedObject(
        mapOf(
            "presets" to
                typed("array") {
                    put(
                        "description",
                        JsonPrimitive(
                            "1 to 3 distinct presets, each 'fade', 'expand' (enter only), 'shrink' (exit only), " +
                                "'slide' as {\"type\":\"slide\",\"direction\":\"up|down|start|end\",\"distance\":0..1}, " +
                                "or 'scale' as {\"type\":\"scale\",\"from\":0.5..1} (enter) / {\"type\":\"scale\",\"to\":0.5..1} (exit)"
                        ),
                    )
                }
        ) + transitionProps()
    )

private fun componentSchema() =
    closedObject(
        mapOf(
            "transition" to transitionSchema(),
            "states" to
                namedMap(
                    transitionSchema(),
                    "Keys: hovered, focused, pressed, dragged, selected, error, disabled.",
                ),
            "enter" to enterExitSchema(),
            "exit" to enterExitSchema(),
        )
    )

internal fun motionSchema(): JsonObject =
    closedObject(
        mapOf(
            "durations" to
                namedMap(
                    closedObject(
                        mapOf("value" to ranged("integer", 0.0, 1000.0), "ref" to refProperty)
                    ),
                    "At most 64 durations in whole milliseconds; an entry is {value} or {ref}.",
                ),
            "easings" to
                namedMap(
                    closedObject(
                        mapOf(
                            "cubic" to
                                typed("array") {
                                    put(
                                        "description",
                                        JsonPrimitive(
                                            "Exactly 4 numbers [x1, y1, x2, y2]; x1 and x2 in 0..1, y1 and y2 in -0.5..1.5."
                                        ),
                                    )
                                },
                            "ref" to refProperty,
                        )
                    ),
                    "At most 64 cubic-Bezier easings; an entry is {cubic} or {ref}.",
                ),
            "springs" to
                namedMap(
                    closedObject(
                        mapOf(
                            "dampingRatio" to ranged("number", 0.5, 1.0),
                            "stiffness" to ranged("number", 200.0, 10000.0),
                            "ref" to refProperty,
                        )
                    ),
                    "At most 64 springs; an entry is {dampingRatio, stiffness} or {ref}.",
                ),
            "defaultTransition" to transitionSchema(),
            "components" to
                namedMap(
                    componentSchema(),
                    "At most 64 entries, keyed by component type name.",
                ),
        )
    )
