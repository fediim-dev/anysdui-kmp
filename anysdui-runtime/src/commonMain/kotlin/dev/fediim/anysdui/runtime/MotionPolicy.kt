package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import dev.fediim.anysdui.validation.AnysduiInternalApi

/**
 * How a host treats a theme's motion (RFC-0006 MD-6), set on [SurfaceHost.motionPolicy].
 *
 * [Invariant] Motion is reduced when the platform's reduce-motion setting is on or the host sets
 * [REDUCED]; nothing re-enables it, so the platform setting wins over every policy and no value
 * forces full motion. [Invariant] Only the host sets it: an agent has no function that reads or
 * changes it.
 */
public enum class MotionPolicy {
    /** Follows the platform's reduce-motion setting where this platform has a reader. */
    SYSTEM,

    /**
     * Reduced whatever the platform setting says, for a host whose platform has no reader
     * (Desktop).
     */
    REDUCED,
}

/**
 * Whether the platform's reduce-motion setting is on, as snapshot state that follows the setting
 * while the caller is in the composition.
 *
 * [Invariant] Reads false where the platform has no reader (Desktop) or the setting cannot be read.
 * [Invariant] Registers its platform listener when it enters the composition and removes it when it
 * leaves.
 */
@Composable internal expect fun platformReducedMotion(): State<Boolean>

/**
 * Whether the surface shown here has reduced motion: its theme has `motion` and the host's policy
 * or the platform's setting asks for it. Provided by [SduiSurface].
 */
internal val LocalReducedMotion = compositionLocalOf { false }

/** Replaces [platformReducedMotion] in tests; null reads the platform. Internal on purpose. */
internal val LocalPlatformReducedMotion = compositionLocalOf<State<Boolean>?> { null }

/**
 * Whether motion should be reduced for what is drawn here, whatever the surface's theme declares.
 *
 * [Invariant] True when the surface's host sets [MotionPolicy.REDUCED] or the platform's setting is
 * on; it never turns reduced motion off. [Invariant] Reads the host alone, never the theme, so it
 * is right under a theme without `motion`. Outside a surface it reads the platform setting alone.
 * [Invariant] Registers one platform listener for as long as the caller is in the composition.
 */
@AnysduiInternalApi
@Composable
public fun isReducedMotionRequested(): Boolean {
    val platform = (LocalPlatformReducedMotion.current ?: platformReducedMotion()).value
    return LocalRenderScope.current?.state?.host?.motionPolicy == MotionPolicy.REDUCED || platform
}

/** Sets the host of this surface from another module, for a preview that swaps its policy. */
@AnysduiInternalApi
public fun SurfaceState.attachHost(host: SurfaceHost?) {
    this.host = host
}
