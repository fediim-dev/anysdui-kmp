package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import dev.fediim.anysdui.validation.BrushSpec
import dev.fediim.anysdui.validation.MAX_SHADER_SOURCE_LENGTH
import dev.fediim.anysdui.validation.MAX_SHADER_UNIFORMS
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ShaderPresets

/**
 * Builds a runtime shader from the SkSL/AGSL [program] with the named float [uniforms].
 *
 * [Invariant] Never throws. Null means this target or OS version cannot run runtime shaders, or the
 * program did not compile.
 */
internal expect fun makeRuntimeShader(program: String, uniforms: Map<String, FloatArray>): Shader?

// One instance, so `remember` keys on a stable value on every target.
private val platformShaderFactory: (String, Map<String, FloatArray>) -> Shader? =
    ::makeRuntimeShader

// ponytail: the five preset programs are compile-time constants chosen by an enum-checked preset
// name; agent text reaches the shader compiler only through resolveCustomShaderBrush, behind the
// host opt-in and the caps (C5, C6).
private const val PRELUDE =
    """
uniform float2 u_size;
uniform float u_time;
uniform float u_colorCount;
uniform float4 u_color0;
uniform float4 u_color1;
uniform float4 u_color2;
uniform float4 u_color3;
float4 gradientAt(float t) {
    float n = max(u_colorCount - 1.0, 1.0);
    float x = clamp(t, 0.0, 1.0) * n;
    float4 a = u_color0;
    float4 b = u_color1;
    float f = x;
    if (x >= 1.0) { a = u_color1; b = u_color2; f = x - 1.0; }
    if (x >= 2.0) { a = u_color2; b = u_color3; f = x - 2.0; }
    return mix(a, b, clamp(f, 0.0, 1.0));
}
float hash(float2 q) {
    return fract(sin(dot(q, float2(127.1, 311.7))) * 43758.5453);
}
"""

private val PROGRAMS: Map<String, String> =
    mapOf(
        "liquidGradient" to
            (PRELUDE +
                """
uniform float u_scale;
uniform float u_distortion;
half4 main(float2 p) {
    float2 uv = p / u_size;
    uv += u_distortion * 0.15 * float2(
        sin(uv.y * 6.2831 * u_scale + u_time),
        cos(uv.x * 6.2831 * u_scale + u_time));
    return half4(mix(gradientAt(uv.x), gradientAt(uv.y), 0.5));
}
"""),
        "aurora" to
            (PRELUDE +
                """
uniform float u_intensity;
uniform float u_scale;
half4 main(float2 p) {
    float2 uv = p / u_size;
    float w = sin(uv.x * 6.2831 * u_scale + u_time) * 0.15
        + sin(uv.x * 12.0 * u_scale - u_time * 0.7) * 0.08;
    float band = smoothstep(0.5, 0.0, abs(uv.y - 0.5 - w));
    float4 glow = gradientAt(uv.x * 0.5 + 0.5);
    return half4(mix(u_color0, glow, band * u_intensity));
}
"""),
        "radialGlow" to
            (PRELUDE +
                """
uniform float u_centerX;
uniform float u_centerY;
uniform float u_radius;
half4 main(float2 p) {
    float2 q = (p - float2(u_centerX, u_centerY) * u_size) / min(u_size.x, u_size.y);
    return half4(gradientAt(length(q) / u_radius));
}
"""),
        "diagonalStripes" to
            (PRELUDE +
                """
uniform float u_angleDegrees;
uniform float u_count;
half4 main(float2 p) {
    float a = radians(u_angleDegrees);
    float2 dir = float2(cos(a), sin(a));
    float t = dot(p, dir) / min(u_size.x, u_size.y) * u_count * 0.5 + u_time * 0.2;
    float s = smoothstep(0.45, 0.55, fract(t));
    float4 base = gradientAt(dot(p / u_size, float2(0.5, 0.5)) * 2.0);
    return half4(base * (1.0 - 0.25 * s));
}
"""),
        "noiseGrain" to
            (PRELUDE +
                """
uniform float u_amount;
uniform float u_scale;
half4 main(float2 p) {
    float4 base = gradientAt(dot(p / u_size, float2(0.5, 0.5)) * 2.0);
    float n = hash(floor(p / (2.0 / u_scale)) + floor(u_time * 10.0)) - 0.5;
    return half4(float4(base.rgb + n * u_amount * base.a, base.a));
}
"""),
    )

