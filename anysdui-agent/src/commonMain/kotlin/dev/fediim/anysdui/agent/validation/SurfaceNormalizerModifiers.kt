package dev.fediim.anysdui.agent.validation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Deterministic normalization, scope sanitization, and malformed-item filtering for Compose
 * `modifier` op arrays.
 */
internal object SurfaceNormalizerModifiers {
    private val WEIGHT_ALLOWED = setOf("type", "weight", "fill")
    private val ALPHA_ALLOWED = setOf("type", "alpha")
    private val ZINDEX_ALLOWED = setOf("type", "z")
    private val ROTATE_ALLOWED = setOf("type", "degrees")
    private val ASPECT_RATIO_ALLOWED = setOf("type", "ratio", "matchHeightConstraintsFirst")
    private val BORDER_ALLOWED = setOf("type", "width", "color", "brush", "shape")
    private val SHADOW_ALLOWED =
        setOf("type", "elevation", "shape", "clip", "ambientColor", "spotColor")

    private val ALIGN_HORIZ_ENUM = setOf("Start", "CenterHorizontally", "End")
    private val ALIGN_VERT_ENUM = setOf("Top", "CenterVertically", "Bottom")
    private val ALIGN_BOX_ENUM =
        setOf(
            "TopStart",
            "TopCenter",
            "TopEnd",
            "CenterStart",
            "Center",
            "CenterEnd",
            "BottomStart",
            "BottomCenter",
            "BottomEnd",
        )

    fun normalizeModifierArray(
        array: JsonArray,
        satisfiesScope: (Set<String>) -> Boolean,
        catalogEntry: NormalizerCatalogEntry,
    ): JsonArray {
        val kept = ArrayList<JsonElement>(array.size)
        for (item in array) {
            val rawObj = item as? JsonObject ?: continue
            val repaired = repairModifierOp(rawObj) ?: continue
            val opType = normStrOf(repaired["type"]) ?: continue
            if (opType !in catalogEntry.knownModifierOps) continue

            val requiredScopes = catalogEntry.modifierRequiredScopes[opType]
            if (requiredScopes != null && requiredScopes.isNotEmpty()) {
                if (!satisfiesScope(requiredScopes)) continue
            }

            if (!isWellFormedOp(opType, repaired)) continue
            kept.add(repaired)
        }
        return JsonArray(kept)
    }

    private fun repairModifierOp(op: JsonObject): JsonObject? {
        val rawType = normStrOf(op["type"]) ?: return null
        return when (rawType) {
            "padding" -> repairPaddingOp(op)
            "width" -> repairSingleAxisSizeOp(op, axis = "width")
            "height" -> repairSingleAxisSizeOp(op, axis = "height")
            "size" -> repairSizeOp(op)
            "fillMaxWidth",
            "fillMaxHeight",
            "fillMaxSize" -> repairFillOp(op)
            "weight" ->
                repairNumericAliasOp(
                    op,
                    target = "weight",
                    aliases = listOf("value"),
                    allowed = WEIGHT_ALLOWED,
                    nonNegative = false,
                )
            "alpha" ->
                repairNumericAliasOp(
                    op,
                    target = "alpha",
                    aliases = listOf("value"),
                    allowed = ALPHA_ALLOWED,
                    nonNegative = true,
                )
            "zIndex" ->
                repairNumericAliasOp(
                    op,
                    target = "z",
                    aliases = listOf("value", "zIndex"),
                    allowed = ZINDEX_ALLOWED,
                    nonNegative = false,
                )
            "rotate" ->
                repairNumericAliasOp(
                    op,
                    target = "degrees",
                    aliases = listOf("value", "angle"),
                    allowed = ROTATE_ALLOWED,
                    nonNegative = false,
                )
            "aspectRatio" ->
                repairNumericAliasOp(
                    op,
                    target = "ratio",
                    aliases = listOf("value"),
                    allowed = ASPECT_RATIO_ALLOWED,
                    nonNegative = true,
                )
            "scale" -> repairScaleOp(op)
            "border" -> repairBorderOp(op)
            "shadow" -> repairShadowOp(op)
            "align",
            "alignHorizontally",
            "alignVertically" -> repairAlignOp(rawType, op)
            else -> op
        }
    }

