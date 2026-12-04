package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Decodes a `shader` brush object.
 *
 * [Invariant] Clamps instead of throwing so rendering never fails: colors are cut to
 * [ShaderPresets.MAX_COLORS], uniforms the preset lacks are dropped, values are clamped into their
 * range (a value that is not a finite number takes its default) and `speed` is clamped into
 * [ShaderPresets.SPEED_RANGE]. Throws [SduiDecodeException] for a missing or unknown `preset` and
 * for missing `colors`.
 *
 * [Invariant] An object with a `source` key decodes as [BrushSpec.CustomShader] instead: a number
 * uniform that is not finite and a colour uniform that does not decode are dropped, and no cap is
 * cut (the renderer refuses an over-cap shader). Throws [SduiDecodeException] when `source` is not
 * a string or `fallback` is missing or is neither a ColorRef nor a linear, radial or sweep
 * gradient.
 */
internal fun decodeShaderBrush(obj: JsonObject): BrushSpec {
    if (obj.containsKey("source")) return decodeCustomShaderBrush(obj)
    val preset =
        (obj["preset"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw SduiDecodeException("brush", "shader missing 'preset'")
    val declared =
        ShaderPresets.uniforms(preset)
            ?: throw SduiDecodeException("brush", "unknown shader preset '$preset'")
    val colorsArray =
        obj["colors"] as? JsonArray
            ?: throw SduiDecodeException("brush", "shader missing 'colors' array")
    val colors = colorsArray.take(ShaderPresets.MAX_COLORS).map { decodeColorSpec(it) }
    val given = obj["uniforms"] as? JsonObject
    val uniforms = LinkedHashMap<String, Float>()
    for (uniform in declared) {
        val element = given?.get(uniform.name) ?: continue
        val number = (element as? JsonPrimitive)?.takeIf { !it.isString }?.float32OrNull()
        uniforms[uniform.name] =
            number?.coerceIn(uniform.range.start, uniform.range.endInclusive) ?: uniform.default
    }
    val speed =
        obj.float("speed")
            ?.coerceIn(
                ShaderPresets.SPEED_RANGE.start,
                ShaderPresets.SPEED_RANGE.endInclusive,
            ) ?: 0f
    return BrushSpec.Shader(
        preset = preset,
        colors = colors,
        uniforms = uniforms,
        speed = speed,
        fallback = obj["fallback"]?.let { decodeColorSpec(it) },
    )
}

private fun decodeCustomShaderBrush(obj: JsonObject): BrushSpec.CustomShader {
    val source =
        (obj["source"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw SduiDecodeException("brush", "shader 'source' must be a string")
    val fallbackObj =
        obj["fallback"] as? JsonObject
            ?: throw SduiDecodeException("brush", "custom shader missing 'fallback'")
    val fallback =
        when ((fallbackObj["type"] as? JsonPrimitive)?.content) {
            "color" -> BrushSpec.Solid(decodeColorSpec(fallbackObj))
            "linearGradient",
            "radialGradient",
            "sweepGradient" -> decodeBrushSpec(fallbackObj)
            else ->
                throw SduiDecodeException(
                    "brush",
                    "custom shader 'fallback' must be a ColorRef or a gradient",
                )
        }
    val floats = LinkedHashMap<String, Float>()
    val colors = LinkedHashMap<String, ColorSpec>()
    for ((name, element) in obj["uniforms"] as? JsonObject ?: JsonObject(emptyMap())) {
        if (element is JsonObject) {
            try {
                colors[name] = decodeColorSpec(element)
            } catch (_: SduiDecodeException) {
                // A malformed colour uniform is left out, as a non-finite float is.
            }
        } else {
            val number = (element as? JsonPrimitive)?.takeIf { !it.isString }?.float32OrNull()
            if (number != null) floats[name] = number
        }
    }
    return BrushSpec.CustomShader(source, fallback, floats, colors)
}
