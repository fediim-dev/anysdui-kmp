package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

/**
 * The `meshGradient` branch of the `BrushRef` `oneOf`: `rows` and `columns` of 1 to 4 patches, 4 to
 * 25 row-major `colors`, optional `positions` and `bicubic`, and `additionalProperties:false`.
 *
 * [Invariant] The bounds mirror `MAX_MESH_PATCHES` in anysdui-validation, which a runtime test
 * compares with the emitted schema. The rule that `colors` and `positions` hold exactly
 * `(rows + 1) * (columns + 1)` entries is not expressible here and is judged by the validator.
 */
internal fun meshGradientRefBranch(): JsonObject = buildJsonObject {
    put(
        "description",
        JsonPrimitive(
            "A mesh gradient of rows by columns patches; colors holds (rows+1)*(columns+1) entries, row-major, and positions, when given, one [x,y] in 0..1 per color."
        ),
    )
    put("type", JsonPrimitive("object"))
    put(
        "properties",
        buildJsonObject {
            put("type", buildJsonObject { put("const", JsonPrimitive("meshGradient")) })
            put("rows", patchCountDef())
            put("columns", patchCountDef())
            put(
                "colors",
                buildJsonObject {
                    put("type", JsonPrimitive("array"))
                    put("items", colorRefDef())
                    put("minItems", JsonPrimitive(4))
                    put("maxItems", JsonPrimitive(25))
                },
            )
            put(
                "positions",
                buildJsonObject {
                    put("type", JsonPrimitive("array"))
                    put(
                        "items",
                        buildJsonObject {
                            put("type", JsonPrimitive("array"))
                            put(
                                "items",
                                buildJsonObject {
                                    put("type", JsonPrimitive("number"))
                                    put("minimum", JsonPrimitive(0))
                                    put("maximum", JsonPrimitive(1))
                                },
                            )
                            put("minItems", JsonPrimitive(2))
                            put("maxItems", JsonPrimitive(2))
                        },
                    )
                    put("minItems", JsonPrimitive(4))
                    put("maxItems", JsonPrimitive(25))
                },
            )
            put("bicubic", buildJsonObject { put("type", JsonPrimitive("boolean")) })
        },
    )
    put(
        "required",
        buildJsonArray {
            add(JsonPrimitive("type"))
            add(JsonPrimitive("rows"))
            add(JsonPrimitive("columns"))
            add(JsonPrimitive("colors"))
        },
    )
    put("additionalProperties", JsonPrimitive(false))
}

private fun patchCountDef(): JsonObject = buildJsonObject {
    put("type", JsonPrimitive("integer"))
    put("minimum", JsonPrimitive(1))
    put("maximum", JsonPrimitive(4))
}
