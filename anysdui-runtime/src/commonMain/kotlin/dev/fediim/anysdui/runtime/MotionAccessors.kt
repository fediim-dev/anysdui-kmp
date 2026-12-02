package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.EffectiveComponentNode
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.decodeDimenSpec
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Component parameters across a change of active states (RFC-0006 MD-4): the animated accessors
// and their non-animated twins.

/**
 * The colour parameter [prop] of [node] for all its active states, animated towards when a state
 * change moves it (RFC-0006 MD-4).
 *
 * [Invariant] Resolves [node] for model and transient states, as [RenderScope.modifier] does, so a
 * theme's `states.<state>.properties` reach it at once, also with no `motion`. [Invariant] The
 * target is the property's token resolved through the theme's colours, then the [ResourceResolver]
 * of the catalog that draws [node], or a `#RRGGBB`/`#AARRGGBB` literal; [default] applies when
 * nothing resolves. [Invariant] Animates only a change of the active states whose new value comes
 * from a theme style block. The first value, a value of the node's own, a data or
 * `updateComponents` change, a start or target that is `Color.Unspecified`, no `motion` transition
 * for the component, and more than [MAX_STATE_ANIMATIONS] animating placements in the surface snap.
 * [Invariant] Never leaves the start and the target and never overshoots, whatever the spring or
 * the easing. Colours mix per channel in sRGB. A colour keeps its transition under reduced motion
 * (RFC-0006 MD-6). A component that animates its own colours reads [resolvedColor] instead.
 * [Recipe]
 *
 * ```kotlin
 * val container = scope.animatedColor(node, "containerColor", Color.Unspecified)
 * ```
 */
@Composable
public fun RenderScope.animatedColor(node: ComponentNode, prop: String, default: Color): Color =
    stateValue(node, prop, default, animate = true, ColorMixer) { colourOf(it, prop) }

/**
 * The [Dp] parameter [prop] of [node] for all its active states, animated as [animatedColor] is.
 *
 * [Invariant] The target is the property resolved through [RenderScope.dp]; [default] applies when
 * the property is absent or malformed. A start or target that is not a finite [Dp] snaps, and so
 * does every change under reduced motion (RFC-0006 MD-6).
 */
@Composable
public fun RenderScope.animatedDp(node: ComponentNode, prop: String, default: Dp): Dp =
    stateValue(node, prop, default, animate = true, DpMixer) { dpOf(it, prop) }

/**
 * The `Float` parameter [prop] of [node] for all its active states, animated as [animatedColor] is.
 *
 * [Invariant] The target is the property read as a number; [default] applies when it is absent or
 * no finite number. Every change snaps under reduced motion (RFC-0006 MD-6). [Anti-Pattern] For a
 * style parameter only: never for a value the user or the agent writes, or that feeds semantics.
 */
@Composable
public fun RenderScope.animatedFloat(node: ComponentNode, prop: String, default: Float): Float =
    stateValue(node, prop, default, animate = true, FloatMixer) { floatOf(it, prop) }

/**
 * The colour parameter [prop] of [node] for all its active states, never animated.
 *
 * [Invariant] Resolves as [animatedColor] does and returns the target at once. For a component that
 * animates its own state colours, so that a token resolves to the same colour as on one that does
 * not.
 */
@Composable
public fun RenderScope.resolvedColor(node: ComponentNode, prop: String, default: Color): Color =
    stateValue(node, prop, default, animate = false, ColorMixer) { colourOf(it, prop) }

/**
 * The [Dp] parameter [prop] of [node] for all its active states, never animated; see
 * [resolvedColor].
 */
@Composable
public fun RenderScope.resolvedDp(node: ComponentNode, prop: String, default: Dp): Dp =
    stateValue(node, prop, default, animate = false, DpMixer) { dpOf(it, prop) }

/**
 * The `Float` parameter [prop] of [node] for all its active states, never animated; see
 * [resolvedColor].
 */
@Composable
public fun RenderScope.resolvedFloat(node: ComponentNode, prop: String, default: Float): Float =
    stateValue(node, prop, default, animate = false, FloatMixer) { floatOf(it, prop) }

/** What a parameter type needs to animate: whether a value can be mixed, and how. */
private interface Mixer<T : Any> {
    fun usable(value: T): Boolean

    /** The value [fraction] (0..1) of the way from [from] to [to], never outside the two. */
    fun mix(from: T, to: T, fraction: Float): T
}

private object ColorMixer : Mixer<Color> {
    override fun usable(value: Color) = value.isSpecified

    override fun mix(from: Color, to: Color, fraction: Float) =
        Color(mixArgb(from.toArgb(), to.toArgb(), fraction))
}

private object FloatMixer : Mixer<Float> {
    override fun usable(value: Float) = value.isFinite()

