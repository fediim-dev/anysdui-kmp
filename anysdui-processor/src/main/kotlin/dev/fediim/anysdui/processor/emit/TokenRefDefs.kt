package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

// Extension-types `$defs` for token references: ColorRef through TextStyleOverride.

/** Token-reference enums list exactly the catalog's `@SduiTheme` tokens passed in. */
internal fun JsonObjectBuilder.putTokenRefDefs(
    colorTokens: List<String>,
    typographyTokens: List<String>,
    iconTokens: List<String>,
    shapeTokens: List<String>,
) {
    put(
        "ColorRef",
        buildJsonObject {
            put("type", JsonPrimitive("object"))
            put(
                "properties",
                buildJsonObject {
                    put("type", buildJsonObject { put("const", JsonPrimitive("color")) })
                    put(
                        "value",
                        buildJsonObject {
                            put(
                                "oneOf",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put(
                                                "enum",
                                                buildJsonArray {
                                                    colorTokens.forEach { add(JsonPrimitive(it)) }
                                                },
                                            )
                                        }
                                    )
                                    add(
                                        buildJsonObject {
                                            put("type", JsonPrimitive("string"))
                                            put(
                                                "pattern",
                                                JsonPrimitive("^#([A-Fa-f0-9]{6}|[A-Fa-f0-9]{8})$"),
                                            )
                                        }
                                    )
                                },
                            )
                        },
                    )
                    put(
                        "alpha",
                        buildJsonObject {
                            put("type", JsonPrimitive("number"))
                            put("minimum", JsonPrimitive(0.0))
                            put("maximum", JsonPrimitive(1.0))
                        },
                    )
                },
            )
            put(
                "required",
                buildJsonArray {
                    add(JsonPrimitive("type"))
                    add(JsonPrimitive("value"))
                },
            )
        },
    )
    put(
        "TypographyRef",
        buildJsonObject {
            put("type", JsonPrimitive("object"))
            put(
                "properties",
                buildJsonObject {
                    put("type", buildJsonObject { put("const", JsonPrimitive("typography")) })
                    put(
                        "value",
                        buildJsonObject {
                            put(
                                "enum",
                                buildJsonArray {
                                    typographyTokens.forEach { add(JsonPrimitive(it)) }
                                },
                            )
                        },
                    )
                },
            )
            put(
                "required",
                buildJsonArray {
                    add(JsonPrimitive("type"))
                    add(JsonPrimitive("value"))
                },
            )
        },
    )
    put(
        "IconRef",
        buildJsonObject {
            put("type", JsonPrimitive("object"))
            put(
                "properties",
                buildJsonObject {
                    put("type", buildJsonObject { put("const", JsonPrimitive("icon")) })
                    put(
                        "value",
                        buildJsonObject {
                            put(
                                "enum",
                                buildJsonArray {
                                    iconTokens.forEach { add(JsonPrimitive(it)) }
                                },
                            )
                        },
                    )
                },
            )
            put(
                "required",
                buildJsonArray {
                    add(JsonPrimitive("type"))
                    add(JsonPrimitive("value"))
                },
            )
        },
    )
    put(
        "DimenRef",
        buildJsonObject {
            put(
                "oneOf",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", JsonPrimitive("number"))
                            put("minimum", JsonPrimitive(0))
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
                                        buildJsonObject { put("const", JsonPrimitive("dimen")) },
                                    )
                                    put(
                                        "value",
                                        buildJsonObject { put("type", JsonPrimitive("string")) },
                                    )
                                },
                            )
                            put(
                                "required",
                                buildJsonArray {
                                    add(JsonPrimitive("type"))
                                    add(JsonPrimitive("value"))
                                },
                            )
                            put("additionalProperties", JsonPrimitive(false))
                        }
                    )
                },
            )
        },
    )
    put(
        "ShapeRef",
        buildJsonObject {
            put(
                "oneOf",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put(
                                "properties",
                                buildJsonObject {
                                    put(
                                        "type",
                                        buildJsonObject { put("const", JsonPrimitive("shape")) },
                                    )
                                    put(
                                        "value",
                                        buildJsonObject {
                                            if (shapeTokens.isNotEmpty()) {
                                                put(
                                                    "enum",
                                                    buildJsonArray {
                                                        shapeTokens.forEach {
                                                            add(JsonPrimitive(it))
                                                        }
                                                    },
                                                )
                                            } else {
                                                put("type", JsonPrimitive("string"))
                                            }
                                        },
                                    )
                                },
                            )
                            put(
                                "required",
                                buildJsonArray {
                                    add(JsonPrimitive("type"))
                                    add(JsonPrimitive("value"))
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
                                            put("const", JsonPrimitive("roundedCorner"))
                                        },
                                    )
                                    put(
                                        "all",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0))
                                        },
                                    )
                                    put(
                                        "topStart",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0))
                                        },
                                    )
                                    put(
                                        "topEnd",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0))
                                        },
                                    )
                                    put(
                                        "bottomEnd",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0))
                                        },
                                    )
                                    put(
                                        "bottomStart",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0))
                                        },
                                    )
                                },
                            )
                            put(
                                "required",
                                buildJsonArray {
                                    add(JsonPrimitive("type"))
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
                                        buildJsonObject { put("const", JsonPrimitive("circle")) },
                                    )
                                },
                            )
                            put(
                                "required",
                                buildJsonArray {
                                    add(JsonPrimitive("type"))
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
                                            put("const", JsonPrimitive("rectangle"))
                                        },
                                    )
                                },
                            )
                            put(
                                "required",
                                buildJsonArray {
                                    add(JsonPrimitive("type"))
                                },
                            )
                            put("additionalProperties", JsonPrimitive(false))
                        }
                    )
                },
            )
        },
    )
    put(
        "ElevationRef",
        buildJsonObject {
            put(
                "oneOf",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", JsonPrimitive("number"))
                            put("minimum", JsonPrimitive(0))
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
                                            put("const", JsonPrimitive("elevation"))
                                        },
                                    )
                                    put(
                                        "value",
                                        buildJsonObject { put("type", JsonPrimitive("string")) },
                                    )
                                },
                            )
                            put(
                                "required",
                                buildJsonArray {
                                    add(JsonPrimitive("type"))
                                    add(JsonPrimitive("value"))
                                },
                            )
                            put("additionalProperties", JsonPrimitive(false))
                        }
                    )
                },
            )
        },
    )
    put(
        "BrushRef",
        buildJsonObject {
            put(
                "oneOf",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put(
                                "properties",
                                buildJsonObject {
                                    put(
                                        "type",
                                        buildJsonObject { put("const", JsonPrimitive("solid")) },
                                    )
                                    put(
                                        "color",
                                        buildJsonObject {
                                            put("\$ref", JsonPrimitive("#/\$defs/ColorRef"))
                                        },
                                    )
                                },
                            )
                            put(
                                "required",
                                buildJsonArray {
                                    add(JsonPrimitive("type"))
                                    add(JsonPrimitive("color"))
                                },
                            )
                            put("additionalProperties", JsonPrimitive(false))
                        }
                    )
                    add(linearGradientRefBranch())
                    add(radialGradientRefBranch())
                    add(sweepGradientRefBranch())
                    add(shaderBrushRefBranch())
                    add(customShaderBrushRefBranch())
                    add(meshGradientRefBranch())
                },
            )
        },
    )
    put(
        "BorderRef",
        buildJsonObject {
            put("type", JsonPrimitive("object"))
            put(
                "properties",
                buildJsonObject {
                    put(
                        "width",
                        buildJsonObject {
                            put("type", JsonPrimitive("number"))
                            put("minimum", JsonPrimitive(0))
                        },
                    )
                    put(
                        "color",
                        buildJsonObject { put("\$ref", JsonPrimitive("#/\$defs/ColorRef")) },
                    )
                    put(
                        "brush",
                        buildJsonObject { put("\$ref", JsonPrimitive("#/\$defs/BrushRef")) },
                    )
                },
            )
            put(
                "required",
                buildJsonArray {
                    add(JsonPrimitive("width"))
                },
            )
            put("additionalProperties", JsonPrimitive(false))
        },
    )
    put(
        "FontWeightRef",
        buildJsonObject {
            put("type", JsonPrimitive("integer"))
            put("minimum", JsonPrimitive(100))
            put("maximum", JsonPrimitive(900))
        },
    )
    put(
        "TextStyleOverride",
        buildJsonObject {
            put("type", JsonPrimitive("object"))
            put(
                "properties",
                buildJsonObject {
                    put(
                        "base",
                        buildJsonObject { put("\$ref", JsonPrimitive("#/\$defs/TypographyRef")) },
                    )
                    put(
                        "color",
                        buildJsonObject { put("\$ref", JsonPrimitive("#/\$defs/ColorRef")) },
                    )
                    put(
                        "fontSize",
                        buildJsonObject {
                            put("type", JsonPrimitive("number"))
                            put("exclusiveMinimum", JsonPrimitive(0))
                        },
                    )
                    put(
                        "fontWeight",
                        buildJsonObject {
                            put("type", JsonPrimitive("integer"))
                            put("minimum", JsonPrimitive(100))
                            put("maximum", JsonPrimitive(900))
                        },
                    )
                    put(
                        "lineHeight",
                        buildJsonObject {
                            put("type", JsonPrimitive("number"))
                            put("exclusiveMinimum", JsonPrimitive(0))
                        },
                    )
                    put(
                        "letterSpacing",
                        buildJsonObject {
                            put("type", JsonPrimitive("number"))
                        },
                    )
                    put(
                        "fontFamily",
                        buildJsonObject {
                            put("type", JsonPrimitive("string"))
                        },
                    )
                    put(
                        "textAlign",
                        buildJsonObject {
                            put("type", JsonPrimitive("string"))
                            put(
                                "enum",
                                buildJsonArray {
                                    add(JsonPrimitive("Start"))
                                    add(JsonPrimitive("Center"))
                                    add(JsonPrimitive("End"))
                                    add(JsonPrimitive("Justify"))
                                },
                            )
                        },
                    )
                    put(
                        "textDecoration",
                        buildJsonObject {
                            put("type", JsonPrimitive("string"))
                            put(
                                "enum",
                                buildJsonArray {
                                    add(JsonPrimitive("None"))
                                    add(JsonPrimitive("Underline"))
                                    add(JsonPrimitive("LineThrough"))
                                },
                            )
                        },
                    )
                    put(
                        "maxLines",
                        buildJsonObject {
                            put("type", JsonPrimitive("integer"))
                            put("minimum", JsonPrimitive(1))
                        },
                    )
                    put(
                        "overflow",
                        buildJsonObject {
                            put("type", JsonPrimitive("string"))
                            put(
                                "enum",
                                buildJsonArray {
                                    add(JsonPrimitive("Clip"))
                                    add(JsonPrimitive("Ellipsis"))
                                    add(JsonPrimitive("Visible"))
                                },
                            )
                        },
                    )
                },
            )
            put("additionalProperties", JsonPrimitive(false))
        },
    )
}
