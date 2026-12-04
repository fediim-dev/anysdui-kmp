package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.validation.CatalogValidator
import kotlinx.serialization.json.*

// Token vocabularies for CatalogValidator, first hit wins: tokens declared in the catalog's
// `$defs`; the built-in set when the id is `urn:anysdui:<slug>:<version>` with the slug exactly
// one of the four built-in slugs; the enum of the extension-types document
// (`anysdui_types.<slug>.json`) given at construction; none. A malformed declaration is an empty
// vocabulary, never a fall-through and never a throw.

internal fun CatalogValidator.resolveColorTokens(): Set<String> {
    enumTokens(defs["ColorRef"])?.let {
        return it
    }
    return when (builtInSlug()) {
        "sample-designsystem" -> SAMPLE_COLOR_TOKENS
        "compose-material3" -> MATERIAL3_COLOR_TOKENS
        "compose-material" -> MATERIAL_COLOR_TOKENS
        "compose-foundation" -> FOUNDATION_COLOR_TOKENS
        else -> extensionEnumTokens("ColorRef")
    }
}

internal fun CatalogValidator.resolveTypographyTokens(): Set<String> {
    enumTokens(defs["TypographyRef"])?.let {
        return it
    }
    return when (builtInSlug()) {
        "sample-designsystem" -> SAMPLE_TYPOGRAPHY_TOKENS
        "compose-material3" -> MATERIAL3_TYPOGRAPHY_TOKENS
        "compose-material" -> MATERIAL_TYPOGRAPHY_TOKENS
        "compose-foundation" -> FOUNDATION_TYPOGRAPHY_TOKENS
        else -> extensionEnumTokens("TypographyRef")
    }
}

internal fun CatalogValidator.resolveIconTokens(): Set<String> {
    enumTokens(defs["IconRef"])?.let {
        return it
    }
    return when (builtInSlug()) {
        "sample-designsystem" -> SAMPLE_ICON_TOKENS
        "compose-material3",
        "compose-material" -> MATERIAL_ICON_TOKENS
        "compose-foundation" -> FOUNDATION_ICON_TOKENS
        else -> extensionEnumTokens("IconRef")
    }
}

private fun CatalogValidator.builtInSlug(): String? =
    if (catalogId.startsWith("urn:anysdui:")) catalogSlug else null

private fun CatalogValidator.extensionEnumTokens(refName: String): Set<String> =
    enumTokens((sourceExtensionTypes?.get("\$defs") as? JsonObject)?.get(refName)) ?: emptySet()

/**
 * The token enum of a `$defs.<Ref>` node, read from `properties.value` when present, else from the
 * node itself, directly or from the first `oneOf` item that has one. Null when the node is absent
 * or well-shaped without an enum; the empty set when any node on the way has the wrong JSON kind or
 * an enum is not an array of strings. Never throws: the node comes from an untrusted document.
 */
private fun enumTokens(def: JsonElement?): Set<String>? {
    if (def == null) return null
    if (def !is JsonObject) return emptySet()
    val properties = def["properties"]
    if (properties != null && properties !is JsonObject) return emptySet()
    val value = (properties as? JsonObject)?.get("value") ?: def
    if (value !is JsonObject) return emptySet()
    value["enum"]?.let {
        return stringItems(it)
    }
    val oneOf = value["oneOf"] ?: return null
    if (oneOf !is JsonArray) return emptySet()
    if (oneOf.any { it !is JsonObject }) return emptySet()
    for (item in oneOf) {
        (item as JsonObject)["enum"]?.let {
            return stringItems(it)
        }
    }
    return null
}

private fun stringItems(enum: JsonElement): Set<String> {
    if (enum !is JsonArray) return emptySet()
    val items = enum.map { it as? JsonPrimitive }
    if (items.any { it == null || !it.isString }) return emptySet()
    return items.map { it!!.content }.toSet()
}

private val SAMPLE_COLOR_TOKENS =
    setOf(
        "accent",
        "error",
        "onAccent",
        "onPrimary",
        "onSurface",
        "primary",
        "surface",
    )
private val MATERIAL3_COLOR_TOKENS =
    setOf(
        "background",
        "error",
        "errorContainer",
        "inverseOnSurface",
        "inversePrimary",
        "inverseSurface",
        "onBackground",
        "onError",
        "onErrorContainer",
        "onPrimary",
        "onPrimaryContainer",
        "onPrimaryFixed",
        "onPrimaryFixedVariant",
        "onSecondary",
        "onSecondaryContainer",
        "onSecondaryFixed",
        "onSecondaryFixedVariant",
        "onSurface",
        "onSurfaceVariant",
        "onTertiary",
        "onTertiaryContainer",
        "onTertiaryFixed",
        "onTertiaryFixedVariant",
        "outline",
        "outlineVariant",
        "primary",
        "primaryContainer",
        "primaryFixed",
        "primaryFixedDim",
        "scrim",
        "secondary",
        "secondaryContainer",
        "secondaryFixed",
        "secondaryFixedDim",
        "surface",
        "surfaceBright",
        "surfaceContainer",
        "surfaceContainerHigh",
        "surfaceContainerHighest",
        "surfaceContainerLow",
        "surfaceContainerLowest",
        "surfaceDim",
        "surfaceTint",
        "surfaceVariant",
        "tertiary",
        "tertiaryContainer",
        "tertiaryFixed",
        "tertiaryFixedDim",
    )
private val MATERIAL_COLOR_TOKENS =
    setOf(
        "background",
        "error",
        "onBackground",
        "onError",
        "onPrimary",
        "onSecondary",
        "onSurface",
        "primary",
        "primaryVariant",
        "secondary",
        "secondaryVariant",
        "surface",
    )
private val FOUNDATION_COLOR_TOKENS =
    setOf(
        "black",
        "blue",
        "darkGray",
        "gray",
        "green",
        "lightGray",
        "red",
        "transparent",
        "unspecified",
        "white",
    )

private val SAMPLE_TYPOGRAPHY_TOKENS = setOf("body", "button", "caption", "title")
private val MATERIAL3_TYPOGRAPHY_TOKENS =
    setOf(
        "bodyLarge",
        "bodyMedium",
        "bodySmall",
        "displayLarge",
        "displayMedium",
        "displaySmall",
        "headlineLarge",
        "headlineMedium",
        "headlineSmall",
        "labelLarge",
        "labelMedium",
        "labelSmall",
        "titleLarge",
        "titleMedium",
        "titleSmall",
    )
private val MATERIAL_TYPOGRAPHY_TOKENS =
    setOf(
        "body1",
        "body2",
        "button",
        "caption",
        "h1",
        "h2",
        "h3",
        "h4",
        "h5",
        "h6",
        "overline",
        "subtitle1",
        "subtitle2",
    )
private val FOUNDATION_TYPOGRAPHY_TOKENS = setOf("default")

private val SAMPLE_ICON_TOKENS =
    setOf(
        "add",
        "check",
        "close",
        "delete",
        "edit",
        "email",
        "favorite",
        "home",
        "info",
        "menu",
        "notifications",
        "refresh",
        "search",
        "settings",
        "share",
        "star",
        "user",
        "warning",
    )
private val MATERIAL_ICON_TOKENS =
    setOf(
        "add",
        "arrowBack",
        "arrowDropDown",
        "arrowForward",
        "check",
        "close",
        "delete",
        "edit",
        "email",
        "favorite",
        "home",
        "info",
        "menu",
        "notifications",
        "person",
        "refresh",
        "search",
        "settings",
        "share",
        "star",
        "warning",
    )
private val FOUNDATION_ICON_TOKENS = setOf("dummy")