    private fun isWellFormedOp(opType: String, op: JsonObject): Boolean =
        when (opType) {
            "weight" ->
                isFiniteNumber(op["weight"]) && (op["weight"] as JsonPrimitive).doubleOrNull!! > 0.0
            "alpha" ->
                isFiniteNumber(op["alpha"]) &&
                    (op["alpha"] as JsonPrimitive).doubleOrNull!! in 0.0..1.0
            "zIndex" -> isFiniteNumber(op["z"])
            "rotate" -> isFiniteNumber(op["degrees"])
            "aspectRatio" ->
                isFiniteNumber(op["ratio"]) && (op["ratio"] as JsonPrimitive).doubleOrNull!! > 0.0
            "size" -> isNonNegativeNumber(op["width"]) || isNonNegativeNumber(op["height"])
            "scale" -> isFiniteNumber(op["scaleX"]) || isFiniteNumber(op["scaleY"])
            "alignHorizontally" -> normStrOf(op["alignment"]) in ALIGN_HORIZ_ENUM
            "alignVertically" -> normStrOf(op["alignment"]) in ALIGN_VERT_ENUM
            "align" -> normStrOf(op["alignment"]) in ALIGN_BOX_ENUM
            "clickable" -> op["action"] is JsonObject
            "background" -> op["color"] != null || op["brush"] != null
            "border" ->
                isNonNegativeNumber(op["width"]) && (op["color"] != null || op["brush"] != null)
            "shadow" -> isNonNegativeNumber(op["elevation"]) || op["elevation"] is JsonObject
            "clip" -> op["shape"] != null
            "testTag" -> normStrOf(op["tag"]) != null
            else -> true
        }

    private fun isFiniteNumber(el: JsonElement?): Boolean {
        val prim = el as? JsonPrimitive ?: return false
        if (prim.isString || prim.booleanOrNull != null) return false
        val d = prim.doubleOrNull ?: return false
        return d.isFinite()
    }

    private fun isNonNegativeNumber(el: JsonElement?): Boolean =
        isFiniteNumber(el) && (el as JsonPrimitive).doubleOrNull!! >= 0.0

    private fun repairAlignOp(opType: String, op: JsonObject): JsonObject {
        val raw = normStrOf(op["alignment"]) ?: normStrOf(op["value"]) ?: return op
        val allowed =
            when (opType) {
                "alignHorizontally" -> ALIGN_HORIZ_ENUM
                "alignVertically" -> ALIGN_VERT_ENUM
                else -> ALIGN_BOX_ENUM
            }
        val canonical =
            allowed.firstOrNull { it == raw }
                ?: allowed.firstOrNull { normalizeEnumToken(it) == normalizeEnumToken(raw) }
                ?: raw
        return JsonObject(
            mapOf("type" to JsonPrimitive(opType), "alignment" to JsonPrimitive(canonical))
        )
    }

    private fun repairPaddingOp(op: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(op.size)
        out["type"] = JsonPrimitive("padding")
        fun putField(key: String, declared: JsonElement?, alias: JsonElement? = null) {
            if (key in out) return
            if (declared != null) {
                coerceNumber(declared, nonNegative = true)?.let { out[key] = it }
            } else if (alias != null) {
                coerceNumber(alias, nonNegative = true)?.let { out[key] = it }
            }
        }
        putField("all", op["all"], op["value"] ?: op["dp"] ?: op["padding"] ?: op["size"])
        putField("horizontal", op["horizontal"])
        putField("vertical", op["vertical"])
        putField("start", op["start"], op["left"])
        putField("top", op["top"])
        putField("end", op["end"], op["right"])
        putField("bottom", op["bottom"])
        return JsonObject(out)
    }

    private fun repairSingleAxisSizeOp(op: JsonObject, axis: String): JsonObject? {
        val raw = op[axis] ?: op["value"] ?: op["dp"] ?: op["size"] ?: return null
        val num = coerceNumber(raw, nonNegative = true) ?: return null
        return JsonObject(mapOf("type" to JsonPrimitive("size"), axis to num))
    }

    private fun repairSizeOp(op: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(op.size)
        out["type"] = JsonPrimitive("size")
        val uniform = op["value"] ?: op["dp"] ?: op["all"] ?: op["size"]
        putCoercedOrDeclared(out, "width", op["width"], uniform, nonNegative = true)
        putCoercedOrDeclared(out, "height", op["height"], uniform, nonNegative = true)
        return JsonObject(out)
    }

