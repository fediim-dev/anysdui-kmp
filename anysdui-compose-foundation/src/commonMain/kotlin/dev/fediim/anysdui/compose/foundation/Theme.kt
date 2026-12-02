package dev.fediim.anysdui.compose.foundation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiCatalog
import dev.fediim.anysdui.annotations.SduiTheme

/** Entry point and metadata for the Compose Foundation SDUI catalog. */
@SduiCatalog(
    title = "Compose Foundation",
    description =
        "Compose Foundation SDUI catalog providing primitive layout and input components.",
)
object DsTheme

/** Standard colors mapped for the Foundation SDUI. */
@SduiTheme(ResType.COLOR)
object FoundationColors {
    val transparent = Color.Transparent
    val black = Color.Black
    val white = Color.White
    val red = Color.Red
    val green = Color.Green
    val blue = Color.Blue
    val gray = Color.Gray
    val lightGray = Color.LightGray
    val darkGray = Color.DarkGray
    val unspecified = Color.Unspecified
}

/** Standard typography styles mapped for the Foundation SDUI. */
@SduiTheme(ResType.TYPOGRAPHY)
object FoundationTypography {
    val default = TextStyle.Default
}

/** Standard vector icons mapped for the Foundation SDUI. */
@SduiTheme(ResType.ICON)
object FoundationIcons {
    val dummy: ImageVector =
        ImageVector.Builder(
                name = "Dummy",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1f,
            ) {
                moveTo(0f, 0f)
                lineTo(24f, 24f)
            }
            .build()
}
