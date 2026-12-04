package dev.fediim.anysdui.runtime

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.EffectiveComponentNode
import dev.fediim.anysdui.validation.ElevationSpec
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.decodeModifierOps
import kotlinx.serialization.json.JsonArray

// The op chain of a node across a change of its active states (RFC-0006 MD-3). The accessors for
// component parameters (MD-4) are in MotionAccessors.kt; the clock is in MotionClock.kt.

/**
 * The states [node] has now: its model states and, when the theme styles its states and it has an
 * interaction source, the transient ones (pressed, hovered, focused, dragged).
 *
 * [Invariant] Composable: the transient states are collected from the node's interaction source,
 * only when the theme has state overrides for the component, so any other node costs nothing.
 */
@Composable
internal fun RenderScope.currentActiveStates(node: ComponentNode): Set<SduiState> {
    val baseNode = if (node is EffectiveComponentNode) node.rawNode else node
    val modelStates = evaluateModelStates(baseNode)
    val source = interactionSource(baseNode)
    if (source == null || theme?.hasStateOverrides(baseNode.component) != true) {
        return modelStates
    }
    val isPressed by source.collectIsPressedAsState()
    val isHovered by collectPlatformHoverAsState(source)
    val isFocused by source.collectIsFocusedAsState()
    val isDragged by source.collectIsDraggedAsState()
    if (!isPressed && !isHovered && !isFocused && !isDragged) return modelStates
    return buildSet {
        addAll(modelStates)
        if (isPressed) add(SduiState.PRESSED)
        if (isHovered) add(SduiState.HOVERED)
        if (isFocused) add(SduiState.FOCUSED)
        if (isDragged) add(SduiState.DRAGGED)
    }
}

/**
 * The ops [RenderScope.modifier] applies for [baseNode] under [states]: [givenOps] when nothing
 * moves, else the chain part-way between the one before the last change of [states] and the one
 * after it.
 *
 * [Invariant] For a component the theme's `motion` has no transition for, exactly what
 * [RenderScope.modifier] did before transitions: the chain re-decoded for the transient states when
 * the theme styles them, else [givenOps]; no state is remembered. [Invariant] Per op key (RFC-0006
 * MD-3: the segment and the index in it) a field interpolates, appears from its identity or leaves
 * towards it; the first render, a change that is not of [states] (a node, theme or data change), an
 * op of the node's own, an op without an identity, and a chain longer than [opBudget] snap.
 * [Invariant] The chain keeps every op of the node: the node's own ops are never cut by a
 * transition. [Invariant] At most [MAX_STATE_ANIMATIONS] placements of a surface animate, a
 * placement counting once for its chain and its parameters together; the others snap. [Invariant]
 * Under [LocalReducedMotion] only background, border, alpha and shadow ops play; every other op
 * shows its target from the first frame, and a change of those alone takes no slot.
 */
@Composable
internal fun RenderScope.transitionOps(
    baseNode: ComponentNode,
    states: Set<SduiState>,
    givenOps: List<ModifierOp>,
    opBudget: Int = CatalogValidator.MAX_MODIFIER_OPS,
): List<ModifierOp> {
    val motion = state.theme?.motion
    val component = baseNode.component
    if (
        motion == null ||
            theme?.hasStateOverrides(component) != true ||
            !motion.hasTransitionFor(component)
    ) {
        return plainOps(baseNode, states, givenOps)
    }
    val reduced = LocalReducedMotion.current
    val holder = remember { ChainMotion() }
    var run = holder.run
    if (run != null && (run.motion.finished || run.motion.released)) {
        run = null
        holder.run = null
    }
    val previous = holder.states
    holder.states = states
    if (previous != null && previous != states) {
        // ponytail: the previous chain is built from the current node, so a node change that comes
        // with the state change is read as part of it. Upgrade: remember the last built chain.
        val from = if (run != null) shownChain(run) else keyedChain(baseNode, previous)
        val to = keyedChain(baseNode, states)
        run =
            if (from == null || to == null) null
            else startChainRun(motion, component, previous, states, from, to, opBudget, reduced)
        holder.run = run
    } else if (run != null && keyedChain(baseNode, states) != run.to) {
        // Not a change of states: it shows at once.
        run = null
        holder.run = null
    }
    PlayMotion(run?.motion)
    return if (run == null) plainOps(baseNode, states, givenOps) else shownChain(run).map { it.op }
}

private class ChainMotion {
    var states: Set<SduiState>? = null
    var run: ChainRun? = null
}

private class KeyedOp(
    val key: String,
    val rank: Int,
    val op: ModifierOp,
    val index: Int,
    val sortKey: Long,
) {
    override fun equals(other: Any?): Boolean =
        other is KeyedOp && key == other.key && op == other.op

    override fun hashCode(): Int = key.hashCode() * 31 + op.hashCode()
}

/** The ops of one key before and after the change; either is null when the op is not there. */
private class OpPair(val from: KeyedOp?, val to: KeyedOp?)

private class ChainRun(val motion: MotionRun, val pairs: List<OpPair>, val to: List<KeyedOp>)

private fun RenderScope.plainOps(
    baseNode: ComponentNode,
    states: Set<SduiState>,
    givenOps: List<ModifierOp>,
): List<ModifierOp> =
    if (
        states.any { isTransientState(it) } && theme?.hasStateOverrides(baseNode.component) == true
    ) {
        decodeModifierOps(resolveEffectiveNode(baseNode, states)["modifier"]).getOrDefault(givenOps)
    } else {
        givenOps
    }

