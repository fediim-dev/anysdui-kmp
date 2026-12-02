package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * The most patches a `meshGradient` brush has along one axis, so `rows` and `columns` lie in
 * `1..MAX_MESH_PATCHES` and a mesh has at most `(MAX_MESH_PATCHES + 1)` squared vertices.
 *
 * [Invariant] The decoder, the validator and the renderer read this constant, and the
 * `meshGradient` BrushRef schema branch is pinned to it by a test.
 */
@AnysduiInternalApi const val MAX_MESH_PATCHES: Int = 4

/**
 * Decodes a `meshGradient` brush object.
 *
 * [Invariant] Clamps instead of throwing so rendering never fails: `rows` and `columns` are clamped
 * into `1..MAX_MESH_PATCHES`, a coordinate is clamped into `0.0..1.0`, a coordinate that is no
 * finite 32-bit number (or a malformed `positions` entry) is kept as NaN, which the renderer reads
 * as that vertex's even-grid position, a `positions` that is no array is absent and `bicubic` that
 * is no boolean is false. Throws [SduiDecodeException] for a missing or non-numeric `rows` or
 * `columns`, for missing `colors` and for a `colors` or `positions` whose size is not the vertex
 * count.
 */
internal fun decodeMeshGradientBrush(obj: JsonObject): BrushSpec.MeshGradient {
    val rows = meshPatchCount(obj, "rows")
    val columns = meshPatchCount(obj, "columns")
    val vertexCount = (rows + 1) * (columns + 1)
    val colorsArray =
        obj["colors"] as? JsonArray
            ?: throw SduiDecodeException("brush", "meshGradient missing 'colors' array")
    if (colorsArray.size != vertexCount) {
        throw SduiDecodeException("brush", "meshGradient 'colors' must hold $vertexCount entries")
    }
    val colors = colorsArray.map { decodeColorSpec(it) }
    val positions =
        (obj["positions"] as? JsonArray)?.let { array ->
            if (array.size != vertexCount) {
                throw SduiDecodeException(
                    "brush",
                    "meshGradient 'positions' must hold $vertexCount entries",
                )
            }
            array.map { decodeMeshPosition(it) }
        }
    val bicubic =
        (obj["bicubic"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: false
    return BrushSpec.MeshGradient(rows, columns, colors, positions, bicubic)
}

private fun meshPatchCount(obj: JsonObject, name: String): Int {
    val primitive = (obj[name] as? JsonPrimitive)?.takeIf { !it.isString }
    val number = primitive?.decimalOrNull()
    if (number == null || !number.isFinite()) {
        throw SduiDecodeException("brush", "meshGradient missing number '$name'")
    }
    return number.coerceIn(1.0, MAX_MESH_PATCHES.toDouble()).toInt()
}

private fun decodeMeshPosition(element: JsonElement): Pair<Float, Float> {
    val pair = element as? JsonArray
    if (pair == null || pair.size != 2) return Pair(Float.NaN, Float.NaN)
    return Pair(meshCoordinate(pair[0]), meshCoordinate(pair[1]))
}

private fun meshCoordinate(element: JsonElement): Float =
    (element as? JsonPrimitive)?.takeIf { !it.isString }?.float32OrNull()?.coerceIn(0f, 1f)
        ?: Float.NaN
