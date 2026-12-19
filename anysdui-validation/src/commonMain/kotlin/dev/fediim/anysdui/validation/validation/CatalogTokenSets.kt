package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.validation.CatalogValidator
import kotlinx.serialization.json.*

// Token vocabularies for CatalogValidator, first hit wins: tokens declared in the catalog's
// `$defs`; the built-in set when the id is `urn:anysdui:<slug>:<version>` with the slug exactly
// one of the two built-in slugs (`compose-material3`, `compose-foundation`), or when the id is the
// A2UI basic catalog's URL (merged into `compose-foundation` by #2014); the enum of the
// extension-types document (`anysdui_types.<slug>.json`) given at construction; none. A malformed
// declaration is an empty vocabulary, never a fall-through and never a throw.

internal fun CatalogValidator.resolveColorTokens(): Set<String> {
    enumTokens(defs["ColorRef"])?.let {
        return it
    }
    return when (builtInSlug()) {
        "compose-material3",
        "compose-foundation" -> MATERIAL3_COLOR_TOKENS
        else -> extensionEnumTokens("ColorRef")
    }
}

internal fun CatalogValidator.resolveTypographyTokens(): Set<String> {
    enumTokens(defs["TypographyRef"])?.let {
        return it
    }
    return when (builtInSlug()) {
        "compose-material3",
        "compose-foundation" -> MATERIAL3_TYPOGRAPHY_TOKENS
        else -> extensionEnumTokens("TypographyRef")
    }
}

internal fun CatalogValidator.resolveIconTokens(): Set<String> {
    enumTokens(defs["IconRef"])?.let {
        return it
    }
    return when (builtInSlug()) {
        "compose-material3",
        "compose-foundation" -> MATERIAL_ICON_TOKENS
        else -> extensionEnumTokens("IconRef")
    }
}

/** The A2UI v1.0 basic catalog's id; `compose-foundation` renders it and keeps its token sets. */
private const val A2UI_BASIC_CATALOG_ID =
    "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"

/**
 * The built-in slug of the catalog, or null.
 *
 * [Invariant] The A2UI basic URL id maps to `compose-foundation` before any extension-types enum is
 * read, so a third-party catalog that reuses that id with its own `anysdui_types` document gets the
 * Material 3 sets; catalog `$defs` still win, and upstream's basic catalog declares no token
 * properties.
 */
private fun CatalogValidator.builtInSlug(): String? =
    when {
        catalogId == A2UI_BASIC_CATALOG_ID -> "compose-foundation"
        catalogId.startsWith("urn:anysdui:") -> catalogSlug
        else -> null
    }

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
