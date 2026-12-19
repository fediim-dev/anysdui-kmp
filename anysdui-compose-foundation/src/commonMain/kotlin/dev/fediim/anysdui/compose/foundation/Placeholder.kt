package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box as ComposeBox
import androidx.compose.foundation.layout.Column as ComposeColumn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.runtime.LocalComponentId
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Name of the platform this build runs on, as shown in a placeholder (C1). */
internal expect val platformName: String

/**
 * The runtime modifier of the component being rendered: its `modifier` ops, `weight` and
 * `accessibility`.
 *
 * Basic-catalog components declare no `Modifier` parameter (the `modifier` property is injected by
 * the `anysdui.componentModifier` KSP option), so the generated renderer passes none and each
 * component reads it here instead. A malformed `modifier` value degrades silently to no ops (STRICT
 * validation rejects it first).
 *
 * [Invariant] Call exactly once per component, on its root and before the component replaces the
 * row or column scope locals. No component of this module calls another of its composables, or
 * weight and accessibility would apply twice. [Invariant] Reads the scope [LocalRenderScope]
 * provides, so inside a template row a binding in `accessibility` resolves against the row's item.
 * [SideEffects] With [stretch], also fills the axis [stretchAxis] names. A component with a fixed
 * or intrinsic size (an icon, a picture, a divider) passes false.
 */
@Composable
internal fun nodeModifier(stretch: Boolean = true): Modifier {
    // Decoded like the generated renderers do: the `scope.modifier(node, prop)` overload resolves
    // the node's states once more, which evaluates an input's checks again on every placement.
    val base =
        currentNode()?.let { (scope, node) ->
            val ops =
                remember(node) { decodeModifierOps(node, "modifier").getOrDefault(emptyList()) }
            scope.modifier(node, ops)
        } ?: Modifier
    val sized =
        when (if (stretch) stretchAxis() else null) {
            StretchAxis.Width -> base.fillMaxWidth()
            StretchAxis.Height -> base.fillMaxHeight()
            null -> base
        }
    // On every component below a container, so the limit on nested intrinsic questions counts all
    // of them (see BoundedIntrinsics); a node with no session above it gets no bound.
    val bounded = LocalStretchSession.current?.bounded
    return if (bounded == null) sized else sized.then(bounded)
}

/** The axis a container asks its children to fill. */
internal enum class StretchAxis {
    Width,
    Height,
}

/** A container's request that the components in [childIds], its direct children, fill [axis]. */
internal data class StretchRequest(val axis: StretchAxis, val childIds: Set<String>)

/**
 * The nearest basic-catalog container's request; null when it asks for none. Read it through
 * [stretchAxis].
 */
internal val LocalStretch: ProvidableCompositionLocal<StretchRequest?> = compositionLocalOf { null }

/**
 * The axis the component being rendered must fill: the one its parent container requests, or the
 * width for the surface's root (a root fills the surface as a block-level root does on the web);
 * null otherwise.
 *
 * [Invariant] A request applies only to components whose id the requesting container lists as a
 * direct child, so it does not reach a grandchild through another catalog's container, whatever
 * that container does with composition locals. A component listed under both containers is
 * stretched in both places.
 */
@Composable
internal fun stretchAxis(): StretchAxis? {
    val id = LocalComponentId.current
    LocalStretch.current
        ?.takeIf { id in it.childIds }
        ?.let {
            return it.axis
        }
    return StretchAxis.Width.takeIf { id == LocalRenderScope.current?.state?.rootComponentId }
}

/**
 * The component ids a child slot names: an id, an array of ids, or a template's `componentId`.
 *
 * [Invariant] Reads at most the first [SurfaceHost.MAX_RENDERED_COMPONENTS] + 1 entries of an
 * array, which are the entries a placement of the slot can place.
 */
internal fun childIds(slot: JsonElement?): Set<String> =
    when (slot) {
        is JsonArray ->
            slot
                .take(SurfaceHost.MAX_RENDERED_COMPONENTS + 1)
                .mapNotNull { (it as? JsonPrimitive)?.takeIf { id -> id.isString }?.content }
                .toSet()
        is JsonObject -> childIds(slot["componentId"])
        is JsonPrimitive -> if (slot.isString) setOf(slot.content) else emptySet()
        null -> emptySet()
    }

/**
 * The scope (the enclosing template row's, else the surface's) and node of the component being
 * rendered; null outside a surface.
 */
@Composable
internal fun currentNode(): Pair<RenderScope, ComponentNode>? {
    val scope = LocalRenderScope.current ?: return null
    val node = scope.state.components[LocalComponentId.current] ?: return null
    return scope to node
}

internal fun placeholderText(what: String, platform: String, reason: String): String =
    "$what is not available on $platform: $reason"

/**
 * A bordered box saying what cannot be drawn on this platform and why (C1); never a blank or a fake
 * control.
 */
@Composable
internal fun UnsupportedPlaceholder(
    what: String,
    reason: String,
    title: String? = null,
    modifier: Modifier = Modifier,
) {
    ComposeColumn(
        modifier
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .padding(12.dp)
    ) {
        if (!title.isNullOrBlank()) M3Text(title, style = MaterialTheme.typography.titleSmall)
        M3Text(
            placeholderText(what, platformName, reason),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Compact placeholder for 24–40 dp images; exposes [title] and [placeholderText] via semantics. */
@Composable
internal fun CompactUnsupportedPlaceholder(
    what: String,
    reason: String,
    title: String? = null,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
) {
    val message = placeholderText(what, platformName, reason)
    val texts = listOfNotNull(title?.takeIf { it.isNotBlank() }, message).map(::AnnotatedString)
    ComposeBox(
        modifier
            .background(MaterialTheme.colorScheme.surfaceVariant, shape)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .semantics {
                contentDescription = title?.takeIf { it.isNotBlank() } ?: message
                this[SemanticsProperties.Text] = texts
            }
    )
}
