package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.fitsFloat32
import dev.fediim.anysdui.validation.isPresentAndNoNumber
import kotlinx.serialization.json.*

// ThemeSpec shapes, spacing, elevation and stateLayers sections.

internal fun validateThemeShapes(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
    errors: MutableList<A2uiError.Validation>,
    tokenNameRegex: Regex,
) {
    // shapes
    val shapesElem = themeObj["shapes"]
    if (shapesElem != null) {
        if (shapesElem !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "shapes must be an object",
                    surfaceId = surfaceId,
                    path = "$basePath/shapes",
                )
            )
        } else {
            if (shapesElem.size > 256) {
                errors.add(
                    A2uiError.Validation(
                        message = "shapes exceeds 256 entries limit (${shapesElem.size})",
                        surfaceId = surfaceId,
                        path = "$basePath/shapes",
                    )
                )
            }
            val aliasMap = mutableMapOf<String, String>()
            for ((tokenName, tokenElem) in shapesElem) {
                val nameOk =
                    validateTokenName(
                        tokenName,
                        "$basePath/shapes",
                        errors,
                        surfaceId,
                        tokenNameRegex,
                    )
                val itemPath = "$basePath/shapes/${pointerSegment(echoedId(tokenName)!!)}"
                when (tokenElem) {
                    is JsonPrimitive -> {
                        val num = tokenElem.decimalOrNull()
                        if (num == null || num < 0.0 || !num.fitsFloat32()) {
                            errors.add(
                                A2uiError.Validation(
                                    message = "Shape radius must be a non-negative finite number",
                                    surfaceId = surfaceId,
                                    path = itemPath,
                                )
                            )
                        }
                    }
                    is JsonObject -> {
                        val ref = (tokenElem["ref"] as? JsonPrimitive)?.content
                        if (ref != null) {
                            validateTokenName(ref, itemPath, errors, surfaceId, tokenNameRegex)
                            // A token with an invalid name stays out of the map: no chain runs
                            // through it.
                            if (nameOk) aliasMap[tokenName] = ref
                        } else {
                            listOf("all", "topStart", "topEnd", "bottomEnd", "bottomStart")
                                .forEach { prop ->
                                    val propElem = tokenElem[prop]
                                    val propVal = (propElem as? JsonPrimitive)?.decimalOrNull()
                                    if (
                                        propElem?.isPresentAndNoNumber() == true ||
                                            (propVal != null &&
                                                (propVal < 0.0 || !propVal.fitsFloat32()))
                                    ) {
                                        errors.add(
                                            A2uiError.Validation(
                                                message =
                                                    "$prop must be a non-negative finite number",
                                                surfaceId = surfaceId,
                                                path = "$itemPath/$prop",
                                            )
                                        )
                                    }
                                }
                        }
                    }
                    else -> {
                        errors.add(
                            A2uiError.Validation(
                                message = "Shape token must be a number or object",
                                surfaceId = surfaceId,
                                path = itemPath,
                            )
                        )
                    }
                }
            }
            checkAliasChains("shapes", aliasMap, "$basePath/shapes", errors, surfaceId)
        }
    }
}

internal fun validateThemeSpacing(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
    errors: MutableList<A2uiError.Validation>,
    tokenNameRegex: Regex,
) {
    // spacing
    val spacingElem = themeObj["spacing"]
    if (spacingElem != null) {
        if (spacingElem !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "spacing must be an object",
                    surfaceId = surfaceId,
                    path = "$basePath/spacing",
                )
            )
        } else {
            if (spacingElem.size > 256) {
                errors.add(
                    A2uiError.Validation(
                        message = "spacing exceeds 256 entries limit (${spacingElem.size})",
                        surfaceId = surfaceId,
                        path = "$basePath/spacing",
                    )
                )
            }
            val aliasMap = mutableMapOf<String, String>()
            for ((tokenName, tokenElem) in spacingElem) {
                val nameOk =
                    validateTokenName(
                        tokenName,
                        "$basePath/spacing",
                        errors,
                        surfaceId,
                        tokenNameRegex,
                    )
                val itemPath = "$basePath/spacing/${pointerSegment(echoedId(tokenName)!!)}"
                when (tokenElem) {
                    is JsonPrimitive -> {
                        val num = tokenElem.decimalOrNull()
                        if (num == null || num < 0.0 || !num.fitsFloat32()) {
                            errors.add(
                                A2uiError.Validation(
                                    message = "spacing must be a non-negative finite number",
                                    surfaceId = surfaceId,
                                    path = itemPath,
                                )
                            )
                        }
                    }
                    is JsonObject -> {
                        val ref = (tokenElem["ref"] as? JsonPrimitive)?.content
                        if (ref != null) {
                            validateTokenName(ref, itemPath, errors, surfaceId, tokenNameRegex)
                            // A token with an invalid name stays out of the map: no chain runs
                            // through it.
                            if (nameOk) aliasMap[tokenName] = ref
                        } else {
                            val num = (tokenElem["value"] as? JsonPrimitive)?.decimalOrNull()
                            if (num == null || num < 0.0 || !num.fitsFloat32()) {
                                errors.add(
                                    A2uiError.Validation(
                                        message =
                                            "spacing value must be a non-negative finite number",
                                        surfaceId = surfaceId,
                                        path = "$itemPath/value",
                                    )
                                )
                            }
                        }
                    }
                    else -> {
                        errors.add(
                            A2uiError.Validation(
                                message = "spacing token must be a number or object",
                                surfaceId = surfaceId,
                                path = itemPath,
                            )
                        )
                    }
                }
            }
            checkAliasChains("spacing", aliasMap, "$basePath/spacing", errors, surfaceId)
        }
    }
}

