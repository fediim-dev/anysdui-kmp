package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.MAX_MESH_PATCHES
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedValue
import kotlinx.serialization.json.*

// Implementation behind CatalogValidator.validateBrushRef for the "meshGradient" type.

private val MESH_KEYS = setOf("type", "rows", "columns", "colors", "positions", "bicubic")

private const val MIN_MESH_VERTICES = 4

private const val MAX_MESH_VERTICES = (MAX_MESH_PATCHES + 1) * (MAX_MESH_PATCHES + 1)

internal fun CatalogValidator.validateMeshGradientRef(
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
        if (key !in MESH_KEYS) {
            fail(
                "Undeclared property '${echoedId(key)}' in meshGradient BrushRef",
                at(key),
            )
        }
    }
    val patchCounts = mutableMapOf<String, Int>()
    for (field in listOf("rows", "columns")) {
        val element = value[field]
        val number = element?.let { shaderNumberOrNull(it) }
        if (number == null || number % 1.0 != 0.0 || number !in 1.0..MAX_MESH_PATCHES.toDouble()) {
            fail(
                "meshGradient BrushRef '${echoedId(field)}' must be a whole number in 1..$MAX_MESH_PATCHES, got: ${echoedValue(element)}",
                at(field),
            )
        } else {
            patchCounts[field] = number.toInt()
        }
    }
    val rows = patchCounts["rows"]
    val columns = patchCounts["columns"]
    val vertexCount = if (rows != null && columns != null) (rows + 1) * (columns + 1) else null

    fun countFits(size: Int): Boolean =
        if (vertexCount != null) size == vertexCount
        else size in MIN_MESH_VERTICES..MAX_MESH_VERTICES

    val colorsElem = value["colors"]
    if (colorsElem !is JsonArray || !countFits(colorsElem.size)) {
        if (vertexCount != null) {
            fail(
                "meshGradient BrushRef requires 'colors' array with $vertexCount ColorRefs, one per vertex, got: ${echoedValue(colorsElem)}",
                at("colors"),
            )
        } else {
            fail(
                "meshGradient BrushRef requires 'colors' array with $MIN_MESH_VERTICES to $MAX_MESH_VERTICES ColorRefs, got: ${echoedValue(colorsElem)}",
                at("colors"),
            )
        }
    } else {
        for ((index, colorItem) in colorsElem.withIndex()) {
            validateColorRef(
                colorItem,
                surfaceId,
                childPath(at("colors"), index.toString()),
                errors,
            )
        }
    }
    val positionsElem = value["positions"]
    if (positionsElem != null) {
        if (positionsElem !is JsonArray || !countFits(positionsElem.size)) {
            fail(
                "meshGradient BrushRef 'positions' must be an array with one [x, y] per color, between $MIN_MESH_VERTICES and $MAX_MESH_VERTICES entries, got: ${echoedValue(positionsElem)}",
                at("positions"),
            )
        } else {
            for ((index, item) in positionsElem.withIndex()) {
                if (!isMeshPosition(item)) {
                    val itemPath = childPath(at("positions"), index.toString())
                    fail(
                        "meshGradient BrushRef 'positions' entry must be [x, y], each a finite number in 0.0..1.0, got: ${echoedValue(item)}",
                        itemPath,
                    )
                }
            }
        }
    }
    val bicubicElem = value["bicubic"]
    if (bicubicElem != null) {
        val bicubic = (bicubicElem as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
        if (bicubic == null) {
            fail(
                "meshGradient BrushRef 'bicubic' must be a boolean, got: ${echoedValue(bicubicElem)}",
                at("bicubic"),
            )
        }
    }
}

// True for a two-item array of numbers in 0.0..1.0, judged on the Double (not the narrowed Float).
private fun isMeshPosition(item: JsonElement): Boolean =
    item is JsonArray &&
        item.size == 2 &&
        item.all { coordinate -> shaderNumberOrNull(coordinate)?.let { it in 0.0..1.0 } == true }
