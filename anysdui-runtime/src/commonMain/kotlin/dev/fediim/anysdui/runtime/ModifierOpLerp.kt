package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ElevationSpec
import dev.fediim.anysdui.validation.ModifierOp

// Interpolation of single modifier ops for state transitions (RFC-0006 §6.3, §6.7). Pure.

/**
 * Whether this op changes only colour or opacity (RFC-0006 "effects"), so it plays on the effects
 * clock; every other op is spatial.
 */
internal fun ModifierOp.isEffectsOp(): Boolean =
    this is ModifierOp.Background ||
        this is ModifierOp.Border ||
        this is ModifierOp.Alpha ||
        this is ModifierOp.Shadow

/**
 * The op with no visible effect that this op animates in from and out to (RFC-0006 §6.3 table), or
 * null when its type has none or it cannot be interpolated.
 *
 * [Invariant] Only for an op whose colour and elevation are literals; the caller resolves tokens
 * first. [Invariant] A `background` and a `border` identity keeps the colour at alpha 0 (a border
 * also at width 0, so no hairline shows), `alpha` is 1, `shadow` has elevation 0, `scale` is 1,
 * `rotate` and `offset` are 0, and `padding` is 0 on every side. `graphicsLayer` resets its scales
 * to 1, its rotations and translations to 0, its alpha to 1 and its shadow elevation to 0, and
 * keeps every other field. `size`, `sizeIn` and `fillMax*` have none.
 */
internal fun ModifierOp.motionIdentity(): ModifierOp? =
    when (this) {
        is ModifierOp.Background -> {
            val colour = color as? ColorSpec.Literal
            if (colour == null || brush != null) null
            else ModifierOp.Background(color = transparent(colour), brush = null, shape = shape)
        }
        is ModifierOp.Border -> {
            val colour = color as? ColorSpec.Literal
            if (colour == null || brush != null) null
            else ModifierOp.Border(width = 0f, color = transparent(colour), shape = shape)
        }
        is ModifierOp.Alpha -> ModifierOp.Alpha(1f)
        is ModifierOp.Shadow ->
            if (elevation is ElevationSpec.Literal) copy(elevation = ElevationSpec.Literal(0f))
            else null
        is ModifierOp.Scale -> ModifierOp.Scale(1f, 1f)
        is ModifierOp.Rotate -> ModifierOp.Rotate(0f)
        is ModifierOp.Offset -> ModifierOp.Offset(0f, 0f)
        is ModifierOp.Padding -> ModifierOp.Padding(top = 0f, bottom = 0f, start = 0f, end = 0f)
        is ModifierOp.GraphicsLayer ->
            if (shadowElevation is ElevationSpec.Literal)
                copy(
                    scaleX = 1f,
                    scaleY = 1f,
                    rotationX = 0f,
                    rotationY = 0f,
                    rotationZ = 0f,
                    translationX = 0f,
                    translationY = 0f,
                    alpha = 1f,
                    shadowElevation = ElevationSpec.Literal(0f),
                )
            else null
        else -> null
    }

/**
 * The op [fraction] of the way from [from] to [to], or null when the pair snaps.
 *
 * [Invariant] Null for ops of different types, a brush, a fraction that is not a finite number, a
 * changed shape or clip, a colour or elevation that is not a literal, a field present in only one
 * of the two, and for the ops of the §6.3 "snaps" row. [Invariant] Never throws and never leaves a
 * field's domain, whatever [fraction] is (a spring or an easing overshoots it): padding, size,
 * `sizeIn`, border width and elevation are at least 0; alpha, fill fractions and colour channels
 * are in 0..1. Scale, rotate and offset have no domain. [Invariant] At 0 and 1 the result holds
 * [from] and [to] exactly, except that padding is read as four sides. Colours interpolate per
 * channel in sRGB. [Invariant] A `graphicsLayer` mixes its twelve numbers and its two shadow
 * colours; its alpha stays in 0..1, its shadow elevation at least 0 and its camera distance
 * above 0. It is null when its shape, clip or compositing strategy differ, when an elevation is not
 * a literal, or when only one of a shadow colour pair is null or a token.
 */
