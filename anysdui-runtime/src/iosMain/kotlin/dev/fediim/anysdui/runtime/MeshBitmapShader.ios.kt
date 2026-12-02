package dev.fediim.anysdui.runtime

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.SamplingMode

internal actual fun scaledImageShader(bitmap: ImageBitmap, scaleX: Float, scaleY: Float): Shader =
    bitmap
        .asSkiaBitmap()
        .also { it.setImmutable() }
        .makeShader(
            FilterTileMode.CLAMP,
            FilterTileMode.CLAMP,
            SamplingMode.LINEAR,
            Matrix33.makeScale(scaleX, scaleY),
        )
        .asComposeShader()
