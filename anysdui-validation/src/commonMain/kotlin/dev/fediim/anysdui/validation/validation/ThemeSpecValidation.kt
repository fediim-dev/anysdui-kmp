package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.fitsFloat32
import dev.fediim.anysdui.validation.isPresentAndNoNumber
import dev.fediim.anysdui.validation.narrowToFloat32
import dev.fediim.anysdui.validation.parseHexArgbOrNull
import kotlinx.serialization.json.*

// ThemeSpec validation (RFC-0002 §5.2, §5.3, §6): the entry point behind the public
// validateThemeSpec, shared token-name and alias-chain checks,
// and the colors, fontFamilies and typography sections.

internal fun validateThemeSpecImpl(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
): List<A2uiError.Validation> =
    collectThemeSpecErrors(themeObj, surfaceId, basePath).withSummary(surfaceId, basePath) +
        validateThemeMotion(themeObj, surfaceId, basePath)

/**
 * The error list the section validators add to: it keeps the first [MAX_THEME_SPEC_ERRORS] and only
 * counts the rest, so what one validation holds is bounded by the cap and not by the theme's size.
 *
 * [Invariant] Only `add(element)` is capped, which is all the section validators call; `addAll` and
 * an indexed `add` go to the list as they are.
 */
internal class CappedThemeErrors
private constructor(private val list: MutableList<A2uiError.Validation>) :
    MutableList<A2uiError.Validation> by list {
    constructor() : this(mutableListOf())

    /** Every error added, kept or not. */
    var total = 0
        private set

    val kept: List<A2uiError.Validation>
        get() = list

    /** [kept], plus one error at [basePath] that counts the rest when more were added. */
    fun withSummary(surfaceId: String, basePath: String): List<A2uiError.Validation> {
        if (total <= MAX_THEME_SPEC_ERRORS) return kept
        return kept +
            A2uiError.Validation(
                message =
                    "ThemeSpec has $total validation errors; the first $MAX_THEME_SPEC_ERRORS are reported " +
                        "and ${total - MAX_THEME_SPEC_ERRORS} are omitted",
                surfaceId = surfaceId,
                path = basePath,
            )
    }

    override fun add(element: A2uiError.Validation): Boolean {
        total++
        return list.size < MAX_THEME_SPEC_ERRORS && list.add(element)
    }
}

/** Runs every section validator of a theme against one [CappedThemeErrors]. */
internal fun collectThemeSpecErrors(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
): CappedThemeErrors {
    val errors = CappedThemeErrors()

    val schemaVersionElem = themeObj["schemaVersion"]
    if (schemaVersionElem != null && schemaVersionElem !is JsonPrimitive) {
        errors.add(
            A2uiError.Validation(
                message = "schemaVersion must be a string",
                surfaceId = surfaceId,
                path = "$basePath/schemaVersion",
            )
        )
    }

    val modeElem = themeObj["mode"]
    if (modeElem != null) {
        val modeStr = (modeElem as? JsonPrimitive)?.content
        if (modeStr == null || modeStr.lowercase() !in setOf("light", "dark", "system")) {
            errors.add(
                A2uiError.Validation(
                    message = "mode must be one of 'light', 'dark', 'system'",
                    surfaceId = surfaceId,
                    path = "$basePath/mode",
                )
            )
        }
    }

    validateThemeColors(themeObj, surfaceId, basePath, errors, TOKEN_NAME_REGEX)
    validateThemeFontFamilies(themeObj, surfaceId, basePath, errors, TOKEN_NAME_REGEX)
    validateThemeTypography(themeObj, surfaceId, basePath, errors, TOKEN_NAME_REGEX)
    validateThemeShapes(themeObj, surfaceId, basePath, errors, TOKEN_NAME_REGEX)
    validateThemeSpacing(themeObj, surfaceId, basePath, errors, TOKEN_NAME_REGEX)
    validateThemeElevation(themeObj, surfaceId, basePath, errors, TOKEN_NAME_REGEX)
    validateThemeStateLayers(themeObj, surfaceId, basePath, errors, TOKEN_NAME_REGEX)
    validateThemeComponents(themeObj, surfaceId, basePath, errors, TOKEN_NAME_REGEX)
    return errors
}

private val TOKEN_NAME_REGEX = Regex("^[a-zA-Z0-9_-]+$")

/**
 * Most errors [validateThemeSpecImpl] returns for one theme, before one more that counts the rest.
 */
internal const val MAX_THEME_SPEC_ERRORS = 100

internal fun validateTokenName(
    name: String,
    kindPath: String,
    errors: MutableList<A2uiError.Validation>,
    surfaceId: String,
    tokenNameRegex: Regex,
): Boolean {
    if (name.isEmpty() || name.length > 64 || !tokenNameRegex.matches(name)) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Invalid token name '${echoedId(name)}': must be alphanumeric/dash/underscore with length 1..64",
                surfaceId = surfaceId,
                path = "$kindPath/${pointerSegment(echoedId(name)!!)}",
            )
        )
        return false
    }
    return true
}

