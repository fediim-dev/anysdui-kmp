package dev.fediim.anysdui.runtime

import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader.TileMode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asAndroidBitmap

internal actual fun scaledImageShader(bitmap: ImageBitmap, scaleX: Float, scaleY: Float): Shader =
    BitmapShader(bitmap.asAndroidBitmap(), TileMode.CLAMP, TileMode.CLAMP).also {
        it.setLocalMatrix(Matrix().apply { setScale(scaleX, scaleY) })
    }
