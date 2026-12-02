package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiTheme

/**
 * Anchor for Material 3 design system tokens and theme integration in AnySDUI.
 *
 * [Recipe] Providing Material 3 theme context for SDUI rendering:
 * ```kotlin
 * androidx.compose.material3.MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
 *     SduiSurface(state = state, renderer = ComposeMaterial3Renderer)
 * }
 * ```
 */
object DsTheme

/**
 * Material 3 color roles exposed as dynamic SDUI color tokens.
 *
 * Color tokens dynamically resolve at render time against the enclosing
 * [MaterialTheme.colorScheme], after the surface's `ThemeSpec` colour of the same name.
 *
 * [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
 * values adapt automatically to light and dark theme mode transitions without catalog recreation.
 * [Anti-Pattern] Do not cache resolved color values statically or outside composition.
 */
@SduiTheme(ResType.COLOR)
object Material3Colors {
    val background: Color
        @Composable get() = MaterialTheme.colorScheme.background

    val error: Color
        @Composable get() = MaterialTheme.colorScheme.error

    val errorContainer: Color
        @Composable get() = MaterialTheme.colorScheme.errorContainer

    val inverseOnSurface: Color
        @Composable get() = MaterialTheme.colorScheme.inverseOnSurface

    val inversePrimary: Color
        @Composable get() = MaterialTheme.colorScheme.inversePrimary

    val inverseSurface: Color
        @Composable get() = MaterialTheme.colorScheme.inverseSurface

    val onBackground: Color
        @Composable get() = MaterialTheme.colorScheme.onBackground

    val onError: Color
        @Composable get() = MaterialTheme.colorScheme.onError

    val onErrorContainer: Color
        @Composable get() = MaterialTheme.colorScheme.onErrorContainer

    val onPrimary: Color
        @Composable get() = MaterialTheme.colorScheme.onPrimary

    val onPrimaryContainer: Color
        @Composable get() = MaterialTheme.colorScheme.onPrimaryContainer

    val onPrimaryFixed: Color
        @Composable get() = MaterialTheme.colorScheme.onPrimaryFixed

    val onPrimaryFixedVariant: Color
        @Composable get() = MaterialTheme.colorScheme.onPrimaryFixedVariant

    val onSecondary: Color
        @Composable get() = MaterialTheme.colorScheme.onSecondary

    val onSecondaryContainer: Color
        @Composable get() = MaterialTheme.colorScheme.onSecondaryContainer

    val onSecondaryFixed: Color
        @Composable get() = MaterialTheme.colorScheme.onSecondaryFixed

    val onSecondaryFixedVariant: Color
        @Composable get() = MaterialTheme.colorScheme.onSecondaryFixedVariant

    val onSurface: Color
        @Composable get() = MaterialTheme.colorScheme.onSurface

    val onSurfaceVariant: Color
        @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

    val onTertiary: Color
        @Composable get() = MaterialTheme.colorScheme.onTertiary

    val onTertiaryContainer: Color
        @Composable get() = MaterialTheme.colorScheme.onTertiaryContainer

    val onTertiaryFixed: Color
        @Composable get() = MaterialTheme.colorScheme.onTertiaryFixed

    val onTertiaryFixedVariant: Color
        @Composable get() = MaterialTheme.colorScheme.onTertiaryFixedVariant

    val outline: Color
        @Composable get() = MaterialTheme.colorScheme.outline

    val outlineVariant: Color
        @Composable get() = MaterialTheme.colorScheme.outlineVariant

    val primary: Color
        @Composable get() = MaterialTheme.colorScheme.primary

    val primaryContainer: Color
        @Composable get() = MaterialTheme.colorScheme.primaryContainer

    val primaryFixed: Color
        @Composable get() = MaterialTheme.colorScheme.primaryFixed

    val primaryFixedDim: Color
        @Composable get() = MaterialTheme.colorScheme.primaryFixedDim

    val scrim: Color
        @Composable get() = MaterialTheme.colorScheme.scrim

    val secondary: Color
        @Composable get() = MaterialTheme.colorScheme.secondary

    val secondaryContainer: Color
        @Composable get() = MaterialTheme.colorScheme.secondaryContainer

    val secondaryFixed: Color
        @Composable get() = MaterialTheme.colorScheme.secondaryFixed

    val secondaryFixedDim: Color
        @Composable get() = MaterialTheme.colorScheme.secondaryFixedDim

    val surface: Color
        @Composable get() = MaterialTheme.colorScheme.surface

    val surfaceBright: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceBright

    val surfaceContainer: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceContainer

    val surfaceContainerHigh: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceContainerHigh

    val surfaceContainerHighest: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceContainerHighest

    val surfaceContainerLow: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceContainerLow

    val surfaceContainerLowest: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceContainerLowest

    val surfaceDim: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceDim

    val surfaceTint: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceTint

    val surfaceVariant: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceVariant

    val tertiary: Color
        @Composable get() = MaterialTheme.colorScheme.tertiary

