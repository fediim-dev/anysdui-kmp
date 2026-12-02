package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.XrPanelSpec.Companion.DEFAULT_HEIGHT_DP
import dev.fediim.anysdui.validation.XrPanelSpec.Companion.DEFAULT_WIDTH_DP
import dev.fediim.anysdui.validation.XrPanelSpec.Companion.MAX_DIMENSION_DP
import dev.fediim.anysdui.validation.XrPanelSpec.Companion.MAX_OFFSET_DP
import dev.fediim.anysdui.validation.XrPanelSpec.Companion.MIN_DIMENSION_DP
import dev.fediim.anysdui.validation.XrPanelSpec.Companion.MIN_OFFSET_DP
import dev.fediim.anysdui.validation.validation.childPath
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

private val ALLOWED_PANEL_KEYS =
    setOf(
        "widthDp",
        "heightDp",
        "offsetDp",
        "movable",
        "resizable",
        "passthrough",
    )
private val ALLOWED_OFFSET_KEYS = setOf("x", "y", "z")
private val ALLOWED_PASSTHROUGH = setOf("inherit", "preferred", "disabled")

/**
 * Passthrough display policy for spatial rendering in full space (RFC-0013 §3).
 *
 * [Invariant] Serialized in `anysdui_xr_panel` as lowercase strings `"inherit"`, `"preferred"`, and
 * `"disabled"`. While the spatial panel is shown, `PREFERRED` asks for passthrough, `DISABLED` asks
 * for none, and `INHERIT` leaves the app's and system's choice alone.
 */
enum class XrPassthroughPolicy {
    INHERIT,
    PREFERRED,
    DISABLED,
}

/**
 * 3D spatial translation offset in density-independent pixels relative to the subspace origin
 * (RFC-0013 §3).
 *
 * [Bounds] Coordinates `x`, `y`, and `z` are bounded within `[-2000f, 2000f]`.
 */
data class XrOffsetDp(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
)

/**
 * Initial spatial panel configuration for an XR surface carried in
 * `createSurface.metadata.extensions.anysdui_xr_panel` (RFC-0013 §3).
 *
 * [Bounds] `widthDp` and `heightDp` in `[MIN_DIMENSION_DP, MAX_DIMENSION_DP]`; `offsetDp`
 * coordinates in `[MIN_OFFSET_DP, MAX_OFFSET_DP]`.
 */
data class XrPanelSpec(
    val widthDp: Int = DEFAULT_WIDTH_DP,
    val heightDp: Int = DEFAULT_HEIGHT_DP,
    val offsetDp: XrOffsetDp = XrOffsetDp(),
    val movable: Boolean = true,
    val resizable: Boolean = false,
    val passthrough: XrPassthroughPolicy = XrPassthroughPolicy.INHERIT,
) {
    companion object {
        const val DEFAULT_WIDTH_DP = 1280
        const val DEFAULT_HEIGHT_DP = 800
        const val MIN_DIMENSION_DP = 200
        const val MAX_DIMENSION_DP = 4096
        const val MIN_OFFSET_DP = -2000f
        const val MAX_OFFSET_DP = 2000f
    }
}

/**
 * Validates an `anysdui_xr_panel` object from `createSurface.metadata.extensions`.
 *
 * [Invariant] Never throws on arbitrary [JsonObject] input; returns an empty list when valid.
 * [Bounds] `widthDp` and `heightDp` integer in `200..4096`; `offsetDp.{x,y,z}` finite float in
 * `-2000.0..2000.0`; `movable` and `resizable` booleans; `passthrough` in `{"inherit", "preferred",
 * "disabled"}`; unknown keys rejected (`additionalProperties: false`) with keys cut via [echoedId].
 */
