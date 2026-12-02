package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

/**
 * The `graphicsLayer` branch of the `ModifierOps` `anyOf`: `type` plus 17 optional fields, with
 * `additionalProperties:false` and no `required`.
 *
 * [Invariant] `alpha` is 0..1 and `cameraDistance` is above 0 (`exclusiveMinimum`). The shadow
 * elevation, colours and shape use the shared `ElevationRef`, `ColorRef` and `ShapeRef`;
 * `compositingStrategy` is an `enum`. Mirrors the validator in `GraphicsLayerOpValidation`.
 */
internal fun graphicsLayerOpDef(): JsonObject = buildJsonObject {
    put(
        "description",
        JsonPrimitive(
            "One graphics layer: rotations in degrees (rotationZ clockwise); translations and shadowElevation in dp; transformOrigin as a fraction of the size."
        ),
    )
    put(
        "properties",
        buildJsonObject {
            put("type", buildJsonObject { put("const", JsonPrimitive("graphicsLayer")) })
            for (name in
                listOf(
                    "scaleX",
                    "scaleY",
                    "rotationX",
                    "rotationY",
                    "rotationZ",
                    "translationX",
                    "translationY",
                )) {
                put(name, numberDef())
            }
            put(
                "alpha",
                buildJsonObject {
                    put("type", JsonPrimitive("number"))
                    put("minimum", JsonPrimitive(0))
                    put("maximum", JsonPrimitive(1))
                },
            )
            put("shadowElevation", refDef("ElevationRef"))
            put("ambientShadowColor", refDef("ColorRef"))
            put("spotShadowColor", refDef("ColorRef"))
            put(
                "cameraDistance",
                buildJsonObject {
                    put("type", JsonPrimitive("number"))
                    put("exclusiveMinimum", JsonPrimitive(0))
                },
            )
            put("transformOriginX", numberDef())
            put("transformOriginY", numberDef())
            put("shape", refDef("ShapeRef"))
            put("clip", buildJsonObject { put("type", JsonPrimitive("boolean")) })
            put(
                "compositingStrategy",
                buildJsonObject {
                    put("type", JsonPrimitive("string"))
                    put(
                        "enum",
                        buildJsonArray {
                            add(JsonPrimitive("auto"))
                            add(JsonPrimitive("offscreen"))
                            add(JsonPrimitive("modulateAlpha"))
                        },
                    )
                },
            )
        },
    )
    put("additionalProperties", JsonPrimitive(false))
}

private fun numberDef(): JsonObject = buildJsonObject { put("type", JsonPrimitive("number")) }

private fun refDef(name: String): JsonObject = buildJsonObject {
    put("\$ref", JsonPrimitive("#/\$defs/$name"))
}
