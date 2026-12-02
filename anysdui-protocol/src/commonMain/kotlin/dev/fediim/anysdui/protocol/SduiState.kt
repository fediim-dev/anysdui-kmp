package dev.fediim.anysdui.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Closed vocabulary of interactive and model component states per RFC-0002 §4.3.
 *
 * Captures transient input states (`pressed`, `hovered`, `focused`, `dragged`) and model states
 * (`disabled`, `selected`, `checked`, `expanded`, `readOnly`, `loading`, `error`).
 *
 * [Invariant] Closed 11-state enum conforming strictly to RFC-0002 §4.3 wire names. [Invariant]
 * Transient states are owned locally by input systems and never serialized back to the agent.
 * [Recipe] Decoding an SDUI state token
 *
 * ```kotlin
 * val state = SduiState.fromWireName("pressed") // SduiState.PRESSED
 * ```
 */
@Serializable
enum class SduiState(val wireName: String) {
    /** Control is actively being pressed or held by touch or primary mouse button. */
    @SerialName("pressed") PRESSED("pressed"),

    /** Pointer device is hovering over the control (active on desktop JVM and web targets only). */
    @SerialName("hovered") HOVERED("hovered"),

    /** Control currently holds keyboard or directional navigation focus. */
    @SerialName("focused") FOCUSED("focused"),

    /** Control is being dragged in an active gesture. */
    @SerialName("dragged") DRAGGED("dragged"),

    /** Control is non-interactive and ignores all user input. */
    @SerialName("disabled") DISABLED("disabled"),

    /** Item is selected within a selectable group or list. */
    @SerialName("selected") SELECTED("selected"),

    /** Toggle or checkbox control is currently in checked/active state. */
    @SerialName("checked") CHECKED("checked"),

    /** Expandable disclosure or accordion container is currently expanded. */
    @SerialName("expanded") EXPANDED("expanded"),

    /** Content is presented for display only and resists user mutation. */
    @SerialName("readOnly") READ_ONLY("readOnly"),

    /** Component is performing an asynchronous operation or waiting for data. */
    @SerialName("loading") LOADING("loading"),

    /** Component is in an invalid input or failed validation state. */
    @SerialName("error") ERROR("error");

    companion object {
        /**
         * Resolves a case-insensitive wire name to its corresponding [SduiState], or `null` if
         * unrecognized.
         *
         * [Invariant] Never throws. Returns `null` for unrecognized state tokens.
         */
        fun fromWireName(wireName: String?): SduiState? = entries.firstOrNull {
            it.wireName.equals(wireName, ignoreCase = true)
        }
    }
}
