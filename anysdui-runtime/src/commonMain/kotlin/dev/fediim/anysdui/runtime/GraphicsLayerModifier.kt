package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.DefaultCameraDistance
import androidx.compose.ui.platform.LocalDensity
import dev.fediim.anysdui.validation.ModifierOp

/**
 * The Compose [CompositingStrategy] named [name]: `offscreen` and `modulateAlpha` map to theirs.
 *
 * [Invariant] Any other name, including `auto`, maps to [CompositingStrategy.Auto].
 */
internal fun compositingStrategyOf(name: String): CompositingStrategy =
    when (name) {
        "offscreen" -> CompositingStrategy.Offscreen
        "modulateAlpha" -> CompositingStrategy.ModulateAlpha
        else -> CompositingStrategy.Auto
    }

/**
 * Builds the `Modifier.graphicsLayer(...)` that draws [op].
 *
 * [Invariant] Never throws, whatever [op] holds. Translations and the shadow elevation are read in
 * dp and passed in pixels at the current density; the elevation is at least 0, the alpha is in
 * 0..1, and a camera distance that is not a finite number above zero is drawn at Compose's default.
 * A null shape is a rectangle, and a null or unresolvable shadow colour is the platform default.
 * Reads `LocalDensity`, so composing it where no density is provided throws.
 */
@Composable
internal fun RenderScope.graphicsLayerModifier(op: ModifierOp.GraphicsLayer): Modifier {
    val density = LocalDensity.current.density
    val elevationPx = (resolveElevationSpec(op.shadowElevation).value * density).coerceAtLeast(0f)
    return Modifier.graphicsLayer(
        scaleX = op.scaleX,
        scaleY = op.scaleY,
        alpha = op.alpha.coerceIn(0f, 1f),
        translationX = op.translationX * density,
        translationY = op.translationY * density,
        shadowElevation = elevationPx,
        rotationX = op.rotationX,
        rotationY = op.rotationY,
        rotationZ = op.rotationZ,
        cameraDistance =
            op.cameraDistance.takeIf { it > 0f && it.isFinite() } ?: DefaultCameraDistance,
        transformOrigin = TransformOrigin(op.transformOriginX, op.transformOriginY),
        shape = op.shape?.let { shape(it) } ?: RectangleShape,
        clip = op.clip,
        ambientShadowColor =
            op.ambientShadowColor?.let { resolveColorSpec(it) } ?: DefaultShadowColor,
        spotShadowColor = op.spotShadowColor?.let { resolveColorSpec(it) } ?: DefaultShadowColor,
        compositingStrategy = compositingStrategyOf(op.compositingStrategy),
    )
}
