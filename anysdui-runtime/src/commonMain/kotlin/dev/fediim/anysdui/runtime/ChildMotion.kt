package dev.fediim.anysdui.runtime

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.protocol.SduiState
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.ThemeMotion
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

// Enter and exit for the children of a Column or Row (RFC-0006 MD-5, §6.5). The pure plan (keys,
// order, preset frames) is in ChildMotionPlan.kt, the list's bookkeeping in ChildMotionState.kt;
// here are the composables.

/**
 * The enter the placement being composed plays, or null. Provided at every placement
 * ([RenderScope.RenderGrantedChild], [TemplateRow]), so a descendant never inherits it.
 */
internal val LocalEnterMotion = compositionLocalOf<EnterMotion?> { null }

/**
 * An enter in progress: [run] is its effects clock, [presets] the (bounded) presets and [vertical]
 * whether the list is a column.
 */
internal class EnterMotion(
    val run: MotionRun,
    val presets: List<MotionPreset>,
    val vertical: Boolean,
)

/**
 * A [ColumnScope] that stands for a container's scope as seen by one placement: it delegates to
 * [d], so `weight` and `align` still reach the container's layout, and it is never the scope a
 * container provided itself. A child list is its own exactly when [LocalColumnScope] is non-null
 * and not one of these.
 *
 * [Invariant] The singleton scopes of Compose cannot tell nested containers apart, so a placement
 * wraps what it inherits and a container that provides a scope of its own replaces the wrapper.
 */
internal class PlacementColumnScope(d: ColumnScope) : ColumnScope by d

/** [PlacementColumnScope] for a [RowScope]. */
internal class PlacementRowScope(d: RowScope) : RowScope by d

/** Whether [this] declares an enter or an exit for any component type. */
internal fun ThemeMotion?.declaresChildMotion(): Boolean =
    this != null && components.values.any { it.enter != null || it.exit != null }

/**
 * Whether the child list being composed plays enter and exit, and along which axis: true for a
 * column, false for a row, null when it plays none.
 *
 * [Invariant] Null in a leaving subtree, under a theme that declares no enter or exit, and when the
 * list is not its own (its container provided no scope of its own: a single-id slot's parent, a
 * card- or box-like parent).
 */
@Composable
internal fun RenderScope.childMotionAxis(): Boolean? {
    if (leavingData != null) return null
    val motion = state.theme?.motion
    if (!remember(motion) { motion.declaresChildMotion() }) return null
    val column = LocalColumnScope.current
    val row = LocalRowScope.current
    return when {
        column != null && column !is PlacementColumnScope -> true
        row != null && row !is PlacementRowScope -> false
        else -> null
    }
}

/**
 * Renders the id array [array] of a child list that is its own, with enter and exit.
 *
 * [Invariant] Reads at most [RenderBudget.limit] + 1 entries, as the unkeyed loop does, then keys
 * each placement by id and occurrence ([childKeys]). [Invariant] The first pass, and the first pass
 * after a `createSurface`, enter nothing. [Invariant] Reads no snapshot state of the entering child
 * (its node, its data), so a change to a child recomposes the child and not the list. [Invariant] A
 * leaving child is kept as an inert copy only when its id is not placed in the new list nor live
 * elsewhere on the surface, it has an exit, a duration, a slot of [SurfaceState.childMotionSlots]
 * and a render-budget unit. [Invariant] Under [LocalReducedMotion] a child enters and leaves with
 * `fade` alone and the step the theme declares (see [safePresets]), so it never moves; a child
 * already playing keeps the presets it started with.
 */
