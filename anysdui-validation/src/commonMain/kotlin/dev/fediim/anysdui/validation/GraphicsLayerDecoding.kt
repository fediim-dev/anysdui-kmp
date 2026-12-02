package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

private val GRAPHICS_LAYER_STRATEGIES = setOf("auto", "offscreen", "modulateAlpha")

/**
 * Decodes a `graphicsLayer` op object into [ModifierOp.GraphicsLayer].
 *
 * [Invariant] Never fails on a number: an absent or non-finite number takes the default of its
 * [ModifierOp.GraphicsLayer] field, and a `cameraDistance` of zero or below takes the default too.
 * A `clip` that is not a boolean is false, and a `compositingStrategy` outside the three known
 * names is `auto`. A malformed colour, shape or elevation reference throws [SduiDecodeException],
 * as it does in the other ops.
 */
internal fun decodeGraphicsLayer(op: JsonObject): ModifierOp.GraphicsLayer {
    val d = ModifierOp.GraphicsLayer()
    return ModifierOp.GraphicsLayer(
        scaleX = op.float("scaleX") ?: d.scaleX,
        scaleY = op.float("scaleY") ?: d.scaleY,
        rotationX = op.float("rotationX") ?: d.rotationX,
        rotationY = op.float("rotationY") ?: d.rotationY,
        rotationZ = op.float("rotationZ") ?: d.rotationZ,
        translationX = op.float("translationX") ?: d.translationX,
        translationY = op.float("translationY") ?: d.translationY,
        alpha = op.float("alpha") ?: d.alpha,
        shadowElevation =
            op["shadowElevation"]?.let { decodeElevationSpec(it) } ?: d.shadowElevation,
        ambientShadowColor = op["ambientShadowColor"]?.let { decodeColorSpec(it) },
        spotShadowColor = op["spotShadowColor"]?.let { decodeColorSpec(it) },
        cameraDistance = op.float("cameraDistance")?.takeIf { it > 0f } ?: d.cameraDistance,
        transformOriginX = op.float("transformOriginX") ?: d.transformOriginX,
        transformOriginY = op.float("transformOriginY") ?: d.transformOriginY,
        shape = op["shape"]?.let { decodeShapeSpec(it) },
        clip = (op["clip"] as? JsonPrimitive)?.booleanOrNull ?: d.clip,
        compositingStrategy =
            (op["compositingStrategy"] as? JsonPrimitive)?.content?.takeIf {
                it in GRAPHICS_LAYER_STRATEGIES
            } ?: d.compositingStrategy,
    )
}
