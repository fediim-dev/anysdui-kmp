package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedList
import dev.fediim.anysdui.validation.echoedValue
import dev.fediim.anysdui.validation.fitsFloat32
import dev.fediim.anysdui.validation.parseHexArgbOrNull
import kotlinx.serialization.json.*

// Implementations behind CatalogValidator's public token-reference validators
// (ColorRef, TypographyRef, IconRef, DimenRef, ElevationRef, ShapeRef).

internal fun CatalogValidator.validateColorRefImpl(
    value: JsonElement,
    surfaceId: String = "global",
    path: String = "",
    errors: MutableList<A2uiError.Validation> = mutableListOf(),
): List<A2uiError.Validation> {
    if (
        value !is JsonObject ||
            (value["type"] as? JsonPrimitive)?.content != "color" ||
            !value.containsKey("value")
    ) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Expected ColorRef object with 'type': 'color' and 'value', got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return errors
    }
    val allowed = setOf("type", "value", "alpha")
    for (key in value.keys) {
        if (key !in allowed) {
            errors.add(
                A2uiError.Validation(
                    message = "Undeclared property '${echoedId(key)}' in ColorRef",
                    surfaceId = surfaceId,
                    path =
                        if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                        else pointerSegment(echoedId(key)!!),
                )
            )
        }
    }
    val rawValue = value["value"]
    val strPrim = rawValue as? JsonPrimitive
    if (strPrim == null || !strPrim.isString) {
        errors.add(
            A2uiError.Validation(
                message = "ColorRef 'value' must be a string, got: ${echoedValue(rawValue)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return errors
    }
    val strVal = strPrim.content
    if (strVal.startsWith("#")) {
        if (parseHexArgbOrNull(strVal) == null) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Malformed hex color '${echoedId(strVal)}': expected #RRGGBB or #AARRGGBB",
                    surfaceId = surfaceId,
                    path = path,
                )
            )
        }
    } else {
        if (strVal !in colorTokens) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Unknown color token '${echoedId(strVal)}' for catalog '${echoedId(catalogId)}'. Declared tokens: [${echoedList(colorTokens)}]",
                    surfaceId = surfaceId,
                    path = path,
                )
            )
        }
    }
    val alphaElem = value["alpha"]
    if (alphaElem != null) {
        val alphaNum = (alphaElem as? JsonPrimitive)?.decimalOrNull()
        if (
            alphaElem !is JsonPrimitive ||
                alphaElem.booleanOrNull != null ||
                alphaElem.isString ||
                alphaNum == null ||
                !alphaNum.fitsFloat32() ||
                alphaNum < 0.0 ||
                alphaNum > 1.0
        ) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "ColorRef 'alpha' must be a finite number between 0.0 and 1.0, got: ${echoedValue(alphaElem)}",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/alpha" else "alpha",
                )
            )
        }
    }
    return errors
}

internal fun CatalogValidator.validateTypographyRefImpl(
    value: JsonElement,
    surfaceId: String = "global",
    path: String = "",
    errors: MutableList<A2uiError.Validation> = mutableListOf(),
): List<A2uiError.Validation> {
    if (
        value !is JsonObject ||
            (value["type"] as? JsonPrimitive)?.content != "typography" ||
            !value.containsKey("value")
    ) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Expected TypographyRef object with 'type': 'typography' and 'value', got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return errors
    }
    val allowed = setOf("type", "value")
    for (key in value.keys) {
        if (key !in allowed) {
            errors.add(
                A2uiError.Validation(
                    message = "Undeclared property '${echoedId(key)}' in TypographyRef",
                    surfaceId = surfaceId,
                    path =
                        if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                        else pointerSegment(echoedId(key)!!),
                )
            )
        }
    }
    val rawValue = value["value"]
    val strPrim = rawValue as? JsonPrimitive
    if (strPrim == null || !strPrim.isString) {
        errors.add(
            A2uiError.Validation(
                message = "TypographyRef 'value' must be a string, got: ${echoedValue(rawValue)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return errors
    }
    val strVal = strPrim.content
    if (strVal !in typographyTokens) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Unknown typography token '${echoedId(strVal)}' for catalog '${echoedId(catalogId)}'. Declared tokens: [${echoedList(typographyTokens)}]",
                surfaceId = surfaceId,
                path = path,
            )
        )
    }
    return errors
}