internal fun checkAliasChains(
    kind: String,
    map: Map<String, String>,
    kindPath: String,
    errors: MutableList<A2uiError.Validation>,
    surfaceId: String,
) {
    // Each cycle is reported once, under the least of its token names, however many chains reach
    // it.
    val reportedCycles = mutableSetOf<String>()
    for ((startToken, _) in map) {
        var current = startToken
        var hops = 0
        val visited = mutableSetOf(startToken)
        while (true) {
            val target = map[current] ?: break
            hops++
            if (hops > 8) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Alias chain for '${echoedId(startToken)}' in $kind exceeds maximum limit of 8 hops",
                        surfaceId = surfaceId,
                        path = "$kindPath/${pointerSegment(echoedId(startToken)!!)}",
                    )
                )
                break
            }
            if (target in visited) {
                var least = target
                var member = map[target]
                while (member != null && member != target) {
                    if (member < least) least = member
                    member = map[member]
                }
                if (reportedCycles.add(least)) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "Circular alias cycle detected in $kind involving '${echoedId(target)}'",
                            surfaceId = surfaceId,
                            path = "$kindPath/${pointerSegment(echoedId(target)!!)}",
                        )
                    )
                }
                break
            }
            visited.add(target)
            current = target
        }
    }
}

internal fun validateThemeColors(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
    errors: MutableList<A2uiError.Validation>,
    tokenNameRegex: Regex,
) {
    // colors
    val colorsElem = themeObj["colors"]
    if (colorsElem != null) {
        if (colorsElem !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "colors must be an object",
                    surfaceId = surfaceId,
                    path = "$basePath/colors",
                )
            )
        } else {
            if (colorsElem.size > 256) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "colors token dictionary exceeds 256 entries limit (${colorsElem.size})",
                        surfaceId = surfaceId,
                        path = "$basePath/colors",
                    )
                )
            }
            val aliasMap = mutableMapOf<String, String>()
            for ((tokenName, tokenElem) in colorsElem) {
                val nameOk =
                    validateTokenName(
                        tokenName,
                        "$basePath/colors",
                        errors,
                        surfaceId,
                        tokenNameRegex,
                    )
                val itemPath = "$basePath/colors/${pointerSegment(echoedId(tokenName)!!)}"
                when (tokenElem) {
                    is JsonPrimitive -> {
                        val hex = tokenElem.content
                        if (parseHexArgbOrNull(hex) == null) {
                            errors.add(
                                A2uiError.Validation(
                                    message =
                                        "Color value must be a valid hex color (#RRGGBB or #AARRGGBB), found: '${echoedId(hex)}'",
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
                            val light = (tokenElem["light"] as? JsonPrimitive)?.content
                            val dark = (tokenElem["dark"] as? JsonPrimitive)?.content
                            if (light == null && dark == null) {
                                errors.add(
                                    A2uiError.Validation(
                                        message =
                                            "Color token object must declare at least one of 'light', 'dark', or 'ref'",
                                        surfaceId = surfaceId,
                                        path = itemPath,
                                    )
                                )
                            }
                            if (light != null && parseHexArgbOrNull(light) == null) {
                                errors.add(
                                    A2uiError.Validation(
                                        message =
                                            "Light color value must be a valid hex color, found: '${echoedId(light)}'",
                                        surfaceId = surfaceId,
                                        path = "$itemPath/light",
                                    )
                                )
                            }
                            if (dark != null && parseHexArgbOrNull(dark) == null) {
                                errors.add(
                                    A2uiError.Validation(
                                        message =
                                            "Dark color value must be a valid hex color, found: '${echoedId(dark)}'",
                                        surfaceId = surfaceId,
                                        path = "$itemPath/dark",
                                    )
                                )
                            }
                        }
                    }
                    else -> {
                        errors.add(
                            A2uiError.Validation(
                                message = "Color token must be a hex string or an object",
                                surfaceId = surfaceId,
                                path = itemPath,
                            )
                        )
                    }
                }
            }
            checkAliasChains("colors", aliasMap, "$basePath/colors", errors, surfaceId)
        }
    }
}

