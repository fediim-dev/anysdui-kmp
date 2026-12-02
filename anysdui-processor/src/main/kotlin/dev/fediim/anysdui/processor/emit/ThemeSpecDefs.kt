package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

// Extension-types `$defs` entry for ThemeSpec.

internal fun JsonObjectBuilder.putThemeSpecDefs() {
    put(
        "ThemeSpec",
        buildJsonObject {
            put("type", JsonPrimitive("object"))
            put(
                "properties",
                buildJsonObject {
                    put("schemaVersion", buildJsonObject { put("type", JsonPrimitive("string")) })
                    put(
                        "mode",
                        buildJsonObject {
                            put("type", JsonPrimitive("string"))
                            put(
                                "enum",
                                buildJsonArray {
                                    add(JsonPrimitive("light"))
                                    add(JsonPrimitive("dark"))
                                    add(JsonPrimitive("system"))
                                },
                            )
                        },
                    )
                    put(
                        "colors",
                        buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put(
                                "additionalProperties",
                                buildJsonObject {
                                    put(
                                        "type",
                                        buildJsonArray {
                                            add(JsonPrimitive("string"))
                                            add(JsonPrimitive("object"))
                                        },
                                    )
                                    put(
                                        "pattern",
                                        JsonPrimitive("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$"),
                                    )
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "light",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                    put(
                                                        "pattern",
                                                        JsonPrimitive(
                                                            "^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$"
                                                        ),
                                                    )
                                                },
                                            )
                                            put(
                                                "dark",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                    put(
                                                        "pattern",
                                                        JsonPrimitive(
                                                            "^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$"
                                                        ),
                                                    )
                                                },
                                            )
                                            put(
                                                "ref",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                },
                            )
                        },
                    )
                    put(
                        "typography",
                        buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put(
                                "additionalProperties",
                                buildJsonObject {
                                    put("type", JsonPrimitive("object"))
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "fontFamily",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                },
                                            )
                                            put(
                                                "fontSize",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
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
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "letterSpacing",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                },
                                            )
                                            put(
                                                "ref",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                },
                            )
                        },
                    )
                    put(
                        "fontFamilies",
                        buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put(
                                "additionalProperties",
                                buildJsonObject { put("type", JsonPrimitive("string")) },
                            )
                        },
                    )
                    put(
                        "shapes",
                        buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put(
                                "additionalProperties",
                                buildJsonObject {
                                    put(
                                        "type",
                                        buildJsonArray {
                                            add(JsonPrimitive("number"))
                                            add(JsonPrimitive("object"))
                                        },
                                    )
                                    put("minimum", JsonPrimitive(0))
                                    put(
                                        "properties",
                                        buildJsonObject {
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
                                            put(
                                                "ref",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                },
                            )
                        },
                    )
                    put(
                        "spacing",
                        buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put(
                                "additionalProperties",
                                buildJsonObject {
                                    put(
                                        "type",
                                        buildJsonArray {
                                            add(JsonPrimitive("number"))
                                            add(JsonPrimitive("object"))
                                        },
                                    )
                                    put("minimum", JsonPrimitive(0))
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "value",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "ref",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                },
                            )
                        },
                    )
                    put(
                        "elevation",
                        buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put(
                                "additionalProperties",
                                buildJsonObject {
                                    put(
                                        "type",
                                        buildJsonArray {
                                            add(JsonPrimitive("number"))
                                            add(JsonPrimitive("object"))
                                        },
                                    )
                                    put("minimum", JsonPrimitive(0))
                                    put(
                                        "properties",
                                        buildJsonObject {
                                            put(
                                                "value",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("number"))
                                                    put("minimum", JsonPrimitive(0))
                                                },
                                            )
                                            put(
                                                "ref",
                                                buildJsonObject {
                                                    put("type", JsonPrimitive("string"))
                                                },
                                            )
                                        },
                                    )
                                    put("additionalProperties", JsonPrimitive(false))
                                },
                            )
                        },
                    )
                    put(
                        "stateLayers",
                        buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put(
                                "properties",
                                buildJsonObject {
                                    put(
                                        "hovered",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0.0))
                                            put("maximum", JsonPrimitive(1.0))
                                        },
                                    )
                                    put(
                                        "focused",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0.0))
                                            put("maximum", JsonPrimitive(1.0))
                                        },
                                    )
                                    put(
                                        "pressed",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0.0))
                                            put("maximum", JsonPrimitive(1.0))
                                        },
                                    )
                                    put(
                                        "dragged",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0.0))
                                            put("maximum", JsonPrimitive(1.0))
                                        },
                                    )
                                    put(
                                        "disabledContent",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0.0))
                                            put("maximum", JsonPrimitive(1.0))
                                        },
                                    )
                                    put(
                                        "disabledContainer",
                                        buildJsonObject {
                                            put("type", JsonPrimitive("number"))
                                            put("minimum", JsonPrimitive(0.0))
                                            put("maximum", JsonPrimitive(1.0))
                                        },
                                    )
                                },
                            )
                            put("additionalProperties", JsonPrimitive(false))
                        },
                    )
                    put(
                        "components",
                        buildJsonObject {
                            put("type", JsonPrimitive("object"))
                            put(
                                "additionalProperties",
                                buildJsonObject {
                                    put("type", JsonPrimitive("object"))
                                },
                            )
                        },
                    )
                    put("motion", motionSchema())
                },
            )
            put("additionalProperties", JsonPrimitive(false))
        },
    )
}