internal fun lerpModifierOp(from: ModifierOp, to: ModifierOp, fraction: Float): ModifierOp? {
    if (!fraction.isFinite()) return null
    val f = fraction
    return when (from) {
        is ModifierOp.Padding -> {
            val a = from.sides()
            val b = (to as? ModifierOp.Padding ?: return null).sides()
            ModifierOp.Padding(
                top = nonNegative(mix(a[0], b[0], f)),
                bottom = nonNegative(mix(a[1], b[1], f)),
                start = nonNegative(mix(a[2], b[2], f)),
                end = nonNegative(mix(a[3], b[3], f)),
            )
        }
        is ModifierOp.Background -> {
            if (to !is ModifierOp.Background) return null
            val a = from.color as? ColorSpec.Literal
            val b = to.color as? ColorSpec.Literal
            if (a == null || b == null || from.brush != null || to.brush != null) null
            else if (from.shape != to.shape) null
            else
                ModifierOp.Background(
                    color = ColorSpec.Literal(mixArgb(a.argb, b.argb, f)),
                    brush = null,
                    shape = to.shape,
                )
        }
        is ModifierOp.Border -> {
            if (to !is ModifierOp.Border) return null
            val a = from.color as? ColorSpec.Literal
            val b = to.color as? ColorSpec.Literal
            if (a == null || b == null || from.brush != null || to.brush != null) null
            else if (from.shape != to.shape) null
            else
                ModifierOp.Border(
                    width = nonNegative(mix(from.width, to.width, f)),
                    color = ColorSpec.Literal(mixArgb(a.argb, b.argb, f)),
                    shape = to.shape,
                )
        }
        is ModifierOp.Alpha ->
            ModifierOp.Alpha(
                unit(mix(from.alpha, (to as? ModifierOp.Alpha ?: return null).alpha, f))
            )
        is ModifierOp.Shadow -> (to as? ModifierOp.Shadow)?.let { lerpShadow(from, it, f) }
        is ModifierOp.Scale -> {
            if (to !is ModifierOp.Scale) return null
            ModifierOp.Scale(mix(from.scaleX, to.scaleX, f), mix(from.scaleY, to.scaleY, f))
        }
        is ModifierOp.Rotate ->
            ModifierOp.Rotate(
                mix(from.degrees, (to as? ModifierOp.Rotate ?: return null).degrees, f)
            )
        is ModifierOp.Offset -> {
            if (to !is ModifierOp.Offset) return null
            ModifierOp.Offset(mix(from.x, to.x, f), mix(from.y, to.y, f))
        }
        is ModifierOp.Size -> {
            if (to !is ModifierOp.Size) return null
            if (!sameSides(from.width, to.width) || !sameSides(from.height, to.height)) null
            else
                ModifierOp.Size(
                    nonNegativeMix(from.width, to.width, f),
                    nonNegativeMix(from.height, to.height, f),
                )
        }
        is ModifierOp.SizeIn -> {
            if (to !is ModifierOp.SizeIn) return null
            if (
                !sameSides(from.minWidth, to.minWidth) ||
                    !sameSides(from.maxWidth, to.maxWidth) ||
                    !sameSides(from.minHeight, to.minHeight) ||
                    !sameSides(from.maxHeight, to.maxHeight)
            )
                null
            else
                ModifierOp.SizeIn(
                    minWidth = nonNegativeMix(from.minWidth, to.minWidth, f),
                    maxWidth = nonNegativeMix(from.maxWidth, to.maxWidth, f),
                    minHeight = nonNegativeMix(from.minHeight, to.minHeight, f),
                    maxHeight = nonNegativeMix(from.maxHeight, to.maxHeight, f),
                )
        }
        is ModifierOp.FillMaxWidth ->
            ModifierOp.FillMaxWidth(
                unit(
                    mix(from.fraction, (to as? ModifierOp.FillMaxWidth ?: return null).fraction, f)
                )
            )
        is ModifierOp.FillMaxHeight ->
            ModifierOp.FillMaxHeight(
                unit(
                    mix(from.fraction, (to as? ModifierOp.FillMaxHeight ?: return null).fraction, f)
                )
            )
        is ModifierOp.FillMaxSize ->
            ModifierOp.FillMaxSize(
                unit(mix(from.fraction, (to as? ModifierOp.FillMaxSize ?: return null).fraction, f))
            )
        is ModifierOp.GraphicsLayer ->
            (to as? ModifierOp.GraphicsLayer)?.let { lerpGraphicsLayer(from, it, f) }
        else -> null
    }
}

