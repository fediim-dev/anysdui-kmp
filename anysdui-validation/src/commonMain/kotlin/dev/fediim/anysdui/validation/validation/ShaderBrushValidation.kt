package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.MAX_ECHOED_ID_LENGTH
import dev.fediim.anysdui.validation.MAX_SHADER_SOURCE_LENGTH
import dev.fediim.anysdui.validation.MAX_SHADER_UNIFORMS
import dev.fediim.anysdui.validation.ShaderPresets
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedValue
import dev.fediim.anysdui.validation.fitsFloat32
import kotlinx.serialization.json.*

// Implementation behind CatalogValidator.validateBrushRef for the "shader" type.

private val PRESET_LIST = ShaderPresets.names.joinToString()

private val COLOR_COUNTS = "${ShaderPresets.MIN_COLORS} to ${ShaderPresets.MAX_COLORS}"

private val CUSTOM_SHADER_KEYS = setOf("type", "source", "uniforms", "fallback")

private val UNIFORM_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")

private val GRADIENT_FALLBACK_TYPES = setOf("linearGradient", "radialGradient", "sweepGradient")

private val SHADER_KEYS = setOf("type", "preset", "colors", "uniforms", "speed", "fallback")

// The finite 32-bit number in [element], or null for anything else (string, boolean, 1e39).
internal fun shaderNumberOrNull(element: JsonElement): Double? {
    if (element !is JsonPrimitive || element.isString || element.booleanOrNull != null) return null
    return element.decimalOrNull()?.takeIf { it.fitsFloat32() }
}

internal fun CatalogValidator.validateShaderBrushRef(
    value: JsonObject,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
) {
    fun at(key: String) =
        if (path.isNotEmpty()) childPath(path, echoedId(key)!!) else pointerSegment(echoedId(key)!!)

    fun fail(message: String, at: String) {
        errors.add(A2uiError.Validation(message = message, surfaceId = surfaceId, path = at))
    }

    if (value.containsKey("source")) {
        if (value.containsKey("preset")) {
            fail("shader BrushRef takes either 'preset' or 'source', not both", at("source"))
        } else {
            validateCustomShaderBrushRef(value, surfaceId, path, errors)
        }
        return
    }
    for (key in value.keys) {
        if (key !in SHADER_KEYS) {
            fail(
                "Undeclared property '${echoedId(key)}' in shader BrushRef",
                at(key),
            )
        }
    }
    val presetElem = value["preset"]
    val preset = (presetElem as? JsonPrimitive)?.takeIf { it.isString }?.content
    val declared = preset?.let { ShaderPresets.uniforms(it) }
    if (declared == null) {
        fail(
            "shader BrushRef 'preset' must be one of $PRESET_LIST, got: ${echoedValue(presetElem)}",
            at("preset"),
        )
    }
    val colorsElem = value["colors"]
    if (
        colorsElem !is JsonArray ||
            colorsElem.size !in ShaderPresets.MIN_COLORS..ShaderPresets.MAX_COLORS
    ) {
        fail(
            "shader BrushRef requires 'colors' array with $COLOR_COUNTS ColorRefs, got: ${echoedValue(colorsElem)}",
            at("colors"),
        )
    } else {
        for ((idx, colorItem) in colorsElem.withIndex()) {
            validateColorRef(
                colorItem,
                surfaceId,
                "${at("colors")}/$idx",
                errors,
            )
        }
    }
    val uniformsElem = value["uniforms"]
    if (uniformsElem != null) {
        if (uniformsElem !is JsonObject) {
            fail(
                "shader BrushRef 'uniforms' must be an object, got: ${echoedValue(uniformsElem)}",
                at("uniforms"),
            )
        } else {
            for ((name, element) in uniformsElem) {
                val uniformPath = childPath(at("uniforms"), echoedId(name)!!)
                val uniform = declared?.firstOrNull { it.name == name }
                if (uniform == null) {
                    if (declared != null) {
                        val uniformNames = declared.joinToString { it.name }
                        fail(
                            "shader BrushRef preset has no uniform '${echoedId(name)}'; expected one of $uniformNames",
                            uniformPath,
                        )
                    }
                    continue
                }
                val number = shaderNumberOrNull(element)
                if (
                    number == null ||
                        number.toFloat() !in uniform.range.start..uniform.range.endInclusive
                ) {
                    val rangeText = "${uniform.range.start}..${uniform.range.endInclusive}"
                    fail(
                        "shader BrushRef uniform '${echoedId(name)}' must be a finite number in $rangeText, got: ${echoedValue(element)}",
                        uniformPath,
                    )
                }
            }
        }
    }
    val speedElem = value["speed"]
    if (speedElem != null) {
        val speed = shaderNumberOrNull(speedElem)
        val range = ShaderPresets.SPEED_RANGE
        if (speed == null || speed.toFloat() !in range.start..range.endInclusive) {
            val rangeText = "${range.start}..${range.endInclusive}"
            fail(
                "shader BrushRef 'speed' must be a finite number in $rangeText, got: ${echoedValue(speedElem)}",
                at("speed"),
            )
        }
    }
    value["fallback"]?.let { validateColorRef(it, surfaceId, at("fallback"), errors) }
}