// Premultiplied, so the programs can mix colors directly.
private fun Color.premultipliedFloats(): FloatArray =
    floatArrayOf(red * alpha, green * alpha, blue * alpha, alpha)

private fun shaderUniformMap(
    spec: BrushSpec.Shader,
    colors: List<Color>,
    size: Size,
    time: Float,
): Map<String, FloatArray> {
    val map = LinkedHashMap<String, FloatArray>()
    map["u_size"] = floatArrayOf(size.width, size.height)
    map["u_time"] = floatArrayOf(time)
    map["u_colorCount"] = floatArrayOf(colors.size.coerceAtMost(ShaderPresets.MAX_COLORS).toFloat())
    for (i in 0 until ShaderPresets.MAX_COLORS) {
        map["u_color$i"] = (colors.getOrNull(i) ?: Color.Transparent).premultipliedFloats()
    }
    for (uniform in ShaderPresets.uniforms(spec.preset).orEmpty()) {
        val value = (spec.uniforms[uniform.name] ?: uniform.default)
        map["u_${uniform.name}"] =
            floatArrayOf(value.coerceIn(uniform.range.start, uniform.range.endInclusive))
    }
    return map
}

/**
 * A brush that draws a built-in shader preset.
 *
 * [Invariant] Equal fields give equal brushes, so a recomposition that rebuilds one does not
 * invalidate a draw. [createShader] never throws: when [makeShader] gives null it returns a linear
 * gradient over the colors.
 */
internal class PresetShaderBrush(
    private val spec: BrushSpec.Shader,
    private val colors: List<Color>,
    private val time: Float,
    private val makeShader: (String, Map<String, FloatArray>) -> Shader?,
) : ShaderBrush() {

    override fun createShader(size: Size): Shader {
        val program = PROGRAMS[spec.preset]
        val shader = program?.let { makeShader(it, shaderUniformMap(spec, colors, size, time)) }
        if (shader != null) return shader
        val gradient =
            if (colors.size >= 2) colors else List(2) { colors.firstOrNull() ?: Color.Transparent }
        return LinearGradientShader(Offset.Zero, Offset(size.width, size.height), gradient)
    }

    override fun equals(other: Any?): Boolean =
        other is PresetShaderBrush &&
            spec == other.spec &&
            colors == other.colors &&
            time == other.time &&
            makeShader == other.makeShader

    override fun hashCode(): Int =
        31 * (31 * (31 * spec.hashCode() + colors.hashCode()) + time.hashCode()) +
            makeShader.hashCode()

    override fun toString(): String = "PresetShaderBrush(spec=$spec, time=$time)"
}

/**
 * Resolves [spec] to a brush that draws its preset, or its fallback where the platform cannot run
 * shaders.
 *
 * [Invariant] Never throws. Unsupported platforms get the fallback of the I5 order: the explicit
 * `fallback` color, else a linear gradient of the resolved colors, else one solid color, else null
 * with no colors; the first use of an unsupported preset reports one diagnostic. Time is 0 when
 * `speed` is 0 or reduced motion is on. [makeShader] is the seam for tests.
 */
@Composable
internal fun RenderScope.resolveShaderBrush(
    spec: BrushSpec.Shader,
    makeShader: (String, Map<String, FloatArray>) -> Shader? = platformShaderFactory,
): Brush? {
    val colors = spec.colors.mapNotNull { resolveColorSpec(it) }
    val explicit = spec.fallback?.let { resolveColorSpec(it) }
    val fallback: Brush? =
        when {
            explicit != null -> SolidColor(explicit)
            colors.size >= 2 -> Brush.linearGradient(colors)
            colors.size == 1 -> SolidColor(colors.first())
            else -> null
        }
    val program = PROGRAMS[spec.preset]
    if (program == null || colors.isEmpty()) return fallback
    val supported =
        remember(spec.preset, makeShader) {
            makeShader(
                program,
                shaderUniformMap(spec, listOf(Color.Black, Color.White), Size(1f, 1f), 0f),
            ) != null
        }
    if (!supported) {
        SduiDiagnostics.reportOnce(
            "AnySDUI: shader brush preset '${spec.preset}' cannot run on this platform; drawing its fallback."
        )
        return fallback
    }
    val animated = spec.speed != 0f && !LocalReducedMotion.current
    // ponytail: recomposes every frame while animated; upgrade path is a draw-phase modifier.
    val time =
        if (animated) {
            val seconds by
                produceState(0f, spec.speed) {
                    var start = -1L
                    while (true) {
                        withFrameNanos { now ->
                            if (start < 0L) start = now
                            value = (now - start) / 1_000_000_000f * spec.speed
                        }
                    }
                }
            seconds
        } else {
            0f
        }
    return PresetShaderBrush(spec, colors, time, makeShader)
}

