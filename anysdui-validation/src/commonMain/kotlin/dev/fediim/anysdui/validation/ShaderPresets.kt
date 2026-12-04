package dev.fediim.anysdui.validation

/**
 * One tunable number of a shader preset.
 *
 * [Invariant] [default] lies inside [range].
 */
@AnysduiInternalApi
data class ShaderUniform(
    val name: String,
    val range: ClosedFloatingPointRange<Float>,
    val default: Float,
)

/**
 * The built-in shader presets a `shader` brush can name, with the uniforms and ranges each accepts.
 *
 * [Invariant] This table is the only source of preset names and uniform ranges: the validator, the
 * decoder, the renderer and the Playground read it, and the `shader` BrushRef schema branch is
 * pinned to it by a test. Custom shader source is the separate [BrushSpec.CustomShader] form.
 */
@AnysduiInternalApi
object ShaderPresets {
    const val MIN_COLORS = 2
    const val MAX_COLORS = 4

    /** Seconds-of-frame-time multiplier; 0 draws a static frame. */
    val SPEED_RANGE: ClosedFloatingPointRange<Float> = 0f..10f

    private val table: Map<String, List<ShaderUniform>> =
        linkedMapOf(
            "liquidGradient" to
                listOf(
                    ShaderUniform("scale", 0.25f..4f, 1f),
                    ShaderUniform("distortion", 0f..1f, 0.3f),
                ),
            "aurora" to
                listOf(
                    ShaderUniform("intensity", 0f..1f, 0.7f),
                    ShaderUniform("scale", 0.25f..4f, 1f),
                ),
            "radialGlow" to
                listOf(
                    ShaderUniform("centerX", 0f..1f, 0.5f),
                    ShaderUniform("centerY", 0f..1f, 0.5f),
                    ShaderUniform("radius", 0.05f..2f, 0.6f),
                ),
            "diagonalStripes" to
                listOf(
                    ShaderUniform("angleDegrees", -180f..180f, 45f),
                    ShaderUniform("count", 1f..64f, 12f),
                ),
            "noiseGrain" to
                listOf(
                    ShaderUniform("amount", 0f..1f, 0.15f),
                    ShaderUniform("scale", 0.25f..4f, 1f),
                ),
        )

    val names: List<String> = table.keys.toList()

    /** The uniforms of [preset] in declaration order, or null when [preset] is not a preset. */
    fun uniforms(preset: String): List<ShaderUniform>? = table[preset]
}