@Composable
internal fun RenderScope.RenderMotionChildren(
    ownerId: String,
    array: JsonArray,
    vertical: Boolean,
) {
    val motion = state.theme?.motion ?: return
    // Read here, outside withoutReadObservation, so a flip recomposes the list.
    val reduced = LocalReducedMotion.current
    val holder = remember(state, state.lifecycleEpoch, ownerId) { StaticChildren(state) }
    val ids = ArrayList<String>()
    for (i in 0 until minOf(array.size, budget.limit + 1)) {
        (array[i] as? JsonPrimitive)?.content?.let(ids::add)
    }
    val keys = childKeys(ids)
    val newIds = HashSet<String>()
    keys.forEach { newIds.add(it.id) }

    // An id that is placed again, or whose copy has nothing left to show, drops its copy now.
    holder.leaving.values.removeAll { leaving ->
        (leaving.id in newIds || leaving.over()).also { if (it) state.dropLeaving(leaving) }
    }

    val previous = holder.live
    if (previous != null) {
        val oldSet = previous.toHashSet()
        val newSet = keys.toHashSet()
        val previousCounts by
            lazy(LazyThreadSafetyMode.NONE) {
                HashMap<String, Int>().also { counts ->
                    // Only the placements that were composed hold a `LiveRef`.
                    previous.forEach {
                        if (it in holder.placed) counts[it.id] = (counts[it.id] ?: 0) + 1
                    }
                }
            }
        for (gone in previous) {
            if (gone in newSet) continue
            val entry = holder.entries.remove(gone) ?: continue
            // Live elsewhere: placements of the id on the surface other than this list's own.
            val elsewhere = (state.liveRefs[gone.id] ?: 0) - (previousCounts[gone.id] ?: 0) > 0
            val leaving =
                if (gone.id in newIds || elsewhere || state.childSlotsFull) null
                else
                    Snapshot.withoutReadObservation {
                        startLeaving(motion, gone, entry, vertical, reduced)
                    }
            // The exit shares the entry's slot, so the enter's lease goes back after it is taken.
            entry.enter?.run?.release()
            if (leaving == null) continue
            leaving.over() // Subscribes this list to the end of the copy.
            holder.leaving[gone] = leaving
            state.registerLeaving(leaving)
        }
        for (added in keys) {
            if (added in oldSet) continue
            val entry = holder.entries.getOrPut(added) { ChildEntry() }
            if (state.childSlotsFull) continue
            entry.enter = Snapshot.withoutReadObservation {
                startEnter(motion, added.id, entry, vertical, reduced)
            }
        }
    }
    for (childKey in keys) holder.entries.getOrPut(childKey) { ChildEntry() }
    // A run that was given back before it finished (a discarded pass) is dropped, as a finished
    // one.
    holder.entries.values.forEach { entry ->
        if (entry.enter?.run?.released == true) entry.enter = null
    }
    holder.live = keys

    val order = displayOrder(holder.display, keys, holder.leaving.keys)
    holder.display = order
    val placedNow = HashSet<ChildKey>()
    val reached = HashSet<ChildKey>()
    for (childKey in order) {
        val leaving = holder.leaving[childKey]
        if (leaving != null) {
            reached.add(childKey)
            key(leaving) { LeavingChildCopy(leaving) }
            continue
        }
        val entry = holder.entries.getValue(childKey)
        val granted =
            key(childKey) {
                // Played whether or not the placement is granted, so its lease always ends.
                reached.add(childKey)
                PlayMotion(entry.enter?.run)
                budget.placementGranted().also { ok ->
                    if (ok) {
                        placedNow.add(childKey)
                        RenderGrantedChild(childKey.id, null, entry.enter, entry)
                    } else {
                        RenderBudgetError(childKey.id)
                    }
                }
            }
        if (!granted) {
            // The placements after the refused one are not composed, so their enters never play.
            holder.entries.forEach { (k, e) ->
                if (k !in reached) {
                    e.enter?.run?.release()
                    e.enter = null
                }
            }
            // Nor are the copies after it: give back what they hold.
            holder.leaving.entries.removeAll { (k, copy) ->
                (k !in reached).also { if (it) state.dropLeaving(copy) }
            }
            break
        }
    }
    holder.placed = placedNow
}

/**
 * Renders the rows of a template list that is its own, with enter and exit.
 *
 * [Invariant] Rows are keyed by index, as the unkeyed loop does: growth enters the new last rows
 * and a shrink keeps the removed last rows as inert copies of their old items. The first pass, and
 * the first pass after a `createSurface`, enter nothing. [Invariant] A leaving row is dropped in
 * the pass its index is live again. [Invariant] At most [MAX_CHILD_MOTIONS] rows are tried in a
 * pass, and a pass reads the template node of the previous applied pass for the copies, so a change
 * that arrives with the shrink is not in them.
 */
