package dev.fediim.anysdui.runtime.bench

import androidx.compose.ui.graphics.Color
import dev.fediim.anysdui.runtime.animatedColor

/**
 * The colour parameter read through `RenderScope.animatedColor`, which exists only after MOT-02;
 * the benchmark at the merge base gets a stub of this file whose value is null.
 */
internal val accessorColour: ColourRead? = { scope, node ->
    scope.animatedColor(node, "containerColor", Color.Unspecified)
}
