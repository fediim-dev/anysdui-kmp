package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedValue
import dev.fediim.anysdui.validation.fitsFloat32
import dev.fediim.anysdui.validation.narrowToFloat32
import kotlinx.serialization.json.*

// Implementations behind CatalogValidator.validateBrushRef and
// CatalogValidator.validateTextStyleOverride.

internal fun CatalogValidator.validateBrushRefImpl(
    value: JsonElement,
    surfaceId: String = "global",
    path: String = "",
    errors: MutableList<A2uiError.Validation> = mutableListOf(),
): List<A2uiError.Validation> {
    if (value !is JsonObject) {
        errors.add(
            A2uiError.Validation(
                message = "Expected BrushRef object, got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return errors
    }
    val type = (value["type"] as? JsonPrimitive)?.content
    when (type) {
        "solid" -> {
            for (key in value.keys) {
                if (key != "type" && key != "color") {
                    errors.add(
                        A2uiError.Validation(
                            message = "Undeclared property '${echoedId(key)}' in solid BrushRef",
                            surfaceId = surfaceId,
                            path =
                                if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                                else pointerSegment(echoedId(key)!!),
                        )
                    )
                }
            }
            val colorElem = value["color"]
            if (colorElem == null) {
                errors.add(
                    A2uiError.Validation(
                        message = "solid BrushRef requires 'color' property",
                        surfaceId = surfaceId,
                        path = if (path.isNotEmpty()) "$path/color" else "color",
                    )
                )
            } else {
                validateColorRef(
                    colorElem,
                    surfaceId,
                    if (path.isNotEmpty()) "$path/color" else "color",
                    errors,
                )
            }
        }
        "linearGradient" -> {
            val allowed =
                setOf("type", "colors", "stops", "angleDegrees", "startX", "startY", "endX", "endY")
            for (key in value.keys) {
                if (key !in allowed) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' in linearGradient BrushRef",
                            surfaceId = surfaceId,
                            path =
                                if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                                else pointerSegment(echoedId(key)!!),
                        )
                    )
                }
            }
            validateGradientColorsAndStops(value, surfaceId, path, errors)
            for (coord in listOf("angleDegrees", "startX", "startY", "endX", "endY")) {
                val coordElem = value[coord] ?: continue
                val num = (coordElem as? JsonPrimitive)?.decimalOrNull()
                if (
                    coordElem !is JsonPrimitive ||
                        coordElem.booleanOrNull != null ||
                        coordElem.isString ||
                        num == null ||
                        !num.fitsFloat32()
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "linearGradient BrushRef '${echoedId(coord)}' must be a finite number, got: ${echoedValue(coordElem)}",
                            surfaceId = surfaceId,
                            path = if (path.isNotEmpty()) "$path/$coord" else coord,
                        )
                    )
                }
            }
        }
        "radialGradient" -> {
            val allowed = setOf("type", "colors", "stops", "radius", "centerX", "centerY")
            for (key in value.keys) {
                if (key !in allowed) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' in radialGradient BrushRef",
                            surfaceId = surfaceId,
                            path =
                                if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                                else pointerSegment(echoedId(key)!!),
                        )
                    )
                }
            }
            validateGradientColorsAndStops(value, surfaceId, path, errors)
            val radiusElem = value["radius"]
            if (radiusElem != null) {
                val num = (radiusElem as? JsonPrimitive)?.decimalOrNull()
                if (
                    radiusElem !is JsonPrimitive ||
                        radiusElem.booleanOrNull != null ||
                        radiusElem.isString ||
                        num == null ||
                        !num.fitsFloat32() ||
                        num < 0.0
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "radialGradient BrushRef 'radius' must be a non-negative finite number, got: ${echoedValue(radiusElem)}",
                            surfaceId = surfaceId,
                            path = if (path.isNotEmpty()) "$path/radius" else "radius",
                        )
                    )
                }
            }
            for (coord in listOf("centerX", "centerY")) {
                val coordElem = value[coord] ?: continue
                val num = (coordElem as? JsonPrimitive)?.decimalOrNull()
                if (
                    coordElem !is JsonPrimitive ||
                        coordElem.booleanOrNull != null ||
                        coordElem.isString ||
                        num == null ||
                        !num.fitsFloat32()
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "radialGradient BrushRef '${echoedId(coord)}' must be a finite number, got: ${echoedValue(coordElem)}",
                            surfaceId = surfaceId,
                            path = if (path.isNotEmpty()) "$path/$coord" else coord,
                        )
                    )
                }
            }
        }
        "sweepGradient" -> {
            val allowed = setOf("type", "colors", "stops", "centerX", "centerY")
            for (key in value.keys) {
                if (key !in allowed) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' in sweepGradient BrushRef",
                            surfaceId = surfaceId,
                            path =
                                if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                                else pointerSegment(echoedId(key)!!),
                        )
                    )
                }
            }
            validateGradientColorsAndStops(value, surfaceId, path, errors)
            for (coord in listOf("centerX", "centerY")) {
                val coordElem = value[coord] ?: continue
                val num = (coordElem as? JsonPrimitive)?.decimalOrNull()
                if (
                    coordElem !is JsonPrimitive ||
                        coordElem.booleanOrNull != null ||
                        coordElem.isString ||
                        num == null ||
                        !num.fitsFloat32()
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "sweepGradient BrushRef '${echoedId(coord)}' must be a finite number, got: ${echoedValue(coordElem)}",
                            surfaceId = surfaceId,
                            path = if (path.isNotEmpty()) "$path/$coord" else coord,
                        )
                    )
                }
            }
        }
        "shader" -> validateShaderBrushRef(value, surfaceId, path, errors)
        "meshGradient" -> validateMeshGradientRef(value, surfaceId, path, errors)
        else -> {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Unknown or missing BrushRef 'type': '${echoedId(type)}'. Expected one of ['solid', 'linearGradient', 'radialGradient', 'sweepGradient', 'shader', 'meshGradient']",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/type" else "type",
                )
            )
        }
    }
    return errors
}

