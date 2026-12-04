package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.*

private val SHADER_PRESETS =
    listOf("liquidGradient", "aurora", "radialGlow", "diagonalStripes", "noiseGrain")

private val SHADER_UNIFORM_NAMES =
    listOf(
        "scale",
        "distortion",
        "intensity",
        "centerX",
        "centerY",
        "radius",
        "angleDegrees",
        "count",
        "amount",
    )

/**
 * The `shader` branch of the `BrushRef` `oneOf`: a built-in preset with 2 to 4 colors, optional
 * uniforms, speed and fallback color, and `additionalProperties:false`.
 *
 * [Invariant] Only the preset names listed here exist; custom source is
 * [customShaderBrushRefBranch]. The preset and uniform names and the bounds mirror `ShaderPresets`
 * in anysdui-validation, which a runtime test compares with the emitted schema.
 */
internal fun shaderBrushRefBranch(): JsonObject = buildJsonObject {
    put(
        "description",
        JsonPrimitive(
            "A built-in runtime shader; uniforms by preset: liquidGradient scale and distortion, aurora intensity and scale, radialGlow centerX, centerY and radius, diagonalStripes angleDegrees and count, noiseGrain amount and scale."
        ),
    )
    put("type", JsonPrimitive("object"))
    put(
        "properties",
        buildJsonObject {
            put("type", buildJsonObject { put("const", JsonPrimitive("shader")) })
            put(
                "preset",
                buildJsonObject {
                    put("type", JsonPrimitive("string"))
                    put(
                        "enum",
                        buildJsonArray { SHADER_PRESETS.forEach { add(JsonPrimitive(it)) } },
                    )
                },
            )
            put(
                "colors",
                buildJsonObject {
                    put("type", JsonPrimitive("array"))
                    put("items", colorRefDef())
                    put("minItems", JsonPrimitive(2))
                    put("maxItems", JsonPrimitive(4))
                },
            )
            put(
                "uniforms",
                buildJsonObject {
                    put("type", JsonPrimitive("object"))
                    put(
                        "additionalProperties",
                        buildJsonObject { put("type", JsonPrimitive("number")) },
                    )
                    put(
                        "propertyNames",
                        buildJsonObject {
                            put(
                                "enum",
                                buildJsonArray {
                                    SHADER_UNIFORM_NAMES.forEach { add(JsonPrimitive(it)) }
                                },
                            )
                        },
                    )
                    put("maxProperties", JsonPrimitive(3))
                },
            )
            put(
                "speed",
                buildJsonObject {
                    put("type", JsonPrimitive("number"))
                    put("minimum", JsonPrimitive(0))
                    put("maximum", JsonPrimitive(10))
                },
            )
            put("fallback", colorRefDef())
        },
    )
    put(
        "required",
        buildJsonArray {
            add(JsonPrimitive("type"))
            add(JsonPrimitive("preset"))
            add(JsonPrimitive("colors"))
        },
    )
    put("additionalProperties", JsonPrimitive(false))
}

internal fun colorRefDef(): JsonObject = buildJsonObject {
    put("\$ref", JsonPrimitive("#/\$defs/ColorRef"))
}

/**
 * The custom `shader` branch of the `BrushRef` `oneOf`: SkSL/AGSL `source`, number or ColorRef
 * `uniforms` and a mandatory `fallback`.
 *
 * [Invariant] The caps (8192 source characters, 32 uniforms) equal `MAX_SHADER_SOURCE_LENGTH` and
 * `MAX_SHADER_UNIFORMS` in anysdui-validation. The fallback lists the ColorRef and the three
 * gradient branches inline, never `BrushRef`, which the generation profile refuses to nest.
 */
internal fun customShaderBrushRefBranch(): JsonObject = buildJsonObject {
    put(
        "description",
        JsonPrimitive(
            "A custom runtime shader: SkSL/AGSL source defining half4 main(float2 p), drawn only when the host opts in, else its fallback."
        ),
    )
    put("type", JsonPrimitive("object"))
    put(
        "properties",
        buildJsonObject {
            put("type", buildJsonObject { put("const", JsonPrimitive("shader")) })
            put(
                "source",
                buildJsonObject {
                    put("type", JsonPrimitive("string"))
                    put("minLength", JsonPrimitive(1))
                    put("maxLength", JsonPrimitive(8192))
                },
            )
            put(
                "uniforms",
                buildJsonObject {
                    put("type", JsonPrimitive("object"))
                    put("maxProperties", JsonPrimitive(32))
                    put(
                        "propertyNames",
                        buildJsonObject {
                            put("pattern", JsonPrimitive("^[A-Za-z_][A-Za-z0-9_]*\$"))
                            put("maxLength", JsonPrimitive(64))
                        },
                    )
                    put(
                        "additionalProperties",
                        buildJsonObject {
                            put(
                                "anyOf",
                                buildJsonArray {
                                    add(buildJsonObject { put("type", JsonPrimitive("number")) })
                                    add(colorRefDef())
                                },
                            )
                        },
                    )
                },
            )
            put(
                "fallback",
                buildJsonObject {
                    put(
                        "oneOf",
                        buildJsonArray {
                            add(colorRefDef())
                            add(linearGradientRefBranch())
                            add(radialGradientRefBranch())
                            add(sweepGradientRefBranch())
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
            add(JsonPrimitive("source"))
            add(JsonPrimitive("fallback"))
        },
    )
    put("additionalProperties", JsonPrimitive(false))
}
