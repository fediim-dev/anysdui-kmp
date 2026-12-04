package dev.fediim.anysdui.runtime

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.PressInteraction

/** Re-export of protocol [dev.fediim.anysdui.protocol.SduiState] for runtime consumption. */
public typealias SduiState = dev.fediim.anysdui.protocol.SduiState

/**
 * Normative state precedence ordering in ascending priority per RFC-0002 §4.3.
 *
 * Ordered list from lowest priority to highest priority:
 * 1. `SELECTED`
 * 2. `CHECKED`
 * 3. `EXPANDED`
 * 4. `READ_ONLY`
 * 5. `LOADING`
 * 6. `HOVERED`
 * 7. `FOCUSED`
 * 8. `DRAGGED`
 * 9. `PRESSED`
 * 10. `ERROR`
 * 11. `DISABLED`
 *
 * [Invariant] When multiple states are concurrently active, property overrides resolve in this
 * order (later states override earlier states), and modifier operations concatenate in this order.
 */
internal val SDUI_STATE_PRECEDENCE: List<SduiState> =
    listOf(
        SduiState.SELECTED,
        SduiState.CHECKED,
        SduiState.EXPANDED,
        SduiState.READ_ONLY,
        SduiState.LOADING,
        SduiState.HOVERED,
        SduiState.FOCUSED,
        SduiState.DRAGGED,
        SduiState.PRESSED,
        SduiState.ERROR,
        SduiState.DISABLED,
    )

/**
 * Comparator sorting [SduiState] entries according to ascending priority in
 * [SDUI_STATE_PRECEDENCE].
 *
 * [Invariant] Pure Kotlin stdlib comparator ensuring portability across all multiplatform targets.
 */
internal val SDUI_STATE_PRECEDENCE_COMPARATOR: Comparator<SduiState> = compareBy {
    SDUI_STATE_PRECEDENCE.indexOf(it)
}

/**
 * Maps a Compose foundation [Interaction] event to its corresponding active [SduiState], or `null`
 * if the interaction ends or is untracked.
 *
 * [Invariant] Only entry/start interactions map to an active state; release/exit/cancel/unfocus
 * interactions return `null`. [Recipe] Event translation
 *
 * ```kotlin
 * val activeState = mapInteractionToSduiState(interaction)
 * ```
 */
internal fun mapInteractionToSduiState(interaction: Interaction): SduiState? =
    when (interaction) {
        is PressInteraction.Press -> SduiState.PRESSED
        is HoverInteraction.Enter -> SduiState.HOVERED
        is FocusInteraction.Focus -> SduiState.FOCUSED
        is DragInteraction.Start -> SduiState.DRAGGED
        else -> null
    }

/**
 * Checks whether the given [state] represents a transient local input gesture state.
 *
 * [Invariant] Returns true for `PRESSED`, `HOVERED`, `FOCUSED`, `DRAGGED`; false for all model
 * states.
 */
internal fun isTransientState(state: SduiState): Boolean =
    when (state) {
        SduiState.PRESSED,
        SduiState.HOVERED,
        SduiState.FOCUSED,
        SduiState.DRAGGED -> true
        else -> false
    }
