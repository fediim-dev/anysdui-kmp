package dev.fediim.anysdui.runtime

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.compositionLocalOf
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.MotionPreset
import kotlinx.serialization.json.JsonElement

// The bookkeeping of the enter and exit of a child list (RFC-0006 MD-5, §6.5): what a list
// remembers
// between passes, and the observers that give its runs and registrations back. The composables are
// in ChildMotion.kt.

/**
 * One life of a static child in its list. [node] is what its placement last rendered; [enter] is
 * its enter while that is running.
 *
 * [Invariant] The object is the child's key in [SurfaceState.childMotionSlots], through its enter
 * and its exit, so a child removed mid-enter does not take a second slot.
 */
internal class ChildEntry {
    var node: ComponentNode? = null
    var enter: EnterMotion? = null
}

/**
 * A child that left its list and plays its exit as an inert copy. [id] is the static child's id,
 * null for a template row, whose [rowIndex] and [rowPath] it renders instead.
 *
 * [Invariant] [scope] is the leaving scope over the data root as of the last applied frame, made
 * once; [node] is the node the child last rendered.
 */
internal class LeavingChild(
    val id: String?,
    val rowIndex: Int,
    val rowPath: String,
    val node: ComponentNode,
    val scope: RenderScope,
    val run: MotionRun,
    val presets: List<MotionPreset>,
    val vertical: Boolean,
    val start: Float,
) {
    val copy = LeavingCopy()
    var refused = false

    /** Whether the copy has nothing left to show; reading it subscribes the caller. */
    fun over(): Boolean {
        val dropped = copy.dropped.value
        val finished = run.finished
        return dropped || finished || run.released || refused
    }
}

/**
 * Counts one live placement of the static child [id] on the surface while it is remembered, and
 * drops the id's leaving copies when it appears (RFC-0006 §6.5 Lifecycle).
 */
internal class LiveRef(private val state: SurfaceState, private val id: String) : RememberObserver {
    private var counted = false

    override fun onRemembered() {
        counted = true
        state.liveRefs[id] = (state.liveRefs[id] ?: 0) + 1
        state.leavingById[id]?.forEach { it.dropped.value = true }
    }

    override fun onForgotten() = lower()

    override fun onAbandoned() = lower()

    private fun lower() {
        if (!counted) return
        counted = false
        val left = (state.liveRefs[id] ?: 1) - 1
        if (left > 0) state.liveRefs[id] = left else state.liveRefs.remove(id)
    }
}

/**
 * What the scopes of one leaving subtree share: the frozen data [root] and the interaction sources
 * of the copy, so it never shares a source with a live placement of the same id.
 */
internal class LeavingFrame(val root: JsonElement) {
    private val sources = HashMap<String, MutableInteractionSource>()

    fun sourceFor(id: String): MutableInteractionSource =
        sources.getOrPut(id) { MutableInteractionSource() }
}

/** The copy of the leaving child whose subtree is being composed, or null outside one. */
internal val LocalLeavingCopy = compositionLocalOf<LeavingCopy?> { null }

/**
 * Registers the root [copy] of a leaving subtree under the id of a descendant it shows, while that
 * descendant is composed: a live placement of the id that appears elsewhere then drops the whole
 * copy in its frame, so the descendant is never drawn twice (RFC-0006 §6.5 Lifecycle).
 *
 * [Invariant] Registered when created, in composition, as the list registers its copies, and
 * removed when forgotten or abandoned.
 */
internal class DescendantRef(
    private val state: SurfaceState,
    private val id: String,
    private val copy: LeavingCopy,
) : RememberObserver {
    init {
        state.leavingById.getOrPut(id) { mutableSetOf() }.add(copy)
    }

    override fun onRemembered() {
        // Applied after the forgets of the same apply, so a live subtree removed in it no longer
        // counts.
        if ((state.liveRefs[id] ?: 0) > 0) copy.dropped.value = true
    }

    override fun onForgotten() = unregister()

    override fun onAbandoned() = unregister()

    private fun unregister() {
        val copies = state.leavingById[id] ?: return
        copies.remove(copy)
        if (copies.isEmpty()) state.leavingById.remove(id)
    }
}

/** Removes a leaving copy from [SurfaceState.leavingById] when its group leaves the composition. */
internal class LeavingRegistration(
    private val state: SurfaceState,
    private val leaving: LeavingChild,
) : RememberObserver {
    override fun onRemembered() = Unit

    override fun onForgotten() = state.unregisterLeaving(leaving)

    override fun onAbandoned() = state.unregisterLeaving(leaving)
}

internal fun SurfaceState.registerLeaving(leaving: LeavingChild) {
    val id = leaving.id ?: return
    leavingById.getOrPut(id) { mutableSetOf() }.add(leaving.copy)
}

/** Gives back the run of a copy that will not be shown again and forgets it. */
internal fun SurfaceState.dropLeaving(leaving: LeavingChild) {
    leaving.run.release()
    unregisterLeaving(leaving)
}

internal fun SurfaceState.unregisterLeaving(leaving: LeavingChild) {
    val id = leaving.id ?: return
    val copies = leavingById[id] ?: return
    copies.remove(leaving.copy)
    if (copies.isEmpty()) leavingById.remove(id)
}

/**
 * What a static child list remembers between passes.
 *
 * [Invariant] When the list leaves the composition, or its pass is discarded, every run it holds is
 * given back and its copies leave [SurfaceState.leavingById].
 */
internal class StaticChildren(private val state: SurfaceState) : RememberObserver {
    var live: List<ChildKey>? = null
    var display: List<ChildKey> = emptyList()

    /** The keys whose placement was composed in the last pass (a refused one has no `LiveRef`). */
    var placed: Set<ChildKey> = emptySet()
    val entries = HashMap<ChildKey, ChildEntry>()
    val leaving = LinkedHashMap<ChildKey, LeavingChild>()

    override fun onRemembered() = Unit

    override fun onForgotten() = releaseAll()

    override fun onAbandoned() = releaseAll()

    private fun releaseAll() {
        entries.values.forEach { it.enter?.run?.release() }
        leaving.values.forEach {
            it.run.release()
            state.unregisterLeaving(it)
        }
        leaving.clear()
    }
}

/** What a template list remembers between passes; given back as [StaticChildren] is. */
internal class TemplateChildren(private val state: SurfaceState) : RememberObserver {
    var count: Int? = null
    var appliedTemplate: ComponentNode? = null
    val entries = HashMap<Int, ChildEntry>()
    val leaving = LinkedHashMap<Int, LeavingChild>()

    override fun onRemembered() = Unit

    override fun onForgotten() = releaseAll()

    override fun onAbandoned() = releaseAll()

    private fun releaseAll() {
        entries.values.forEach { it.enter?.run?.release() }
        leaving.values.forEach {
            it.run.release()
            state.unregisterLeaving(it)
        }
        leaving.clear()
    }
}

internal val SurfaceState.childSlotsFull: Boolean
    get() = childMotionSlots.running >= childMotionSlots.limit