internal fun validateThemeElevation(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
    errors: MutableList<A2uiError.Validation>,
    tokenNameRegex: Regex,
) {
    // elevation
    val elevationElem = themeObj["elevation"]
    if (elevationElem != null) {
        if (elevationElem !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "elevation must be an object",
                    surfaceId = surfaceId,
                    path = "$basePath/elevation",
                )
            )
        } else {
            if (elevationElem.size > 256) {
                errors.add(
                    A2uiError.Validation(
                        message = "elevation exceeds 256 entries limit (${elevationElem.size})",
                        surfaceId = surfaceId,
                        path = "$basePath/elevation",
                    )
                )
            }
            val aliasMap = mutableMapOf<String, String>()
            for ((tokenName, tokenElem) in elevationElem) {
                val nameOk =
                    validateTokenName(
                        tokenName,
                        "$basePath/elevation",
                        errors,
                        surfaceId,
                        tokenNameRegex,
                    )
                val itemPath = "$basePath/elevation/${pointerSegment(echoedId(tokenName)!!)}"
                when (tokenElem) {
                    is JsonPrimitive -> {
                        val num = tokenElem.decimalOrNull()
                        if (num == null || num < 0.0 || !num.fitsFloat32()) {
                            errors.add(
                                A2uiError.Validation(
                                    message = "elevation must be a non-negative finite number",
                                    surfaceId = surfaceId,
                                    path = itemPath,
                                )
                            )
                        }
                    }
                    is JsonObject -> {
                        val ref = (tokenElem["ref"] as? JsonPrimitive)?.content
                        if (ref != null) {
                            validateTokenName(ref, itemPath, errors, surfaceId, tokenNameRegex)
                            // A token with an invalid name stays out of the map: no chain runs
                            // through it.
                            if (nameOk) aliasMap[tokenName] = ref
                        } else {
                            val num = (tokenElem["value"] as? JsonPrimitive)?.decimalOrNull()
                            if (num == null || num < 0.0 || !num.fitsFloat32()) {
                                errors.add(
                                    A2uiError.Validation(
                                        message =
                                            "elevation value must be a non-negative finite number",
                                        surfaceId = surfaceId,
                                        path = "$itemPath/value",
                                    )
                                )
                            }
                        }
                    }
                    else -> {
                        errors.add(
                            A2uiError.Validation(
                                message = "elevation token must be a number or object",
                                surfaceId = surfaceId,
                                path = itemPath,
                            )
                        )
                    }
                }
            }
            checkAliasChains("elevation", aliasMap, "$basePath/elevation", errors, surfaceId)
        }
    }
}

internal fun validateThemeStateLayers(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
    errors: MutableList<A2uiError.Validation>,
    tokenNameRegex: Regex,
) {
    // stateLayers
    val stateLayersElem = themeObj["stateLayers"]
    if (stateLayersElem != null) {
        if (stateLayersElem !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "stateLayers must be an object",
                    surfaceId = surfaceId,
                    path = "$basePath/stateLayers",
                )
            )
        } else {
            listOf(
                    "hovered",
                    "focused",
                    "pressed",
                    "dragged",
                    "disabledContent",
                    "disabledContainer",
                )
                .forEach { prop ->
                    val propElem = stateLayersElem[prop]
                    if (propElem != null) {
                        val opacity = (propElem as? JsonPrimitive)?.decimalOrNull()
                        if (
                            opacity == null ||
                                opacity < 0.0 ||
                                opacity > 1.0 ||
                                !opacity.fitsFloat32()
                        ) {
                            errors.add(
                                A2uiError.Validation(
                                    message =
                                        "stateLayers.$prop opacity must be a number between 0.0 and 1.0, found: ${foundText(propElem)}",
                                    surfaceId = surfaceId,
                                    path = "$basePath/stateLayers/$prop",
                                )
                            )
                        }
                    }
                }
        }
    }
}

/**
 * What an error says it found: a primitive's content through [echoedId], or the kind of a nested
 * element, never its text.
 */
private fun foundText(element: JsonElement): String? =
    when (element) {
        is JsonPrimitive -> echoedId(element.content)
        is JsonObject -> "an object"
        is JsonArray -> "an array"
    }
