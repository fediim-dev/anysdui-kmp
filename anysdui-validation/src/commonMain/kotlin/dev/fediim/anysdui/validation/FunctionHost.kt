package dev.fediim.anysdui.validation

/**
 * What the functions of [FunctionRegistry.default] ask of a host: its theme policy, its 3D cameras,
 * and the three things they do to it. `SurfaceHost` is the runtime's; implement [FunctionHost] to
 * run the standard functions for a host without a UI.
 *
 * [Invariant] [applyAgentTheme], [applyAgentMode] and [offerUrlHandOff] are what an agent's call or
 * a user's action runs, under [themePolicy] and a user activation. A host's own theme changes do
 * not go through them.
 */
interface FunctionHost {
    /**
     * Decides whether [applyAgentTheme] and [applyAgentMode] change anything; `HOST_ONLY` refuses
     * both.
     */
    val themePolicy: ThemePolicy

    /** Largest `setTheme` theme accepted, in UTF-16 characters of its JSON text. */
    val maxThemeChars: Int

    /**
     * The camera controller of the mounted 3D component [componentId], or null when none is
     * mounted.
     */
    fun getModel3dController(componentId: String): Model3dCameraController?

    /**
     * Applies an agent's [theme] to the surface [surfaceId], or to the host's primary surface when
     * null.
     *
     * [Invariant] The policy and the base theme are this host's own, never read from the surface.
     */
    fun applyAgentTheme(surfaceId: String?, theme: ThemeSpec): AgentThemeResult

    /** Applies an agent's [mode] as [applyAgentTheme] applies a theme. */
    fun applyAgentMode(surfaceId: String?, mode: ThemeMode): AgentThemeResult

    /**
     * Asks the user, on the surface of the user activation this call runs under, to confirm opening
     * [destination], a host or `host:port` already checked by [urlHandOffHost].
     *
     * [Invariant] Opens nothing itself: [open] runs at most once, and only after the user confirms.
     * [Invariant] Outside a user activation, or on a host that cannot ask, the answer is
     * [UrlHandOffResult.NO_USER_ACTIVATION] and nothing is shown.
     */
    suspend fun offerUrlHandOff(destination: String, open: () -> Unit): UrlHandOffResult
}

/** What became of an agent's theme or mode call on a [FunctionHost]. */
enum class AgentThemeResult {
    APPLIED,

    /** The host's [FunctionHost.themePolicy] refuses agent themes; nothing changed. */
    REFUSED_BY_POLICY,

    /** The named surface does not exist, or the host has no surface; nothing changed. */
    NO_SUCH_SURFACE,
}

/** What became of a link offered through [FunctionHost.offerUrlHandOff]. */
enum class UrlHandOffResult {
    /** The user is being asked; the link opens if they confirm. */
    OFFERED,

    /** Another link is waiting for the user's answer on that surface; this one is dropped. */
    ANOTHER_WAITING,

    /** The call does not run under a user activation; nothing is shown. */
    NO_USER_ACTIVATION,
}
