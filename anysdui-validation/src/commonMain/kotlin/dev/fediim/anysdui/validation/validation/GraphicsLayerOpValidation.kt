package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedValue
import dev.fediim.anysdui.validation.fitsFloat32
import dev.fediim.anysdui.validation.narrowToFloat32
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

private val GRAPHICS_LAYER_KEYS =
    setOf(
        "type",
        "scaleX",
        "scaleY",
        "rotationX",
        "rotationY",
        "rotationZ",
        "translationX",
        "translationY",
        "alpha",
        "shadowElevation",
        "ambientShadowColor",
        "spotShadowColor",
        "cameraDistance",
        "transformOriginX",
        "transformOriginY",
        "shape",
        "clip",
        "compositingStrategy",
    )

private val GRAPHICS_LAYER_FINITE_NUMBERS =
    listOf(
        "scaleX",
        "scaleY",
        "rotationX",
        "rotationY",
        "rotationZ",
        "translationX",
        "translationY",
        "transformOriginX",
        "transformOriginY",
    )

private val GRAPHICS_LAYER_STRATEGY_NAMES = listOf("auto", "offscreen", "modulateAlpha")

/**
 * Checks one `graphicsLayer` op against the catalog schema: no undeclared key, every number finite
 * as a 32-bit float, `alpha` in 0.0..1.0, `cameraDistance` above zero, `clip` a boolean,
 * `compositingStrategy` one of the three names, and the elevation, colour and shape references
 * valid.
 *
 * [Invariant] Every field is optional. A failure of a reference names its field in the error path.
 * Appends each failure to [errors].
 */
internal fun CatalogValidator.validateGraphicsLayerOp(
    op: JsonObject,
    surfaceId: String,
    opPath: String,
    errors: MutableList<A2uiError.Validation>,
) {
    fun invalid(layerField: String, accepted: String, value: JsonElement) {
        errors.add(
            A2uiError.Validation(
                message =
                    "Invalid value for 'graphicsLayer.$layerField': expected $accepted, got: ${echoedValue(value)}",
                surfaceId = surfaceId,
                path = opPath,
            )
        )
    }

    for (key in op.keys) {
        if (key !in GRAPHICS_LAYER_KEYS) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Undeclared property '${echoedId(key)}' for modifier op 'graphicsLayer'",
                    surfaceId = surfaceId,
                    path = opPath,
                )
            )
        }
    }

    for (field in GRAPHICS_LAYER_FINITE_NUMBERS) {
        val value = op[field] ?: continue
        val prim = value as? JsonPrimitive
        val num = prim?.decimalOrNull()
        if (prim?.booleanOrNull != null || num == null || !num.fitsFloat32()) {
            invalid(field, "finite number", value)
        }
    }

    op["alpha"]?.let { value ->
        val prim = value as? JsonPrimitive
        val num = prim?.decimalOrNull()
        if (
            prim?.booleanOrNull != null ||
                num == null ||
                num < 0.0 ||
                num > 1.0 ||
                !num.fitsFloat32()
        ) {
            invalid("alpha", "number between 0.0 and 1.0", value)
        }
    }

    op["cameraDistance"]?.let { value ->
        val prim = value as? JsonPrimitive
        val num = prim?.decimalOrNull()
        // A distance that narrows to 0 as a Float is refused too: the decoder would replace it.
        if (
            prim?.booleanOrNull != null ||
                num == null ||
                !num.fitsFloat32() ||
                narrowToFloat32(num.toFloat()) <= 0f
        ) {
            invalid("cameraDistance", "finite number above zero", value)
        }
    }

    op["clip"]?.let { value ->
        if ((value as? JsonPrimitive)?.booleanOrNull == null) invalid("clip", "boolean", value)
    }

    op["compositingStrategy"]?.let { value ->
        val prim = value as? JsonPrimitive
        if (prim == null || !prim.isString || prim.content !in GRAPHICS_LAYER_STRATEGY_NAMES) {
            invalid("compositingStrategy", "one of auto, offscreen, modulateAlpha", value)
        }
    }

    op["shadowElevation"]?.let {
        validateElevationRef(it, surfaceId, childPath(opPath, "shadowElevation"), errors)
    }
    op["ambientShadowColor"]?.let {
        validateColorRef(it, surfaceId, childPath(opPath, "ambientShadowColor"), errors)
    }
    op["spotShadowColor"]?.let {
        validateColorRef(it, surfaceId, childPath(opPath, "spotShadowColor"), errors)
    }
    op["shape"]?.let { validateShapeRef(it, surfaceId, childPath(opPath, "shape"), errors) }
}
