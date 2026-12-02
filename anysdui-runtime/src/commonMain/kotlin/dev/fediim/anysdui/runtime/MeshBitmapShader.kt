package dev.fediim.anysdui.runtime

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shader

/**
 * A shader that draws [bitmap] scaled by [scaleX] and [scaleY] from the top-left corner.
 *
 * [Invariant] Edges clamp and pixels are sampled linearly, so a bitmap drawn larger than it is
 * stays smooth. Never throws for a finite scale.
 */
internal expect fun scaledImageShader(bitmap: ImageBitmap, scaleX: Float, scaleY: Float): Shader
