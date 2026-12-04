package dev.fediim.anysdui.runtime

import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.asComposeShader
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import platform.Foundation.NSLock

private val effects = HashMap<String, RuntimeEffect>()
// ponytail: compiles are serialised under one lock; a per-program lock is the upgrade if that
// matters.
private val effectsLock = NSLock()

internal actual fun makeRuntimeShader(program: String, uniforms: Map<String, FloatArray>): Shader? =
    try {
        val effect = effectsLock.run {
            lock()
            try {
                if (effects.size >= MAX_CACHED_RUNTIME_EFFECTS) effects.clear()
                effects.getOrPut(program) { RuntimeEffect.makeForShader(program) }
            } finally {
                unlock()
            }
        }
        val builder = RuntimeShaderBuilder(effect)
        for ((name, values) in uniforms) builder.uniform(name, values)
        builder.makeShader().asComposeShader()
    } catch (_: Throwable) {
        null
    }