fun validateXrPanelSpec(
    panelObj: JsonObject,
    surfaceId: String,
    basePath: String = "/metadata/extensions/anysdui_xr_panel",
): List<A2uiError.Validation> {
    val errors = mutableListOf<A2uiError.Validation>()

    for (key in panelObj.keys) {
        if (key !in ALLOWED_PANEL_KEYS) {
            errors.add(
                A2uiError.Validation(
                    message = "Unknown anysdui_xr_panel key '${echoedId(key)}'",
                    surfaceId = surfaceId,
                    path = childPath(basePath, echoedId(key)!!),
                )
            )
        }
    }

    val widthElem = panelObj["widthDp"]
    if (widthElem != null) {
        val num = (widthElem as? JsonPrimitive)?.takeIf { !it.isString }?.decimalOrNull()
        if (num == null || num % 1.0 != 0.0 || num < MIN_DIMENSION_DP || num > MAX_DIMENSION_DP) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "widthDp must be an integer between $MIN_DIMENSION_DP and $MAX_DIMENSION_DP",
                    surfaceId = surfaceId,
                    path = childPath(basePath, "widthDp"),
                )
            )
        }
    }

    val heightElem = panelObj["heightDp"]
    if (heightElem != null) {
        val num = (heightElem as? JsonPrimitive)?.takeIf { !it.isString }?.decimalOrNull()
        if (num == null || num % 1.0 != 0.0 || num < MIN_DIMENSION_DP || num > MAX_DIMENSION_DP) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "heightDp must be an integer between $MIN_DIMENSION_DP and $MAX_DIMENSION_DP",
                    surfaceId = surfaceId,
                    path = childPath(basePath, "heightDp"),
                )
            )
        }
    }

    val offsetElem = panelObj["offsetDp"]
    if (offsetElem != null) {
        if (offsetElem !is JsonObject) {
            errors.add(
                A2uiError.Validation(
                    message = "offsetDp must be a JSON object",
                    surfaceId = surfaceId,
                    path = childPath(basePath, "offsetDp"),
                )
            )
        } else {
            val offsetPath = childPath(basePath, "offsetDp")
            for (key in offsetElem.keys) {
                if (key !in ALLOWED_OFFSET_KEYS) {
                    errors.add(
                        A2uiError.Validation(
                            message = "Unknown offsetDp key '${echoedId(key)}'",
                            surfaceId = surfaceId,
                            path = childPath(offsetPath, echoedId(key)!!),
                        )
                    )
                }
            }
            val xElem = offsetElem["x"]
            if (xElem != null) {
                val num = (xElem as? JsonPrimitive)?.takeIf { !it.isString }?.decimalOrNull()
                if (
                    num == null || !num.fitsFloat32() || num < MIN_OFFSET_DP || num > MAX_OFFSET_DP
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "x must be a number between $MIN_OFFSET_DP and $MAX_OFFSET_DP",
                            surfaceId = surfaceId,
                            path = childPath(offsetPath, "x"),
                        )
                    )
                }
            }
            val yElem = offsetElem["y"]
            if (yElem != null) {
                val num = (yElem as? JsonPrimitive)?.takeIf { !it.isString }?.decimalOrNull()
                if (
                    num == null || !num.fitsFloat32() || num < MIN_OFFSET_DP || num > MAX_OFFSET_DP
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "y must be a number between $MIN_OFFSET_DP and $MAX_OFFSET_DP",
                            surfaceId = surfaceId,
                            path = childPath(offsetPath, "y"),
                        )
                    )
                }
            }
            val zElem = offsetElem["z"]
            if (zElem != null) {
                val num = (zElem as? JsonPrimitive)?.takeIf { !it.isString }?.decimalOrNull()
                if (
                    num == null || !num.fitsFloat32() || num < MIN_OFFSET_DP || num > MAX_OFFSET_DP
                ) {
                    errors.add(
                        A2uiError.Validation(
                            message =
                                "z must be a number between $MIN_OFFSET_DP and $MAX_OFFSET_DP",
                            surfaceId = surfaceId,
                            path = childPath(offsetPath, "z"),
                        )
                    )
                }
            }
        }
    }

    val movElem = panelObj["movable"]
    if (movElem != null) {
        if (movElem !is JsonPrimitive || movElem.isString || movElem.booleanOrNull == null) {
            errors.add(
                A2uiError.Validation(
                    message = "movable must be a boolean",
                    surfaceId = surfaceId,
                    path = childPath(basePath, "movable"),
                )
            )
        }
    }

    val resElem = panelObj["resizable"]
    if (resElem != null) {
        if (resElem !is JsonPrimitive || resElem.isString || resElem.booleanOrNull == null) {
            errors.add(
                A2uiError.Validation(
                    message = "resizable must be a boolean",
                    surfaceId = surfaceId,
                    path = childPath(basePath, "resizable"),
                )
            )
        }
    }

    val passElem = panelObj["passthrough"]
    if (passElem != null) {
        if (
            passElem !is JsonPrimitive ||
                !passElem.isString ||
                passElem.content !in ALLOWED_PASSTHROUGH
        ) {
            errors.add(
                A2uiError.Validation(
                    message = "passthrough must be one of 'inherit', 'preferred', 'disabled'",
                    surfaceId = surfaceId,
                    path = childPath(basePath, "passthrough"),
                )
            )
        }
    }

    return errors
}

/**
 * Decodes a validated [panelObj] into an [XrPanelSpec].
 *
 * [FailureMode] Returns [Result.failure] with [IllegalArgumentException] if [validateXrPanelSpec]
 * reports any validation error.
 */
fun decodeXrPanelSpec(panelObj: JsonObject): Result<XrPanelSpec> {
    val errors = validateXrPanelSpec(panelObj, surfaceId = "")
    if (errors.isNotEmpty()) {
        return Result.failure(IllegalArgumentException(errors.first().message))
    }
    val widthDp =
        (panelObj["widthDp"] as? JsonPrimitive)?.decimalOrNull()?.toInt() ?: DEFAULT_WIDTH_DP
    val heightDp =
        (panelObj["heightDp"] as? JsonPrimitive)?.decimalOrNull()?.toInt() ?: DEFAULT_HEIGHT_DP
    val offsetObj = panelObj["offsetDp"] as? JsonObject
    val offsetDp =
        if (offsetObj != null) {
            val x = (offsetObj["x"] as? JsonPrimitive)?.decimalOrNull()?.toFloat() ?: 0f
            val y = (offsetObj["y"] as? JsonPrimitive)?.decimalOrNull()?.toFloat() ?: 0f
            val z = (offsetObj["z"] as? JsonPrimitive)?.decimalOrNull()?.toFloat() ?: 0f
            XrOffsetDp(x = x, y = y, z = z)
        } else {
            XrOffsetDp()
        }
    val movable = (panelObj["movable"] as? JsonPrimitive)?.booleanOrNull ?: true
    val resizable = (panelObj["resizable"] as? JsonPrimitive)?.booleanOrNull ?: false
    val passthrough =
        when ((panelObj["passthrough"] as? JsonPrimitive)?.content) {
            "preferred" -> XrPassthroughPolicy.PREFERRED
            "disabled" -> XrPassthroughPolicy.DISABLED
            else -> XrPassthroughPolicy.INHERIT
        }
    return Result.success(
        XrPanelSpec(
            widthDp = widthDp,
            heightDp = heightDp,
            offsetDp = offsetDp,
            movable = movable,
            resizable = resizable,
            passthrough = passthrough,
        )
    )
}
