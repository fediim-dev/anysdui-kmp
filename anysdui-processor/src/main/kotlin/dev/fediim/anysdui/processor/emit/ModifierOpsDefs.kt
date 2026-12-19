package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

// Extension-types `$defs` entry for ModifierOps.

internal fun JsonObjectBuilder.putModifierOpsDefs() = putScopedModifierOps {
    put(
        "ModifierOps",
        buildJsonObject {
            put("type", JsonPrimitive("array"))
            put(
                "items",
                buildJsonObject {
                    put("type", JsonPrimitive("object"))
                    put(
                        "properties",
                        buildJsonObject {
                            put("type", buildJsonObject { put("type", JsonPrimitive("string")) })
                        },
                    )
                    put("required", buildJsonArray { add(JsonPrimitive("type")) })
                    put(
                        "anyOf",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "description",
                                        JsonPrimitive(
                                            "Padding in dp. Precedence: all, then horizontal / vertical, then per-side (start, top, end, bottom)."
                                        ),
                                    )
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("padding"))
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
                                                "horizontal",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "vertical",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "start",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "top",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "end",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "bottom",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("fillMaxWidth"))
                                                },
                                            )
                                            put(
                                                "fraction",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("fillMaxHeight"))
                                                },
                                            )
                                            put(
                                                "fraction",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("fillMaxSize"))
                                                },
                                            )
                                            put(
                                                "fraction",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("weight"))
                                                },
                                            )
                                            put(
                                                "weight",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                },
                                            )
                                            put(
                                                "fill",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("boolean"))
                                                },
                                            )
                                        },
                                    )
                                    put("required", buildJsonArray { add(JsonPrimitive("weight")) })
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("alignHorizontally"))
                                                },
                                            )
                                            put(
                                                "alignment",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                    put(
                                                        "enum",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("Start"))
                                                            add(JsonPrimitive("CenterHorizontally"))
                                                            add(JsonPrimitive("End"))
                                                        },
                                                    )
                                                },
                                            )
                                        },
                                    )
                                    put(
                                        "required",
                                        buildJsonArray { add(JsonPrimitive("alignment")) },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("alignVertically"))
                                                },
                                            )
                                            put(
                                                "alignment",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                    put(
                                                        "enum",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("Top"))
                                                            add(JsonPrimitive("CenterVertically"))
                                                            add(JsonPrimitive("Bottom"))
                                                        },
                                                    )
                                                },
                                            )
                                        },
                                    )
                                    put(
                                        "required",
                                        buildJsonArray { add(JsonPrimitive("alignment")) },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("align"))
                                                },
                                            )
                                            put(
                                                "alignment",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                    put(
                                                        "enum",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("TopStart"))
                                                            add(JsonPrimitive("TopCenter"))
                                                            add(JsonPrimitive("TopEnd"))
                                                            add(JsonPrimitive("CenterStart"))
                                                            add(JsonPrimitive("Center"))
                                                            add(JsonPrimitive("CenterEnd"))
                                                            add(JsonPrimitive("BottomStart"))
                                                            add(JsonPrimitive("BottomCenter"))
                                                            add(JsonPrimitive("BottomEnd"))
                                                        },
                                                    )
                                                },
                                            )
                                        },
                                    )
                                    put(
                                        "required",
                                        buildJsonArray { add(JsonPrimitive("alignment")) },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("size"))
                                                },
                                            )
                                            put(
                                                "width",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                },
                                            )
                                            put(
                                                "height",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("background"))
                                                },
                                            )
                                            put(
                                                "color",
                                                buildJsonObject {
                                                    put("\$ref", JsonPrimitive("#/\$defs/ColorRef"))
                                                },
                                            )
                                            put(
                                                "brush",
                                                buildJsonObject {
                                                    put("\$ref", JsonPrimitive("#/\$defs/BrushRef"))
                                                },
                                            )
                                            put(
                                                "shape",
                                                buildJsonObject {
                                                    put("\$ref", JsonPrimitive("#/\$defs/ShapeRef"))
                                                },
                                            )
                                        },
                                    )
                                    put(
                                        "anyOf",
                                        buildJsonArray {
                                            add(
                                                buildJsonObject {
                                                    put(
                                                        "required",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("color"))
                                                        },
                                                    )
                                                }
                                            )
                                            add(
                                                buildJsonObject {
                                                    put(
                                                        "required",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("brush"))
                                                        },
                                                    )
                                                }
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("clickable"))
                                                },
                                            )
                                            put(
                                                "action",
                                                buildJsonObject {
                                                    put(
                                                        "\$ref",
                                                        JsonPrimitive(
                                                            "common_types.json#/\$defs/Action"
                                                        ),
                                                    )
                                                },
                                            )
                                            put(
                                                "enabled",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("boolean"))
                                                },
                                            )
                                            put(
                                                "role",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                    put(
                                                        "enum",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("button"))
                                                            add(JsonPrimitive("checkbox"))
                                                            add(JsonPrimitive("switch"))
                                                            add(JsonPrimitive("radiobutton"))
                                                            add(JsonPrimitive("tab"))
                                                            add(JsonPrimitive("image"))
                                                            add(JsonPrimitive("dropdownlist"))
                                                        },
                                                    )
                                                },
                                            )
                                            put(
                                                "indication",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                },
                                            )
                                        },
                                    )
                                    put("required", buildJsonArray { add(JsonPrimitive("action")) })
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("border"))
                                                },
                                            )
                                            put(
                                                "width",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "color",
                                                buildJsonObject {
                                                    put("\$ref", JsonPrimitive("#/\$defs/ColorRef"))
                                                },
                                            )
                                            put(
                                                "brush",
                                                buildJsonObject {
                                                    put("\$ref", JsonPrimitive("#/\$defs/BrushRef"))
                                                },
                                            )
                                            put(
                                                "shape",
                                                buildJsonObject {
                                                    put("\$ref", JsonPrimitive("#/\$defs/ShapeRef"))
                                                },
                                            )
                                        },
                                    )
                                    put("required", buildJsonArray { add(JsonPrimitive("width")) })
                                    put(
                                        "anyOf",
                                        buildJsonArray {
                                            add(
                                                buildJsonObject {
                                                    put(
                                                        "required",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("color"))
                                                        },
                                                    )
                                                }
                                            )
                                            add(
                                                buildJsonObject {
                                                    put(
                                                        "required",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("brush"))
                                                        },
                                                    )
                                                }
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("clip"))
                                                },
                                            )
                                            put(
                                                "shape",
                                                buildJsonObject {
                                                    put("\$ref", JsonPrimitive("#/\$defs/ShapeRef"))
                                                },
                                            )
                                        },
                                    )
                                    put("required", buildJsonArray { add(JsonPrimitive("shape")) })
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("shadow"))
                                                },
                                            )
                                            put(
                                                "elevation",
                                                buildJsonObject {
                                                    put(
                                                        "\$ref",
                                                        JsonPrimitive("#/\$defs/ElevationRef"),
                                                    )
                                                },
                                            )
                                            put(
                                                "shape",
                                                buildJsonObject {
                                                    put("\$ref", JsonPrimitive("#/\$defs/ShapeRef"))
                                                },
                                            )
                                            put(
                                                "clip",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("boolean"))
                                                },
                                            )
                                            put(
                                                "ambientColor",
                                                buildJsonObject {
                                                    put("\$ref", JsonPrimitive("#/\$defs/ColorRef"))
                                                },
                                            )
                                            put(
                                                "spotColor",
                                                buildJsonObject {
                                                    put("\$ref", JsonPrimitive("#/\$defs/ColorRef"))
                                                },
                                            )
                                        },
                                    )
                                    put(
                                        "required",
                                        buildJsonArray { add(JsonPrimitive("elevation")) },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("alpha"))
                                                },
                                            )
                                            put(
                                                "alpha",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                    put("maximum", JsonPrimitive(1))
                                                },
                                            )
                                        },
                                    )
                                    put("required", buildJsonArray { add(JsonPrimitive("alpha")) })
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("sizeIn"))
                                                },
                                            )
                                            put(
                                                "minWidth",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "maxWidth",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "minHeight",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "maxHeight",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("aspectRatio"))
                                                },
                                            )
                                            put(
                                                "ratio",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("exclusiveMinimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "matchHeightConstraintsFirst",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("boolean"))
                                                },
                                            )
                                        },
                                    )
                                    put("required", buildJsonArray { add(JsonPrimitive("ratio")) })
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("offset"))
                                                },
                                            )
                                            put(
                                                "x",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                },
                                            )
                                            put(
                                                "y",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("rotate"))
                                                },
                                            )
                                            put(
                                                "degrees",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                },
                                            )
                                        },
                                    )
                                    put(
                                        "required",
                                        buildJsonArray { add(JsonPrimitive("degrees")) },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("scale"))
                                                },
                                            )
                                            put(
                                                "scaleX",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                },
                                            )
                                            put(
                                                "scaleY",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("zIndex"))
                                                },
                                            )
                                            put(
                                                "z",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                },
                                            )
                                        },
                                    )
                                    put("required", buildJsonArray { add(JsonPrimitive("z")) })
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("testTag"))
                                                },
                                            )
                                            put(
                                                "tag",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                },
                                            )
                                        },
                                    )
                                    put("required", buildJsonArray { add(JsonPrimitive("tag")) })
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("wrapContentWidth"))
                                                },
                                            )
                                            put(
                                                "align",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                    put(
                                                        "enum",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("Start"))
                                                            add(JsonPrimitive("CenterHorizontally"))
                                                            add(JsonPrimitive("End"))
                                                        },
                                                    )
                                                },
                                            )
                                            put(
                                                "unbounded",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("boolean"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("wrapContentHeight"))
                                                },
                                            )
                                            put(
                                                "align",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                    put(
                                                        "enum",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("Top"))
                                                            add(JsonPrimitive("CenterVertically"))
                                                            add(JsonPrimitive("Bottom"))
                                                        },
                                                    )
                                                },
                                            )
                                            put(
                                                "unbounded",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("boolean"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(
                                buildJsonObject {
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "type",
                                                buildJsonObject {
                                                    put("const", JsonPrimitive("wrapContentSize"))
                                                },
                                            )
                                            put(
                                                "align",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                    put(
                                                        "enum",
                                                        buildJsonArray {
                                                            add(JsonPrimitive("TopStart"))
                                                            add(JsonPrimitive("TopCenter"))
                                                            add(JsonPrimitive("TopEnd"))
                                                            add(JsonPrimitive("CenterStart"))
                                                            add(JsonPrimitive("Center"))
                                                            add(JsonPrimitive("CenterEnd"))
                                                            add(JsonPrimitive("BottomStart"))
                                                            add(JsonPrimitive("BottomCenter"))
                                                            add(JsonPrimitive("BottomEnd"))
                                                        },
                                                    )
                                                },
                                            )
                                            put(
                                                "unbounded",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("boolean"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                }
                            )
                            add(graphicsLayerOpDef())
                        },
                    )
                },
            )
        },
    )
}
