package com.acme.sdui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import com.acme.ds.AcmeIcons
import com.acme.ds.LocalAcmeColors
import com.acme.ds.LocalAcmeTypography
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiTheme

/**
 * The catalog's declared brand colour tokens. A model may set any of them on `AcmeText.color` or
 * `AcmeIcon.tint`; the validators read the names from the catalog's types file (the app) or its
 * bundle (the agent).
 */
@SduiTheme(ResType.COLOR)
object BrandColors {
    val primary: Color
        @Composable get() = LocalAcmeColors.current.primary

    val onPrimary: Color
        @Composable get() = LocalAcmeColors.current.onPrimary

    val surface: Color
        @Composable get() = LocalAcmeColors.current.surface

    val onSurface: Color
        @Composable get() = LocalAcmeColors.current.onSurface

    val muted: Color
        @Composable get() = LocalAcmeColors.current.muted
}

/** The catalog's declared brand typography tokens (`title`, `body`, `caption`). */
@SduiTheme(ResType.TYPOGRAPHY)
object BrandTypography {
    val title: TextStyle
        @Composable get() = LocalAcmeTypography.current.title

    val body: TextStyle
        @Composable get() = LocalAcmeTypography.current.body

    val caption: TextStyle
        @Composable get() = LocalAcmeTypography.current.caption
}

/** The catalog's declared brand icon tokens (`check`, `cart`, `truck`). */
@SduiTheme(ResType.ICON)
object BrandIcons {
    val Check: ImageVector = AcmeIcons.Check
    val Cart: ImageVector = AcmeIcons.Cart
    val Truck: ImageVector = AcmeIcons.Truck
}