    val tertiaryContainer: Color
        @Composable get() = MaterialTheme.colorScheme.tertiaryContainer

    val tertiaryFixed: Color
        @Composable get() = MaterialTheme.colorScheme.tertiaryFixed

    val tertiaryFixedDim: Color
        @Composable get() = MaterialTheme.colorScheme.tertiaryFixedDim

    val buttonDisabledContainer: Color
        @Composable get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)

    val cardDisabledContainer: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f)

    val textFieldDisabledContainer: Color
        @Composable get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)

    val disabledContent: Color
        @Composable get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
}

/**
 * Material 3 shape scale tokens exposed as dynamic SDUI shape tokens.
 *
 * Shape tokens dynamically resolve at render time against the enclosing [MaterialTheme.shapes].
 *
 * [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
 * shapes reflect host corner customizations dynamically. [Anti-Pattern] Do not cache resolved shape
 * instances across composition boundaries.
 */
@SduiTheme(ResType.SHAPE)
object Material3Shapes {
    val extraSmall: CornerBasedShape
        @Composable get() = MaterialTheme.shapes.extraSmall

    val small: CornerBasedShape
        @Composable get() = MaterialTheme.shapes.small

    val medium: CornerBasedShape
        @Composable get() = MaterialTheme.shapes.medium

    val large: CornerBasedShape
        @Composable get() = MaterialTheme.shapes.large

    val extraLarge: CornerBasedShape
        @Composable get() = MaterialTheme.shapes.extraLarge
}

/**
 * Material 3 typography styles exposed as dynamic SDUI typography tokens.
 *
 * Typography tokens dynamically resolve at render time against the enclosing
 * [MaterialTheme.typography].
 *
 * [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
 * styles track user font scaling and theme typography overrides dynamically. [Anti-Pattern] Do not
 * cache resolved styles across compositions.
 */
@SduiTheme(ResType.TYPOGRAPHY)
object Material3Typography {
    val bodyLarge: TextStyle
        @Composable get() = MaterialTheme.typography.bodyLarge

    val bodyMedium: TextStyle
        @Composable get() = MaterialTheme.typography.bodyMedium

    val bodySmall: TextStyle
        @Composable get() = MaterialTheme.typography.bodySmall

    val displayLarge: TextStyle
        @Composable get() = MaterialTheme.typography.displayLarge

    val displayMedium: TextStyle
        @Composable get() = MaterialTheme.typography.displayMedium

    val displaySmall: TextStyle
        @Composable get() = MaterialTheme.typography.displaySmall

    val headlineLarge: TextStyle
        @Composable get() = MaterialTheme.typography.headlineLarge

    val headlineMedium: TextStyle
        @Composable get() = MaterialTheme.typography.headlineMedium

    val headlineSmall: TextStyle
        @Composable get() = MaterialTheme.typography.headlineSmall

    val labelLarge: TextStyle
        @Composable get() = MaterialTheme.typography.labelLarge

    val labelMedium: TextStyle
        @Composable get() = MaterialTheme.typography.labelMedium

    val labelSmall: TextStyle
        @Composable get() = MaterialTheme.typography.labelSmall

    val titleLarge: TextStyle
        @Composable get() = MaterialTheme.typography.titleLarge

    val titleMedium: TextStyle
        @Composable get() = MaterialTheme.typography.titleMedium

    val titleSmall: TextStyle
        @Composable get() = MaterialTheme.typography.titleSmall
}

/**
 * Material 3 iconography tokens exposed from Compose Material Icons Core.
 *
 * [Invariant] Bi-directional navigation icons use auto-mirrored variants
 * ([Icons.AutoMirrored.Filled.ArrowBack], [Icons.AutoMirrored.Filled.ArrowForward]) to support RTL
 * layouts natively.
 */
@SduiTheme(ResType.ICON)
object Material3Icons {
    val add: ImageVector = Icons.Filled.Add
    val arrowBack: ImageVector = Icons.AutoMirrored.Filled.ArrowBack
    val arrowDropDown: ImageVector = Icons.Filled.ArrowDropDown
    val arrowForward: ImageVector = Icons.AutoMirrored.Filled.ArrowForward
    val check: ImageVector = Icons.Filled.Check
    val close: ImageVector = Icons.Filled.Close
    val delete: ImageVector = Icons.Filled.Delete
    val edit: ImageVector = Icons.Filled.Edit
    val email: ImageVector = Icons.Filled.Email
    val favorite: ImageVector = Icons.Filled.Favorite
    val home: ImageVector = Icons.Filled.Home
    val info: ImageVector = Icons.Filled.Info
    val menu: ImageVector = Icons.Filled.Menu
    val notifications: ImageVector = Icons.Filled.Notifications
    val person: ImageVector = Icons.Filled.Person
    val refresh: ImageVector = Icons.Filled.Refresh
    val search: ImageVector = Icons.Filled.Search
    val settings: ImageVector = Icons.Filled.Settings
    val share: ImageVector = Icons.Filled.Share
    val star: ImageVector = Icons.Filled.Star
    val warning: ImageVector = Icons.Filled.Warning
}
