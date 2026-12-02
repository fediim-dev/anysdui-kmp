package dev.fediim.anysdui.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiCatalog
import dev.fediim.anysdui.annotations.SduiTheme
import dev.fediim.anysdui.runtime.LocalThemeMode
import dev.fediim.anysdui.runtime.LocalThemeSpec
import dev.fediim.anysdui.runtime.resolveThemeColorOrNull
import dev.fediim.anysdui.validation.ThemeMode

/**
 * Design system color tokens.
 *
 * Exposes a semantic color palette mapping onto A2UI ColorRef tokens.
 */
@Immutable
@SduiTheme(ResType.COLOR)
class DsColors(
    val primary: Color = Color(0xFF1F1F1F),
    val onPrimary: Color = Color(0xFFFFFFFF),
    val surface: Color = Color(0xFFFFFFFF),
    val onSurface: Color = Color(0xFF1F1F1F),
    val accent: Color = Color(0xFF0B57D0),
    val onAccent: Color = Color(0xFFFFFFFF),
    val error: Color = Color(0xFFB3261E),
)

/**
 * Design system typography tokens.
 *
 * Exposes semantic text styles mapping onto A2UI TypographyRef tokens.
 */
@Immutable
@SduiTheme(ResType.TYPOGRAPHY)
class DsTypography(
    val title: TextStyle,
    val body: TextStyle,
    val caption: TextStyle,
    val button: TextStyle,
)

// Tasteful light color palette
private val LightColors =
    DsColors(
        primary = Color(0xFF1F1F1F),
        onPrimary = Color(0xFFFFFFFF),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF1F1F1F),
        accent = Color(0xFF0B57D0),
        onAccent = Color(0xFFFFFFFF),
        error = Color(0xFFB3261E),
    )

// Tasteful dark color palette
private val DarkColors =
    DsColors(
        primary = Color(0xFFE3E3E3),
        onPrimary = Color(0xFF1A1A1A),
        surface = Color(0xFF1F1F1F),
        onSurface = Color(0xFFE3E3E3),
        accent = Color(0xFF8AB4F8),
        onAccent = Color(0xFF1A1A1A),
        error = Color(0xFFF28B82),
    )

private val Typography =
    DsTypography(
        title =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                lineHeight = 32.sp,
            ),
        body =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.Normal,
                fontSize = 16.sp,
                lineHeight = 24.sp,
            ),
        caption =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.Light,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            ),
        button =
            TextStyle(
                fontFamily = FontFamily.Default,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            ),
    )

/**
 * CompositionLocal providing active [DsColors] design tokens.
 *
 * Defaults to [LightColors] when evaluated outside an explicit [DsTheme] provider. [Invariant]
 * Always resolves a non-null [DsColors] instance; never throws. [Recipe] Providing custom colors
 *
 * ```kotlin
 * CompositionLocalProvider(LocalDsColors provides customColors) { content() }
 * ```
 */
val LocalDsColors =
    staticCompositionLocalOf<DsColors> {
        LightColors
    }

/**
 * CompositionLocal providing active [DsTypography] semantic text style tokens.
 *
 * Defaults to [Typography] when evaluated outside an explicit [DsTheme] provider. [Invariant]
 * Always resolves a non-null [DsTypography] instance; never throws. [Recipe] Providing custom
 * typography
 *
 * ```kotlin
 * CompositionLocalProvider(LocalDsTypography provides customTypography) { content() }
 * ```
 */
val LocalDsTypography =
    staticCompositionLocalOf<DsTypography> {
        Typography
    }

/**
 * CompositionLocal reporting whether the enclosing [DsTheme] resolved its dark palette.
 *
 * [Invariant] A read-only *output* of the mode [DsTheme] resolved — providing it directly does not
 * change which palette [LocalDsColors] carries, so the two would disagree. [Invariant] Defaults to
 * `false` outside a [DsTheme] provider, matching [LocalDsColors]' light default. [Recipe] Picking a
 * per-mode asset without re-reading the platform
 *
 * ```kotlin
 * val logo = if (DsTheme.isDark) darkLogo else lightLogo
 * ```
 */
