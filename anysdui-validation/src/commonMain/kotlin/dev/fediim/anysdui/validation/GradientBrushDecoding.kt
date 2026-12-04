package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Decodes a `radialGradient` brush object; the contract is [decodeBrushSpec]'s. */
internal fun decodeRadialGradientBrush(obj: JsonObject): BrushSpec.RadialGradient {
    val colorsArray =
        obj["colors"] as? JsonArray
            ?: throw SduiDecodeException("brush", "radialGradient missing 'colors' array")
    val colors = colorsArray.map { decodeColorSpec(it) }
    val stops = (obj["stops"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.float32OrNull() }
    return BrushSpec.RadialGradient(
        colors = colors,
        stops = stops,
        radius = obj.float("radius"),
        centerX = obj.float("centerX"),
        centerY = obj.float("centerY"),
    )
}

/** Decodes a `sweepGradient` brush object; the contract is [decodeBrushSpec]'s. */
internal fun decodeSweepGradientBrush(obj: JsonObject): BrushSpec.SweepGradient {
    val colorsArray =
        obj["colors"] as? JsonArray
            ?: throw SduiDecodeException("brush", "sweepGradient missing 'colors' array")
    val colors = colorsArray.map { decodeColorSpec(it) }
    val stops = (obj["stops"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.float32OrNull() }
    return BrushSpec.SweepGradient(
        colors = colors,
        stops = stops,
        centerX = obj.float("centerX"),
        centerY = obj.float("centerY"),
    )
}
