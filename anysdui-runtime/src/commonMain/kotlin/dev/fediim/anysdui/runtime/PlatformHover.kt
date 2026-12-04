package dev.fediim.anysdui.runtime

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State

/**
 * Returns whether pointer hover interactions are actively supported on this platform runtime.
 *
 * [Invariant] Returns true on Desktop JVM and Web (JS / WasmJs); false on mobile touch targets
 * (Android / iOS) per assumption `hovered-state-scope-desktop-web-215`.
 */
public expect fun isPlatformHoverSupported(): Boolean

/**
 * Collects pointer hover state from [interactionSource] as a Compose [State], optimizing for
 * platform capabilities.
 *
 * [Invariant] On desktop JVM and web targets, collects live hover state via
 * `collectIsHoveredAsState()`. [Invariant] On mobile touch targets (Android / iOS), returns a
 * static `false` state with zero flow collection or coroutine overhead.
 */
@Composable
public expect fun collectPlatformHoverAsState(
    interactionSource: MutableInteractionSource?
): State<Boolean>