internal fun CatalogValidator.validateGradientColorsAndStops(
    value: JsonObject,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
) {
    val colorsElem = value["colors"]
    val colorsValid =
        if (colorsElem !is JsonArray || colorsElem.size < 2) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Gradient BrushRef requires 'colors' array with at least 2 ColorRefs, got: ${echoedValue(colorsElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/colors" else "colors",
                )
            )
            false
        } else {
            for ((idx, colorItem) in colorsElem.withIndex()) {
                val colorPath = if (path.isNotEmpty()) "$path/colors/$idx" else "colors/$idx"
                validateColorRef(colorItem, surfaceId, colorPath, errors)
            }
            true
        }
    val stopsElem = value["stops"]
    if (stopsElem != null) {
        if (stopsElem !is JsonArray) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Gradient BrushRef 'stops' must be an array of numbers between 0.0 and 1.0, got: ${echoedValue(stopsElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/stops" else "stops",
                )
            )
        } else {
            if (colorsValid && colorsElem is JsonArray && stopsElem.size != colorsElem.size) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Gradient BrushRef 'stops' length (${stopsElem.size}) must match 'colors' length (${colorsElem.size})",
                        surfaceId = surfaceId,
                        path = if (path.isNotEmpty()) "$path/stops" else "stops",
                    )
                )
            }
            for ((idx, stopItem) in stopsElem.withIndex()) {
                val stopNum = (stopItem as? JsonPrimitive)?.decimalOrNull()
                if (
                    stopItem !is JsonPrimitive ||
                        stopItem.booleanOrNull != null ||
                        stopItem.isString ||
                        stopNum == null ||
                        !stopNum.fitsFloat32() ||
                        stopNum < 0.0 ||
                        stopNum > 1.0
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Gradient BrushRef stop at index $idx must be a finite number between 0.0 and 1.0, got: ${echoedValue(stopItem)}",
                            surfaceId = surfaceId,
                            path = if (path.isNotEmpty()) "$path/stops/$idx" else "stops/$idx",
                        )
                    )
                }
            }
        }
    }
}

