package dev.fediim.anysdui.runtime

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Service Provider Interface (SPI) for resolving theme-token references to concrete platform
 * assets.
 */
public interface ResourceResolver {
    /**
     * Resolves a theme color reference token (e.g. "primaryColor") to a Compose Color.
     *
     * [Invariant] Should not throw on unrecognized tokens; callers expect a fallback Color (e.g.
     * [Color.Unspecified]) or diagnostics.
     */
    @Composable public fun resolveColor(token: String): Color

    /**
     * Resolves a theme typography reference token (e.g. "bodyText") to a Compose TextStyle.
     *
     * [Invariant] Callers fall back to [TextStyle.Default] when unresolvable.
     */
    @Composable public fun resolveTypography(token: String): TextStyle

    /**
     * Resolves a theme icon reference token (e.g. "starIcon") to a Compose ImageVector.
     *
     * [Invariant] Unresolvable tokens should report diagnostics or fall back to a default indicator
     * icon.
     */
    @Composable public fun resolveIcon(token: String): ImageVector

    /**
     * Resolves a theme shape reference token (e.g. "medium", "small", "circle") to a Compose Shape.
     *
     * [Invariant] Never throws. Default implementation resolves standard design token names with
     * fallback to RectangleShape.
     */
    @Composable
    public fun resolveShape(token: String): Shape {
        return when (token.lowercase()) {
            "extrasmall",
            "extra-small",
            "xs" -> RoundedCornerShape(4.dp)
            "small",
            "sm" -> RoundedCornerShape(8.dp)
            "medium",
            "md" -> RoundedCornerShape(12.dp)
            "large",
            "lg" -> RoundedCornerShape(16.dp)
            "extralarge",
            "extra-large",
            "xl" -> RoundedCornerShape(28.dp)
            "circle" -> CircleShape
            else -> RectangleShape
        }
    }

    /**
     * Resolves a theme elevation reference token (e.g. "level1", "level2") to a Dp elevation depth.
     *
     * [Invariant] Never throws. Default implementation resolves Material 3 elevation levels with
     * fallback to 0.dp.
     */
    @Composable
    public fun resolveElevation(token: String): Dp {
        return when (token.lowercase()) {
            "level0" -> 0.dp
            "level1" -> 1.dp
            "level2" -> 3.dp
            "level3" -> 6.dp
            "level4" -> 8.dp
            "level5" -> 12.dp
            else -> 0.dp
        }
    }

    /**
     * Resolves a theme dimension reference token (e.g. "xs", "sm", "md", "lg", "xl", "xxl") to a
     * Compose [Dp].
     *
     * [Invariant] Never throws. Default implementation resolves standard spacing tokens with
     * fallback to 0.dp.
     */
    @Composable
    public fun resolveDimen(token: String): Dp {
        return when (token.lowercase()) {
            "xs",
            "extra-small",
            "extrasmall" -> 4.dp
            "sm",
            "small" -> 8.dp
            "md",
            "medium" -> 12.dp
            "lg",
            "large" -> 16.dp
            "xl",
            "extra-large",
            "extralarge" -> 24.dp
            "xxl",
            "extra-extra-large",
            "extraextralarge" -> 32.dp
            else -> 0.dp
        }
    }
}
