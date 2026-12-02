package dev.fediim.anysdui.compose.material

import androidx.compose.material.MaterialTheme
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiTheme

/**
 * Anchor for Material 2 design system tokens and theme integration in AnySDUI.
 *
 * [Recipe] Providing Material 2 theme context for SDUI rendering:
 * ```kotlin
 * androidx.compose.material.MaterialTheme(colors = if (dark) darkColors() else lightColors()) {
 *     SduiSurface(state = state, renderer = ComposeMaterialRenderer)
 * }
 * ```
 */
object DsTheme

/**
 * Material 2 color roles exposed as dynamic SDUI color tokens.
 *
 * Color tokens dynamically resolve at render time against the enclosing [MaterialTheme.colors],
 * after the surface's `ThemeSpec` colour of the same name.
 *
 * [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
 * values adapt automatically to light and dark theme mode transitions without catalog recreation.
 * [Anti-Pattern] Do not cache resolved color values statically or outside composition.
 */
@SduiTheme(ResType.COLOR)
object MaterialColors {
    val background: Color
        @Composable get() = MaterialTheme.colors.background

    val error: Color
        @Composable get() = MaterialTheme.colors.error

    val onBackground: Color
        @Composable get() = MaterialTheme.colors.onBackground

    val onError: Color
        @Composable get() = MaterialTheme.colors.onError

    val onPrimary: Color
        @Composable get() = MaterialTheme.colors.onPrimary

    val onSecondary: Color
        @Composable get() = MaterialTheme.colors.onSecondary

    val onSurface: Color
        @Composable get() = MaterialTheme.colors.onSurface

    val primary: Color
        @Composable get() = MaterialTheme.colors.primary

    val primaryVariant: Color
        @Composable get() = MaterialTheme.colors.primaryVariant

    val secondary: Color
        @Composable get() = MaterialTheme.colors.secondary

    val secondaryVariant: Color
        @Composable get() = MaterialTheme.colors.secondaryVariant

    val surface: Color
        @Composable get() = MaterialTheme.colors.surface
}

/**
 * Material 2 typography styles exposed as dynamic SDUI typography tokens.
 *
 * Typography tokens dynamically resolve at render time against the enclosing
 * [MaterialTheme.typography].
 *
 * [Invariant] All properties require an active `@Composable` context enclosed by a [MaterialTheme];
 * styles track user font scaling and theme typography overrides dynamically. [Anti-Pattern] Do not
 * cache resolved styles across compositions.
 */
@SduiTheme(ResType.TYPOGRAPHY)
object MaterialTypography {
    val body1: TextStyle
        @Composable get() = MaterialTheme.typography.body1

    val body2: TextStyle
        @Composable get() = MaterialTheme.typography.body2

    val button: TextStyle
        @Composable get() = MaterialTheme.typography.button

    val caption: TextStyle
        @Composable get() = MaterialTheme.typography.caption

    val h1: TextStyle
        @Composable get() = MaterialTheme.typography.h1

    val h2: TextStyle
        @Composable get() = MaterialTheme.typography.h2

    val h3: TextStyle
        @Composable get() = MaterialTheme.typography.h3

    val h4: TextStyle
        @Composable get() = MaterialTheme.typography.h4

    val h5: TextStyle
        @Composable get() = MaterialTheme.typography.h5

    val h6: TextStyle
        @Composable get() = MaterialTheme.typography.h6

    val overline: TextStyle
        @Composable get() = MaterialTheme.typography.overline

    val subtitle1: TextStyle
        @Composable get() = MaterialTheme.typography.subtitle1

    val subtitle2: TextStyle
        @Composable get() = MaterialTheme.typography.subtitle2
}

/**
 * Material 2 iconography tokens exposed from Compose Material Icons Core.
 *
 * [Invariant] Bi-directional navigation icons use auto-mirrored variants
 * ([Icons.AutoMirrored.Filled.ArrowBack], [Icons.AutoMirrored.Filled.ArrowForward]) to support RTL
 * layouts natively.
 */
@SduiTheme(ResType.ICON)
object MaterialIcons {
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
