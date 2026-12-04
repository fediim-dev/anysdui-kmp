package com.acme.sdui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
class AcmeColors(
    val primary: Color,
    val onPrimary: Color,
    val surface: Color,
    val onSurface: Color,
    val muted: Color,
)

@Immutable
class AcmeTypography(
    val title: TextStyle,
    val body: TextStyle,
    val caption: TextStyle,
)

private val AcmeBrandColors =
    AcmeColors(
        primary = Color(0xFFE4572E),
        onPrimary = Color(0xFFFFFFFF),
        surface = Color(0xFFFFF1E8),
        onSurface = Color(0xFF2B2118),
        muted = Color(0xFF7A6A5C),
    )

private val AcmeBrandTypography =
    AcmeTypography(
        title = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
        body = TextStyle(fontSize = 16.sp),
        caption = TextStyle(fontSize = 12.sp),
    )

object AcmeIcons {
    val Check: ImageVector =
        ImageVector.Builder("Check", 24.dp, 24.dp, 24f, 24f)
            .path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.5f) {
                moveTo(4f, 12f)
                lineTo(9f, 17f)
                lineTo(20f, 6f)
            }
            .build()

    val Cart: ImageVector =
        ImageVector.Builder("Cart", 24.dp, 24.dp, 24f, 24f)
            .path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f) {
                moveTo(3f, 4f)
                lineTo(6f, 4f)
                lineTo(9f, 15f)
                lineTo(19f, 15f)
                lineTo(21f, 7f)
                lineTo(7f, 7f)
            }
            .build()

    val Truck: ImageVector =
        ImageVector.Builder("Truck", 24.dp, 24.dp, 24f, 24f)
            .path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f) {
                moveTo(2f, 6f)
                lineTo(14f, 6f)
                lineTo(14f, 16f)
                lineTo(2f, 16f)
                close()
                moveTo(14f, 9f)
                lineTo(19f, 9f)
                lineTo(22f, 13f)
                lineTo(22f, 16f)
                lineTo(14f, 16f)
            }
            .build()
}

val LocalAcmeColors = staticCompositionLocalOf { AcmeBrandColors }

val LocalAcmeTypography = staticCompositionLocalOf { AcmeBrandTypography }

/** The colour text takes when nothing sets one: onSurface, and onPrimary inside an AcmeButton. */
val LocalAcmeContentColor = staticCompositionLocalOf { AcmeBrandColors.onSurface }

/** The one theme entry point of this module; the chat app wraps its conversation in it. */
@Composable
fun AcmeTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalAcmeColors provides AcmeBrandColors,
        LocalAcmeTypography provides AcmeBrandTypography,
        LocalAcmeContentColor provides AcmeBrandColors.onSurface,
        content = content,
    )
}
