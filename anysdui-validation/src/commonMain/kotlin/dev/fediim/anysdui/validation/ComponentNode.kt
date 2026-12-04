package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.SduiState
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Represents an SDUI component node within the UI tree.
 *
 * Each node has a unique identifier, a component type name matching the catalog, and a set of
 * properties.
 */
open class ComponentNode(
    val id: String,
    val component: String,
    val props: JsonObject,
) {
    /** Retrieves the JSON element for the specified property name, or null if it doesn't exist. */
    operator fun get(prop: String): JsonElement? = props[prop]
}

/**
 * Resolved [ComponentNode] containing merged component defaults, variant styling, state layers, and
 * node overrides.
 *
 * [Invariant] Preserves reference to [rawNode] for diagnostics and state tracking. [Invariant]
 * Tracks [activeStates] evaluated for this node resolution.
 */
class EffectiveComponentNode(
    id: String,
    component: String,
    props: JsonObject,
    val rawNode: ComponentNode,
    val activeStates: Set<SduiState> = emptySet(),
) : ComponentNode(id, component, props)