internal fun CatalogValidator.validateIconRefImpl(
    value: JsonElement,
    surfaceId: String = "global",
    path: String = "",
    errors: MutableList<A2uiError.Validation> = mutableListOf(),
): List<A2uiError.Validation> {
    if (
        value !is JsonObject ||
            (value["type"] as? JsonPrimitive)?.content != "icon" ||
            !value.containsKey("value")
    ) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Expected IconRef object with 'type': 'icon' and 'value', got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return errors
    }
    val allowed = setOf("type", "value")
    for (key in value.keys) {
        if (key !in allowed) {
            errors.add(
                A2uiError.Validation(
                    message = "Undeclared property '${echoedId(key)}' in IconRef",
                    surfaceId = surfaceId,
                    path =
                        if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                        else pointerSegment(echoedId(key)!!),
                )
            )
        }
    }
    val rawValue = value["value"]
    val strPrim = rawValue as? JsonPrimitive
    if (strPrim == null || !strPrim.isString) {
        errors.add(
            A2uiError.Validation(
                message = "IconRef 'value' must be a string, got: ${echoedValue(rawValue)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return errors
    }
    val strVal = strPrim.content
    if (strVal !in iconTokens) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Unknown icon token '${echoedId(strVal)}' for catalog '${echoedId(catalogId)}'. Declared tokens: [${echoedList(iconTokens)}]",
                surfaceId = surfaceId,
                path = path,
            )
        )
    }
    return errors
}

internal fun CatalogValidator.validateDimenRefImpl(
    value: JsonElement,
    surfaceId: String = "global",
    path: String = "",
    errors: MutableList<A2uiError.Validation> = mutableListOf(),
): List<A2uiError.Validation> {
    when (value) {
        is JsonPrimitive -> {
            val num = value.decimalOrNull()
            if (
                value.isString ||
                    value.booleanOrNull != null ||
                    num == null ||
                    !num.fitsFloat32() ||
                    num < 0.0
            ) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "DimenRef numeric value must be a non-negative finite number, got: ${echoedValue(value)}",
                        surfaceId = surfaceId,
                        path = path,
                    )
                )
            }
        }
        is JsonObject -> {
            val type = (value["type"] as? JsonPrimitive)?.content
            val dimenPrim = value["value"] as? JsonPrimitive
            if (
                type != "dimen" ||
                    dimenPrim == null ||
                    !dimenPrim.isString ||
                    dimenPrim.content.isEmpty()
            ) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Expected DimenRef object with 'type': 'dimen' and non-empty 'value' string, got: ${echoedValue(value)}",
                        surfaceId = surfaceId,
                        path = path,
                    )
                )
            } else {
                for (key in value.keys) {
                    if (key != "type" && key != "value") {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "Undeclared property '${echoedId(key)}' in DimenRef object",
                                surfaceId = surfaceId,
                                path =
                                    if (path.isNotEmpty())
                                        "$path/${pointerSegment(echoedId(key)!!)}"
                                    else pointerSegment(echoedId(key)!!),
                            )
                        )
                    }
                }
            }
        }
        else -> {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Expected DimenRef (non-negative number or object with 'type': 'dimen' and 'value'), got: ${echoedValue(value)}",
                    surfaceId = surfaceId,
                    path = path,
                )
            )
        }
    }
    return errors
}

internal fun CatalogValidator.validateElevationRefImpl(
    value: JsonElement,
    surfaceId: String = "global",
    path: String = "",
    errors: MutableList<A2uiError.Validation> = mutableListOf(),
): List<A2uiError.Validation> {
    when (value) {
        is JsonPrimitive -> {
            val num = value.decimalOrNull()
            if (
                value.isString ||
                    value.booleanOrNull != null ||
                    num == null ||
                    !num.fitsFloat32() ||
                    num < 0.0
            ) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "ElevationRef numeric value must be a non-negative finite number, got: ${echoedValue(value)}",
                        surfaceId = surfaceId,
                        path = path,
                    )
                )
            }
        }
        is JsonObject -> {
            val type = (value["type"] as? JsonPrimitive)?.content
            val elevPrim = value["value"] as? JsonPrimitive
            if (
                type != "elevation" ||
                    elevPrim == null ||
                    !elevPrim.isString ||
                    elevPrim.content.isEmpty()
            ) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Expected ElevationRef object with 'type': 'elevation' and non-empty 'value' string, got: ${echoedValue(value)}",
                        surfaceId = surfaceId,
                        path = path,
                    )
                )
            } else {
                for (key in value.keys) {
                    if (key != "type" && key != "value") {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "Undeclared property '${echoedId(key)}' in ElevationRef object",
                                surfaceId = surfaceId,
                                path =
                                    if (path.isNotEmpty())
                                        "$path/${pointerSegment(echoedId(key)!!)}"
                                    else pointerSegment(echoedId(key)!!),
                            )
                        )
                    }
                }
            }
        }
        else -> {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Expected ElevationRef (non-negative number or object with 'type': 'elevation' and 'value'), got: ${echoedValue(value)}",
                    surfaceId = surfaceId,
                    path = path,
                )
            )
        }
    }
    return errors
}

