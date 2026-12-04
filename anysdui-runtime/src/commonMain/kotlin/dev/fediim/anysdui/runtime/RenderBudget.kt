package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * Counts the component placements one surface composition holds. An agent can ask for far more
 * placements than it sends components, through a child shared by several parents, nested templates
 * or a long id array; this is the bound on that work. A budget can also count other per-site work,
 * as `SurfaceState.meshBrushBudget` counts mesh brushes.
 *
 * [Invariant] [live] never exceeds [limit]. A unit granted by [placementGranted] is returned when
 * its call site leaves the composition, also when the pass that took it is discarded.
 * [Anti-Pattern] Plain state for one composing thread: do not share an instance between
 * compositions that compose on different threads.
 */
internal class RenderBudget(val limit: Int) {
    var live: Int = 0
        private set

    private var reported = false

    /** The cycle and the depth diagnostic waiting for this pass's report. */
    val cycleReport = PassReport()
    val depthReport = PassReport()

    // Read only by refused placements, so a release recomposes them and nothing else.
    private var freed by mutableIntStateOf(0)

    fun tryAcquire(): Boolean {
        if (live >= limit) return false
        live++
        return true
    }

    fun release() {
        live--
        reported = false
        freed++
    }

    /** Subscribes the composing scope to the next [release]. */
    fun observeReleases() {
        freed
    }

    /** True for the first refusal since the last [release], so one exhaustion is reported once. */
    fun firstRefusal(): Boolean {
        if (reported) return false
        reported = true
        return true
    }
}

/**
 * One diagnostic line per composition applied: placements [note] their message when their
 * composition is applied, and the first of their side effects to run [take]s it, so the others of
 * that composition report nothing.
 *
 * [Invariant] Holds the first message noted since the last [take]. A pass that is composed and
 * never applied notes nothing. [Anti-Pattern] Plain state for one composing thread, as
 * [RenderBudget] is.
 */
internal class PassReport {
    private var pending: String? = null

    fun note(message: String) {
        if (pending == null) pending = message
    }

    fun take(): String? = pending.also { pending = null }
}

/**
 * Takes one unit of this budget for the calling site and keeps it while the site stays in the
 * composition.
 *
 * [Invariant] A refused site reads the budget's release counter, so it recomposes and asks again
 * when a unit is returned. A site handed another budget returns its unit to the old one.
 */
@Composable
internal fun RenderBudget.placementGranted(): Boolean {
    val unit = remember(this) { PlacementUnit(this) }
    // Taken in composition: `onRemembered` runs after the whole pass, too late to stop it.
    if (unit.take()) return true
    observeReleases()
    return false
}

private class PlacementUnit(private val budget: RenderBudget) : RememberObserver {
    private var held = false

    fun take(): Boolean {
        if (!held) held = budget.tryAcquire()
        return held
    }

    override fun onRemembered() {}

    override fun onForgotten() = giveBack()

    override fun onAbandoned() = giveBack()

    private fun giveBack() {
        if (held) {
            held = false
            budget.release()
        }
    }
}
