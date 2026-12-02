package dev.fediim.anysdui.processor

import kotlinx.serialization.json.*

// The linear, radial and sweep BrushRef branches as TokenRefDefs.kt held them before #1414 moved
// them (copied from the base commit); CustomShaderBrushRefDefTest compares the moved builders.
internal fun preMoveGradientBranches(): JsonArray = buildJsonArray {
    add(
        buildJsonObject {
            put("type", JsonPrimitive("object"))
            put(
                "properties",
                buildJsonObject {
                    put(
                        "type",
                        buildJsonObject {
                            put("const", JsonPrimitive("linearGradient"))
                        },
                    )
                    put(
                        "colors",
                        buildJsonObject {
                            put("type", JsonPrimitive("array"))
                            put(
                                "items",
                                buildJsonObject {
                                    put("\$ref", JsonPrimitive("#/\$defs/ColorRef"))
                                },
                            )
                            put("minItems", JsonPrimitive(2))
                        },
                    )
                    put(
                        "stops",
                        buildJsonObject {
                            put("type", JsonPrimitive("array"))
                            put(
                                "items",
                                buildJsonObject {
                                    put("type", JsonPrimitive("number"))
                                    put("minimum", JsonPrimitive(0.0))
                                    put("maximum", JsonPrimitive(1.0))
                                },
                            )
                        },
                    )
                    put(
                        "angleDegrees",
                        buildJsonObject {
                            put("type", JsonPrimitive("number"))
                            put(
                                "description",
                                JsonPrimitive(
                                    "CSS linear-gradient angle in degrees: 0 points up, 90 points right, clockwise. Used only when startX, startY, endX and endY are all absent."
                                ),
                            )
                        },
                    )
                    put(
                        "startX",
                        buildJsonObject { put("type", JsonPrimitive("number")) },
                    )
                    put(
                        "startY",
                        buildJsonObject { put("type", JsonPrimitive("number")) },
                    )
                    put(
                        "endX",
                        buildJsonObject { put("type", JsonPrimitive("number")) },
                    )
                    put(
                        "endY",
                        buildJsonObject { put("type", JsonPrimitive("number")) },
                    )
                },
            )
            put(
                "required",
                buildJsonArray {
                    add(JsonPrimitive("type"))
                    add(JsonPrimitive("colors"))
                },
            )
            put("additionalProperties", JsonPrimitive(false))
        }
    )
    add(
        buildJsonObject {
            put("type", JsonPrimitive("object"))
            put(
                "properties",
                buildJsonObject {
                    put(
                        "type",
                        buildJsonObject {
                            put("const", JsonPrimitive("radialGradient"))
                        },
                    )
                    put(
                        "colors",
                        buildJsonObject {
                            put("type", JsonPrimitive("array"))
                            put(
                                "items",
                                buildJsonObject {
                                    put("\$ref", JsonPrimitive("#/\$defs/ColorRef"))
                                },
                            )
                            put("minItems", JsonPrimitive(2))
                        },
                    )
                    put(
                        "stops",
                        buildJsonObject {
                            put("type", JsonPrimitive("array"))
                            put(
                                "items",
                                buildJsonObject {
                                    put("type", JsonPrimitive("number"))
                                    put("minimum", JsonPrimitive(0.0))
                                    put("maximum", JsonPrimitive(1.0))
                                },
                            )
                        },
                    )
                    put(
                        "radius",
                        buildJsonObject {
                            put("type", JsonPrimitive("number"))
                            put("minimum", JsonPrimitive(0))
                        },
                    )
                    put(
                        "centerX",
                        buildJsonObject { put("type", JsonPrimitive("number")) },
                    )
                    put(
                        "centerY",
                        buildJsonObject { put("type", JsonPrimitive("number")) },
                    )
                },
            )
            put(
                "required",
                buildJsonArray {
                    add(JsonPrimitive("type"))
                    add(JsonPrimitive("colors"))
                },
            )
            put("additionalProperties", JsonPrimitive(false))
        }
    )
    add(
        buildJsonObject {
            put("type", JsonPrimitive("object"))
            put(
                "properties",
                buildJsonObject {
                    put(
                        "type",
                        buildJsonObject {
                            put("const", JsonPrimitive("sweepGradient"))
                        },
                    )
                    put(
                        "colors",
                        buildJsonObject {
                            put("type", JsonPrimitive("array"))
                            put(
                                "items",
                                buildJsonObject {
                                    put("\$ref", JsonPrimitive("#/\$defs/ColorRef"))
                                },
                            )
                            put("minItems", JsonPrimitive(2))
                        },
                    )
                    put(
                        "stops",
                        buildJsonObject {
                            put("type", JsonPrimitive("array"))
                            put(
                                "items",
                                buildJsonObject {
                                    put("type", JsonPrimitive("number"))
                                    put("minimum", JsonPrimitive(0.0))
                                    put("maximum", JsonPrimitive(1.0))
                                },
                            )
                        },
                    )
                    put(
                        "centerX",
                        buildJsonObject { put("type", JsonPrimitive("number")) },
                    )
                    put(
                        "centerY",
                        buildJsonObject { put("type", JsonPrimitive("number")) },
                    )
                },
            )
            put(
                "required",
                buildJsonArray {
                    add(JsonPrimitive("type"))
                    add(JsonPrimitive("colors"))
                },
            )
            put("additionalProperties", JsonPrimitive(false))
        }
    )
}