private fun lerpGraphicsLayer(
    from: ModifierOp.GraphicsLayer,
    to: ModifierOp.GraphicsLayer,
    f: Float,
): ModifierOp? {
    val a = from.shadowElevation as? ElevationSpec.Literal
    val b = to.shadowElevation as? ElevationSpec.Literal
    if (a == null || b == null) return null
    if (
        from.shape != to.shape ||
            from.clip != to.clip ||
            from.compositingStrategy != to.compositingStrategy
    )
        return null
    val ambient = mixOptionalColour(from.ambientShadowColor, to.ambientShadowColor, f)
    val spot = mixOptionalColour(from.spotShadowColor, to.spotShadowColor, f)
    if (ambient.snaps || spot.snaps) return null
    val distance = mix(from.cameraDistance, to.cameraDistance, f)
    return ModifierOp.GraphicsLayer(
        scaleX = mix(from.scaleX, to.scaleX, f),
        scaleY = mix(from.scaleY, to.scaleY, f),
        rotationX = mix(from.rotationX, to.rotationX, f),
        rotationY = mix(from.rotationY, to.rotationY, f),
        rotationZ = mix(from.rotationZ, to.rotationZ, f),
        translationX = mix(from.translationX, to.translationX, f),
        translationY = mix(from.translationY, to.translationY, f),
        alpha = unit(mix(from.alpha, to.alpha, f)),
        shadowElevation = ElevationSpec.Literal(nonNegative(mix(a.value, b.value, f))),
        ambientShadowColor = ambient.value,
        spotShadowColor = spot.value,
        cameraDistance = if (distance > 0f) distance else MIN_CAMERA_DISTANCE,
        transformOriginX = mix(from.transformOriginX, to.transformOriginX, f),
        transformOriginY = mix(from.transformOriginY, to.transformOriginY, f),
        shape = to.shape,
        clip = to.clip,
        compositingStrategy = to.compositingStrategy,
    )
}

// The smallest camera distance an overshooting spring may reach; the layer needs one above 0.
private const val MIN_CAMERA_DISTANCE = 0.001f

private fun lerpShadow(from: ModifierOp.Shadow, to: ModifierOp.Shadow, f: Float): ModifierOp? {
    val a = from.elevation as? ElevationSpec.Literal
    val b = to.elevation as? ElevationSpec.Literal
    if (a == null || b == null) return null
    if (from.shape != to.shape || from.clip != to.clip) return null
    val ambient = mixOptionalColour(from.ambientColor, to.ambientColor, f)
    val spot = mixOptionalColour(from.spotColor, to.spotColor, f)
    if (ambient.snaps || spot.snaps) return null
    return ModifierOp.Shadow(
        elevation = ElevationSpec.Literal(nonNegative(mix(a.value, b.value, f))),
        shape = to.shape,
        clip = to.clip,
        ambientColor = ambient.value,
        spotColor = spot.value,
    )
}

private class OptionalColour(val value: ColorSpec?, val snaps: Boolean)

private fun mixOptionalColour(from: ColorSpec?, to: ColorSpec?, f: Float): OptionalColour {
    if (from == null && to == null) return OptionalColour(null, false)
    if (from is ColorSpec.Literal && to is ColorSpec.Literal)
        return OptionalColour(ColorSpec.Literal(mixArgb(from.argb, to.argb, f)), false)
    return OptionalColour(null, true)
}

private fun transparent(colour: ColorSpec.Literal): ColorSpec.Literal =
    ColorSpec.Literal(colour.argb and 0x00FFFFFF)

private fun ModifierOp.Padding.sides(): FloatArray {
    val all = all
    return when {
        all != null -> floatArrayOf(all, all, all, all)
        horizontal != null || vertical != null -> {
            val h = horizontal ?: 0f
            val v = vertical ?: 0f
            floatArrayOf(v, v, h, h)
        }
        else -> floatArrayOf(top ?: 0f, bottom ?: 0f, start ?: 0f, end ?: 0f)
    }
}

private fun sameSides(a: Float?, b: Float?): Boolean = (a == null) == (b == null)

private fun nonNegativeMix(a: Float?, b: Float?, f: Float): Float? =
    if (a == null || b == null) null else nonNegative(mix(a, b, f))

// In Double and clamped to the Float range, so an endpoint near Float.MAX_VALUE and a fraction
// past 1 give a finite number (the domain clamps then apply).
private fun mix(a: Float, b: Float, f: Float): Float =
    (a.toDouble() * (1.0 - f) + b.toDouble() * f)
        .coerceIn(-Float.MAX_VALUE.toDouble(), Float.MAX_VALUE.toDouble())
        .toFloat()

private fun nonNegative(value: Float): Float = if (value > 0f) value else 0f

private fun unit(value: Float): Float = value.coerceIn(0f, 1f)

/**
 * [fraction] of the way from [from] to [to], both `0xAARRGGBB`, per channel in sRGB, each channel
 * clamped to 0..255.
 */
internal fun mixArgb(from: Int, to: Int, fraction: Float): Int {
    // A fraction that is not a number reads as the end.
    val f = if (fraction.isFinite()) fraction else 1f
    var out = 0
    for (shift in intArrayOf(24, 16, 8, 0)) {
        val a = ((from ushr shift) and 0xFF).toFloat()
        val b = ((to ushr shift) and 0xFF).toFloat()
        val channel = (mix(a, b, f).coerceIn(0f, 255f) + 0.5f).toInt()
        out = out or (channel shl shift)
    }
    return out
}