internal fun validateThemeFontFamilies(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
    errors: MutableList<A2uiError.Validation>,
    tokenNameRegex: Regex,
) {
    // fontFamilies
    val fontFamiliesElem = themeObj["fontFamilies"]
    if (fontFamiliesElem != null) {
        if (fontFamiliesElem !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "fontFamilies must be an object",
                    surfaceId = surfaceId,
                    path = "$basePath/fontFamilies",
                )
            )
        } else {
            if (fontFamiliesElem.size > 256) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "fontFamilies exceeds 256 entries limit (${fontFamiliesElem.size})",
                        surfaceId = surfaceId,
                        path = "$basePath/fontFamilies",
                    )
                )
            }
            val allowedFamilies =
                setOf(
                    "sansserif",
                    "sans-serif",
                    "sans",
                    "serif",
                    "monospace",
                    "mono",
                    "cursive",
                    "default",
                )
            for ((key, valueElem) in fontFamiliesElem) {
                validateTokenName(key, "$basePath/fontFamilies", errors, surfaceId, tokenNameRegex)
                val itemPath = "$basePath/fontFamilies/${pointerSegment(echoedId(key)!!)}"
                val familyStr = (valueElem as? JsonPrimitive)?.content
                if (familyStr == null) {
                    errors.add(
                        A2uiError.Validation(
                            message = "fontFamilies value must be a string",
                            surfaceId = surfaceId,
                            path = itemPath,
                        )
                    )
                } else {
                    val lower = familyStr.trim().lowercase()
                    if (
                        lower.contains("http://") ||
                            lower.contains("https://") ||
                            lower.contains("file://") ||
                            lower.contains("/")
                    ) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "fontFamilies cannot contain URLs or file paths: '${echoedId(familyStr)}'",
                                surfaceId = surfaceId,
                                path = itemPath,
                            )
                        )
                    } else if (lower !in allowedFamilies) {
                        errors.add(
                            A2uiError.Validation(
                                message =
                                    "fontFamilies value '${echoedId(familyStr)}' is not in the allowlist of generic families (${allowedFamilies.joinToString()})",
                                surfaceId = surfaceId,
                                path = itemPath,
                            )
                        )
                    }
                }
            }
        }
    }
}

internal fun validateThemeTypography(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String,
    errors: MutableList<A2uiError.Validation>,
    tokenNameRegex: Regex,
) {
    // typography
    val typographyElem = themeObj["typography"]
    if (typographyElem != null) {
        if (typographyElem !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "typography must be an object",
                    surfaceId = surfaceId,
                    path = "$basePath/typography",
                )
            )
        } else {
            if (typographyElem.size > 256) {
                errors.add(
                    A2uiError.Validation(
                        message = "typography exceeds 256 entries limit (${typographyElem.size})",
                        surfaceId = surfaceId,
                        path = "$basePath/typography",
                    )
                )
            }
            val aliasMap = mutableMapOf<String, String>()
            for ((tokenName, tokenElem) in typographyElem) {
                val nameOk =
                    validateTokenName(
                        tokenName,
                        "$basePath/typography",
                        errors,
                        surfaceId,
                        tokenNameRegex,
                    )
                val itemPath = "$basePath/typography/${pointerSegment(echoedId(tokenName)!!)}"
                if (tokenElem !is JsonObject) {
                    errors.add(
                        A2uiError.Validation(
                            message = "typography token must be an object",
                            surfaceId = surfaceId,
                            path = itemPath,
                        )
                    )
                } else {
                    val ref = (tokenElem["ref"] as? JsonPrimitive)?.content
                    if (ref != null) {
                        validateTokenName(ref, itemPath, errors, surfaceId, tokenNameRegex)
                        // A token with an invalid name stays out of the map: no chain runs through
                        // it.
                        if (nameOk) aliasMap[tokenName] = ref
                    } else {
                        val weight = (tokenElem["fontWeight"] as? JsonPrimitive)?.intOrNull
                        if (weight != null && (weight < 100 || weight > 900)) {
                            errors.add(
                                A2uiError.Validation(
                                    message =
                                        "fontWeight must be between 100 and 900, found: $weight",
                                    surfaceId = surfaceId,
                                    path = "$itemPath/fontWeight",
                                )
                            )
                        }
                        val fontSizeElem = tokenElem["fontSize"]
                        val fontSize = (fontSizeElem as? JsonPrimitive)?.decimalOrNull()
                        if (
                            fontSizeElem?.isPresentAndNoNumber() == true ||
                                (fontSize != null &&
                                    (!fontSize.fitsFloat32() ||
                                        narrowToFloat32(fontSize.toFloat()) <= 0f))
                        ) {
                            errors.add(
                                A2uiError.Validation(
                                    message =
                                        "fontSize must be a positive finite number, found: ${fontSize ?: "no number"}",
                                    surfaceId = surfaceId,
                                    path = "$itemPath/fontSize",
                                )
                            )
                        }
                        val lineHeightElem = tokenElem["lineHeight"]
                        val lineHeight = (lineHeightElem as? JsonPrimitive)?.decimalOrNull()
                        // Zero is a line height Compose takes; a negative one it throws on.
                        if (
                            lineHeightElem?.isPresentAndNoNumber() == true ||
                                (lineHeight != null &&
                                    (!lineHeight.fitsFloat32() || lineHeight < 0.0))
                        ) {
                            errors.add(
                                A2uiError.Validation(
                                    message =
                                        "lineHeight must be a finite number that is not negative, found: ${lineHeight ?: "no number"}",
                                    surfaceId = surfaceId,
                                    path = "$itemPath/lineHeight",
                                )
                            )
                        }
                    }
                }
            }
            checkAliasChains("typography", aliasMap, "$basePath/typography", errors, surfaceId)
        }
    }
}
