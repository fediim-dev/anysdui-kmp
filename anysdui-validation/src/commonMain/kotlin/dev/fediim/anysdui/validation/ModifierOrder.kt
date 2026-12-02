package dev.fediim.anysdui.validation

/**
 * How a theme orders the modifier layers of one component when it resolves a node's chain (RFC-0002
 * section 5.3): the theme's defaults, the active variant, the active states and the node's own ops.
 *
 * [Invariant] The order of ops inside one layer is never changed by any value.
 */
enum class ModifierOrder(val wireName: String) {
    /**
     * Layers follow resolution order: defaults, variant, states, node. The value when none is set.
     */
    APPEND("append"),

    /** Layers run in reverse: node, states in reverse precedence, variant, defaults. */
    PREPEND("prepend"),

    /**
     * Each layer's ops before its first `padding` come ahead of every layer's ops from its first
     * `padding` on; layer order holds within each of the two groups. A later layer's leading
     * decoration ops, such as `background`, so wrap an earlier layer's padding.
     */
    OUTER_BEFORE_PADDING("outerBeforePadding");

    companion object {
        /** The value named [name] on the wire, or null when [name] is null or unknown. */
        fun fromWireName(name: String?): ModifierOrder? = entries.firstOrNull {
            it.wireName == name
        }
    }
}
