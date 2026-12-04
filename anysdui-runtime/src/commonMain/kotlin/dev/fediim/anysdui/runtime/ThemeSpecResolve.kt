package dev.fediim.anysdui.runtime

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeSpec

/**
 * Resolves a color token by name according to [isDark] mode and alias traversal.
 *
 * [Invariant] Returns null if the token cannot be resolved within 8 alias hops.
 */
public fun ThemeSpec.resolveColor(token: String, isDark: Boolean): Color? {
    val resolved = resolveColorToken(token, 0, mutableSetOf()) ?: return null
    val hex =
        if (isDark) {
            resolved.dark ?: resolved.light
        } else {
            resolved.light ?: resolved.dark
        } ?: return null
    return parseHexColorOrNull(hex)
}

/**
 * The colour of [token] in the active surface's theme, or null when the theme does not decide it.
 *
 * [Invariant] Null when there is no [LocalThemeSpec], when [token] starts with `#` (a literal is
 * never a theme key), or when the theme does not resolve it to a colour. [Invariant] Otherwise the
 * theme's colour in [LocalThemeMode]; the mode is read only after a theme was found, so a
 * composition without a theme never reads the platform's dark setting.
 */
@androidx.compose.runtime.Composable
public fun resolveThemeColorOrNull(token: String): Color? {
    if (token.startsWith("#")) return null
    val theme = LocalThemeSpec.current ?: return null
    return theme.resolveColor(token, LocalThemeMode.current.isDark())?.takeIf {
        it != Color.Unspecified
    }
}

/**
 * Resolves a typography token to a Compose [TextStyle], incorporating font family mappings.
 *
 * [Invariant] Returns null if the token is not declared in this specification. [Invariant] A
 * `fontWeight` outside 1..1000 and a negative `lineHeight` are left out of the style, never thrown
 * on.
 */
public fun ThemeSpec.resolveTypography(token: String): TextStyle? {
    val resolved = resolveTypographyToken(token, 0, mutableSetOf()) ?: return null
    val family = resolved.fontFamily?.let { resolveFontFamily(it) }
    // Null for a weight Compose's FontWeight throws on: a theme may come from a host that did not
    // validate it (#1067).
    val weight = resolved.fontWeight?.let(::fontWeightOrNull)
    return TextStyle(
        fontFamily = family,
        fontSize = resolved.fontSize?.sp ?: TextUnit.Unspecified,
        fontWeight = weight,
        // Compose throws on a negative line height.
        lineHeight = resolved.lineHeight?.takeIf { it >= 0f }?.sp ?: TextUnit.Unspecified,
        letterSpacing = resolved.letterSpacing?.sp ?: TextUnit.Unspecified,
    )
}

private fun ThemeSpec.resolveFontFamily(familyNameOrToken: String): FontFamily {
    val target = fontFamilies[familyNameOrToken] ?: familyNameOrToken
    return when (target.lowercase()) {
        "sansserif",
        "sans-serif",
        "sans" -> FontFamily.SansSerif
        "serif" -> FontFamily.Serif
        "monospace",
        "mono" -> FontFamily.Monospace
        "cursive" -> FontFamily.Cursive
        else -> FontFamily.Default
    }
}

/**
 * Resolves a shape token to a Compose [Shape].
 *
 * [Invariant] Returns null if the token is not declared in this specification. [Invariant] A corner
 * radius that is negative or NaN is drawn as 0 and one above [MAX_LAYOUT_SIZE_DP] at that bound,
 * never thrown on: `RoundedCornerShape` throws on such a corner while drawing. When `all` is set,
 * the four corners are ignored.
 */
public fun ThemeSpec.resolveShape(token: String): Shape? {
    val resolved = resolveShapeToken(token, 0, mutableSetOf()) ?: return null
    val all = resolved.all
    return when {
        all != null -> RoundedCornerShape(boundedLengthDp(all).dp)
        resolved.topStart != null ||
            resolved.topEnd != null ||
            resolved.bottomEnd != null ||
            resolved.bottomStart != null -> {
            RoundedCornerShape(
                topStart = boundedLengthDp(resolved.topStart).dp,
                topEnd = boundedLengthDp(resolved.topEnd).dp,
                bottomEnd = boundedLengthDp(resolved.bottomEnd).dp,
                bottomStart = boundedLengthDp(resolved.bottomStart).dp,
            )
        }
        else -> null
    }
}

/**
 * Resolves a spacing/dimension token to Compose [Dp].
 *
 * [Invariant] Returns null if the token is not declared in this specification.
 */
public fun ThemeSpec.resolveDimen(token: String): Dp? {
    val resolved = resolveDimenToken(token, 0, mutableSetOf()) ?: return null
    return resolved.value?.dp
}

/**
 * Resolves an elevation token to Compose [Dp].
 *
 * [Invariant] Returns null if the token is not declared in this specification.
 */
public fun ThemeSpec.resolveElevation(token: String): Dp? {
    val resolved = resolveElevationToken(token, 0, mutableSetOf()) ?: return null
    return resolved.value?.dp
}

/**
 * CompositionLocal delivering the active surface [ThemeSpec], or null if unconfigured.
 *
 * [Invariant] Inside the content of [RenderScope.WithTheme] it is the merged theme of that scope.
 */
public val LocalThemeSpec: ProvidableCompositionLocal<ThemeSpec?> = compositionLocalOf { null }

/**
 * CompositionLocal delivering the active surface [ThemeMode], defaulting to [ThemeMode.SYSTEM].
 *
 * [Invariant] [SduiSurface] provides it to its content. [Invariant] A value a host provides around
 * [SduiSurface] is read by the surface only while its own mode is [ThemeMode.SYSTEM]; an explicit
 * light or dark mode, from the theme or `updateMode`, wins. [Invariant] Inside the content of
 * [RenderScope.WithTheme] it is the innermost wrapper mode that is not [ThemeMode.SYSTEM], else the
 * enclosing one; the colour-token rule above applies to the surface.
 */
public val LocalThemeMode: ProvidableCompositionLocal<ThemeMode> = compositionLocalOf {
    ThemeMode.SYSTEM
}

/** Whether this mode renders dark; [ThemeMode.SYSTEM] follows the platform. */
@androidx.compose.runtime.Composable
internal fun ThemeMode.isDark(): Boolean =
    when (this) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
    }
