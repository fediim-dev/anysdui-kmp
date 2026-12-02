package dev.fediim.anysdui.validation

/** Execution origin permissions for registered SDUI functions per A2UI v1.0. */
enum class CallableFrom {
    /** Can only be called internally on the renderer side (e.g. formatString). */
    RENDERER_ONLY,

    /** Can only be invoked from the remote agent. */
    AGENT_ONLY,

    /** Can be invoked by both the renderer and the remote agent. */
    RENDERER_OR_AGENT,
}