private fun CatalogValidator.validateCustomShaderBrushRef(
    value: JsonObject,
    surfaceId: String,
    path: String,
    errors: MutableList<A2uiError.Validation>,
) {
    fun at(key: String) =
        if (path.isNotEmpty()) childPath(path, echoedId(key)!!) else pointerSegment(echoedId(key)!!)

    fun fail(message: String, at: String) {
        errors.add(A2uiError.Validation(message = message, surfaceId = surfaceId, path = at))
    }

    for (key in value.keys) {
        if (key !in CUSTOM_SHADER_KEYS) {
            fail("Undeclared property '${echoedId(key)}' in custom shader BrushRef", at(key))
        }
    }
    val source = (value["source"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (source == null || source.isEmpty()) {
        fail(
            "custom shader BrushRef 'source' must be a non-empty string, got: ${echoedValue(value["source"])}",
            at("source"),
        )
    } else if (source.length > MAX_SHADER_SOURCE_LENGTH) {
        fail(
            "custom shader BrushRef 'source' is ${source.length} characters; at most $MAX_SHADER_SOURCE_LENGTH",
            at("source"),
        )
    }
    val uniformsElem = value["uniforms"]
    if (uniformsElem != null) {
        if (uniformsElem !is JsonObject) {
            fail(
                "custom shader BrushRef 'uniforms' must be an object, got: ${echoedValue(uniformsElem)}",
                at("uniforms"),
            )
        } else if (uniformsElem.size > MAX_SHADER_UNIFORMS) {
            fail(
                "custom shader BrushRef has ${uniformsElem.size} uniforms; at most $MAX_SHADER_UNIFORMS",
                at("uniforms"),
            )
        } else {
            for ((name, element) in uniformsElem) {
                val uniformPath = childPath(at("uniforms"), echoedId(name)!!)
                if (name.length > MAX_ECHOED_ID_LENGTH || !UNIFORM_NAME.matches(name)) {
                    fail(
                        "custom shader BrushRef uniform name '${echoedId(name)}' must match [A-Za-z_][A-Za-z0-9_]* and be at most $MAX_ECHOED_ID_LENGTH characters",
                        uniformPath,
                    )
                } else if (element is JsonObject) {
                    validateColorRef(element, surfaceId, uniformPath, errors)
                } else if (shaderNumberOrNull(element) == null) {
                    fail(
                        "custom shader BrushRef uniform '${echoedId(name)}' must be a finite number or a ColorRef, got: ${echoedValue(element)}",
                        uniformPath,
                    )
                }
            }
        }
    }
    val fallback = value["fallback"]
    val fallbackType = ((fallback as? JsonObject)?.get("type") as? JsonPrimitive)?.content
    when {
        fallbackType == "color" -> validateColorRef(fallback!!, surfaceId, at("fallback"), errors)
        fallbackType in GRADIENT_FALLBACK_TYPES ->
            validateBrushRef(fallback as JsonObject, surfaceId, at("fallback"), errors)
        else ->
            fail(
                "custom shader BrushRef 'fallback' must be a ColorRef or a linearGradient, radialGradient or sweepGradient BrushRef, got: ${echoedValue(fallback)}",
                at("fallback"),
            )
    }
}
