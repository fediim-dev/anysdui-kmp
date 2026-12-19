package dev.fediim.anysdui.compose.material3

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
