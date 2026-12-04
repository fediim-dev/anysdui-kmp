package dev.fediim.anysdui.runtime

import android.annotation.SuppressLint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.ui.graphics.Shader

// The gate is runtimeShaderAllowedOn (L12); lint cannot see an SDK check through a common function.
@SuppressLint("NewApi")
internal actual fun makeRuntimeShader(program: String, uniforms: Map<String, FloatArray>): Shader? {
    if (!runtimeShaderAllowedOn(Build.VERSION.SDK_INT)) return null
    return try {
        val shader = RuntimeShader(program)
        for ((name, values) in uniforms) shader.setFloatUniform(name, values)
        shader
    } catch (_: Throwable) {
        null
    }
}