    private fun repairFillOp(op: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(2)
        out["type"] = op["type"]!!
        val rawFraction = op["fraction"] ?: op["value"]
        val coerced = rawFraction?.let { coerceNumber(it, nonNegative = true) }
        val num = coerced?.doubleOrNull
        if (coerced != null && num != null && num > 0.0 && num <= 1.0) {
            out["fraction"] = coerced
        }
        return JsonObject(out)
    }

    private fun repairNumericAliasOp(
        op: JsonObject,
        target: String,
        aliases: List<String>,
        allowed: Set<String>,
        nonNegative: Boolean,
    ): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(op.size)
        out["type"] = op["type"]!!
        val alias = aliases.firstNotNullOfOrNull { op[it] }
        putCoercedOrDeclared(out, target, op[target], alias, nonNegative)
        for ((k, v) in op) {
            if (k != target && k in allowed && k !in out) {
                out[k] = coerceBooleanIfString(v)
            }
        }
        return JsonObject(out)
    }

    private fun repairScaleOp(op: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(op.size)
        out["type"] = JsonPrimitive("scale")
        val uniform = op["value"] ?: op["scale"]
        putCoercedOrDeclared(out, "scaleX", op["scaleX"], uniform, nonNegative = false)
        putCoercedOrDeclared(out, "scaleY", op["scaleY"], uniform, nonNegative = false)
        return JsonObject(out)
    }

    private fun repairBorderOp(op: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(op.size)
        out["type"] = JsonPrimitive("border")
        putCoercedOrDeclared(out, "width", op["width"], op["thickness"], nonNegative = true)
        for ((k, v) in op) {
            if (k != "width" && k in BORDER_ALLOWED && k !in out) out[k] = v
        }
        return JsonObject(out)
    }

    private fun repairShadowOp(op: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(op.size)
        out["type"] = JsonPrimitive("shadow")
        val rawElevation = op["elevation"] ?: op["value"]
        if (rawElevation is JsonObject) {
            out["elevation"] = rawElevation
        } else if (rawElevation != null) {
            coerceNumber(rawElevation, nonNegative = true)?.let { out["elevation"] = it }
        }
        for ((k, v) in op) {
            if (k != "elevation" && k in SHADOW_ALLOWED && k !in out) {
                out[k] = coerceBooleanIfString(v)
            }
        }
        return JsonObject(out)
    }

    private fun putCoercedOrDeclared(
        out: MutableMap<String, JsonElement>,
        key: String,
        declared: JsonElement?,
        alias: JsonElement?,
        nonNegative: Boolean,
    ) {
        if (declared != null) {
            coerceNumber(declared, nonNegative)?.let { out[key] = it }
        } else if (alias != null) {
            coerceNumber(alias, nonNegative)?.let { out[key] = it }
        }
    }

    internal fun coerceNumber(el: JsonElement, nonNegative: Boolean): JsonPrimitive? {
        val prim = el as? JsonPrimitive ?: return null
        if (!prim.isString) {
            if (prim.booleanOrNull != null) return null
            val d = prim.doubleOrNull ?: return null
            if (!d.isFinite() || (nonNegative && d < 0.0)) return null
            return prim
        }
        val stripped =
            prim.content.trim().removeSuffix("dp").removeSuffix(".dp").removeSuffix("px").trim()
        if (stripped.isEmpty()) return null
        stripped.toLongOrNull()?.let { l ->
            if (nonNegative && l < 0L) return null
            return JsonPrimitive(l)
        }
        val d = stripped.toDoubleOrNull() ?: return null
        if (!d.isFinite() || (nonNegative && d < 0.0)) return null
        return JsonPrimitive(d)
    }

    internal fun coerceBooleanIfString(el: JsonElement): JsonElement {
        val prim = el as? JsonPrimitive ?: return el
        if (!prim.isString) return el
        return when (prim.content.trim().lowercase()) {
            "true" -> JsonPrimitive(true)
            "false" -> JsonPrimitive(false)
            else -> el
        }
    }

    internal fun normalizeEnumToken(raw: String): String =
        buildString(raw.length) {
            for (c in raw) {
                if (c.isLetterOrDigit()) append(c.lowercaseChar())
            }
        }
}
