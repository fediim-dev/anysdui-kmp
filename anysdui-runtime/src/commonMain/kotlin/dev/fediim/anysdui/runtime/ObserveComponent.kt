package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import dev.fediim.anysdui.validation.ComponentNode

/**
 * The component [id] names on [state], read so that only a write to that id recomposes the caller:
 * a read of the whole component map would invalidate every reader on any write.
 */
@Composable
internal fun observeComponent(state: SurfaceState, id: String): ComponentNode? =
    remember(state, id) { derivedStateOf(referentialEqualityPolicy()) { state.components[id] } }
        .value