@Composable
internal fun RenderScope.RenderMotionRows(
    ownerId: String,
    templateComponentId: String,
    template: ComponentNode,
    scopedPath: String,
    itemCount: Int,
    vertical: Boolean,
) {
    val motion = state.theme?.motion ?: return
    val reduced = LocalReducedMotion.current
    val holder =
        remember(state, state.lifecycleEpoch, ownerId, templateComponentId, scopedPath) {
            TemplateChildren(state)
        }
    holder.leaving.values.removeAll { leaving ->
        (leaving.rowIndex < itemCount || leaving.over()).also { if (it) state.dropLeaving(leaving) }
    }
    val last = holder.count
    val applied = holder.appliedTemplate
    if (last != null) {
        val bound = minOf(maxOf(last, itemCount), budget.limit)
        if (itemCount < last && applied != null) {
            for (idx in itemCount until minOf(bound, itemCount + MAX_CHILD_MOTIONS)) {
                if (idx in holder.leaving || state.childSlotsFull) continue
                val entry = holder.entries.remove(idx) ?: ChildEntry()
                val leaving = Snapshot.withoutReadObservation {
                    startRowLeaving(
                        motion,
                        applied,
                        idx,
                        "$scopedPath/$idx",
                        entry,
                        vertical,
                        reduced,
                    )
                }
                // The exit shares the entry's slot, so the enter's lease goes back after it is
                // taken.
                entry.enter?.run?.release()
                if (leaving == null) continue
                leaving.over() // Subscribes this list to the end of the copy.
                holder.leaving[idx] = leaving
            }
        } else if (itemCount > last) {
            for (idx in last until minOf(bound, last + MAX_CHILD_MOTIONS)) {
                if (state.childSlotsFull) break
                val entry = ChildEntry()
                entry.enter =
                    Snapshot.withoutReadObservation {
                        startRowEnter(
                            motion,
                            template,
                            idx,
                            "$scopedPath/$idx",
                            entry,
                            vertical,
                            reduced,
                        )
                    } ?: continue
                holder.entries[idx] = entry
            }
        }
    }
    holder.count = itemCount
    holder.entries.values.removeAll { it.enter?.run?.released ?: true }
    SideEffect { holder.appliedTemplate = template }

    for (idx in 0 until itemCount) {
        val granted =
            key(idx) {
                val enter = holder.entries[idx]?.enter
                // Played whether or not the placement is granted, so its lease always ends.
                PlayMotion(enter?.run)
                budget.placementGranted().also { ok ->
                    if (ok) {
                        TemplateRow(this, template, idx, "$scopedPath/$idx", enter)
                    } else {
                        RenderBudgetError(templateComponentId)
                    }
                }
            }
        if (!granted) {
            // The rows after the refused one are not composed, so their enters never play.
            holder.entries.forEach { (i, e) ->
                if (i > idx) {
                    e.enter?.run?.release()
                    e.enter = null
                }
            }
            // The copies come after the rows and are not composed either.
            holder.leaving.values.forEach { state.dropLeaving(it) }
            holder.leaving.clear()
            return
        }
    }
    for (leaving in holder.leaving.values.sortedBy { it.rowIndex }) {
        key(leaving) { LeavingChildCopy(leaving) }
    }
}

/**
 * The enter of the static child [id], or null when it snaps: no node, no `enter` for its component,
 * no duration or no free slot.
 */
private fun RenderScope.startEnter(
    motion: ThemeMotion,
    id: String,
    entry: ChildEntry,
    vertical: Boolean,
    reduced: Boolean,
): EnterMotion? {
    val node = state.components[id] ?: return null
    return newEnter(motion, node, entry, vertical, reduced) { evaluateModelStates(node) }
}