/** First Android API level that runs runtime shaders. */
internal const val MIN_RUNTIME_SHADER_SDK = 33

/** Whether Android API level [androidSdkInt] runs runtime shaders. */
internal fun runtimeShaderAllowedOn(androidSdkInt: Int): Boolean =
    androidSdkInt >= MIN_RUNTIME_SHADER_SDK

/**
 * Most compiled runtime effects a platform factory keeps; a factory clears its cache when it holds
 * this many, so agent-supplied source cannot grow it without bound.
 */
internal const val MAX_CACHED_RUNTIME_EFFECTS = 64

/**
 * Names [spec] in diagnostics as `"<source.length>-<hex hash of source and uniform names>"`.
 *
 * [Invariant] Equal source and uniform names give equal keys; the key never holds source text.
 */
internal fun customShaderKey(spec: BrushSpec.CustomShader): String {
    val names = (spec.floatUniforms.keys + spec.colorUniforms.keys).sorted()
    val hash = (spec.source + "\n" + names.joinToString("\n")).hashCode().toUInt()
    return "${spec.source.length}-${hash.toString(16)}"
}

private const val CUSTOM_SHADER_OFF_MESSAGE =
    "AnySDUI: custom shader source is off on this host (SurfaceHost.allowCustomShaderSource); drawing its fallback."

/** A brush that draws one already compiled [shader] at any size. */
private class HeldShaderBrush(private val shader: Shader) : ShaderBrush() {
    override fun createShader(size: Size): Shader = shader

    override fun equals(other: Any?): Boolean = other is HeldShaderBrush && shader === other.shader

    override fun hashCode(): Int = shader.hashCode()
}

/**
 * Resolves [spec] to a brush that draws its source, or its fallback.
 *
 * [Invariant] Never throws. The fallback is drawn, with one diagnostic and nothing compiled, when
 * the host does not set [SurfaceHost.allowCustomShaderSource]; when the source is over
 * `MAX_SHADER_SOURCE_LENGTH` characters, there are over `MAX_SHADER_UNIFORMS` uniforms or a float
 * uniform is not finite; and when [makeShader] gives null. The source compiles once per brush
 * instance, not per size. Float uniforms are one-element arrays and color uniforms premultiplied
 * RGBA. [makeShader] is the seam for tests.
 */
@Composable
internal fun RenderScope.resolveCustomShaderBrush(
    spec: BrushSpec.CustomShader,
    makeShader: (String, Map<String, FloatArray>) -> Shader? = platformShaderFactory,
): Brush {
    val fallback = brush(spec.fallback)
    if (state.host?.allowCustomShaderSource != true) {
        SduiDiagnostics.reportOnce(CUSTOM_SHADER_OFF_MESSAGE)
        return fallback
    }
    // Hashes the whole source: once per spec, not per recomposition.
    val key = remember(spec) { customShaderKey(spec) }
    val overCaps =
        spec.source.length > MAX_SHADER_SOURCE_LENGTH ||
            spec.floatUniforms.size + spec.colorUniforms.size > MAX_SHADER_UNIFORMS ||
            spec.floatUniforms.values.any { !it.isFinite() }
    if (overCaps) {
        SduiDiagnostics.reportOnce(
            "AnySDUI: custom shader $key is over the caps (8192 characters, 32 uniforms, finite floats); drawing its fallback."
        )
        return fallback
    }
    val colors = spec.colorUniforms.mapValues { resolveColorSpec(it.value) ?: Color.Transparent }
    val shader =
        remember(spec, colors, makeShader) {
            val uniforms = LinkedHashMap<String, FloatArray>()
            for ((name, value) in spec.floatUniforms) uniforms[name] = floatArrayOf(value)
            for ((name, color) in colors) uniforms[name] = color.premultipliedFloats()
            try {
                makeShader(spec.source, uniforms)
            } catch (_: Throwable) {
                null
            }
        }
    if (shader == null) {
        SduiDiagnostics.reportOnce(
            "AnySDUI: custom shader $key did not compile or cannot run on this platform; drawing its fallback."
        )
        return fallback
    }
    return HeldShaderBrush(shader)
}