internal fun CatalogValidator.validateShapeRefImpl(
    value: JsonElement,
    surfaceId: String = "global",
    path: String = "",
    errors: MutableList<A2uiError.Validation> = mutableListOf(),
): List<A2uiError.Validation> {
    if (value !is JsonObject) {
        errors.add(
            A2uiError.Validation(
                message = "Expected ShapeRef object, got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = path,
            )
        )
        return errors
    }
    val type = (value["type"] as? JsonPrimitive)?.content
    when (type) {
        "shape" -> {
            val shapePrim = value["value"] as? JsonPrimitive
            if (shapePrim == null || !shapePrim.isString || shapePrim.content.isEmpty()) {
                errors.add(
                    A2uiError.Validation(
                        message = "ShapeRef token requires non-empty string property 'value'",
                        surfaceId = surfaceId,
                        path = if (path.isNotEmpty()) "$path/value" else "value",
                    )
                )
            }
            for (key in value.keys) {
                if (key != "type" && key != "value") {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' in ShapeRef token object",
                            surfaceId = surfaceId,
                            path =
                                if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                                else pointerSegment(echoedId(key)!!),
                        )
                    )
                }
            }
        }
        "roundedCorner" -> {
            val allowed = setOf("type", "all", "topStart", "topEnd", "bottomStart", "bottomEnd")
            for (key in value.keys) {
                if (key !in allowed) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' in roundedCorner ShapeRef",
                            surfaceId = surfaceId,
                            path =
                                if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                                else pointerSegment(echoedId(key)!!),
                        )
                    )
                }
            }
            for (corner in listOf("all", "topStart", "topEnd", "bottomStart", "bottomEnd")) {
                val cornerElem = value[corner] ?: continue
                val num = (cornerElem as? JsonPrimitive)?.decimalOrNull()
                if (
                    cornerElem !is JsonPrimitive ||
                        cornerElem.booleanOrNull != null ||
                        cornerElem.isString ||
                        num == null ||
                        !num.fitsFloat32() ||
                        num < 0.0
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "roundedCorner ShapeRef '${echoedId(corner)}' must be a non-negative finite number, got: ${echoedValue(cornerElem)}",
                            surfaceId = surfaceId,
                            path = if (path.isNotEmpty()) "$path/$corner" else corner,
                        )
                    )
                }
            }
        }
        "circle" -> {
            for (key in value.keys) {
                if (key != "type") {
                    errors.add(
                        A2uiError.Validation(
                            message = "Undeclared property '${echoedId(key)}' in circle ShapeRef",
                            surfaceId = surfaceId,
                            path =
                                if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                                else pointerSegment(echoedId(key)!!),
                        )
                    )
                }
            }
        }
        "rectangle" -> {
            for (key in value.keys) {
                if (key != "type") {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Undeclared property '${echoedId(key)}' in rectangle ShapeRef",
                            surfaceId = surfaceId,
                            path =
                                if (path.isNotEmpty()) "$path/${pointerSegment(echoedId(key)!!)}"
                                else pointerSegment(echoedId(key)!!),
                        )
                    )
                }
            }
        }
        else -> {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Unknown or missing ShapeRef 'type': '${echoedId(type)}'. Expected one of ['shape', 'roundedCorner', 'circle', 'rectangle']",
                    surfaceId = surfaceId,
                    path = if (path.isNotEmpty()) "$path/type" else "type",
                )
            )
        }
    }
    return errors
}