private fun RenderScope.startRowEnter(
    motion: ThemeMotion,
    template: ComponentNode,
    idx: Int,
    path: String,
    entry: ChildEntry,
    vertical: Boolean,
    reduced: Boolean,
): EnterMotion? =
    newEnter(motion, template, entry, vertical, reduced) {
        withItem(idx, path).evaluateModelStates(template)
    }

private fun RenderScope.newEnter(
    motion: ThemeMotion,
    node: ComponentNode,
    entry: ChildEntry,
    vertical: Boolean,
    reduced: Boolean,
    states: () -> Set<SduiState>,
): EnterMotion? {
    val spec = motion.components[node.component]?.enter ?: return null
    val step = motion.enterExitStep(spec, states()) ?: return null
    val lease = state.childMotionSlots.acquire(entry) ?: return null
    return EnterMotion(MotionRun(step, lease, false), spec.safePresets(reduced), vertical)
}

/** The copy of the static child under [key] that is leaving, or null when it vanishes at once. */
private fun RenderScope.startLeaving(
    motion: ThemeMotion,
    key: ChildKey,
    entry: ChildEntry,
    vertical: Boolean,
    reduced: Boolean,
): LeavingChild? {
    val node = entry.node ?: return null
    val scope = withLeaving(state.shownDataRoot)
    return newLeaving(motion, node, scope, key.id, -1, "", entry, vertical, reduced) {
        scope.evaluateModelStates(node)
    }
}

private fun RenderScope.startRowLeaving(
    motion: ThemeMotion,
    template: ComponentNode,
    idx: Int,
    path: String,
    entry: ChildEntry,
    vertical: Boolean,
    reduced: Boolean,
): LeavingChild? {
    val scope = withLeaving(state.shownDataRoot)
    return newLeaving(motion, template, scope, null, idx, path, entry, vertical, reduced) {
        scope.withItem(idx, path).evaluateModelStates(template)
    }
}

private fun RenderScope.newLeaving(
    motion: ThemeMotion,
    node: ComponentNode,
    scope: RenderScope,
    id: String?,
    rowIndex: Int,
    rowPath: String,
    entry: ChildEntry,
    vertical: Boolean,
    reduced: Boolean,
    states: () -> Set<SduiState>,
): LeavingChild? {
    val spec = motion.components[node.component]?.exit ?: return null
    val step = motion.enterExitStep(spec, states()) ?: return null
    val lease = state.childMotionSlots.acquire(entry) ?: return null
    // Where the enter had got to: the exit starts from there, never from fully shown.
    val start = entry.enter?.run?.effects?.floatValue ?: 1f
    return LeavingChild(
        id,
        rowIndex,
        rowPath,
        node,
        scope,
        MotionRun(step, lease, false),
        spec.safePresets(reduced),
        vertical,
        start,
    )
}

/**
 * Draws a leaving [leaving] child as an inert copy until its exit ends.
 *
 * [Invariant] The copy takes a render-budget unit and is not drawn without one. [Invariant] It is
 * not interactive: pointer input is consumed, focus cannot enter, its semantics are cleared
 * ([inertLeaving]); its scope refuses writes and actions and never calls the agent.
 */
@Composable
private fun RenderScope.LeavingChildCopy(leaving: LeavingChild) {
    PlayMotion(leaving.run)
    remember(leaving) { LeavingRegistration(state, leaving) }
    if (!budget.placementGranted()) {
        leaving.refused = true
        return
    }
    val run = leaving.run
    val copy = leaving.copy
    Box(
        Modifier.childMotion(
                presets = leaving.presets,
                vertical = leaving.vertical,
                entering = false,
                start = leaving.start,
                dropped = { copy.dropped.value },
                progress = { run.effects.floatValue },
            )
            .inertLeaving()
    ) {
        // Only a static child's copy takes part in the descendant rule: the live rows share the
        // ids a row template's copy shows (L11).
        val id = leaving.id
        CompositionLocalProvider(LocalLeavingCopy provides if (id != null) copy else null) {
            if (id != null) leaving.scope.RenderGrantedChild(id, leaving.node)
            else TemplateRow(leaving.scope, leaving.node, leaving.rowIndex, leaving.rowPath)
        }
    }
}