    override fun mix(from: Float, to: Float, fraction: Float): Float {
        val f = if (fraction.isFinite()) fraction.toDouble() else 1.0
        val mixed = (from.toDouble() * (1.0 - f) + to.toDouble() * f).toFloat()
        // Never a NaN, whatever the inputs: the end value stands in.
        return if (mixed.isNaN()) to else mixed.coerceIn(minOf(from, to), maxOf(from, to))
    }
}

private object DpMixer : Mixer<Dp> {
    override fun usable(value: Dp) = value.isSpecified && value.value.isFinite()

    override fun mix(from: Dp, to: Dp, fraction: Float) =
        Dp(FloatMixer.mix(from.value, to.value, fraction))
}

private class ParamMotion<T : Any> {
    var states: Set<SduiState>? = null
    var target: T? = null
    var run: ParamRun<T>? = null
}

private class ParamRun<T : Any>(val motion: MotionRun, val start: T, val target: T)

@Composable
private fun <T : Any> RenderScope.stateValue(
    node: ComponentNode,
    prop: String,
    default: T,
    animate: Boolean,
    mixer: Mixer<T>,
    resolve: @Composable (ComponentNode) -> T?,
): T {
    val baseNode = if (node is EffectiveComponentNode) node.rawNode else node
    val states = currentActiveStates(baseNode)
    val target = resolve(resolveEffectiveNode(baseNode, states)) ?: default
    val motion = state.theme?.motion
    if (!animate || motion == null || !motion.hasTransitionFor(baseNode.component)) return target
    // Reduced motion: only a colour keeps its transition; a Dp or a Float is not known to be
    // non-spatial (L4).
    if (LocalReducedMotion.current && mixer !is ColorMixer) return target

    val holder = remember { ParamMotion<T>() }
    var run = holder.run
    if (run != null && (run.motion.finished || run.motion.released)) {
        run = null
        holder.run = null
    }
    val previous = holder.states
    val lastTarget = holder.target
    holder.states = states
    holder.target = target
    if (previous != null && previous != states) {
        val start = if (run != null) shown(run, mixer) else lastTarget
        run =
            if (start == null || baseNode.props[prop] != null) null
            else startParamRun(motion, baseNode, previous, states, start, target, mixer)
        holder.run = run
    } else if (run != null && target != run.target) {
        // Not a change of states: it shows at once.
        run = null
        holder.run = null
    }
    PlayMotion(run?.motion)
    return if (run == null) target else shown(run, mixer)
}

private fun <T : Any> RenderScope.startParamRun(
    motion: ThemeMotion,
    baseNode: ComponentNode,
    before: Set<SduiState>,
    after: Set<SduiState>,
    start: T,
    target: T,
    mixer: Mixer<T>,
): ParamRun<T>? {
    if (start == target || !mixer.usable(start) || !mixer.usable(target)) return null
    val step = motion.stepFor(baseNode.component, before, after) ?: return null
    val lease = state.acquireClock(readerSlot) ?: return null
    return ParamRun(MotionRun(step, lease, spatialNeeded = false), start, target)
}

// ponytail: the progress is read in composition, so an animating node recomposes every frame (L11).
// Upgrade: read it in a graphicsLayer or the draw phase, so only that phase reruns.
private fun <T : Any> shown(run: ParamRun<T>, mixer: Mixer<T>): T =
    mixer.mix(run.start, run.target, run.motion.effects.floatValue)

/** The property of an effective node as a token string, as `resourceToken` reads it. */
private fun RenderScope.tokenOf(node: ComponentNode, prop: String): String? =
    when (val element = resolveValue(node[prop])) {
        is JsonPrimitive -> element.content
        is JsonObject -> (element["value"] as? JsonPrimitive)?.content
        else -> null
    }

@Composable
private fun RenderScope.colourOf(node: ComponentNode, prop: String): Color? {
    val token = tokenOf(node, prop) ?: return null
    if (token.startsWith("#")) return parseHexColorOrNull(token)
    return resolveThemeColorOrNull(token)
        ?: owningResolver(node)?.resolveColor(token)?.takeIf { it != Color.Unspecified }
}

/**
 * The resolver of the catalog that draws [node]. On a composite surface it is the one of that
 * catalog's renderer, as `resolveDsColor` of the generated renderer was before the accessors: the
 * composite of every catalog's resolver would give the first-registered catalog's colour to a token
 * that two catalogs declare, and report a token the other catalogs lack on every frame.
 */
private fun RenderScope.owningResolver(node: ComponentNode): ResourceResolver? {
    val renderer = renderer
    return if (renderer is CompositeCatalogRenderer)
        renderer.rendererFor(node, this) as? ResourceResolver
    else resourceResolver
}

@Composable
private fun RenderScope.dpOf(node: ComponentNode, prop: String): Dp? {
    val spec = runCatching { decodeDimenSpec(node, prop) }.getOrNull() ?: return null
    return dp(spec)
}

private fun RenderScope.floatOf(node: ComponentNode, prop: String): Float? =
    (resolveValue(node[prop]) as? JsonPrimitive)
        ?.decimalOrNull()
        ?.takeIf { it.isFinite() }
        ?.toFloat()