val LocalDsDarkMode =
    staticCompositionLocalOf<Boolean> {
        false
    }

/**
 * Colour for text and icons inside the nearest
 * [DsButton][dev.fediim.anysdui.designsystem.components.DsButton] or
 * [DsCard][dev.fediim.anysdui.designsystem.components.DsCard]; null outside one. Read it through
 * [DsTheme.contentColor].
 */
val LocalDsContentColor = compositionLocalOf<Color?> { null }

/**
 * Entry point to retrieve theme tokens in @Composable functions.
 *
 * [Recipe] Accessing theme properties
 *
 * ```kotlin
 * val primaryColor = DsTheme.colors.primary
 * val titleStyle = DsTheme.typography.title
 * ```
 */
@SduiCatalog(
    catalogId = "urn:anysdui:sample-designsystem:1.0.0",
    title = "Sample Design System",
    description = "A standard Compose Multiplatform design system catalog for Server-Driven UI.",
)
object DsTheme {
    /**
     * [Invariant] Inside an AnySDUI surface (a [LocalThemeSpec] is present) each role is the
     * surface theme's colour when it sets one, else this design system's palette for the surface's
     * mode, as the Cupertino catalog does; defaults such as a card's background then follow the
     * host theme. Outside a surface it is [LocalDsColors].
     */
    val colors: DsColors
        @Composable
        get() {
            LocalThemeSpec.current ?: return LocalDsColors.current
            val dark =
                when (LocalThemeMode.current) {
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                }
            val base = if (dark) DarkColors else LightColors
            @Composable
            fun role(token: String, fallback: Color) = resolveThemeColorOrNull(token) ?: fallback
            return DsColors(
                primary = role("primary", base.primary),
                onPrimary = role("onPrimary", base.onPrimary),
                surface = role("surface", base.surface),
                onSurface = role("onSurface", base.onSurface),
                accent = role("accent", base.accent),
                onAccent = role("onAccent", base.onAccent),
                error = role("error", base.error),
            )
        }

    val typography: DsTypography
        @Composable get() = LocalDsTypography.current

    /**
     * Default colour of DsText and DsIcon: the enclosing button's or card's content colour, else
     * onSurface.
     */
    val contentColor: Color
        @Composable get() = LocalDsContentColor.current ?: colors.onSurface

    /** Whether the enclosing [DsTheme] resolved its dark palette; `false` outside one. */
    val isDark: Boolean
        @Composable get() = LocalDsDarkMode.current
}

/**
 * Composable wrapper setting up the AnySDUI Design System theme.
 *
 * Configures the semantic color and typography tokens in the CompositionLocal context, and
 * publishes the resolved mode on [LocalDsDarkMode].
 *
 * @param dark selects the dark palette; follows the platform setting unless a caller overrides it.
 *   [Invariant] The default reads the host OS setting, so a bare `DsTheme { }` follows the device.
 *   Pass the parameter explicitly to pin a palette — a preview, a gallery toggle, or a side-by-side
 *   comparison all need that, which is why the platform read is a default and not the body.
 *   [Anti-Pattern] Do not rely on the default in a headless composition (a bare `Recomposer` with
 *   no platform host). The skiko targets resolve the setting through `LocalSystemTheme`, whose
 *   default loads a native library that a host normally provides ahead of it; without that host the
 *   read throws `ExceptionInInitializerError`. Headless callers pass `dark` explicitly — which also
 *   makes the assertion independent of whatever mode the machine running it happens to be in.
 *   [Recipe] Pinning a palette regardless of the device
 *
 * ```kotlin
 * DsTheme(dark = true) { content() }
 * ```
 */
@Composable
fun DsTheme(
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (dark) DarkColors else LightColors
    CompositionLocalProvider(
        LocalDsColors provides colors,
        LocalDsTypography provides Typography,
        LocalDsDarkMode provides dark,
        content = content,
    )
}