private fun RenderScope.startChainRun(
    motion: ThemeMotion,
    component: String,
    before: Set<SduiState>,
    after: Set<SduiState>,
    from: List<KeyedOp>,
    to: List<KeyedOp>,
    opBudget: Int,
    reduced: Boolean,
): ChainRun? {
    val step = motion.stepFor(component, before, after) ?: return null
    val pairs = unionOf(from, to)
    if (pairs.size > opBudget) return null
    val animated = pairs.filter { moves(it) && (!reduced || (it.to ?: it.from)!!.op.isEffectsOp()) }
    if (animated.isEmpty()) return null
    val lease = state.acquireClock(readerSlot) ?: return null
    val spatial = animated.any { !(it.to ?: it.from)!!.op.isEffectsOp() }
    return ChainRun(MotionRun(step, lease, spatial, snapSpatial = reduced), pairs, to)
}

private fun unionOf(from: List<KeyedOp>, to: List<KeyedOp>): List<OpPair> {
    val before = from.associateBy { it.key }
    val after = to.associateBy { it.key }
    return (before.keys + after.keys)
        .map { OpPair(before[it], after[it]) }
        .sortedBy { (it.to ?: it.from)!!.sortKey }
}

/** Whether the op of [pair] changes while the transition runs (rather than snapping). */
private fun moves(pair: OpPair): Boolean {
    val from = pair.from
    val to = pair.to
    if ((to ?: from)!!.rank >= THEME_NODE_SEGMENT_RANK) return false
    return when {
        from != null && to != null ->
            from.op != to.op && lerpModifierOp(from.op, to.op, 0.5f) != null
        to != null -> to.op.motionIdentity()?.let { it != to.op } == true
        else -> from!!.op.motionIdentity()?.let { it != from.op } == true
    }
}

/** The chain [run] shows at its current progress, in order. */
private fun shownChain(run: ChainRun): List<KeyedOp> {
    // ponytail: the progress is read in composition, so an animating node recomposes every frame
    // (L11). Upgrade: read it in a graphicsLayer or the draw phase, so only that phase reruns.
    val effects = run.motion.effects.floatValue
    val spatial = run.motion.spatial.floatValue
    val out = ArrayList<KeyedOp>(run.pairs.size)
    for (pair in run.pairs) {
        val from = pair.from
        val to = pair.to
        val keyed = to ?: from!!
        val op: ModifierOp? =
            when {
                keyed.rank >= THEME_NODE_SEGMENT_RANK -> to?.op
                from != null && to != null ->
                    lerpModifierOp(from.op, to.op, fractionFor(to.op, effects, spatial)) ?: to.op
                to != null ->
                    to.op.motionIdentity()?.let {
                        lerpModifierOp(it, to.op, fractionFor(to.op, effects, spatial))
                    } ?: to.op
                else ->
                    from!!.op.motionIdentity()?.let {
                        lerpModifierOp(from.op, it, fractionFor(from.op, effects, spatial))
                    }
            }
        if (op != null) out.add(KeyedOp(keyed.key, keyed.rank, op, keyed.index, keyed.sortKey))
    }
    return out
}

private fun fractionFor(op: ModifierOp, effects: Float, spatial: Float): Float =
    if (op.isEffectsOp()) effects else spatial

/**
 * The chain of [baseNode] under [states], one op per key with its colour and elevation tokens
 * resolved to literals, or null when a segment does not decode.
 */
@Composable
private fun RenderScope.keyedChain(
    baseNode: ComponentNode,
    states: Set<SduiState>,
): List<KeyedOp>? {
    val (segments, _, order) = themeLayers(baseNode, states)
    val out = ArrayList<KeyedOp>()
    for (segment in segments) {
        val ops = decodeModifierOps(JsonArray(segment.ops)).getOrNull() ?: return null
        var seenPadding = false
        ops.forEachIndexed { index, op ->
            if (op is ModifierOp.Padding) seenPadding = true
            val sortKey = modifierChainSortKey(order, segment.rank, index, seenPadding)
            out.add(KeyedOp("${segment.key}#$index", segment.rank, literalOp(op), index, sortKey))
        }
    }
    return out.sortedBy { it.sortKey }
}

/**
 * [op] with the tokens of its colours and elevation resolved, so that it can interpolate; a token
 * that does not resolve is kept and the draw reports it.
 */
@Composable
private fun RenderScope.literalOp(op: ModifierOp): ModifierOp =
    when (op) {
        is ModifierOp.Background ->
            if (op.brush != null) op else op.copy(color = literalColour(op.color))
        is ModifierOp.Border ->
            if (op.brush != null) op else op.copy(color = literalColour(op.color))
        is ModifierOp.Shadow ->
            op.copy(
                elevation =
                    (op.elevation as? ElevationSpec.Token)?.let {
                        ElevationSpec.Literal(resolveElevationSpec(it).value)
                    } ?: op.elevation,
                ambientColor = literalColour(op.ambientColor),
                spotColor = literalColour(op.spotColor),
            )
        else -> op
    }

@Composable
private fun RenderScope.literalColour(spec: ColorSpec?): ColorSpec? =
    if (spec is ColorSpec.Token)
        resolveColorSpec(spec)?.let { ColorSpec.Literal(it.toArgb()) } ?: spec
    else spec
