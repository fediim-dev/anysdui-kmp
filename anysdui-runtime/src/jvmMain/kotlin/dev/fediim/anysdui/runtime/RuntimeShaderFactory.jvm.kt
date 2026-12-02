package dev.fediim.anysdui.runtime

import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asComposeShader
import java.util.concurrent.ConcurrentHashMap
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

// Concurrent: scenes may render on worker threads; a duplicate compile in a race is harmless.
private val effects = ConcurrentHashMap<String, RuntimeEffect>()

internal actual fun makeRuntimeShader(program: String, uniforms: Map<String, FloatArray>): Shader? =
    try {
        if (effects.size >= MAX_CACHED_RUNTIME_EFFECTS) effects.clear()
        val effect = effects.getOrPut(program) { RuntimeEffect.makeForShader(program) }
        val builder = RuntimeShaderBuilder(effect)
        for ((name, values) in uniforms) builder.uniform(name, values)
        builder.makeShader().asComposeShader()
    } catch (_: Throwable) {
        null
    }
