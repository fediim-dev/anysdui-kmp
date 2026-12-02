package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.ModifierOrder
import dev.fediim.anysdui.validation.resolveStateLayerBackgroundOp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// The theme layers of one node as keyed segments (RFC-0002 §5.3, RFC-0006 MD-3): the one path
// resolveEffectiveNode and the state transitions share.

/**
 * One run of modifier ops in the resolved chain of a node, with the key that names it.
 *
 * [key] is `defaults`, `variant`, `state:<wire name>` or `node`; [rank] orders the segments as the
 * chain does (defaults, variant, states in precedence order, node). The key of one op is the
 * segment key and its index in [ops]; a `stateLayer` is index 0 of its state's segment.
 */
internal class ThemeModifierSegment(val key: String, val rank: Int, val ops: List<JsonElement>)

/**
 * The result of [themeLayers]: the [segments], the merged [properties] and the [order] in which the
 * segments make the chain.
 */
internal data class ThemeLayers(
    val segments: List<ThemeModifierSegment>,
    val properties: Map<String, JsonElement>,
    val order: ModifierOrder,
)

/** The rank of the node's own segment: after every theme segment, so its ops always snap. */
internal const val THEME_NODE_SEGMENT_RANK = 100

/**
 * Layers 2 to 5 of RFC-0002 §5.3 for [baseNode] under [states]: the theme's defaults, the active
 * variant, each state block in precedence order and the node's own ops as segments, and the merged
 * properties (those of the theme and the `errorMessage` of an error).
 *
 * [Invariant] The segments' ops ordered by [orderedChainOps] under the result's order give the
 * chain [RenderScope.resolveEffectiveNode] builds, byte for byte; empty segments are left out.
 * [Invariant] Empty for a theme with no entry for the component. [Invariant] The node's own ops are
 * cut as the chain's are: no more than `MAX_MODIFIER_OPS` + 1 are taken.
 */
internal fun RenderScope.themeLayers(
    baseNode: ComponentNode,
    states: Set<SduiState>,
): ThemeLayers {
    val theme = this.theme
    val override = theme?.components?.get(baseNode.component)
    if (theme == null || override == null)
        return ThemeLayers(emptyList(), emptyMap(), ModifierOrder.APPEND)

    val segments = ArrayList<ThemeModifierSegment>(4)
    val mergedProps = mutableMapOf<String, JsonElement>()

    // Layer 2: Theme Component Defaults
    val defaults = override.defaults
    if (defaults != null) {
        if (defaults.modifier.isNotEmpty())
            segments.add(ThemeModifierSegment("defaults", 0, defaults.modifier))
        mergedProps.putAll(defaults.properties)
    }

    // Active variant selection: explicit node["variant"] takes precedence over
    // defaults["variant"]
    val variantName =
        (baseNode["variant"] as? JsonPrimitive)?.content
            ?: (defaults?.properties?.get("variant") as? JsonPrimitive)?.content

    // Layer 3: Active Variant
    var activeVariantSpec: ComponentStyleSpec? = null
    if (variantName != null) {
        val variantSpec = override.variants[variantName]
        if (variantSpec != null) {
            activeVariantSpec = variantSpec
            if (variantSpec.modifier.isNotEmpty())
                segments.add(ThemeModifierSegment("variant", 1, variantSpec.modifier))
            mergedProps.putAll(variantSpec.properties)
        }
    }

    // Layer 4: Interactive and Model States in precedence order
    if (states.isNotEmpty() && override.states.isNotEmpty()) {
        val sortedStates = states.sortedWith(SDUI_STATE_PRECEDENCE_COMPARATOR)
        for (stateKey in sortedStates) {
            val stateSpec = override.states[stateKey.wireName]
            if (stateSpec != null) {
                val stateLayerBg =
                    resolveStateLayerBackgroundOp(stateKey, stateSpec.stateLayer, theme.stateLayers)
                val ops =
                    if (stateLayerBg == null) stateSpec.modifier
                    else listOf<JsonElement>(stateLayerBg) + stateSpec.modifier
                if (ops.isNotEmpty())
                    segments.add(
                        ThemeModifierSegment(
                            "state:${stateKey.wireName}",
                            2 + SDUI_STATE_PRECEDENCE.indexOf(stateKey),
                            ops,
                        )
                    )
                mergedProps.putAll(stateSpec.properties)
            }
        }
    }

    if (SduiState.ERROR in states) {
        val errMsg = nodeErrorMessage(baseNode)
        if (errMsg != null && !mergedProps.containsKey("errorMessage")) {
            mergedProps["errorMessage"] = JsonPrimitive(errMsg)
        }
    }

    // Layer 5: Explicit node modifier (concatenated last in order)
    when (val nodeMod = baseNode["modifier"]) {
        // No more than the cap and one op past it are taken, so a long list costs no more
        // than a short one and still shows that it is over the cap (#806).
        is JsonArray ->
            if (nodeMod.isNotEmpty())
                segments.add(
                    ThemeModifierSegment(
                        "node",
                        THEME_NODE_SEGMENT_RANK,
                        nodeMod.take(CatalogValidator.MAX_MODIFIER_OPS + 1),
                    )
                )
        is JsonObject ->
            segments.add(ThemeModifierSegment("node", THEME_NODE_SEGMENT_RANK, listOf(nodeMod)))
        else -> {}
    }
    val order = activeVariantSpec?.modifierOrder ?: defaults?.modifierOrder ?: ModifierOrder.APPEND
    return ThemeLayers(segments, mergedProps, order)
}