internal fun CatalogValidator.validateTextStyleOverrideImpl(
    value: JsonElement,
    surfaceId: String = "global",
    path: String = "",
    errors: MutableList<A2uiError.Validation> = mutableListOf(),
): List<A2uiError.Validation> {
    if (value !is JsonObject) {
        errors.add(
            A2uiError.Validation(
                message = "Expected TextStyleOverride object, got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return errors
    }
    val allowed =
        setOf(
            "base",
            "color",
            "fontSize",
            "fontWeight",
            "letterSpacing",
            "lineHeight",
            "textAlign",
            "textDecoration",
            "overflow",
            "maxLines",
            "fontFamily",
        )
    for (key in value.keys) {
        if (key !in allowed) {
            errors.add(
                A2uiError.Validation(
                    message = "Undeclared property '${echoedId(key)}' in TextStyleOverride",
                    surfaceId = surfaceId,
                    path =
                        if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                        else pointerSegment(echoedId(key)!!),
                )
            )
        }
    }
    val baseElem = value["base"]
    if (baseElem != null) {
        validateTypographyRef(
            baseElem,
            surfaceId,
            if (path.isNotEmpty()) "$path/base" else "base",
            errors,
        )
    }
    val colorElem = value["color"]
    if (colorElem != null) {
        validateColorRef(
            colorElem,
            surfaceId,
            if (path.isNotEmpty()) "$path/color" else "color",
            errors,
        )
    }
    val fontFamilyElem = value["fontFamily"]
    if (fontFamilyElem != null) {
        val prim = fontFamilyElem as? JsonPrimitive
        if (prim == null || !prim.isString || prim.content.isEmpty()) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "TextStyleOverride 'fontFamily' must be a non-empty string, got: ${echoedValue(fontFamilyElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/fontFamily" else "fontFamily",
                )
            )
        }
    }
    val fontSizeElem = value["fontSize"]
    if (fontSizeElem != null) {
        val num = (fontSizeElem as? JsonPrimitive)?.decimalOrNull()
        if (
            fontSizeElem !is JsonPrimitive ||
                fontSizeElem.booleanOrNull != null ||
                fontSizeElem.isString ||
                num == null ||
                !num.fitsFloat32() ||
                narrowToFloat32(num.toFloat()) <= 0f
        ) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "TextStyleOverride 'fontSize' must be a strictly positive finite number, got: ${echoedValue(fontSizeElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/fontSize" else "fontSize",
                )
            )
        }
    }
    val fontWeightElem = value["fontWeight"]
    if (fontWeightElem != null) {
        val num = (fontWeightElem as? JsonPrimitive)?.intOrNull
        if (
            fontWeightElem !is JsonPrimitive ||
                fontWeightElem.booleanOrNull != null ||
                fontWeightElem.isString ||
                num == null ||
                num < 100 ||
                num > 900
        ) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "TextStyleOverride 'fontWeight' must be an integer between 100 and 900, got: ${echoedValue(fontWeightElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/fontWeight" else "fontWeight",
                )
            )
        }
    }
    val letterSpacingElem = value["letterSpacing"]
    if (letterSpacingElem != null) {
        val num = (letterSpacingElem as? JsonPrimitive)?.decimalOrNull()
        if (
            letterSpacingElem !is JsonPrimitive ||
                letterSpacingElem.booleanOrNull != null ||
                letterSpacingElem.isString ||
                num == null ||
                !num.fitsFloat32()
        ) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "TextStyleOverride 'letterSpacing' must be a finite number, got: ${echoedValue(letterSpacingElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/letterSpacing" else "letterSpacing",
                )
            )
        }
    }
    val lineHeightElem = value["lineHeight"]
    if (lineHeightElem != null) {
        val num = (lineHeightElem as? JsonPrimitive)?.decimalOrNull()
        if (
            lineHeightElem !is JsonPrimitive ||
                lineHeightElem.booleanOrNull != null ||
                lineHeightElem.isString ||
                num == null ||
                !num.fitsFloat32() ||
                narrowToFloat32(num.toFloat()) <= 0f
        ) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "TextStyleOverride 'lineHeight' must be a strictly positive finite number, got: ${echoedValue(lineHeightElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/lineHeight" else "lineHeight",
                )
            )
        }
    }
    val textAlignElem = value["textAlign"]
    if (textAlignElem != null) {
        val prim = textAlignElem as? JsonPrimitive
        val str = prim?.content
        val valid = setOf("Start", "Center", "End", "Justify")
        if (prim == null || !prim.isString || str !in valid) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "TextStyleOverride 'textAlign' must be one of $valid, got: ${echoedValue(textAlignElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/textAlign" else "textAlign",
                )
            )
        }
    }
    val textDecElem = value["textDecoration"]
    if (textDecElem != null) {
        val prim = textDecElem as? JsonPrimitive
        val str = prim?.content
        val valid = setOf("None", "Underline", "LineThrough")
        if (prim == null || !prim.isString || str !in valid) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "TextStyleOverride 'textDecoration' must be one of $valid, got: ${echoedValue(textDecElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/textDecoration" else "textDecoration",
                )
            )
        }
    }
    val overflowElem = value["overflow"]
    if (overflowElem != null) {
        val prim = overflowElem as? JsonPrimitive
        val str = prim?.content
        val valid = setOf("Clip", "Ellipsis", "Visible")
        if (prim == null || !prim.isString || str !in valid) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "TextStyleOverride 'overflow' must be one of $valid, got: ${echoedValue(overflowElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/overflow" else "overflow",
                )
            )
        }
    }
    val maxLinesElem = value["maxLines"]
    if (maxLinesElem != null) {
        val num = (maxLinesElem as? JsonPrimitive)?.intOrNull
        if (
            maxLinesElem !is JsonPrimitive ||
                maxLinesElem.booleanOrNull != null ||
                maxLinesElem.isString ||
                num == null ||
                num < 1
        ) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "TextStyleOverride 'maxLines' must be an integer >= 1, got: ${echoedValue(maxLinesElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/maxLines" else "maxLines",
                )
            )
        }
    }
    return errors
}
